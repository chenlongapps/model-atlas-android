package io.github.chenlongapps.modelatlas.ai.anthropic

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.optionalObject
import io.github.chenlongapps.modelatlas.ai.transport.parts
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal class AnthropicStream(private val config: LlmConfig) {
    private var message: JsonObject? = null
    private val content = mutableListOf<JsonObject>()
    private var block: AnthropicBlock? = null
    private var sawMessageDelta = false
    private var stop: String? = null
    private val usage = mutableMapOf<String, JsonElement>()

    fun accept(type: String, event: JsonObject): LlmChunk? = when (type) {
        "message_start" -> {
            if (message != null) throw LlmException.Protocol()
            val start = event.optionalObject("message") ?: throw LlmException.Protocol()
            if (start.requiredString("type") != "message" || start.requiredString("role") != "assistant" ||
                start.parts("content").isNotEmpty() || start["stop_reason"]?.let { it != JsonNull } == true
            ) throw LlmException.Protocol()
            mergeUsage(start)
            message = start
            null
        }
        "content_block_start" -> {
            if (message == null || sawMessageDelta || block != null || event.index() != content.size) {
                throw LlmException.Protocol()
            }
            val start = event.optionalObject("content_block") ?: throw LlmException.Protocol()
            val opened = AnthropicBlock(start)
            block = opened
            opened.initialChunk()
        }
        "content_block_delta" -> activeBlock(event).append(event.optionalObject("delta") ?: throw LlmException.Protocol())
        "content_block_stop" -> {
            content.add(activeBlock(event).finish())
            block = null
            null
        }
        "message_delta" -> {
            if (message == null || block != null) throw LlmException.Protocol()
            val delta = event.optionalObject("delta") ?: throw LlmException.Protocol()
            if (delta["stop_reason"] != null && delta["stop_reason"] != JsonNull) {
                val reason = delta.requiredString("stop_reason")
                if (stop != null && stop != reason) throw LlmException.Protocol()
                stop = reason
            }
            sawMessageDelta = true
            mergeUsage(event)
            null
        }
        "message_stop" -> {
            if (block != null || !sawMessageDelta) throw LlmException.Protocol()
            val result = anthropicOutput(config, message ?: throw LlmException.Protocol(), content,
                stop ?: throw LlmException.Protocol(), JsonObject(usage).takeIf { it.isNotEmpty() })
            LlmChunk(finishReason = result.finishReason, usage = result.usage, toolCalls = result.toolCalls,
                responseContext = result.responseContext)
        }
        else -> null // ping 与新增的顶层通知不改变已知的块边界。
    }

    private fun activeBlock(event: JsonObject): AnthropicBlock {
        if (event.index() != content.size) throw LlmException.Protocol()
        return block ?: throw LlmException.Protocol()
    }

    private fun mergeUsage(event: JsonObject) {
        // 每个字段是累计快照。尾帧未报告的字段沿用此前快照。
        event.optionalObject("usage")?.forEach { (key, value) -> if (value != JsonNull) usage[key] = value }
    }

    private fun JsonObject.index(): Int =
        (this["index"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: throw LlmException.Protocol()
}

private class AnthropicBlock(private val initial: JsonObject) {
    private val type = initial.requiredString("type")
    private val field = when (type) {
        "text" -> "text"
        "thinking" -> "thinking"
        else -> null
    }
    private val text = StringBuilder(field?.let(initial::requiredString).orEmpty())
    private val signature = StringBuilder(if (type == "thinking") initial.thinkingSignature().orEmpty() else "")
    private val input = StringBuilder()
    private val citations = mutableListOf<JsonObject>()

    fun initialChunk(): LlmChunk? = visible(text.toString())

    fun append(delta: JsonObject): LlmChunk? = when (delta.requiredString("type")) {
        "text_delta" -> appendVisible("text", delta)
        "thinking_delta" -> appendVisible("thinking", delta)
        "signature_delta" -> {
            if (type != "thinking") throw LlmException.Protocol()
            signature.append(delta.requiredString("signature"))
            null
        }
        "input_json_delta" -> {
            if (type != "tool_use" || initial["input"] != JsonObject(emptyMap())) throw LlmException.Protocol()
            input.append(delta.requiredString("partial_json"))
            null
        }
        "citations_delta" -> {
            if (type != "text") throw LlmException.Protocol()
            citations.add(delta.optionalObject("citation") ?: throw LlmException.Protocol())
            null
        }
        else -> throw LlmException.UnsupportedContinuation()
    }

    fun finish(): JsonObject = JsonObject(initial.toMutableMap().apply {
        field?.let { put(it, JsonPrimitive(text.toString())) }
        if (signature.isNotEmpty()) put("signature", JsonPrimitive(signature.toString()))
        if (input.isNotEmpty()) put("input", decodeLlmJson<JsonObject>(input.toString()))
        if (citations.isNotEmpty()) {
            val before = if (initial["citations"] == null || initial["citations"] == JsonNull) emptyList()
                else initial.parts("citations")
            put("citations", JsonArray(before + citations))
        }
    })

    private fun appendVisible(expected: String, delta: JsonObject): LlmChunk? {
        if (field != expected) throw LlmException.Protocol()
        val value = delta.requiredString(expected)
        text.append(value)
        return visible(value)
    }

    private fun visible(value: String): LlmChunk? = when {
        value.isEmpty() -> null
        type == "text" -> LlmChunk(content = value)
        type == "thinking" -> LlmChunk(reasoning = value)
        else -> null
    }
}
