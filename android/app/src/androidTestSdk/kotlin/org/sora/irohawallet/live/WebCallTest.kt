package org.sora.irohawallet.live

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.MainActivity
import org.sora.irohawallet.core.CallConnection
import org.sora.irohawallet.core.MediaState
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import kotlin.coroutines.resume

/** The real call page in the device's web view, with both sides of a call on this device. */
@RunWith(AndroidJUnit4::class)
class WebCallTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext.applicationContext
    private val host = WebCall(context, BUSY_MS)
    private val guest = WebCall(context, BUSY_MS)
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var activity: Activity

    @Before
    fun open() {
        listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).forEach {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, it)
        }
        activity = window()
        awaitScreen()
        listOf(host, guest).forEach(::show)
    }

    /** The first picture of a window can come minutes after the window. A call starts from a window that is there. */
    private fun awaitScreen() = runBlocking {
        withTimeout(WINDOW_MS) {
            while (!withContext(Dispatchers.Main) { activity.hasWindowFocus() }) delay(200)
        }
    }

    @After
    fun close() = instrumentation.runOnMainSync {
        host.close()
        guest.close()
        scope.cancel()
        activity.finish()
    }

    /** startActivitySync gives up after 45 seconds, which an emulator on a busy computer can exceed. */
    private fun window(): Activity {
        val opened = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        context.startActivity(start)
        return checkNotNull(instrumentation.waitForMonitorWithTimeout(opened, WINDOW_MS)) { "the window did not open" }
            .also { instrumentation.removeMonitor(opened) }
    }

    private val start
        get() = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

    /** As in the app while another screen is in front of the call: a clear corner of the window. */
    private fun show(call: WebCall) = scope.launch {
        call.view.filterNotNull().collect { view ->
            val corner = FrameLayout(activity).apply { alpha = 0f }
            corner.addView(view)
            activity.addContentView(corner, ViewGroup.LayoutParams(2, 2))
        }
    }

    private suspend fun WebCall.becomes(limitMs: Long = BUSY_MS, accepts: (MediaState) -> Boolean) =
        withTimeout(limitMs) { state.first(accepts) }

    private suspend fun connect() {
        host.accept(guest.answer(host.offer()))
        for (side in listOf(host, guest)) side.becomes { it.connection == CallConnection.Connected }
    }

    @Test
    fun twoSidesReachEachOtherAndStartMuted() = runBlocking {
        connect()
        for (side in listOf(host, guest)) {
            assertEquals(MediaState(CallConnection.Connected), side.state.value)
        }
        host.microphone(true)
        host.becomes { it.isMicrophoneOn }
        host.camera(true)
        host.becomes { it.isCameraOn }
        guest.becomes { it.hasRemoteVideo }
        host.camera(false)
        guest.becomes { !it.hasRemoteVideo }
        withContext(Dispatchers.Main) { host.hangUp() }
        assertEquals(MediaState(), host.state.value)
        assertNull(host.view.value)
        // The other side learns it from the farewell, not from a timeout of half a minute.
        guest.becomes(FAREWELL_MS) { it.connection != CallConnection.Connected }
        Unit
    }

    @Test
    fun aCallOutsideAnyWindowFailsInsteadOfWaiting() {
        val hidden = WebCall(context, answerMs = 5_000)
        val refused = assertThrows(WalletException::class.java) { runBlocking { hidden.offer() } }
        assertEquals(WalletError.CallFailed, refused.error)
        assertNull("nothing that could still open a device is left", hidden.view.value)
        instrumentation.runOnMainSync(hidden::close)
    }

    @Test
    fun leavingWhileTheCallIsMadeReadyEndsIt() = runBlocking {
        val offer = async(Dispatchers.Main) { runCatching { host.offer() } }
        host.view.first { it != null }
        withContext(Dispatchers.Main) { host.hangUp() }
        assertEquals(WalletError.CallFailed, (offer.await().exceptionOrNull() as WalletException).error)
        assertNull(host.view.value)
        // The next call starts afresh.
        assertTrue(host.offer().startsWith("v=0"))
    }

    /**
     * Another app in front hides the page, and the call goes on. A camera opened meanwhile gives
     * no picture, not even afterwards, so the app closes it when it leaves and opens it again.
     */
    @Test
    fun aCallGoesOnInTheBackground() = runBlocking {
        connect()
        host.microphone(true)
        host.camera(true)
        guest.becomes { it.hasRemoteVideo }
        val page = host.view.value as WebView
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        withTimeout(BUSY_MS) { while (page.run("document.visibilityState") != "\"hidden\"") delay(200) }
        host.camera(false)
        guest.becomes { !it.hasRemoteVideo }
        delay(5_000)
        for (side in listOf(host, guest)) assertEquals(CallConnection.Connected, side.state.value.connection)
        host.microphone(false)
        context.startActivity(start)
        withTimeout(BUSY_MS) { while (page.run("document.visibilityState") != "\"visible\"") delay(200) }
        host.camera(true)
        guest.becomes { it.hasRemoteVideo }
        assertEquals(CallConnection.Connected, host.state.value.connection)
    }

    @Test
    fun anAnswerThatIsNoneFailsTheCall() {
        runBlocking { host.offer() }
        val refused = assertThrows(WalletException::class.java) { runBlocking { host.accept("nonsense") } }
        assertEquals(WalletError.CallFailed, refused.error)
    }

    @Test
    fun nothingListensWithoutACall() {
        val refused = assertThrows(WalletException::class.java) { runBlocking { host.microphone(true) } }
        assertEquals(WalletError.MeetingOver, refused.error)
    }

    @Test
    fun thePageCanNeitherLoadNorGoAnywhere() = runBlocking {
        host.offer()
        val page = host.view.value as WebView
        assertEquals("\"https://kaigi.invalid\"", page.run("window.origin"))
        page.run("window.loaded = 'asked'; fetch('https://taira.sora.org/').then(() => window.loaded = 'yes', () => window.loaded = 'no')")
        page.run("location.href = 'https://example.com/'")
        delay(2_000)
        assertEquals("\"no\"", page.run("window.loaded"))
        assertTrue(page.run("location.href").startsWith("\"https://kaigi.invalid"))
        assertEquals("only one function reaches the app", "\"function\"", page.run("typeof KaigiHost.postMessage"))
    }

    private suspend fun WebView.run(script: String): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { answer -> evaluateJavascript(script) { answer.resume(it) } }
    }

    private companion object {
        const val FAREWELL_MS = 20_000L

        // An emulator on a busy computer needs much longer than a phone. The app's own limit stays.
        const val BUSY_MS = 150_000L
        const val WINDOW_MS = 300_000L
    }
}
