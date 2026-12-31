package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.client.transport.TransportRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.FinalizedAction
import org.sora.irohawallet.core.LedgerVerdict
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.live.FakeNode.Companion.block
import org.sora.irohawallet.live.FakeNode.Companion.digest
import org.sora.irohawallet.live.FakeNode.Companion.hash
import org.sora.irohawallet.live.FakeNode.Reply

class FinalityTest {
    private val transaction = digest(0x61).toHexString()
    private var time = 0L

    private fun status(kind: String, from: String = "state", block: Long? = 7) = Reply(
        200,
        """{"hash":"$transaction","scope":"global","resolved_from":"$from",""" +
            """"status":{"kind":"$kind"${block?.let { ""","block_height":$it""" }.orEmpty()}}}""",
    )

    private fun detail(status: String = "Committed", block: Int = 7, rejection: String = "null", hash: String = hash(0x61)) =
        """{"authority":"a","hash":"$hash","block":$block,"created_at":"t","executable":"Instructions","status":"$status",""" +
            """"rejection_reason":$rejection,"executable_payload":null,"metadata":{},"nonce":1,"signature":"s","time_to_live":{"ms":1}}"""

    private fun node(vararg statuses: Reply) = FakeNode()
        .on(STATUS, *Array(statuses.size) { at -> { _: TransportRequest -> statuses[at] } })
        .json(TRANSACTION, detail())
        .json("/v1/explorer/blocks/7", block(7, hash(0x71), hash(0x31)))

    private fun verdict(node: FakeNode): LedgerVerdict = runBlocking {
        Finality(Torii(node, "https://taira.sora.org", {}), { time += it }, { time }).verdict(caller(), transaction, 10_000)
    }

    private fun failure(node: FakeNode): WalletError =
        assertThrows(WalletException::class.java) { verdict(node) }.error

    @Test
    fun `success needs the block and a second look`() {
        val node = node(status("Queued", "queue", null), status("Committed"), status("Applied"))
        assertEquals(LedgerVerdict.Final(FinalizedAction(transaction, 7, digest(0x71).toHexString())), verdict(node))
        assertEquals(2, node.paths().count { it == "/v1/explorer/blocks/7" })
        // Explorer reads are signed with the key named; the public status read is not.
        val signed = node.requests.first { it.uri.path == TRANSACTION }.headers
        assertTrue(signed.keys.any { it.equals("X-Iroha-Public-Key", ignoreCase = true) })
        assertTrue(node.requests.first { it.uri.path == STATUS }.headers.keys.none { it.startsWith("X-Iroha") })
    }

    @Test
    fun `committed alone is not final`() = assertEquals(WalletError.TimedOut, failure(node(status("Committed"))))

    @Test
    fun `applied from a cache is not believed`() {
        assertTrue(failure(node(status("Applied", "cache"))) is WalletError.InvalidResponse)
        assertTrue(failure(node(status("Applied", block = null))) is WalletError.InvalidResponse)
    }

    @Test
    fun `evidence about something else is not believed`() {
        val applied = status("Applied")
        assertTrue(failure(node(applied).json(TRANSACTION, detail(hash = hash(0x63)))) is WalletError.InvalidResponse)
        assertTrue(failure(node(applied).json(TRANSACTION, detail(block = 8))) is WalletError.InvalidResponse)
        assertTrue(failure(node(applied).json(TRANSACTION, detail(status = "Rejected"))) is WalletError.InvalidResponse)
        assertTrue(failure(node(applied, status("Applied", block = 8))) is WalletError.InvalidResponse)
        val changing = node(applied).on(
            "/v1/explorer/blocks/7",
            { Reply(200, block(7, hash(0x71), hash(0x31))) },
            { Reply(200, block(7, hash(0x73), hash(0x31))) },
        )
        assertTrue(failure(changing) is WalletError.InvalidResponse)
    }

    @Test
    fun `a rejection brings the ledger's reason`() {
        val node = node(status("Rejected")).json(TRANSACTION, detail("Rejected", rejection = """{"reason":"Validation","message":"Not enough"}"""))
        assertEquals(LedgerVerdict.Refused("Not enough"), verdict(node))
        assertEquals(LedgerVerdict.Refused(null), verdict(node(status("Expired", "queue", null)).json(TRANSACTION, "{}", 404)))
    }

    @Test
    fun `a lost connection is tried again`() {
        val node = node().on(STATUS, { throw java.io.IOException() }, { status("Applied") })
        assertTrue(verdict(node) is LedgerVerdict.Final)
    }

    private companion object {
        const val STATUS = "/v1/pipeline/transactions/status"
        val TRANSACTION = "/v1/explorer/transactions/${digest(0x61).toHexString()}"
    }
}
