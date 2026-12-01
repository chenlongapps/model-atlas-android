package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.transport.responseScope
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull

internal class ChatReasoningContext {
    private val reasoningContent = StringBuilder()
    private val reasoning = StringBuilder()
    private var hasReasoningContent = false
    private var hasReasoning = false
    private val details = mutableListOf<ReasoningDetail>()
    private val indexedDetails = mutableMapOf<Int, ReasoningDetail>()
    private var streamed = false
    private val contentParts = mutableListOf<JsonElement>()
    private var hasStructuredContent = false

    fun append(message: MessageDto, streaming: Boolean) {
        message.reasoningContent.stringValue()?.let {
            hasReasoningContent = true
            reasoningContent.append(it)
        }
        message.reasoning.stringValue()?.let {
            hasReasoning = true
            reasoning.append(it)
        }
        when (val content = message.content) {
            is JsonArray -> {
                hasStructuredContent = true
                contentParts.addAll(content)
            }
            is JsonPrimitive -> if (!content.stringValue().isNullOrEmpty()) {
                contentParts.add(JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to content)))
            }
            else -> Unit
        }
        streamed = streaming
        (message.reasoningDetails as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach { value ->
            val index = (value["index"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
            if (index != null && index < 0) throw LlmException.Protocol()
            // Without a wire index there is no reliable positional identity across frames.
            val detail = if (streaming && index != null) indexedDetails.getOrPut(index) {
                ReasoningDetail(index).also(details::add)
            } else ReasoningDetail(index).also(details::add)
            detail.append(value)
        }
    }

    fun finish(config: LlmConfig): LlmResponseContext {
        val native = buildJsonObject {
            if (hasReasoningContent) put("reasoning_content", JsonPrimitive(reasoningContent.toString()))
            if (hasReasoning) put("reasoning", JsonPrimitive(reasoning.toString()))
            if (details.isNotEmpty()) {
                val ordered = if (streamed && details.all { it.index != null }) details.sortedBy { it.index } else details
                put("reasoning_details", JsonArray(ordered.map(ReasoningDetail::finish)))
            }
            if (hasStructuredContent) put("content", JsonArray(contentParts))
        }
        return LlmResponseContext(config.protocol, config.responseScope(),
            JsonArray(listOfNotNull(native.takeIf { it.isNotEmpty() })))
    }

    private class ReasoningDetail(val index: Int?) {
        private val fields = linkedMapOf<String, JsonElement>()
        private val appended = mutableMapOf<String, StringBuilder>()

        fun append(delta: JsonObject) {
            delta.forEach { (key, value) ->
                val before = fields[key]
                if (before == null || before == JsonNull) {
                    fields[key] = value
                } else if (value != JsonNull && key in deltaFields) {
                    val text = value.stringValue() ?: throw LlmException.Protocol()
                    val fragments = appended.getOrPut(key) {
                        StringBuilder(before.stringValue() ?: throw LlmException.Protocol())
                    }
                    fragments.append(text)
                } else if (value != JsonNull && before != value) {
                    throw LlmException.Protocol()
                }
            }
        }

        fun finish() = JsonObject(fields.mapValues { (key, value) ->
            appended[key]?.let { JsonPrimitive(it.toString()) } ?: value
        })
    }

    private companion object {
        val deltaFields = setOf("text", "summary", "data", "signature")
    }
}
