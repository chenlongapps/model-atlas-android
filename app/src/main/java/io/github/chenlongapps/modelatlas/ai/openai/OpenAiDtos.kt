package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmToolDefinition
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.apiBaseUrl
import io.github.chenlongapps.modelatlas.ai.transport.nativeItems
import io.github.chenlongapps.modelatlas.ai.transport.optionalObject
import io.github.chenlongapps.modelatlas.ai.transport.parts
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import io.github.chenlongapps.modelatlas.ai.transport.responseScope
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import io.github.chenlongapps.modelatlas.ai.transport.tokenCount
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class ChatRequestDto(
    val model: String,
    val messages: List<MessageDto>,
    val stream: Boolean,
    val temperature: Double? = null,
    @SerialName("reasoning_effort") val reasoningEffort: String? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val tools: List<ToolDefinitionDto>? = null,
    @SerialName("max_completion_tokens") val maxCompletionTokens: Int? = null,
    @SerialName("stream_options") val streamOptions: StreamOptionsDto? = null,
) {
    companion object {
        fun from(config: LlmConfig, request: LlmRequest, stream: Boolean): ChatRequestDto {
            val host = config.apiBaseUrl().host
            val official = host == "api.openai.com"
            val scope = config.responseScope()
            return ChatRequestDto(
                model = config.modelId,
                messages = request.messages.map { MessageDto.from(it, config, scope, host) },
                stream = stream,
                temperature = request.temperature,
                reasoningEffort = config.reasoningEffort?.name?.lowercase(),
                maxTokens = request.maxOutputTokens.takeUnless { official },
                tools = request.tools.takeIf { it.isNotEmpty() }?.map(ToolDefinitionDto::from),
                maxCompletionTokens = request.maxOutputTokens.takeIf { official },
                streamOptions = if (stream && official) StreamOptionsDto(includeUsage = true) else null,
            )
        }
    }
}

@Serializable
internal data class StreamOptionsDto(@SerialName("include_usage") val includeUsage: Boolean)

private val openAiDeveloperRoleModels = Regex("^(o[134]|gpt-5)(?:[.-]|$)")

@Serializable
internal data class MessageDto(
    val role: String? = null,
    val content: JsonElement? = null,
    val refusal: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto?>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("reasoning_content") val reasoningContent: JsonElement? = null,
    val reasoning: JsonElement? = null,
    @SerialName("reasoning_details") val reasoningDetails: JsonElement? = null,
) {
    val visibleText: String
        get() = when (val value = content) {
            null, JsonNull -> refusal.orEmpty()
            is JsonPrimitive -> (value.stringValue() ?: throw LlmException.Protocol()) + refusal.orEmpty()
            is JsonArray -> contentParts("text").joinToString("") { it.requiredString("text") } + refusal.orEmpty()
            else -> throw LlmException.Protocol()
        }

    val visibleReasoning: String
        get() = reasoningContent.stringValue()?.takeIf { it.isNotEmpty() }
            ?: reasoning.stringValue()?.takeIf { it.isNotEmpty() }
            ?: (reasoningDetails as? JsonArray).orEmpty().joinToString("") { detail ->
                val fields = detail as? JsonObject
                when (fields?.get("type").stringValue()) {
                    "reasoning.summary" -> fields?.get("summary").stringValue().orEmpty()
                    "reasoning.text" -> fields?.get("text").stringValue().orEmpty()
                    else -> ""
                }
            }.ifEmpty {
                contentParts("thinking").flatMap { it.parts("thinking") }
                    .joinToString("") { it.requiredString("text") }
            }

    private fun contentParts(type: String): List<JsonObject> =
        (content as? JsonArray).orEmpty().map { it as? JsonObject ?: throw LlmException.Protocol() }
            .filter { it.requiredString("type") == type }

    companion object {
        fun from(message: LlmMessage, config: LlmConfig, scope: String, host: String): MessageDto {
            val native = message.nativeItems(config, scope)?.singleOrNull() as? JsonObject
            val useDeveloperRole = message.role == LlmRole.SYSTEM && host == "api.openai.com" &&
                openAiDeveloperRoleModels.containsMatchIn(config.modelId) &&
                !config.modelId.startsWith("o1-preview") && !config.modelId.startsWith("o1-mini")
            return MessageDto(
                role = if (useDeveloperRole) "developer" else message.role.name.lowercase(),
                content = native?.get("content").takeIf { host == "api.mistral.ai" }
                    ?: message.content?.let(::JsonPrimitive)
                    ?: JsonNull.takeIf { message.role == LlmRole.ASSISTANT && message.toolCalls.isNotEmpty() },
                toolCalls = message.toolCalls.takeIf { it.isNotEmpty() }?.map { call ->
                    ToolCallDto(id = call.id, type = "function", function = FunctionCallDto(call.name, call.arguments))
                },
                toolCallId = message.toolCallId,
                reasoningContent = native?.get("reasoning_content").takeIf { host == "api.deepseek.com" },
                reasoningDetails = native?.get("reasoning_details").takeIf { host == "openrouter.ai" },
            )
        }
    }
}

@Serializable
internal data class ToolDefinitionDto(val type: String, val function: FunctionDefinitionDto) {
    companion object {
        fun from(tool: LlmToolDefinition) =
            ToolDefinitionDto("function", FunctionDefinitionDto(tool.name, tool.description, tool.parameters))
    }
}

@Serializable
internal data class FunctionDefinitionDto(val name: String, val description: String, val parameters: JsonObject)

@Serializable
internal data class ToolCallDto(
    val index: Int? = null,
    val id: String? = null,
    val type: String? = null,
    val function: FunctionCallDto? = null,
)

@Serializable
internal data class FunctionCallDto(val name: String? = null, val arguments: String? = null)

@Serializable
internal data class ChatResponseDto(
    val id: String? = null,
    val model: String? = null,
    val choices: List<ChoiceDto?> = emptyList(),
    val usage: JsonObject? = null,
    val error: JsonElement? = null,
)

@Serializable
internal data class ChoiceDto(
    val index: Int,
    val message: MessageDto? = null,
    val delta: MessageDto? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

internal fun JsonObject.chatUsage() = LlmUsage(
    inputTokens = tokenCount("prompt_tokens"),
    outputTokens = tokenCount("completion_tokens"),
    totalTokens = tokenCount("total_tokens"),
    cachedInputTokens = optionalObject("prompt_tokens_details")?.tokenCount("cached_tokens")
        ?: tokenCount("prompt_cache_hit_tokens") ?: tokenCount("cached_tokens"),
    reasoningTokens = optionalObject("completion_tokens_details")?.tokenCount("reasoning_tokens"),
    cacheCreationInputTokens = optionalObject("prompt_tokens_details")?.tokenCount("cache_write_tokens"),
)
