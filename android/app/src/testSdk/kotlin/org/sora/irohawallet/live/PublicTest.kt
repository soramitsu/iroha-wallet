package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.CloudLeaseQuery
import org.sora.irohawallet.core.CloudPoolStatus
import org.sora.irohawallet.core.CloudStorage
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ValidatorStatus
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID

/** The shapes are the ones the JS wallet's own tests use. */
class PublicTest {
    private fun lane(row: String, total: Int = 1) = Json.parse("""{"lane_id":4,"total":$total,"items":[$row]}""")

    private fun validator(self: String = "250", total: String = "1000", metadata: String = "{}") =
        """{"lane_id":4,"validator":"v","peer_id":"p","stake_account":"v","total_stake":"$total","self_stake":"$self",""" +
            """"status":{"type":"Active"},"activation_height":120,"authority_source":"staking","metadata":$metadata}"""

    @Test
    fun `validators keep exact stake`() {
        val row = Public.validators(lane(validator()), 4).single()
        assertEquals(Quantity.require("1000"), row.totalStake)
        assertEquals(ValidatorStatus.Active, row.status)
        assertNull(row.commissionBasisPoints)
        assertFalse("without a published commission", row.acceptsStakeFrom("me"))
        val open = Public.validators(lane(validator(metadata = """{"operator_commission_bps":250}""")), 4).single()
        assertEquals(250, open.commissionBasisPoints)
        assertTrue(open.acceptsStakeFrom("me"))
        val limited = """{"operator_commission_bps":250,"delegation_limit_xor_minor":"1"}"""
        assertFalse(Public.validators(lane(validator(metadata = limited)), 4).single().acceptsStakeFrom("me"))
        refuses { Public.validators(lane(validator(self = "1001")), 4) }
        refuses { Public.validators(lane(validator(total = "1000.0000000001")), 4) }
        refuses { Public.validators(lane(validator()), 5) }
        refuses { Public.validators(lane(validator(), total = 2), 4) }
        refuses { Public.validators(lane("${validator()},${validator()}", total = 2), 4) }
    }

    @Test
    fun `stake is only this account's`() {
        fun share(staker: String) =
            """{"lane_id":4,"validator":"v","staker":"$staker","bonded":"42","lots":[],"metadata":{},""" +
                """"pending_unbonds":[{"request_id":"r","amount":"1.25","release_at_ms":1800000000000,"liability_release_height":90}]}"""
        val (positions, unbonding) = Public.stake(lane("${share("me")},${share("other")}", total = 2), 4, "me")
        assertEquals(Quantity.require("42"), positions.single().bonded)
        assertEquals(Quantity.require("1.25"), unbonding.single().amount)
    }

    @Test
    fun `reward dust is exact and another account's reward is refused`() {
        fun reward(account: String) =
            """{"lane_id":4,"account":"$account","asset":"$XOR_ASSET_ID#$account","claimable":false,"amount":"0.000000001"}"""
        val row = Public.rewards(lane(reward("me")), 4, "me").single()
        assertEquals("0.000000001", row.amount.literal)
        assertFalse(row.claimable)
        refuses { Public.rewards(lane(reward("other")), 4, "me") }
    }

    @Test
    fun `statistics the ledger keeps back stay unknown`() {
        val lanes = Public.lanes(
            Json.parse("""{"version":1,"lanes":[{"id":0,"alias":"core","dataspace_id":0,"visibility":"public"}]}"""),
        )
        val stats = Public.stats(null, null, lanes)
        assertNull(stats.accounts)
        assertNull(stats.supply)
        assertTrue(stats.lanes.single().isPublic)
    }

    @Test
    fun `a dataspace ID may use all 64 bits`() {
        fun lanes(vararg rows: String) = Public.lanes(Json.parse("""{"version":1,"lanes":[${rows.joinToString(",")}]}"""))
        fun row(id: Int, dataspace: String, visibility: String = "public") =
            """{"id":$id,"alias":"lane$id","dataspace_id":$dataspace,"visibility":"$visibility"}"""

        // What TAIRA answered on January 1, 2027.
        val live = lanes(row(0, "0"), row(3, "9884542487407331249", "restricted"), row(5, "3023328293465740382"))
        assertEquals(listOf(0UL, 9_884_542_487_407_331_249UL, 3_023_328_293_465_740_382UL), live.map { it.dataspaceId })
        assertEquals(0L, Public.stakingLane(live)?.id)

        val unordered = lanes(row(0, "0", "restricted"), row(3, "18446744073709551615"), row(5, "7"), row(6, "7"))
        assertEquals("the first dataspace wins over the first lane", 5L, Public.stakingLane(unordered)?.id)
        assertNull(Public.stakingLane(lanes(row(0, "0", "restricted"))))
        listOf("18446744073709551616", "-1", "1.5", "1e3", "null", "\"7\"").forEach { refuses { lanes(row(0, it)) } }
    }

    @Test
    fun `a number too large for a height is an invalid answer`() {
        listOf("9223372036854775808", "1.5", "-1", "1e99999999999").forEach { height ->
            refuses { Answer.of(Json.parse("""{"height":$height}"""), "block").long("height") }
        }
        assertEquals(Long.MAX_VALUE, Answer.of(Json.parse("""{"height":${Long.MAX_VALUE}}"""), "block").long("height"))
    }

    @Test
    fun `statistics are read as the explorer writes them`() {
        val metrics = Json.parse(
            """{"peers":4,"domains":6,"accounts":128,"assets":19,"transactions_accepted":9007199254740993,"transactions_rejected":3,""" +
                """"block":712,"block_created_at":"2026-12-30T19:00:00.250Z","finalized_block":711,""" +
                """"avg_commit_time":{"ms":820},"avg_block_time":{"ms":2010}}""",
        )
        val supply = Json.parse("""{"definition_id":"$XOR_ASSET_ID","holders_total":57,"total_supply":"1000000000.000000001"}""")
        val stats = Public.stats(Answer.of(metrics, "metrics"), Answer.of(supply, "supply"), emptyList())
        assertEquals(9_007_199_254_740_993L, stats.accepted)
        assertEquals(711L, stats.finalizedHeight)
        assertEquals(java.time.Instant.parse("2026-12-30T19:00:00.250Z").toEpochMilli(), stats.lastBlockAtMs)
        assertEquals(820L, stats.commitTimeMs)
        assertEquals("1000000000.000000001", stats.supply?.literal)
        assertEquals(57L, stats.holders)
    }

    private val networkId = "hash:4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91#6774"
    private val networkHex = "4978D0BD15FC32B834672B27BBD8A03653B1DF060A1EEE7E9374D29AF3886D91"
    private val message = "AB".repeat(32)

    private fun bridge(hex: String = networkHex) = Public.bridge(
        Json.parse("""{"network_id":"$hex"}"""),
        NetworkId.parse(networkId),
        Json.parse("""[{"route_id":"taira_eth_xor","revisions":{"1":{"revision":1,"activation":{"activation":"paused","detail":null}}}}]"""),
        Json.parse(
            """{"messages":[{"direction":"outbound","detail":{"message_id":"$message","record":{"network":""" +
                """{"network":"ethereum_mainnet","profile":null},"height":9007199254740993}}}],"next_before":null}""",
        ),
    )

    @Test
    fun `the bridge record belongs to the proven network`() {
        val overview = bridge()
        assertEquals("paused", overview.routes.single().activation)
        assertEquals("1", overview.routes.single().version)
        // Beyond what a JavaScript number could hold.
        assertEquals(9_007_199_254_740_993L, overview.messages.single().height)
        assertEquals("ethereum_mainnet", overview.messages.single().network)
        assertEquals(networkId, overview.networkId)
        refuses { bridge("AB".repeat(32)) }
    }

    @Test
    fun `a lease answers the question that was asked`() {
        val revision = "0123456789abcdef0123456789abcdef01234567"
        val query = CloudLeaseQuery("openai/gpt-oss", revision, CloudStorage.Warm, 168)
        fun lease(repository: String = "openai/gpt-oss", member: String = "me") = Json.parse(
            """{"schema_version":1,"source":{"source_id":"s","repo_id":"$repository","resolved_revision":"$revision"},""" +
                """"pool":{"pool_id":"p","source_id":"s","storage_class":"warm","lease_asset_definition_id":"a","base_fee":"1.25",""" +
                """"lease_term_ms":604800000,"window_expires_at_ms":1760604800000,"active_member_count":1,""" +
                """"status":{"status":"Active","value":null}},"member":{"pool_id":"p","account_id":"$member",""" +
                """"status":{"status":"Active","value":null},"total_paid":"1.25"},"storage_base_fee":"2"}""",
        )
        val found = Public.cloudLease(lease(), query, "me")
        assertEquals(CloudPoolStatus.Active, found.poolStatus)
        assertTrue(found.isMember)
        assertEquals(Quantity.require("1.25"), found.totalPaid)
        refuses { Public.cloudLease(lease(repository = "someone/else"), query, "me") }
        refuses { Public.cloudLease(lease(member = "other"), query, "me") }
    }

    private fun refuses(work: () -> Unit) {
        assertThrows(WalletException::class.java) { work() }
    }
}
