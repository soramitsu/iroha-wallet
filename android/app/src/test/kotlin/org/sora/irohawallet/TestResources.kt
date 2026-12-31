package org.sora.irohawallet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

object TestResources {
    fun vectors(name: String): JsonArray = resource(name).jsonArray

    fun vector(name: String): JsonObject = resource(name).jsonObject

    private fun resource(name: String): JsonElement {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("$name.json")) { "$name is missing" }
        return Json.parseToJsonElement(stream.bufferedReader().use { it.readText() })
    }

    /** Unit tests run in the module directory, where the app's own assets are plain files. */
    fun asset(path: String): String = File("src/main/assets/$path").readText()

    fun words(): List<String> = asset("bip39-english.txt").lines().filter { it.isNotEmpty() }
}

fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content
