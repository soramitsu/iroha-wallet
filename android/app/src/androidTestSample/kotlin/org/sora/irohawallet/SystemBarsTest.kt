package org.sora.irohawallet

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The clock and the battery can be read in either theme, whatever the system's own theme is. */
@RunWith(AndroidJUnit4::class)
class SystemBarsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun theBarsFollowTheThemeOfTheApp() {
        for (theme in listOf("dark", "light")) {
            val activity = open(theme)
            waitForBars(theme, activity)
            // What a resized window or a new system font size does. It must not bring the system's colours back.
            instrumentation.runOnMainSync {
                activity.window.decorView.dispatchConfigurationChanged(activity.resources.configuration)
            }
            assertEquals("$theme after a change", theme == "light", hasDarkIcons(activity))
        }
    }

    private fun open(theme: String): Activity {
        val opened = instrumentation.addMonitor(MainActivity::class.java.name, null, false)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("theme", theme),
        )
        return checkNotNull(instrumentation.waitForMonitorWithTimeout(opened, WAIT_MS)) { "the window did not open" }
            .also { instrumentation.removeMonitor(opened) }
    }

    private fun waitForBars(theme: String, activity: Activity) {
        val end = SystemClock.uptimeMillis() + WAIT_MS
        while (hasDarkIcons(activity) != (theme == "light") && SystemClock.uptimeMillis() < end) SystemClock.sleep(100)
        instrumentation.waitForIdleSync()
        assertEquals(theme, theme == "light", hasDarkIcons(activity))
    }

    private fun hasDarkIcons(activity: Activity): Boolean {
        var isLight = false
        instrumentation.runOnMainSync {
            isLight = WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars
        }
        return isLight
    }

    private companion object {
        const val WAIT_MS = 60_000L
    }
}
