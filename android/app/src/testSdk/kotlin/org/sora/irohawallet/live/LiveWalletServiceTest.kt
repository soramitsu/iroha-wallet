package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.core.model.FeeChargeKind
import org.hyperledger.iroha.sdk.core.model.FeeChargeLimit
import org.hyperledger.iroha.sdk.core.model.FeePaymentIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.TestAccounts
import org.sora.irohawallet.TestResources
import org.sora.irohawallet.core.Ability
import org.sora.irohawallet.core.Bip39
import org.sora.irohawallet.core.Direction
import org.sora.irohawallet.core.EndpointIdentity
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.VoteChoice
import org.sora.irohawallet.core.VpnExit
import org.sora.irohawallet.core.VpnReceipt
import org.sora.irohawallet.core.VpnReceiptStatus
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.WalletNetwork
import org.sora.irohawallet.core.WalletService
import org.sora.irohawallet.core.WalletSession
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.live.FakeNode.Companion.block
import org.sora.irohawallet.live.FakeNode.Companion.hash

/** Everything that does not need the native bridge. Accounts and signing are tested on a device. */
class LiveWalletServiceTest {
    private val me = TestAccounts.first
    private val friend = TestAccounts.second
    private val session = WalletSession(WalletNetwork.Taira, ALIAS, me.publicKeyHex)
    private val vault = MemoryVault().apply { store(me.publicKeyHex, me.seedHex.hexToByteArray()) }

    private fun service(node: FakeNode = FakeNode.honest(), pins: IdentityPins = MemoryPins()) =
        LiveWalletService(node, FakeRelays(), vault, Bip39(TestResources.words()), pins, pause = {})

    private fun refusal(work: suspend () -> Unit): WalletError =
        assertThrows(WalletException::class.java) { runBlocking { work() } }.error

    // The SDK signs a list as a question of its own.
    private val assets = "/v1/accounts/$ALIAS/assets/query"

    private fun asset(quantity: String, scope: String = "global", account: String = ALIAS) =
        """{"account_id":"$account","asset":"$XOR_ASSET_ID","asset_name":"XOR","asset_alias":null,"scope":"$scope","quantity":"$quantity"}"""

    private fun page(vararg rows: String, next: String? = null) =
        """{"items":[${rows.joinToString(",")}],"next_cursor":${next?.let { "\"$it\"" } ?: "null"}}"""

    @Test
    fun `balances are exact, keep their scope and are read with a signature`() = runBlocking {
        val node = FakeNode.honest().json(assets, page(asset("12345678901234567890.123456789"), asset("1", "dataspace:7")))
        val holdings = service(node).holdings(session)
        assertEquals("12345678901234567890.123456789", holdings[0].quantity.literal)
        assertTrue(holdings[0].isGlobal)
        assertFalse(holdings[1].isGlobal)
        val headers = node.requests.last().headers
        assertEquals(ALIAS, headers.entries.first { it.key.equals("X-Iroha-Account", true) }.value.single())
        assertTrue(headers.keys.any { it.equals("X-Iroha-Public-Key", true) })
    }

    @Test
    fun `another account's balance is refused`() {
        val node = FakeNode.honest().json(assets, page(asset("1", account = friend.taira)))
        assertTrue(refusal { service(node).holdings(session) } is WalletError.InvalidResponse)
    }

    @Test
    fun `an account without funds is explained as such`() {
        val new = "canonical_account_not_registered"
        val reads = mapOf<String, suspend (WalletService) -> Unit>(
            assets to { it.holdings(session) },
            "/v1/accounts/$ALIAS/history/query" to { it.activity(session, null) },
        )
        for ((path, read) in reads) {
            fun refused(status: Int, code: String) =
                refusal { read(service(FakeNode.honest().json(path, """{"code":"$code","message":"unknown account"}""", status))) }
            assertEquals(path, WalletError.AccountNotOnLedger, refused(401, new))
            assertEquals(path, WalletError.AccountNotOnLedger, refused(403, new))
            // Neither the code nor the status is enough alone.
            assertEquals(path, WalletError.Refused(500, new, "unknown account"), refused(500, new))
            assertEquals(path, WalletError.Refused(401, "bad_signature", "unknown account"), refused(401, "bad_signature"))
        }
    }

    @Test
    fun `Parliament and the courts know a new account too`() {
        val refused = """{"code":"canonical_account_not_registered","message":"m"}"""
        val node = FakeNode.honest()
        listOf("capabilities", "citizenship/release", "referenda", "parliament/attempts", "escrows", "court/disputes")
            .forEach { node.json("/v1/gov/$it", refused, 403) }
        assertEquals(WalletError.AccountNotOnLedger, refusal { service(node).parliament(session) })
        assertEquals(WalletError.AccountNotOnLedger, refusal { service(node).courts(session) })
    }

    @Test
    fun `nothing is signed for an endpoint that proves another network`() {
        val node = FakeNode.honest().json(assets, page()).json("/v1/explorer/blocks/1", block(1, hash(0x23), null))
        assertEquals(WalletError.EndpointNotVerified(EndpointIdentity.Conflicting), refusal { service(node).holdings(session) })
        assertFalse(assets in node.requests.map { it.uri.path })
    }

    @Test
    fun `activity keeps direction, amount and result`() = runBlocking {
        val row = """{"id":"a","block_height":9,"block_index":0,"movement_index":0,"source":"instruction","type":"transfer",""" +
            """"status":"committed","direction":"outgoing","account_id":"$ALIAS","counterparty_account_id":"${friend.taira}",""" +
            """"asset_id":null,"asset_definition_id":"$XOR_ASSET_ID","amount":"0.000000001","tx_hash":"${"ab".repeat(32)}",""" +
            """"timestamp_ms":1800000000000,"result_ok":false}"""
        val node = FakeNode.honest().json("/v1/accounts/$ALIAS/history/query", page(row, next = "more"))
        val page = service(node).activity(session, null)
        val movement = page.items.single()
        assertEquals(Direction.Outgoing, movement.direction)
        assertEquals("0.000000001", movement.amount?.literal)
        assertEquals(false, movement.succeeded)
        assertEquals("more", page.nextCursor)
    }

    private fun vpnProfile(available: Boolean) = if (available) {
        listOf("/ip4/203.0.113.7/udp/9443/quic", "ab".repeat(1952), "cd".repeat(32), "relay.example", me.publicKeyHex)
    } else {
        List(5) { "" }
    }.let { (relay, key, digest, server, id) ->
        """{"available":$available,"relay_endpoint":"$relay","supported_exit_classes":["standard","low-latency","high-security"],""" +
            """"default_exit_class":"standard","lease_secs":600,"dns_push_interval_secs":90,"meter_family":"soranet.vpn.standard",""" +
            """"route_pushes":[],"excluded_routes":[],"dns_servers":[],"tunnel_addresses":[],"mtu_bytes":1280,""" +
            """"display_billing_label":"0.05 XOR","operator_account_id":"operator","lease_fee":"0.05","settlement_grace_secs":60,""" +
            """"flow_label_bits":24,"padding_budget_ms":15,"relay_id_hex":"$id","relay_mldsa65_public_key_hex":"$key",""" +
            """"descriptor_commit_hex":"$digest","tls_server_name":"$server","relay_tls_spki_sha256_hex":"$digest",""" +
            """"relay_certificate_sha256_hex":"$digest","directory_snapshot_digest_hex":"$digest"}"""
    }

    private val vpnReceipt = """{"session_id":"${"11".repeat(16)}","account_id":"$ALIAS","exit_class":"low-latency","relay_endpoint":"r",""" +
        """"meter_family":"m","connected_at_ms":1800000000000,"disconnected_at_ms":1800000060000,"duration_ms":60000,"bytes_in":9,""" +
        """"bytes_out":4,"status":"settled","receipt_source":"wsv","quote_id":"${"22".repeat(32)}","payment_tx_hash":"${"33".repeat(32)}",""" +
        """"fee_asset_id":"a","escrow_account_id":"e","operator_account_id":"o","lease_fee":"0.05","earned_fee":"0.000000001",""" +
        """"refunded_fee":"0.049999999","lease_id_hex":"${"44".repeat(32)}","settle_lease_instruction":null}"""

    @Test
    fun `the network's VPN offer and this account's receipts are shown`() = runBlocking {
        val node = FakeNode.honest().json("/v1/vpn/profile", vpnProfile(available = true))
            .json("/v1/vpn/receipts", """{"items":[$vpnReceipt],"total":1}""")
        val vpn = service(node).vpn(session)
        assertTrue(vpn.available)
        assertEquals("/ip4/203.0.113.7/udp/9443/quic", vpn.relay)
        assertEquals(setOf(VpnExit.Standard, VpnExit.LowLatency, VpnExit.HighSecurity), vpn.exits.toSet())
        val receipt = requireNotNull(vpn.receipts).single()
        assertEquals("0.000000001", receipt.fee?.literal)
        assertEquals(VpnReceiptStatus.Settled, receipt.status)
        assertEquals(VpnExit.LowLatency, receipt.exit)
        val asked = node.requests.first { it.uri.path == "/v1/vpn/receipts" }
        assertTrue("receipts are read with a signature", asked.headers.keys.any { it.equals("X-Iroha-Public-Key", true) })
        assertTrue("reading opens no session", node.requests.all { it.method == "GET" })
    }

    @Test
    fun `a network without VPN says so, and receipts it keeps back stay unknown`() = runBlocking {
        val node = FakeNode.honest().json("/v1/vpn/profile", vpnProfile(available = false))
            .json("/v1/vpn/receipts", """{"code":"forbidden","message":"no"}""", 403)
        val vpn = service(node).vpn(session)
        assertFalse(vpn.available)
        assertNull(vpn.relay)
        assertNull(vpn.receipts)
        assertFalse("this app never offers to connect", Ability.Vpn in service().abilities)
    }

    @Test
    fun `the lanes show even when the explorer refuses the account`() = runBlocking {
        suspend fun stats(status: Int, code: String) = service(
            FakeNode.honest().json("/v1/explorer/metrics", """{"code":"$code","message":"m"}""", status)
                .json("/v1/explorer/asset-definitions/$XOR_ASSET_ID/snapshot", """{"code":"$code","message":"m"}""", status)
                .json(
                    "/v1/nexus/lifecycle",
                    """{"version":1,"lanes":[{"id":0,"alias":"nexus","dataspace_id":0,"visibility":"public"}]}""",
                ),
        ).stats(session)
        val new = stats(401, "canonical_account_not_registered")
        assertEquals(WalletError.AccountNotOnLedger, new.refusal)
        assertEquals(null, new.blockHeight)
        assertEquals("nexus", new.lanes.single().alias)
        val refused = stats(429, "rate_limited")
        assertTrue(refused.refusal is WalletError.Refused)
        assertEquals("nexus", refused.lanes.single().alias)
    }

    @Test
    fun `a new account has no receipts, which is not a fault`() = runBlocking {
        for (status in listOf(401, 403)) {
            val node = FakeNode.honest().json("/v1/vpn/profile", vpnProfile(available = false))
                .json("/v1/vpn/receipts", """{"code":"canonical_account_not_registered","message":"m"}""", status)
            assertEquals(emptyList<VpnReceipt>(), service(node).vpn(session).receipts)
        }
    }

    @Test
    fun `evidence is named by its Iroha hash and never uploaded`() = runBlocking {
        val node = FakeNode()
        val literal = service(node).evidenceHash("evidence".byteInputStream())
        // The plain BLAKE2b-256 digest ends in 84; an Iroha hash has its lowest bit set.
        assertTrue(literal, literal.startsWith("hash:1E3453A555A175F8AD94EC2F0D8BFC01D58F0781770A8EEE88894723D7B96885#"))
        assertTrue(node.requests.isEmpty())
    }

    @Test
    fun `every write is offered, and nothing is asked without a key`() {
        assertEquals(Ability.entries.toSet() - Ability.Vpn, service().abilities)
        val node = FakeNode()
        val ballot = WalletAction.CastBallot("r", null, VoteChoice.Aye, XOR_ASSET_ID, Quantity.require("1"), 5)
        val stranger = WalletSession(WalletNetwork.Taira, friend.taira, friend.publicKeyHex)
        assertEquals(WalletError.KeyMissing, refusal { service(node).prepare(stranger, ballot) })
        assertTrue(node.requests.isEmpty())
    }

    @Test
    fun `a wallet without its key cannot start a payment`() {
        val stranger = WalletSession(WalletNetwork.Taira, friend.taira, friend.publicKeyHex)
        val transfer = WalletAction.Transfer(me.taira, XOR_ASSET_ID, Quantity.require("1"))
        assertEquals(WalletError.KeyMissing, refusal { service().prepare(stranger, transfer) })
    }

    @Test
    fun `every charge of a quote is shown exactly`() {
        val quote = Writes.feeQuote(
            FeePaymentIntent.authority(
                listOf(
                    FeeChargeLimit(FeeChargeKind.NEXUS, XOR_ASSET_ID, "0.01"),
                    FeeChargeLimit(FeeChargeKind.PIPELINE_GAS, XOR_ASSET_ID, "0.000000001"),
                ),
            ),
        )
        assertEquals(listOf(FeeKind.Network, FeeKind.Execution), quote.lines.map { it.kind })
        assertEquals("0.000000001", quote.lines[1].maximum.literal)
    }
}
