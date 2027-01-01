package org.sora.irohawallet.live

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.digests.Blake2bDigest
import org.hyperledger.iroha.sdk.address.AccountAddress
import org.hyperledger.iroha.sdk.address.AccountAddressException
import org.hyperledger.iroha.sdk.client.ClientConfig
import org.hyperledger.iroha.sdk.client.HttpClientTransport
import org.hyperledger.iroha.sdk.client.HttpTransportExecutor
import org.hyperledger.iroha.sdk.client.KagemushaWalletLedgerReadV1
import org.hyperledger.iroha.sdk.client.LocalSigningContext
import org.hyperledger.iroha.sdk.client.PaymentQrV1
import org.hyperledger.iroha.sdk.client.ToriiKagemushaWalletLedgerSelectionV1
import org.hyperledger.iroha.sdk.client.ToriiKagemushaWalletLoadSelectionV1
import org.hyperledger.iroha.sdk.client.VpnReceipt as SdkVpnReceipt
import org.hyperledger.iroha.sdk.client.collections.AccountHistoryRow
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.hyperledger.iroha.sdk.crypto.SigningAlgorithm
import org.hyperledger.iroha.sdk.query.Filter
import org.hyperledger.iroha.sdk.query.listQuery
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.ActionOutcome
import org.sora.irohawallet.core.ActionReview
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.BridgeOverview
import org.sora.irohawallet.core.CloudLease
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.ConnectChannel
import org.sora.irohawallet.core.CourtsOverview
import org.sora.irohawallet.core.DerivedWallet
import org.sora.irohawallet.core.Direction
import org.sora.irohawallet.core.EndpointStatus
import org.sora.irohawallet.core.EscrowCase
import org.sora.irohawallet.core.Holding
import org.sora.irohawallet.core.HostedMeeting
import org.sora.irohawallet.core.Meeting
import org.sora.irohawallet.core.MeetingAnswers
import org.sora.irohawallet.core.MeetingInvite
import org.sora.irohawallet.core.MeetingPlan
import org.sora.irohawallet.core.Movement
import org.sora.irohawallet.core.NetworkStats
import org.sora.irohawallet.core.OfflineEvidence
import org.sora.irohawallet.core.OfflineEvidenceKind
import org.sora.irohawallet.core.OfflineQuery
import org.sora.irohawallet.core.Page
import org.sora.irohawallet.core.ParliamentOverview
import org.sora.irohawallet.core.PaymentRequest
import org.sora.irohawallet.core.PendingAction
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewBoundary
import org.sora.irohawallet.core.SecretVault
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.StakingOverview
import org.sora.irohawallet.core.SubscriptionOverview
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
import java.math.BigInteger
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * The wallet on the live ledger, through the Iroha SDK.
 *
 * Every read that needs an account is signed for the NetworkId the endpoint has just proven,
 * and everything the SDK cannot do on Android is left out of [abilities].
 */
internal class LiveWalletService(
    private val executor: HttpTransportExecutor,
    relays: Relays,
    private val vault: SecretVault,
    private val bip39: Bip39,
    pins: IdentityPins,
    override val now: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val work: CoroutineDispatcher = Dispatchers.IO,
    codec: (WalletNetwork) -> WalletCodec = { WalletCodec(it.addressPrefix) },
    private val isAccount: (String, WalletNetwork) -> Boolean = ::isCanonicalAccount,
) : WalletService, Ledger {
    override val isSample = false
    override val abilities = setOf(
        Ability.Transfer, Ability.Alias, Ability.StrengthenVote, Ability.Vote, Ability.Civic, Ability.Escrow,
        Ability.Stake, Ability.CloudLease, Ability.Connect, Ability.Meet, Ability.Subscribe,
    )

    private val nodes = ConcurrentHashMap<Server, Torii>()
    private val codecs = WalletNetwork.entries.associateWith(codec)
    private val endpoints = Endpoints(::node, pins, now)
    private val clients = ConcurrentHashMap<Pair<Server, NetworkId>, HttpClientTransport>()
    private val reviews = ReviewBoundary(Writes(this))
    private val connect = Connect(this, relays, work)

    // Accounts

    override suspend fun derive(phrase: String): DerivedWallet = withContext(Dispatchers.Default) {
        val privateKey = bip39.privateKey(phrase)
        try {
            val publicKey = Ed25519.publicKey(privateKey)
            val address = AccountAddress.fromAccount(publicKey, SigningAlgorithm.ED25519.wireName)
            DerivedWallet(publicKey.toHexString(), WalletNetwork.entries.associateWith { address.toI105(it.addressPrefix) })
        } finally {
            privateKey.fill(0)
        }
    }

    override suspend fun endpoint(server: Server): EndpointStatus = withContext(work) { endpoints.inspect(server) }

    override suspend fun acceptIdentity(server: Server, networkId: String): EndpointStatus =
        withContext(work) { endpoints.accept(server, networkId) }

    override suspend fun holdings(session: WalletSession): List<Holding> = signed(session) { caller, client ->
        answered { client.accountAssets(session.accountId).signedBy(caller.auth).fetchAll() }.map {
            if (it.accountId != session.accountId) invalid("assets.account_id")
            Holding(it.asset, it.assetName, Quantity.of(it.quantity) ?: invalid("assets.quantity"), it.scope)
        }
    }

    override suspend fun activity(session: WalletSession, cursor: String?): Page<Movement> = signed(session) { caller, client ->
        val page = answered {
            client.accountHistory(session.accountId).signedBy(caller.auth).page(
                listQuery {
                    limit(ACTIVITY_PAGE)
                    cursor(cursor)
                },
            )
        }
        Page(page.items.map { movement(it, session.accountId) }, page.nextCursor)
    }

    // Payments

    override suspend fun resolveRecipient(session: WalletSession, text: String): String {
        val typed = text.trim()
        if ('@' !in typed) return account(typed, session.network)
        val resolved = signed(session) { caller, client ->
            val found = try {
                answered { client.resolveAccountAlias(typed, caller.auth) }
            } catch (cause: WalletException) {
                throw if (cause.cause is IllegalArgumentException) WalletException(WalletError.InvalidRecipient, cause) else cause
            }
            found.orElseThrow { WalletException(WalletError.AliasNotFound(typed)) }
        }
        return account(resolved.accountId, session.network)
    }

    override suspend fun paymentCode(session: WalletSession, request: PaymentRequest): String {
        // An address alone is the plain account ID, which every wallet can read.
        if (request.assetId == null && request.note == null) return account(request.accountId, session.network)
        val networkId = withContext(work) { endpoints.trusted(session.server) }
        return try {
            PaymentQrV1.encode(
                networkId,
                session.network.addressPrefix,
                request.accountId,
                request.amount?.literal,
                request.assetId,
                request.note,
            )
        } catch (cause: IllegalArgumentException) {
            throw WalletException(WalletError.Unexpected, cause)
        }
    }

    override suspend fun readPaymentCode(session: WalletSession, text: String): PaymentRequest {
        val code = text.trim()
        if (code.isEmpty() || code.any { it !in '0'..'9' }) return PaymentRequest(account(code, session.network))
        val networkId = withContext(work) { endpoints.trusted(session.server) }
        val request = try {
            PaymentQrV1.decode(code, networkId, session.network.addressPrefix)
        } catch (cause: IllegalArgumentException) {
            throw WalletException(WalletError.UnreadableCode, cause)
        }
        return PaymentRequest(request.accountId, request.assetDefinitionId, request.amount?.let(Quantity::require), request.description)
    }

    // Features

    override suspend fun staking(session: WalletSession): StakingOverview = withContext(work) {
        val node = node(session.server)
        val lane = Public.stakingLane(lanes(session.server)) ?: invalid("lifecycle.lanes")
        coroutineScope {
            val path = "/v1/nexus/public-lanes/${lane.id}"
            val validators = async { Public.validators(node.read("$path/validators"), lane.id) }
            val stake = async { Public.stake(node.read("$path/stake"), lane.id, session.accountId) }
            val rewards = async {
                val query = listOf("account" to session.accountId)
                Public.rewards(node.read("$path/rewards/pending", query), lane.id, session.accountId)
            }
            // A new account owns nothing yet, and can still look at validators.
            val available = async {
                val owned = unlessNew { holdings(session) }.orEmpty()
                owned.firstOrNull { it.assetId == XOR_ASSET_ID && it.isGlobal }?.quantity ?: Quantity.ZERO
            }
            val (positions, unbonding) = stake.await()
            StakingOverview(lane.id, validators.await(), positions, unbonding, rewards.await(), available.await())
        }
    }

    override suspend fun subscriptions(session: WalletSession): SubscriptionOverview = signed(session) { _, client ->
        coroutineScope {
            val plans = async { answered { client.subscriptionPlans.fetchAll() }.map(Subscriptions::plan) }
            val owned = async {
                answered { client.subscriptions.fetchAll(listQuery { filter(Filter.field("owned_by") eq session.accountId) }) }
                    .map(Subscriptions::owned)
            }
            SubscriptionOverview(plans.await(), owned.await())
        }
    }

    override suspend fun parliament(session: WalletSession): ParliamentOverview = signed(session) { caller, _ ->
        val civic = Civic(node(session.server))
        coroutineScope {
            val citizenship = async { civic.citizenship(caller) }
            val duties = async { civic.duties(caller) }
            val questions = civic.questions(caller)
            ParliamentOverview(
                clock = questions.clock,
                citizenship = citizenship.await(),
                referenda = questions.referenda,
                duties = duties.await().mine,
                otherDecisions = duties.await().others,
                proposal = questions.proposal,
            )
        }
    }

    override suspend fun courts(session: WalletSession): CourtsOverview = signed(session) { caller, _ ->
        val civic = Civic(node(session.server))
        coroutineScope {
            val docket = async { civic.docket(caller) }
            CourtsOverview(civic.cases(caller), docket.await())
        }
    }

    override suspend fun courtCase(session: WalletSession, caseId: String): EscrowCase? =
        signed(session) { caller, _ -> Civic(node(session.server)).case(caller, caseId) }

    override suspend fun evidenceHash(file: InputStream): String = withContext(work) {
        val digest = Blake2bDigest(HASH_BITS)
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val count = file.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        val hash = ByteArray(digest.digestSize).also { digest.doFinal(it, 0) }
        // An Iroha hash is marked by its lowest bit.
        hash[hash.lastIndex] = (hash.last().toInt() or 1).toByte()
        HashLiteral.canonicalize(hash)
    }

    override suspend fun stats(session: WalletSession): NetworkStats = signed(session) { caller, _ ->
        val node = node(session.server)
        coroutineScope {
            var refusal: WalletError? = null
            val metrics = async {
                unlessRefused({ refusal = it }) { Answer.of(node.read("/v1/explorer/metrics", caller = caller), "metrics") }
            }
            val supply = async {
                unlessRefused {
                    val path = "/v1/explorer/asset-definitions/$XOR_ASSET_ID/snapshot"
                    Answer.of(node.read(path, caller = caller), "supply")
                }
            }
            Public.stats(metrics.await(), supply.await(), lanes(session.server)).copy(refusal = refusal)
        }
    }

    override suspend fun cloudLease(session: WalletSession, query: CloudLeaseQuery): CloudLease? = signed(session) { caller, _ ->
        val parameters = listOf(
            "repo_id" to query.repository,
            "revision" to query.revision,
            "storage_class" to Public.storageClass(query),
            "lease_term_ms" to Public.termMs(query).toString(),
            "account_id" to session.accountId,
        )
        try {
            Public.cloudLease(
                node(session.server).read("/v1/soracloud/hf/lease/status", parameters, caller),
                query,
                session.accountId,
            )
        } catch (cause: WalletException) {
            if ((cause.error as? WalletError.Refused)?.status == NOT_FOUND) null else throw cause
        }
    }

    override suspend fun vpn(session: WalletSession): VpnOverview = signed(session) { caller, client ->
        coroutineScope {
            val receipts = async {
                unlessRefused { unlessNew { answered { client.listVpnReceipts(caller.auth) }.items.map(::vpnReceipt) }.orEmpty() }
            }
            val profile = answered { client.getVpnProfile() }
            VpnOverview(
                available = profile.available,
                relay = profile.relayEndpoint.takeIf { it.isNotBlank() },
                exits = profile.supportedExitClasses.mapNotNull(::vpnExit),
                leaseSeconds = profile.leaseSecs,
                billingLabel = profile.displayBillingLabel.takeIf { it.isNotBlank() },
                receipts = receipts.await(),
            )
        }
    }

    override suspend fun bridge(session: WalletSession): BridgeOverview = withContext(work) {
        val node = node(session.server)
        val networkId = endpoints.trusted(session.server)
        coroutineScope {
            val capabilities = async { node.read("/v1/sccp/capabilities", timeoutMs = BRIDGE_TIMEOUT_MS) }
            val registry = async { node.read("/v1/sccp/registry", timeoutMs = BRIDGE_TIMEOUT_MS) }
            val query = listOf("direction" to "outbound", "limit" to BRIDGE_MESSAGES.toString())
            val messages = async { node.read("/v1/sccp/messages/recent", query, timeoutMs = BRIDGE_TIMEOUT_MS) }
            Public.bridge(capabilities.await(), networkId, registry.await(), messages.await())
        }
    }

    override suspend fun offlineEvidence(session: WalletSession, query: OfflineQuery): OfflineEvidence =
        signed(session) { caller, client ->
            val unchanged = Runnable { }
            val load by lazy { ToriiKagemushaWalletLoadSelectionV1(id(query.schemeId), id(query.walletId), id(query.reference)) }
            val ledger by lazy { ToriiKagemushaWalletLedgerSelectionV1(id(query.schemeId), id(query.walletId), id(query.reference)) }
            val bytes = when (query.kind) {
                OfflineEvidenceKind.LoadReceipt ->
                    answered { client.getKagemushaWalletLoadIssuanceOriginalV1(load, caller.auth, unchanged) }
                        .unverifiedResponseOriginal
                OfflineEvidenceKind.LoadFinality ->
                    answered { client.getKagemushaWalletLoadFinalityOriginalV1(load, caller.auth, unchanged) }
                OfflineEvidenceKind.LoadEpoch ->
                    answered { client.getKagemushaWalletLoadEpochOriginalV1(load, boundary(query), caller.auth, unchanged) }
                OfflineEvidenceKind.LedgerFinality ->
                    original(answered { client.getKagemushaWalletLedgerAttemptFinalityV1(ledger, caller.auth, unchanged) })
                OfflineEvidenceKind.LedgerEpoch ->
                    original(
                        answered { client.getKagemushaWalletLedgerAttemptEpochV1(ledger, boundary(query), caller.auth, unchanged) },
                    )
            }
            OfflineEvidence(bytes, MessageDigest.getInstance("SHA-256").digest(bytes).toHexString())
        }

    override suspend fun hostMeeting(session: WalletSession, plan: MeetingPlan): HostedMeeting = withContext(work) {
        Kaigi.host(plan, now()) { size -> ByteArray(size).also(SecureRandom()::nextBytes) }
    }

    /** Everyone may read a call, but only the link opens what the host wrote for guests. */
    override suspend fun meeting(session: WalletSession, invite: MeetingInvite): Meeting = withContext(work) {
        val view = try {
            node(session.server).read(Kaigi.path(invite.callId))
        } catch (cause: WalletException) {
            if ((cause.error as? WalletError.Refused)?.status == NOT_FOUND) throw WalletException(WalletError.InvalidMeetingLink, cause)
            throw cause
        }
        Kaigi.meeting(view, invite) { isAccount(it, session.network) }
    }

    override suspend fun meetingAnswers(session: WalletSession, meeting: HostedMeeting, cursor: String?): MeetingAnswers =
        withContext(work) {
            val query = listOf("limit" to "$MEETING_SIGNALS") + listOfNotNull(cursor?.let { "cursor" to it })
            val caller = caller(session, endpoints.trusted(session.server))
            val page = node(session.server).read("${Kaigi.path(meeting.invite.callId)}/signals", query, caller)
            Kaigi.answers(page, meeting, session.accountId) { isAccount(it, session.network) }
        }

    override suspend fun openConnect(session: WalletSession, link: String): ConnectChannel {
        if (!vault.contains(session.publicKeyHex)) throw WalletException(WalletError.KeyMissing)
        return withContext(work) { connect.open(session, link) }
    }

    // Writes

    override suspend fun prepare(session: WalletSession, action: WalletAction): ActionReview {
        if (action.ability !in abilities) throw WalletException(WalletError.NotInThisApp)
        if (!vault.contains(session.publicKeyHex)) throw WalletException(WalletError.KeyMissing)
        return withContext(work) { reviews.prepare(session, action) }
    }

    override suspend fun confirm(token: String): ActionOutcome = withContext(work) { reviews.confirm(token) }

    override suspend fun pending(session: WalletSession): PendingAction? = reviews.pending(session)

    override fun cancel(token: String) = reviews.cancel(token)

    // What a write needs

    override suspend fun writable(server: Server, ability: Ability): NetworkId = endpoints.writable(server, ability)

    override fun key(session: WalletSession) = VaultKey(vault, session.publicKeyHex)

    override fun caller(session: WalletSession, networkId: NetworkId): Caller {
        val key = key(session)
        return Caller(session.network, networkId, session.accountId, key.requests, key.publicKey)
    }

    override fun client(server: Server, networkId: NetworkId): HttpClientTransport =
        clients.getOrPut(server to networkId) {
            HttpClientTransport(
                executor,
                ClientConfig.builder()
                    .setBaseUri(URI(server.origin))
                    .setLocalSigningContext(LocalSigningContext(networkId))
                    .setRequestTimeout(Duration.ofMillis(Torii.TIMEOUT_MS))
                    .build(),
            )
        }

    override fun finality(server: Server) = Finality(node(server), pause, now)

    override fun torii(server: Server): Torii = node(server)

    override fun codec(network: WalletNetwork): WalletCodec = codecs.getValue(network)

    private fun node(server: Server): Torii = nodes.getOrPut(server) { Torii(executor, server.origin, pause) }

    private suspend fun lanes(server: Server) = Public.lanes(node(server).read("/v1/nexus/lifecycle"))

    private suspend fun <T> signed(session: WalletSession, read: suspend (Caller, HttpClientTransport) -> T): T =
        withContext(work) {
            val networkId = endpoints.trusted(session.server)
            read(caller(session, networkId), client(session.server, networkId))
        }

    companion object {
        private const val ACTIVITY_PAGE = 25
        private const val BRIDGE_MESSAGES = 20
        private const val MEETING_SIGNALS = 50
        private const val BRIDGE_TIMEOUT_MS = 8_000L
        private const val NOT_FOUND = 404
        private const val HASH_BITS = 256
        private const val BUFFER_BYTES = 64 * 1024
        private val SELECTOR = Regex("[0-9a-fA-F]{64}")

        /** One canonical account ID of [network], or what is wrong with [text]. */
        fun account(text: String, network: WalletNetwork): String {
            val prefix = AccountAddress.detectI105Discriminant(text) ?: throw WalletException(WalletError.InvalidRecipient)
            try {
                AccountAddress.fromI105(text, prefix)
            } catch (cause: AccountAddressException) {
                throw WalletException(WalletError.InvalidRecipient, cause)
            }
            if (prefix != network.addressPrefix) throw WalletException(WalletError.WrongNetwork(network))
            return text
        }

        fun isCanonicalAccount(text: String, network: WalletNetwork): Boolean = try {
            account(text, network) == text
        } catch (_: WalletException) {
            false
        }

        fun movement(row: AccountHistoryRow, accountId: String): Movement {
            if (row.accountId != null && row.accountId != accountId) invalid("history.account_id")
            return Movement(
                id = row.id,
                hash = row.txHash,
                direction = when (row.direction) {
                    "incoming" -> Direction.Incoming
                    "outgoing" -> Direction.Outgoing
                    "self" -> Direction.Self
                    else -> null
                },
                counterparty = row.counterpartyAccountId,
                assetId = row.assetDefinitionId,
                amount = row.amount?.let { Quantity.parse(it) ?: invalid("history.amount") },
                timestampMs = row.timestampMs,
                blockHeight = row.blockHeight,
                succeeded = row.resultOk,
            )
        }

        fun vpnReceipt(receipt: SdkVpnReceipt) = VpnReceipt(
            sessionId = receipt.sessionId,
            exit = vpnExit(receipt.exitClass),
            connectedAtMs = receipt.connectedAtMs,
            durationMs = receipt.durationMs,
            bytesIn = receipt.bytesIn,
            bytesOut = receipt.bytesOut,
            fee = Quantity.parse(receipt.earnedFee),
            feeAssetId = receipt.feeAssetId,
            status = named<VpnReceiptStatus>(receipt.status) ?: VpnReceiptStatus.Unknown,
        )

        fun vpnExit(name: String): VpnExit? = named<VpnExit>(name)

        /** "low-latency" and "settlement_pending" as their enum entries. */
        private inline fun <reified T : Enum<T>> named(name: String): T? {
            val plain = name.filter(Char::isLetter)
            return enumValues<T>().firstOrNull { it.name.equals(plain, ignoreCase = true) }
        }

        private fun id(hex: String): ByteArray {
            if (!SELECTOR.matches(hex.trim())) throw WalletException(WalletError.InvalidResponse("ID"))
            return hex.trim().hexToByteArray()
        }

        private fun boundary(query: OfflineQuery): BigInteger =
            query.epochBoundary.trim().toBigIntegerOrNull() ?: throw WalletException(WalletError.InvalidResponse("epoch"))

        private fun original(read: KagemushaWalletLedgerReadV1): ByteArray = when (read) {
            is KagemushaWalletLedgerReadV1.Original -> read.bytes()
            KagemushaWalletLedgerReadV1.NotCommitted -> throw WalletException(WalletError.Refused(NOT_FOUND, null, null))
            KagemushaWalletLedgerReadV1.Unavailable -> throw WalletException(WalletError.Refused(UNAVAILABLE, null, null))
        }

        private const val UNAVAILABLE = 503

        /** Null when the ledger keeps this from the account, which must not hide the rest. */
        private suspend fun <T> unlessRefused(refused: (WalletError) -> Unit = {}, read: suspend () -> T): T? = try {
            read()
        } catch (cause: WalletException) {
            if (cause.error !is WalletError.Refused && cause.error !is WalletError.AccountNotOnLedger) throw cause
            refused(cause.error)
            null
        }

        private suspend fun <T> unlessNew(read: suspend () -> T?): T? = try {
            read()
        } catch (cause: WalletException) {
            if (cause.error is WalletError.AccountNotOnLedger) null else throw cause
        }
    }
}
