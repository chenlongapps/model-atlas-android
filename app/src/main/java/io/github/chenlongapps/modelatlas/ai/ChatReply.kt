package io.github.chenlongapps.modelatlas.ai

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation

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
    val call: LlmToolCall? = null,
    val resultContent: String? = null,
    val visible: Boolean = true,
)

internal sealed interface ChatContentBlock {
    data class Markdown(val text: String) : ChatContentBlock
    data class Reasoning(val text: String) : ChatContentBlock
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
