package org.sora.irohawallet.live

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.hyperledger.iroha.sdk.connect.ConnectCrypto
import org.hyperledger.iroha.sdk.connect.ConnectDirection
import org.hyperledger.iroha.sdk.connect.ConnectEnvelopeCodec
import org.hyperledger.iroha.sdk.connect.ConnectFrameCodec
import org.hyperledger.iroha.sdk.connect.ConnectProtocolException
import org.hyperledger.iroha.sdk.connect.ConnectRole
import org.hyperledger.iroha.sdk.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.ConnectRequest
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID

/** The app's side of a session against the wallet's, with real encryption and a pretend key. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectSessionTest {
    private val sessionId = ByteArray(32) { 3 }
    private val appKey = ByteArray(32) { 4 }
    private val walletKey = ByteArray(32) { 5 }
    private val networkId = FakeNode.hash(0x21)
    private val codec = WalletCodec(369, JsonCodec())
    private val key = RegisteredKey("ab".repeat(32), 1)
    private val purpose = "market.example/login"

    private inner class Signer : ConnectSigner {
        var registered: suspend () -> RegisteredKey = { key }
        var signed = ArrayList<String>()
        override fun review(payload: ByteArray): ReviewedTransaction {
            val read = codec.decode(payload)
            return ReviewedTransaction(ConnectReview.transaction(read, networkId, "me"), read.signingHash.toHexString())
        }
        override suspend fun registeredKey() = registered()
        override suspend fun signTransaction(payload: ByteArray, approved: ReviewedTransaction, guard: () -> Unit): ByteArray {
            guard()
            signed += approved.hashHex
            return ByteArray(64) { 9 }
        }
        override suspend fun signMessage(purpose: String, message: ByteArray, approved: RegisteredKey, guard: () -> Unit): ByteArray {
            guard()
            signed += purpose
            return ByteArray(64) { 8 }
        }
    }

    private inner class Pair(private val test: TestScope, permissions: ConnectPermissions?) {
        val signer = Signer()
        val sent = ArrayList<ByteArray>()
        var time = 1_000L
        var shown: ConnectRequest? = null
        private var next = 2L
        val wallet = ConnectSession(
            sessionId, appKey.copyOf(), walletKey.copyOf(), permissions, signer, test.backgroundScope, { time }, sent::add, { shown = it },
        )

        fun ask(envelope: (Long) -> ByteArray): Boolean {
            val sequence = next++
            val direction = ConnectDirection.APP_TO_WALLET
            val sealed = ConnectCrypto.encryptEnvelope(envelope(sequence), appKey, sessionId, direction, sequence)
            return wallet.receive(ConnectFrameCodec.encodeCiphertextFrame(sessionId, direction, sequence, sealed)).also { test.runCurrent() }
        }

        fun transaction(payload: ByteArray) = ask { ConnectEnvelopeCodec.encodeSignRequestTxEnvelope(it, payload) }
        fun message(purpose: String, bytes: ByteArray) = ask { ConnectEnvelopeCodec.encodeSignRequestRawEnvelope(it, purpose, bytes) }

        /** What the app reads from the wallet's last frame. */
        fun answer(): ConnectEnvelopeCodec.EnvelopePayload {
            val frame = ConnectFrameCodec.decode(sent.last())
            assertEquals("answers are numbered without gaps", sent.size + 1L, frame.sequence)
            val opened = ConnectCrypto.decryptCiphertext(
                requireNotNull(frame.ciphertext).aead(), walletKey, sessionId, ConnectDirection.WALLET_TO_APP, frame.sequence,
            )
            return ConnectEnvelopeCodec.decodeEnvelope(opened).payload
        }

        fun refusal(): String = (answer() as ConnectEnvelopeCodec.SignResultErrPayload).code
    }

    private fun pair(
        permissions: ConnectPermissions? = ConnectPermissions(listOf("sign_transaction", "sign_raw"), listOf(purpose)),
        test: suspend Pair.() -> Unit,
    ) = runTest { Pair(this, permissions).test() }

    private fun payload(authority: String = "me", network: String = networkId, change: (Map<String, Any?>) -> Map<String, Any?> = { it }): ByteArray {
        val limit = json("kind" to json("kind" to "nexus", "value" to null), "asset_definition_id" to XOR_ASSET_ID, "max_amount" to "0.01")
        val fields = mapOf(
            "domain" to json("kind" to "network", "value" to network),
            "authority" to authority,
            "creation_time_ms" to 1_000L,
            "time_to_live_ms" to 100_000L,
            "nonce" to 7,
            "fee_payment" to json("payer" to "authority", "value" to json("charge_limits" to listOf(limit), "gas_limit" to null)),
            "metadata" to json("memo" to "tea\u202e"),
            "attachments" to null,
        )
        val transfer = json("Transfer" to json("Asset" to json("source" to "$XOR_ASSET_ID#me", "object" to "1.5", "destination" to "shop")))
        return codec.encode(exactJson(change(fields)) as JsonObject, listOf(transfer)).bytes
    }

    @Test
    fun `a transaction is shown completely and signed once after approval`() = pair {
        transaction(payload())
        val asked = requireNotNull(shown)
        val content = asked.content as ConnectContent.Transaction
        assertEquals("Transfer Asset", content.instructions.single().name)
        assertEquals(
            listOf("source" to "$XOR_ASSET_ID#me", "object" to "1.5", "destination" to "shop"), content.instructions.single().fields,
        )
        assertEquals(FeeKind.Network, content.fees.single().kind)
        assertEquals("0.01", content.fees.single().maximum.literal)
        assertEquals("a hidden character is written out", """{"memo":"tea\u202e"}""", content.metadata)
        assertEquals(101_000L, content.expiresAtMs)
        assertTrue("nothing is signed or sent before approval", signer.signed.isEmpty() && sent.isEmpty())

        wallet.answer(asked.id, approve = true)
        assertArrayEquals(ByteArray(64) { 9 }, (answer() as ConnectEnvelopeCodec.SignResultOkPayload).signature())
        assertEquals(listOf(asked.payloadHashHex), signer.signed)
        assertNull(shown)
        val again = runCatching { wallet.answer(asked.id, approve = true) }.exceptionOrNull() as WalletException
        assertEquals(WalletError.ReviewMissing, again.error)
        assertEquals(1, signer.signed.size)
    }

    @Test
    fun `what is not for this wallet or cannot be shown is refused without asking`() = pair {
        val wrong = listOf(
            payload(authority = "friend"), payload(network = FakeNode.hash(0x23)), byteArrayOf(1, 2),
            payload { it + ("attachments" to "x") }, payload { it + ("gas_limit" to 1) }, payload { it + ("metadata" to json("m" to "x".repeat(5000))) },
        )
        for (bytes in wrong) {
            transaction(bytes)
            assertEquals("INVALID_TRANSACTION", refusal())
            assertNull(shown)
        }
        transaction(ByteArray(0))
        assertEquals("INVALID_REQUEST", refusal())
        assertTrue(signer.signed.isEmpty())
    }

    @Test
    fun `an app may ask only for what it was allowed`() {
        pair(permissions = null) {
            transaction(payload())
            assertEquals("PERMISSION_DENIED", refusal())
        }
        pair(ConnectPermissions(listOf("sign_raw"), listOf(purpose, "iroha:torii:canonical-request:v1"))) {
            transaction(payload())
            assertEquals("PERMISSION_DENIED", refusal())
            message("other.example", byteArrayOf(1))
            assertEquals("PERMISSION_DENIED", refusal())
            message("iroha:torii:canonical-request:v1", byteArrayOf(1))
            assertEquals("UNSUPPORTED_DOMAIN_TAG", refusal())
            assertNull(shown)
        }
    }

    @Test
    fun `one request at a time, and a refusal frees the place`() = pair {
        transaction(payload())
        val first = requireNotNull(shown)
        transaction(payload())
        assertEquals("REQUEST_IN_FLIGHT", refusal())
        assertEquals(first, shown)
        wallet.answer(first.id, approve = false)
        assertEquals("USER_REJECTED", refusal())
        transaction(payload())
        val second = requireNotNull(shown)
        time += 3 * 60_000
        val late = runCatching { wallet.answer(second.id, approve = true) }.exceptionOrNull() as WalletException
        assertEquals(WalletError.ReviewExpired, late.error)
        assertEquals("REQUEST_EXPIRED", refusal())
        assertTrue(signer.signed.isEmpty())
    }

    @Test
    fun `a message is signed only with the key the account registered`() = pair {
        message(purpose, "Sign in\nto Hanabi".toByteArray())
        val asked = requireNotNull(shown)
        val content = asked.content as ConnectContent.Message
        assertEquals("Sign in\nto Hanabi", content.text)
        assertEquals(purpose, content.purpose)
        signer.registered = { key.copy(generation = 2) }
        val changed = runCatching { wallet.answer(asked.id, approve = true) }.exceptionOrNull() as WalletException
        assertEquals(WalletError.ContextChanged, changed.error)
        assertEquals("SIGNING_KEY_CHANGED", refusal())

        signer.registered = { throw ConnectRefusal("SIGNING_KEY_REQUIRED", "none") }
        message(purpose, byteArrayOf(-1))
        assertEquals("SIGNING_KEY_REQUIRED", refusal())
        signer.registered = { throw WalletException(WalletError.Offline) }
        message(purpose, byteArrayOf(-1))
        assertEquals("SIGNING_KEY_UNAVAILABLE", refusal())
        assertTrue(signer.signed.isEmpty())

        signer.registered = { key }
        message(purpose, byteArrayOf(-1))
        val bytes = requireNotNull(shown)
        val unread = bytes.content as ConnectContent.Message
        assertNull("bytes that are not text are not shown as text", unread.text)
        assertEquals("ff", unread.previewHex)
        wallet.answer(bytes.id, approve = true)
        assertEquals(listOf(purpose), signer.signed)
    }

    @Test
    fun `a request that arrives while a key is looked up is told to wait, and a closed session answers nothing`() = pair {
        val gate = CompletableDeferred<RegisteredKey>()
        signer.registered = { gate.await() }
        message(purpose, byteArrayOf(1))
        transaction(payload())
        assertEquals("REQUEST_IN_FLIGHT", refusal())
        val before = sent.size
        wallet.close()
        gate.complete(key)
        assertNull(shown)
        assertEquals(before, sent.size)
    }

    @Test
    fun `frames keep their order and their session`() = pair {
        val ping = Answer.of(
            org.hyperledger.iroha.sdk.json.Json.parse(requireNotNull(javaClass.getResource("/connect-frames.json")).readBytes()), "vectors",
        )
        assertThrows(ConnectProtocolException::class.java) { wallet.receive(ping.text("ping").hexToByteArray()) }
        val other = ConnectFrameCodec.encodeRejectFrame(sessionId, 2, 1, "x", "y")
        assertThrows("the wallet's own direction", ConnectProtocolException::class.java) { wallet.receive(other) }
        transaction(payload())
        wallet.answer(requireNotNull(shown).id, approve = false)
        val replayed = ConnectCrypto.encryptEnvelope(
            ConnectEnvelopeCodec.encodeSignRequestTxEnvelope(2, payload()), appKey, sessionId, ConnectDirection.APP_TO_WALLET, 2,
        )
        assertThrows(ConnectProtocolException::class.java) {
            wallet.receive(ConnectFrameCodec.encodeCiphertextFrame(sessionId, ConnectDirection.APP_TO_WALLET, 2, replayed))
        }
        assertThrows(ConnectProtocolException::class.java) { wallet.receive(ByteArray(ConnectWire.MAX_FRAME_BYTES + 1)) }
        assertFalse(ask { ConnectEnvelopeCodec.encodeControlCloseEnvelope(it, ConnectRole.APP, 1000, "done", false) })
    }
}
