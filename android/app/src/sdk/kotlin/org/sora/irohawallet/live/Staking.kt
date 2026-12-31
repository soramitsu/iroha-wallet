package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.core.model.NetworkId
import org.hyperledger.iroha.sdk.core.util.HashLiteral
import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.Debit
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID

/**
 * Prepares staking, as js/electron/stakingReview.ts does.
 *
 * The ledger prepares an exact plan of what moves between which balances. The plan is signed,
 * so everything in it is compared with what was asked for, on this network and in XOR only.
 */
internal class Staking(
    private val torii: Torii,
    private val codec: WalletCodec,
    private val networkId: NetworkId,
    private val accountId: String,
) {
    suspend fun draft(action: WalletAction): Drafted = when (action) {
        is WalletAction.Stake -> bond(action)
        is WalletAction.WithdrawStake -> withdraw(action)
        is WalletAction.ClaimRewards -> claim(action)
        else -> throw WalletException(WalletError.NotInThisApp)
    }

    private suspend fun bond(action: WalletAction.Stake): Drafted {
        val record = Public.validators(torii.read("${path(action.laneId)}/validators"), action.laneId)
            .firstOrNull { it.accountId == action.validator }
        val activation = record?.activationHeight
        if (record == null || activation == null || !record.acceptsStakeFrom(accountId) || record.peerId != action.peerId) {
            throw WalletException(WalletError.ValidatorUnavailable)
        }
        val commission = record.commissionBasisPoints.takeIf { action.validator != accountId }
        if (commission != action.commissionBasisPoints) throw WalletException(WalletError.ValidatorTermsChanged)

        val intent = json("validator" to action.validator, "staker" to accountId, "amount" to action.amount)
        val prepared = prepare(action.laneId, "Bond", intent)
        val plan = monetary(prepared, action.amount)
        owned(plan, "source_asset", accountId)
        val terms = precondition(plan, "Bond")
        if (terms.text("peer_id") != action.peerId || terms.long("activation_height") != activation) invalid("staking.plan.precondition")
        return drafted(
            "BondPublicLaneStake",
            prepared,
            "lane_id" to action.laneId,
            "validator" to action.validator,
            "staker" to accountId,
            "amount" to action.amount,
            "metadata" to (commission?.let { json(Public.COMMISSION to it) } ?: json()),
            "monetary_plan" to prepared.plan,
        )
    }

    private suspend fun withdraw(action: WalletAction.WithdrawStake): Drafted {
        val pending = Public.stake(torii.read("${path(action.laneId)}/stake"), action.laneId, accountId).second
            .firstOrNull { it.requestId == action.requestId && it.validator == action.validator }
            ?: throw WalletException(WalletError.WithdrawalUnavailable)
        // The public read gives plain hex where the signed form is a hash with its checksum.
        val requestId = HashLiteral.canonicalize(action.requestId)
        val intent = json("validator" to action.validator, "staker" to accountId, "request_id" to requestId)
        val prepared = prepare(action.laneId, "FinalizeUnbond", intent)
        val plan = monetary(prepared, pending.amount)
        owned(plan, "destination_asset", accountId)
        precondition(plan, "Unbond")
        if (prepared.ledgerTimeMs < pending.releaseAtMs || prepared.executionHeight < pending.liabilityEndHeight) {
            throw WalletException(WalletError.WithdrawalUnavailable)
        }
        return drafted(
            "FinalizePublicLaneUnbond",
            prepared,
            "lane_id" to action.laneId,
            "validator" to action.validator,
            "staker" to accountId,
            "request_id" to requestId,
            "monetary_plan" to prepared.plan,
            receives = pending.amount,
        )
    }

    private suspend fun claim(action: WalletAction.ClaimRewards): Drafted {
        val prepared = prepare(action.laneId, "ClaimRewards", json("recipient" to accountId))
        if (prepared.kind != "Claim") invalid("staking.plan.kind")
        val claim = Answer.of(prepared.plan, "staking.plan").inner("fee_claim")
        if (claim.text("beneficiary_id") != accountId) invalid("staking.plan.beneficiary_id")
        owned(claim, "destination_asset", accountId)
        prepared.requireBalances(claim)
        val amount = claim.quantity("amount").takeUnless { it.isZero } ?: invalid("staking.plan.amount")
        return drafted(
            "ClaimPublicLaneRewards",
            prepared,
            "lane_id" to action.laneId,
            "account" to accountId,
            "claim_plan" to prepared.plan,
            receives = amount,
        )
    }

    private class Prepared(
        val kind: String,
        val plan: JsonObject,
        val lastBlock: Long,
        val executionHeight: Long,
        val ledgerTimeMs: Long,
        private val balances: List<String>,
    ) {
        /** The plan moves nothing but the two balances the ledger reported with it. */
        fun requireBalances(movement: Answer) {
            val moved = setOf(movement.text("source_asset"), movement.text("destination_asset"))
            if (balances.size != moved.size || balances.toSet() != moved || moved.any { !it.startsWith("$XOR_ASSET_ID#") }) {
                invalid("staking.balances")
            }
        }
    }

    private suspend fun prepare(laneId: Long, kind: String, intent: JsonObject): Prepared {
        val request = codec.stakingRequest(
            json(
                "lane_id" to laneId,
                "valid_for_blocks" to VALID_FOR_BLOCKS,
                "operation" to json("kind" to kind, "value" to intent),
            ),
        )
        val answer = codec.stakingPreparation(torii.exchange(PREPARE, request, ANSWER_BYTES))
        // Compared as bytes, so that two spellings of one value cannot matter.
        if (!codec.stakingRequest(answer.json("request")).contentEquals(request)) invalid("staking.request")
        if (answer.text("network_id") != networkId.toString()) invalid("staking.network_id")
        if (answer.text("xor_asset_definition_id") != XOR_ASSET_ID) invalid("staking.xor_asset_definition_id")
        val observed = answer.long("observed_height")
        val execution = answer.long("assumed_execution_height")
        val plan = answer.inner("plan")
        val value = plan.inner("value")
        val scope = value.inner("network_scope")
        if (scope.text("scope") != "Network" || scope.text("value") != networkId.toString()) invalid("staking.network_scope")
        val lastBlock = value.long("valid_until_height")
        if (observed < 1 || execution != observed + 1 || lastBlock != observed + VALID_FOR_BLOCKS) invalid("staking.heights")
        return Prepared(
            plan.text("kind"),
            plan.json("value"),
            lastBlock,
            execution,
            answer.long("observed_ledger_time_ms"),
            answer.rows("balances").map { it.text("asset") },
        )
    }

    private fun monetary(prepared: Prepared, amount: Quantity): Answer {
        if (prepared.kind != "Monetary") invalid("staking.plan.kind")
        val plan = Answer.of(prepared.plan, "staking.plan")
        prepared.requireBalances(plan)
        if (plan.quantity("amount") != amount) invalid("staking.plan.amount")
        return plan
    }

    private fun owned(movement: Answer, side: String, owner: String) {
        if (movement.text(side) != "$XOR_ASSET_ID#$owner") invalid("${movement.where}.$side")
    }

    private fun precondition(plan: Answer, operation: String): Answer = plan.inner("precondition").run {
        if (text("operation") != operation) invalid("staking.plan.precondition")
        inner("value")
    }

    private fun drafted(
        name: String,
        prepared: Prepared,
        vararg fields: Pair<String, Any?>,
        receives: Quantity? = null,
    ) = Drafted(
        json(name to json(*fields)),
        listOfNotNull(receives?.let { ReviewFact.Receives(Debit(XOR_ASSET_ID, it)) }, ReviewFact.LastBlock(prepared.lastBlock)),
        prepared.lastBlock,
    )

    private fun path(laneId: Long) = "/v1/nexus/public-lanes/$laneId"

    private companion object {
        const val PREPARE = "/v1/nexus/staking/prepare"

        /** A short window; the ledger limits it further to its own epoch. */
        const val VALID_FOR_BLOCKS = 10L
        const val ANSWER_BYTES = 256L * 1024
    }
}
