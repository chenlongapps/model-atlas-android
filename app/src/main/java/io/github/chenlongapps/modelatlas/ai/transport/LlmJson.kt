package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CharsetDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

internal val LlmJson = Json { ignoreUnknownKeys = true }

internal inline fun <reified T> decodeLlmJson(data: String): T = try {
    LlmJson.decodeFromString<T>(data)
} catch (_: IllegalArgumentException) {
    throw LlmException.Protocol()
}

internal fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonObject.requiredString(key: String): String = this[key].stringValue() ?: throw LlmException.Protocol()

internal fun JsonObject.parts(key: String): List<JsonObject> =
    (this[key] as? JsonArray ?: throw LlmException.Protocol()).map {
        it as? JsonObject ?: throw LlmException.Protocol()
    }

internal fun JsonObject.optionalObject(key: String): JsonObject? = when (val field = this[key]) {
    null, JsonNull -> null
    is JsonObject -> field
    else -> throw LlmException.Protocol()
}

internal fun JsonObject.tokenCount(key: String): Long? = when (val field = this[key]) {
    null, JsonNull -> null
    else -> (field as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull?.takeIf { it >= 0 }
        ?: throw LlmException.Protocol()
}

internal fun CharsetDecoder.decodeLlmUtf8(bytes: ByteArray): String = try {
    decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    throw LlmException.Protocol()
}
