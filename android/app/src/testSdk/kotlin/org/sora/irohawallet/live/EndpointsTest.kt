package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.Server
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.live.FakeNode.Companion.block
import org.sora.irohawallet.live.FakeNode.Companion.capabilities
import org.sora.irohawallet.live.FakeNode.Companion.hash
import org.sora.irohawallet.live.FakeNode.Companion.honest
import javax.net.ssl.SSLHandshakeException

class EndpointsTest {
    private var time = 1_000L

    private fun endpoints(node: FakeNode, pins: IdentityPins = MemoryPins()) =
        Endpoints({ Torii(node, it.origin, pause = {}) }, pins) { time }

    private fun identity(node: FakeNode, network: WalletNetwork = WalletNetwork.Taira, pins: IdentityPins = MemoryPins()) =
        runBlocking { endpoints(node, pins).inspect(Server(network)).identity }

    private fun refusal(work: suspend () -> Unit): WalletError =
        assertThrows(WalletException::class.java) { runBlocking { work() } }.error

    @Test
    fun `two agreeing sources prove the network and what it offers`() = runBlocking {
        val status = endpoints(honest()).inspect(Server(WalletNetwork.Taira))
        assertEquals(EndpointIdentity.Matched, status.identity)
        assertEquals(hash(0x21), status.networkId)
        assertEquals(369, status.addressPrefix)
        // The Parliament operations are missing from this document.
        assertEquals(setOf(Ability.Transfer), status.offered)
    }

    @Test
    fun `sources that disagree never allow a write`() {
        val node = honest().json("/v1/explorer/blocks/1", block(1, hash(0x23), null))
        assertEquals(EndpointIdentity.Conflicting, identity(node))
        assertEquals(
            WalletError.EndpointNotVerified(EndpointIdentity.Conflicting),
            refusal { endpoints(node).writable(Server(WalletNetwork.Taira), Ability.Transfer) },
        )
    }

    @Test
    fun `another network's prefix is a mismatch`() {
        val node = honest().json("/v1/accounts/capabilities", capabilities(hash(0x21), 753))
        assertEquals(EndpointIdentity.Mismatched, identity(node))
    }

    @Test
    fun `one source alone proves nothing`() {
        assertEquals(EndpointIdentity.Unverified, identity(honest().json("/v1/explorer/blocks/1", "{}", 503)))
        assertEquals(EndpointIdentity.Unverified, identity(honest().json("/v1/accounts/capabilities", "{}")))
        // Block 1 must be a genesis block.
        val child = honest().json("/v1/explorer/blocks/1", block(1, hash(0x21), hash(0x31)))
        assertEquals(EndpointIdentity.Unverified, identity(child))
    }

    @Test
    fun `no connection is not the same as a wrong network`() {
        val node = honest().offline("/v1/explorer/blocks/1").offline("/v1/accounts/capabilities")
        assertEquals(EndpointIdentity.Unreachable, identity(node))
    }

    @Test
    fun `a refused secure connection is not blamed on the internet connection`() {
        val refused = { _: Any -> throw SSLHandshakeException("no common key exchange") }
        val claim = "/v1/accounts/capabilities"
        val genesis = "/v1/explorer/blocks/1"
        assertEquals(EndpointIdentity.NotSecured, identity(honest().on(claim, refused).on(genesis, refused)))
        assertEquals(EndpointIdentity.NotSecured, identity(honest().offline(claim).on(genesis, refused)))
    }

    @Test
    fun `the archived deployment stays blocked`() {
        val archived = HashLiteral.canonicalize(ARCHIVED.hexToByteArray())
        val node = honest()
            .json("/v1/accounts/capabilities", capabilities(archived, 369))
            .json("/v1/explorer/blocks/1", block(1, archived, null))
        assertEquals(EndpointIdentity.Blocked, identity(node))
    }

    @Test
    fun `TAIRA follows a reset and MINAMOTO waits for its owner`() {
        val before = hash(0x41)
        val taira = MemoryPins(WalletNetwork.Taira to before)
        assertEquals(EndpointIdentity.Matched, identity(honest(), WalletNetwork.Taira, taira))
        assertEquals(hash(0x21), taira.saved[WalletNetwork.Taira])

        val minamoto = MemoryPins(WalletNetwork.Minamoto to before)
        assertEquals(EndpointIdentity.Replaced, identity(honest(WalletNetwork.Minamoto), WalletNetwork.Minamoto, minamoto))
        assertEquals(before, minamoto.saved[WalletNetwork.Minamoto])
        assertEquals(EndpointIdentity.Matched, identity(honest(WalletNetwork.Minamoto), WalletNetwork.Minamoto))
    }

    private val main = Server(WalletNetwork.Minamoto)
    private val known = hash(0x41)
    private val restarted = hash(0x21)

    @Test
    fun `a new identity is accepted only when both public sources prove it`() = runBlocking {
        val archived = HashLiteral.canonicalize(ARCHIVED.hexToByteArray())
        val claim = "/v1/accounts/capabilities"
        val genesis = "/v1/explorer/blocks/1"
        val unproven = mapOf(
            EndpointIdentity.Conflicting to honest(main.network).json(genesis, block(1, hash(0x23), null)),
            EndpointIdentity.Unverified to honest(main.network).json(genesis, "{}", 503),
            EndpointIdentity.Mismatched to honest(main.network).json(claim, capabilities(restarted, 369)),
            EndpointIdentity.Unreachable to FakeNode().offline(claim).offline(genesis),
            EndpointIdentity.Blocked to honest(main.network).json(claim, capabilities(archived, 753)).json(genesis, block(1, archived, null)),
        )
        for ((identity, node) in unproven) {
            val pins = MemoryPins(main.network to known)
            for (asked in listOf(restarted, archived)) {
                assertEquals(identity, endpoints(node, pins).accept(main, asked).identity)
                assertEquals("$identity", known, pins.saved[main.network])
            }
        }
        // The capabilities alone are missing here, so again only one source speaks.
        val pins = MemoryPins(main.network to known)
        assertEquals(EndpointIdentity.Unverified, endpoints(honest(main.network).json(claim, "{}"), pins).accept(main, restarted).identity)
        // The person was shown another identity than the one the server proves by now.
        assertEquals(EndpointIdentity.Replaced, endpoints(honest(main.network), pins).accept(main, hash(0x23)).identity)
        assertEquals(known, pins.saved[main.network])

        assertEquals(EndpointIdentity.Matched, endpoints(honest(main.network), pins).accept(main, restarted).identity)
        assertEquals(restarted, pins.saved[main.network])
    }

    @Test
    fun `another server cannot offer a new identity`() = runBlocking {
        val pins = MemoryPins(main.network to known)
        val server = Server(main.network, "https://node.example")
        // The official server would have to be accepted first.
        assertEquals(EndpointIdentity.Unverified, endpoints(honest(main.network), pins).accept(server, restarted).identity)
        assertEquals(known, pins.saved[main.network])
    }

    @Test
    fun `a new identity is never accepted by itself`() = runBlocking {
        val pins = MemoryPins(main.network to known)
        val endpoints = endpoints(honest(main.network), pins)
        repeat(3) {
            val status = endpoints.inspect(main)
            assertEquals(EndpointIdentity.Replaced, status.identity)
            assertEquals("the owner sees what there is to accept", restarted, status.networkId)
            refusal { endpoints.trusted(main) }
            refusal { endpoints.writable(main, Ability.Transfer) }
            time += 6 * 60_000L
        }
        assertEquals(known, pins.saved[main.network])
    }

    @Test
    fun `nothing is signed for a new identity until its owner accepts it`() = runBlocking {
        val endpoints = endpoints(honest(main.network), MemoryPins(main.network to known))
        val refused = WalletError.EndpointNotVerified(EndpointIdentity.Replaced)
        assertEquals(false, endpoints.inspect(main).canWrite)
        assertEquals(refused, refusal { endpoints.writable(main, Ability.Transfer) })
        assertEquals("not even a read", refused, refusal { endpoints.trusted(main) })

        assertEquals(true, endpoints.accept(main, restarted).canWrite)
        assertEquals(restarted, endpoints.writable(main, Ability.Transfer).toString())
        assertEquals(restarted, endpoints.trusted(main).toString())
    }

    /** Answers for the official server with [official] and for every other one with [other]. */
    private fun both(official: FakeNode, other: FakeNode) = Endpoints(
        { Torii(if (it.isOfficial) official else other, it.origin, pause = {}) }, pins, { time },
    )

    private val pins = MemoryPins()
    private val other = Server(WalletNetwork.Taira, "https://node.example")

    @Test
    fun `another server must be the network this device knows, and is only read`() = runBlocking {
        val official = honest()
        val endpoints = both(official, honest())
        val status = endpoints.inspect(other)
        assertEquals(EndpointIdentity.Matched, status.identity)
        assertEquals("the official server was asked first", hash(0x21), pins.saved[WalletNetwork.Taira])
        assertEquals(false, status.canWrite)
        assertEquals(hash(0x21), endpoints.trusted(other).toString())
        assertEquals(WalletError.ServerIsReadOnly, refusal { endpoints.writable(other, Ability.Transfer) })
        // Once the network is known, the official server is left alone.
        val before = official.requests.size
        endpoints.inspect(other)
        assertEquals(before, official.requests.size)
    }

    @Test
    fun `another server cannot change what this device expects`() = runBlocking {
        val changed = { FakeNode().json("/v1/accounts/capabilities", capabilities(hash(0x23), 369)).json("/v1/explorer/blocks/1", block(1, hash(0x23), null)) }
        assertEquals(EndpointIdentity.Mismatched, both(honest(), changed()).inspect(other).identity)
        assertEquals(hash(0x21), pins.saved[WalletNetwork.Taira])
        assertEquals(WalletError.EndpointNotVerified(EndpointIdentity.Mismatched), refusal { both(honest(), changed()).trusted(other) })
        // TAIRA was reset: the official server says so first.
        assertEquals(EndpointIdentity.Matched, both(changed(), changed()).inspect(other).identity)
        assertEquals(hash(0x23), pins.saved[WalletNetwork.Taira])
        // Nobody can vouch for it.
        pins.saved.clear()
        val silent = FakeNode().offline("/v1/explorer/blocks/1").offline("/v1/accounts/capabilities")
        assertEquals(EndpointIdentity.Unverified, both(silent, changed()).inspect(other).identity)
        assertNull(pins.saved[WalletNetwork.Taira])
    }

    @Test
    fun `a write proves the endpoint every time but reads may lean on a recent proof`() = runBlocking {
        val node = honest()
        val endpoints = endpoints(node)
        endpoints.trusted(Server(WalletNetwork.Taira))
        endpoints.trusted(Server(WalletNetwork.Taira))
        assertEquals(2, node.requests.size)
        endpoints.writable(Server(WalletNetwork.Taira), Ability.Transfer)
        endpoints.writable(Server(WalletNetwork.Taira), Ability.Transfer)
        assertEquals(3, node.paths().count { it == "/v1/accounts/capabilities" })
        // The large document is read once.
        assertEquals(1, node.paths().count { it == "/openapi.json" })
        time += 6 * 60_000L
        endpoints.trusted(Server(WalletNetwork.Taira))
        assertEquals(4, node.paths().count { it == "/v1/accounts/capabilities" })
    }

    @Test
    fun `a write needs every operation`() {
        assertEquals(
            WalletError.OperationNotOffered("GET /v1/gov/capabilities"),
            refusal { endpoints(honest()).writable(Server(WalletNetwork.Taira), Ability.StrengthenVote) },
        )
        assertEquals(
            WalletError.OperationNotOffered(null),
            refusal { endpoints(honest().json("/openapi.json", "[]")).writable(Server(WalletNetwork.Taira), Ability.Transfer) },
        )
        assertNull(Operations.missing(Ability.Transfer, Operations.read(FakeNode.OPENAPI.byteInputStream())))
    }

    @Test
    fun `a busy server is asked again and a refusal is not`() = runBlocking {
        val slow = FakeNode.Reply(429, "{}", mapOf("Retry-After" to "1"))
        val claim = FakeNode.Reply(200, capabilities(hash(0x21), 369))
        val node = honest().on("/v1/accounts/capabilities", { slow }, { claim })
        endpoints(node).trusted(Server(WalletNetwork.Taira))
        assertEquals(2, node.paths().count { it == "/v1/accounts/capabilities" })

        val refusing = FakeNode().json("/v1/x", """{"code":"nope","message":"no"}""", 403)
        assertEquals(WalletError.Refused(403, "nope", "no"), refusal { Torii(refusing, "https://taira.sora.org", {}).read("/v1/x") })
        assertEquals(1, refusing.requests.size)
        Unit
    }

    private companion object {
        const val ARCHIVED = "cc62233ac63ec4131207a35c28b84d5fb22f0c954bd7b2d0f2edc50541117121"
    }
}
