package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.LlmToolDefinition
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal val LlmJson = Json { ignoreUnknownKeys = true }

@Serializable
internal data class ChatRequestDto(
    val model: String,
    val messages: List<MessageDto>,
    val stream: Boolean,
    val temperature: Double? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null,
    val tools: List<ToolDefinitionDto>? = null,
) {
    companion object {
        fun from(model: String, request: LlmRequest, stream: Boolean) = ChatRequestDto(
            model = model,
            messages = request.messages.map(MessageDto::from),
            stream = stream,
            temperature = request.temperature,
            maxTokens = request.maxOutputTokens,
            tools = request.tools.takeIf { it.isNotEmpty() }?.map(ToolDefinitionDto::from),
        )
    }
}

@Serializable
internal data class MessageDto(
    val role: String? = null,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("reasoning_content") val reasoningContent: JsonElement? = null,
    val reasoning: JsonElement? = null,
    @SerialName("reasoning_details") val reasoningDetails: JsonElement? = null,
) {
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
            }

    companion object {
        fun from(message: LlmMessage) = MessageDto(
            role = when (message.role) {
                LlmRole.SYSTEM -> "system"
                LlmRole.USER -> "user"
                LlmRole.ASSISTANT -> "assistant"
                LlmRole.TOOL -> "tool"
            },
            content = message.content,
            toolCalls = message.toolCalls.takeIf { it.isNotEmpty() }?.map { call ->
                ToolCallDto(id = call.id, type = "function", function = FunctionCallDto(call.name, call.arguments))
            },
            toolCallId = message.toolCallId,
        )
    }
}

private fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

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
    val choices: List<ChoiceDto> = emptyList(),
    val usage: UsageDto? = null,
    val error: JsonElement? = null,
)

@Serializable
internal data class ChoiceDto(
    val index: Int,
    val message: MessageDto? = null,
    val delta: MessageDto? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
internal data class UsageDto(
    @SerialName("prompt_tokens") val inputTokens: Long? = null,
    @SerialName("completion_tokens") val outputTokens: Long? = null,
    @SerialName("total_tokens") val totalTokens: Long? = null,
) {
    fun toModel() = LlmUsage(inputTokens, outputTokens, totalTokens)
}
