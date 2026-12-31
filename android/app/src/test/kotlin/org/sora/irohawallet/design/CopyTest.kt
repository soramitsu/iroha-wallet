package org.sora.irohawallet.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.design.generated.WalletFeature
import org.sora.irohawallet.design.generated.WalletNavGroup
import java.io.File

class CopyTest {
    private fun copy(language: WalletLanguage) = Copy.parse(language, TestResources.asset("copy/${language.tag}.json"))

    @Test
    fun `every language has a readable copy file`() {
        WalletLanguage.entries.forEach { copy(it) }
        assertEquals("戻る", copy(requireNotNull(WalletLanguage.forTag("ja-JP"))).t("Back"))
        assertEquals("Back", copy(requireNotNull(WalletLanguage.forTag("en-US"))).t("Back"))
    }

    @Test
    fun `values take their place in a sentence`() {
        val text = copy(requireNotNull(WalletLanguage.forTag("en-US"))).t("Recorded in block {height}.", "height" to "22,561")
        assertEquals("Recorded in block 22,561.", text)
    }

    @Test
    fun `every string on a screen has Japanese`() {
        val english = Regex("""\bt\(\s*"((?:[^"\\\n]|\\.)*)"""")
        val japanese = Copy.parse(requireNotNull(WalletLanguage.forTag("ja-JP")), TestResources.asset("copy/ja-JP.json"))
        val used = File("src").walk()
            .filter { it.extension == "kt" && "test" !in it.path.substringAfter("src/").substringBefore('/').lowercase() }
            .flatMap { file -> english.findAll(file.readText()).map { it.groupValues[1] } }
            .toSet() + WalletFeature.entries.flatMap { listOf(it.titleKey, it.subtitleKey, it.navKey) } +
            WalletNavGroup.entries.map { it.labelKey }
        assertTrue("found only ${used.size} strings", used.size > 400)
        val sameInEveryLanguage = setOf("IrohaConnect", "Kaigi", "Sora VPN", "SoraCloud", "VPN", "Iroha Wallet {version}")
        val missing = used.filter { it !in sameInEveryLanguage && japanese.t(it) == it }
        assertEquals("without Japanese", emptyList<String>(), missing)
    }
}
