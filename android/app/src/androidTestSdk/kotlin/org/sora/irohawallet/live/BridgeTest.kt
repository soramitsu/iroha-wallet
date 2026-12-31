package org.sora.irohawallet.live

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.hyperledger.iroha.sdk.client.PaymentQrV1
import org.hyperledger.iroha.sdk.client.ToriiTransactionCompatibility
import org.hyperledger.iroha.sdk.core.model.Executable
import org.hyperledger.iroha.sdk.core.model.FeePaymentIntent
import org.hyperledger.iroha.sdk.core.model.FeeSponsorProgramId
import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.tx.SignedTransaction
import org.hyperledger.iroha.sdk.tx.SignedTransactionHasher
import org.hyperledger.iroha.sdk.tx.norito.NoritoJavaCodecAdapter
import org.hyperledger.iroha.sdk.tx.norito.SignedTransactionEncoder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.core.ActionOutcome
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.KeystoreVault
import org.sora.irohawallet.core.OfflineEvidenceKind
import org.sora.irohawallet.core.OfflineQuery
import org.sora.irohawallet.core.PaymentRequest
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.core.atMost
import org.sora.irohawallet.live.FakeNode.Companion.block
import org.sora.irohawallet.live.FakeNode.Companion.digest
import org.sora.irohawallet.live.FakeNode.Companion.hash
import org.sora.irohawallet.live.FakeNode.Reply
import java.security.MessageDigest

/** What only a device can show: the native bridge and the Keystore. No request leaves it. */
@RunWith(AndroidJUnit4::class)
class BridgeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val vectors = Json.parseToJsonElement(
        instrumentation.context.assets.open("account-vectors.json").bufferedReader().use { it.readText() },
    ).jsonArray.map { it.jsonObject }
    private val bip39 = Bip39.fromAssets(instrumentation.targetContext)

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    @Test
    fun everyPhraseGivesTheAccountOfTheJsWallet() = runBlocking {
        val service = LiveWalletService(FakeNode(), FakeRelays(), MemoryVault(), bip39, MemoryPins())
        assertTrue(vectors.isNotEmpty())
        for (vector in vectors) {
            val derived = service.derive(vector.text("phrase"))
            assertEquals(vector.text("publicKeyHex"), derived.publicKeyHex)
            assertEquals(vector.text("taira"), derived.accountIds.getValue(WalletNetwork.Taira))
            assertEquals(vector.text("minamoto"), derived.accountIds.getValue(WalletNetwork.Minamoto))
        }
    }

    @Test
    fun theKeystoreVaultKeepsAndForgetsAKey() {
        val vault = KeystoreVault(instrumentation.targetContext)
        val name = "0f".repeat(32)
        val key = ByteArray(32) { it.toByte() }
        try {
            vault.store(name, key)
            assertTrue(vault.contains(name))
            assertArrayEquals(key, vault.use(name) { it.copyOf() })
            var lent: ByteArray? = null
            vault.use(name) { lent = it }
            assertArrayEquals("a lent key is cleared", ByteArray(32), lent)
        } finally {
            java.io.File(instrumentation.targetContext.noBackupFilesDir, "vault/$name").delete()
        }
        assertFalse(vault.contains(name))
    }

    @Test
    fun aTransferIsQuotedReviewedSignedOnceAndProven() = runBlocking {
        val sender = vectors[0]
        val recipient = vectors[1].text("taira")
        val session = WalletSession(WalletNetwork.Taira, sender.text("taira"), sender.text("publicKeyHex"))
        val vault = MemoryVault().apply { store(session.publicKeyHex, sender.text("seedHex").hexToByteArray()) }
        var sent: SignedTransaction? = null
        val node = FakeNode.honest().json("/v1/fees/quote", quote(session.accountId)).json(
            "/v1/node/capabilities",
            """{"data_model_version":${ToriiTransactionCompatibility.EXPECTED_DATA_MODEL_VERSION},"signed_transaction_schema_hash_hex":"${ToriiTransactionCompatibility.EXPECTED_SIGNED_TRANSACTION_SCHEMA_HASH_HEX}"}""",
        ).json("/v1/explorer/blocks/7", block(7, hash(0x71), hash(0x31)))
        node.on("/v1/pipeline/transactions", { request ->
            val signed = SignedTransactionEncoder.decodeVersioned(request.body)
            sent = signed
            accept(node, SignedTransactionHasher.hashHex(signed))
        })
        val service = LiveWalletService(node, FakeRelays(), vault, bip39, MemoryPins(), pause = {})

        val action = WalletAction.Transfer(recipient, XOR_ASSET_ID, Quantity.require("1.000000001"), " For tea ")
        val review = service.prepare(session, action)
        assertEquals("0.01", review.fees.single().maximum.literal)
        assertEquals("1.010000001", review.maximumDebits.single().amount.literal)
        assertNull("nothing is sent before approval", sent)

        val outcome = service.confirm(review.token)
        val hash = SignedTransactionHasher.hashHex(requireNotNull(sent))
        assertTrue(outcome.toString(), outcome is ActionOutcome.Finalized)
        assertEquals(hash, (outcome as ActionOutcome.Finalized).result.hash)
        assertEquals(digest(0x71).toHexString(), outcome.result.blockHash)

        val payload = NoritoJavaCodecAdapter(WalletNetwork.Taira.addressPrefix).decodeTransaction(sent.encodedPayload())
        assertEquals(hash(0x21), payload.networkId.toString())
        assertEquals(session.accountId, payload.authority)
        assertEquals("For tea", payload.metadata.getValue("memo").toString().trim('"'))
        assertEquals(setOf("memo"), payload.metadata.keys)
        assertEquals("0.01", payload.feePayment.chargeLimits.single().maxAmount)
        assertEquals(1, (payload.executable as Executable.Instructions).instructions.size)
        assertTrue("the signature is this wallet's Ed25519 key", Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(session.publicKeyHex.hexToByteArray(), 0))
            val message = IrohaHash.prehash(sent.encodedPayload())
            update(message, 0, message.size)
            verifySignature(sent.signature())
        })

        // Torii reads "instructions" in the quote; "executable" is only the SDK's own name.
        val quoted = node.requests.filter { it.uri.path == "/v1/fees/quote" }.map { Json.parseToJsonElement(it.body.decodeToString()).toString() }
        assertTrue(quoted.isNotEmpty() && quoted.all { "\"instructions\":{\"Instructions\":[\"" in it && "\"executable\"" !in it })

        // Confirming again repeats the answer; it never signs or sends again.
        assertEquals(outcome, service.confirm(review.token))
        assertEquals(1, node.paths().count { it == "/v1/pipeline/transactions" })
    }

    private fun refusal(work: suspend () -> Unit): WalletError =
        assertThrows(WalletException::class.java) { runBlocking { work() } }.error

    private val me = vectors[0]
    private val friend = vectors[1]

    private fun session(network: WalletNetwork = WalletNetwork.Taira) =
        WalletSession(network, me.text(network.name.lowercase()), me.text("publicKeyHex"))

    private fun service(node: FakeNode = FakeNode.honest()): LiveWalletService {
        val vault = MemoryVault().apply { store(me.text("publicKeyHex"), me.text("seedHex").hexToByteArray()) }
        return LiveWalletService(node, FakeRelays(), vault, bip39, MemoryPins(), pause = {})
    }

    @Test
    fun aRecipientIsACanonicalAccountOfThisNetwork() = runBlocking {
        val account = friend.text("taira")
        assertEquals(account, service().resolveRecipient(session(), " $account "))
        assertEquals(
            WalletError.WrongNetwork(WalletNetwork.Taira),
            refusal { service().resolveRecipient(session(), friend.text("minamoto")) },
        )
        val broken = account.dropLast(1) + if (account.last() == 'A') 'B' else 'A'
        for (text in listOf("", "hello", broken, "0x00", account.lowercase())) {
            assertEquals(text, WalletError.InvalidRecipient, refusal { service().resolveRecipient(session(), text) })
        }
        val unknown = refusal { service().resolveRecipient(session(), "nobody@universal") }
        assertTrue(unknown.toString(), unknown is WalletError.AliasNotFound || unknown is WalletError.Refused)
    }

    @Test
    fun aNameIsAskedForWithASignatureAndLeadsToOneAccount() = runBlocking {
        val path = "/v1/aliases/resolve"
        fun answer(alias: String, network: String = "taira") =
            """{"alias":"$alias","account_id":"${friend.text(network)}","source":"world_state"}"""
        val node = FakeNode.honest().json(path, answer("tea@universal"))
        assertEquals(friend.text("taira"), service(node).resolveRecipient(session(), " tea@universal "))
        val asked = node.requests.single { it.uri.path == path }
        assertTrue(asked.headers.keys.any { it.equals("X-Iroha-Signature", true) })

        val missing = FakeNode.honest().json(path, "{}", 404)
        assertEquals(WalletError.AliasNotFound("tea@universal"), refusal { service(missing).resolveRecipient(session(), "tea@universal") })
        // An answer about another name, or an account of another network, never becomes a recipient.
        for (wrong in listOf(answer("rice@universal"), answer("tea@universal", "minamoto"))) {
            refusal { service(FakeNode.honest().json(path, wrong)).resolveRecipient(session(), "tea@universal") }
        }
    }

    @Test
    fun aPaymentRequestSurvivesItsCodeAndStaysOnItsNetwork() = runBlocking {
        val account = me.text("taira")
        val request = PaymentRequest(account, XOR_ASSET_ID, Quantity.require("1.5"), "Tea")
        val code = service().paymentCode(session(), request)
        assertTrue(code.all { it in '0'..'9' })
        assertEquals(request, service().readPaymentCode(session(), code))
        val plain = service().paymentCode(session(), PaymentRequest(account))
        assertEquals(PaymentRequest(account), service().readPaymentCode(session(), plain))

        val other = service(FakeNode.honest(WalletNetwork.Minamoto, genesis = 0x33))
        assertEquals(WalletError.UnreadableCode, refusal { other.readPaymentCode(session(WalletNetwork.Minamoto), code) })
        assertEquals(WalletError.UnreadableCode, refusal { service().readPaymentCode(session(), "123") })
    }

    @Test
    fun aNoteOfTheLongestJapaneseTextFitsIntoACode() = runBlocking {
        val request = PaymentRequest(me.text("taira"), XOR_ASSET_ID, Quantity.require("1.5"), "お茶とお菓子の代金".repeat(5).atMost(PaymentRequest.MAX_NOTE))
        assertEquals(42, request.note?.length)
        assertEquals(request, service().readPaymentCode(session(), service().paymentCode(session(), request)))
    }

    /** iroha/fixtures/sdk/payment_qr_v1.json, which every Iroha SDK is tested with. */
    @Test
    fun paymentCodesAreThoseOfTheOtherSdks() {
        val shared = instrumentation.context.assets.open("payment_qr_v1.json").use {
            Answer.of(org.hyperledger.iroha.sdk.json.Json.parse(it.readBytes()), "fixture")
        }
        val network = Endpoints.networkId(shared.text("networkId"), "fixture")
        val chain = shared.long("chainDiscriminant").toInt()
        val account = shared.text("accountId")
        for (row in shared.rows("valid")) {
            val name = row.text("name")
            val fields = row.inner("fields")
            val expected = listOf("amount", "assetDefinitionId", "description").map { if (it in fields.names) fields.text(it) else null }
            val digits = row.text("digits")
            assertEquals(name, digits, PaymentQrV1.encode(network, chain, account, expected[0], expected[1], expected[2]))
            val read = PaymentQrV1.decode(digits, network, chain)
            assertEquals(name, listOf(account) + expected, listOf(read.accountId, read.amount, read.assetDefinitionId, read.description))
        }
        for (row in shared.rows("invalid")) {
            assertThrows(row.text("name"), IllegalArgumentException::class.java) { PaymentQrV1.decode(row.text("digits"), network, chain) }
        }
    }

    private val evidence = byteArrayOf(0x4e, 0x52, 0x54, 0x30, 1, 2, 3)

    private fun evidenceNode(path: String, status: Int = 200, code: String? = null, type: String = "application/x-norito") =
        FakeNode.honest().on(path, {
            Reply(status, evidence, listOfNotNull(code?.let { "x-iroha-reject-code" to it }).toMap(), type)
        })

    private fun question(kind: OfflineEvidenceKind, epoch: String = "") =
        OfflineQuery(kind, "11".repeat(32), " ${"22".repeat(32)} ", "33".repeat(32), epoch)

    @Test
    fun offlineEvidenceIsTheServersOwnBytesAskedForWithASignature() = runBlocking {
        for ((kind, tail) in listOf(
            OfflineEvidenceKind.LoadFinality to "finality",
            OfflineEvidenceKind.LoadEpoch to "epochs/7",
            OfflineEvidenceKind.LedgerFinality to "finality",
            OfflineEvidenceKind.LedgerEpoch to "epochs/7",
        )) {
            val isLoad = kind == OfflineEvidenceKind.LoadFinality || kind == OfflineEvidenceKind.LoadEpoch
            val path = (if (isLoad) LOADS else LEDGER) + "/$tail"
            val node = evidenceNode(path)
            val found = service(node).offlineEvidence(session(), question(kind, "7"))
            assertArrayEquals(evidence, found.bytes)
            assertEquals(MessageDigest.getInstance("SHA-256").digest(evidence).toHexString(), found.sha256Hex)
            val asked = node.requests.single { it.uri.path == path }
            assertTrue(asked.headers.keys.any { it.equals("X-Iroha-Signature", true) })
        }
    }

    @Test
    fun missingOrMistypedEvidenceIsNeverShownAsSome() {
        val finality = "$LEDGER/finality"
        val ledger = question(OfflineEvidenceKind.LedgerFinality)
        fun failure(node: FakeNode, query: OfflineQuery = ledger) = refusal { service(node).offlineEvidence(session(), query) }
        val missing = failure(evidenceNode(finality, 404, "kagemusha_ledger_entry_not_committed"))
        assertEquals(404, (missing as WalletError.Refused).status)
        val later = failure(evidenceNode(finality, 503, "kagemusha_ledger_finality_unavailable"))
        assertEquals(503, (later as WalletError.Refused).status)
        assertTrue(failure(evidenceNode(finality, type = "application/json")) is WalletError.InvalidResponse)
        // What was typed is checked before anything is asked.
        val node = evidenceNode("$LEDGER/epochs/1")
        for (typed in listOf("", "1", "-3", "seven", "9".repeat(30))) {
            assertTrue(typed, failure(node, question(OfflineEvidenceKind.LedgerEpoch, typed)) is WalletError.InvalidResponse)
        }
        assertTrue(failure(node, ledger.copy(walletId = "../admin")) is WalletError.InvalidResponse)
        assertFalse(node.paths().any { "kagemusha" in it })
    }

    @Test
    fun anotherAccountCannotPayTheFee() {
        val sponsored = FeePaymentIntent.sponsor(FeeSponsorProgramId(me.text("taira"), "program"), 1, emptyList())
        assertEquals(WalletError.FeePayerChanged, refusal { Writes.feeQuote(sponsored) })
    }

    private fun quote(accountId: String): String {
        val limit = """{"kind":{"kind":"nexus","value":null},"asset_definition_id":"$XOR_ASSET_ID","max_amount":"0.01"}"""
        return """{"intent":{"payer":"authority","value":{"charge_limits":[$limit],"gas_limit":null}},""" +
            """"observation":{"ledger_time_ms":42,"next_block_height":7,"route_dataspace_id":0},"components":[$limit],"capacities":[],""" +
            """"decision":{"status":"accepted","value":{"debit_source":{"kind":"account","value":"$accountId"},"program_revision":null}}}"""
    }

    private fun accept(node: FakeNode, hash: String): Reply {
        val literal = org.hyperledger.iroha.sdk.core.util.HashLiteral.canonicalize(hash.hexToByteArray())
        node.json(
            "/v1/pipeline/transactions/status",
            """{"hash":"$hash","scope":"global","resolved_from":"state","status":{"kind":"Applied","block_height":7}}""",
        ).json(
            "/v1/explorer/transactions/$hash",
            """{"hash":"$literal","block":7,"status":"Committed","rejection_reason":null}""",
        )
        return Reply(202, "{}", mapOf("x-iroha-entrypoint-hash" to hash, "x-iroha-signed-transaction-hash" to hash))
    }

    private companion object {
        val LOADS = "/v1/kagemusha/${"11".repeat(32)}/wallets/${"22".repeat(32)}/loads/${"33".repeat(32)}"
        val LEDGER = "/v1/kagemusha/${"11".repeat(32)}/wallets/${"22".repeat(32)}/ledger/${"33".repeat(32)}"
    }
}
