package io.github.chenlongapps.modelatlas.ai

internal fun LlmProtocol.supportsReasoningEffort(effort: LlmReasoningEffort?): Boolean = when (this) {
    LlmProtocol.CHAT_COMPLETIONS, LlmProtocol.OPENAI_RESPONSES, LlmProtocol.ANTHROPIC_MESSAGES -> true
    LlmProtocol.GEMINI_GENERATE_CONTENT -> effort != LlmReasoningEffort.NONE && effort != LlmReasoningEffort.MAX
}
