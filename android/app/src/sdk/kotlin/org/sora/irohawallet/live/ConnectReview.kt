package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString
import org.sora.irohawallet.core.ConnectContent
import org.sora.irohawallet.core.FeeKind
import org.sora.irohawallet.core.FeeLine
import org.sora.irohawallet.core.ReviewedInstruction
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Locale

/** A reason to refuse that the app is told. It never holds anything about this wallet but its account. */
internal class ConnectRefusal(val code: String, override val message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Everything in a transaction that another app made, in readable form. A person approves what
 * is shown here, so a transaction with anything that cannot be shown exactly is refused.
 */
internal object ConnectReview {
    fun transaction(read: UnsignedTransaction, networkId: String, accountId: String): ConnectContent.Transaction {
        val payload = Answer.of(read.payload, "transaction").exactly(*FIELDS)
        val domain = payload.inner("domain").exactly("kind", "value")
        if (domain.text("kind") != "network" || domain.text("value") != networkId) refuse("it is for another network")
        if (payload.text("authority") != accountId) refuse("it is for another account")
        if (!payload.isNull("attachments")) refuse("it has attachments")
        if (read.instructions.size !in 1..MAX_INSTRUCTIONS) refuse("it must have between 1 and $MAX_INSTRUCTIONS instructions")

        val fee = payload.inner("fee_payment").exactly("payer", "value")
        val terms = fee.inner("value")
        val payer = when (fee.text("payer")) {
            "authority" -> null
            "sponsor" -> JsonObject(fee.json("value").members - setOf("charge_limits", "gas_limit")).toJsonString()
            else -> refuse("its fee is paid in an unknown way")
        }
        val createdAt = payload.long("creation_time_ms")
        val metadata = payload.json("metadata")
        return ConnectContent.Transaction(
            instructions = read.instructions.map(::instruction),
            fees = terms.rows("charge_limits").map { line ->
                val kind = when (line.inner("kind").text("kind")) {
                    "nexus" -> FeeKind.Network
                    "pipeline_gas" -> FeeKind.Execution
                    else -> refuse("its fee has an unknown part")
                }
                FeeLine(kind, line.text("asset_definition_id"), line.quantity("max_amount"))
            },
            sponsor = payer?.let { shown(it) },
            gasLimit = if ("gas_limit" in terms.names) terms.longOrNull("gas_limit") else null,
            metadata = metadata.takeIf { it.members.isNotEmpty() }?.toJsonString()?.let { shown(it) },
            expiresAtMs = payload.longOrNull("time_to_live_ms")?.let { Math.addExact(createdAt, it) },
        )
    }

    private fun instruction(json: JsonObject): ReviewedInstruction {
        // {"Transfer":{"Asset":{…}}} is the transfer of an asset.
        val names = ArrayList<String>()
        var fields = json
        while (fields.members.size == 1) {
            val (name, inner) = fields.members.entries.single()
            if (inner !is JsonObject) break
            names += name
            fields = inner
        }
        val rows = ArrayList<Pair<String, String>>()
        fields.members.forEach { (name, value) -> flatten(name, value, rows) }
        if (names.isEmpty() || rows.size > MAX_ROWS) refuse("one of its instructions is too long to show")
        return ReviewedInstruction(names.joinToString(" ") { shown(it) }, rows)
    }

    private fun flatten(name: String, value: Json, rows: MutableList<Pair<String, String>>) {
        when {
            value is JsonObject && value.members.isNotEmpty() ->
                value.members.forEach { (inner, field) -> flatten("$name.$inner", field, rows) }
            value is JsonArray && value.items.any { it is JsonObject || it is JsonArray } ->
                value.items.forEachIndexed { index, item -> flatten("$name[$index]", item, rows) }
            // Plain text is shown without quotes; everything else as the ledger writes it.
            else -> rows += shown(name) to shown((value as? JsonString)?.value ?: value.toJsonString())
        }
    }

    /** A message as text when it is text, and always as its first bytes. */
    fun message(purpose: String, message: ByteArray): ConnectContent.Message {
        val text = if (message.size > MAX_TEXT) {
            null
        } else {
            try {
                Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(message)).toString().ifEmpty { null }
            } catch (_: CharacterCodingException) {
                null
            }
        }
        return ConnectContent.Message(purpose, text?.let { shown(it, keepsLines = true) }, message.copyOf(minOf(message.size, PREVIEW_BYTES)).toHexString())
    }

    /** Characters that would hide or reorder text are written out as their codes. */
    private fun shown(text: String, keepsLines: Boolean = false): String {
        if (text.length > MAX_TEXT) refuse("a part of it is too long to show")
        return buildString {
            for (character in text) {
                val isKept = !OffchainKey.isHidden(character) || character == '\n' && keepsLines
                if (isKept) append(character) else append("\\u%04x".format(Locale.ROOT, character.code))
            }
        }
    }

    private fun refuse(why: String): Nothing =
        throw ConnectRefusal("INVALID_TRANSACTION", "The wallet refused this transaction: $why.")

    private val FIELDS = arrayOf(
        "domain", "authority", "creation_time_ms", "time_to_live_ms", "nonce", "fee_payment", "metadata", "attachments", "instructions",
    )
    private const val MAX_INSTRUCTIONS = 64
    private const val MAX_ROWS = 512
    private const val MAX_TEXT = 4096
    private const val PREVIEW_BYTES = 96
}
