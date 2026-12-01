package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.transport.LlmJson
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull

/** 复用共享连接池，但不改变目录客户端；不记录请求、响应或凭据，不自动重试付费请求。 */
@Singleton
internal class OpenAiCompatibleClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, PATH, request.tools.isNotEmpty(), { encode(config, request, streaming = false) }) { data ->
            val dto = decode(data, request.tools.isNotEmpty())
            val choice = dto.choices.singleOrNull { it.index == 0 } ?: throw LlmException.Protocol()
            val message = choice.message ?: throw LlmException.Protocol()
            if (message.role != "assistant") throw LlmException.Protocol()
            val calls = OpenAiToolCalls().apply {
                message.toolCalls.orEmpty().forEachIndexed { index, call -> append(call, index) }
            }.finish(choice.finishReason)
            if (message.content == null && calls.isEmpty() && message.visibleReasoning.isEmpty()) throw LlmException.Protocol()
            LlmResponse(
                content = message.content.orEmpty(),
                finishReason = choice.finishReason,
                id = dto.id,
                modelId = dto.model,
                usage = dto.usage?.toModel(),
                toolCalls = calls,
                reasoning = message.visibleReasoning,
            )
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, PATH, request.tools.isNotEmpty(), { encode(config, request, streaming = true) }) { events ->
            val calls = OpenAiToolCalls()
            var finishReason: String? = null
            while (true) {
                val data = transport.nextData(events)
                if (data.trim() == "[DONE]") break
                val dto = decode(data, request.tools.isNotEmpty())
                val choice = dto.choices.singleOrNull { it.index == 0 }
                if (choice == null && (dto.choices.isNotEmpty() || dto.usage == null)) throw LlmException.Protocol()
                choice?.delta?.toolCalls.orEmpty().forEach { delta ->
                    if (finishReason != null) throw LlmException.Protocol()
                    calls.append(delta, delta.index ?: throw LlmException.Protocol())
                }
                choice?.finishReason?.let { finishReason = it }
                val chunk = LlmChunk(
                    content = choice?.delta?.content.orEmpty(),
                    finishReason = choice?.finishReason,
                    usage = dto.usage?.toModel(),
                    reasoning = choice?.delta?.visibleReasoning.orEmpty(),
                )
                if (chunk.content.isNotEmpty() || chunk.reasoning.isNotEmpty() || chunk.finishReason != null || chunk.usage != null) emit(chunk)
            }
            val completed = calls.finish(finishReason)
            if (completed.isNotEmpty()) emit(LlmChunk(toolCalls = completed))
        }

    private fun encode(config: LlmConfig, request: LlmRequest, streaming: Boolean) =
        LlmJson.encodeToString(ChatRequestDto.from(config.modelId, request, streaming))

    private fun decode(data: String, offersTools: Boolean): ChatResponseDto {
        val dto = decodeLlmJson<ChatResponseDto>(data)
        if (dto.error != null && dto.error != JsonNull) transport.throwRemoteError(dto.error, offersTools)
        return dto
    }

    private companion object {
        const val PATH = "chat/completions"
    }
}
