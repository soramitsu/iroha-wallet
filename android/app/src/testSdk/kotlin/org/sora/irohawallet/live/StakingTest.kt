package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.Debit
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID
import org.sora.irohawallet.live.FakeNode.Companion.digest
import org.sora.irohawallet.live.FakeNode.Companion.hash

/** The ledger's plan is signed only when it moves exactly what was asked for. */
class StakingTest {
    private val networkId = hash(0x21)
    private val amount = Quantity.require("5.000000001")
    private val bond = WalletAction.Stake("validator", 4, amount, "peer", 250)
    private val withdrawal = WalletAction.WithdrawStake(digest(0x41).toHexString(), "validator", 4)

    private fun rows(row: String) = """{"lane_id":4,"total":1,"items":[$row]}"""

    private fun validator(commission: Int = 250, peer: String = "peer", status: String = "Active") =
        """{"lane_id":4,"validator":"validator","peer_id":"$peer","stake_account":"validator","total_stake":"1000",""" +
            """"self_stake":"250","status":{"type":"$status"},"activation_height":120,"authority_source":"staking",""" +
            """"metadata":{"operator_commission_bps":$commission}}"""

    private val share = """{"lane_id":4,"validator":"validator","staker":"me","bonded":"42","lots":[],"metadata":{},""" +
        """"pending_unbonds":[{"request_id":"${withdrawal.requestId}","amount":"1.25","release_at_ms":1000,"liability_release_height":8}]}"""

    private fun plan(
        source: String = "$XOR_ASSET_ID#me",
        destination: String = "$XOR_ASSET_ID#pool",
        amount: String = this.amount.literal,
        last: Int = 17,
        precondition: String = """{"operation":"Bond","value":{"peer_id":"peer","activation_height":120}}""",
    ) = """{"kind":"Monetary","value":{"network_scope":{"scope":"Network","value":"$networkId"},"valid_until_height":$last,""" +
        """"source_asset":"$source","destination_asset":"$destination","amount":"$amount","precondition":$precondition}}"""

    private val withdrawalPlan = plan(
        source = "$XOR_ASSET_ID#pool", destination = "$XOR_ASSET_ID#me", amount = "1.25", precondition = """{"operation":"Unbond","value":{}}""",
    )

    private fun rewards(beneficiary: String = "me", amount: String = "0.000000001") =
        """{"kind":"Claim","value":{"network_scope":{"scope":"Network","value":"$networkId"},"valid_until_height":17,""" +
            """"fee_claim":{"beneficiary_id":"$beneficiary","source_asset":"$XOR_ASSET_ID#pool",""" +
            """"destination_asset":"$XOR_ASSET_ID#me","amount":"$amount"}}}"""

    private fun prepared(
        plan: String,
        balances: List<String> = listOf("$XOR_ASSET_ID#me", "$XOR_ASSET_ID#pool"),
        network: String = networkId,
        asset: String = XOR_ASSET_ID,
        time: Long = 1000,
        request: (String) -> String = { it },
    ) = { asked: ByteArray ->
        val pairs = balances.joinToString(",") { """{"asset":"$it","balance":"100"}""" }
        (
            """{"request":${request(asked.decodeToString())},"network_id":"$network","xor_asset_definition_id":"$asset","observed_height":7,""" +
                """"assumed_execution_height":8,"observed_ledger_time_ms":$time,"balances":[$pairs],"plan":$plan}"""
            ).toByteArray()
    }

    private fun draft(
        action: WalletAction,
        answer: (ByteArray) -> ByteArray,
        validator: String = validator(),
        node: FakeNode = FakeNode(),
    ): Drafted = runBlocking {
        node.json("/v1/nexus/public-lanes/4/validators", rows(validator))
            .json("/v1/nexus/public-lanes/4/stake", rows(share))
            .norito("/v1/nexus/staking/prepare", answer)
        Staking(Torii(node, "https://taira.sora.org", {}), WalletCodec(369, JsonCodec()), NetworkId.parse(networkId), "me").draft(action)
    }

    private fun refusal(action: WalletAction, answer: (ByteArray) -> ByteArray, validator: String = validator()): WalletError =
        assertThrows(WalletException::class.java) { draft(action, answer, validator) }.error

    @Test
    fun `a bond signs the ledger's own plan for the exact amount`() {
        val node = FakeNode()
        val drafted = draft(bond, prepared(plan()), node = node)
        val body = """{"validator":"validator","staker":"me","amount":"5.000000001"}"""
        assertEquals(
            """{"lane_id":4,"valid_for_blocks":10,"operation":{"kind":"Bond","value":$body}}""",
            node.requests.last().body.decodeToString(),
        )
        assertEquals(17L, drafted.lastBlock)
        assertEquals(listOf(ReviewFact.LastBlock(17)), drafted.facts)
        val value = plan().removePrefix("""{"kind":"Monetary","value":""").removeSuffix("}")
        assertEquals(
            """{"BondPublicLaneStake":{"lane_id":4,${body.drop(1).dropLast(1)},"metadata":{"operator_commission_bps":250},""" +
                """"monetary_plan":$value}}""",
            drafted.instructions.single().toJsonString(),
        )
    }

    @Test
    fun `a validator that changed since it was chosen takes no stake`() {
        val answer = prepared(plan())
        assertEquals(WalletError.ValidatorTermsChanged, refusal(bond, answer, validator(commission = 300)))
        assertEquals(WalletError.ValidatorUnavailable, refusal(bond, answer, validator(peer = "other")))
        assertEquals(WalletError.ValidatorUnavailable, refusal(bond, answer, validator(status = "Exiting")))
        assertEquals(WalletError.ValidatorUnavailable, refusal(bond.copy(validator = "nobody"), answer))
    }

    @Test
    fun `a plan that does anything else is refused`() {
        val wrong = mapOf(
            "another amount" to prepared(plan(amount = "5.000000002")),
            "someone else's balance" to prepared(plan(source = "$XOR_ASSET_ID#friend"), listOf("$XOR_ASSET_ID#friend", "$XOR_ASSET_ID#pool")),
            "another asset" to prepared(plan(destination = "other#pool"), listOf("$XOR_ASSET_ID#me", "other#pool")),
            "a balance that was not reported" to prepared(plan(), listOf("$XOR_ASSET_ID#me")),
            "one more balance" to prepared(plan(), listOf("$XOR_ASSET_ID#me", "$XOR_ASSET_ID#pool", "$XOR_ASSET_ID#x")),
            "another peer" to prepared(plan(precondition = """{"operation":"Bond","value":{"peer_id":"other","activation_height":120}}""")),
            "another operation" to prepared(plan(precondition = """{"operation":"Unbond","value":{}}""")),
            "a longer life" to prepared(plan(last = 18)),
            "another network" to prepared(plan(), network = hash(0x23)),
            "another plan" to prepared(rewards()),
            "another XOR" to prepared(plan(), asset = "other"),
            "another question" to prepared(plan(), request = { it.replace("5.000000001", "6") }),
        )
        for ((what, answer) in wrong) assertTrue(what, refusal(bond, answer) is WalletError.InvalidResponse)
    }

    @Test
    fun `a withdrawal waits for its date and brings back the exact amount`() {
        val drafted = draft(withdrawal, prepared(withdrawalPlan))
        assertEquals(
            listOf(ReviewFact.Receives(Debit(XOR_ASSET_ID, Quantity.require("1.25"))), ReviewFact.LastBlock(17)), drafted.facts,
        )
        // The public list names it in plain hex, the instruction with a checksum.
        assertTrue(""""request_id":"${hash(0x41)}"""" in drafted.instructions.single().toJsonString())
        assertEquals(WalletError.WithdrawalUnavailable, refusal(withdrawal, prepared(withdrawalPlan, time = 999)))
        assertEquals(WalletError.WithdrawalUnavailable, refusal(withdrawal.copy(requestId = digest(0x43).toHexString()), prepared(withdrawalPlan)))
        assertTrue(refusal(withdrawal, prepared(plan())) is WalletError.InvalidResponse)
    }

    @Test
    fun `rewards are claimed only for this account and only when there are some`() {
        val claim = WalletAction.ClaimRewards(4)
        val drafted = draft(claim, prepared(rewards()))
        assertEquals(ReviewFact.Receives(Debit(XOR_ASSET_ID, Quantity.require("0.000000001"))), drafted.facts.first())
        assertTrue(drafted.instructions.single().toJsonString().startsWith("""{"ClaimPublicLaneRewards":{"lane_id":4,"account":"me","claim_plan":{"""))
        for (wrong in listOf(rewards(beneficiary = "friend"), rewards(amount = "0"), plan())) {
            assertTrue(refusal(claim, prepared(wrong)) is WalletError.InvalidResponse)
        }
    }
}
