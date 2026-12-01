package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.anthropic.MESSAGES_PATH
import io.github.chenlongapps.modelatlas.ai.gemini.geminiEndpoint
import io.github.chenlongapps.modelatlas.ai.openai.CHAT_COMPLETIONS_PATH
import io.github.chenlongapps.modelatlas.ai.responses.RESPONSES_PATH
import java.security.MessageDigest
import java.util.Base64
import okhttp3.HttpUrl

internal fun LlmConfig.responseScope(): String = responseScope(when (protocol) {
    LlmProtocol.CHAT_COMPLETIONS -> apiEndpoint(CHAT_COMPLETIONS_PATH)
    LlmProtocol.OPENAI_RESPONSES -> apiEndpoint(RESPONSES_PATH)
    LlmProtocol.ANTHROPIC_MESSAGES -> apiEndpoint(MESSAGES_PATH)
    LlmProtocol.GEMINI_GENERATE_CONTENT -> geminiEndpoint(streaming = false)
})

private fun LlmConfig.responseScope(endpoint: HttpUrl): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(endpoint.toString().encodeToByteArray())
    digest.update(0)
    return Base64.getEncoder().encodeToString(digest.digest(modelId.encodeToByteArray()))
}

internal fun LlmMessage.nativeItems(config: LlmConfig, scope: String) =
    responseContext?.takeIf { role == LlmRole.ASSISTANT && it.protocol == config.protocol && it.scope == scope }?.items
