package org.sora.irohawallet.live

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.CloudStorage
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.HostedMeeting
import org.sora.irohawallet.core.MeetingPlan
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID
import java.security.SecureRandom

/** The shared Rust codec itself, on what the app gives it. */
@RunWith(AndroidJUnit4::class)
class CodecTest {
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private val codec = WalletCodec(WalletNetwork.Taira.addressPrefix)
    private val accounts = Answer.rows(Json.parse(asset("account-vectors.json")), "accounts")
    private val me = accounts[0].text("taira")
    private val friend = accounts[1].text("taira")

    private fun asset(name: String): ByteArray = assets.open(name).use { it.readBytes() }

    @Test
    fun everyInstructionSurvivesItsWireForm() {
        val hash = "01".repeat(32)
        val invitation = Duty(DutyKind.AnswerInvitation, ParliamentBody.RulesCommittee, hash, hash, null, null, 21)
        val seat = Duty(DutyKind.RecordAbsence, null, hash, null, hash, hash, null)
        val amount = Quantity.require("1.000000001")
        val case = (Instructions.draft(me, WalletAction.OpenSale(XOR_ASSET_ID, amount)) { ByteArray(it) { 5 } })
        val caseId = Answer.of(case.instructions.single(), "sale").inner("OpenAssetEscrow").text("escrow_id")
        val actions = listOf(
            WalletAction.Transfer(friend, XOR_ASSET_ID, amount, "tea"),
            WalletAction.BondCitizenship(XOR_ASSET_ID, Quantity.require("100"), Quantity.ZERO),
            WalletAction.LeaveParliament,
            WalletAction.ProposeQuestion("Park lights", "Keep the park lights on?", 7, 20),
            WalletAction.CastBallot("park-lights", null, VoteChoice.Abstain, XOR_ASSET_ID, amount, 5),
            WalletAction.StrengthenBallot("park-lights", null, XOR_ASSET_ID, amount, Quantity.ZERO, 5),
            WalletAction.AnswerDuty(invitation, accept = true),
            WalletAction.AnswerDuty(invitation.copy(body = ParliamentBody.PolicyJury), accept = false),
            WalletAction.AnswerDuty(seat, accept = true),
            WalletAction.AnswerDuty(seat.copy(kind = DutyKind.EndorseFinding), accept = true, resultRoot = "ab".repeat(32)),
            WalletAction.OpenSale(XOR_ASSET_ID, amount),
        ) + CaseMove.entries.map { move ->
            val half = Quantity.require("0.5").takeIf { move == CaseMove.Rule }
            WalletAction.MoveCase(caseId, move, buyerAmount = half, sellerAmount = half)
        }
        for (action in actions) {
            val drafted = Instructions.draft(me, action) { size -> ByteArray(size) { 5 } }
            val made = codec.encode(payload(drafted.metadata), drafted.instructions)
            assertEquals(action.toString(), drafted.instructions, made.instructions)
            val read = codec.decode(made.bytes)
            assertEquals(action.toString(), drafted.instructions, read.instructions)
            assertArrayEquals(made.signingHash, read.signingHash)
        }
    }

    private fun payload(metadata: JsonObject = json()) = json(
        "domain" to json("kind" to "network", "value" to FakeNode.hash(0x21)),
        "authority" to me,
        "creation_time_ms" to 1_800_000_000_000L,
        "time_to_live_ms" to Writes.LIFETIME_MS,
        "nonce" to 7,
        "fee_payment" to json("payer" to "authority", "value" to json("charge_limits" to emptyList<Any>(), "gas_limit" to null)),
        "metadata" to metadata,
        "attachments" to null,
    )

    @Test
    fun aLeaseSignatureCoversTheBytesTheLedgerChecks() {
        val joins = Answer.of(Json.parse(asset("provenance-vectors.json")), "vectors").rows("lease_joins")
        assertTrue(joins.isNotEmpty())
        for (join in joins) assertEquals(join.text("payload_hex"), codec.leaseProvenance(join.json("payload")).toHexString())

        // The app's own terms are the same bytes, and its signature is over them.
        val join = joins.first { it.inner("payload").textOrNull("apartment_name") == null }
        val terms = join.inner("payload")
        val hours = terms.long("lease_term_ms") / 3_600_000
        val storage = CloudStorage.valueOf(terms.text("storage_class"))
        val action = WalletAction.JoinCloudLease(
            CloudLeaseQuery(terms.text("repo_id"), terms.text("revision"), storage, hours),
            terms.text("service_name"), terms.text("lease_asset_definition_id"), terms.quantity("base_fee"),
        )
        val key = accounts[0].text("publicKeyHex")
        val vault = MemoryVault().apply { store(key, accounts[0].text("seedHex").hexToByteArray()) }
        val drafted = Leases.draft(action, WalletSession(WalletNetwork.Taira, me, key), codec, VaultKey(vault, key))
        val signed = requireNotNull(drafted.approved).invoke()
        val provenance = Answer.of(signed.single(), "join").inner("JoinSoracloudHfSharedLease").inner("provenance")
        val covered = join.text("payload_hex").hexToByteArray()
        assertTrue(Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(key.hexToByteArray(), 0))
            update(covered, 0, covered.size)
            verifySignature(provenance.text("signature").lowercase().hexToByteArray())
        })
        assertEquals(signed, codec.encode(payload(), signed).instructions)
        // The fee is quoted with a placeholder, which must be no smaller.
        val quoted = codec.encode(payload(), drafted.instructions)
        assertEquals(quoted.bytes.size, codec.encode(payload(), signed).bytes.size)
    }

    @Test
    fun stakingFramesAreReadAsTheLedgerWritesThem() {
        val frames = asset("preparation_v1.tsv").decodeToString().lines().filter { it.isNotBlank() && !it.startsWith("#") }
            .associate { line -> line.split('\t').let { it[0] to it[1].hexToByteArray() } }
        val responses = frames.filterKeys { it.endsWith("_response") }
        assertTrue(responses.isNotEmpty())
        for ((name, frame) in responses) {
            val answer = codec.stakingPreparation(frame)
            val request = frames.getValue(name.replace("_response", "_request"))
            assertArrayEquals(name, request, codec.stakingRequest(answer.json("request")))
            assertEquals(name, XOR_ASSET_ID, answer.text("xor_asset_definition_id"))
            assertTrue(name, answer.inner("plan").inner("value").long("valid_until_height") > answer.long("observed_height"))
        }
    }

    @Test
    fun toriisSubscriptionDraftsReadAsInTheDesktopWallet() {
        val recorded = Json.parse(asset("subscriptions.json")) as JsonObject
        for ((frame, entry) in (recorded["instructions"] as JsonObject).members) {
            val expected = Answer.of(entry, "recorded")
            val instruction = codec.decodeInstruction(expected.text("wire_id"), frame)
            assertEquals(expected.json("instruction"), instruction)
            // Signing starts from the readable form, so that has to give the same instruction again.
            assertEquals(listOf(instruction), codec.encode(payload(), listOf(instruction)).instructions)
        }
        for ((action, summary) in (recorded["triggers"] as JsonObject).members) {
            assertEquals(summary, codec.subscriptionTrigger(action))
        }
    }

    @Test
    fun meetingsKeepTheirMeaning() {
        val random = { size: Int -> ByteArray(size).also(SecureRandom()::nextBytes) }
        val now = 1_800_000_000_000L
        val meeting = Kaigi.host(MeetingPlan("Festival", "Hanako", now, "v=0"), now, random)
        val drafts = listOf(
            Kaigi.start(me, meeting, random),
            Drafted(json("Kaigi" to json("JoinKaigi" to membership(meeting, "participant" to me)))),
            Drafted(json("Kaigi" to json("EndKaigi" to membership(meeting, "ended_at_ms" to now)))),
        )
        for (draft in drafts) {
            val written = codec.encode(payload(), draft.instructions)
            assertEquals(draft.instructions, written.instructions)
            assertEquals(draft.instructions, codec.decode(written.bytes).instructions)
        }
    }

    private fun membership(meeting: HostedMeeting, own: Pair<String, Any?>): JsonObject {
        val (domain, name) = meeting.invite.callId.split(':')
        val id = json("domain_id" to domain, "call_name" to name)
        return json("call_id" to id, own, "commitment" to null, "nullifier" to null, "roster_root" to null, "proof" to null)
    }

    /** design/instruction-vectors.json, written by the desktop wallet's own builders. */
    private val desktop = Answer.of(Json.parse(asset("instruction-vectors.json")), "vectors").inner("instructions")

    private fun encoded(instruction: JsonObject): Answer {
        val request = json(
            "op" to "encode_instruction",
            "network_prefix" to WalletNetwork.Taira.addressPrefix,
            "instruction" to instruction,
        )
        return Answer.of(Json.parse(WalletCodecNative.call(request.toString().toByteArray())), "codec")
    }

    @Test
    fun everyInstructionHasTheBytesOfTheDesktopWallet() {
        assertEquals(22, desktop.names.size)
        for (name in desktop.names) {
            val vector = desktop.inner(name)
            val answer = encoded(vector.json("json"))
            assertEquals(name, vector.text("frameHex"), answer.text("frame_hex"))
            assertEquals(name, vector.json("json"), codec.decodeInstruction(answer.text("wire_id"), vector.text("frameHex")))
        }
    }

    @Test
    fun everyInstructionHasTheWireNameOfTheDesktopWallet() {
        val different = desktop.names.mapNotNull { name ->
            val ours = encoded(desktop.inner(name).json("json")).text("wire_id")
            val theirs = desktop.inner(name).text("wireId")
            "$name: desktop $theirs, Android $ours".takeIf { ours != theirs }
        }
        assertEquals(emptyList<String>(), different)
    }

    @Test
    fun theAppAsksForTheSameInstructionsAsTheDesktopWallet() {
        val hash = { byte: String -> byte.repeat(32) }
        val ballotId = "fund-the-archive-070707070707"
        val caseId = "hash:${hash("07")}#C7C7"
        val evidence = listOf(FakeNode.hash(0x01), FakeNode.hash(0x02))
        val invitation = Duty(DutyKind.AnswerInvitation, ParliamentBody.PolicyJury, hash("a1"), hash("b3"), null, null, null)
        val seat = Duty(DutyKind.RecordAbsence, null, hash("a1"), null, hash("c3"), hash("d5"), null)
        val ten = Quantity.require("10")
        fun ballot(choice: VoteChoice) = WalletAction.CastBallot(ballotId, null, choice, XOR_ASSET_ID, ten, 3_600)
        fun move(move: CaseMove) = WalletAction.MoveCase(caseId, move)
        val actions = mapOf(
            "transfer" to WalletAction.Transfer(friend, XOR_ASSET_ID, Quantity.require("12.75")),
            "citizenship_bond" to WalletAction.BondCitizenship(XOR_ASSET_ID, Quantity.require("150.5"), Quantity.ZERO),
            "citizenship_release" to WalletAction.LeaveParliament,
            "referendum_create" to
                WalletAction.ProposeQuestion("Fund the archive", "記録保管所に資金を出しますか?", 120_000, 180_000),
            "ballot_cast_aye" to ballot(VoteChoice.Aye),
            "ballot_cast_nay" to ballot(VoteChoice.Nay),
            "ballot_cast_abstain" to ballot(VoteChoice.Abstain),
            "ballot_raise" to WalletAction.StrengthenBallot(ballotId, null, XOR_ASSET_ID, Quantity.require("25"), ten, 7_200),
            "invitation_accept" to WalletAction.AnswerDuty(invitation, accept = true),
            "invitation_decline" to WalletAction.AnswerDuty(invitation, accept = false),
            "absence_record" to WalletAction.AnswerDuty(seat, accept = true),
            "finding_endorse" to WalletAction.AnswerDuty(seat.copy(kind = DutyKind.EndorseFinding), accept = true, hash("e7")),
            "escrow_open" to WalletAction.OpenSale(XOR_ASSET_ID, Quantity.require("40.25")),
            "escrow_accept" to move(CaseMove.Accept),
            "escrow_payment_sent" to move(CaseMove.MarkPaid),
            "escrow_release" to move(CaseMove.Release),
            "escrow_cancel" to move(CaseMove.Cancel),
            "dispute_open" to move(CaseMove.OpenDispute).copy(evidence = evidence),
            "dispute_rule" to move(CaseMove.Rule)
                .copy(evidence = evidence, buyerAmount = Quantity.require("30.25"), sellerAmount = ten),
        )
        for ((name, action) in actions) {
            val ours = Instructions.draft(me, action) { size -> ByteArray(size) { 7 } }.instructions.single()
            assertEquals(name, desktop.inner(name).json("json"), ours)
            assertEquals(name, desktop.inner(name).text("frameHex"), encoded(ours).text("frame_hex"))
        }
        // Meetings are compared in KaigiTest.
        assertEquals(setOf("kaigi_create", "kaigi_join", "kaigi_end"), desktop.names - actions.keys)
    }

    @Test
    fun whatTheCodecDoesNotKnowIsRefused() {
        val unknown = json("UnregisterCitizen" to json("owner" to me, "more" to 1))
        for (instruction in listOf(unknown, json("NoSuchInstruction" to json()))) {
            val refused = assertThrows(WalletException::class.java) { codec.encode(payload(), listOf(instruction)) }
            assertTrue(refused.error is WalletError.InvalidResponse)
        }
        assertThrows(WalletException::class.java) { codec.decode(byteArrayOf(1, 2, 3)) }
        assertThrows(WalletException::class.java) { codec.subscriptionTrigger("AQID") }
    }
}
