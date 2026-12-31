package org.sora.irohawallet.live

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.hyperledger.iroha.sdk.address.AccountAddress
import org.hyperledger.iroha.sdk.connect.ConnectCrypto
import org.hyperledger.iroha.sdk.connect.ConnectDirection
import org.hyperledger.iroha.sdk.connect.ConnectEnvelopeCodec
import org.hyperledger.iroha.sdk.connect.ConnectFrameCodec
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.crypto.SigningAlgorithm
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.ConnectChannel
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.ConnectState
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A whole pairing with a pretend app, whose link and first frame the JS wallet's own code made. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ConnectTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun asset(name: String) = Json.parse(instrumentation.context.assets.open(name).use { it.readBytes() })
    private val app = Answer.of(asset("connect-pairing.json"), "pairing")
    private val me = Answer.rows(asset("account-vectors.json"), "vectors").first()
    private val session = WalletSession(WalletNetwork.Taira, me.text("taira"), me.text("publicKeyHex"))
    private val key = me.text("seedHex").hexToByteArray()
    private val messageKey = OffchainKey.derive(key) { Ed25519.publicKey(it) }
    private val networkId = NetworkId.parse(FakeNode.hash(0x21))
    private val sessionId = app.text("sid").hexToByteArray()
    private val node = FakeNode.honest()
        .json("/openapi.json", FakeNode.OPENAPI.replace("\"paths\":{", "\"paths\":{\"/v1/connect/session\":{\"post\":{}},"))
        .json(
            "/v1/accounts/${session.accountId}/signing-key",
            """{"public_key":"ed0120${messageKey.toHexString().uppercase()}","generation":3}""",
        )
    private val relay = FakeRelay()
    private val service = LiveWalletService(
        node,
        FakeRelays { uri, token ->
            assertEquals("wss", uri.scheme)
            assertEquals("taira.sora.org", uri.host)
            assertEquals(app.text("token"), token)
            relay
        },
        MemoryVault().apply { store(session.publicKeyHex, key) },
        Bip39.fromAssets(instrumentation.targetContext),
        MemoryPins(),
    )

    /** The app's half: it opens the approval, and then asks and reads under the keys both sides made. */
    private inner class App(approval: ByteArray) {
        val ciphertext = walletCiphertext(approval)
        private val keys = ConnectCrypto.decapsulate(app.text("appPrivateKey").hexToByteArray(), ciphertext, sessionId)
        private var next = 2L

        fun ask(envelope: (Long) -> ByteArray) {
            val sequence = next++
            val direction = ConnectDirection.APP_TO_WALLET
            val sealed = ConnectCrypto.encryptEnvelope(envelope(sequence), keys.appToWallet(), sessionId, direction, sequence)
            relay.frames.trySend(ConnectFrameCodec.encodeCiphertextFrame(sessionId, direction, sequence, sealed))
        }

        suspend fun signature(): ByteArray {
            val frame = ConnectFrameCodec.decode(relay.sent.next())
            val opened = ConnectCrypto.decryptCiphertext(
                requireNotNull(frame.ciphertext).aead(), keys.walletToApp(), sessionId, ConnectDirection.WALLET_TO_APP, frame.sequence,
            )
            return (ConnectEnvelopeCodec.decodeEnvelope(opened).payload as ConnectEnvelopeCodec.SignResultOkPayload).signature()
        }
    }

    private suspend fun Channel<ByteArray>.next() = withTimeout(20_000) { receive() }

    private suspend inline fun <reified T : ConnectState> ConnectChannel.reached(): T =
        withTimeout(20_000) { state.first { it is T || it is ConnectState.Closed } }.let { it as? T ?: error("ended with $it") }

    private fun walletCiphertext(frame: ByteArray): ByteArray {
        val bytes = ByteBuffer.wrap(frame).order(ByteOrder.LITTLE_ENDIAN)
        repeat(3) { bytes.long.toInt().let { bytes.position(bytes.position() + it) } }
        // The kind and the control in it each have a tag and a length before their body.
        bytes.position(bytes.position() + 8 + 4 + 8 + 4 + 8)
        return ByteArray(bytes.long.toInt()).also(bytes::get)
    }

    private fun verifies(publicKey: ByteArray, message: ByteArray, signature: ByteArray) = Ed25519Signer().run {
        init(false, Ed25519PublicKeyParameters(publicKey, 0))
        update(message, 0, message.size)
        verifySignature(signature)
    }

    @Test
    fun anAppPairsAndGetsOnlyWhatIsApproved() = runBlocking {
        relay.frames.send(app.text("open").hexToByteArray())
        val channel = service.openConnect(session, app.text("link"))
        val offer = (channel.state.value as ConnectState.Offered).offer
        assertEquals("Hanabi Market", offer.appName)
        assertTrue(offer.mayAskTransactions)
        assertEquals(listOf("market.example/login"), offer.messagePurposes)
        assertTrue("nothing is sent before approval", relay.sent.isEmpty)

        channel.answerOffer(approve = true)
        val approval = relay.sent.next()
        val paired = App(approval)
        val publicKey = ConnectCrypto.accountPublicKeyFrame(SigningAlgorithm.ED25519, me.text("publicKeyHex").hexToByteArray())
        val relayAuth = app.text("relayAuth").hexToByteArray()
        val preimage = ConnectCrypto.buildApprovePreimage(
            networkId, sessionId, app.text("appPublicKey").hexToByteArray(),
            paired.ciphertext, session.accountId, publicKey, null, null, relayAuth,
        )
        assertArrayEquals(
            "the approval is signed by this account over everything both sides agreed on",
            ConnectFrameCodec.encodeApproveFrame(sessionId, 1, paired.ciphertext, session.accountId, publicKey, Ed25519.sign(key, preimage)),
            approval,
        )
        assertEquals(
            offer.pairingDigest,
            Connect.digest(
                listOf(
                    networkId.toString(), offer.sessionId, app.text("appPublicKey"), paired.ciphertext.toHexString(),
                    session.accountId, relayAuth.toHexString(),
                ),
            ),
        )

        val payload = transaction(session.accountId)
        paired.ask { ConnectEnvelopeCodec.encodeSignRequestTxEnvelope(it, payload) }
        val payment = channel.reached<ConnectState.Asked>().request
        val shown = payment.content as ConnectContent.Transaction
        assertEquals("Transfer Asset", shown.instructions.single().name)
        assertTrue(shown.instructions.single().fields.toString(), shown.instructions.single().fields.any { it.second == "1.5" })
        assertEquals("""{"memo":"tea"}""", shown.metadata)
        assertEquals(IrohaHash.prehash(payload).toHexString(), payment.payloadHashHex)
        channel.answerRequest(payment.id, approve = true)
        assertTrue(verifies(me.text("publicKeyHex").hexToByteArray(), IrohaHash.prehash(payload), paired.signature()))

        val message = "Sign in".toByteArray()
        paired.ask { ConnectEnvelopeCodec.encodeSignRequestRawEnvelope(it, "market.example/login", message) }
        val login = channel.reached<ConnectState.Asked>().request
        assertEquals("Sign in", (login.content as ConnectContent.Message).text)
        channel.answerRequest(login.id, approve = true)
        val signature = paired.signature()
        val account = AccountAddress.fromI105(session.accountId, session.network.addressPrefix).canonicalBytes
        val envelope = OffchainKey.envelope(networkId.bytes(), account, 3, "market.example/login", message)
        assertTrue("a message is signed with the registered second key", verifies(messageKey, envelope, signature))
        assertTrue("and never with the account's key", !verifies(me.text("publicKeyHex").hexToByteArray(), envelope, signature))

        channel.close()
        assertTrue(relay.isClosed)
        val late = runCatching { channel.answerRequest(login.id, approve = true) }.exceptionOrNull()
        assertTrue(late.toString(), late is WalletException)
    }

    /** The frame names a TAIRA account while the bridge itself stays on its default network. */
    @Test
    fun anApprovalIsWrittenAsInTheDesktopWallet() {
        val made = app.inner("approval")
        val publicKey = ConnectCrypto.accountPublicKeyFrame(SigningAlgorithm.ED25519, me.text("publicKeyHex").hexToByteArray())
        val frame = ConnectFrameCodec.encodeApproveFrame(
            sessionId, 1, made.text("ciphertext").hexToByteArray(), session.accountId, publicKey, made.text("signature").hexToByteArray(),
        )
        assertEquals(made.text("frame"), frame.toHexString())
    }

    @Test
    fun aRejectedAppLearnsNothing() = runBlocking {
        relay.frames.send(app.text("open").hexToByteArray())
        val channel = service.openConnect(session, app.text("link"))
        channel.answerOffer(approve = false)
        assertTrue((channel.state.value as ConnectState.Closed).rejected)
        assertTrue(relay.sent.isEmpty && relay.isClosed)
    }

    @Test
    fun aLinkForAnotherSessionOrNetworkIsRefused() = runBlocking {
        val link = app.text("link")
        val other = runCatching { service.openConnect(session, link.replace("nonce=AgIC", "nonce=BgIC")) }.exceptionOrNull()
        assertEquals(WalletError.UnreadableCode, (other as WalletException).error)
        val broken = app.text("open").hexToByteArray().also { it[it.size - 1] = 9 }
        relay.frames.send(broken)
        val refused = runCatching { service.openConnect(session, link) }.exceptionOrNull()
        assertEquals(WalletError.InvalidResponse("connect"), (refused as WalletException).error)
        assertTrue(relay.isClosed)
    }

    private fun transaction(authority: String): ByteArray {
        val limit = json("kind" to json("kind" to "nexus", "value" to null), "asset_definition_id" to XOR_ASSET_ID, "max_amount" to "0.01")
        val payload = json(
            "domain" to json("kind" to "network", "value" to networkId.toString()),
            "authority" to authority,
            "creation_time_ms" to System.currentTimeMillis(),
            "time_to_live_ms" to 100_000L,
            "nonce" to 7,
            "fee_payment" to json("payer" to "authority", "value" to json("charge_limits" to listOf(limit), "gas_limit" to null)),
            "metadata" to json("memo" to "tea"),
            "attachments" to null,
        )
        val friend = Answer.rows(asset("account-vectors.json"), "vectors")[1].text("taira")
        return WalletCodec(session.network.addressPrefix).encode(payload, listOf(transfer(authority, friend))).bytes
    }

    /** As [Instructions] writes a transfer. */
    private fun transfer(from: String, to: String): JsonObject =
        json("Transfer" to json("Asset" to json("source" to "$XOR_ASSET_ID#$from", "object" to "1.5", "destination" to to)))
}
