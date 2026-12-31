package org.sora.irohawallet.live

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encoding.decodeStructure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromStream
import org.sora.irohawallet.core.Ability
import java.io.InputStream

/** The endpoint operations a feature needs before anything may be signed for it. */
internal object Operations {
    /** Quoting, sending and proving one transaction. */
    private val transaction = listOf(
        "POST /v1/fees/quote",
        "POST /v1/pipeline/transactions",
        "GET /v1/pipeline/transactions/status",
        "GET /v1/explorer/transactions/{hash}",
        "GET /v1/explorer/blocks/{identifier}",
    )

    private val parliament = listOf(
        "GET /v1/gov/capabilities",
        "GET /v1/gov/citizenship/release",
        "GET /v1/gov/parliament/attempts",
        "GET /v1/gov/referenda",
    )

    private val court = listOf(
        "GET /v1/gov/court/disputes",
        "GET /v1/gov/escrows",
        "GET /v1/gov/escrows/{escrow_id}",
    )

    private val staking = listOf(
        "GET /v1/nexus/public-lanes/{lane_id}/validators",
        "GET /v1/nexus/public-lanes/{lane_id}/stake",
        "POST /v1/nexus/staking/prepare",
    )

    private val lease = listOf("POST /v1/soracloud/hf/lease/join", "GET /v1/soracloud/hf/lease/status")

    /** Only the abilities this app has. */
    private val required: Map<Ability, List<String>> = mapOf(
        Ability.Transfer to transaction,
        Ability.StrengthenVote to parliament + transaction,
        Ability.Vote to parliament + transaction,
        Ability.Civic to parliament + transaction,
        Ability.Escrow to court + transaction,
        Ability.Stake to staking + transaction,
        Ability.CloudLease to lease + transaction,
        Ability.Subscribe to SubscriptionDrafts.operations + transaction,
        Ability.Meet to listOf("GET /v1/kaigi/calls/{call_id}", "GET /v1/kaigi/calls/{call_id}/signals") + transaction,
        // A transaction that the app asks for is sent by the app itself.
        Ability.Connect to listOf("POST /v1/connect/session"),
    )

    fun missing(ability: Ability, offered: Set<String>): String? =
        (required[ability] ?: return ability.name).firstOrNull { normalized(it) !in offered }

    fun abilities(offered: Set<String>): Set<Ability> = required.keys.filterTo(HashSet()) { missing(it, offered) == null }

    /** Parameter names do not matter: "/blocks/{identifier}" and "/blocks/{height}" are one operation. */
    fun normalized(operation: String): String = operation.replace(PARAMETER, "{}")

    /**
     * The "METHOD /path" list of an OpenAPI document. The document is several megabytes, so
     * only its paths are kept while it is read.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun read(document: InputStream): Set<String> =
        json.decodeFromStream(Document, document).flatMapTo(HashSet()) { (path, methods) ->
            methods.map { normalized("${it.uppercase()} $path") }
        }

    private val PARAMETER = Regex("\\{[^}]*\\}")
    private val json = Json { ignoreUnknownKeys = true }

    private object Document : DeserializationStrategy<Map<String, List<String>>> {
        private val paths = MapSerializer(String.serializer(), PathItem)
        override val descriptor: SerialDescriptor =
            buildClassSerialDescriptor("OpenApi") { element("paths", paths.descriptor) }

        override fun deserialize(decoder: Decoder): Map<String, List<String>> = decoder.decodeStructure(descriptor) {
            var found: Map<String, List<String>>? = null
            while (decodeElementIndex(descriptor) != CompositeDecoder.DECODE_DONE) {
                found = decodeSerializableElement(descriptor, 0, paths)
            }
            found ?: invalid("openapi.json")
        }
    }

    private object PathItem : KSerializer<List<String>> {
        private val methods = listOf("get", "post", "put", "patch", "delete")
        override val descriptor: SerialDescriptor = buildClassSerialDescriptor("PathItem") {
            methods.forEach { element<JsonElement>(it, isOptional = true) }
        }

        override fun deserialize(decoder: Decoder): List<String> = decoder.decodeStructure(descriptor) {
            buildList {
                while (true) {
                    val index = decodeElementIndex(descriptor)
                    if (index == CompositeDecoder.DECODE_DONE) break
                    decodeSerializableElement(descriptor, index, JsonElement.serializer())
                    add(methods[index])
                }
            }
        }

        override fun serialize(encoder: Encoder, value: List<String>) = error("Only read")
    }
}
