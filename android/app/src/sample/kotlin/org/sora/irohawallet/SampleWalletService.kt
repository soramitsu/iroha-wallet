package org.sora.irohawallet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.ActionOutcome
import org.sora.irohawallet.core.ActionReview
import org.sora.irohawallet.core.BallotAction
import org.sora.irohawallet.core.BridgeMessage
import org.sora.irohawallet.core.BridgeOverview
import org.sora.irohawallet.core.BridgeRoute
import org.sora.irohawallet.core.CaseMove
import org.sora.irohawallet.core.CaseRole
import org.sora.irohawallet.core.CaseStatus
import org.sora.irohawallet.core.Citizenship
import org.sora.irohawallet.core.CloudLease
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.CloudPoolStatus
import org.sora.irohawallet.core.ConnectChannel
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.ConnectOffer
import org.sora.irohawallet.core.ConnectRequest
import org.sora.irohawallet.core.ConnectState
import org.sora.irohawallet.core.CourtsOverview
import org.sora.irohawallet.core.DerivedWallet
import org.sora.irohawallet.core.Direction
import org.sora.irohawallet.core.Duty
import org.sora.irohawallet.core.DutyKind
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.EndpointStatus
import org.sora.irohawallet.core.EscrowCase
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.FeeLine
import org.sora.irohawallet.core.FeeQuote
import org.sora.irohawallet.core.FinalizedAction
import org.sora.irohawallet.core.Holding
import org.sora.irohawallet.core.HostedMeeting
import org.sora.irohawallet.core.LedgerClock
import org.sora.irohawallet.core.LedgerVerdict
import org.sora.irohawallet.core.Meeting
import org.sora.irohawallet.core.MeetingAnswer
import org.sora.irohawallet.core.MeetingAnswers
import org.sora.irohawallet.core.MeetingInvite
import org.sora.irohawallet.core.MeetingPlan
import org.sora.irohawallet.core.Movement
import org.sora.irohawallet.core.NetworkLane
import org.sora.irohawallet.core.NetworkStats
import org.sora.irohawallet.core.OfflineEvidence
import org.sora.irohawallet.core.OfflineQuery
import org.sora.irohawallet.core.Page
import org.sora.irohawallet.core.ParliamentBody
import org.sora.irohawallet.core.ParliamentOverview
import org.sora.irohawallet.core.PaymentRequest
import org.sora.irohawallet.core.PendingAction
import org.sora.irohawallet.core.PreparedAction
import org.sora.irohawallet.core.ProposalWindow
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.Referendum
import org.sora.irohawallet.core.ReviewBoundary
import org.sora.irohawallet.core.ReviewDependencies
import org.sora.irohawallet.core.ReviewedInstruction
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.SignedAction
import org.sora.irohawallet.core.StakePosition
import org.sora.irohawallet.core.StakeReward
import org.sora.irohawallet.core.StakingOverview
import org.sora.irohawallet.core.Subscription
import org.sora.irohawallet.core.SubscriptionOverview
import org.sora.irohawallet.core.SubscriptionPlan
import org.sora.irohawallet.core.SubscriptionStatus
import org.sora.irohawallet.core.Validator
import org.sora.irohawallet.core.ValidatorStatus
import org.sora.irohawallet.core.VoteStatus
import org.sora.irohawallet.core.VpnExit
import org.sora.irohawallet.core.VpnOverview
import org.sora.irohawallet.core.VpnReceipt
import org.sora.irohawallet.core.VpnReceiptStatus
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletService
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR
private const val BLOCK = 22_560L
private const val PAUSE_MS = 350L
private const val RICE_ASSET_ID = "4cuvDVPuLBKJyN6dPbRQhmLh68sU"

private fun q(literal: String) = Quantity.require(literal)

private fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** Made-up accounts. They have the look of real IDs and belong to published test phrases. */
internal val SAMPLE_ACCOUNTS = listOf(
    "QｹﾕRｽﾓaﾍdXﾖXBwﾈﾇiPgSrｾｳhﾖﾁhgﾅﾚvﾀｱｴ33ﾙﾆﾔｺsｾNy5dﾁ2ｳJｽwｺﾎpfｼdW7VF8WY",
    "QｺDrDHAヱrJｾEﾌｻﾅhﾇQﾌo8pXﾅﾌqqGeｱﾊﾐrｵｻｼqJｽDｳﾀｦEｷﾕ4ﾜﾖa3otｦ92Crｾ7FFDM6",
    "QﾌｸﾐKﾊsVmﾐｴdUﾖGヰﾚﾎ4mﾌﾚRｴiｼCﾛgUynTqﾌZﾀhSﾋAzhUﾇBZoQTﾐｾVkﾅﾐﾑfQKEGDVE",
    "QﾛhｴwCﾕﾏKn3ﾇﾗjqXﾔﾈTbﾀｿ7mﾋRﾜuPﾉｳdﾖﾍG5ﾎsﾙcEｸｺYﾘaﾌ9ﾓvZﾁﾆkﾅ4ﾚxHｷ2WTDK",
    "QﾔﾚtbﾌGmﾙ8ｿﾗkﾆuHﾀXｵcﾇPwﾊ5ﾛjｦaﾖZDﾎqｴ7ﾜyLｹﾕnﾁ3VﾈﾋgRｼﾐeｾTﾓ6ﾉBfｸQCNE",
)

private fun sampleAccount(network: WalletNetwork, index: Int): String =
    (if (network == WalletNetwork.Taira) "test" else "sora") + SAMPLE_ACCOUNTS[index % SAMPLE_ACCOUNTS.size]

/** Made-up data for looking at the app. It opens no connection and holds no real wallet. */
class SampleWalletService(
    private var isRestarted: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
) : WalletService {
    override val isSample = true
    override val abilities = Ability.entries.toSet()

    private val started = clock()
    private val sent = mutableListOf<Movement>()

    override suspend fun derive(phrase: String): DerivedWallet {
        val seed = sha256("sample $phrase")
        val index = 1 + seed.take(2).toInt(16) % (SAMPLE_ACCOUNTS.size - 1)
        return DerivedWallet(seed, WalletNetwork.entries.associateWith { sampleAccount(it, index) })
    }

    override suspend fun endpoint(server: Server): EndpointStatus {
        delay(PAUSE_MS)
        return EndpointStatus(
            server = server,
            identity = if (isRestarted) EndpointIdentity.Replaced else EndpointIdentity.Matched,
            networkId = "hash:${sha256("sample ${server.network.id}").uppercase()}#5A3E",
            addressPrefix = server.network.addressPrefix,
            offered = abilities,
            checkedAtMs = clock(),
        )
    }

    override suspend fun acceptIdentity(server: Server, networkId: String): EndpointStatus {
        isRestarted = false
        return endpoint(server)
    }

    override suspend fun holdings(session: WalletSession): List<Holding> {
        delay(PAUSE_MS)
        return listOf(
            Holding(XOR_ASSET_ID, "XOR", q("12480.5075")),
            Holding(RICE_ASSET_ID, "Rice voucher", q("830.25")),
        )
    }

    override suspend fun activity(session: WalletSession, cursor: String?): Page<Movement> {
        delay(PAUSE_MS)
        fun movement(index: Int, direction: Direction, amount: String, age: Long, ok: Boolean = true) = Movement(
            id = "sample-$index",
            hash = sha256("sample movement $index"),
            direction = direction,
            counterparty = sampleAccount(session.network, 1 + index % (SAMPLE_ACCOUNTS.size - 1)),
            assetId = if (index == 3) RICE_ASSET_ID else XOR_ASSET_ID,
            amount = q(amount),
            timestampMs = started - age,
            blockHeight = BLOCK - index * 37,
            succeeded = ok,
        )
        return if (cursor == null) {
            Page(
                sent.reversed() + listOf(
                    movement(0, Direction.Incoming, "1250", 12 * MINUTE),
                    movement(1, Direction.Outgoing, "84.5", 3 * HOUR),
                    movement(2, Direction.Outgoing, "12.0075", 9 * HOUR),
                    movement(3, Direction.Incoming, "400", DAY),
                    movement(4, Direction.Outgoing, "2000", 2 * DAY, ok = false),
                    movement(5, Direction.Incoming, "31.25", 3 * DAY),
                    movement(6, Direction.Outgoing, "9.99", 4 * DAY),
                ),
                nextCursor = "older",
            )
        } else {
            Page(
                (7..12).map { movement(it, if (it % 2 == 0) Direction.Outgoing else Direction.Incoming, "${it * 13}", it * DAY) },
                nextCursor = null,
            )
        }
    }

    override suspend fun resolveRecipient(session: WalletSession, text: String): String {
        delay(PAUSE_MS)
        val name = text.trim()
        val prefix = if (session.network == WalletNetwork.Taira) "test" else "sora"
        return when {
            name.startsWith(prefix) && name.length >= 60 -> name
            '@' in name -> sampleAccount(session.network, 1 + name.length % (SAMPLE_ACCOUNTS.size - 1))
            else -> throw WalletException(WalletError.InvalidRecipient)
        }
    }

    override suspend fun paymentCode(session: WalletSession, request: PaymentRequest): String =
        if (request.amount == null && request.note == null) {
            request.accountId
        } else {
            listOf(SAMPLE_CODE, request.accountId, request.assetId.orEmpty(), request.amount?.literal.orEmpty(), request.note.orEmpty())
                .joinToString("\n")
        }

    override suspend fun readPaymentCode(session: WalletSession, text: String): PaymentRequest {
        val parts = text.split('\n', limit = 5)
        if (parts[0] != SAMPLE_CODE) return PaymentRequest(resolveRecipient(session, text))
        if (parts.size != 5) throw WalletException(WalletError.UnreadableCode)
        return PaymentRequest(parts[1], parts[2].ifEmpty { null }, Quantity.parse(parts[3]), parts[4].ifEmpty { null })
    }

    override suspend fun staking(session: WalletSession): StakingOverview {
        delay(PAUSE_MS)
        val validators = SAMPLE_ACCOUNTS.indices.map { index ->
            Validator(
                laneId = 0,
                accountId = sampleAccount(session.network, index + 1),
                peerId = "ea0130" + sha256("peer $index") + sha256("peer $index b").take(32),
                alias = listOf("Hoshi", "Kawa", "Tsuki", "Yama", null)[index],
                totalStake = q("${4_800_000 - index * 640_000}"),
                selfStake = q("${1_000_000 - index * 90_000}"),
                status = if (index == 3) ValidatorStatus.PendingActivation else ValidatorStatus.Active,
                commissionBasisPoints = 500 + index * 125,
                activationHeight = 1L + index,
            )
        }.distinctBy { it.accountId }
        return StakingOverview(
            laneId = 0,
            validators = validators,
            positions = listOf(StakePosition(validators[0].accountId, 0, q("3200"))),
            unbonding = emptyList(),
            rewards = listOf(StakeReward(XOR_ASSET_ID, q("41.8"), claimable = true, laneId = 0)),
            available = q("12480.5075"),
        )
    }

    override suspend fun subscriptions(session: WalletSession): SubscriptionOverview {
        delay(PAUSE_MS)
        val provider = sampleAccount(session.network, 2)
        return SubscriptionOverview(
            plans = listOf(
                SubscriptionPlan("tea-monthly#shop", provider, q("12"), XOR_ASSET_ID, 30 * DAY, "Tea box"),
                SubscriptionPlan("news-yearly#press", sampleAccount(session.network, 3), q("90"), XOR_ASSET_ID, 365 * DAY, "Morning paper"),
                SubscriptionPlan("storage-usage#cloud", sampleAccount(session.network, 4), null, XOR_ASSET_ID, null, "Cloud storage"),
            ),
            owned = listOf(
                Subscription(
                    "sub-tea-01\$subscriptions", "tea-monthly#shop", provider, SubscriptionStatus.Active,
                    q("12"), XOR_ASSET_ID, started + 9 * DAY, started + 9 * DAY, "Tea box",
                ),
                Subscription(
                    "sub-news-01\$subscriptions", "news-yearly#press", sampleAccount(session.network, 3),
                    SubscriptionStatus.Paused, q("90"), XOR_ASSET_ID, null, started + 120 * DAY, "Morning paper",
                ),
            ),
        )
    }

    override suspend fun parliament(session: WalletSession): ParliamentOverview {
        delay(PAUSE_MS)
        fun question(id: String, title: String, question: String, aye: String, nay: String, status: VoteStatus) = Referendum(
            id = id,
            title = title,
            question = question,
            proposer = sampleAccount(session.network, 2),
            status = status,
            isPrivate = false,
            startHeight = 22_500,
            endHeight = if (status == VoteStatus.Closed) 22_540 else 26_099,
            aye = q(aye),
            nay = q(nay),
            abstain = q("4898979485"),
            ballots = 4,
            approved = if (status == VoteStatus.Closed) true else null,
            ownBallot = null,
            ballotAction = if (status == VoteStatus.Open) BallotAction.Cast else null,
            assetId = XOR_ASSET_ID,
            minimumAmount = q("150"),
            minimumDurationBlocks = 3_600,
        )
        return ParliamentOverview(
            clock = LedgerClock(BLOCK, clock(), 1_000),
            citizenship = Citizenship(true, q("1000"), releasable = true, requiredBond = q("1000"), bondAssetId = XOR_ASSET_ID),
            referenda = listOf(
                question(
                    "park-lights-2026", "Keep the park lights on", "Should the park lights stay on until midnight?",
                    "48989794854", "24494897427", VoteStatus.Open,
                ),
                question(
                    "bridge-2026", "Fund the river bridge", "Should the treasury fund a second river crossing?",
                    "18989794854", "34494897427", VoteStatus.Open,
                ),
                question(
                    "library-2026", "Open the library on Sundays", "Should the library open every Sunday?",
                    "68989794854", "14494897427", VoteStatus.Closed,
                ),
            ),
            duties = listOf(
                Duty(DutyKind.AnswerInvitation, ParliamentBody.RulesCommittee, "1".repeat(64), "5".repeat(64), null, null, 23_000),
                Duty(DutyKind.PrivateBallot, ParliamentBody.PolicyJury, "2".repeat(64), null, null, null, 24_000),
            ),
            otherDecisions = 2,
            proposal = ProposalWindow(22_611, 26_161, 50, 3_600, titleMaxBytes = 128, questionMaxBytes = 1_024),
        )
    }

    override suspend fun courts(session: WalletSession): CourtsOverview {
        delay(PAUSE_MS)
        return CourtsOverview(cases = listOf(sampleCase(session, 0), sampleCase(session, 1)), docket = null)
    }

    override suspend fun courtCase(session: WalletSession, caseId: String): EscrowCase? {
        delay(PAUSE_MS)
        return listOf(sampleCase(session, 0), sampleCase(session, 1)).firstOrNull { it.id == caseId.trim() }
    }

    override suspend fun evidenceHash(file: InputStream): String =
        "hash:${sha256("sample file ${withContext(Dispatchers.IO) { file.readBytes().size }}").uppercase()}#0000"

    private fun sampleCase(session: WalletSession, index: Int) = EscrowCase(
        id = "hash:${sha256("sample case $index").uppercase()}#${if (index == 0) "FBE6" else "1750"}",
        status = if (index == 0) CaseStatus.PaymentSent else CaseStatus.Accepted,
        seller = if (index == 0) session.accountId else sampleAccount(session.network, 1),
        buyer = if (index == 0) sampleAccount(session.network, 3) else session.accountId,
        assetId = if (index == 0) RICE_ASSET_ID else XOR_ASSET_ID,
        amount = if (index == 0) q("120") else q("2500"),
        role = if (index == 0) CaseRole.Seller else CaseRole.Buyer,
        moves = if (index == 0) setOf(CaseMove.Release, CaseMove.OpenDispute) else setOf(CaseMove.MarkPaid, CaseMove.OpenDispute),
        createdAtMs = started - (index + 1) * DAY,
        evidenceCount = 0,
        ruling = null,
    )

    override suspend fun stats(session: WalletSession): NetworkStats {
        delay(PAUSE_MS)
        return NetworkStats(
            accounts = 48_213, assets = 312, domains = 14, peers = 21,
            accepted = 9_481_220, rejected = 18_411,
            blockHeight = BLOCK, finalizedHeight = BLOCK - 1, lastBlockAtMs = clock() - 4_000,
            commitTimeMs = 410, blockTimeMs = 1_020,
            lanes = listOf(NetworkLane(0, "nexus", 0UL, isPublic = true)),
            supply = null, holders = null,
        )
    }

    override suspend fun cloudLease(session: WalletSession, query: CloudLeaseQuery): CloudLease {
        delay(PAUSE_MS)
        return CloudLease(
            sourceId = sha256(query.repository),
            repository = query.repository,
            revision = query.revision,
            storageBaseFee = q("2.5"),
            poolStatus = CloudPoolStatus.Active,
            poolFee = q("40"),
            poolAssetId = XOR_ASSET_ID,
            activeMembers = 4,
            windowEndsAtMs = started + 6 * HOUR,
            isMember = false,
            totalPaid = null,
        )
    }

    override suspend fun vpn(session: WalletSession): VpnOverview {
        delay(PAUSE_MS)
        return VpnOverview(
            available = true,
            relay = "/dns/relay.example/udp/9443/quic",
            exits = VpnExit.entries,
            leaseSeconds = 3_600,
            billingLabel = "0.5 XOR",
            receipts = listOf(
                VpnReceipt(
                    sha256("vpn 1").take(32), VpnExit.Standard, started - 2 * DAY, 48 * MINUTE,
                    184_000_000, 21_400_000, Quantity.require("0.4"), XOR_ASSET_ID, VpnReceiptStatus.Settled,
                ),
            ),
        )
    }

    override suspend fun bridge(session: WalletSession): BridgeOverview {
        delay(PAUSE_MS)
        return BridgeOverview(
            networkId = "hash:${sha256("sample ${session.network.id}").uppercase()}#5A3E",
            routes = listOf(
                BridgeRoute("taira_eth_xor", "3", "bidirectional"),
                BridgeRoute("taira_ton_xor", "1", "paused"),
            ),
            messages = listOf(BridgeMessage(sha256("message 1"), "ethereum_mainnet", 22_481)),
        )
    }

    override suspend fun offlineEvidence(session: WalletSession, query: OfflineQuery): OfflineEvidence {
        delay(PAUSE_MS)
        val bytes = "Sample record: ${query.kind}".toByteArray()
        return OfflineEvidence(bytes, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
    }

    override suspend fun hostMeeting(session: WalletSession, plan: MeetingPlan): HostedMeeting {
        val seed = sha256(UUID.randomUUID().toString())
        val invite = MeetingInvite("kaigi.universal:kaigi-${seed.take(16)}", seed.take(32))
        return HostedMeeting(invite, plan, clock(), publicKey = "sample", privateKey = "sample")
    }

    override suspend fun meeting(session: WalletSession, invite: MeetingInvite): Meeting {
        delay(PAUSE_MS)
        return Meeting(
            callId = invite.callId,
            title = "Festival planning",
            hostAccountId = sampleAccount(session.network, 2),
            hostName = "Kenji Mori",
            hostPublicKey = "sample",
            offer = "sample",
            startsAtMs = started,
            expiresAtMs = started + DAY,
            isLive = true,
        )
    }

    /** One guest, who joins a moment after the meeting was made. */
    override suspend fun meetingAnswers(session: WalletSession, meeting: HostedMeeting, cursor: String?): MeetingAnswers {
        val joinedAt = meeting.createdAtMs + MINUTE / 2
        val guest = MeetingAnswer(sha256(meeting.invite.callId), sampleAccount(session.network, 4), "Aoi Tanaka", "sample", joinedAt)
        return MeetingAnswers(if (clock() < joinedAt) emptyList() else listOf(guest), null)
    }

    override suspend fun openConnect(session: WalletSession, link: String): ConnectChannel {
        if (!link.startsWith("iroha://connect") && !link.startsWith("irohaconnect:")) {
            throw WalletException(WalletError.UnreadableCode)
        }
        return SampleConnectChannel(session.accountId, sampleAccount(session.network, 3))
    }

    private val reviews = ReviewBoundary(object : ReviewDependencies<Unit> {
        private val quote = FeeQuote(listOf(FeeLine(FeeKind.Network, XOR_ASSET_ID, q("0.01"))), "sample")

        override suspend fun prepare(session: WalletSession, action: WalletAction): PreparedAction<Unit> {
            delay(PAUSE_MS)
            return PreparedAction(session, "sample", action, Unit, quote, clock() + HOUR)
        }

        override suspend fun verify(prepared: PreparedAction<Unit>) = Unit

        override suspend fun quote(prepared: PreparedAction<Unit>) = quote

        override suspend fun sign(prepared: PreparedAction<Unit>) = SignedAction(sha256(UUID.randomUUID().toString()), Unit)

        override suspend fun submit(prepared: PreparedAction<Unit>, signed: SignedAction) = delay(2 * PAUSE_MS)

        override suspend fun verdict(prepared: PreparedAction<Unit>, hash: String): LedgerVerdict {
            val height = BLOCK + sent.size + 1
            (prepared.action as? WalletAction.Transfer)?.let {
                sent += Movement(
                    "sample-sent-$hash", hash, Direction.Outgoing, it.recipient, it.assetId, it.amount, clock(), height, true,
                )
            }
            return LedgerVerdict.Final(FinalizedAction(hash, height, sha256("block $height")))
        }

        override fun now() = clock()

        override fun newToken() = UUID.randomUUID().toString()
    })

    override suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview = reviews.prepare(session, action)

    override suspend fun confirm(token: String): ActionOutcome = reviews.confirm(token)

    override suspend fun pending(session: WalletSession): PendingAction? = reviews.pending(session)

    override fun cancel(token: String) = reviews.cancel(token)

    private companion object {
        const val SAMPLE_CODE = "SAMPLE-PAYMENT"
    }
}

/** A pretend app that asks for a message signature and then for a payment. */
private class SampleConnectChannel(account: String, shop: String) : ConnectChannel {
    private val purpose = "market.example/login"
    private val offer = ConnectOffer(
        sessionId = sha256("sample connect").take(32),
        appName = "Hanabi Market",
        appUrl = "https://market.example",
        networkId = "hash:${sha256("sample taira").uppercase()}#5A3E",
        relay = "https://taira.sora.org",
        pairingDigest = sha256("sample pairing"),
        mayAskTransactions = true,
        messagePurposes = listOf(purpose),
    )
    private val mutable = MutableStateFlow<ConnectState>(ConnectState.Offered(offer))
    override val state: StateFlow<ConnectState> = mutable.asStateFlow()

    override suspend fun answerOffer(approve: Boolean) {
        if (!approve) {
            mutable.value = ConnectState.Closed(offer, rejected = true)
            return
        }
        val message = "Sign in to Hanabi Market"
        ask("1", ConnectContent.Message(purpose, message, message.toByteArray().joinToString("") { "%02x".format(it) }), message.length)
    }

    override suspend fun answerRequest(requestId: String, approve: Boolean) {
        if (requestId == "1" && approve) ask("2", payment, 412) else mutable.value = ConnectState.Waiting(offer)
    }

    private suspend fun ask(id: String, content: ConnectContent, size: Int) {
        mutable.value = ConnectState.Waiting(offer)
        delay(4 * PAUSE_MS)
        if (mutable.value !is ConnectState.Waiting) return
        mutable.value = ConnectState.Asked(offer, ConnectRequest(id, content, size, sha256("$id $size")))
    }

    private val payment = ConnectContent.Transaction(
        instructions = listOf(
            ReviewedInstruction(
                "Transfer Asset", listOf("source" to "$XOR_ASSET_ID#$account", "object" to "12.5", "destination" to shop),
            ),
        ),
        fees = listOf(FeeLine(FeeKind.Network, XOR_ASSET_ID, q("0.01"))),
        sponsor = null,
        gasLimit = null,
        metadata = """{"memo":"Order 2026-1231"}""",
        expiresAtMs = System.currentTimeMillis() + 120_000,
    )

    override fun close() {
        mutable.value = ConnectState.Closed(offer, rejected = false)
    }
}
