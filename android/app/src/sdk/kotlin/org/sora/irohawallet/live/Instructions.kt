package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.text.Normalizer

/** What an action asks of the ledger in readable form, and what a person must see besides the action. */
internal class Drafted(
    val instructions: List<JsonObject>,
    val facts: List<ReviewFact> = emptyList(),
    /** The ledger refuses the instructions after this block. */
    val lastBlock: Long? = null,
    val metadata: JsonObject = json(),
    /** The instructions to sign, when a part of them may only be made after the approval. */
    val approved: (() -> List<JsonObject>)? = null,
) {
    constructor(
        instruction: JsonObject,
        facts: List<ReviewFact> = emptyList(),
        lastBlock: Long? = null,
        metadata: JsonObject = json(),
        approved: (() -> List<JsonObject>)? = null,
    ) : this(listOf(instruction), facts, lastBlock, metadata, approved)
}

/**
 * Transfers and the Parliament and court instructions, as js/electron/civicActions.ts makes them.
 *
 * Everything is made here from the reviewed action, so no bytes drafted by a server are
 * signed. The ledger judges every rule; this only shapes the request.
 */
internal object Instructions {
    fun draft(owner: String, action: WalletAction, random: (Int) -> ByteArray): Drafted = when (action) {
        is WalletAction.Transfer -> Drafted(
            json(
                "Transfer" to json(
                    "Asset" to json(
                        "source" to "${action.assetId}#$owner",
                        "object" to action.amount,
                        "destination" to action.recipient,
                    ),
                ),
            ),
            metadata = action.memo.trim().let { if (it.isEmpty()) json() else json("memo" to it) },
        )
        // The amount is the new total bond, not an increase.
        is WalletAction.BondCitizenship -> drafted("RegisterCitizen", "owner" to owner, "amount" to action.amount)
        WalletAction.LeaveParliament -> drafted("UnregisterCitizen", "owner" to owner)
        is WalletAction.ProposeQuestion -> {
            val id = referendumId(action.title, random(REFERENDUM_SUFFIX_BYTES))
            Drafted(
                json(
                    "CreateCitizenReferendumV1" to json(
                        "referendum_id" to id,
                        "title" to action.title,
                        "question" to action.question,
                        "details_digest" to null,
                        "start_height" to action.startHeight,
                        "end_height" to action.endHeight,
                    ),
                ),
                listOf(ReviewFact.CreatedId(id)),
            )
        }
        is WalletAction.CastBallot -> drafted(
            "CastPlainBallot",
            "referendum_id" to action.referendumId,
            "owner" to owner,
            "amount" to action.amount,
            "duration_blocks" to action.durationBlocks,
            "direction" to when (action.choice) {
                VoteChoice.Aye -> 0
                VoteChoice.Nay -> 1
                VoteChoice.Abstain -> 2
            },
        )
        is WalletAction.StrengthenBallot -> drafted(
            "UpdatePlainConviction",
            "referendum_id" to action.referendumId,
            "owner" to owner,
            "amount" to action.amount,
            "duration_blocks" to action.durationBlocks,
        )
        is WalletAction.AnswerDuty -> drafted(
            "SubmitParliamentLifecycleTransitionV1",
            "governance_attempt_id" to action.duty.attemptId,
            "transition" to transition(action),
        )
        is WalletAction.OpenSale -> {
            val id = HashLiteral.canonicalize(random(HASH_BYTES))
            Drafted(
                json(
                    "OpenAssetEscrow" to json(
                        "escrow_id" to id,
                        "asset_definition" to action.assetId,
                        "amount" to action.amount,
                        "evidence_hashes" to emptyList<String>(),
                    ),
                ),
                listOf(ReviewFact.CreatedId(id)),
            )
        }
        is WalletAction.MoveCase -> move(action)
        else -> throw WalletException(WalletError.NotInThisApp)
    }

    private fun drafted(name: String, vararg fields: Pair<String, Any?>) = Drafted(json(name to json(*fields)))

    private fun transition(action: WalletAction.AnswerDuty): JsonObject {
        val duty = action.duty
        return when (duty.kind) {
            // The ledger decides who is asked. A jury seat is answered like any other.
            DutyKind.AnswerInvitation -> json(
                "transition" to "RecordInvitationResponse",
                "payload" to json(
                    "election_attempt_id" to (duty.electionAttemptId ?: missing()),
                    "body" to (duty.body ?: missing()).wireName,
                    "decision" to json("decision" to if (action.accept) "Accept" else "Decline", "details" to null),
                ),
            )
            DutyKind.RecordAbsence -> json(
                "transition" to "RecordAttemptAbsence",
                "payload" to json("body_instance_id" to instance(duty), "assignment_id" to (duty.assignmentId ?: missing())),
            )
            DutyKind.EndorseFinding -> json(
                "transition" to "EndorsePublicFinding",
                "payload" to json("body_instance_id" to instance(duty), "result_root" to root(action.resultRoot)),
            )
            DutyKind.PrivateBallot -> throw WalletException(WalletError.NotInThisApp)
        }
    }

    private fun instance(duty: Duty): String = duty.bodyInstanceId ?: missing()

    /** The ledger never accepts a root of only zeros. */
    private fun root(hex: String?): List<Int> {
        if (hex == null || !ROOT.matches(hex) || hex.all { it == '0' }) missing()
        return hex.hexToByteArray().map { it.toInt() and 0xff }
    }

    private fun move(action: WalletAction.MoveCase): Drafted {
        val case = "escrow_id" to action.caseId
        val evidence = "evidence_hashes" to action.evidence
        return when (action.move) {
            CaseMove.Accept -> drafted("AcceptAssetEscrow", case)
            CaseMove.MarkPaid -> drafted("MarkEscrowPaymentSent", case)
            CaseMove.Release -> drafted("ReleaseAssetEscrow", case)
            CaseMove.Cancel -> drafted("CancelAssetEscrow", case)
            CaseMove.OpenDispute -> drafted("OpenEscrowDispute", case, evidence)
            CaseMove.Rule -> drafted(
                "ResolveEscrowDispute",
                case,
                "buyer_amount" to (action.buyerAmount ?: missing()),
                "seller_amount" to (action.sellerAmount ?: missing()),
                evidence,
            )
        }
    }

    /**
     * A readable ID that no other question has. The suffix keeps two questions with one title
     * apart, and keeps the ID from looking like a 64-digit proposal ID.
     */
    fun referendumId(title: String, suffix: ByteArray): String {
        val slug = Normalizer.normalize(title, Normalizer.Form.NFKD)
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(REFERENDUM_SLUG)
            .trimEnd('-')
        return "${slug.ifEmpty { "referendum" }}-${suffix.toHexString()}"
    }

    private fun missing(): Nothing = throw WalletException(WalletError.Unexpected)

    private const val REFERENDUM_SUFFIX_BYTES = 6
    private const val REFERENDUM_SLUG = 48
    private const val HASH_BYTES = 32
    private val ROOT = Regex("[0-9a-f]{64}")
}
