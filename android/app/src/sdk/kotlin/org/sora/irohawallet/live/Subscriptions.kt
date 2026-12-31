package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.client.collections.SubscriptionPlanRow
import org.hyperledger.iroha.sdk.client.collections.SubscriptionRow
import org.hyperledger.iroha.sdk.json.Json
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.Subscription
import org.sora.irohawallet.core.SubscriptionPlan
import org.sora.irohawallet.core.SubscriptionStatus

internal object Subscriptions {
    private class Terms(
        val provider: String,
        val price: Quantity?,
        val assetId: String,
        val periodMs: Long?,
        val unitPrice: Quantity?,
        val unit: String?,
    )

    fun plan(row: SubscriptionPlanRow): SubscriptionPlan {
        val terms = terms(row.provider ?: invalid("plan.provider"), row.billing, row.pricing)
        return SubscriptionPlan(
            row.id, terms.provider, terms.price, terms.assetId, terms.periodMs, unitPrice = terms.unitPrice, unit = terms.unit,
        )
    }

    fun owned(row: SubscriptionRow): Subscription {
        val terms = row.plan?.let { terms(it.stringOrNull("provider") ?: invalid("plan.provider"), it["billing"], it["pricing"]) }
        val isEnding = row.cancelAtPeriodEnd == true
        val status = when (row.status) {
            "active" -> if (isEnding) SubscriptionStatus.Canceling else SubscriptionStatus.Active
            "paused" -> SubscriptionStatus.Paused
            "past_due" -> if (isEnding) SubscriptionStatus.Canceling else SubscriptionStatus.PastDue
            "canceled" -> SubscriptionStatus.Canceled
            "suspended" -> SubscriptionStatus.Suspended
            else -> SubscriptionStatus.Unknown
        }
        return Subscription(
            id = row.id,
            planId = row.planId ?: invalid("subscription.plan_id"),
            provider = row.provider ?: terms?.provider ?: invalid("subscription.provider"),
            status = status,
            price = terms?.price,
            assetId = terms?.assetId,
            // Nothing more is charged once it has ended or is about to.
            nextChargeMs = row.nextChargeMs.takeIf { status == SubscriptionStatus.Active || status == SubscriptionStatus.PastDue },
            periodEndMs = row.currentPeriodEndMs,
            hasOpenCharge = row.failureCount != 0L || row.invoice?.let { Answer.of(it, "invoice").inner("status").text("status") != "paid" } == true,
        )
    }

    private fun terms(provider: String, billing: Json?, pricing: Json?): Terms {
        val cadence = Answer.of(billing ?: invalid("plan.billing"), "plan.billing").inner("cadence")
        val price = Answer.of(pricing ?: invalid("plan.pricing"), "plan.pricing")
        val detail = price.inner("detail")
        val isByUse = price.text("kind") == "usage"
        return Terms(
            provider = provider,
            // A price by use is not one amount, so none is shown as if it were.
            price = when (price.text("kind")) {
                "fixed" -> detail.quantity("amount")
                "usage" -> null
                else -> invalid("plan.pricing.kind")
            },
            assetId = detail.text("asset_definition"),
            periodMs = when (cadence.text("kind")) {
                "fixed_period" -> cadence.inner("detail").long("period_ms")
                "monthly_calendar" -> null
                else -> invalid("plan.billing.cadence.kind")
            },
            unitPrice = if (isByUse) detail.quantity("unit_price") else null,
            unit = if (isByUse) detail.text("unit_key") else null,
        )
    }
}
