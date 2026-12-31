package org.sora.irohawallet.live

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.hyperledger.iroha.sdk.connect.ConnectCrypto
import org.hyperledger.iroha.sdk.connect.ConnectDirection
import org.hyperledger.iroha.sdk.connect.ConnectEnvelopeCodec
import org.hyperledger.iroha.sdk.connect.ConnectFrameCodec
import org.hyperledger.iroha.sdk.connect.ConnectProtocolException
import org.hyperledger.iroha.sdk.connect.DecodedFrame
import org.hyperledger.iroha.sdk.connect.FrameType
import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.crypto.SigningAlgorithm
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.ConnectRequest
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.security.MessageDigest
import java.util.UUID

/**
 * Reads and signs for one approved session. Each signature first checks the network again, and
 * calls [ConnectSigner]'s guard right before the key is used.
 */
internal interface ConnectSigner {
    fun review(payload: ByteArray): ReviewedTransaction
    suspend fun registeredKey(): RegisteredKey
    suspend fun signTransaction(payload: ByteArray, approved: ReviewedTransaction, guard: () -> Unit): ByteArray
    suspend fun signMessage(purpose: String, message: ByteArray, approved: RegisteredKey, guard: () -> Unit): ByteArray
}

internal data class ReviewedTransaction(val content: ConnectContent.Transaction, val hashHex: String)

/**
 * An approved pairing, as js/electron/irohaConnectBoundary.ts keeps it: frames strictly in
 * order, one request at a time, and an answer to every request.
 *
 * It is used from one thread at a time. Any broken frame ends it.
 */
internal class ConnectSession(
    private val sessionId: ByteArray,
    private val appKey: ByteArray,
    private val walletKey: ByteArray,
    private val permissions: ConnectPermissions?,
    private val signer: ConnectSigner,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val send: (ByteArray) -> Unit,
    /** Called with the request to show, or with null when there is none. */
    private val onRequest: (ConnectRequest?) -> Unit,
) {
    private class Asked(
        val shown: ConnectRequest,
        val payload: ByteArray,
        val transaction: ReviewedTransaction?,
        val key: RegisteredKey?,
        val expiresAtMs: Long,
        var isAnswered: Boolean = false,
    )

    // The pairing itself used the first sequence number of each side.
    private var nextFromApp = 2L
    private var nextFromServer = 1L
    private var nextFromWallet = 2L

    /** Taken from the moment a request arrives until its answer is sent. */
    private var isBusy = false
    private var asked: Asked? = null
    @Volatile
    private var isClosed = false

    /** False when the app ended the session. */
    fun receive(raw: ByteArray): Boolean {
        if (raw.size > ConnectWire.MAX_FRAME_BYTES) throw ConnectProtocolException("The Connect frame is too large")
        val control = ConnectWire.control(raw)
        val frame = ConnectFrameCodec.decode(raw)
        if (!frame.sessionId().contentEquals(sessionId) || frame.direction != ConnectDirection.APP_TO_WALLET) {
            throw ConnectProtocolException("The Connect frame is not for this session")
        }
        if (control is ConnectWire.Control.ServerEvent) {
            if (frame.sequence != nextFromServer) throw ConnectProtocolException("A Connect server event is out of order")
            nextFromServer += 1
            return true
        }
        if (frame.sequence != nextFromApp) throw ConnectProtocolException("A Connect frame is out of order")
        nextFromApp += 1
        return when {
            control is ConnectWire.Control.Ping -> {
                send(ConnectWire.pong(sessionId, nextFromWallet++, control.nonce))
                true
            }
            frame.type == FrameType.CLOSE -> false
            frame.type == FrameType.CIPHERTEXT -> envelope(frame)
            else -> throw ConnectProtocolException("An approved session has no such Connect frame")
        }
    }

    private fun envelope(frame: DecodedFrame): Boolean {
        val ciphertext = requireNotNull(frame.ciphertext)
        if (ciphertext.direction != ConnectDirection.APP_TO_WALLET) throw ConnectProtocolException("The Connect direction is wrong")
        val opened = ConnectEnvelopeCodec.decodeEnvelope(
            ConnectCrypto.decryptCiphertext(ciphertext.aead(), appKey, sessionId, ConnectDirection.APP_TO_WALLET, frame.sequence),
        )
        if (opened.sequence != frame.sequence) throw ConnectProtocolException("The Connect envelope is out of order")
        when (val payload = opened.payload) {
            is ConnectEnvelopeCodec.ControlClosePayload -> return false
            is ConnectEnvelopeCodec.SignRequestTxPayload -> admit { transaction(payload.txBytes()) }
            is ConnectEnvelopeCodec.SignRequestRawPayload -> admit { message(payload.domainTag, payload.bytes()) }
            // Anything else asks for nothing.
            else -> Unit
        }
        return true
    }

    private fun admit(read: suspend () -> Asked) {
        if (isBusy) {
            refuse("REQUEST_IN_FLIGHT", "Finish the current IrohaConnect approval before sending another request.")
            return
        }
        isBusy = true
        scope.launch {
            try {
                val request = read()
                if (isClosed) return@launch
                asked = request
                onRequest(request.shown)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: ConnectRefusal) {
                finish { refuse(refused.code, refused.message) }
            } catch (_: Exception) {
                finish { refuse("INVALID_REQUEST", "The wallet could not read this request.") }
            }
        }
    }

    private fun transaction(payload: ByteArray): Asked {
        permit("sign_transaction", permissions?.transactions == true)
        if (payload.isEmpty()) throw ConnectRefusal("INVALID_REQUEST", "IrohaConnect transaction request is empty.")
        val reviewed = review(payload)
        return Asked(
            ConnectRequest(newId(), reviewed.content, payload.size, reviewed.hashHex),
            payload, reviewed, null, now() + APPROVAL_MS,
        )
    }

    private fun review(payload: ByteArray): ReviewedTransaction {
        val reviewed = try {
            signer.review(payload)
        } catch (cause: WalletException) {
            throw ConnectRefusal("INVALID_TRANSACTION", "The wallet refused this transaction: it cannot be read completely.", cause)
        }
        if (reviewed.hashHex != IrohaHash.prehash(payload).toHexString()) {
            throw ConnectRefusal("INVALID_TRANSACTION", "The wallet refused this transaction: its review is not bound to it.")
        }
        return reviewed
    }

    private suspend fun message(purpose: String, message: ByteArray): Asked {
        permit("sign_raw", permissions?.messages == true)
        permit("raw-signing domain \"$purpose\"", permissions?.purposes?.contains(purpose) == true)
        OffchainKey.requireReadable(purpose)
        // Only the key that the account has registered can answer, so a person is not asked in vain.
        val key = registeredKey()
        val hash = MessageDigest.getInstance("SHA-256").digest(message).toHexString()
        return Asked(
            ConnectRequest(newId(), ConnectReview.message(purpose, message), message.size, hash),
            message, null, key, now() + APPROVAL_MS,
        )
    }

    private suspend fun registeredKey(): RegisteredKey = try {
        signer.registeredKey()
    } catch (cause: WalletException) {
        throw ConnectRefusal(
            "SIGNING_KEY_UNAVAILABLE", "The account's registered off-chain signing key could not be read from the ledger.", cause,
        )
    }

    private fun permit(what: String, isGranted: Boolean) {
        if (!isGranted) throw ConnectRefusal("PERMISSION_DENIED", "IrohaConnect Open permissions do not grant $what.")
    }

    /** Answers the request with [id] and no other. What went wrong is told to the app and thrown. */
    suspend fun answer(id: String, approve: Boolean) {
        val request = asked?.takeIf { it.shown.id == id && !it.isAnswered && !isClosed } ?: throw WalletException(WalletError.ReviewMissing)
        request.isAnswered = true
        if (now() > request.expiresAtMs) {
            finish { refuse("REQUEST_EXPIRED", "IrohaConnect request approval token has expired.") }
            if (approve) throw WalletException(WalletError.ReviewExpired)
            return
        }
        if (!approve) {
            finish { refuse("USER_REJECTED", "Rejected by user.") }
            return
        }
        try {
            val signature = sign(request)
            requireOpen()
            finish { reply(ConnectEnvelopeCodec.encodeSignResultOkEnvelope(nextFromWallet, signature, SigningAlgorithm.ED25519.wireName)) }
        } catch (cancelled: CancellationException) {
            finish { refuse("SIGNING_FAILED", "The wallet could not sign this request.") }
            throw cancelled
        } catch (refused: ConnectRefusal) {
            finish { refuse(refused.code, refused.message) }
            throw WalletException(WalletError.ContextChanged, refused)
        } catch (cause: Exception) {
            finish { refuse("SIGNING_FAILED", "The wallet could not sign this request.") }
            throw cause
        }
    }

    private suspend fun sign(request: Asked): ByteArray {
        if (request.transaction != null) return signer.signTransaction(request.payload, request.transaction, ::requireOpen)
        val purpose = (request.shown.content as ConnectContent.Message).purpose
        // The key may have been changed or withdrawn while the person decided.
        val key = registeredKey()
        if (key != request.key) {
            throw ConnectRefusal(
                "SIGNING_KEY_CHANGED",
                "This account's registered off-chain signing key changed while the request awaited approval.",
            )
        }
        return signer.signMessage(purpose, request.payload, key, ::requireOpen)
    }

    private fun requireOpen() {
        if (isClosed) throw WalletException(WalletError.ContextChanged)
    }

    /** Frees the one place for a request; a session that ended meanwhile gets no answer. */
    private fun finish(answer: () -> Unit) {
        asked?.payload?.fill(0)
        asked = null
        isBusy = false
        if (isClosed) return
        answer()
        onRequest(null)
    }

    private fun refuse(code: String, why: String) = reply(ConnectEnvelopeCodec.encodeSignResultErrEnvelope(nextFromWallet, code, why))

    private fun reply(envelope: ByteArray) {
        val sequence = nextFromWallet++
        val direction = ConnectDirection.WALLET_TO_APP
        val sealed = ConnectCrypto.encryptEnvelope(envelope, walletKey, sessionId, direction, sequence)
        send(ConnectFrameCodec.encodeCiphertextFrame(sessionId, direction, sequence, sealed))
    }

    fun close() {
        isClosed = true
        asked?.payload?.fill(0)
        asked = null
        appKey.fill(0)
        walletKey.fill(0)
    }

    private fun newId() = UUID.randomUUID().toString()

    private companion object {
        const val APPROVAL_MS = 2 * 60_000L
    }
}
