package org.sora.irohawallet.core

data class Page<T>(val items: List<T>, val nextCursor: String?)

// Endpoint

enum class EndpointIdentity {
    Matched,

    /** Both sources prove a network that is not the one this device knows. The owner may accept it in Settings. */
    Replaced,
    Mismatched, Blocked, Conflicting, Unverified, Unreachable,

    /** The server was reached, but no secure connection to it could be made. */
    NotSecured
}

data class EndpointStatus(
    val server: Server,
    val identity: EndpointIdentity,
    /** The genesis hash the endpoint proved, or null. */
    val networkId: String?,
    val addressPrefix: Int?,
    /** Abilities whose every required operation the endpoint offers. */
    val offered: Set<Ability>,
    val checkedAtMs: Long,
) {
    val canWrite: Boolean get() = server.isOfficial && identity == EndpointIdentity.Matched
}

/** What a wallet may be able to do. An app offers only the ones its service supports. */
enum class Ability {
    Transfer, Alias, Stake, Subscribe, Civic, Vote, StrengthenVote, Escrow, Meet, CloudLease, Vpn, Connect
}

// Wallet

data class Holding(
    val assetId: String,
    val name: String?,
    val quantity: Quantity,
    /** "global", or "dataspace:7" for a balance that lives in one dataspace. */
    val scope: String = GLOBAL,
) {
    val isGlobal: Boolean get() = scope == GLOBAL

    companion object {
        const val GLOBAL = "global"
    }
}

enum class Direction { Incoming, Outgoing, Self }

data class Movement(
    val id: String,
    val hash: String?,
    val direction: Direction?,
    val counterparty: String?,
    val assetId: String?,
    val amount: Quantity?,
    val timestampMs: Long?,
    val blockHeight: Long,
    /** False when the ledger rejected it, so nothing moved. */
    val succeeded: Boolean?,
)

data class PaymentRequest(
    val accountId: String,
    val assetId: String? = null,
    val amount: Quantity? = null,
    val note: String? = null,
) {
    companion object {
        /** A code holds 128 bytes of note, and three for each Japanese character. */
        const val MAX_NOTE = 42
    }
}

// Staking

enum class ValidatorStatus { PendingActivation, Active, AwaitingReadiness, Exiting, Exited, Slashed }

data class Validator(
    val laneId: Long,
    val accountId: String,
    val peerId: String,
    val alias: String?,
    val totalStake: Quantity,
    val selfStake: Quantity,
    val status: ValidatorStatus,
    /** The operator's share of rewards in 1/100 of a percent, or null when it takes no stake from others. */
    val commissionBasisPoints: Int?,
    /** First block of this validator's term, or null before it has one. */
    val activationHeight: Long?,
    /** False for a validator that the network appointed without staking. */
    val isElected: Boolean = true,
) {
    /** Whether the ledger takes stake for it from [staker]. Its own stake needs no published commission. */
    fun acceptsStakeFrom(staker: String): Boolean = isElected &&
        (status == ValidatorStatus.Active || status == ValidatorStatus.PendingActivation) &&
        (accountId == staker || commissionBasisPoints != null)
}

data class Unbonding(
    val requestId: String,
    val validator: String,
    val amount: Quantity,
    val releaseAtMs: Long,
    /** Until this block the stake still answers for the validator's behaviour. */
    val liabilityEndHeight: Long,
)

data class StakePosition(val validator: String, val laneId: Long, val bonded: Quantity)

data class StakeReward(val assetId: String, val amount: Quantity, val claimable: Boolean, val laneId: Long)

data class StakingOverview(
    val laneId: Long,
    val validators: List<Validator>,
    val positions: List<StakePosition>,
    val unbonding: List<Unbonding>,
    val rewards: List<StakeReward>,
    val available: Quantity?,
)

// Subscriptions

enum class SubscriptionStatus { Active, Paused, PastDue, Canceling, Canceled, Suspended, Unknown }

data class SubscriptionPlan(
    val id: String,
    val provider: String,
    val price: Quantity?,
    val assetId: String?,
    /** Billing period in milliseconds, or null for a day of the month. */
    val periodMs: Long?,
    val name: String? = null,
    /** The price of one [unit], for a plan that charges by use. */
    val unitPrice: Quantity? = null,
    val unit: String? = null,
)

data class Subscription(
    val id: String,
    val planId: String,
    val provider: String,
    val status: SubscriptionStatus,
    val price: Quantity?,
    val assetId: String?,
    val nextChargeMs: Long?,
    val periodEndMs: Long?,
    val name: String? = null,
    /** A charge failed and is tried again, so nothing else about charging can change now. */
    val hasOpenCharge: Boolean = false,
) {
    /** What the ledger lets the owner do in this state. */
    val changes: List<SubscriptionChange>
        get() = when (status) {
            SubscriptionStatus.Active ->
                if (hasOpenCharge) {
                    listOf(SubscriptionChange.CancelAtPeriodEnd)
                } else {
                    listOf(SubscriptionChange.Pause, SubscriptionChange.ChargeNow, SubscriptionChange.CancelAtPeriodEnd)
                }
            SubscriptionStatus.PastDue -> listOf(SubscriptionChange.CancelAtPeriodEnd)
            SubscriptionStatus.Paused -> if (hasOpenCharge) emptyList() else listOf(SubscriptionChange.Resume)
            SubscriptionStatus.Canceling -> listOf(SubscriptionChange.Keep)
            SubscriptionStatus.Canceled, SubscriptionStatus.Suspended, SubscriptionStatus.Unknown -> emptyList()
        }
}

data class SubscriptionOverview(val plans: List<SubscriptionPlan>, val owned: List<Subscription>)

enum class SubscriptionChange { Pause, Resume, CancelAtPeriodEnd, Keep, ChargeNow }

// Parliament

data class LedgerClock(val height: Long, val timestampMs: Long, val blockTimeMs: Long) {
    fun timeOf(block: Long): Long = timestampMs + (block - height) * blockTimeMs
}

enum class VoteChoice { Aye, Nay, Abstain }

enum class VoteStatus { Proposed, Open, Closed }

data class OwnBallot(val choice: VoteChoice, val amount: Quantity, val expiryHeight: Long, val weight: Quantity)

data class Referendum(
    val id: String,
    val title: String?,
    val question: String?,
    val proposer: String?,
    val status: VoteStatus,
    /** The wallet can show a private vote but cannot take part in it. */
    val isPrivate: Boolean,
    val startHeight: Long,
    val endHeight: Long,
    val aye: Quantity,
    val nay: Quantity,
    val abstain: Quantity,
    val ballots: Long,
    val approved: Boolean?,
    val ownBallot: OwnBallot?,
    /** What the ledger lets this account do now; null when it may not vote. */
    val ballotAction: BallotAction?,
    val assetId: String?,
    val minimumAmount: Quantity?,
    val minimumDurationBlocks: Long?,
)

enum class BallotAction { Cast, Strengthen }

enum class ParliamentBody {
    RulesCommittee, AgendaCouncil, InterestPanel, ReviewPanel, CoordinationCouncil,
    MpcCommittee, FmaCommittee, OversightCommittee, PolicyJury, ConfirmationJury;

    /** The ledger's spelling, such as "rules-committee". */
    val wireName: String get() = name.replace(Regex("(?<=.)[A-Z]")) { "-" + it.value }.lowercase()

    companion object {
        fun of(name: String): ParliamentBody? =
            entries.firstOrNull { it.name.equals(name.filter(Char::isLetter), ignoreCase = true) }
    }
}

enum class DutyKind { AnswerInvitation, RecordAbsence, EndorseFinding, PrivateBallot }

data class Duty(
    val kind: DutyKind,
    val body: ParliamentBody?,
    val attemptId: String,
    val electionAttemptId: String?,
    val bodyInstanceId: String?,
    val assignmentId: String?,
    val deadlineHeight: Long?,
)

data class Citizenship(
    val isCitizen: Boolean,
    val bonded: Quantity?,
    val releasable: Boolean,
    val requiredBond: Quantity,
    val bondAssetId: String,
)

/** When a new question may open, how long it may run in blocks, and how long its text may be. */
data class ProposalWindow(
    val earliestStart: Long,
    val latestStart: Long,
    val shortest: Long,
    val longest: Long,
    val titleMaxBytes: Int,
    val questionMaxBytes: Int,
)

data class ParliamentOverview(
    val clock: LedgerClock,
    val citizenship: Citizenship,
    val referenda: List<Referendum>,
    val duties: List<Duty>,
    /** Parliament decisions in progress that ask nothing of this wallet. */
    val otherDecisions: Int,
    /** Null when this account may not propose a question now. */
    val proposal: ProposalWindow?,
)

// Courts

enum class CaseStatus {
    Open, Accepted, PaymentSent, Disputed, Released, Cancelled, Resolved, Locked, DrawnDown, Expired;

    val isFinished: Boolean get() = this == Released || this == Cancelled || this == Resolved || this == Expired
}

enum class CaseRole { Seller, Buyer }

enum class CaseMove { Accept, MarkPaid, Release, Cancel, OpenDispute, Rule }

data class CourtRuling(val buyerAmount: Quantity, val sellerAmount: Quantity, val resolver: String, val atMs: Long)

data class EscrowCase(
    val id: String,
    val status: CaseStatus,
    val seller: String,
    val buyer: String?,
    val assetId: String,
    val amount: Quantity,
    val role: CaseRole?,
    val moves: Set<CaseMove>,
    val createdAtMs: Long,
    val evidenceCount: Int,
    val ruling: CourtRuling?,
)

data class CourtsOverview(
    val cases: List<EscrowCase>,
    /** Null when this wallet is not a court member. */
    val docket: List<EscrowCase>?,
)

// Network

data class NetworkStats(
    val accounts: Long?,
    val assets: Long?,
    val domains: Long?,
    val peers: Long?,
    val accepted: Long?,
    val rejected: Long?,
    val blockHeight: Long?,
    val finalizedHeight: Long?,
    val lastBlockAtMs: Long?,
    val commitTimeMs: Long?,
    val blockTimeMs: Long?,
    val lanes: List<NetworkLane>,
    val supply: Quantity?,
    val holders: Long?,
    /** Why the explorer's own figures are missing. */
    val refusal: WalletError? = null,
)

data class NetworkLane(val id: Long, val alias: String, val dataspaceId: ULong, val isPublic: Boolean)

// SoraCloud

enum class CloudStorage { Hot, Warm, Cold }

data class CloudLeaseQuery(val repository: String, val revision: String, val storage: CloudStorage, val termHours: Long)

enum class CloudPoolStatus { Active, Draining, Expired, Retired }

data class CloudLease(
    val sourceId: String,
    val repository: String,
    val revision: String,
    val storageBaseFee: Quantity?,
    val poolStatus: CloudPoolStatus?,
    val poolFee: Quantity?,
    val poolAssetId: String?,
    val activeMembers: Int?,
    val windowEndsAtMs: Long?,
    val isMember: Boolean,
    val totalPaid: Quantity?,
)

// VPN

enum class VpnExit { Standard, LowLatency, HighSecurity }

enum class VpnReceiptStatus { Disconnected, Expired, Replaced, SettlementPending, Settled, Unknown }

data class VpnReceipt(
    val sessionId: String,
    val exit: VpnExit?,
    val connectedAtMs: Long,
    val durationMs: Long,
    val bytesIn: Long,
    val bytesOut: Long,
    /** Null until the network has settled it. */
    val fee: Quantity?,
    val feeAssetId: String,
    val status: VpnReceiptStatus,
)

data class VpnOverview(
    val available: Boolean,
    val relay: String?,
    val exits: List<VpnExit>,
    val leaseSeconds: Long?,
    val billingLabel: String?,
    /** Null when the receipts could not be read for this account. */
    val receipts: List<VpnReceipt>?,
)

// Bridge

/** [activation] is the ledger's own word, such as "bidirectional" or "paused". */
data class BridgeRoute(val id: String, val version: String?, val activation: String?)

data class BridgeMessage(val id: String, val network: String, val height: Long)

data class BridgeOverview(val networkId: String, val routes: List<BridgeRoute>, val messages: List<BridgeMessage>)

// Offline evidence

enum class OfflineEvidenceKind { LoadReceipt, LoadFinality, LoadEpoch, LedgerFinality, LedgerEpoch }

data class OfflineQuery(
    val kind: OfflineEvidenceKind,
    val schemeId: String,
    val walletId: String,
    /** Request ID for a load, entrypoint hash for a ledger record. */
    val reference: String,
    val epochBoundary: String = "",
)

/** Original bytes as Torii sent them. Nothing here is a balance or a settlement. */
class OfflineEvidence(val bytes: ByteArray, val sha256Hex: String)

// IrohaConnect

data class ConnectOffer(
    val sessionId: String,
    val appName: String?,
    val appUrl: String?,
    val networkId: String,
    val relay: String,
    val pairingDigest: String,
    val mayAskTransactions: Boolean,
    /** The only purposes the app may ask a message signature for. */
    val messagePurposes: List<String>,
)

data class ConnectRequest(
    val id: String,
    val content: ConnectContent,
    val payloadBytes: Int,
    val payloadHashHex: String,
)

/** Everything a connected app asks to have signed, in readable form. */
sealed interface ConnectContent {
    data class Transaction(
        val instructions: List<ReviewedInstruction>,
        val fees: List<FeeLine>,
        /** Who pays the fee when this account does not. */
        val sponsor: String?,
        val gasLimit: Long?,
        val metadata: String?,
        val expiresAtMs: Long?,
    ) : ConnectContent

    /** [text] is null when the message is not text. */
    data class Message(val purpose: String, val text: String?, val previewHex: String) : ConnectContent
}

/** One instruction of another app's transaction, with every field it has. */
data class ReviewedInstruction(val name: String, val fields: List<Pair<String, String>>)

sealed interface ConnectState {
    data class Offered(val offer: ConnectOffer) : ConnectState
    data class Waiting(val offer: ConnectOffer) : ConnectState
    data class Asked(val offer: ConnectOffer, val request: ConnectRequest) : ConnectState
    data class Closed(val offer: ConnectOffer, val rejected: Boolean, val error: WalletError? = null) : ConnectState
}
