package io.github.chenlongapps.modelatlas.ui.chat

import io.github.chenlongapps.modelatlas.ai.LlmConfigField
import io.github.chenlongapps.modelatlas.ai.config.ConfigFailure
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ChatReplyStatus { WAITING, STREAMING, COMPLETE, FAILED, STOPPED }
internal enum class ChatError { NETWORK, TIMEOUT, HTTP, PROTOCOL, REMOTE, LIMIT, TOOLS_UNSUPPORTED, UNKNOWN }
internal enum class ChatToolStatus { RUNNING, SUCCEEDED, FAILED, CANCELLED }

internal data class ChatToolActivity(
    val callId: String,
    val invocation: ToolInvocation,
    val status: ChatToolStatus = ChatToolStatus.RUNNING,
    val count: Int? = null,
    val truncated: Boolean = false,
    val error: ToolError? = null,
)

internal sealed interface ChatContentBlock {
    data class Markdown(val text: String) : ChatContentBlock
    data class Data(val component: AssistantDataComponent) : ChatContentBlock
}

internal data class ChatReply(
    val blocks: List<ChatContentBlock> = emptyList(),
    val status: ChatReplyStatus = ChatReplyStatus.WAITING,
    val error: ChatError? = null,
    val httpStatus: Int? = null,
    val finishReason: String? = null,
    val tools: List<ChatToolActivity> = emptyList(),
) {
    constructor(text: String, status: ChatReplyStatus, error: ChatError? = null, tools: List<ChatToolActivity> = emptyList()) :
        this(if (text.isEmpty()) emptyList() else listOf(ChatContentBlock.Markdown(text)), status, error, tools = tools)

    val text: String get() = blocks.filterIsInstance<ChatContentBlock.Markdown>().joinToString("\n\n") { it.text }
}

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
) {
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
) {
    val configurationReady: Boolean get() = modelId != null && !configLoading && !configSaving && !configLoadFailed
    val canStartRequest: Boolean get() = configurationReady && !isGenerating && configDraft == null
    val hasInput: Boolean get() = input.isNotBlank()
    val canReturnFromComposer: Boolean get() = !hasInput && !isGenerating && configDraft == null
    val canSend: Boolean get() = canStartRequest && hasInput
    val canSendSuggestion: Boolean get() = canStartRequest && turns.isEmpty()
    val canStartNewChat: Boolean get() =
        configDraft == null && !configSaving && (turns.isNotEmpty() || input.isNotEmpty())
}
