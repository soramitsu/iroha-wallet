package org.sora.irohawallet.live

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.hyperledger.iroha.sdk.address.AccountAddress
import org.hyperledger.iroha.sdk.connect.ConnectCrypto
import org.hyperledger.iroha.sdk.connect.ConnectFrameCodec
import org.hyperledger.iroha.sdk.connect.ConnectProtocolException
import org.hyperledger.iroha.sdk.connect.ConnectWalletRequest
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.crypto.SigningAlgorithm
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.ConnectChannel
import org.sora.irohawallet.core.ConnectOffer
import org.sora.irohawallet.core.ConnectRequest
import org.sora.irohawallet.core.ConnectState
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.asWalletError
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64

/** The socket to the node that passes encrypted frames between the app and this wallet. */
internal interface Relay {
    /** Ends when the connection does. */
    val frames: ReceiveChannel<ByteArray>
    fun send(frame: ByteArray)
    fun close()
}

internal fun interface Relays {
    /** Connects as the wallet's side of one session, or fails. */
    suspend fun connect(uri: URI, token: String): Relay
}

/** Pairs with an app from its link, as js/src/components/HeaderIrohaConnectButton.vue does. */
internal class Connect(private val ledger: Ledger, private val relays: Relays, private val work: CoroutineDispatcher) {
    suspend fun open(session: WalletSession, link: String): ConnectChannel {
        val uri = checked(link, session.network)
        val networkId = ledger.writable(session.server, Ability.Connect)
        val request = try {
            ConnectWalletRequest.parse(uri, URI(session.network.origin))
        } catch (cause: ConnectProtocolException) {
            throw WalletException(WalletError.UnreadableCode, cause)
        }
        if (request.networkId != networkId) throw WalletException(WalletError.WrongNetwork(session.network))
        val relay = relays.connect(request.webSocketUri, request.token)
        var isPaired = false
        try {
            val first = withTimeout(OPEN_MS) { relay.frames.receiveCatching() }.getOrNull() ?: throw WalletException(WalletError.Offline)
            if (first.size > ConnectWire.MAX_FRAME_BYTES) throw ConnectProtocolException("The Connect frame is too large")
            request.acceptOpen(first)
            val opening = (ConnectWire.control(first) as ConnectWire.Control.Open).opening
            val (ciphertext, keys) = ConnectCrypto.encapsulate(request.appPublicKey(), request.sessionId())
            val offer = ConnectOffer(
                sessionId = request.sidBase64Url,
                appName = opening.appName,
                appUrl = opening.appUrl,
                networkId = networkId.toString(),
                relay = session.network.origin,
                pairingDigest = digest(request, ciphertext, session.accountId),
                mayAskTransactions = opening.permissions?.transactions == true,
                messagePurposes = opening.permissions?.takeIf { it.messages }?.purposes.orEmpty(),
            )
            isPaired = true
            return LiveConnectChannel(
                ledger, session, networkId, request, relay, ciphertext, keys, opening.permissions, offer, work,
            )
        } catch (cause: ConnectProtocolException) {
            throw WalletException(WalletError.InvalidResponse("connect"), cause)
        } catch (cause: TimeoutCancellationException) {
            throw WalletException(WalletError.TimedOut, cause)
        } finally {
            if (!isPaired) relay.close()
        }
    }

    companion object {
        /** An app that showed its code is already waiting, so its first frame comes at once. */
        private const val OPEN_MS = 30_000L
        private const val MAX_LINK = 4096
        private val SCHEMES = setOf("iroha", "irohaconnect")
        private val FIELDS = setOf("sid", "network_id", "app_pk", "nonce", "node", "v", "role", "token", "relay")
        private val TOKEN = Regex("[A-Za-z0-9_-]{43}")

        /** The link with every field exactly once, for the node this wallet uses. The SDK checks the rest. */
        fun checked(link: String, network: WalletNetwork): URI {
            val uri = try {
                URI(link.trim().takeIf { it.length <= MAX_LINK } ?: unreadable())
            } catch (_: URISyntaxException) {
                unreadable()
            }
            if (uri.scheme !in SCHEMES || uri.host != "connect") unreadable()
            val query = uri.rawQuery ?: unreadable()
            val fields = query.split('&').map { part ->
                val name = part.substringBefore('=')
                val value = try {
                    URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
                } catch (_: IllegalArgumentException) {
                    unreadable()
                }
                if (value.isBlank()) unreadable()
                name to value
            }
            if (fields.size != FIELDS.size || fields.mapTo(HashSet()) { it.first } != FIELDS) unreadable()
            val values = fields.toMap()
            if (listOf("token", "relay").any { !isToken(values.getValue(it)) }) unreadable()
            if (values["node"] != network.origin) throw WalletException(WalletError.WrongNetwork(network))
            return URI("iroha://connect?$query")
        }

        /** 32 bytes, written in the only way they can be. */
        private fun isToken(text: String): Boolean = TOKEN.matches(text) &&
            Base64.getUrlEncoder().withoutPadding().encodeToString(Base64.getUrlDecoder().decode(text)) == text

        private fun unreadable(): Nothing = throw WalletException(WalletError.UnreadableCode)

        /** What both sides can compare: the network, the app's key, this account and the session. */
        fun digest(fields: List<String>): String {
            require(fields.none { text -> text.any { it == '"' || it == '\\' || it < ' ' } }) { "A digest field needs escaping" }
            val json = (listOf("iroha-wallet|connect-pairing|v1") + fields).joinToString(",", "[", "]") { "\"$it\"" }
            return MessageDigest.getInstance("SHA-256").digest(json.toByteArray()).toHexString()
        }

        private fun digest(request: ConnectWalletRequest, ciphertext: ByteArray, accountId: String) = digest(
            listOf(
                request.networkId.toString(),
                request.sidBase64Url,
                request.appPublicKey().toHexString(),
                ciphertext.toHexString(),
                accountId,
                ConnectCrypto.relayAuthHash(request.sessionId(), request.relayToken).toHexString(),
            ),
        )
    }
}

/** One pairing from its offer to its end. Everything in it happens on one thread at a time. */
private class LiveConnectChannel(
    private val ledger: Ledger,
    private val session: WalletSession,
    private val networkId: NetworkId,
    private val request: ConnectWalletRequest,
    private val relay: Relay,
    private val ciphertext: ByteArray,
    private val keys: ConnectCrypto.DirectionKeys,
    private val permissions: ConnectPermissions?,
    private val offer: ConnectOffer,
    work: CoroutineDispatcher,
) : ConnectChannel, ConnectSigner {
    private val thread = work.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val mutable = MutableStateFlow<ConnectState>(ConnectState.Offered(offer))
    override val state: StateFlow<ConnectState> = mutable.asStateFlow()
    private val offeredUntilMs = ledger.now() + APPROVAL_MS
    private var paired: ConnectSession? = null

    override suspend fun answerOffer(approve: Boolean) = withContext(thread) {
        if (mutable.value !is ConnectState.Offered || paired != null) throw WalletException(WalletError.ReviewMissing)
        if (!approve) {
            end(ConnectState.Closed(offer, rejected = true))
            return@withContext
        }
        try {
            if (ledger.now() > offeredUntilMs) throw WalletException(WalletError.ReviewExpired)
            verify()
            val key = ledger.key(session)
            val publicKey = ConnectCrypto.accountPublicKeyFrame(SigningAlgorithm.ED25519, key.publicKey)
            val approval = request.buildApprovePreimage(ciphertext, session.accountId, publicKey, null, null)
            requireOpen()
            val signature = key.requests.sign(approval)
            relay.send(ConnectFrameCodec.encodeApproveFrame(request.sessionId(), 1, ciphertext, session.accountId, publicKey, signature))
            paired = ConnectSession(
                request.sessionId(), keys.appToWallet(), keys.walletToApp(), permissions, this@LiveConnectChannel, scope,
                ledger.now, relay::send, ::show,
            )
            mutable.value = ConnectState.Waiting(offer)
            scope.launch { listen() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cause: Exception) {
            end(ConnectState.Closed(offer, rejected = false, cause.asWalletError()))
        }
    }

    private suspend fun listen() {
        try {
            for (frame in relay.frames) {
                if (paired?.receive(frame) != true) return end(ConnectState.Closed(offer, rejected = false))
            }
            end(ConnectState.Closed(offer, rejected = false, WalletError.Offline))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: ConnectProtocolException) {
            end(ConnectState.Closed(offer, rejected = false, WalletError.InvalidResponse("connect")))
        } catch (cause: Exception) {
            end(ConnectState.Closed(offer, rejected = false, cause.asWalletError()))
        }
    }

    private fun show(asked: ConnectRequest?) {
        mutable.value = if (asked == null) ConnectState.Waiting(offer) else ConnectState.Asked(offer, asked)
    }

    override suspend fun answerRequest(requestId: String, approve: Boolean) = withContext(thread) {
        (paired ?: throw WalletException(WalletError.ReviewMissing)).answer(requestId, approve)
    }

    override fun close() = end(ConnectState.Closed(offer, rejected = false))

    private fun end(last: ConnectState.Closed) {
        if (mutable.value is ConnectState.Closed) return
        mutable.value = last
        paired?.close()
        relay.close()
        scope.cancel()
    }

    // Signing

    private suspend fun verify() {
        if (ledger.writable(session.server, Ability.Connect) != networkId) throw WalletException(WalletError.ContextChanged)
        requireOpen()
    }

    private fun requireOpen() {
        if (mutable.value is ConnectState.Closed) throw WalletException(WalletError.ContextChanged)
    }

    override fun review(payload: ByteArray): ReviewedTransaction {
        val read = ledger.codec(session.network).decode(payload)
        return ReviewedTransaction(
            ConnectReview.transaction(read, networkId.toString(), session.accountId), read.signingHash.toHexString(),
        )
    }

    override suspend fun registeredKey(): RegisteredKey {
        verify()
        val registered = OffchainKey.registered(ledger.torii(session.server), session.accountId) ?: throw ConnectRefusal(
            "SIGNING_KEY_REQUIRED",
            "This account has no registered off-chain signing key, so the wallet cannot sign raw requests for it.",
        )
        if (registered.publicKeyHex != ledger.key(session).messagePublicKeyHex()) {
            throw ConnectRefusal(
                "SIGNING_KEY_MISMATCH", "This account's registered off-chain signing key is not this wallet's signing key.",
            )
        }
        return registered
    }

    override suspend fun signTransaction(payload: ByteArray, approved: ReviewedTransaction, guard: () -> Unit): ByteArray {
        verify()
        // Read again from the same bytes: what is signed is what was shown.
        if (review(payload) != approved) throw WalletException(WalletError.ContextChanged)
        guard()
        return ledger.key(session).signHash(approved.hashHex.hexToByteArray())
    }

    override suspend fun signMessage(purpose: String, message: ByteArray, approved: RegisteredKey, guard: () -> Unit): ByteArray {
        val account = AccountAddress.fromI105(session.accountId, session.network.addressPrefix).canonicalBytes
        val envelope = OffchainKey.envelope(networkId.bytes(), account, approved.generation, purpose, message)
        guard()
        return ledger.key(session).signMessage(envelope, approved.publicKeyHex)
    }

    private companion object {
        const val APPROVAL_MS = 2 * 60_000L
    }
}
