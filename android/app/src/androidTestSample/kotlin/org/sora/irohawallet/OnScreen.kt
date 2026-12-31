package org.sora.irohawallet

import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/** What is on the screen, as a screen reader gets it. Compose does not answer Android's own search. */
object OnScreen {
    private const val ATTEMPTS = 60
    private const val PAUSE_MS = 500L

    private fun nodes(node: AccessibilityNodeInfo?): Sequence<AccessibilityNodeInfo> = sequence {
        if (node == null) return@sequence
        yield(node)
        for (at in 0 until node.childCount) yieldAll(nodes(node.getChild(at)))
    }

    private fun nodes() = nodes(InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow)

    private fun texts(node: AccessibilityNodeInfo) = listOfNotNull(node.text, node.contentDescription).map { it.toString() }

    private fun texts() = nodes().flatMap { texts(it) }.toList()

    fun shows(text: String) = text in texts()

    /** Waits until everything in [wanted] is shown at the same time. */
    fun waitFor(vararg wanted: String) {
        repeat(ATTEMPTS) {
            if (texts().containsAll(wanted.toList())) return
            Thread.sleep(PAUSE_MS)
        }
        throw AssertionError("${wanted.toList()} is not shown, but ${texts()}")
    }

    fun waitUntilGone(text: String) {
        repeat(ATTEMPTS) {
            if (!shows(text)) return
            Thread.sleep(PAUSE_MS)
        }
        throw AssertionError("$text is still shown")
    }

    /** Presses the button named [label] as a screen reader does. */
    fun tap(label: String) {
        var button = nodes().first { label in texts(it) }
        while (!button.isClickable) button = requireNotNull(button.parent) { "$label is no button" }
        check(button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "$label did not react" }
    }
}
