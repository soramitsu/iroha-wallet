package org.sora.irohawallet.live

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.EndpointStatus
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import java.util.concurrent.ConcurrentHashMap

/** The network identity this device has seen proven before. */
internal interface IdentityPins {
    fun load(network: WalletNetwork): String?
    fun save(network: WalletNetwork, networkId: String)
}

internal class SavedPins(private val preferences: SharedPreferences) : IdentityPins {
    override fun load(network: WalletNetwork): String? = preferences.getString(network.id, null)
    override fun save(network: WalletNetwork, networkId: String) = preferences.edit { putString(network.id, networkId) }
}

/**
 * Proves which network an endpoint is before anything is signed for it.
 *
 * Two public sources must agree: the account capabilities name the NetworkId and address
 * prefix, and the hash of block 1 must be that NetworkId. TAIRA is a testnet and follows a
 * proven reset. MINAMOTO must stay the network this device first proved, until its owner accepts
 * another one. Any other server must be the same network as the official one, and is only read.
 */
internal class Endpoints(
    private val torii: (Server) -> Torii,
    private val pins: IdentityPins,
    private val now: () -> Long,
) {
    private class Proof(val networkId: NetworkId, val atMs: Long)
    private class Inventory(val operations: Set<String>, val atMs: Long)
    private class Finding(val identity: EndpointIdentity, val networkId: NetworkId?, val prefix: Int?)

    private val proofs = ConcurrentHashMap<Server, Proof>()
    private val inventories = ConcurrentHashMap<Server, Inventory>()

    suspend fun inspect(server: Server): EndpointStatus = coroutineScope {
        val operations = async { operationsOrNull(server) }
        val finding = prove(server)
        EndpointStatus(
            server = server,
            identity = finding.identity,
            networkId = finding.networkId?.toString(),
            addressPrefix = finding.prefix,
            offered = operations.await()?.let(Operations::abilities).orEmpty(),
            checkedAtMs = now(),
        )
    }

    /** Pins [networkId] for its owner, but only while the official server proves this very identity. */
    suspend fun accept(server: Server, networkId: String): EndpointStatus {
        val finding = prove(server)
        if (finding.identity == EndpointIdentity.Replaced && finding.networkId.toString() == networkId) {
            pins.save(server.network, networkId)
            // Other servers were compared with the identity before.
            proofs.clear()
        }
        return inspect(server)
    }

    /** The proven NetworkId for a signed read. A recent proof is good enough here. */
    suspend fun trusted(server: Server): NetworkId {
        proofs[server]?.takeIf { now() - it.atMs < READ_PROOF_MS }?.let { return it.networkId }
        return required(prove(server))
    }

    /** Proves the endpoint again and checks that it offers everything [ability] needs. */
    suspend fun writable(server: Server, ability: Ability): NetworkId {
        if (!server.isOfficial) throw WalletException(WalletError.ServerIsReadOnly)
        val networkId = required(prove(server))
        val offered = operationsOrNull(server) ?: throw WalletException(WalletError.OperationNotOffered(null))
        Operations.missing(ability, offered)?.let { throw WalletException(WalletError.OperationNotOffered(it)) }
        return networkId
    }

    private fun required(finding: Finding): NetworkId =
        finding.networkId?.takeIf { finding.identity == EndpointIdentity.Matched }
            ?: throw WalletException(WalletError.EndpointNotVerified(finding.identity))

    private suspend fun prove(server: Server): Finding = coroutineScope {
        val claim = async { attempt { claim(server) } }
        val genesis = async { attempt { genesis(server) } }
        val finding = judge(server, claim.await(), genesis.await())
        if (finding.identity == EndpointIdentity.Matched && finding.networkId != null) {
            // What another server says never becomes what this device expects.
            if (server.isOfficial) pins.save(server.network, finding.networkId.toString())
            proofs[server] = Proof(finding.networkId, now())
        } else {
            proofs.remove(server)
        }
        finding
    }

    private suspend fun judge(server: Server, claim: Result<Pair<NetworkId, Int>>, genesis: Result<NetworkId>): Finding {
        val claimed = claim.getOrNull()
        val proven = genesis.getOrNull()
        val identity = when {
            isUnreachable(claim) && isUnreachable(genesis) ->
                if (listOf(claim, genesis).any { errorOf(it) == WalletError.NotSecured }) EndpointIdentity.NotSecured else EndpointIdentity.Unreachable
            proven?.bytes()?.toHexString() == ARCHIVED_GENESIS -> EndpointIdentity.Blocked
            claimed != null && proven != null && claimed.first != proven -> EndpointIdentity.Conflicting
            claimed == null -> EndpointIdentity.Unverified
            claimed.second != server.network.addressPrefix -> EndpointIdentity.Mismatched
            proven == null -> EndpointIdentity.Unverified
            else -> compared(server, proven.toString())
        }
        return Finding(identity, claimed?.first, claimed?.second)
    }

    /** Whether [networkId] is the network that this device knows under this name. */
    private suspend fun compared(server: Server, networkId: String): EndpointIdentity {
        val pinned = pins.load(server.network)
        if (pinned == networkId) return EndpointIdentity.Matched
        if (server.isOfficial) {
            val isNew = pinned == null || server.network == WalletNetwork.Taira
            return if (isNew) EndpointIdentity.Matched else EndpointIdentity.Replaced
        }
        // The official server decides when it was never asked, or when TAIRA may have been reset.
        val official = prove(Server(server.network))
        return when {
            official.identity != EndpointIdentity.Matched -> EndpointIdentity.Unverified
            official.networkId.toString() == networkId -> EndpointIdentity.Matched
            else -> EndpointIdentity.Mismatched
        }
    }

    private suspend fun claim(server: Server): Pair<NetworkId, Int> {
        val answer = Answer.of(torii(server).read("/v1/accounts/capabilities"), "capabilities")
        if (answer.long("schema_version") != 1L) invalid("capabilities.schema_version")
        return networkId(answer.text("network_id"), "capabilities.network_id") to answer.long("network_prefix").toInt()
    }

    private suspend fun genesis(server: Server): NetworkId {
        val block = Answer.of(torii(server).read("/v1/explorer/blocks/1"), "genesis")
        if (block.long("height") != 1L || block.textOrNull("prev_block_hash") != null) invalid("genesis")
        return networkId(block.text("hash"), "genesis.hash")
    }

    /** The document changes only with a new release of the node, so it is not read for each write. */
    private suspend fun operationsOrNull(server: Server): Set<String>? {
        inventories[server]?.takeIf { now() - it.atMs < INVENTORY_MS }?.let { return it.operations }
        return attempt {
            val document = torii(server).readBytes("/openapi.json", maxBytes = DOCUMENT_BYTES, timeoutMs = DOCUMENT_TIMEOUT_MS)
            try {
                Operations.read(document.inputStream())
            } catch (_: IllegalArgumentException) {
                invalid("openapi.json")
            }
        }.getOrNull()?.also { inventories[server] = Inventory(it, now()) }
    }

    private fun errorOf(result: Result<*>): WalletError? = (result.exceptionOrNull() as? WalletException)?.error

    private fun isUnreachable(result: Result<*>): Boolean =
        errorOf(result).let { it == WalletError.Offline || it == WalletError.TimedOut || it == WalletError.NotSecured }

    private suspend fun <T> attempt(work: suspend () -> T): Result<T> = try {
        Result.success(work())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (cause: WalletException) {
        Result.failure(cause)
    }

    companion object {
        private const val READ_PROOF_MS = 5 * 60_000L
        private const val INVENTORY_MS = 30 * 60_000L
        private const val DOCUMENT_BYTES = 32L * 1024 * 1024
        private const val DOCUMENT_TIMEOUT_MS = 45_000L

        /** A retired deployment. This can only refuse an endpoint, never allow one. */
        private const val ARCHIVED_GENESIS = "cc62233ac63ec4131207a35c28b84d5fb22f0c954bd7b2d0f2edc50541117121"

        fun networkId(literal: String, where: String): NetworkId = try {
            NetworkId.parse(literal)
        } catch (_: IllegalArgumentException) {
            invalid(where)
        }
    }
}
