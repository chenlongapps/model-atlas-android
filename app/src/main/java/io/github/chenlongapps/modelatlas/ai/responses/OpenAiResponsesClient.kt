package io.github.chenlongapps.modelatlas.ai.responses

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

@Singleton
internal class OpenAiResponsesClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, RESPONSES_PATH, request.tools.isNotEmpty(), {
            responsesRequest(config, request, streaming = false).toString()
        }) { data ->
            completeResponse(decodeLlmJson<JsonObject>(data), config, request.tools.isNotEmpty())
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, RESPONSES_PATH, request.tools.isNotEmpty(), {
            responsesRequest(config, request, streaming = true).toString()
        }) { events ->
            val offersTools = request.tools.isNotEmpty()
            val text = StringBuilder()
            val summary = StringBuilder()
            val completedItems = CompletedItems()
            while (true) {
                val event = decodeLlmJson<JsonObject>(transport.nextData(events))
                when (event.requiredString("type")) {
                    "response.output_text.delta", "response.refusal.delta" -> {
                        val delta = event.requiredString("delta")
                        text.appendDelta(delta)
                        emit(LlmChunk(content = delta))
                    }
                    "response.reasoning_summary_text.delta" -> {
                        val delta = event.requiredString("delta")
                        summary.appendDelta(delta)
                        emit(LlmChunk(reasoning = delta))
                    }
                    "response.output_item.done" -> completedItems.add(event)
                    "response.completed" -> {
                        val result = completeResponse(event.response(), config, offersTools, completedItems)
                        val remainingText = result.content.remainingAfter(text)
                        val remainingSummary = result.reasoning.remainingAfter(summary)
                        emit(LlmChunk(
                            content = remainingText,
                            reasoning = remainingSummary,
                            finishReason = result.finishReason,
                            usage = result.usage,
                            toolCalls = result.toolCalls,
                            responseContext = result.responseContext,
                        ))
                        break
                    }
                    "response.failed" -> transport.throwRemoteError(event.response()["error"], offersTools)
                    "response.incomplete" -> throw LlmException.Incomplete()
                    "response.cancelled" -> throw LlmException.Terminated()
                    "error" -> transport.throwRemoteError(event["error"] ?: event, offersTools)
                    // 参数分片使用 item_id。交付时直接使用最终有序输出中的完整参数与 call_id。
                }
            }
        }

    private fun completeResponse(
        response: JsonObject,
        config: LlmConfig,
        offersTools: Boolean,
        completedItems: CompletedItems? = null,
    ): LlmResponse {
        val error = response["error"]
        if (error != null && error != JsonNull) transport.throwRemoteError(error, offersTools)
        when (response.requiredString("status")) {
            "completed" -> Unit
            "failed" -> throw LlmException.Remote()
            "incomplete" -> throw LlmException.Incomplete()
            "cancelled" -> throw LlmException.Terminated()
            else -> throw LlmException.Protocol()
        }
        val output = response.parts("output")
        val usage = response["usage"]?.takeUnless { it == JsonNull }
            ?.let { decodeLlmJson<ResponsesUsage>(it.toString()).toModel() }
        return responsesOutput(completedItems?.merge(output) ?: output, config, response, usage)
    }

    private fun JsonObject.response(): JsonObject = this["response"] as? JsonObject ?: throw LlmException.Protocol()

    /** 最终快照决定输出顺序。推理项以 item.done 的完整内容为准。 */
    private class CompletedItems {
        private val items = mutableMapOf<Int, JsonObject>()
        private var size = 0

        fun add(event: JsonObject) {
            val index = (event["output_index"] as? JsonPrimitive)?.intOrNull ?: throw LlmException.Protocol()
            val item = event["item"] as? JsonObject ?: throw LlmException.Protocol()
            size += item.toString().length
            if (index < 0 || size > MAX_OUTPUT_CHARS || items.put(index, item) != null) {
                throw LlmException.Protocol()
            }
        }

        fun merge(output: List<JsonObject>): List<JsonObject> {
            if (items.keys.any { it !in output.indices }) throw LlmException.Protocol()
            return output.mapIndexed { index, item ->
                val done = items[index] ?: return@mapIndexed item
                if (done.requiredString("id") != item.requiredString("id") ||
                    done.requiredString("type") != item.requiredString("type")
                ) throw LlmException.Protocol()
                if (done["type"].stringValue() == "reasoning" && done["encrypted_content"].stringValue() != null) {
                    done
                } else item
            }
        }
    }

    private companion object {
        const val MAX_OUTPUT_CHARS = 1024 * 1024

        fun StringBuilder.appendDelta(delta: String) {
            if (delta.length > MAX_OUTPUT_CHARS - length) throw LlmException.Protocol()
            append(delta)
        }

        fun String.remainingAfter(streamed: CharSequence): String {
            if (!regionMatches(0, streamed.toString(), 0, streamed.length)) throw LlmException.Protocol()
            return substring(streamed.length)
        }
    }
}
