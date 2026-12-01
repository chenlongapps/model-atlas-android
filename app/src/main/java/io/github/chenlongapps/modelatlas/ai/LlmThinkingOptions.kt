package io.github.chenlongapps.modelatlas.ai

internal data class LlmThinkingOptions(
    val efforts: List<LlmReasoningEffort>,
    val modes: List<LlmThinkingMode> = emptyList(),
)

internal fun LlmProtocol.thinkingOptions(): LlmThinkingOptions = when (this) {
    LlmProtocol.CHAT_COMPLETIONS, LlmProtocol.OPENAI_RESPONSES ->
        LlmThinkingOptions(efforts = LlmReasoningEffort.entries)
    LlmProtocol.ANTHROPIC_MESSAGES -> LlmThinkingOptions(
        efforts = listOf(
            LlmReasoningEffort.LOW, LlmReasoningEffort.MEDIUM, LlmReasoningEffort.HIGH,
            LlmReasoningEffort.XHIGH, LlmReasoningEffort.MAX,
        ),
        modes = LlmThinkingMode.entries,
    )
    LlmProtocol.GEMINI_GENERATE_CONTENT -> LlmThinkingOptions(
        efforts = listOf(
            LlmReasoningEffort.MINIMAL, LlmReasoningEffort.LOW, LlmReasoningEffort.MEDIUM,
            LlmReasoningEffort.HIGH, LlmReasoningEffort.XHIGH,
        ),
    )
}
