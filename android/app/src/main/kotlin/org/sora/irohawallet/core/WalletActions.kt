package org.sora.irohawallet.core

/** Everything a person can ask the ledger to do. Amounts are exact and IDs are canonical. */
sealed interface WalletAction {
    val ability: Ability

    /** What leaves the wallet through the action itself, before the network fee. */
    val debit: Debit? get() = null

    data class Transfer(val recipient: String, val assetId: String, val amount: Quantity, val memo: String = "") :
        WalletAction {
        override val ability get() = Ability.Transfer
        override val debit get() = Debit(assetId, amount)
    }

    /** The validator's terms are part of what is approved: a change of them needs a new review. */
    data class Stake(
        val validator: String,
        val laneId: Long,
        val amount: Quantity,
        val peerId: String,
        val commissionBasisPoints: Int?,
    ) : WalletAction {
        override val ability get() = Ability.Stake
        override val debit get() = Debit(XOR_ASSET_ID, amount)
    }

    data class ClaimRewards(val laneId: Long) : WalletAction {
        override val ability get() = Ability.Stake
    }

    data class WithdrawStake(val requestId: String, val validator: String, val laneId: Long) : WalletAction {
        override val ability get() = Ability.Stake
    }

    data class Subscribe(val plan: SubscriptionPlan) : WalletAction {
        override val ability get() = Ability.Subscribe
    }

    data class ChangeSubscription(val subscriptionId: String, val change: SubscriptionChange) : WalletAction {
        override val ability get() = Ability.Subscribe
    }

    /** [amount] is the new total bond. Only the difference to [current] leaves the wallet. */
    data class BondCitizenship(val assetId: String, val amount: Quantity, val current: Quantity) : WalletAction {
        override val ability get() = Ability.Civic
        override val debit get() = Debit(assetId, requireNotNull(amount - current) { "The bond cannot shrink" })
    }

    data object LeaveParliament : WalletAction {
        override val ability get() = Ability.Civic
    }

    data class ProposeQuestion(val title: String, val question: String, val startHeight: Long, val endHeight: Long) :
        WalletAction {
        override val ability get() = Ability.Civic
    }

    data class CastBallot(
        val referendumId: String,
        val title: String?,
        val choice: VoteChoice,
        val assetId: String,
        val amount: Quantity,
        val durationBlocks: Long,
    ) : WalletAction {
        override val ability get() = Ability.Vote
        override val debit get() = Debit(assetId, amount)
    }

    /** The side of a ballot never changes: the ledger slashes a second choice. */
    data class StrengthenBallot(
        val referendumId: String,
        val title: String?,
        val assetId: String,
        val amount: Quantity,
        val current: Quantity,
        val durationBlocks: Long,
    ) : WalletAction {
        override val ability get() = Ability.StrengthenVote
        override val debit get() = Debit(assetId, requireNotNull(amount - current) { "The lock cannot shrink" })
    }

    /** [resultRoot] names the finding that is endorsed, as 64 hexadecimal digits. */
    data class AnswerDuty(val duty: Duty, val accept: Boolean, val resultRoot: String? = null) : WalletAction {
        override val ability get() = Ability.Civic
    }

    data class OpenSale(val assetId: String, val amount: Quantity) : WalletAction {
        override val ability get() = Ability.Escrow
        override val debit get() = Debit(assetId, amount)
    }

    /** [evidence] holds only fingerprints; the files stay on the device. */
    data class MoveCase(
        val caseId: String,
        val move: CaseMove,
        val evidence: List<String> = emptyList(),
        val buyerAmount: Quantity? = null,
        val sellerAmount: Quantity? = null,
    ) : WalletAction {
        override val ability get() = Ability.Escrow
    }

    data class StartMeeting(val meeting: HostedMeeting) : WalletAction {
        override val ability get() = Ability.Meet
    }

    /** [answer] is this side's half of the call and fits only the offer in [meeting]. */
    data class JoinMeeting(val invite: MeetingInvite, val meeting: Meeting, val name: String, val answer: String) : WalletAction {
        override val ability get() = Ability.Meet
    }

    data class EndMeeting(val callId: String, val title: String) : WalletAction {
        override val ability get() = Ability.Meet
    }

    data class JoinCloudLease(val query: CloudLeaseQuery, val serviceName: String, val assetId: String, val fee: Quantity) :
        WalletAction {
        override val ability get() = Ability.CloudLease
        override val debit get() = Debit(assetId, fee)
    }
}

data class Debit(val assetId: String, val amount: Quantity)

enum class FeeKind { Network, Execution }

data class FeeLine(val kind: FeeKind, val assetId: String, val maximum: Quantity)

/** Something that only became known while the action was prepared, shown before it is signed. */
sealed interface ReviewFact {
    /** The ID of what the action creates. */
    data class CreatedId(val id: String) : ReviewFact

    /** What the ledger pays to this wallet. */
    data class Receives(val amount: Debit) : ReviewFact

    /** When a subscription is charged next. */
    data class NextCharge(val atMs: Long) : ReviewFact

    /** The last block in which the ledger still accepts the action. */
    data class LastBlock(val height: Long) : ReviewFact
}

/** The exact terms a person approves. Nothing is signed that differs from them. */
data class ActionReview(
    val token: String,
    val session: WalletSession,
    val networkId: String,
    val action: WalletAction,
    val fees: List<FeeLine>,
    /** One total for each asset; unlike assets are never added together. */
    val maximumDebits: List<Debit>,
    val expiresAtMs: Long,
    val facts: List<ReviewFact> = emptyList(),
)

data class FinalizedAction(val hash: String, val blockHeight: Long, val blockHash: String)

sealed interface ActionOutcome {
    /** The only outcome that means it happened: the block is final. */
    data class Finalized(val result: FinalizedAction) : ActionOutcome

    /** The network's fee changed before signing. Nothing was signed. */
    data class ReviewChanged(val review: ActionReview) : ActionOutcome

    /** Sent, but not confirmed. Confirming again only asks the ledger; it never sends twice. */
    data class Pending(val hash: String) : ActionOutcome
    data class Rejected(val hash: String, val reason: String?) : ActionOutcome
}

data class PendingAction(val review: ActionReview, val hash: String)

fun maximumDebits(debit: Debit?, fees: List<FeeLine>): List<Debit> {
    val totals = LinkedHashMap<String, Quantity>()
    (listOfNotNull(debit) + fees.map { Debit(it.assetId, it.maximum) }).forEach {
        totals[it.assetId] = (totals[it.assetId] ?: Quantity.ZERO) + it.amount
    }
    return totals.map { (assetId, amount) -> Debit(assetId, amount) }
}
