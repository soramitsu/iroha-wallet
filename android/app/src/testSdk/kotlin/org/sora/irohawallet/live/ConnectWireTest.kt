package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.connect.ConnectDirection
import org.hyperledger.iroha.sdk.connect.ConnectFrameCodec
import org.hyperledger.iroha.sdk.connect.ConnectProtocolException
import org.hyperledger.iroha.sdk.connect.FrameType
import org.hyperledger.iroha.sdk.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import java.io.File
import java.net.URLEncoder

/** connect-frames.json is what the JS wallet's own encoder (js/src/utils/soraswapConnectWire.ts) writes. */
class ConnectWireTest {
    private val vectors = Answer.of(
        Json.parse(requireNotNull(javaClass.getResource("/connect-frames.json")).readBytes()), "vectors",
    )

    private fun frame(name: String) = vectors.text(name).hexToByteArray()

    @Test
    fun `an app's name and wishes are read, without what would hide in them`() {
        val opening = (ConnectWire.control(frame("open")) as ConnectWire.Control.Open).opening
        assertEquals("Hanabi Market", opening.appName)
        assertEquals("https://market.example", opening.appUrl)
        val permissions = requireNotNull(opening.permissions)
        assertTrue(permissions.transactions && permissions.messages)
        assertEquals(listOf("market.example/login"), permissions.purposes)

        val bare = (ConnectWire.control(frame("bare")) as ConnectWire.Control.Open).opening
        assertNull(bare.appName)
        assertNull(bare.permissions)
    }

    @Test
    fun `a ping is answered as the JS wallet answers it`() {
        val ping = ConnectWire.control(frame("ping")) as ConnectWire.Control.Ping
        assertEquals(77L, ping.nonce)
        val pong = ConnectWire.pong(vectors.text("sid").hexToByteArray(), 2, ping.nonce)
        assertEquals(vectors.text("pong"), pong.toHexString())
        val read = ConnectFrameCodec.decode(pong)
        assertEquals(ConnectDirection.WALLET_TO_APP, read.direction)
        assertEquals(FrameType.OTHER_CONTROL, read.type)
        assertTrue(ConnectWire.control(frame("serverEvent")) is ConnectWire.Control.ServerEvent)
    }

    @Test
    fun `a broken frame is refused`() {
        val open = frame("open")
        for (broken in listOf(open.copyOf(open.size - 1), open + 0, ByteArray(0), ByteArray(64) { -1 })) {
            assertThrows(ConnectProtocolException::class.java) { ConnectWire.control(broken) }
        }
    }

    @Test
    fun `both sides see the same pairing code`() {
        val pairing = vectors.inner("pairing")
        val names = listOf("networkId", "sid", "appPublicKeyHex", "walletCiphertextHex", "accountId", "relayAuthHex")
        assertEquals(vectors.text("pairingDigest"), Connect.digest(names.map(pairing::text)))
    }

    private val token = "A".repeat(43)

    private fun link(scheme: String = "irohaconnect", vararg changes: Pair<String, String?>): String {
        val fields = linkedMapOf<String, String?>(
            "sid" to "s", "network_id" to "hash:AB#1", "app_pk" to "k", "nonce" to "n", "node" to "https://taira.sora.org",
            "v" to "1", "role" to "wallet", "token" to token, "relay" to token,
        ) + changes
        val query = fields.entries.filter { it.value != null }.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        return "$scheme://connect?$query"
    }

    private fun refusal(link: String): WalletError =
        assertThrows(WalletException::class.java) { Connect.checked(link, WalletNetwork.Taira) }.error

    @Test
    fun `a pairing link is complete, exact and for this node`() {
        assertEquals("iroha", Connect.checked(" ${link()} ", WalletNetwork.Taira).scheme)
        assertEquals(WalletError.WrongNetwork(WalletNetwork.Taira), refusal(link(changes = arrayOf("node" to "https://minamoto.sora.org"))))
        assertEquals(WalletError.WrongNetwork(WalletNetwork.Taira), refusal(link(changes = arrayOf("node" to "https://taira.sora.org.example"))))
        val unreadable = listOf(
            "", "hello", link("https"), link().replace("//connect", "//other"),
            link(changes = arrayOf("nonce" to null)), link(changes = arrayOf("nonce" to " ")), link(changes = arrayOf("more" to "1")),
            link() + "&sid=s", link(changes = arrayOf("token" to "short")), link(changes = arrayOf("relay" to "A".repeat(42) + "B")),
            link(changes = arrayOf("sid" to "s".repeat(4096))),
        )
        for (text in unreadable) assertEquals(text.take(80), WalletError.UnreadableCode, refusal(text))
    }

    @Test
    fun `a message key signs only its own envelope`() {
        val cases = Answer.of(Json.parse(File("../../iroha/fixtures/account/offchain_signing_vectors.json").readBytes()), "fixture").rows("cases")
        val messages = cases.filter { it.long("purpose") == 1L }
        assertTrue(messages.isNotEmpty())
        for (case in messages) {
            val envelope = OffchainKey.envelope(
                case.text("network_id_hex").lowercase().hexToByteArray(),
                case.text("account_canonical_hex").removePrefix("0x").hexToByteArray(),
                case.long("generation"),
                case.text("domain_tag"),
                case.text("bytes_hex").hexToByteArray(),
            )
            assertEquals(case.text("case_id"), case.text("message_hex"), envelope.toHexString())
        }
        // Made with Node's own HKDF and Ed25519 for the first account of design/account-vectors.json.
        val seed = org.sora.irohawallet.TestAccounts.first.seedHex.hexToByteArray()
        assertEquals("0c387e4fade59764cb808e2e0fceff86f016a8b46914c4fd3dc0602adaf7eb2c", OffchainKey.derive(seed) { Ed25519.publicKey(it).toHexString() })
    }

    @Test
    fun `a purpose that could stand for something else is never signed`() {
        OffchainKey.requireReadable("market.example/ログイン")
        val refused = listOf(
            "", " a", "a\u0000", "a\u202eb", "\ufeffa", "a\n", "e\u0301", "x".repeat(257), "iroha:torii:canonical-request:v1",
        )
        for (purpose in refused) {
            assertEquals("UNSUPPORTED_DOMAIN_TAG", assertThrows(ConnectRefusal::class.java) { OffchainKey.requireReadable(purpose) }.code)
        }
        assertFalse(OffchainKey.isHidden('花'))
    }
}
