package io.github.chenlongapps.modelatlas.ai.gemini

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.LlmUsage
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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** One accumulator per HTTP response. Parts are kept in wire order, including signature-only parts. */
internal class GeminiResponse(private val config: LlmConfig) {
    private val parts = mutableListOf<JsonObject>()
    private val text = StringBuilder()
    private val reasoning = StringBuilder()
    private val usage = mutableMapOf<String, JsonElement>()
    private var stopped = false
    private var incomplete = false
    private var responseId: String? = null
    private var modelVersion: String? = null

    fun accept(frame: JsonObject): List<LlmChunk> {
        frame.rejectContinuation()
        frame.optionalObject("promptFeedback")?.optionalString("blockReason")?.let { reason ->
            if (reason.isNotEmpty() && reason != "BLOCK_REASON_UNSPECIFIED") throw LlmException.Terminated()
        }
        frame.optionalObject("usageMetadata")?.forEach { (key, value) -> if (value != JsonNull) usage[key] = value }
        val id = frame.optionalString("responseId")
        val model = frame.optionalString("modelVersion")
        if (responseId != null && id != null && id != responseId ||
            modelVersion != null && model != null && modelVersion != model
        ) throw LlmException.Protocol()
        responseId = responseId ?: id
        modelVersion = modelVersion ?: model
        val candidates = if (frame["candidates"] == null || frame["candidates"] == JsonNull) emptyList()
            else frame.parts("candidates")
        val first = candidates.filterIndexed { position, candidate -> candidate.candidateIndex(position) == 0 }
        if (first.size > 1) throw LlmException.Protocol()
        val candidate = first.singleOrNull() ?: return emptyList()
        candidate.rejectContinuation()
        val finish = candidate.optionalString("finishReason")
        when (finish) {
            null, "", "FINISH_REASON_UNSPECIFIED", "STOP" -> Unit
            "MAX_TOKENS" -> incomplete = true
            "MALFORMED_FUNCTION_CALL", "UNEXPECTED_TOOL_CALL", "MALFORMED_RESPONSE", "MISSING_THOUGHT_SIGNATURE" ->
                throw LlmException.Protocol()
            "SAFETY", "RECITATION", "LANGUAGE", "OTHER", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY",
            "IMAGE_PROHIBITED_CONTENT", "IMAGE_OTHER", "NO_IMAGE", "IMAGE_RECITATION", "TOO_MANY_TOOL_CALLS",
            "ESCALATION" -> throw LlmException.Terminated()
            else -> throw LlmException.UnsupportedContinuation()
        }
        val content = candidate.optionalObject("content")
        val received = if (content == null) emptyList() else {
            val role = content.optionalString("role")
            if (role != null && role != "model") throw LlmException.Protocol()
            if (content["parts"] == null || content["parts"] == JsonNull) emptyList() else content.parts("parts")
        }
        if (stopped && received.any { !it.isSignatureOnly() }) throw LlmException.Protocol()
        stopped = stopped || finish == "STOP"
        parts.addAll(received)
        return received.mapNotNull { part ->
            val chunk = part.visibleChunk()
            if (chunk != null) {
                text.append(chunk.content)
                reasoning.append(chunk.reasoning)
            }
            chunk
        }
    }

    fun requireCompleteOutput() {
        if (incomplete) throw LlmException.Incomplete()
    }

    fun finish(): LlmResponse {
        requireCompleteOutput()
        if (!stopped) throw LlmException.Protocol()
        val calls = geminiCalls(parts)
        if (calls.isNotEmpty() && listOfNotNull(config.modelId, modelVersion).any(::requiresToolSignature)) {
            val first = parts.first { it.optionalObject("functionCall") != null }
            if (first["thoughtSignature"].stringValue().isNullOrBlank()) throw LlmException.Protocol()
        }
        if (text.isEmpty() && calls.isEmpty()) throw LlmException.Protocol()
        val tokens = JsonObject(usage).takeIf { it.isNotEmpty() }?.let { fields ->
            LlmUsage(
                inputTokens = fields.tokenCount("promptTokenCount"),
                outputTokens = fields.tokenCount("candidatesTokenCount"),
                totalTokens = fields.tokenCount("totalTokenCount"),
                cachedInputTokens = fields.tokenCount("cachedContentTokenCount"),
                reasoningTokens = fields.tokenCount("thoughtsTokenCount"),
                toolUseInputTokens = fields.tokenCount("toolUsePromptTokenCount"),
            )
        }
        return LlmResponse(
            text.toString(), if (calls.isEmpty()) "stop" else "tool_calls",
            responseId, modelVersion, tokens, calls.map { it.local }, reasoning.toString(),
            LlmResponseContext(LlmProtocol.GEMINI_GENERATE_CONTENT, config.responseScope(), JsonArray(parts)),
        )
    }
}

private fun JsonObject.isSignatureOnly(): Boolean =
    !optionalString("thoughtSignature").isNullOrBlank() &&
        optionalString("text").isNullOrEmpty() && optionalObject("functionCall") == null

private fun JsonObject.visibleChunk(): LlmChunk? {
    rejectContinuation()
    val text = optionalString("text")
    val signature = optionalString("thoughtSignature")
    val function = optionalObject("functionCall")
    val thought = when (this["thought"]) {
        null, JsonNull, JsonPrimitive(false) -> false
        JsonPrimitive(true) -> true
        else -> throw LlmException.Protocol()
    }
    if (signature != null && signature.isBlank() || text != null && function != null) throw LlmException.Protocol()
    if (text == null && function == null && signature == null ||
        keys.any { it in unsupportedPartData }
    ) throw LlmException.UnsupportedContinuation()
    if (text.isNullOrEmpty()) return null
    return if (thought) LlmChunk(reasoning = text) else LlmChunk(content = text)
}

private val unsupportedPartData = setOf("inlineData", "fileData", "executableCode", "codeExecutionResult",
    "functionResponse", "toolCall", "toolResponse")

private fun JsonObject.optionalString(key: String): String? =
    if (this[key] == null || this[key] == JsonNull) null else requiredString(key)

private fun JsonObject.candidateIndex(position: Int): Int {
    val field = this["index"] ?: return position
    return (field as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it >= 0 }
        ?: throw LlmException.Protocol()
}

private fun JsonObject.rejectContinuation() {
    if (optionalString("continuationToken")?.isNotBlank() == true) throw LlmException.UnsupportedContinuation()
}

private fun requiresToolSignature(modelId: String): Boolean {
    val family = modelId.removePrefix("models/").lowercase().takeIf { it.startsWith("gemini-") }
        ?.removePrefix("gemini-")?.takeWhile(Char::isDigit)
    return family == "3" || family == "4"
}
