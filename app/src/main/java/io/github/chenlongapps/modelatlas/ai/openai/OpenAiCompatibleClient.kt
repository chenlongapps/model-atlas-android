package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.LlmUsage
import io.github.chenlongapps.modelatlas.ai.withPrevious
import io.github.chenlongapps.modelatlas.ai.transport.LlmJson
import io.github.chenlongapps.modelatlas.ai.transport.LlmTransport
import io.github.chenlongapps.modelatlas.ai.transport.apiEndpoint
import io.github.chenlongapps.modelatlas.ai.transport.decodeLlmJson
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

internal const val CHAT_COMPLETIONS_PATH = "chat/completions"

/** 复用共享连接池，但不改变目录客户端；不记录请求、响应或凭据，不自动重试付费请求。 */
@Singleton
internal class OpenAiCompatibleClient @Inject constructor(
    private val transport: LlmTransport,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
        transport.complete(config, { apiEndpoint(CHAT_COMPLETIONS_PATH) }, request.tools.isNotEmpty(), { encode(config, request, streaming = false) }) { data ->
            val dto = decode(data, config, request.tools.isNotEmpty())
            val choice = dto.choices.filterNotNull().singleOrNull { it.index == 0 } ?: throw LlmException.Protocol()
            val message = choice.message ?: throw LlmException.Protocol()
            if (message.role != "assistant") throw LlmException.Protocol()
            verifyFinish(choice.finishReason)
            val calls = OpenAiToolCalls().apply {
                message.toolCalls.orEmpty().filterNotNull().forEachIndexed { index, call -> append(call, index) }
            }.finish(choice.finishReason)
            val native = ChatReasoningContext().apply { append(message, streaming = false) }.finish(config)
            if (message.visibleText.isEmpty() && calls.isEmpty() && message.visibleReasoning.isEmpty() && native.items.isEmpty()) {
                throw LlmException.Protocol()
            }
            LlmResponse(
                content = message.visibleText,
                finishReason = choice.finishReason,
                id = dto.id,
                modelId = dto.model,
                usage = dto.usage?.chatUsage(),
                toolCalls = calls,
                reasoning = message.visibleReasoning,
                responseContext = native,
            )
        }

    override fun stream(config: LlmConfig, request: LlmRequest): Flow<LlmChunk> =
        transport.stream(config, { apiEndpoint(CHAT_COMPLETIONS_PATH) }, request.tools.isNotEmpty(), { encode(config, request, streaming = true) }) { events ->
            val calls = OpenAiToolCalls()
            val context = ChatReasoningContext()
            var finishReason: String? = null
            var hasVisibleOutput = false
            var usage: LlmUsage? = null
            while (true) {
                val event = transport.nextEvent(events) ?: throw LlmException.Protocol()
                if (event.name != "error") {
                    if (event.data.trim() == "[DONE]") break
                    if (event.data.trim() == "null") continue
                }
                val dto = decode(event.data, config, request.tools.isNotEmpty(), event.name == "error")
                usage = dto.usage?.chatUsage()?.withPrevious(usage) ?: usage
                val choices = dto.choices.filterNotNull()
                val choice = choices.singleOrNull { it.index == 0 }
                if (choice == null && (choices.isNotEmpty() || dto.choices.isEmpty() && dto.usage == null)) {
                    throw LlmException.Protocol()
                }
                val delta = choice?.delta
                if (delta?.role?.let { it.isNotBlank() && it != "assistant" } == true) throw LlmException.Protocol()
                val text = delta?.visibleText.orEmpty()
                val reasoning = delta?.visibleReasoning.orEmpty()
                val wireChange = text.isNotEmpty() || reasoning.isNotEmpty() || delta?.hasNativePayload() == true ||
                    delta?.toolCalls.orEmpty().any { it != null }
                if (finishReason != null && (wireChange || choice?.finishReason?.let { it != finishReason } == true)) {
                    throw LlmException.Protocol()
                }
                delta?.let { context.append(it, streaming = true) }
                delta?.toolCalls.orEmpty().filterNotNull().forEach { call ->
                    calls.append(call, call.index ?: throw LlmException.Protocol())
                }
                val newFinish = choice?.finishReason?.takeIf { finishReason == null }
                finishReason = finishReason ?: newFinish
                hasVisibleOutput = hasVisibleOutput || text.isNotEmpty() || reasoning.isNotEmpty()
                if (text.isNotEmpty() || reasoning.isNotEmpty() || newFinish != null) {
                    emit(LlmChunk(content = text, finishReason = newFinish, reasoning = reasoning))
                }
            }
            verifyFinish(finishReason)
            val completed = calls.finish(finishReason)
            val native = context.finish(config)
            if (!hasVisibleOutput && completed.isEmpty() && native.items.isEmpty()) throw LlmException.Protocol()
            emit(LlmChunk(usage = usage, toolCalls = completed, responseContext = native))
        }

    private fun encode(config: LlmConfig, request: LlmRequest, streaming: Boolean) =
        LlmJson.encodeToString(ChatRequestDto.from(config, request, streaming))

    private fun decode(data: String, config: LlmConfig, offersTools: Boolean, namedError: Boolean = false): ChatResponseDto {
        if (namedError) {
            val body = decodeLlmJson<JsonObject>(data)
            transport.throwRemoteError(body["error"] ?: body, config, offersTools)
        }
        val dto = decodeLlmJson<ChatResponseDto>(data)
        if (dto.error != null && dto.error != JsonNull) transport.throwRemoteError(dto.error, config, offersTools)
        return dto
    }

    private fun verifyFinish(reason: String?) {
        when (reason) {
            "length" -> throw LlmException.Incomplete()
            "content_filter" -> throw LlmException.Terminated()
            "function_call" -> throw LlmException.UnsupportedContinuation()
        }
    }

    private fun MessageDto.hasNativePayload() =
        listOf(reasoningContent, reasoning, reasoningDetails).any { it != null && it != JsonNull }
}
