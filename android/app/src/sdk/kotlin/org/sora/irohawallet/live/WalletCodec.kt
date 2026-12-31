package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonNull
import org.hyperledger.iroha.sdk.json.JsonObject
import org.sora.irohawallet.core.Quantity
import org.sora.irohawallet.core.WalletError
import org.sora.irohawallet.core.WalletException
import java.math.BigInteger

/** The one call into the shared library; tests answer it themselves. */
internal fun interface CodecLibrary {
    fun call(request: ByteArray): ByteArray
}

/** An unsigned transaction: what it says, and exactly the bytes and hash a signature covers. */
internal class UnsignedTransaction(
    /** Every field, as Torii's fee quote reads it. */
    val payload: JsonObject,
    /** The instructions in readable form. */
    val instructions: List<JsonObject>,
    val bytes: ByteArray,
    val signingHash: ByteArray,
)

/** Gives instructions their bytes and reads them back, for the accounts of one network. */
internal class WalletCodec(
    private val networkPrefix: Int,
    private val library: CodecLibrary = CodecLibrary { WalletCodecNative.call(it) },
) {
    /** [payload] has every field of the transaction but its instructions. */
    fun encode(payload: JsonObject, instructions: List<JsonObject>): UnsignedTransaction =
        transaction(ask("encode_payload", "payload" to payload, "instructions" to instructions))

    /**
     * Reads a transaction someone else made. Fails when even one instruction has no readable
     * form, and then nothing may be signed.
     */
    fun decode(payload: ByteArray): UnsignedTransaction {
        val read = transaction(ask("decode_payload", "payload_hex" to payload.toHexString()))
        if (!read.bytes.contentEquals(payload)) invalid("codec.payload_hex")
        return read
    }

    private fun transaction(answer: Answer): UnsignedTransaction {
        val bytes = bytes(answer, "payload_hex")
        val hash = bytes(answer, "signing_hash_hex")
        if (!hash.contentEquals(IrohaHash.prehash(bytes))) invalid("codec.signing_hash_hex")
        return UnsignedTransaction(answer.json("payload"), answer.jsonRows("instructions"), bytes, hash)
    }

    /** What a node's unsigned draft really says. */
    fun decodeInstruction(wireId: String, frameHex: String): JsonObject =
        ask("decode_instruction", "wire_id" to wireId, "frame_hex" to frameHex).json("instruction")

    fun stakingRequest(request: JsonObject): ByteArray = bytes(ask("staking_request", "request" to request), "frame_hex")

    fun stakingPreparation(frame: ByteArray): Answer =
        ask("staking_preparation", "frame_hex" to frame.toHexString()).inner("preparation")

    /** What the program of a subscription's trigger does. Fails for any other program. */
    fun subscriptionTrigger(action: String): JsonObject =
        ask("inspect_subscription_trigger", "action" to action).json("trigger")

    /** The bytes that the separate signature of a SoraCloud lease covers. */
    fun leaseProvenance(payload: JsonObject): ByteArray =
        bytes(send(json("op" to "soracloud_join_provenance", "payload" to payload)), "payload_hex")

    private fun ask(operation: String, vararg fields: Pair<String, Any?>): Answer =
        send(json("op" to operation, "network_prefix" to networkPrefix, *fields))

    private fun send(request: JsonObject): Answer {
        val answer = try {
            Answer.of(Json.parse(library.call(request.toJsonBytes())), "codec")
        } catch (cause: LinkageError) {
            // This build has no codec for the device's processor.
            throw WalletException(WalletError.NotInThisApp, cause)
        } catch (cause: IllegalArgumentException) {
            throw WalletException(WalletError.Unexpected, cause)
        }
        if ("error" in answer.names) throw WalletException(WalletError.InvalidResponse("codec: ${answer.text("error")}"))
        return answer
    }

    private fun bytes(answer: Answer, name: String): ByteArray = try {
        answer.text(name).hexToByteArray()
    } catch (_: IllegalArgumentException) {
        invalid("codec.$name")
    }
}

/** A JSON object in the given order. Amounts are written as their exact decimal text. */
internal fun json(vararg fields: Pair<String, Any?>): JsonObject = JsonObject(fields.associate { (name, value) -> name to jsonValue(value) })

/** The SDK's plain maps and lists as exact JSON. */
internal fun exactJson(value: Any?): Json = jsonValue(value)

private fun jsonValue(value: Any?): Json = when (value) {
    null -> JsonNull
    is Json -> value
    is String -> Json.of(value)
    is Quantity -> Json.of(value.literal)
    is Int -> Json.of(value)
    is Long -> Json.of(value)
    is BigInteger -> Json.of(value)
    is Boolean -> Json.of(value)
    is List<*> -> JsonArray(value.map(::jsonValue))
    is Map<*, *> -> JsonObject(value.entries.associate { (name, field) -> name as String to jsonValue(field) })
    else -> error("No JSON form for ${value::class.java}")
}
