package io.github.chenlongapps.modelatlas.ai.gemini

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.thinkingOptions
import io.github.chenlongapps.modelatlas.ai.transport.apiEndpoint
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.nativeItems
import io.github.chenlongapps.modelatlas.ai.transport.optionalObject
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import io.github.chenlongapps.modelatlas.ai.transport.responseScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl

internal fun LlmConfig.geminiEndpoint(streaming: Boolean): HttpUrl {
    val method = if (streaming) "streamGenerateContent" else "generateContent"
    return apiEndpoint("models").newBuilder()
        .addPathSegment("${modelId.removePrefix("models/")}:$method")
        .apply { if (streaming) addQueryParameter("alt", "sse") }
        .build()
}

internal fun geminiRequest(config: LlmConfig, request: LlmRequest) = buildJsonObject {
    val systems = request.messages.filter { it.role == LlmRole.SYSTEM }.flatMap(LlmMessage::textParts)
    if (systems.isNotEmpty()) put("systemInstruction", geminiContent(parts = systems))
    put("contents", geminiContents(config, request.messages))
    val thinking = config.protocol.thinkingOptions(config.modelId)
    val generation = buildJsonObject {
        request.temperature?.let { put("temperature", it) }
        request.maxOutputTokens?.let { put("maxOutputTokens", it) }
        if (thinking.efforts.isNotEmpty() || !thinking.budget.isEmpty()) put("thinkingConfig", buildJsonObject {
            if (config.thinkingBudget != 0) put("includeThoughts", true)
            config.reasoningEffort?.let { put("thinkingLevel", it.name.lowercase()) }
            config.thinkingBudget?.let { put("thinkingBudget", it) }
        })
    }
    if (generation.isNotEmpty()) put("generationConfig", generation)
    if (request.tools.isNotEmpty()) put("tools", JsonArray(listOf(buildJsonObject {
        put("functionDeclarations", JsonArray(request.tools.map { tool ->
            buildJsonObject {
                put("name", tool.name)
                put("description", tool.description)
                put("parametersJsonSchema", tool.parameters)
            }
        }))
    })))
}

private fun geminiContents(config: LlmConfig, messages: List<LlmMessage>): JsonArray {
    val scope = config.responseScope()
    val contents = mutableListOf<JsonObject>()
    var pending = emptyList<GeminiCall>()
    var foreignCalls = emptySet<String>()
    val receipts = mutableMapOf<String, JsonObject>()
    for (message in messages) {
        if (message.role == LlmRole.SYSTEM) continue
        if (message.role == LlmRole.TOOL) {
            val id = message.toolCallId ?: throw LlmException.Protocol()
            if (id in foreignCalls) {
                foreignCalls = foreignCalls - id
                continue
            }
            val binding = pending.firstOrNull { it.local.id == id } ?: throw LlmException.Protocol()
            if (receipts.put(id, binding.receipt(message.content)) != null) throw LlmException.Protocol()
            if (receipts.size == pending.size) {
                contents.add(geminiContent("user", pending.map { receipts.getValue(it.local.id) }))
                receipts.clear()
                pending = emptyList()
            }
            continue
        }
        if (pending.isNotEmpty() || foreignCalls.isNotEmpty()) throw LlmException.Protocol()
        val native = message.nativeItems(config, scope)
        if (native != null) {
            pending = geminiCalls(native.map { it as? JsonObject ?: throw LlmException.Protocol() })
            if (pending.map { it.local } != message.toolCalls) throw LlmException.Protocol()
        } else {
            // Other endpoints and models may use call IDs or signatures with incompatible semantics.
            foreignCalls = message.toolCalls.mapTo(mutableSetOf()) { it.id }
            if (foreignCalls.size != message.toolCalls.size) throw LlmException.Protocol()
        }
        val parts = native ?: message.textParts()
        if (parts.isNotEmpty()) contents.add(geminiContent(if (message.role == LlmRole.ASSISTANT) "model" else "user", parts))
    }
    if (pending.isNotEmpty() || foreignCalls.isNotEmpty() || contents.isEmpty()) throw LlmException.Protocol()
    return JsonArray(contents)
}

private fun LlmMessage.textParts(): List<JsonObject> = listOfNotNull(
    content?.takeIf(String::isNotEmpty)?.let { buildJsonObject { put("text", it) } },
)

private fun geminiContent(role: String? = null, parts: List<JsonElement>) = buildJsonObject {
    role?.let { put("role", it) }
    put("parts", JsonArray(parts))
}

internal class GeminiCall(val local: LlmToolCall, private val serverId: String?) {
    fun receipt(content: String?): JsonObject {
        val output = try {
            decodeLlmJson<JsonObject>(content.orEmpty())
        } catch (_: LlmException.Protocol) {
            buildJsonObject { put("output", content.orEmpty()) }
        }
        return buildJsonObject {
            put("functionResponse", buildJsonObject {
                serverId?.let { put("id", it) }
                put("name", local.name)
                put("response", output)
            })
        }
    }
}

internal fun geminiCalls(parts: List<JsonObject>): List<GeminiCall> {
    val functions = parts.mapNotNull { it.optionalObject("functionCall") }
    val ids = functions.map { function ->
        function["id"]?.takeUnless { it == JsonNull }?.let {
            function.requiredString("id").takeIf(String::isNotBlank) ?: throw LlmException.Protocol()
        }
    }
    val wireIds = ids.filterNotNull()
    val taken = wireIds.toMutableSet()
    if (taken.size != wireIds.size) throw LlmException.Protocol()
    return functions.mapIndexed { index, function ->
        if (function["partialArgs"]?.let { it != JsonNull } == true ||
            function["willContinue"]?.let { it != JsonNull && it != JsonPrimitive(false) } == true
        ) throw LlmException.UnsupportedContinuation()
        val name = function.requiredString("name").takeIf(String::isNotBlank) ?: throw LlmException.Protocol()
        val args = function.optionalObject("args")?.toString() ?: "{}"
        val serverId = ids[index]
        // Needed by the local executor only. Never added to either native part.
        val localId = serverId ?: generateSequence("gemini-local-$index") { "_$it" }.first(taken::add)
        GeminiCall(LlmToolCall(localId, name, args), serverId)
    }
}
