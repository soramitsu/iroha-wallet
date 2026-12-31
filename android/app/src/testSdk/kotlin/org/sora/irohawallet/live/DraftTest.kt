package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.core.model.FeeChargeKind
import org.hyperledger.iroha.sdk.core.model.FeeChargeLimit
import org.hyperledger.iroha.sdk.core.model.FeePaymentIntent
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID

/** What is signed is what was reviewed, whatever the codec or a node answers. */
class DraftTest {
    private val networkId = NetworkId.parse(FakeNode.hash(0x21))
    private val fields = json("authority" to "me", "nonce" to 7L, "metadata" to json("memo" to "tea"), "attachments" to null)
    private val instruction = json("UnregisterCitizen" to json("owner" to "me"))
    private val fee = FeePaymentIntent.authority(listOf(FeeChargeLimit(FeeChargeKind.NEXUS, XOR_ASSET_ID, "0.01")))

    private fun draft(drafted: Drafted = Drafted(instruction), change: (JsonObject) -> JsonObject = { it }) =
        Draft(networkId, fields, drafted, WalletCodec(369, JsonCodec(change)))

    private fun edit(json: JsonObject, name: String, value: Any?) = JsonObject(json.members + (name to exactJson(value)))

    @Test
    fun `the quote names the instructions as Torii reads them`() {
        val body = Writes.sdkJson(draft().reviewed().payload)
        assertEquals(listOf(mapOf("UnregisterCitizen" to mapOf("owner" to "me"))), body["instructions"])
        assertFalse("executable" in body)
        assertTrue("fee_payment" in body)
    }

    @Test
    fun `only the fee differs between the review and the signature`() {
        val draft = draft()
        val first = draft.reviewed()
        val final = draft.approved(fee)
        assertEquals(first.payload.members - "fee_payment", final.payload.members - "fee_payment")
        assertNotEquals(first.payload["fee_payment"], final.payload["fee_payment"])
        assertFalse(first.signingHash.contentEquals(final.signingHash))
        assertArrayEquals("the same bytes each time", final.bytes, draft.approved(fee).bytes)
    }

    @Test
    fun `a part that needs the approval is made once and not before`() {
        var made = 0
        val signed = json("UnregisterCitizen" to json("owner" to "signed"))
        val draft = draft(Drafted(instruction, approved = { made += 1; listOf(signed) }))
        assertEquals(listOf(instruction), draft.reviewed().instructions)
        assertEquals(0, made)
        assertEquals(listOf(signed), draft.approved().instructions)
        assertEquals(listOf(signed), draft.approved(fee).instructions)
        assertEquals(1, made)
    }

    @Test
    fun `a changed field or a wrong hash is never signed`() {
        val changes = listOf<(JsonObject) -> JsonObject>(
            { edit(it, "payload", edit(it["payload"] as JsonObject, "nonce", 8)) },
            { edit(it, "payload", edit(it["payload"] as JsonObject, "gas_limit", 8)) },
            { edit(it, "signing_hash_hex", "01".repeat(32)) },
            { edit(it, "payload_hex", "zz") },
        )
        for (change in changes) {
            val refused = assertThrows(WalletException::class.java) { draft(change = change).reviewed() }
            assertTrue(refused.error is WalletError.InvalidResponse)
        }
    }

    @Test
    fun `the codec's own refusal and a missing codec are both explained`() {
        val refused = assertThrows(WalletException::class.java) { draft(change = { json("error" to "unknown field") }).reviewed() }
        assertEquals(WalletError.InvalidResponse("codec: unknown field"), refused.error)
        val missing = WalletCodec(369) { throw UnsatisfiedLinkError() }
        val absent = assertThrows(WalletException::class.java) { missing.encode(fields, listOf(instruction)) }
        assertEquals(WalletError.NotInThisApp, absent.error)
    }

    @Test
    fun `a transaction made elsewhere is read from its own bytes`() {
        val codec = WalletCodec(369, JsonCodec())
        val made = codec.encode(fields, listOf(instruction))
        val read = codec.decode(made.bytes)
        assertEquals(made.payload, read.payload)
        assertArrayEquals(made.signingHash, read.signingHash)
        val changed = WalletCodec(369, JsonCodec { edit(it, "payload_hex", (it["instructions"] as JsonArray).toJsonBytes().toHexString()) })
        assertThrows(WalletException::class.java) { changed.decode(made.bytes) }
    }
}
