package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.BallotAction
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CaseStatus
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.VoteStatus
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.io.File

/** Reads Torii's own recorded answers, which the SDK keeps for every client. */
class CivicTest {
    private val cases = Answer.of(Json.parse(File("../../iroha/fixtures/governance/account_reads_v1.json").readBytes()), "fixture")
        .rows("cases").associateBy { it.text("name") }

    private fun answer(name: String): Answer = cases.getValue(name).inner("response")

    private fun referendum(name: String) = answer(name).rows("referenda").map(Civic::referendum).single()

    @Test
    fun `an open question keeps the ledger's words, counts and offer`() {
        val question = referendum("own_ballot")
        assertEquals("Keep the park lights on", question.title)
        assertEquals(VoteStatus.Open, question.status)
        assertEquals(Quantity.require("12"), question.aye)
        assertEquals(VoteChoice.Aye, question.ownBallot?.choice)
        assertEquals(BallotAction.Strengthen, question.ballotAction)
        assertEquals(Quantity.require("40"), question.minimumAmount)
        assertEquals(5L, question.minimumDurationBlocks)
        assertNull(question.approved)
        assertEquals(9L, Civic.clock(answer("own_ballot")).height)
    }

    @Test
    fun `a decided question offers nothing`() {
        val question = referendum("decided")
        assertEquals(VoteStatus.Closed, question.status)
        assertEquals(true, question.approved)
        assertNull(question.ballotAction)
    }

    @Test
    fun `a window opens only when the ledger allows a proposal`() {
        val window = Civic.window(answer("creation_open").inner("creation"))
        assertEquals(7L, window?.earliestStart)
        assertEquals(20L, window?.longest)
        assertEquals(160, window?.titleMaxBytes)
    }

    @Test
    fun `a bond held by a vote cannot be released`() {
        val release = answer("bond_held_by_ballot")
        val policy = Answer.of(Json.parse("""{"citizenship_bond_amount":"100","citizenship_asset_id":"asset"}"""), "capabilities")
        val citizenship = Civic.citizenship(release.text("account_id"), policy, release)
        assertTrue(citizenship.isCitizen)
        assertFalse(citizenship.releasable)
        assertEquals(Quantity.require("100"), citizenship.bonded)
        // Another account's citizenship is never shown as this one's.
        assertThrows(WalletException::class.java) { Civic.citizenship("someone else", policy, release) }
    }

    @Test
    fun `an invitation is a duty with its deadline`() {
        val duties = Civic.duties(answer("invited").rows("attempts"))
        assertEquals(0, duties.others)
        val duty = duties.mine.single()
        assertEquals(DutyKind.AnswerInvitation, duty.kind)
        assertEquals(ParliamentBody.RulesCommittee, duty.body)
        assertEquals(21L, duty.deadlineHeight)
    }

    @Test
    fun `an escrow offers only the ledger's moves`() {
        val offer = Civic.case(answer("open_offer").inner("escrow"))
        assertEquals(CaseStatus.Open, offer.status)
        assertEquals(setOf(CaseMove.Accept), offer.moves)
        assertEquals(1, offer.evidenceCount)
        assertNull(offer.role)

        val resolved = Civic.case(answer("own_resolved_escrow").rows("escrows").single())
        assertEquals(CaseStatus.Resolved, resolved.status)
        val ruling = requireNotNull(resolved.ruling)
        assertEquals(resolved.amount, ruling.buyerAmount + ruling.sellerAmount)

        assertTrue(CaseMove.Rule in Civic.case(answer("docket").rows("disputes").single()).moves)
    }

    @Test
    fun `an unknown word is refused rather than guessed`() {
        val changed = Answer.of(
            Json.parse("""{"actions":[{"kind":"SOMETHING_NEW","body":"rules-committee"}],"governance_attempt_id":"a"}"""), "attempts",
        )
        assertThrows(WalletException::class.java) { Civic.duties(listOf(changed)) }
        assertTrue(Answer.of(Json.parse("""{"a":[]}"""), "x").rows("a").isEmpty())
        assertTrue(Json.parse("[]") is JsonArray)
    }

    @Test
    fun `not being a court member is an ordinary answer and other refusals are not`() = runBlocking {
        fun docket(status: Int, code: String) = Civic(
            Torii(FakeNode().json("/v1/gov/court/disputes", """{"code":"$code","message":"m"}""", status), "https://taira.sora.org", {}),
        )
        assertNull(docket(403, "court_permission_required").docket(caller()))
        for ((status, code) in listOf(403 to "forbidden", 500 to "court_permission_required")) {
            assertThrows(WalletException::class.java) { runBlocking { docket(status, code).docket(caller()) } }
        }
        val unknown = assertThrows(WalletException::class.java) {
            runBlocking { docket(403, "canonical_account_not_registered").docket(caller()) }
        }
        assertEquals(WalletError.AccountNotOnLedger, unknown.error)
    }

    @Test
    fun `only the ledger can say an escrow does not exist`() = runBlocking {
        fun lookup(code: String) = Civic(
            Torii(FakeNode().json("/v1/gov/escrows/hash:AB#1", """{"code":"$code","message":"m"}""", 404), "https://taira.sora.org", {}),
        )
        assertNull(lookup("escrow_not_found").case(caller(), "hash:AB#1"))
        assertThrows(WalletException::class.java) { runBlocking { lookup("not_found").case(caller(), "hash:AB#1") } }
        Unit
    }

    @Test
    fun `a page that points to itself is refused`() {
        val page = """{"version":1,"clock":{},"next_cursor":"same","escrows":[]}"""
        val civic = Civic(Torii(FakeNode().json("/v1/gov/escrows", page), "https://taira.sora.org", {}))
        assertThrows(WalletException::class.java) { runBlocking { civic.cases(caller()) } }
    }
}
