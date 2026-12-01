package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

internal val LlmJson = Json { ignoreUnknownKeys = true }

internal inline fun <reified T> decodeLlmJson(data: String): T = try {
    LlmJson.decodeFromString<T>(data)
} catch (_: IllegalArgumentException) {
    throw LlmException.Protocol()
}

internal fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
