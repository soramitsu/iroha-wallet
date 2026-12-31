package org.sora.irohawallet.core

import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream

data class DerivedWallet(val publicKeyHex: String, val accountIds: Map<WalletNetwork, String>)

/**
 * Every read and write of the wallet. Screens and view models know only this interface; one
 * implementation talks to the ledger through the Iroha SDK and the other makes data up.
 *
 * Functions throw [WalletException]. Reads are signed with the session's key where the ledger
 * asks for it, and every write goes through [prepare] and [confirm].
 */
interface WalletService {
    /** True when everything shown is made up. The shell labels every screen then. */
    val isSample: Boolean

    /** What this app can do. A screen says plainly when something is missing here. */
    val abilities: Set<Ability>

    /** Ed25519 key and account IDs of a recovery phrase. Does no I/O and keeps nothing. */
    suspend fun derive(phrase: String): DerivedWallet

    /** Checks that the endpoint is the network it claims to be. */
    suspend fun endpoint(server: Server): EndpointStatus

    /**
     * Expects [networkId] from now on, if the server still proves exactly this [EndpointIdentity.Replaced]
     * identity. Only a person may ask for this. The answer says how the server stands afterwards.
     */
    suspend fun acceptIdentity(server: Server, networkId: String): EndpointStatus

    suspend fun holdings(session: WalletSession): List<Holding>
    suspend fun activity(session: WalletSession, cursor: String?): Page<Movement>

    /** Turns what a person typed into a canonical account ID on this network. */
    suspend fun resolveRecipient(session: WalletSession, text: String): String
    suspend fun paymentCode(session: WalletSession, request: PaymentRequest): String
    suspend fun readPaymentCode(session: WalletSession, text: String): PaymentRequest

    suspend fun staking(session: WalletSession): StakingOverview
    suspend fun subscriptions(session: WalletSession): SubscriptionOverview
    suspend fun parliament(session: WalletSession): ParliamentOverview
    suspend fun courts(session: WalletSession): CourtsOverview
    suspend fun courtCase(session: WalletSession, caseId: String): EscrowCase?

    /** The ledger's fingerprint of a file. Only this is ever signed; the file stays here. */
    suspend fun evidenceHash(file: InputStream): String
    suspend fun stats(session: WalletSession): NetworkStats
    suspend fun cloudLease(session: WalletSession, query: CloudLeaseQuery): CloudLease?
    suspend fun vpn(session: WalletSession): VpnOverview
    suspend fun bridge(session: WalletSession): BridgeOverview
    suspend fun offlineEvidence(session: WalletSession, query: OfflineQuery): OfflineEvidence

    /** A new meeting with its link and its keys. The ledger does not know it yet. */
    suspend fun hostMeeting(session: WalletSession, plan: MeetingPlan): HostedMeeting
    suspend fun meeting(session: WalletSession, invite: MeetingInvite): Meeting

    /** What guests answered to a meeting of this wallet, one page after another. */
    suspend fun meetingAnswers(session: WalletSession, meeting: HostedMeeting, cursor: String?): MeetingAnswers

    suspend fun openConnect(session: WalletSession, link: String): ConnectChannel

    suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview
    suspend fun confirm(token: String): ActionOutcome
    suspend fun pending(session: WalletSession): PendingAction?
    fun cancel(token: String)
}

/** One pairing with another app. Nothing is signed without an answer to that exact request. */
interface ConnectChannel {
    val state: StateFlow<ConnectState>
    suspend fun answerOffer(approve: Boolean)
    suspend fun answerRequest(requestId: String, approve: Boolean)
    fun close()
}
