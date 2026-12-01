package io.github.chenlongapps.modelatlas.ai.gemini

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

@Singleton
internal class GeminiGenerateContentClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, { geminiEndpoint(streaming = false) }, request.tools.isNotEmpty(), {
            geminiRequest(config, request).toString()
        }) { data ->
            GeminiResponse(config).apply { accept(decodeResponse(data, config, request)) }.finish()
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, { geminiEndpoint(streaming = true) }, request.tools.isNotEmpty(), {
            geminiRequest(config, request).toString()
        }) { events ->
            val response = GeminiResponse(config)
            while (true) {
                val frame = transport.nextEvent(events) ?: break
                for (chunk in response.accept(decodeResponse(frame.data, config, request, frame.name == "error"))) emit(chunk)
                response.requireCompleteOutput()
            }
            // STOP can precede usage-only frames. The batch is committed after a clean body EOF.
            val result = response.finish()
            emit(LlmChunk(finishReason = result.finishReason, usage = result.usage, toolCalls = result.toolCalls,
                responseContext = result.responseContext))
        }

    private fun decodeResponse(data: String, config: LlmConfig, request: LlmRequest, namedError: Boolean = false): JsonObject =
        decodeLlmJson<JsonObject>(data).also { frame ->
            val error = frame["error"]
            if (error != null && error != JsonNull || namedError) {
                transport.throwRemoteError(error ?: frame, config, request.tools.isNotEmpty())
            }
        }
}
