package io.github.chenlongapps.modelatlas.ai

import io.github.chenlongapps.modelatlas.ai.anthropic.AnthropicMessagesClient
import io.github.chenlongapps.modelatlas.ai.gemini.GeminiGenerateContentClient
import io.github.chenlongapps.modelatlas.ai.openai.OpenAiCompatibleClient
import io.github.chenlongapps.modelatlas.ai.responses.OpenAiResponsesClient
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class ProtocolLlmClient @Inject constructor(
    private val chatCompletions: OpenAiCompatibleClient,
    private val responses: OpenAiResponsesClient,
    private val anthropic: AnthropicMessagesClient,
    private val gemini: GeminiGenerateContentClient,
) : LlmClient {
    override suspend fun complete(config: LlmConfig, request: LlmRequest) = client(config).complete(config, request)

    override fun stream(config: LlmConfig, request: LlmRequest) = client(config).stream(config, request)

    private fun client(config: LlmConfig): LlmClient = when (config.protocol) {
        LlmProtocol.CHAT_COMPLETIONS -> chatCompletions
        LlmProtocol.OPENAI_RESPONSES -> responses
        LlmProtocol.ANTHROPIC_MESSAGES -> anthropic
        LlmProtocol.GEMINI_GENERATE_CONTENT -> gemini
    }
}
