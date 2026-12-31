package org.sora.irohawallet.live

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
import org.hyperledger.iroha.sdk.client.CanonicalRequestSigner
import org.hyperledger.iroha.sdk.client.HttpTransportExecutor
import org.hyperledger.iroha.sdk.client.RequestSigner
import org.hyperledger.iroha.sdk.client.ToriiApiException
import org.hyperledger.iroha.sdk.client.ToriiCanonicalRequestAuth
import org.hyperledger.iroha.sdk.client.transport.TransportRequest
import org.hyperledger.iroha.sdk.client.transport.TransportResponse
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.json.Json
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.isRefusedHandshake
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI
import java.net.URLEncoder
import java.time.Duration
import java.util.concurrent.CompletableFuture

/** An account that signs its reads for exactly one network. */
internal class Caller(
    val network: WalletNetwork,
    val networkId: NetworkId,
    val accountId: String,
    private val signer: RequestSigner,
    private val publicKey: ByteArray,
) {
    /** For the SDK's own typed calls. */
    val auth: ToriiCanonicalRequestAuth get() = ToriiCanonicalRequestAuth(accountId, signer, publicKey)

    fun headers(uri: URI, method: String = "GET", body: ByteArray? = null): Map<String, String> =
        CanonicalRequestSigner.buildHeaders(networkId, method, uri, body, accountId, signer, publicKey)
}

/** The bounded requests of one node that the SDK has no typed call for. */
internal class Torii(
    private val executor: HttpTransportExecutor,
    private val origin: String,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun read(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        caller: Caller? = null,
        maxBytes: Long = MAX_BYTES,
        timeoutMs: Long = TIMEOUT_MS,
    ): Json {
        val body = readBytes(path, query, caller, maxBytes, timeoutMs)
        return try {
            Json.parse(body)
        } catch (_: IllegalArgumentException) {
            invalid(path)
        }
    }

    suspend fun readBytes(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        caller: Caller? = null,
        maxBytes: Long = MAX_BYTES,
        timeoutMs: Long = TIMEOUT_MS,
    ): ByteArray {
        val uri = URI(origin + path + query.joinToString("&", "?") { (name, value) -> "$name=${encoded(value)}" }.takeIf { query.isNotEmpty() }.orEmpty())
        for (attempt in 1..ATTEMPTS) {
            val response = answered { executor.execute(request(uri, caller, maxBytes, timeoutMs)) }
            // Only "slow down" is worth another try, and each one is signed anew.
            if (response.statusCode == TOO_MANY_REQUESTS && attempt < ATTEMPTS) {
                pause(retryDelay(response))
                continue
            }
            requireAnswer(response, uri, JSON)
            return response.body
        }
        throw WalletException(WalletError.Refused(TOO_MANY_REQUESTS, null, null))
    }

    /** Sends one Norito question and gives the Norito answer. It is asked once and never repeated. */
    suspend fun exchange(path: String, body: ByteArray, maxBytes: Long): ByteArray {
        val uri = URI(origin + path)
        val response = answered {
            executor.execute(
                TransportRequest.builder()
                    .setMethod("POST")
                    .setUri(uri)
                    .addHeader("Content-Type", NORITO)
                    .addHeader("Accept", NORITO)
                    .setBody(body)
                    .setTimeout(Duration.ofMillis(TIMEOUT_MS))
                    .setMaximumResponseBytes(maxBytes)
                    .build(),
            )
        }
        requireAnswer(response, uri, NORITO)
        return response.body
    }

    /** Sends one signed JSON question that changes nothing by itself. */
    suspend fun ask(path: String, body: Json, caller: Caller, maxBytes: Long = MAX_BYTES): Json {
        val uri = URI(origin + path)
        val bytes = body.toJsonBytes()
        val request = TransportRequest.builder()
            .setMethod("POST")
            .setUri(uri)
            .addHeader("Content-Type", JSON)
            .addHeader("Accept", JSON)
            .setBody(bytes)
            .setTimeout(Duration.ofMillis(TIMEOUT_MS))
            .setMaximumResponseBytes(maxBytes)
        caller.headers(uri, "POST", bytes).forEach { (name, value) -> request.addHeader(name, value) }
        val response = answered { executor.execute(request.build()) }
        requireAnswer(response, uri, JSON)
        return try {
            Json.parse(response.body)
        } catch (_: IllegalArgumentException) {
            invalid(path)
        }
    }

    private fun requireAnswer(response: TransportResponse, uri: URI, type: String) {
        if (response.statusCode != OK) {
            throw refused(ToriiApiException.fromResponse(response.statusCode, response.headers, response.body))
        }
        if (response.redirected || (response.finalUri != null && response.finalUri != uri)) invalid(uri.path)
        val actual = response.headers["Content-Type"]?.singleOrNull()?.substringBefore(';')?.trim()
        if (!actual.equals(type, ignoreCase = true)) invalid(uri.path)
    }

    private fun request(uri: URI, caller: Caller?, maxBytes: Long, timeoutMs: Long): TransportRequest {
        val request = TransportRequest.builder()
            .setMethod("GET")
            .setUri(uri)
            .addHeader("Accept", JSON)
            .setTimeout(Duration.ofMillis(timeoutMs))
            .setMaximumResponseBytes(maxBytes)
        caller?.headers(uri)?.forEach { (name, value) -> request.addHeader(name, value) }
        return request.build()
    }

    private fun retryDelay(response: TransportResponse): Long {
        val seconds = response.headers["Retry-After"]?.singleOrNull()?.trim()?.toLongOrNull()
        return (seconds?.times(1000) ?: DEFAULT_RETRY_DELAY_MS).coerceIn(0, MAX_RETRY_DELAY_MS)
    }

    companion object {
        const val MAX_BYTES = 4L * 1024 * 1024
        const val TIMEOUT_MS = 15_000L
        private const val ATTEMPTS = 3
        private const val DEFAULT_RETRY_DELAY_MS = 1_000L
        private const val MAX_RETRY_DELAY_MS = 10_000L
        private const val JSON = "application/json"
        private const val NORITO = "application/x-norito"
        private const val OK = 200
        private const val TOO_MANY_REQUESTS = 429

        /** One path segment or query value, percent-encoded as canonical requests need it. */
        fun encoded(value: String): String =
            URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
    }
}

/** Waits for the SDK and turns whatever went wrong into something the app can explain. */
internal suspend fun <T> answered(call: () -> CompletableFuture<T>): T = try {
    call().await()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (cause: Exception) {
    throw explained(cause)
}

internal fun explained(cause: Throwable): WalletException {
    val chain = generateSequence(cause) { it.cause }.take(MAX_CAUSES).toList()
    chain.firstNotNullOfOrNull { it as? WalletException }?.let { return it }
    chain.firstNotNullOfOrNull { it as? ToriiApiException }?.let { return refused(it) }
    return when {
        chain.any { it.isRefusedHandshake } -> WalletException(WalletError.NotSecured, cause)
        // OkHttp reports its call timeout this way.
        chain.any { it is InterruptedIOException || it is java.util.concurrent.TimeoutException } ->
            WalletException(WalletError.TimedOut, cause)
        chain.any { it is IOException } -> WalletException(WalletError.Offline, cause)
        else -> WalletException(WalletError.InvalidResponse(cause::class.java.simpleName), cause)
    }
}

private fun refused(answer: ToriiApiException): WalletException = WalletException(
    if (answer.status in ACCOUNT_REFUSALS && answer.code == "canonical_account_not_registered") {
        WalletError.AccountNotOnLedger
    } else {
        WalletError.Refused(answer.status, answer.code, answer.message)
    },
)

/** Account and explorer reads refuse an unknown account with 401, Parliament and the courts with 403. */
private val ACCOUNT_REFUSALS = setOf(401, 403)
private const val MAX_CAUSES = 8
