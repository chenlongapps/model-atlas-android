package io.github.chenlongapps.modelatlas.ai.responses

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
import io.github.chenlongapps.modelatlas.ai.transport.apiEndpoint
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val RESPONSES_PATH = "responses"

internal fun LlmConfig.responsesScope(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(apiEndpoint(RESPONSES_PATH).toString().encodeToByteArray())
    digest.update(0)
    return Base64.getEncoder().encodeToString(digest.digest(modelId.encodeToByteArray()))
}

internal fun responsesRequest(config: LlmConfig, request: LlmRequest, streaming: Boolean) = buildJsonObject {
    put("model", config.modelId)
    put("stream", streaming)
    put("store", false)
    put("include", JsonArray(listOf(JsonPrimitive("reasoning.encrypted_content"))))
    put("input", buildJsonArray {
        val scope = config.responsesScope()
        request.messages.flatMap { it.responsesInput(scope) }.forEach { add(it) }
    })
    request.temperature?.let { put("temperature", it) }
    request.maxOutputTokens?.let { put("max_output_tokens", it) }
    config.reasoningEffort?.let { effort ->
        put("reasoning", buildJsonObject {
            put("effort", effort.name.lowercase())
            if (effort != LlmReasoningEffort.NONE) put("summary", "auto")
        })
    }
    if (request.tools.isNotEmpty()) put("tools", buildJsonArray {
        request.tools.forEach { tool ->
            add(buildJsonObject {
                put("type", "function")
                put("name", tool.name)
                put("description", tool.description)
                put("parameters", tool.parameters)
                // 目录工具允许省略可选字段，保留现有 JSON Schema 语义。
                put("strict", false)
            })
        }
    })
}

private fun LlmMessage.responsesInput(scope: String) = buildList {
    val context = responseContext
    if (role == LlmRole.ASSISTANT && context?.protocol == LlmProtocol.OPENAI_RESPONSES && context.scope == scope) {
        addAll(context.items)
    } else if (role == LlmRole.TOOL) {
        add(buildJsonObject {
            put("type", "function_call_output")
            put("call_id", toolCallId?.takeIf { it.isNotBlank() } ?: throw LlmException.Protocol())
            put("output", content.orEmpty())
        })
    } else {
        content?.let {
            add(buildJsonObject {
                put("role", role.name.lowercase())
                put("content", it)
            })
        }
        toolCalls.forEach { call ->
            add(buildJsonObject {
                put("type", "function_call")
                put("call_id", call.id)
                put("name", call.name)
                put("arguments", call.arguments)
            })
        }
    }
}

@Serializable
internal data class ResponsesUsage(
    @SerialName("input_tokens") val input: Long? = null,
    @SerialName("output_tokens") val output: Long? = null,
    @SerialName("total_tokens") val total: Long? = null,
    @SerialName("input_tokens_details") val inputDetails: InputDetails? = null,
    @SerialName("output_tokens_details") val outputDetails: OutputDetails? = null,
) {
    @Serializable
    data class InputDetails(@SerialName("cached_tokens") val cached: Long? = null)

    @Serializable
    data class OutputDetails(@SerialName("reasoning_tokens") val reasoning: Long? = null)

    fun toModel() = LlmUsage(input, output, total, inputDetails?.cached, outputDetails?.reasoning)
}

internal fun JsonObject.requiredString(key: String): String = this[key].stringValue() ?: throw LlmException.Protocol()

internal fun responsesOutput(
    output: List<JsonObject>,
    config: LlmConfig,
    response: JsonObject,
    usage: LlmUsage?,
): LlmResponse {
    if (output.isEmpty()) throw LlmException.Protocol()
    val text = StringBuilder()
    val reasoning = StringBuilder()
    val calls = mutableListOf<LlmToolCall>()
    val callIds = mutableSetOf<String>()
    val itemIds = mutableSetOf<String>()
    for (item in output) {
        if (!itemIds.add(item.requiredString("id").takeIf { it.isNotBlank() } ?: throw LlmException.Protocol())) {
            throw LlmException.Protocol()
        }
        val status = item["status"]
        if (status != null && status != JsonNull && status.stringValue() != "completed") throw LlmException.Protocol()
        when (item.requiredString("type")) {
            "message" -> {
                if (item.requiredString("role") != "assistant") throw LlmException.Protocol()
                for (part in item.parts("content")) {
                    text.append(when (part.requiredString("type")) {
                        "output_text" -> part.requiredString("text")
                        "refusal" -> part.requiredString("refusal")
                        else -> throw LlmException.Protocol()
                    })
                }
            }
            "reasoning" -> item.parts("summary").forEach {
                if (it.requiredString("type") != "summary_text") throw LlmException.Protocol()
                reasoning.append(it.requiredString("text"))
            }
            "function_call" -> {
                val callId = item.requiredString("call_id")
                val name = item.requiredString("name")
                val args = item.requiredString("arguments")
                if (callId.isBlank() || name.isBlank() || !callIds.add(callId)) throw LlmException.Protocol()
                calls.add(LlmToolCall(callId, name, args))
            }
            else -> throw LlmException.Protocol()
        }
    }
    return LlmResponse(
        content = text.toString(),
        finishReason = if (calls.isEmpty()) "stop" else "tool_calls",
        id = response["id"].stringValue(),
        modelId = response["model"].stringValue(),
        usage = usage,
        toolCalls = calls,
        reasoning = reasoning.toString(),
        responseContext = LlmResponseContext(LlmProtocol.OPENAI_RESPONSES, config.responsesScope(), JsonArray(output)),
    )
}

internal fun JsonObject.parts(key: String): List<JsonObject> =
    (this[key] as? JsonArray ?: throw LlmException.Protocol()).map {
        it as? JsonObject ?: throw LlmException.Protocol()
    }
