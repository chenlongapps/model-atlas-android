package io.github.chenlongapps.modelatlas.ai.responses

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.apiEndpoint
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.optionalObject
import io.github.chenlongapps.modelatlas.ai.transport.parts
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import io.github.chenlongapps.modelatlas.ai.transport.stringValue
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

@Singleton
internal class OpenAiResponsesClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, { apiEndpoint(RESPONSES_PATH) }, request.tools.isNotEmpty(), {
            responsesRequest(config, request, streaming = false).toString()
        }) { data ->
            completeResponse(decodeLlmJson<JsonObject>(data), config, request.tools.isNotEmpty())
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, { apiEndpoint(RESPONSES_PATH) }, request.tools.isNotEmpty(), {
            responsesRequest(config, request, streaming = true).toString()
        }) { events ->
            val offersTools = request.tools.isNotEmpty()
            val output = ResponsesStreamOutput()
            while (true) {
                val frame = transport.nextEvent(events) ?: throw LlmException.Protocol()
                val event = decodeLlmJson<JsonObject>(frame.data)
                val type = event["type"].stringValue()
                if (frame.name == "error" && type == null) transport.throwRemoteError(event["error"] ?: event, config, offersTools)
                if (type == null || (frame.name != null && frame.name != "message" && frame.name != type)) {
                    throw LlmException.Protocol()
                }
                when (type) {
                    "response.output_text.delta", "response.output_text.done",
                    "response.refusal.delta", "response.refusal.done",
                    "response.reasoning_summary_text.delta", "response.reasoning_summary_text.done",
                    "response.function_call_arguments.delta", "response.function_call_arguments.done" ->
                        output.accept(type, event)?.let { emit(it) }
                    "response.output_item.added" -> output.itemAdded(event)
                    "response.output_item.done" -> output.itemDone(event)
                    "response.completed" -> {
                        val result = completeResponse(event.response(), config, offersTools, output)
                        output.verifyVisible(result.content, result.reasoning)
                        emit(LlmChunk(
                            content = result.content.substring(output.streamedTextLength),
                            reasoning = result.reasoning.substring(output.streamedSummaryLength),
                            finishReason = result.finishReason,
                            usage = result.usage,
                            toolCalls = result.toolCalls,
                            responseContext = result.responseContext,
                        ))
                        break
                    }
                    "response.failed" -> transport.throwRemoteError(event.response()["error"], config, offersTools)
                    "response.incomplete" -> throw LlmException.Incomplete()
                    "response.cancelled" -> throw LlmException.Terminated()
                    "error" -> transport.throwRemoteError(event["error"] ?: event, config, offersTools)
                }
            }
        }

    private fun completeResponse(
        response: JsonObject,
        config: LlmConfig,
        offersTools: Boolean,
        streamed: ResponsesStreamOutput? = null,
    ): LlmResponse {
        val error = response["error"]
        if (error != null && error != JsonNull) transport.throwRemoteError(error, config, offersTools)
        when (response.requiredString("status")) {
            "completed" -> Unit
            "failed" -> throw LlmException.Remote()
            "incomplete" -> throw LlmException.Incomplete()
            "cancelled" -> throw LlmException.Terminated()
            else -> throw LlmException.Protocol()
        }
        val output = response.parts("output")
        val usage = response.optionalObject("usage")?.responsesUsage()
        return responsesOutput(streamed?.reconcile(output) ?: output, config, response, usage)
    }

    private fun JsonObject.response(): JsonObject = this["response"] as? JsonObject ?: throw LlmException.Protocol()

}
