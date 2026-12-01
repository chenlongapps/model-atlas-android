package io.github.chenlongapps.modelatlas.ai.responses

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.transport.parts
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Validate each part against its own completed output. Emit later parts once wire order is known. */
internal class ResponsesStreamOutput {
    private enum class Kind(val outputType: String) {
        TEXT("message"), REFUSAL("message"), SUMMARY("reasoning"), ARGUMENTS("function_call"),
    }

    private data class PartKey(val output: Int, val part: Int, val kind: Kind)
    private class Part(var itemId: String?) {
        val deltas = StringBuilder()
        var done: String? = null
        var callId: String? = null
        var name: String? = null
    }

    private val outputTypes = mutableMapOf<Int, String>()
    private val completedItems = mutableMapOf<Int, JsonObject>()
    private val parts = mutableMapOf<PartKey, Part>()
    private var firstText: PartKey? = null
    private var firstSummary: PartKey? = null
    private val textPrefix = StringBuilder()
    private val summaryPrefix = StringBuilder()

    val streamedTextLength get() = textPrefix.length
    val streamedSummaryLength get() = summaryPrefix.length

    fun accept(type: String, event: JsonObject): LlmChunk? {
        val kind = when (type) {
            "response.output_text.delta", "response.output_text.done" -> Kind.TEXT
            "response.refusal.delta", "response.refusal.done" -> Kind.REFUSAL
            "response.reasoning_summary_text.delta", "response.reasoning_summary_text.done" -> Kind.SUMMARY
            else -> Kind.ARGUMENTS
        }
        val outputIndex = event.index("output_index")
        observe(outputIndex, kind.outputType)
        val partIndex = when (kind) {
            Kind.TEXT, Kind.REFUSAL -> event.index("content_index")
            Kind.SUMMARY -> event.index("summary_index")
            Kind.ARGUMENTS -> 0
        }
        val key = PartKey(outputIndex, partIndex, kind)
        val id = event["item_id"].stringValue()
        if (id.isNullOrBlank() && kind != Kind.ARGUMENTS) throw LlmException.Protocol()
        if (completedItems.containsKey(outputIndex)) throw LlmException.Protocol()
        val part = parts.getOrPut(key) { Part(id) }
        if ((id != null && part.itemId != null && id != part.itemId) || part.done != null) throw LlmException.Protocol()
        part.itemId = part.itemId ?: id
        if (kind == Kind.ARGUMENTS) {
            part.callId = matchObserved(part.callId, event["call_id"].stringValue())
            part.name = matchObserved(part.name, event["name"].stringValue())
        }
        if (type.endsWith(".done")) {
            val field = when (kind) {
                Kind.TEXT, Kind.SUMMARY -> "text"
                Kind.REFUSAL -> "refusal"
                Kind.ARGUMENTS -> "arguments"
            }
            part.done = event.requiredString(field)
            return null
        }
        val delta = event.requiredString("delta")
        part.deltas.append(delta)
        if (delta.isEmpty()) return null
        return when (kind) {
            Kind.SUMMARY -> {
                val visible = if (firstSummary == key) delta else if (firstSummary == null && canStart(key)) {
                    firstSummary = key
                    part.deltas.toString()
                } else return null
                summaryPrefix.append(visible)
                LlmChunk(reasoning = visible)
            }
            Kind.TEXT, Kind.REFUSAL -> {
                val visible = if (firstText == key) delta else if (firstText == null && canStart(key)) {
                    firstText = key
                    part.deltas.toString()
                } else return null
                textPrefix.append(visible)
                LlmChunk(content = visible)
            }
            Kind.ARGUMENTS -> null
        }
    }

    fun itemAdded(event: JsonObject) {
        val item = event["item"] as? JsonObject ?: throw LlmException.Protocol()
        observe(event.index("output_index"), item.requiredString("type"))
    }

    fun itemDone(event: JsonObject) {
        val index = event.index("output_index")
        val item = event["item"] as? JsonObject ?: throw LlmException.Protocol()
        observe(index, item.requiredString("type"))
        if (completedItems.put(index, item) != null) throw LlmException.Protocol()
    }

    private fun observe(index: Int, type: String) {
        val previous = outputTypes.putIfAbsent(index, type)
        if (previous != null && previous != type) throw LlmException.Protocol()
    }

    private fun canStart(key: PartKey): Boolean =
        key.part == 0 && key.output < outputTypes.size && (0 until key.output).all { index ->
            val type = outputTypes[index]
            type != null && type != key.kind.outputType
        }

    private fun matchObserved(previous: String?, current: String?): String? {
        if (previous != null && !current.isNullOrBlank() && previous != current) throw LlmException.Protocol()
        return previous ?: current?.takeIf(String::isNotBlank)
    }

    fun reconcile(output: List<JsonObject>): List<JsonObject> {
        if (outputTypes.any { (index, type) -> output.getOrNull(index)?.requiredString("type") != type }) {
            throw LlmException.Protocol()
        }
        val merged = output.mapIndexed { index, item ->
            val done = completedItems[index] ?: return@mapIndexed item
            val type = item.requiredString("type")
            if (done.requiredString("id") != item.requiredString("id") || done.requiredString("type") != type) {
                throw LlmException.Protocol()
            }
            when (type) {
                "function_call" -> {
                    if (listOf("call_id", "name", "arguments").any { done.requiredString(it) != item.requiredString(it) } ||
                        done["status"]?.let { it != JsonNull && it.stringValue() != "completed" } == true
                    ) throw LlmException.Protocol()
                    item
                }
                "reasoning" -> {
                    // The provider publishes the completed opaque value in item.done. Also keep fields
                    // supplied by only one snapshot, such as summaries or plaintext reasoning.
                    val fields = done + item
                    JsonObject(fields.toMutableMap().apply {
                        done["encrypted_content"]?.takeIf { it.stringValue()?.isNotEmpty() == true }
                            ?.let { put("encrypted_content", it) }
                        if (item.parts("summary").isEmpty() && done["summary"] != null) put("summary", done.getValue("summary"))
                    })
                }
                else -> item
            }
        }
        for ((key, part) in parts) {
            val item = merged.getOrNull(key.output) ?: throw LlmException.Protocol()
            if (part.itemId != null && item.requiredString("id") != part.itemId) throw LlmException.Protocol()
            val complete = when (key.kind) {
                Kind.TEXT -> item.part("message", "content", key.part, "output_text", "text")
                Kind.REFUSAL -> item.part("message", "content", key.part, "refusal", "refusal")
                Kind.SUMMARY -> item.part("reasoning", "summary", key.part, "summary_text", "text")
                Kind.ARGUMENTS -> {
                    if ((part.callId != null && part.callId != item.requiredString("call_id")) ||
                        (part.name != null && part.name != item.requiredString("name"))
                    ) throw LlmException.Protocol()
                    item.requiredString("arguments")
                }
            }
            if (!complete.startsWith(part.deltas.toString()) || part.done?.let { it != complete } == true) throw LlmException.Protocol()
        }
        return merged
    }

    fun verifyVisible(content: String, reasoning: String) {
        if (!content.startsWith(textPrefix.toString()) || !reasoning.startsWith(summaryPrefix.toString())) throw LlmException.Protocol()
    }

    private fun JsonObject.part(itemType: String, field: String, index: Int, type: String, text: String): String {
        if (requiredString("type") != itemType) throw LlmException.Protocol()
        val part = parts(field).getOrNull(index) ?: throw LlmException.Protocol()
        if (part.requiredString("type") != type) throw LlmException.Protocol()
        return part.requiredString(text)
    }

    private fun JsonObject.index(key: String): Int =
        (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }
            ?: throw LlmException.Protocol()
}
