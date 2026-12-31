package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.SubscriptionChange
import org.sora.irohawallet.core.SubscriptionPlan
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.math.BigInteger
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset

/**
 * Subscribing, and what an owner does to a subscription (js/electron/subscriptionMutationDraft.ts).
 *
 * Only Torii can write the programs that bill a subscription, so it drafts these transactions.
 * Nothing it drafts is taken on trust: this works out the whole result from what the ledger
 * shows and what the person chose, and refuses a draft that differs from it in any instruction.
 */
internal class SubscriptionDrafts(
    private val torii: Torii,
    private val codec: WalletCodec,
    private val caller: Caller,
    private val now: () -> Long,
    private val random: (Int) -> ByteArray,
) {
    private val owner = caller.accountId

    // Subscribing

    suspend fun subscribe(action: WalletAction.Subscribe): Drafted {
        val planId = action.plan.id
        val given = plan(planId)
        val plan = SubscriptionTerms(given)
        // The ledger may have new terms since the person saw them.
        if (plan.shown(planId) != action.plan.copy(name = null)) throw WalletException(WalletError.ContextChanged)
        val id = newId(planId)
        val asked = ask("/v1/subscriptions", json("authority" to owner, "subscription_id" to id, "plan_id" to planId))
        val digest = digest(id)
        val billing = "sub_bill_$digest"
        val usage = "sub_usage_$digest".takeIf { plan.isByUse }
        val grants = plan.isByUse && plan.provider != owner
        val draft = Answer.of(asked.answer, "subscription.draft").exactly(
            "version", "authority", "action", "subscription_id", "plan_id", "billing_trigger_id", "usage_trigger_id",
            "first_charge_ms", "provider_usage_grant_included", "resulting_subscription", "tx_instructions",
        )
        val firstCharge = draft.long("first_charge_ms")
        val isAsked = draft.long("version") == VERSION && draft.text("authority") == owner && draft.text("action") == "create" &&
            draft.text("subscription_id") == id && draft.text("plan_id") == planId &&
            draft.text("billing_trigger_id") == billing && draft.textOrNull("usage_trigger_id") == usage &&
            draft.flag("provider_usage_grant_included") == grants
        if (!isAsked) invalid("subscription.draft")
        plan.requireCharge(firstCharge, asked.between)
        val period = plan.period(firstCharge)
        val state = json(
            "plan_id" to planId,
            "provider" to plan.provider,
            "subscriber" to owner,
            "status" to status("active"),
            "current_period_start_ms" to period.first,
            "current_period_end_ms" to period.last,
            "next_charge_ms" to firstCharge,
            "cancel_at_period_end" to false,
            "cancel_at_ms" to null,
            "failure_count" to 0,
            "usage_accumulated" to json(),
            "billing_trigger_id" to billing,
        )
        if (draft.json("resulting_subscription") != state) invalid("subscription.draft.resulting_subscription")

        val steps = Steps(draft)
        steps.next(
            REGISTER,
            json("Register" to json("Nft" to json("id" to id, "content" to json("subscription" to state, "subscription_live_0" to true)))),
        )
        steps.nextTrigger(billing, billing(id, firstCharge))
        if (usage != null) {
            steps.nextTrigger(
                usage,
                json("version" to 1, "kind" to "usage", "authority" to owner, "subscription_id" to id, "trigger_id" to usage),
            )
        }
        if (grants) {
            // The provider may report use with this one trigger, and do nothing else.
            val permission = json("name" to "CanExecuteTrigger", "payload" to json("trigger" to usage))
            steps.next("iroha.grant", json("Grant" to json("Permission" to json("object" to permission, "destination" to plan.provider))))
        }
        if (plan(planId) != given) throw WalletException(WalletError.ContextChanged)
        return steps.drafted(listOf(ReviewFact.CreatedId(id), ReviewFact.NextCharge(firstCharge)))
    }

    /** As the other apps name one: readable, and never used before. */
    private fun newId(planId: String): String {
        val seed = "$owner-$planId".lowercase().replace(OTHER, "_").trim('_').take(SEED_LENGTH).ifEmpty { "wallet" }
        return "sub_${seed}_${now().toString(BASE_36)}_${random(ID_BYTES).toHexString()}\$subscriptions.universal"
    }

    private suspend fun plan(planId: String): JsonObject {
        var offset = 0L
        while (offset <= MAX_PLANS) {
            val query = listOf("limit" to "$PLANS_PAGE", "offset" to "$offset", "count_mode" to "exact")
            val page = Answer.of(torii.read("/v1/subscriptions/plans", query), "plans")
            val rows = page.rows("items")
            rows.firstOrNull { it.text("plan_id") == planId }?.let { return it.json("plan") }
            offset += rows.size
            if (rows.isEmpty() || offset >= page.long("total")) break
        }
        throw WalletException(WalletError.ContextChanged)
    }

    // What an owner does

    private class Record(val state: JsonObject, val plan: Json)

    private suspend fun record(id: String): Record {
        val answer = Answer.of(torii.read("/v1/subscriptions/${Torii.encoded(id)}"), "subscription")
        if (answer.text("subscription_id") != id) invalid("subscription.subscription_id")
        return Record(answer.json("subscription"), answer.member("plan"))
    }

    suspend fun change(action: WalletAction.ChangeSubscription): Drafted {
        val id = action.subscriptionId
        val current = record(id)
        val state = Answer.of(current.state, "subscription")
        if (state.text("subscriber") != owner) throw WalletException(WalletError.ContextChanged)
        val plan = (current.plan as? JsonObject)?.let(::SubscriptionTerms)
        if (plan != null && plan.provider != state.text("provider")) invalid("subscription.plan.provider")
        val isTimed = action.change == SubscriptionChange.Resume || action.change == SubscriptionChange.ChargeNow
        val mode = if (action.change == SubscriptionChange.CancelAtPeriodEnd) json("mode" to "period_end", "value" to null) else null

        val body = if (mode == null) json("authority" to owner) else json("authority" to owner, "cancel_mode" to mode)
        val asked = ask("/v1/subscriptions/${Torii.encoded(id)}/${action.change.route}", body)
        val name = action.change.route.replace('-', '_')
        val draft = Answer.of(asked.answer, "subscription.draft")
            .exactly("version", "authority", "action", "subscription_id", "details", "tx_instructions")
        val isAsked = draft.long("version") == VERSION && draft.text("authority") == owner && draft.text("action") == name &&
            draft.text("subscription_id") == id
        if (!isAsked) invalid("subscription.draft")
        val details = draft.inner("details").exactly(
            "billing_trigger_id", "billing_trigger_operation", "effective_charge_ms", "cancel_mode", "resulting_subscription",
        )
        val billing = state.text("billing_trigger_id")
        if (details.text("billing_trigger_id") != billing) invalid("subscription.draft.billing_trigger_id")
        if (details.member("cancel_mode") != exactJson(mode)) invalid("subscription.draft.cancel_mode")
        val charge = details.longOrNull("effective_charge_ms")
        if ((charge != null) != isTimed) invalid("subscription.draft.effective_charge_ms")
        // A new period follows from the plan. A charge right now does not move the period.
        if (action.change == SubscriptionChange.Resume) (plan ?: invalid("subscription.plan")).requireCharge(charge!!, asked.between)
        if (action.change == SubscriptionChange.ChargeNow) {
            if (charge!! !in asked.between) throw WalletException(WalletError.WrongClock)
        }
        val result = JsonObject(current.state.members + changes(action.change, state, plan, charge).members)
        if (details.json("resulting_subscription") != result) invalid("subscription.draft.resulting_subscription")

        val operation = details.text("billing_trigger_operation")
        if (operation !in action.change.operations) invalid("subscription.draft.billing_trigger_operation")
        val steps = Steps(draft)
        val spent = steps.guard(id, name, billing, result, isPaused = action.change == SubscriptionChange.Resume)
        val live = if (action.change == SubscriptionChange.Pause) "pause" else "live"
        steps.next(
            SET,
            json("SetKeyValue" to json("Nft" to json("object" to id, "key" to "subscription_${live}_${spent + BigInteger.ONE}", "value" to true))),
        )
        val removes = operation == "unregister" || operation == "replace"
        val keeps = action.change == SubscriptionChange.Keep || action.change == SubscriptionChange.CancelAtPeriodEnd
        if (removes || keeps) {
            val key = "subscription_binding_${digest(id)}"
            steps.next(REMOVE, json("RemoveKeyValue" to json("Trigger" to json("object" to billing, "key" to key))))
            if (removes) {
                steps.next("iroha.unregister", json("Unregister" to json("Trigger" to billing)))
            } else {
                steps.next(SET, json("SetKeyValue" to json("Trigger" to json("object" to billing, "key" to key, "value" to true))))
            }
        }
        if (operation == "register" || operation == "replace") {
            // "Charge now" runs as soon as the transaction is in a block, so it names no time.
            steps.nextTrigger(billing, billing(id, charge.takeIf { action.change == SubscriptionChange.Resume }))
        }
        val fresh = record(id)
        if (fresh.state != current.state || fresh.plan != current.plan) throw WalletException(WalletError.ContextChanged)
        return steps.drafted(listOfNotNull(charge?.let { ReviewFact.NextCharge(it) }))
    }

    /** The fields of a subscription that a change sets. All others have to stay as they are. */
    private fun changes(change: SubscriptionChange, state: Answer, plan: SubscriptionTerms?, charge: Long?): JsonObject = when (change) {
        SubscriptionChange.Pause -> json("status" to status("paused"))
        SubscriptionChange.CancelAtPeriodEnd ->
            json("cancel_at_period_end" to true, "cancel_at_ms" to state.long("current_period_end_ms"))
        SubscriptionChange.Keep -> json("cancel_at_period_end" to false, "cancel_at_ms" to null)
        SubscriptionChange.ChargeNow -> json("next_charge_ms" to charge)
        SubscriptionChange.Resume -> {
            val period = plan!!.period(charge!!)
            json(
                "status" to status("active"),
                "failure_count" to 0,
                "next_charge_ms" to charge,
                "current_period_start_ms" to period.first,
                "current_period_end_ms" to period.last,
            )
        }
    }

    // Questions and instructions

    /** Torii chooses a charge time from its own clock, which has to agree with this one. */
    private class Asked(val answer: Json, val between: LongRange)

    private suspend fun ask(path: String, body: JsonObject): Asked {
        val askedAt = now()
        val answer = torii.ask(path, body, caller)
        return Asked(answer, maxOf(0, askedAt - CLOCK_SKEW_MS)..now() + CLOCK_SKEW_MS)
    }

    private fun billing(id: String, charge: Long?): JsonObject =
        json("version" to 1, "kind" to "billing", "authority" to owner, "subscription_id" to id, "charge_at_ms" to charge)

    private inner class Steps(draft: Answer) {
        private val rows = draft.rows("tx_instructions").map { row ->
            row.exactly("wire_id", "payload_hex")
            row.text("wire_id") to codec.decodeInstruction(row.text("wire_id"), row.text("payload_hex"))
        }
        private var index = 0

        private fun take(wireId: String): JsonObject {
            val (actual, instruction) = rows.getOrNull(index++) ?: invalid(where())
            if (actual != wireId) invalid(where())
            return instruction
        }

        private fun where() = "subscription.draft.tx_instructions[${index - 1}]"

        fun next(wireId: String, expected: JsonObject) {
            if (take(wireId) != expected) invalid(where())
        }

        /** A trigger with this ID whose program does what [summary] says and nothing more. */
        fun nextTrigger(id: String, summary: JsonObject) {
            if (trigger { it.text("id") == id } != summary) invalid(where())
        }

        private fun trigger(accepts: (Answer) -> Boolean): JsonObject {
            val trigger = Answer.of(take(REGISTER), where()).exactly("Register").inner("Register").exactly("Trigger")
                .inner("Trigger").exactly("id", "action")
            if (!accepts(trigger)) invalid(where())
            return codec.subscriptionTrigger(trigger.text("action"))
        }

        /**
         * The first three steps of every change: a program that runs once and only while the
         * subscription is still what it was, the revision that it spends, and its run.
         * Returns the number of that revision.
         */
        fun guard(id: String, action: String, billing: String, result: JsonObject, isPaused: Boolean): BigInteger {
            var guardId = ""
            val summary = trigger { trigger ->
                guardId = trigger.text("id")
                guardId != billing
            }
            val actions = summary["actions"] as? JsonArray ?: invalid(where())
            if (actions.items.none { it == JsonString(action) }) invalid(where())
            val expected = json(
                "version" to 1, "kind" to "owner", "authority" to owner, "trigger_id" to guardId, "subscription_id" to id,
                "paused" to isPaused, "actions" to actions, "resulting_subscription" to result,
            )
            if (summary != expected) invalid(where())

            val removal = Answer.of(take(REMOVE), where()).exactly("RemoveKeyValue").inner("RemoveKeyValue").exactly("Nft")
                .inner("Nft").exactly("object", "key")
            val revision = REVISION.matchEntire(removal.text("key")) ?: invalid(where())
            val number = BigInteger(revision.groupValues[2])
            val isSpendable = removal.text("object") == id && (revision.groupValues[1] == "pause") == isPaused && number < MAX_U64
            if (!isSpendable) invalid(where())
            next("iroha.execute_trigger", json("ExecuteTrigger" to json("trigger" to guardId, "args" to json())))
            return number
        }

        fun drafted(facts: List<ReviewFact>): Drafted {
            if (index != rows.size) invalid("subscription.draft.tx_instructions")
            return Drafted(rows.map { it.second }, facts)
        }
    }

    private val SubscriptionChange.route: String
        get() = when (this) {
            SubscriptionChange.Pause -> "pause"
            SubscriptionChange.Resume -> "resume"
            SubscriptionChange.CancelAtPeriodEnd -> "cancel"
            SubscriptionChange.Keep -> "keep"
            SubscriptionChange.ChargeNow -> "charge-now"
        }

    /** What may happen to the trigger that bills. */
    private val SubscriptionChange.operations: Set<String>
        get() = when (this) {
            SubscriptionChange.Pause -> setOf("none", "unregister")
            SubscriptionChange.Resume, SubscriptionChange.ChargeNow -> setOf("register", "replace")
            SubscriptionChange.CancelAtPeriodEnd, SubscriptionChange.Keep -> setOf("none")
        }

    private fun status(name: String) = json("status" to name, "value" to null)

    /** Names the billing trigger and binds it to the subscription. */
    private fun digest(id: String): String = IrohaHash.prehash(id.toByteArray()).toHexString()

    companion object {
        /** Everything a change of a subscription uses. */
        val operations = listOf("GET /v1/subscriptions/plans", "GET /v1/subscriptions/{subscription_id}", "POST /v1/subscriptions") +
            listOf("pause", "resume", "cancel", "keep", "charge-now").map { "POST /v1/subscriptions/{subscription_id}/$it" }

        private const val VERSION = 1L
        private const val REGISTER = "iroha.register"
        private const val REMOVE = "iroha.remove_key_value"
        private const val SET = "iroha.set_key_value"
        private const val CLOCK_SKEW_MS = 30_000L
        private const val PLANS_PAGE = 100
        private const val MAX_PLANS = 10_000L
        private const val SEED_LENGTH = 28
        private const val ID_BYTES = 4
        private const val BASE_36 = 36
        private val OTHER = Regex("[^a-z0-9_]+")
        private val REVISION = Regex("subscription_(live|pause)_(0|[1-9][0-9]{0,19})")
        private val MAX_U64 = BigInteger.ONE.shiftLeft(64) - BigInteger.ONE
    }
}

/** What a plan charges, and when (the calendar of js/electron/subscriptionMutationDraft.ts). */
internal class SubscriptionTerms(json: JsonObject) {
    private val plan = Answer.of(json, "plan").exactly("provider", "billing", "pricing")
    private val pricing = plan.inner("pricing").exactly("kind", "detail")
    private val cadence = plan.inner("billing").exactly("cadence", "bill_for", "retry_backoff_ms", "max_failures", "grace_ms")
        .inner("cadence").exactly("kind", "detail")
    val provider = plan.text("provider")
    val isByUse = when (pricing.text("kind")) {
        "fixed" -> false
        "usage" -> true
        else -> invalid("plan.pricing.kind")
    }
    private val detail = pricing.inner("detail").apply {
        if (isByUse) exactly("unit_price", "unit_key", "asset_definition") else exactly("amount", "asset_definition")
    }
    private val price: Quantity? = if (isByUse) null else detail.quantity("amount")
    private val unitPrice: Quantity? = if (isByUse) detail.quantity("unit_price") else null
    private val unit: String? = if (isByUse) detail.text("unit_key") else null

    /** Null for a plan that bills on a day of the month. */
    private val periodMs = when (cadence.text("kind")) {
        "fixed_period" -> cadence.inner("detail").exactly("period_ms").long("period_ms")
            .takeIf { it in 1..MAX_PERIOD_MS } ?: invalid("plan.billing.period_ms")
        "monthly_calendar" -> null
        else -> invalid("plan.billing.cadence.kind")
    }
    private val anchor = if (periodMs == null) cadence.inner("detail").exactly("anchor_day", "anchor_time_ms") else null
    private val anchorDay = anchor?.long("anchor_day")?.also { if (it !in 1..31) invalid("plan.billing.anchor_day") }?.toInt() ?: 0
    private val anchorTime = anchor?.long("anchor_time_ms")?.also { if (it >= DAY_MS) invalid("plan.billing.anchor_time_ms") } ?: 0L
    private val isPaidAfterwards = plan.inner("billing").inner("bill_for").exactly("period", "value").let {
        if (!it.isNull("value")) invalid("plan.billing.bill_for")
        when (it.text("period")) {
            "previous_period" -> true
            "next_period" -> false
            else -> invalid("plan.billing.bill_for")
        }
    }

    fun shown(id: String) =
        SubscriptionPlan(id, provider, price, detail.text("asset_definition"), periodMs, unitPrice = unitPrice, unit = unit)

    private fun anchor(month: YearMonth): Long =
        month.atDay(minOf(anchorDay, month.lengthOfMonth())).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + anchorTime

    private fun month(time: Long): YearMonth = YearMonth.from(Instant.ofEpochMilli(time).atOffset(ZoneOffset.UTC))
    private fun anchorUpTo(time: Long): Long = month(time).let { if (time < anchor(it)) anchor(it.minusMonths(1)) else anchor(it) }
    private fun anchorAfter(time: Long): Long = month(time).let { if (time < anchor(it)) anchor(it) else anchor(it.plusMonths(1)) }

    /** The period that a charge at this time pays for. */
    fun period(charge: Long): LongRange {
        if (charge > MAX_TIME_MS) invalid("subscription.draft.charge")
        if (periodMs != null) return if (isPaidAfterwards) charge - periodMs..charge else charge..charge + periodMs
        val current = anchorUpTo(charge)
        return if (isPaidAfterwards) anchorUpTo(current - 1)..current else current..anchorAfter(current)
    }

    fun firstCharge(now: Long): Long = when {
        periodMs != null -> if (isPaidAfterwards) now + periodMs else now
        anchorUpTo(now) == now -> now
        else -> anchorAfter(now)
    }

    /** Refuses a first charge other than the plan's own for the moment it was asked. */
    fun requireCharge(charge: Long, asked: LongRange) {
        val first = firstCharge(asked.first)
        val last = firstCharge(asked.last)
        val isExpected = if (periodMs != null) charge in first..last else charge == first || charge == last
        if (!isExpected) throw WalletException(WalletError.WrongClock)
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val MAX_PERIOD_MS = 36_500 * DAY_MS

        /** The last moment that every calendar in use here knows. */
        const val MAX_TIME_MS = 8_640_000_000_000_000L
    }
}
