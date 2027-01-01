package org.sora.irohawallet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SavedStateTest {
    private val wallet = SavedWallet("花", "ab".repeat(32), mapOf(WalletNetwork.Taira to "testA", WalletNetwork.Minamoto to "soraA"))

    @Test
    fun `everything is read back as it was saved`() {
        val state = SavedState(listOf(wallet), wallet.publicKeyHex, Server(WalletNetwork.Minamoto), "dark", "ja-JP")
        assertEquals(state, decodeSavedState(encodeSavedState(state)))
        val other = state.copy(server = Server(WalletNetwork.Taira, "https://node.example:8443"))
        assertEquals(other, decodeSavedState(encodeSavedState(other)))
        val changed = encodeSavedState(other).replace("https://node", "http://node")
        assertEquals("only a sound address is used", Server(WalletNetwork.Taira), decodeSavedState(changed).server)
        assertEquals(SavedState(), decodeSavedState(encodeSavedState(SavedState())))
    }

    @Test
    fun `damaged data starts the app like new`() {
        listOf(null, "", "{", "[]", """{"wallets":[{"name":"x"}]}""", """{"wallets":3}""").forEach {
            assertEquals(SavedState(), decodeSavedState(it))
        }
    }

    @Test
    fun `a server is a plain HTTPS origin`() {
        val taira = WalletNetwork.Taira
        assertEquals(Server(taira), Server.parse(taira, " https://TAIRA.sora.org:443/ "))
        assertEquals("https://node.example:8443", Server.parse(taira, "https://Node.Example:8443")?.origin)
        listOf(
            "", "taira.sora.org", "http://taira.sora.org", "https://", "https://a@taira.sora.org", "https://taira.sora.org/v1",
            "https://taira.sora.org?x", "https://taira.sora.org#x", "https://taira.sora.org.", "https://a..b", "https://a:0", "https://a:65536",
            "https://a\\b", "https://a%2eb", "https://a b", "https://花.example", "https://" + "a".repeat(300),
        ).forEach { assertNull(it, Server.parse(taira, it)) }
        // The address of one network is not an official one for the other.
        assertFalse(requireNotNull(Server.parse(taira, WalletNetwork.Minamoto.origin)).isOfficial)
    }

    @Test
    fun `a typed text is never cut inside a character`() {
        assertEquals("花", "花見".atMost(1))
        assertEquals("a", "a🌸".atMost(2))
        assertEquals("a🌸", "a🌸".atMost(3))
        assertEquals("", "".atMost(3))
    }

    @Test
    fun `an error never carries its cause's words to the screen`() {
        val secret = "abandon ability able"
        val error = WalletException(WalletError.Unexpected, IllegalStateException(secret))
        assertFalse(secret in error.message.orEmpty())
        assertEquals(WalletError.Unexpected, IllegalStateException(secret).asWalletError())
        assertEquals(WalletError.TimedOut, java.net.SocketTimeoutException().asWalletError())
        assertEquals(WalletError.Offline, java.net.UnknownHostException("host").asWalletError())
        assertEquals(WalletError.NotSecured, javax.net.ssl.SSLHandshakeException("refused").asWalletError())
        assertEquals(WalletError.NotSecured, javax.net.ssl.SSLPeerUnverifiedException("other host").asWalletError())
        // The first address refused the handshake and the second did not answer.
        val second = java.net.ConnectException().apply { addSuppressed(javax.net.ssl.SSLHandshakeException("refused")) }
        assertEquals(WalletError.NotSecured, second.asWalletError())
        // A connection that was secure and then broke.
        assertEquals(WalletError.Offline, javax.net.ssl.SSLException("reset").asWalletError())
    }
}
