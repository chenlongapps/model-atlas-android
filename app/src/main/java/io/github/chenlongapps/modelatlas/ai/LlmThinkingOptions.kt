package io.github.chenlongapps.modelatlas.ai

internal data class LlmThinkingOptions(
    val efforts: List<LlmReasoningEffort> = emptyList(),
    val budget: IntRange = IntRange.EMPTY,
    val adaptive: Boolean = false,
    val specialBudgets: List<Int> = emptyList(),
) {
    fun acceptsBudget(value: Int) = value in budget || value in specialBudgets
}

internal fun LlmProtocol.thinkingOptions(modelId: String): LlmThinkingOptions = when (this) {
    LlmProtocol.CHAT_COMPLETIONS -> LlmThinkingOptions()
    LlmProtocol.OPENAI_RESPONSES -> LlmThinkingOptions(efforts = LlmReasoningEffort.entries)
    LlmProtocol.ANTHROPIC_MESSAGES -> anthropicThinkingOptions(modelId)
    LlmProtocol.GEMINI_GENERATE_CONTENT -> geminiThinkingOptions(modelId.removePrefix("models/"))
}

private fun anthropicThinkingOptions(modelId: String): LlmThinkingOptions {
    val model = modelId.lowercase().replace(Regex("-[0-9]{8}$"), "")
    val standard = listOf(LlmReasoningEffort.LOW, LlmReasoningEffort.MEDIUM, LlmReasoningEffort.HIGH)
    val max = standard + LlmReasoningEffort.MAX
    val extended = standard + listOf(LlmReasoningEffort.XHIGH, LlmReasoningEffort.MAX)
    val budget = 1024..31_999
    return when (model) {
        "claude-opus-4-6" -> LlmThinkingOptions(max, budget, adaptive = true)
        "claude-sonnet-4-6" -> LlmThinkingOptions(max, budget, adaptive = true)
        "claude-opus-4-5" -> LlmThinkingOptions(standard, budget)
        "claude-opus-4-7", "claude-opus-4-8", "claude-opus-5", "claude-opus-5-5",
        "claude-sonnet-5", "claude-sonnet-5-5", "claude-haiku-5-5",
        "claude-fable-5", "claude-fable-5-1", "claude-fable-5-2",
        "claude-mythos-preview", "claude-mythos-5", "claude-mythos-5-1", "claude-mythos-5-2" ->
            LlmThinkingOptions(extended, adaptive = true)
        "claude-3-7-sonnet", "claude-sonnet-4", "claude-sonnet-4-0", "claude-sonnet-4-5",
        "claude-opus-4", "claude-opus-4-0", "claude-opus-4-1", "claude-haiku-4-5" ->
            LlmThinkingOptions(efforts = listOf(LlmReasoningEffort.NONE), budget = budget)
        else -> LlmThinkingOptions()
    }
}

private fun geminiThinkingOptions(modelId: String): LlmThinkingOptions {
    val model = modelId.lowercase().replace(Regex("-(?:[0-9]{2}-[0-9]{4}|[0-9]{2}-[0-9]{2}|[0-9]{3})$"), "")
    val levels = listOf(LlmReasoningEffort.LOW, LlmReasoningEffort.MEDIUM, LlmReasoningEffort.HIGH)
    return when (model) {
        "gemini-4-neon", "gemini-4-hydrogen" -> LlmThinkingOptions(efforts = levels + LlmReasoningEffort.XHIGH)
        "gemini-4-carbon", "gemini-4-argon", "gemini-3.8-flash", "gemini-3.7-flash",
        "gemini-3.1-pro-preview", "gemini-3.1-pro-preview-customtools" -> LlmThinkingOptions(efforts = levels)
        "gemini-3-flash-preview", "gemini-3.1-flash-lite", "gemini-3.1-flash-lite-preview",
        "gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-3.6-flash" ->
            LlmThinkingOptions(efforts = listOf(LlmReasoningEffort.MINIMAL) + levels)
        "gemini-3-pro-preview" ->
            LlmThinkingOptions(efforts = listOf(LlmReasoningEffort.LOW, LlmReasoningEffort.HIGH))
        "gemini-2.5-pro", "gemini-2.5-pro-preview" ->
            LlmThinkingOptions(budget = 128..32768, specialBudgets = listOf(-1))
        "gemini-2.5-flash", "gemini-2.5-flash-preview" ->
            LlmThinkingOptions(budget = 0..24576, specialBudgets = listOf(-1))
        "gemini-2.5-flash-lite", "gemini-2.5-flash-lite-preview" ->
            LlmThinkingOptions(budget = 512..24576, specialBudgets = listOf(-1, 0))
        else -> LlmThinkingOptions()
    }
}
