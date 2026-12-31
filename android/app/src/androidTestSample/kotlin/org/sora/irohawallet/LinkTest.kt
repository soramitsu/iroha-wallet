package org.sora.irohawallet

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Links that another app opens, through Android's own way of finding the app for them. */
@RunWith(AndroidJUnit4::class)
class LinkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val pairing = "iroha://connect?sid=abc&node=https%3A%2F%2Ftaira.sora.org&token=def"

    @After
    fun leave() {
        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
    }

    private fun open(link: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        assertNotNull("the app is offered for $link", intent.resolveActivity(context.packageManager))
        context.startActivity(intent)
    }

    @Test
    fun aLinkIsFilledInAndNothingMoreHappens() {
        open(pairing)
        OnScreen.waitFor(pairing)
        // The form still waits for the person: no app was asked for anything.
        OnScreen.waitFor("Open link")
        assertFalse(OnScreen.shows("Approve connection?"))

        // The next link finds the app already open.
        val meeting = "iroha://kaigi/join?call=wonderland.universal%3Atea&secret=${"s".repeat(32)}"
        open(meeting)
        OnScreen.waitFor(meeting)
        OnScreen.waitFor("Join with an invite link")
    }

    @Test
    fun aDamagedLinkIsOnlyReported() {
        open("iroha://connect?sid=花")
        OnScreen.waitFor("This is not an IrohaConnect link or code.")
        open("iroha://kaigi/join?call=x")
        OnScreen.waitFor("Meeting invite link is invalid.")
    }

    @Test
    fun otherAddressesAreNotForThisApp() {
        for (link in listOf("iroha://send?to=x", "iroha://connect.example?x=1", "https://taira.sora.org")) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(context.packageName)
            assertNull(link, intent.resolveActivity(context.packageManager))
        }
    }
}
