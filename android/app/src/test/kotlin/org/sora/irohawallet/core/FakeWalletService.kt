package org.sora.irohawallet.core

import java.io.InputStream

val TEST_SESSION = WalletSession(WalletNetwork.Taira, "testAlice", "aa".repeat(32))
val TEST_TRANSFER = WalletAction.Transfer("testBob", XOR_ASSET_ID, Quantity.require("5"))

fun review(token: String = "token", action: WalletAction = TEST_TRANSFER) = ActionReview(
    token = token,
    session = TEST_SESSION,
    networkId = "hash:AA#0000",
    action = action,
    fees = emptyList(),
    maximumDebits = emptyList(),
    expiresAtMs = 1_000,
)

/** Answers only what a test gives it; everything else fails the test. */
open class FakeWalletService : WalletService {
    override val isSample = false
    override val abilities = setOf(Ability.Transfer)

    private fun unused(): Nothing = throw AssertionError("This test does not use this call")

    override suspend fun derive(phrase: String): DerivedWallet = unused()
    override suspend fun endpoint(server: Server): EndpointStatus = unused()
    override suspend fun acceptIdentity(server: Server, networkId: String): EndpointStatus = unused()
    override suspend fun holdings(session: WalletSession): List<Holding> = unused()
    override suspend fun activity(session: WalletSession, cursor: String?): Page<Movement> = unused()
    override suspend fun resolveRecipient(session: WalletSession, text: String): String = unused()
    override suspend fun paymentCode(session: WalletSession, request: PaymentRequest): String = unused()
    override suspend fun readPaymentCode(session: WalletSession, text: String): PaymentRequest = unused()
    override suspend fun staking(session: WalletSession): StakingOverview = unused()
    override suspend fun subscriptions(session: WalletSession): SubscriptionOverview = unused()
    override suspend fun parliament(session: WalletSession): ParliamentOverview = unused()
    override suspend fun courts(session: WalletSession): CourtsOverview = unused()
    override suspend fun courtCase(session: WalletSession, caseId: String): EscrowCase? = unused()
    override suspend fun evidenceHash(file: InputStream): String = unused()
    override suspend fun stats(session: WalletSession): NetworkStats = unused()
    override suspend fun cloudLease(session: WalletSession, query: CloudLeaseQuery): CloudLease? = unused()
    override suspend fun vpn(session: WalletSession): VpnOverview = unused()
    override suspend fun bridge(session: WalletSession): BridgeOverview = unused()
    override suspend fun offlineEvidence(session: WalletSession, query: OfflineQuery): OfflineEvidence = unused()
    override suspend fun hostMeeting(session: WalletSession, plan: MeetingPlan): HostedMeeting = unused()
    override suspend fun meeting(session: WalletSession, invite: MeetingInvite): Meeting = unused()
    override suspend fun meetingAnswers(session: WalletSession, meeting: HostedMeeting, cursor: String?): MeetingAnswers = unused()
    override suspend fun openConnect(session: WalletSession, link: String): ConnectChannel = unused()
    override suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview = unused()
    override suspend fun confirm(token: String): ActionOutcome = unused()
    override suspend fun pending(session: WalletSession): PendingAction? = null
    override fun cancel(token: String) = Unit
}

fun matched(server: Server) = EndpointStatus(
    server = server,
    identity = EndpointIdentity.Matched,
    networkId = "hash:AA#0000",
    addressPrefix = server.network.addressPrefix,
    offered = setOf(Ability.Transfer),
    checkedAtMs = 0,
)
