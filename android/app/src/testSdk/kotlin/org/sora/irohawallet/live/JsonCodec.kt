package org.sora.irohawallet.live

import org.hyperledger.iroha.sdk.crypto.IrohaHash
import org.hyperledger.iroha.sdk.json.Json
import org.hyperledger.iroha.sdk.json.JsonArray
import org.hyperledger.iroha.sdk.json.JsonObject
import org.hyperledger.iroha.sdk.json.JsonString

/**
 * Stands in for the shared Rust library, which exists only for Android's processors. It writes
 * JSON where the real one writes Norito, so a test can read and change everything.
 */
internal class JsonCodec(private val change: (JsonObject) -> JsonObject = { it }) : CodecLibrary {
    override fun call(request: ByteArray): ByteArray {
        val fields = Json.parse(request) as JsonObject
        val answer = when (val operation = (fields["op"] as JsonString).value) {
            "encode_payload" -> transaction(
                (fields["payload"] as JsonObject).members, fields["instructions"] as JsonArray,
            )
            "decode_payload" -> {
                val payload = (parsed(fields, "payload_hex") as JsonObject).members
                transaction(payload - "instructions", payload.getValue("instructions") as JsonArray)
            }
            "decode_instruction" -> json("instruction" to parsed(fields, "frame_hex"))
            "staking_request" -> json("frame_hex" to hex(fields["request"]))
            "staking_preparation" -> json("preparation" to parsed(fields, "frame_hex"))
            "soracloud_join_provenance" -> json("payload_hex" to hex(fields["payload"]))
            else -> json("error" to "no $operation")
        }
        return change(answer).toJsonBytes()
    }

    private fun transaction(payload: Map<String, Json>, instructions: JsonArray): JsonObject {
        val whole = JsonObject(payload + ("instructions" to instructions))
        return json(
            "payload" to whole,
            "instructions" to instructions,
            "payload_hex" to hex(whole),
            "signing_hash_hex" to IrohaHash.prehash(whole.toJsonBytes()).toHexString(),
        )
    }

    private fun hex(value: Json?) = requireNotNull(value).toJsonBytes().toHexString()

    private fun parsed(fields: JsonObject, name: String) = Json.parse((fields[name] as JsonString).value.hexToByteArray())
}
