package io.github.chenlongapps.modelatlas.ai.anthropic

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.apiEndpoint
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import io.github.chenlongapps.modelatlas.ai.transport.requiredString
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

@Singleton
internal class AnthropicMessagesClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, { apiEndpoint(MESSAGES_PATH) }, request.tools.isNotEmpty(), {
            anthropicRequest(config, request, streaming = false).toString()
        }) { data ->
            val message = decodeLlmJson<JsonObject>(data)
            val error = message["error"]
            if (error != null && error != JsonNull) transport.throwRemoteError(error, config, request.tools.isNotEmpty())
            anthropicResponse(config, message)
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, { apiEndpoint(MESSAGES_PATH) }, request.tools.isNotEmpty(), {
            anthropicRequest(config, request, streaming = true).toString()
        }) { events ->
            val response = AnthropicStream(config)
            while (true) {
                val frame = transport.nextEvent(events) ?: throw LlmException.Protocol()
                val event = decodeLlmJson<JsonObject>(frame.data)
                val type = event.requiredString("type")
                if (frame.name != null && frame.name != type) throw LlmException.Protocol()
                if (type == "error") transport.throwRemoteError(event["error"], config, request.tools.isNotEmpty())
                response.accept(type, event)?.let { emit(it) }
                if (type == "message_stop") break
            }
        }
}
