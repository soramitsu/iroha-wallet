package org.sora.irohawallet.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonNull
import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.CallConnection
import org.sora.irohawallet.core.CallMedia
import org.sora.irohawallet.core.MediaState
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException

/**
 * A call in the system's own web view, on the page that all native wallets share
 * (kaigi-media/call.html). The page can neither load nor open anything, and it can tell this
 * app only text. It gets the microphone and the camera only while a call is on.
 *
 * Everything here runs on the main thread, as a web view needs it.
 */
class WebCall(private val context: Context, private val answerMs: Long = ANSWER_MS) : CallMedia {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(MediaState())
    override val state: StateFlow<MediaState> = mutable.asStateFlow()
    private val waiting = HashMap<Long, CompletableDeferred<Json>>()
    private val shown = MutableStateFlow<View?>(null)
    override val view: StateFlow<View?> = shown.asStateFlow()
    private var nextId = 1L

    /** One page for one call. Without it there is no call. */
    private var page: WebView? = null
    private var isReady = CompletableDeferred<Unit>()

    override suspend fun offer(): String = describe("offer")

    override suspend fun answer(offer: String): String =
        describe("answer", "description" to json("type" to "offer", "sdp" to offer))

    private suspend fun describe(kind: String, vararg input: Pair<String, Any?>): String = withContext(scope.coroutineContext) {
        hangUp()
        open()
        val description = Answer.of(ask(kind, *input), "call").exactly("type", "sdp")
        if (description.text("type") != kind) invalid("call.type")
        description.text("sdp").ifBlank { invalid("call.sdp") }
    }

    override suspend fun accept(answer: String) = tell("accept", "description" to json("type" to "answer", "sdp" to answer))
    override suspend fun microphone(on: Boolean) = tell("microphone", "on" to on)
    override suspend fun camera(on: Boolean) = tell("camera", "on" to on)
    override suspend fun flipCamera() = tell("flip")

    private suspend fun tell(operation: String, vararg input: Pair<String, Any?>) = withContext(scope.coroutineContext) {
        if (page == null) throw WalletException(WalletError.MeetingOver)
        ask(operation, *input)
        Unit
    }

    /** Tells the other side, then throws the page away with every device it holds or still waits for. */
    override fun hangUp() {
        val ending = page ?: return
        ending.receive(nextId++, "hangUp")
        discard(FAREWELL_MS)
    }

    override fun close() {
        hangUp()
        scope.cancel()
    }

    private suspend fun ask(operation: String, vararg input: Pair<String, Any?>): Json {
        val id = nextId++
        val answer = CompletableDeferred<Json>()
        waiting[id] = answer
        try {
            return withTimeout(answerMs) {
                isReady.await()
                // A page that no window shows gets no microphone, and no error either.
                if (operation in DESCRIBING) while (!isOnScreen()) delay(SCREEN_CHECK_MS)
                (page ?: throw WalletException(WalletError.MeetingOver)).receive(id, operation, *input)
                answer.await()
            }
        } catch (cause: TimeoutCancellationException) {
            // The page may still be about to open a device.
            if (operation in DESCRIBING) discard()
            throw WalletException(WalletError.CallFailed, cause)
        } finally {
            waiting -= id
        }
    }

    private fun isOnScreen() = page?.run { isAttachedToWindow && isShown && windowVisibility == View.VISIBLE } == true

    private fun WebView.receive(id: Long, operation: String, vararg input: Pair<String, Any?>) {
        // The message is itself a JSON string, so nothing in it can become code.
        val message = Json.of(json("id" to id, "op" to operation, *input).toJsonString()).toJsonString()
            .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        evaluateJavascript("kaigi.receive($message)", null)
    }

    /** From the page, on a thread of the web view. */
    private inner class Host(private val from: WebView) {
        @JavascriptInterface
        fun postMessage(text: String) {
            scope.launch { if (from === page) received(text) }
        }
    }

    private fun received(text: String) {
        val message = try {
            Json.parse(text) as? JsonObject ?: return
        } catch (_: IllegalArgumentException) {
            return
        }
        try {
            val fields = Answer.of(message, "call")
            if ("state" in fields.names) {
                mutable.value = mediaState(fields.exactly("state").inner("state"))
                return
            }
            val answer = waiting[fields.long("id")] ?: return
            if ("error" in fields.names) {
                answer.completeExceptionally(WalletException(problem(fields.text("error"))))
            } else {
                answer.complete(message["value"] ?: JsonNull)
            }
        } catch (_: WalletException) {
            // The page is the app's own, but what it runs on is not: anything odd is ignored.
        }
    }

    private fun mediaState(state: Answer): MediaState {
        val connection = state.text("connection")
        return MediaState(
            CallConnection.entries.firstOrNull { it.name.equals(connection, ignoreCase = true) } ?: invalid("call.connection"),
            state.flag("microphone"),
            state.flag("camera"),
            state.flag("remoteVideo"),
        )
    }

    private fun problem(name: String): WalletError = when (name) {
        "NotAllowedError", "SecurityError" -> WalletError.MediaRefused
        "NotFoundError", "NotReadableError", "OverconstrainedError", "AbortError" -> WalletError.MediaMissing
        else -> WalletError.CallFailed
    }

    // The page

    @SuppressLint("SetJavaScriptEnabled")
    private fun open() {
        val html = context.assets.open("kaigi-call.html").bufferedReader().use { it.readText() }
        page = WebView(context).apply {
            settings.apply {
                // The page is part of the app, and its own policy lets it load nothing.
                javaScriptEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                setGeolocationEnabled(false)
            }
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            // Everything a person can use is drawn by the app around it.
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            webViewClient = Closed()
            webChromeClient = Devices(this)
            addJavascriptInterface(Host(this), "KaigiHost")
            loadDataWithBaseURL(ORIGIN, html, "text/html", "UTF-8", null)
        }
        shown.value = page
    }

    private fun discard(afterMs: Long = 0) {
        val ending = page ?: return
        page = null
        shown.value = null
        val end = {
            (ending.parent as? ViewGroup)?.removeView(ending)
            ending.destroy()
        }
        if (afterMs == 0L) end() else Handler(Looper.getMainLooper()).postDelayed(end, afterMs)
        val unanswered = waiting.values + isReady
        waiting.clear()
        isReady = CompletableDeferred()
        unanswered.forEach { it.completeExceptionally(WalletException(WalletError.CallFailed)) }
        mutable.value = MediaState()
    }

    /** Leaves nowhere to go: no navigation and no request ever starts from the page. */
    private inner class Closed : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            // The web view loads the text it was given as a data URL. Pages cannot go to one themselves.
            if (request.isForMainFrame && request.url.scheme == "data") return null
            return WebResourceResponse("text/plain", "UTF-8", FORBIDDEN, "Forbidden", emptyMap(), ByteArray(0).inputStream())
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view === page) isReady.complete(Unit)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === page) {
                discard()
                mutable.value = MediaState(CallConnection.Failed)
            }
            return true
        }
    }

    private inner class Devices(private val of: WebView) : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
            val isCalling = of === page
            val origin = request.origin
            val isOwn = origin.scheme == "https" && origin.host == HOST && origin.port == -1
            val granted = request.resources.filter { resource ->
                PERMISSIONS[resource]?.let { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED } == true
            }
            if (isCalling && isOwn && granted.size == request.resources.size) request.grant(granted.toTypedArray()) else request.deny()
        }

        /** Without this the web view draws a grey play button before the first picture. */
        override fun getDefaultVideoPoster(): Bitmap = createBitmap(1, 1)
    }

    private companion object {
        /** Exists nowhere; the web view only needs a secure origin to lend a microphone to. */
        const val HOST = "kaigi.invalid"
        const val ORIGIN = "https://$HOST/"
        const val ANSWER_MS = 30_000L
        const val SCREEN_CHECK_MS = 50L

        /** Long enough for the page to tell the other side that the call is over. */
        const val FAREWELL_MS = 500L
        val DESCRIBING = setOf("offer", "answer")
        const val FORBIDDEN = 403
        val PERMISSIONS = mapOf(
            PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO,
            PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA,
        )
    }
}
