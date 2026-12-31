package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.client.HttpTransportExecutor
import org.hyperledger.iroha.sdk.client.transport.TransportRequest
import org.hyperledger.iroha.sdk.client.transport.TransportResponse
import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.sora.irohawallet.core.SecretVault
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import java.io.IOException
import java.util.concurrent.CompletableFuture

/** Answers requests from a script instead of a network, and remembers what was asked. */
internal class FakeNode : HttpTransportExecutor {
    class Reply(
        val status: Int,
        val body: ByteArray,
        val headers: Map<String, String> = emptyMap(),
        val type: String = "application/json",
    ) {
        constructor(status: Int, body: String, headers: Map<String, String> = emptyMap()) : this(status, body.toByteArray(), headers)
    }

    val requests = ArrayList<TransportRequest>()
    private val replies = HashMap<String, ArrayDeque<(TransportRequest) -> Reply>>()

    /** The last reply for a path is repeated. */
    fun on(path: String, vararg answers: (TransportRequest) -> Reply) = apply { replies[path] = ArrayDeque(answers.toList()) }

    fun json(path: String, body: String, status: Int = 200) = on(path, { Reply(status, body) })

    fun norito(path: String, answer: (ByteArray) -> ByteArray) =
        on(path, { request -> Reply(200, answer(request.body), type = "application/x-norito") })

    fun offline(path: String) = on(path, { throw IOException("offline") })

    fun paths(): List<String> = requests.map { it.uri.rawPath }

    override fun execute(request: TransportRequest): CompletableFuture<TransportResponse> {
        requests += request
        val script = replies[request.uri.path]
        val reply = try {
            when {
                script == null -> Reply(404, """{"code":"not_found","message":"no script for ${request.uri}"}""")
                script.size > 1 -> script.removeAt(0)(request)
                else -> script[0](request)
            }
        } catch (failure: IOException) {
            return CompletableFuture<TransportResponse>().apply { completeExceptionally(failure) }
        }
        val response = TransportResponse.builder()
            .setStatusCode(reply.status)
            .setBody(reply.body)
            .addHeader("Content-Type", reply.type)
            .setNetworkProvenance(request.uri, false)
        reply.headers.forEach { (name, value) -> response.addHeader(name, value) }
        return CompletableFuture.completedFuture(response.build())
    }

    companion object {
        /** A well-formed hash literal made from one repeated byte. */
        fun hash(byte: Int): String = HashLiteral.canonicalize(digest(byte))
        fun digest(byte: Int) = ByteArray(32) { if (it == 31) (byte or 1).toByte() else byte.toByte() }

        fun capabilities(networkId: String, prefix: Int) =
            """{"schema_version":1,"network_id":"$networkId","network_prefix":$prefix,"allowed_signing":["ed25519"],"more":{}}"""

        fun block(height: Long, hash: String, previous: String?, total: Int = 1, transactions: String? = hash(0x51)) =
            """{"hash":"$hash","height":$height,"created_at":"2026-12-30T00:00:00Z","prev_block_hash":${quoted(previous)},""" +
                """"transactions_hash":${quoted(transactions)},"transactions_rejected":0,"transactions_total":$total}"""

        private fun quoted(text: String?) = text?.let { "\"$it\"" } ?: "null"

        const val OPENAPI = """{"openapi":"3.1.0","info":{"title":"Torii"},"paths":{
            "/v1/fees/quote":{"post":{"responses":{}}},
            "/v1/pipeline/transactions":{"post":{}},
            "/v1/pipeline/transactions/status":{"get":{"parameters":[]}},
            "/v1/explorer/transactions/{hash}":{"get":{}},
            "/v1/explorer/blocks/{height_or_hash}":{"parameters":[],"get":{}}
        },"components":{"schemas":{"A":{"type":"object"}}}}"""

        fun honest(network: WalletNetwork = WalletNetwork.Taira, genesis: Int = 0x21) = FakeNode()
            .json("/v1/accounts/capabilities", capabilities(hash(genesis), network.addressPrefix))
            .json("/v1/explorer/blocks/1", block(1, hash(genesis), null, transactions = null))
            .json("/openapi.json", OPENAPI)
    }
}

internal class MemoryPins(vararg saved: Pair<WalletNetwork, String>) : IdentityPins {
    val saved = saved.toMap(HashMap())
    override fun load(network: WalletNetwork): String? = saved[network]
    override fun save(network: WalletNetwork, networkId: String) {
        saved[network] = networkId
    }
}

/** Keeps keys in memory, for tests only. */
internal class MemoryVault : SecretVault {
    private val keys = HashMap<String, ByteArray>()
    override fun store(publicKeyHex: String, privateKey: ByteArray) {
        keys[publicKeyHex] = privateKey.copyOf()
    }
    override fun contains(publicKeyHex: String): Boolean = publicKeyHex in keys
    override fun <T> use(publicKeyHex: String, block: (ByteArray) -> T): T =
        block(keys[publicKeyHex]?.copyOf() ?: throw WalletException(WalletError.KeyMissing))
}
