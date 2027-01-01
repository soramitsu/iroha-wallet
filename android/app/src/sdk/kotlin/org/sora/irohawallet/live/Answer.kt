package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonBoolean
import org.hyperledger.iroha.sdk.json.JsonNull
import org.hyperledger.iroha.sdk.json.JsonNumber
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException

internal fun invalid(where: String): Nothing = throw WalletException(WalletError.InvalidResponse(where))

/**
 * One JSON object of an answer. A missing or mistyped field is an invalid answer and is never
 * replaced by a default; [where] names it for the person who has to report it.
 */
internal class Answer(private val json: JsonObject, val where: String) {
    val names: Set<String> get() = json.keys

    /** Refuses fields this app does not know, where an unknown one could change the meaning. */
    fun exactly(vararg expected: String): Answer {
        if (json.keys != expected.toSet()) invalid("$where fields")
        return this
    }

    fun isNull(name: String): Boolean = field(name) is JsonNull

    fun text(name: String): String = textOrNull(name) ?: invalid("$where.$name")

    fun textOrNull(name: String): String? = when (val value = field(name)) {
        is JsonNull -> null
        is JsonString -> value.value
        else -> invalid("$where.$name")
    }

    fun flag(name: String): Boolean = (field(name) as? JsonBoolean)?.value ?: invalid("$where.$name")

    /** A whole number that is not negative. */
    fun long(name: String): Long = longOrNull(name) ?: invalid("$where.$name")

    fun longOrNull(name: String): Long? = when (val value = field(name)) {
        is JsonNull -> null
        is JsonNumber -> try {
            value.toLongExact().takeIf { it >= 0 } ?: invalid("$where.$name")
        } catch (_: IllegalStateException) {
            // The SDK's answer to a fraction, and to a number that needs more than 64 bits.
            invalid("$where.$name")
        } catch (_: IllegalArgumentException) {
            // An exponent beyond every number.
            invalid("$where.$name")
        }
        else -> invalid("$where.$name")
    }

    /** An identifier that may use all 64 bits, which a [Long] cannot hold. */
    fun unsigned(name: String): ULong =
        (field(name) as? JsonNumber)?.takeIf { it.isInteger }?.text?.toULongOrNull() ?: invalid("$where.$name")

    /** A height, count or time that the ledger spells as decimal text. */
    fun decimal(name: String): Long = decimalOrNull(name) ?: invalid("$where.$name")

    fun decimalOrNull(name: String): Long? = textOrNull(name)?.let {
        if (!DECIMAL.matches(it)) invalid("$where.$name")
        it.toLongOrNull() ?: invalid("$where.$name")
    }

    fun quantity(name: String): Quantity = quantityOrNull(name) ?: invalid("$where.$name")

    fun quantityOrNull(name: String): Quantity? = textOrNull(name)?.let {
        // The ledger has one spelling for each amount.
        Quantity.parse(it)?.takeIf { parsed -> parsed.literal == it } ?: invalid("$where.$name")
    }

    fun inner(name: String): Answer = innerOrNull(name) ?: invalid("$where.$name")

    fun innerOrNull(name: String): Answer? = when (val value = field(name)) {
        is JsonNull -> null
        is JsonObject -> Answer(value, "$where.$name")
        else -> invalid("$where.$name")
    }

    fun rows(name: String): List<Answer> = array(name).map { row(it, "$where.$name") }

    fun member(name: String): Json = field(name)

    /** The value itself, for handing on or comparing as a whole. */
    fun json(name: String): JsonObject = field(name) as? JsonObject ?: invalid("$where.$name")

    fun jsonRows(name: String): List<JsonObject> = array(name).map { it as? JsonObject ?: invalid("$where.$name") }

    fun texts(name: String): List<String> =
        array(name).map { (it as? JsonString)?.value ?: invalid("$where.$name") }

    inline fun <reified T : Enum<T>> choice(name: String): T = choiceOrNull<T>(name) ?: invalid("$where.$name")

    /** A name such as "PAYMENT_SENT" or "PaymentSent" as the enum entry PaymentSent. */
    inline fun <reified T : Enum<T>> choiceOrNull(name: String): T? = textOrNull(name)?.let { spelled ->
        val plain = spelled.replace("_", "")
        enumValues<T>().firstOrNull { it.name.equals(plain, ignoreCase = true) } ?: invalid("$where.$name")
    }

    private fun array(name: String): List<Json> = (field(name) as? JsonArray)?.items ?: invalid("$where.$name")

    private fun field(name: String): Json = json[name] ?: invalid("$where.$name")

    companion object {
        private val DECIMAL = Regex("0|[1-9][0-9]*")

        fun of(json: Json, where: String): Answer = row(json, where)

        fun rows(json: Json, where: String): List<Answer> =
            ((json as? JsonArray) ?: invalid(where)).items.map { row(it, where) }

        private fun row(json: Json, where: String) = Answer(json as? JsonObject ?: invalid(where), where)
    }
}
