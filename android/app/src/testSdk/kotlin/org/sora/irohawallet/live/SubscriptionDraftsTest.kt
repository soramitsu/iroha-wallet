package org.sora.irohawallet.live

import kotlinx.coroutines.runBlocking
import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonBoolean
import org.hyperledger.iroha.sdk.json.JsonNull
import org.hyperledger.iroha.sdk.json.JsonNumber
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.ReviewFact
import org.sora.irohawallet.core.SubscriptionChange
import org.sora.irohawallet.core.SubscriptionPlan
import org.sora.irohawallet.core.WalletAction
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import org.sora.irohawallet.core.XOR_ASSET_ID

/**
 * Real drafts of Torii (js/tests/fixtures/torii-drafts), read by the desktop wallet's addon.
 * Whatever is changed in one, by a single value, the wallet must not sign it.
 */
class SubscriptionDraftsTest {
    private val text = checkNotNull(javaClass.getResource("/subscriptions.json")).readText()
    private val recorded = Json.parse(text) as JsonObject
    private val recordedId = "sub_demo\$subscriptions.universal"
    private val now = 1_800_000_000_000L

    private fun JsonObject.at(vararg path: String): Json = path.fold(this as Json) { json, name -> checkNotNull((json as JsonObject)[name]) }
    private fun Json.text() = (this as JsonString).value

    private val provider = recorded.at("drafts", "create", "resulting_subscription", "provider").text()
    private val planId = recorded.at("drafts", "create", "plan_id").text()
    private val account = recorded.at("drafts", "create", "authority").text()

    private fun plan(byUse: Boolean = false) = json(
        "provider" to provider,
        "billing" to json(
            "cadence" to json("kind" to "fixed_period", "detail" to json("period_ms" to PERIOD)),
            "bill_for" to json("period" to "next_period", "value" to null),
            "retry_backoff_ms" to 86_400_000, "max_failures" to 3, "grace_ms" to 604_800_000,
        ),
        "pricing" to if (byUse) {
            json("kind" to "usage", "detail" to json("unit_price" to "0.024", "unit_key" to "compute_ms", "asset_definition" to XOR_ASSET_ID))
        } else {
            json("kind" to "fixed", "detail" to json("amount" to "120", "asset_definition" to XOR_ASSET_ID))
        },
    )

    private fun shown(byUse: Boolean = false) = SubscriptionPlan(
        planId, provider, if (byUse) null else Quantity.require("120"), XOR_ASSET_ID, PERIOD, "Name",
        if (byUse) Quantity.require("0.024") else null, if (byUse) "compute_ms" else null,
    )

    /** The node and the codec around one recorded draft. [change] can alter anything they say. */
    private inner class Scene(private val name: String, private val change: (String, Json) -> Json = { _, json -> json }) {
        private val isNew = name.startsWith("create")
        var readings = 0
        var asked: JsonObject? = null
        val questions = ArrayList<String>()
        private var id = recordedId

        /** The recording speaks of one subscription and one account; a new one has its own ID. */
        private fun retold(json: Json): Json {
            fun digest(text: String) = IrohaHash.prehash(text.toByteArray()).toHexString()
            return Json.parse(json.toJsonString().replace(digest(recordedId), digest(id)).replace(recordedId, id).replace(account, ALIAS))
        }

        private val node = FakeNode().on(
            "/v1/subscriptions/plans",
            { request ->
                questions += request.uri.query
                val plan = change("plan ${++readings}", plan(name == "create_usage"))
                val row = JsonObject((plan as JsonObject).members + ("id" to JsonString(planId)))
                reply(json("items" to JsonArray(listOf(row)), "next_cursor" to null))
            },
        ).on("/v1/subscriptions", { request -> draft(request.body) })
            .on("/v1/subscriptions/$recordedId", {
                val state = change("state ${++readings}", retold(recorded.at("drafts", name, "current")))
                reply(json("subscription_id" to recordedId, "subscription" to state, "invoice" to null, "plan" to plan()))
            })
            .apply { ROUTES.forEach { on("/v1/subscriptions/$recordedId/$it", { request -> draft(request.body) }) } }

        private fun reply(json: Json) = FakeNode.Reply(200, json.toJsonBytes())

        private fun draft(body: ByteArray): FakeNode.Reply {
            val question = Json.parse(body) as JsonObject
            asked = question
            if (isNew) id = question.at("subscription_id").text()
            val draft = if (isNew) recorded.at("drafts", name) else recorded.at("drafts", name, "response")
            return reply(change("draft", retold(draft)))
        }

        /** Like the real codec, it refuses bytes it does not know and a wire ID that does not fit. */
        private val codec = WalletCodec(369) { request ->
            val fields = Json.parse(request) as JsonObject
            val answer = if (fields.at("op").text() == "decode_instruction") {
                val entry = (recorded.at("instructions") as JsonObject)[fields.at("frame_hex").text()] as? JsonObject
                entry?.takeIf { it["wire_id"] == fields["wire_id"] }
                    ?.let { json("instruction" to change("instruction", retold(it.at("instruction")))) }
            } else {
                (recorded.at("triggers") as JsonObject)[fields.at("action").text()]
                    ?.let { json("trigger" to change("trigger", retold(it))) }
            }
            (answer ?: json("error" to "unknown")).toJsonBytes()
        }

        private val drafts = SubscriptionDrafts(Torii(node, "https://taira.sora.org", {}), codec, caller(), { now }, { ByteArray(it) { 7 } })

        fun run(): Drafted = runBlocking {
            if (isNew) {
                drafts.subscribe(WalletAction.Subscribe(shown(name == "create_usage")))
            } else {
                drafts.change(WalletAction.ChangeSubscription(recordedId, CHANGES.getValue(name)))
            }
        }

        fun refusal(): WalletError = assertThrows(name, WalletException::class.java) { run() }.error
    }

    @Test
    fun `each real draft is accepted as a whole`() {
        for (name in CHANGES.keys) {
            val count = (recorded.at("drafts", name, "response", "tx_instructions") as JsonArray).size
            assertEquals(name, count, Scene(name).run().instructions.size)
        }
        val created = Scene("create").run()
        assertEquals(2, created.instructions.size)
        assertEquals(4, Scene("create_usage").run().instructions.size)
        val id = (created.facts[0] as ReviewFact.CreatedId).id
        assertTrue(id, id.matches(Regex("sub_[a-z0-9_]{1,28}_[0-9a-z]+_07070707\\\$subscriptions\\.universal")))
        assertEquals(ReviewFact.NextCharge(now), created.facts[1])
    }

    @Test
    fun `the plan is asked for by its ID alone`() {
        val scene = Scene("create").apply { run() }
        assertEquals(List(2) { "filter=id = \"$planId\"" }, scene.questions)
    }

    @Test
    fun `only the change is asked for, and a cancellation says when`() {
        assertEquals(json("authority" to ALIAS), Scene("pause").apply { run() }.asked)
        val cancel = json("authority" to ALIAS, "cancel_mode" to json("mode" to "period_end", "value" to null))
        assertEquals(cancel, Scene("cancel_period_end").apply { run() }.asked)
        assertEquals(2, Scene("keep").apply { run() }.readings)
    }

    @Test
    fun `one changed value anywhere in a draft is enough to refuse it`() {
        var tried = 0
        for (name in CHANGES.keys + "create" + "create_usage") {
            for (source in listOf("draft", "instruction", "trigger")) {
                var step = 0
                val steps = ArrayList<Int>()
                Scene(name) { where, json -> json.also { if (where == source) steps += variants(it).size } }.run()
                while (step < steps.size) {
                    repeat(steps[step]) { variant ->
                        var seen = 0
                        val scene = Scene(name) { where, json ->
                            if (where == source && seen++ == step) variants(json)[variant] else json
                        }
                        scene.refusal()
                        tried++
                    }
                    step++
                }
            }
        }
        assertTrue("$tried variants", tried > 1_000)
    }

    @Test
    fun `a missing, repeated or reordered step is refused`() {
        for (name in CHANGES.keys + "create" + "create_usage") {
            val count = Scene(name).run().instructions.size
            val orders = (0 until count).flatMap { index ->
                val whole = (0 until count).toList()
                listOfNotNull(
                    whole - index,
                    whole.take(index + 1) + whole.drop(index),
                    if (index > 0) whole.toMutableList().apply { add(index - 1, removeAt(index)) } else null,
                )
            }
            for (order in orders) {
                Scene(name) { where, json ->
                    if (where != "draft") {
                        json
                    } else {
                        val rows = ((json as JsonObject)["tx_instructions"] as JsonArray).items
                        JsonObject(json.members + ("tx_instructions" to JsonArray(order.map(rows::get))))
                    }
                }.refusal()
            }
        }
    }

    @Test
    fun `terms that changed since they were shown stop everything`() {
        val dearer = { where: String, json: Json ->
            if (where.startsWith("plan")) Json.parse(json.toJsonString().replace("\"120\"", "\"121\"")) else json
        }
        val scene = Scene("create", dearer)
        assertEquals(WalletError.ContextChanged, scene.refusal())
        assertEquals("nothing is asked for", null, scene.asked)
        val meanwhile = Scene("create") { where, json -> if (where == "plan 2") Json.parse(json.toJsonString().replace("604800000", "1")) else json }
        assertEquals(WalletError.ContextChanged, meanwhile.refusal())
        val used = Scene("pause") { where, json -> if (where == "state 2") Json.parse(json.toJsonString().replace("\"failure_count\":0", "\"failure_count\":1")) else json }
        assertEquals(WalletError.ContextChanged, used.refusal())
    }

    @Test
    fun `billing periods are those of the JS wallet`() {
        val rows = Answer.rows(recorded.at("periods"), "periods")
        assertEquals(160, rows.size)
        for (row in rows) {
            val billing = JsonObject(row.json("billing").members + json("retry_backoff_ms" to 1, "max_failures" to 1, "grace_ms" to 1).members)
            val terms = SubscriptionTerms(JsonObject(plan().members + ("billing" to billing)))
            val at = row.long("at")
            assertEquals("$billing $at", row.long("start")..row.long("end"), terms.period(at))
            assertEquals("$billing $at", row.long("first"), terms.firstCharge(at))
        }
    }

    @Test
    fun `a charge time from another clock is refused`() {
        val terms = SubscriptionTerms(plan())
        terms.requireCharge(now + 30_000, now..now + 30_000)
        assertEquals(
            WalletError.WrongClock,
            assertThrows(WalletException::class.java) { terms.requireCharge(now + 30_001, now..now + 30_000) }.error,
        )
    }

    private companion object {
        const val PERIOD = 2_592_000_000L
        val ROUTES = listOf("pause", "resume", "cancel", "keep", "charge-now")
        val CHANGES = mapOf(
            "pause" to SubscriptionChange.Pause,
            "resume" to SubscriptionChange.Resume,
            "charge_now" to SubscriptionChange.ChargeNow,
            "keep" to SubscriptionChange.Keep,
            "cancel_period_end" to SubscriptionChange.CancelAtPeriodEnd,
        )

        /** The same JSON with exactly one value altered, one field added or one left out. */
        fun variants(json: Json): List<Json> = when (json) {
            is JsonObject -> json.members.flatMap { (name, value) ->
                variants(value).map { JsonObject(json.members + (name to it)) } + JsonObject(json.members - name)
            } + JsonObject(json.members + ("extra" to JsonNull))
            is JsonArray -> json.items.flatMapIndexed { index, value ->
                variants(value).map { changed -> JsonArray(json.items.toMutableList().also { it[index] = changed }) }
            }
            is JsonString -> listOf(JsonString(json.value + "0"))
            is JsonNumber -> listOf(Json.of(json.toLongExact() + 1))
            is JsonBoolean -> listOf(Json.of(!json.value))
            is JsonNull -> listOf(Json.of(1))
        }
    }
}
