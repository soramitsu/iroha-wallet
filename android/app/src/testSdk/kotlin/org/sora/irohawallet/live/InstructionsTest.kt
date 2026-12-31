package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.CloudStorage
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import java.io.File

/** The exact instruction behind every button. The device tests give these to the real codec. */
class InstructionsTest {
    private val one = Quantity.require("1.5")

    private fun draft(action: WalletAction) = Instructions.draft("me", action) { size -> ByteArray(size) { 0xab.toByte() } }

    private fun check(expected: String, action: WalletAction) =
        assertEquals(expected, instruction(action).toJsonString())

    private fun instruction(action: WalletAction) = draft(action).instructions.single()

    private fun refusal(action: WalletAction): WalletError =
        assertThrows(WalletException::class.java) { draft(action) }.error

    @Test
    fun `a transfer moves the exact amount and carries only its memo`() {
        val transfer = WalletAction.Transfer("friend", "asset", one, " tea ")
        check("""{"Transfer":{"Asset":{"source":"asset#me","object":"1.5","destination":"friend"}}}""", transfer)
        assertEquals("""{"memo":"tea"}""", draft(transfer).metadata.toJsonString())
        assertEquals("{}", draft(transfer.copy(memo = " ")).metadata.toJsonString())
    }

    @Test
    fun `citizenship is joined with the whole bond and left without an amount`() {
        check("""{"RegisterCitizen":{"owner":"me","amount":"100"}}""", WalletAction.BondCitizenship("asset", Quantity.require("100"), one))
        check("""{"UnregisterCitizen":{"owner":"me"}}""", WalletAction.LeaveParliament)
    }

    @Test
    fun `a ballot keeps its side and a stronger one never names a side`() {
        for ((choice, code) in listOf(VoteChoice.Aye to 0, VoteChoice.Nay to 1, VoteChoice.Abstain to 2)) {
            check(
                """{"CastPlainBallot":{"referendum_id":"r","owner":"me","amount":"1.5","duration_blocks":5,"direction":$code}}""",
                WalletAction.CastBallot("r", null, choice, "asset", one, 5),
            )
        }
        check(
            """{"UpdatePlainConviction":{"referendum_id":"r","owner":"me","amount":"1.5","duration_blocks":5}}""",
            WalletAction.StrengthenBallot("r", null, "asset", one, Quantity.ZERO, 5),
        )
    }

    @Test
    fun `a new question gets a readable ID that the review shows`() {
        val drafted = draft(WalletAction.ProposeQuestion("Café & park lights!", "Keep them?", 7, 20))
        val id = "cafe-park-lights-abababababab"
        assertEquals(listOf(ReviewFact.CreatedId(id)), drafted.facts)
        assertEquals(
            """{"CreateCitizenReferendumV1":{"referendum_id":"$id","title":"Café & park lights!","question":"Keep them?",""" +
                """"details_digest":null,"start_height":7,"end_height":20}}""",
            drafted.instructions.single().toJsonString(),
        )
        assertEquals("referendum-0102", Instructions.referendumId("公園の灯り", byteArrayOf(1, 2)))
        val long = Instructions.referendumId("a".repeat(47) + " b", byteArrayOf(1))
        assertEquals("a".repeat(47) + "-01", long)
    }

    private val invitation = Duty(DutyKind.AnswerInvitation, ParliamentBody.RulesCommittee, "attempt", "election", null, null, 21)

    @Test
    fun `an invitation is answered for its own body`() {
        fun answer(decision: String) = """{"SubmitParliamentLifecycleTransitionV1":{"governance_attempt_id":"attempt","transition":""" +
            """{"transition":"RecordInvitationResponse","payload":{"election_attempt_id":"election","body":"rules-committee",""" +
            """"decision":{"decision":"$decision","details":null}}}}}"""
        check(answer("Accept"), WalletAction.AnswerDuty(invitation, accept = true))
        check(answer("Decline"), WalletAction.AnswerDuty(invitation, accept = false))
    }

    @Test
    fun `a jury seat is taken and declined as in the desktop wallet`() {
        val file = File("src/androidTestSdk/assets/instruction-vectors.json").readText()
        val vectors = Answer.of(Json.parse(file), "vectors").inner("instructions")
        val seat = Duty(
            DutyKind.AnswerInvitation, ParliamentBody.PolicyJury, "a1".repeat(32), "b3".repeat(32), null, null, null,
        )
        for ((name, accept) in listOf("invitation_accept" to true, "invitation_decline" to false)) {
            assertEquals(name, vectors.inner(name).json("json"), instruction(WalletAction.AnswerDuty(seat, accept)))
        }
    }

    @Test
    fun `every body that asks can be answered`() {
        for (body in ParliamentBody.entries) {
            for (accept in listOf(true, false)) {
                val answer = instruction(WalletAction.AnswerDuty(invitation.copy(body = body), accept)).toString()
                assertTrue(answer, "\"body\":\"${body.wireName}\"" in answer)
            }
        }
    }

    @Test
    fun `a private ballot cannot be joined or left here`() {
        for (accept in listOf(true, false)) {
            val ballot = invitation.copy(kind = DutyKind.PrivateBallot, body = ParliamentBody.PolicyJury)
            assertEquals(WalletError.NotInThisApp, refusal(WalletAction.AnswerDuty(ballot, accept)))
        }
    }

    @Test
    fun `a finding is endorsed by its exact reference`() {
        val duty = Duty(DutyKind.EndorseFinding, ParliamentBody.ReviewPanel, "attempt", null, "instance", null, 21)
        val root = "ff00" + "01".repeat(30)
        val drafted = draft(WalletAction.AnswerDuty(duty, true, root)).instructions.single().toJsonString()
        assertTrue(drafted, """"payload":{"body_instance_id":"instance","result_root":[255,0,1,1""" in drafted)
        for (wrong in listOf(null, "", "00".repeat(32), root.uppercase(), root.drop(2))) {
            assertEquals(WalletError.Unexpected, refusal(WalletAction.AnswerDuty(duty, true, wrong)))
        }
    }

    @Test
    fun `an absence names the seat`() = check(
        """{"SubmitParliamentLifecycleTransitionV1":{"governance_attempt_id":"attempt","transition":""" +
            """{"transition":"RecordAttemptAbsence","payload":{"body_instance_id":"instance","assignment_id":"seat"}}}}""",
        WalletAction.AnswerDuty(Duty(DutyKind.RecordAbsence, null, "attempt", null, "instance", "seat", null), true),
    )

    @Test
    fun `an escrow gets a new ID and each move is its own instruction`() {
        val sale = draft(WalletAction.OpenSale("asset", one))
        val id = (sale.facts.single() as ReviewFact.CreatedId).id
        assertTrue(id, Regex("hash:[0-9A-F]{64}#[0-9A-F]{4}").matches(id))
        assertEquals(
            """{"OpenAssetEscrow":{"escrow_id":"$id","asset_definition":"asset","amount":"1.5","evidence_hashes":[]}}""",
            sale.instructions.single().toJsonString(),
        )
        check("""{"AcceptAssetEscrow":{"escrow_id":"e"}}""", WalletAction.MoveCase("e", CaseMove.Accept))
        check("""{"MarkEscrowPaymentSent":{"escrow_id":"e"}}""", WalletAction.MoveCase("e", CaseMove.MarkPaid))
        check("""{"ReleaseAssetEscrow":{"escrow_id":"e"}}""", WalletAction.MoveCase("e", CaseMove.Release))
        check("""{"CancelAssetEscrow":{"escrow_id":"e"}}""", WalletAction.MoveCase("e", CaseMove.Cancel))
        check(
            """{"OpenEscrowDispute":{"escrow_id":"e","evidence_hashes":["h"]}}""",
            WalletAction.MoveCase("e", CaseMove.OpenDispute, listOf("h")),
        )
        check(
            """{"ResolveEscrowDispute":{"escrow_id":"e","buyer_amount":"1.5","seller_amount":"0","evidence_hashes":[]}}""",
            WalletAction.MoveCase("e", CaseMove.Rule, buyerAmount = one, sellerAmount = Quantity.ZERO),
        )
        assertEquals(WalletError.Unexpected, refusal(WalletAction.MoveCase("e", CaseMove.Rule, buyerAmount = one)))
    }

    @Test
    fun `a lease is signed for its own terms only after the approval`() {
        val query = CloudLeaseQuery("openai/gpt-oss", "0123456789abcdef0123456789abcdef01234567", CloudStorage.Warm, 168)
        val key = "ab".repeat(32)
        val vault = MemoryVault().apply { store(key, ByteArray(32) { 7 }) }
        val drafted = Leases.draft(
            WalletAction.JoinCloudLease(query, "service", "asset", one),
            WalletSession(WalletNetwork.Taira, "me", key),
            WalletCodec(369, JsonCodec()),
            VaultKey(vault, key),
        )
        val terms = """"service_name":"service","apartment_name":null,"""
        val price = """"lease_term_ms":604800000,"lease_asset_definition_id":"asset","base_fee":"1.5""""
        val source = """{"repo_id":"openai/gpt-oss",%s:"${query.revision}","""
        fun instruction(signature: String) = """{"JoinSoracloudHfSharedLease":${source.format("\"resolved_revision\"")}$terms""" +
            """"storage_class":{"type":"Warm","value":null},$price,""" +
            """"provenance":{"signer":"ed0120${key.uppercase()}","signature":"$signature"}}}"""
        assertEquals(instruction("01".repeat(64)), drafted.instructions.single().toJsonString())

        val signed = """${source.format("\"revision\"")}$terms"storage_class":"Warm",$price}"""
        val signature = Ed25519.sign(ByteArray(32) { 7 }, signed.toByteArray()).toHexString().uppercase()
        assertEquals(instruction(signature), requireNotNull(drafted.approved).invoke().single().toJsonString())
    }
}
