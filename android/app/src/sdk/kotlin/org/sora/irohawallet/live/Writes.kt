package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.client.HttpClientTransport
import org.hyperledger.iroha.sdk.client.JsonParser
import org.hyperledger.iroha.sdk.core.model.FeeChargeKind
import org.hyperledger.iroha.sdk.core.model.FeePaymentIntent
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.crypto.SigningAlgorithm
import org.hyperledger.iroha.sdk.crypto.SigningException
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.tx.AuthorityWitness
import org.hyperledger.iroha.sdk.tx.SignedTransaction
import org.hyperledger.iroha.sdk.tx.SignedTransactionHasher
import org.hyperledger.iroha.sdk.tx.norito.NoritoJavaCodecAdapter
import org.hyperledger.iroha.sdk.tx.singleSignerWitness
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.FeeLine
import org.sora.irohawallet.core.FeeQuote
import org.sora.irohawallet.core.LedgerVerdict
import org.sora.irohawallet.core.Meeting
import org.sora.irohawallet.core.MeetingInvite
import org.sora.irohawallet.core.PreparedAction
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewDependencies
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.SignedAction
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import java.math.BigInteger
import java.security.SecureRandom
import java.util.UUID

/** What a write needs from the rest of the live service. */
internal interface Ledger {
    val now: () -> Long

    /** Proves the network again and finds that it offers what [ability] writes with. */
    suspend fun writable(server: Server, ability: Ability): NetworkId
    fun key(session: WalletSession): VaultKey
    fun caller(session: WalletSession, networkId: NetworkId): Caller
    fun client(server: Server, networkId: NetworkId): HttpClientTransport
    fun finality(server: Server): Finality
    fun torii(server: Server): Torii
    fun codec(network: WalletNetwork): WalletCodec
    suspend fun meeting(session: WalletSession, invite: MeetingInvite): Meeting
}

/** An unsigned transaction between its review and its signature. */
internal class Draft(
    val networkId: NetworkId,
    /** Every field but the fee and the instructions. */
    private val fields: JsonObject,
    private val drafted: Drafted,
    private val codec: WalletCodec,
) {
    val lastBlock: Long? get() = drafted.lastBlock

    /** Without a fee yet, for the first quote. A signature that needs the approval is left empty. */
    fun reviewed(): UnsignedTransaction = encode(drafted.instructions, unquoted)

    /** The instructions as they are signed. A part that needed the approval is made only once. */
    private val approved: List<JsonObject> by lazy { drafted.approved?.invoke() ?: drafted.instructions }

    fun approved(fee: FeePaymentIntent = unquoted): UnsignedTransaction = encode(approved, fee)

    /** Everything stays as it was given; the codec only adds the instructions in their wire form. */
    private fun encode(instructions: List<JsonObject>, fee: FeePaymentIntent): UnsignedTransaction {
        val given = JsonObject(fields.members + ("fee_payment" to exactJson(fee.toJsonMap())))
        val encoded = codec.encode(given, instructions)
        if (JsonObject(encoded.payload.members - "instructions") != given) invalid("codec.payload")
        return encoded
    }

    private companion object {
        val unquoted: FeePaymentIntent = FeePaymentIntent.authority(emptyList())
    }
}

/**
 * Builds, quotes, signs and sends one transaction. It decides nothing itself: the order of
 * the steps and what a person approved are kept by [org.sora.irohawallet.core.ReviewBoundary].
 */
internal class Writes(private val ledger: Ledger) : ReviewDependencies<Draft> {
    private val random = SecureRandom()

    override suspend fun prepare(session: WalletSession, action: WalletAction): PreparedAction<Draft> {
        val networkId = ledger.writable(session.server, action.ability)
        val drafted = drafted(session, networkId, action)
        val createdAt = now()
        val fields = json(
            "domain" to json("kind" to "network", "value" to networkId.toString()),
            "authority" to session.accountId,
            "creation_time_ms" to createdAt,
            "time_to_live_ms" to LIFETIME_MS,
            "nonce" to 1L + random.nextInt(Int.MAX_VALUE),
            "metadata" to drafted.metadata,
            "attachments" to null,
        )
        val draft = Draft(networkId, fields, drafted, ledger.codec(session.network))
        val quote = quote(session, draft, draft.reviewed())
        return PreparedAction(session, networkId.toString(), action, draft, quote, createdAt + LIFETIME_MS, drafted.facts)
    }

    private suspend fun drafted(session: WalletSession, networkId: NetworkId, action: WalletAction): Drafted {
        val codec = ledger.codec(session.network)
        return when (action) {
            is WalletAction.Stake, is WalletAction.WithdrawStake, is WalletAction.ClaimRewards ->
                Staking(ledger.torii(session.server), codec, networkId, session.accountId).draft(action)
            is WalletAction.Subscribe -> subscriptions(session, networkId).subscribe(action)
            is WalletAction.ChangeSubscription -> subscriptions(session, networkId).change(action)
            is WalletAction.StartMeeting -> Kaigi.start(session.accountId, action.meeting, ::randomBytes)
            is WalletAction.JoinMeeting ->
                Kaigi.join(session.accountId, action, ledger.meeting(session, action.invite), now(), ::randomBytes)
            is WalletAction.EndMeeting ->
                Kaigi.end(session.accountId, action.callId, ledger.torii(session.server).read(Kaigi.path(action.callId)), now())
            is WalletAction.JoinCloudLease -> Leases.draft(action, session, codec, ledger.key(session))
            else -> Instructions.draft(session.accountId, action, ::randomBytes)
        }
    }

    private fun subscriptions(session: WalletSession, networkId: NetworkId) = SubscriptionDrafts(
        ledger.torii(session.server), ledger.codec(session.network), ledger.caller(session, networkId), ledger.now, ::randomBytes,
    )

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    override suspend fun verify(prepared: PreparedAction<Draft>) {
        val networkId = ledger.writable(prepared.session.server, prepared.action.ability)
        if (networkId != prepared.draft.networkId) throw WalletException(WalletError.ContextChanged)
    }

    override suspend fun quote(prepared: PreparedAction<Draft>): FeeQuote =
        quote(prepared.session, prepared.draft, prepared.draft.approved())

    private suspend fun quote(session: WalletSession, draft: Draft, transaction: UnsignedTransaction): FeeQuote {
        val response = answered {
            ledger.client(session.server, draft.networkId).quoteFees(
                sdkJson(transaction.payload),
                AuthorityWitness.single(SigningAlgorithm.ED25519, ledger.key(session).publicKey),
                ledger.caller(session, draft.networkId).auth,
            )
        }
        val nextBlock = BigInteger(response.observation["next_block_height"].toString())
        if (draft.lastBlock?.let { nextBlock > BigInteger.valueOf(it) } == true) throw WalletException(WalletError.ReviewExpired)
        return feeQuote(response.intent)
    }

    override suspend fun sign(prepared: PreparedAction<Draft>): SignedAction {
        val transaction = prepared.draft.approved(prepared.quote.terms as FeePaymentIntent)
        val key = ledger.key(prepared.session)
        val signed = try {
            SignedTransaction(
                transaction.bytes,
                key.signHash(transaction.signingHash),
                singleSignerWitness(prepared.session.accountId, SigningAlgorithm.ED25519, key.publicKey),
                NoritoJavaCodecAdapter(prepared.session.network.addressPrefix).schemaName(),
            )
        } catch (cause: SigningException) {
            throw WalletException(WalletError.Unexpected, cause)
        }
        return SignedAction(SignedTransactionHasher.hashHex(signed), signed)
    }

    override suspend fun submit(prepared: PreparedAction<Draft>, signed: SignedAction) {
        answered {
            ledger.client(prepared.session.server, prepared.draft.networkId)
                .submitTransaction(signed.bytes as SignedTransaction)
        }
    }

    override suspend fun verdict(prepared: PreparedAction<Draft>, hash: String): LedgerVerdict =
        ledger.finality(prepared.session.server)
            .verdict(ledger.caller(prepared.session, prepared.draft.networkId), hash)

    override fun now(): Long = ledger.now()

    override fun newToken(): String = UUID.randomUUID().toString()

    companion object {
        /** The SDK's own default, as in the desktop wallet. */
        const val LIFETIME_MS = 100_000L

        /** The same JSON in the plain maps and lists that the SDK's typed calls take. */
        @Suppress("UNCHECKED_CAST")
        fun sdkJson(json: JsonObject): Map<String, Any?> = JsonParser.parse(json.toJsonString()) as Map<String, Any?>

        /** Only this account may pay; a sponsored quote was not asked for. */
        fun feeQuote(intent: FeePaymentIntent): FeeQuote {
            if (intent !is FeePaymentIntent.Authority) throw WalletException(WalletError.FeePayerChanged)
            val lines = intent.chargeLimits.map {
                FeeLine(
                    when (it.kind) {
                        FeeChargeKind.NEXUS -> FeeKind.Network
                        FeeChargeKind.PIPELINE_GAS -> FeeKind.Execution
                    },
                    it.assetDefinitionId,
                    Quantity.require(it.maxAmount),
                )
            }
            return FeeQuote(lines, intent)
        }
    }
}
