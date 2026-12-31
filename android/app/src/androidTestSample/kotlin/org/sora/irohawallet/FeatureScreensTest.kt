package org.sora.irohawallet

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.design.Copy
import org.sora.irohawallet.design.WalletLanguage
import org.sora.irohawallet.design.generated.WalletFeature

@RunWith(AndroidJUnit4::class)
class FeatureScreensTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val language = requireNotNull(WalletLanguage.forTag("ja-JP"))
    private val copy = Copy.parse(language, context.assets.open("copy/ja-JP.json").reader().use { it.readText() })

    private fun open(feature: WalletFeature, isRestarted: Boolean = false) = context.startActivity(
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("screen", feature.id)
            .putExtra("language", language.tag)
            .putExtra("restarted", isRestarted),
    )

    /** The names come from design/features.json, so that no app shows its own. */
    @Test
    fun everyFeatureOpensUnderItsSharedNames() {
        for (feature in WalletFeature.entries) {
            open(feature)
            // The subtitle stands nowhere but on the feature's own page and in the list of features.
            OnScreen.waitFor(copy.t(feature.titleKey), copy.t(feature.subtitleKey))
        }
    }

    @Test
    fun aNewNetworkIdentityIsAcceptedInSettingsByThePerson() {
        val paused = "SORA MINAMOTO · " + copy.t("Sending paused")
        val accept = copy.t("Accept the new network identity")
        open(WalletFeature.Send, isRestarted = true)
        OnScreen.waitFor(paused, copy.t("This network has a new identity. Sending is paused until you accept it in Settings."))
        assertFalse("only Settings offers it", OnScreen.shows(accept))

        open(WalletFeature.Settings, isRestarted = true)
        OnScreen.waitFor(paused, accept)
        OnScreen.tap(accept)
        OnScreen.waitUntilGone(accept)
        OnScreen.waitUntilGone(paused)
    }

    @Test
    fun aPrivateBallotIsExplainedAndASeatIsOffered() {
        open(WalletFeature.Governance)
        OnScreen.waitFor(copy.t("Accept seat"), copy.t("Decline seat"))
        OnScreen.waitFor(copy.t("This wallet cannot take part in private ballots yet, so you cannot do this here."))
    }
}
