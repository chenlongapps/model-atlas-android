package io.github.chenlongapps.modelatlas.ai

import io.github.chenlongapps.modelatlas.ai.tools.AssistantDataComponent
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import kotlin.time.TimeMark

internal enum class ChatReplyStatus { WAITING, STREAMING, COMPLETE, FAILED, STOPPED }
internal enum class ChatError { NETWORK, TIMEOUT, HTTP, PROTOCOL, REMOTE, CONTEXT_EXCEEDED, TEXT_LOOP, TOOLS_UNSUPPORTED, UNSUPPORTED_CONTINUATION, UNKNOWN, THINKING_REJECTED }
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
) : ChatContentBlock

internal sealed interface ChatContentBlock {
    data class Markdown(val text: String) : ChatContentBlock
    data class Reasoning(
        val text: String,
        val startedAt: TimeMark? = null,
        val durationMillis: Long? = null,
        val interrupted: Boolean = false,
    ) : ChatContentBlock
    data class Data(val component: AssistantDataComponent) : ChatContentBlock
}

internal data class ChatReply(
    /** 生成中只追加或原位更新，索引是本次生成内的稳定标识，也随归档顺序恢复。 */
    val blocks: List<ChatContentBlock> = emptyList(),
    val status: ChatReplyStatus = ChatReplyStatus.WAITING,
    val error: ChatError? = null,
    val httpStatus: Int? = null,
    val finishReason: String? = null,
    val attempt: Int = 0,
) {
    constructor(text: String, status: ChatReplyStatus, error: ChatError? = null) :
        this(if (text.isEmpty()) emptyList() else listOf(ChatContentBlock.Markdown(text)), status, error)

    val text: String get() = blocks.filterIsInstance<ChatContentBlock.Markdown>().joinToString("\n\n") { it.text }
}
