package io.github.chenlongapps.modelatlas.ui.chat

import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.LlmConfigField
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmThinkingMode
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.ai.history.ChatScrollPosition
import io.github.chenlongapps.modelatlas.ai.history.ChatSessionSummary
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 稳定条目；增量仅更新当前回复，避免逐 token 复制整个历史列表。 */
internal class ChatTurn(val id: Long, val user: String) {
    private val state = MutableStateFlow(ChatReply())
    val reply: StateFlow<ChatReply> = state.asStateFlow()
    internal var exchange: ChatExchange? = null
    internal fun update(reply: ChatReply) { state.value = reply }
}

/** 只在 ViewModel 内存中使用，禁止 Saver / SavedState / 持久化或自动打印字段。 */
internal class ChatConfigDraft(
    val baseUrl: String = "",
    val apiKey: String = "",
    val modelId: String = "",
    val invalidFields: Set<LlmConfigField> = emptySet(),
    val changed: Boolean = false,
    val catalogToolsEnabled: Boolean = true,
    val protocol: LlmProtocol = LlmProtocol.CHAT_COMPLETIONS,
    val reasoningEffort: LlmReasoningEffort? = null,
    val thinkingMode: LlmThinkingMode? = null,
) {
    fun copy(
        baseUrl: String = this.baseUrl,
        apiKey: String = this.apiKey,
        modelId: String = this.modelId,
        invalidFields: Set<LlmConfigField> = this.invalidFields,
        changed: Boolean = this.changed,
        catalogToolsEnabled: Boolean = this.catalogToolsEnabled,
        protocol: LlmProtocol = this.protocol,
        reasoningEffort: LlmReasoningEffort? = this.reasoningEffort,
        thinkingMode: LlmThinkingMode? = this.thinkingMode,
    ) = ChatConfigDraft(
        baseUrl, apiKey, modelId, invalidFields, changed, catalogToolsEnabled, protocol, reasoningEffort, thinkingMode,
    )

    override fun toString() = "ChatConfigDraft([redacted])"
}

internal data class ChatUiState(
    val turns: List<ChatTurn> = emptyList(),
    val input: String = "",
    val modelId: String? = null,
    val isGenerating: Boolean = false,
    val configDraft: ChatConfigDraft? = null,
    val configLoading: Boolean = false,
    val configSaving: Boolean = false,
    val configLoadFailed: Boolean = false,
    val configFailure: ConfigFailure? = null,
    val confirmClearConfig: Boolean = false,
    val catalogToolsEnabled: Boolean = true,
    val conversationId: String? = null,
    val conversationKey: Long = 0,
    val scroll: ChatScrollPosition = ChatScrollPosition(),
    val history: List<ChatSessionSummary> = emptyList(),
    val historyLoading: Boolean = false,
    val historyError: Boolean = false,
) {
    val configurationReady: Boolean get() =
        modelId != null && !configLoading && !configSaving && !configLoadFailed && !historyLoading
    val canStartRequest: Boolean get() = configurationReady && !isGenerating && configDraft == null
    val hasInput: Boolean get() = input.isNotBlank()
    val canReturnFromComposer: Boolean get() = !hasInput && !isGenerating && configDraft == null
    val canSend: Boolean get() = canStartRequest && hasInput
    val canSendSuggestion: Boolean get() = canStartRequest && turns.isEmpty()
    val canStartNewChat: Boolean get() =
        configDraft == null && !configSaving && !historyLoading && (turns.isNotEmpty() || input.isNotEmpty())
}

internal fun String.limitChatTitle(): String {
    val maxCodePoints = 80
    if (length <= maxCodePoints) return this
    return substring(0, offsetByCodePoints(0, minOf(codePointCount(0, length), maxCodePoints)))
}
