package io.github.chenlongapps.modelatlas.ai.anthropic

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.apiBaseUrl
import io.github.chenlongapps.modelatlas.ai.thinkingOptions
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.nativeItems
import io.github.chenlongapps.modelatlas.ai.transport.optionalObject
import io.github.chenlongapps.modelatlas.ai.transport.parts
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import io.github.chenlongapps.modelatlas.ai.transport.responseScope
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import io.github.chenlongapps.modelatlas.ai.transport.tokenCount
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val MESSAGES_PATH = "messages"

internal fun anthropicRequest(config: LlmConfig, request: LlmRequest, streaming: Boolean) = buildJsonObject {
    val budget = config.thinkingBudget
    val effort = config.reasoningEffort
    val adaptive = config.protocol.thinkingOptions(config.modelId).adaptive
    val maxOutput = request.maxOutputTokens ?: maxOf(8192, (budget ?: 0) + 1024)
    require(budget == null || budget < maxOutput) { "Thinking budget must be below max_tokens" }

    put("model", config.modelId)
    put("max_tokens", maxOutput)
    put("stream", streaming)
    val systems = request.messages.filter { it.role == LlmRole.SYSTEM }.mapNotNull { it.content }
    if (systems.isNotEmpty()) put("system", systems.joinToString("\n\n"))
    put("messages", anthropicMessages(config, request.messages))
    when {
        budget != null -> put("thinking", buildJsonObject {
            put("type", "enabled")
            put("budget_tokens", budget)
        })
        effort == LlmReasoningEffort.NONE -> put("thinking", buildJsonObject { put("type", "disabled") })
        adaptive -> put("thinking", buildJsonObject {
            put("type", "adaptive")
            put("display", "summarized")
        })
    }
    if (effort != null && effort != LlmReasoningEffort.NONE) put("output_config", buildJsonObject {
        put("effort", effort.name.lowercase())
    })
    // Claude's manual thinking and recent adaptive models reject custom sampling parameters.
    if (budget == null && !adaptive) request.temperature?.let { put("temperature", it.coerceAtMost(1.0)) }
    if (request.tools.isNotEmpty()) put("tools", JsonArray(request.tools.map { tool ->
        buildJsonObject {
            put("name", tool.name)
            put("description", tool.description)
            put("input_schema", tool.parameters)
        }
    }))
}

private fun anthropicMessages(config: LlmConfig, messages: List<LlmMessage>): JsonArray {
    val scope = config.responseScope()
    val turns = mutableListOf<AnthropicTurn>()
    var outstanding = linkedSetOf<String>()
    for (message in messages) {
        if (message.role == LlmRole.SYSTEM) continue
        val blocks: List<JsonElement>
        val role: String
        if (message.role == LlmRole.TOOL) {
            val id = message.toolCallId
            if (id == null || !outstanding.remove(id)) throw LlmException.Protocol()
            role = "user"
            blocks = listOf(buildJsonObject {
                put("type", "tool_result")
                put("tool_use_id", id)
                put("content", message.content.orEmpty())
                if (message.toolResultIsError) put("is_error", true)
            })
        } else {
            if (outstanding.isNotEmpty()) throw LlmException.Protocol()
            role = if (message.role == LlmRole.ASSISTANT) "assistant" else "user"
            blocks = message.nativeItems(config, scope) ?: buildList {
                message.content?.takeIf(String::isNotEmpty)?.let {
                    add(buildJsonObject { put("type", "text"); put("text", it) })
                }
                for (call in message.toolCalls) add(buildJsonObject {
                    put("type", "tool_use")
                    put("id", call.id)
                    put("name", call.name)
                    put("input", decodeLlmJson<JsonObject>(call.arguments))
                })
            }
            outstanding = message.toolCalls.mapTo(linkedSetOf()) { it.id }
            if (outstanding.size != message.toolCalls.size) throw LlmException.Protocol()
        }
        if (blocks.isEmpty()) continue
        if (turns.lastOrNull()?.role != role) turns.add(AnthropicTurn(role))
        turns.last().content.addAll(blocks)
    }
    if (outstanding.isNotEmpty() || turns.isEmpty()) throw LlmException.Protocol()
    return JsonArray(turns.map { turn ->
        buildJsonObject {
            put("role", turn.role)
            put("content", JsonArray(turn.content))
        }
    })
}

private class AnthropicTurn(val role: String, val content: MutableList<JsonElement> = mutableListOf())

internal fun anthropicResponse(config: LlmConfig, message: JsonObject): LlmResponse {
    if (message.requiredString("type") != "message" || message.requiredString("role") != "assistant") {
        throw LlmException.Protocol()
    }
    return anthropicOutput(config, message, message.parts("content"), message.requiredString("stop_reason"),
        message.optionalObject("usage"))
}

internal fun anthropicOutput(
    config: LlmConfig,
    message: JsonObject,
    content: List<JsonObject>,
    stop: String,
    usage: JsonObject?,
): LlmResponse {
    when (stop) {
        "end_turn", "stop_sequence", "tool_use" -> Unit
        "max_tokens", "model_context_window_exceeded" -> throw LlmException.Incomplete()
        "refusal" -> throw LlmException.Terminated()
        "pause_turn", "compaction" -> throw LlmException.UnsupportedContinuation()
        else -> throw LlmException.Protocol()
    }
    if (content.isEmpty()) throw LlmException.Protocol()
    val text = StringBuilder()
    val reasoning = StringBuilder()
    val calls = mutableListOf<LlmToolCall>()
    val ids = mutableSetOf<String>()
    val model = message["model"].stringValue()
    val requiresSignature = config.apiBaseUrl().host == "api.anthropic.com" ||
        listOfNotNull(config.modelId, model).any { it.substringAfterLast('/').startsWith("claude-", ignoreCase = true) }
    for (block in content) {
        when (block.requiredString("type")) {
            "text" -> text.append(block.requiredString("text"))
            "thinking" -> {
                if (block.thinkingSignature().isNullOrBlank() && requiresSignature) throw LlmException.Protocol()
                reasoning.append(block.requiredString("thinking"))
            }
            "redacted_thinking" -> if (block.requiredString("data").isBlank()) throw LlmException.Protocol()
            "tool_use" -> {
                val id = block.requiredString("id")
                val name = block.requiredString("name")
                val input = block["input"] as? JsonObject ?: throw LlmException.Protocol()
                if (id.isBlank() || name.isBlank() || !ids.add(id)) throw LlmException.Protocol()
                calls.add(LlmToolCall(id, name, input.toString()))
            }
            else -> throw LlmException.UnsupportedContinuation()
        }
    }
    if ((stop == "tool_use") != calls.isNotEmpty()) throw LlmException.Protocol()
    return LlmResponse(
        text.toString(), if (calls.isEmpty()) "stop" else "tool_calls",
        message["id"].stringValue(), model,
        usage?.let { LlmUsage(
            inputTokens = it.tokenCount("input_tokens"),
            outputTokens = it.tokenCount("output_tokens"),
            totalTokens = it.tokenCount("total_tokens"),
            cachedInputTokens = it.tokenCount("cache_read_input_tokens"),
            cacheCreationInputTokens = it.tokenCount("cache_creation_input_tokens"),
        ) },
        calls, reasoning.toString(),
        LlmResponseContext(LlmProtocol.ANTHROPIC_MESSAGES, config.responseScope(), JsonArray(content)),
    )
}

internal fun JsonObject.thinkingSignature(): String? = when (this["signature"]) {
    null, JsonNull -> null
    else -> requiredString("signature")
}
