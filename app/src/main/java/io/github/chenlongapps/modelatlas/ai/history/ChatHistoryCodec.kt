package io.github.chenlongapps.modelatlas.ai.history

import io.github.chenlongapps.modelatlas.ai.ChatContentBlock
import io.github.chenlongapps.modelatlas.ai.ChatError
import io.github.chenlongapps.modelatlas.ai.ChatReply
import io.github.chenlongapps.modelatlas.ai.ChatReplyStatus
import io.github.chenlongapps.modelatlas.ai.ChatToolActivity
import io.github.chenlongapps.modelatlas.ai.ChatToolStatus
import io.github.chenlongapps.modelatlas.ai.LlmMessage
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmResponseContext
import io.github.chenlongapps.modelatlas.ai.LlmRole
import io.github.chenlongapps.modelatlas.ai.LlmToolCall
import io.github.chenlongapps.modelatlas.ai.orchestration.ChatExchange
import io.github.chenlongapps.modelatlas.ai.tools.ToolArgumentSummary
import io.github.chenlongapps.modelatlas.ai.tools.ToolError
import io.github.chenlongapps.modelatlas.ai.tools.ToolInvocation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

private val historyJson = Json { ignoreUnknownKeys = true }

internal fun encodeReply(reply: ChatReply): String = historyJson.encodeToString(
    ReplySnapshot(
        reply.blocks.map { block ->
            when (block) {
                is ChatContentBlock.Markdown -> BlockSnapshot.Markdown(block.text)
                is ChatContentBlock.Reasoning -> BlockSnapshot.Reasoning(
                    block.text, block.durationMillis, interrupted = block.interrupted || block.startedAt != null,
                )
                is ChatContentBlock.Data -> BlockSnapshot.Data(block.component.toSnapshot())
                is ChatToolActivity -> BlockSnapshot.Tool(ToolSnapshot(block))
            }
        },
        reply.status.name, reply.error?.name, reply.httpStatus, reply.finishReason,
        attempt = reply.attempt,
    ),
)

internal fun decodeReply(encoded: String): ChatReply {
    val stored = historyJson.decodeFromString<ReplySnapshot>(encoded)
    val status = ChatReplyStatus.valueOf(stored.status)
    return ChatReply(
        // 旧快照未记录工具插入点，按旧界面的顺序恢复在回复正文前。
        blocks = stored.tools.map(ToolSnapshot::toActivity) + stored.blocks.map { block ->
            when (block) {
                is BlockSnapshot.Markdown -> ChatContentBlock.Markdown(block.text)
                is BlockSnapshot.Reasoning -> ChatContentBlock.Reasoning(
                    block.text, durationMillis = block.durationMillis, interrupted = block.interrupted,
                )
                is BlockSnapshot.Data -> ChatContentBlock.Data(block.component.toComponent())
                is BlockSnapshot.Tool -> block.activity.toActivity()
            }
        },
        status = when (status) {
            ChatReplyStatus.WAITING, ChatReplyStatus.STREAMING -> ChatReplyStatus.STOPPED
            else -> status
        },
        error = stored.error?.let { name -> ChatError.entries.firstOrNull { it.name == name } ?: ChatError.UNKNOWN },
        httpStatus = stored.httpStatus,
        finishReason = stored.finishReason,
        attempt = stored.attempt,
    )
}

internal fun encodeExchange(exchange: ChatExchange): String =
    historyJson.encodeToString(exchange.messages.map(::RequestMessageSnapshot))

/** 请求投影可以独立演进；无法读取时仍恢复完整的归档回复。 */
internal fun decodeExchange(encoded: String): ChatExchange? = try {
    val messages = historyJson.decodeFromString<List<RequestMessageSnapshot>>(encoded).map(RequestMessageSnapshot::toMessage)
    if (messages.firstOrNull()?.role == LlmRole.USER) ChatExchange(messages) else null
} catch (_: IllegalArgumentException) {
    null
}

@Serializable
private data class ReplySnapshot(
    val blocks: List<BlockSnapshot>,
    val status: String,
    val error: String? = null,
    val httpStatus: Int? = null,
    val finishReason: String? = null,
    val tools: List<ToolSnapshot> = emptyList(),
    val attempt: Int = 0,
)

@Serializable
private sealed interface BlockSnapshot {
    @Serializable
    @SerialName("markdown")
    data class Markdown(val text: String) : BlockSnapshot

    @Serializable
    @SerialName("reasoning")
    data class Reasoning(
        val text: String,
        val durationMillis: Long? = null,
        val interrupted: Boolean = false,
    ) : BlockSnapshot

    @Serializable
    @SerialName("data")
    data class Data(val component: ComponentSnapshot) : BlockSnapshot

    @Serializable
    @SerialName("tool")
    data class Tool(val activity: ToolSnapshot) : BlockSnapshot
}

@Serializable
private data class ToolSnapshot(
    val callId: String,
    val name: String?,
    val argumentSummaries: List<ArgumentSummarySnapshot>,
    val status: String,
    val count: Int? = null,
    val truncated: Boolean = false,
    val error: String? = null,
    val call: CallSnapshot? = null,
    val resultContent: String? = null,
    val visible: Boolean = true,
) {
    constructor(activity: ChatToolActivity) : this(
        activity.callId,
        activity.invocation.name,
        activity.invocation.arguments.map { ArgumentSummarySnapshot(it.field, it.value) },
        activity.status.name, activity.count, activity.truncated, activity.error?.name,
        activity.call?.let(::CallSnapshot), activity.resultContent, activity.visible,
    )

    fun toActivity(): ChatToolActivity {
        val toolStatus = ChatToolStatus.valueOf(status)
        return ChatToolActivity(
            callId, ToolInvocation(name, argumentSummaries.map { ToolArgumentSummary(it.field, it.value) }),
            if (toolStatus == ChatToolStatus.RUNNING) ChatToolStatus.CANCELLED else toolStatus,
            count, truncated, error?.let(ToolError::valueOf), call?.toCall(), resultContent, visible,
        )
    }
}

@Serializable
private data class ArgumentSummarySnapshot(val field: String, val value: String?)

@Serializable
private data class CallSnapshot(val id: String, val name: String, val arguments: String) {
    constructor(call: LlmToolCall) : this(call.id, call.name, call.arguments)

    fun toCall() = LlmToolCall(id, name, arguments)
}

@Serializable
private data class RequestMessageSnapshot(
    val role: String,
    val content: String?,
    val toolCalls: List<CallSnapshot> = emptyList(),
    val toolCallId: String? = null,
    val responseContext: ResponseContextSnapshot? = null,
    val toolResultIsError: Boolean = false,
) {
    constructor(message: LlmMessage) : this(
        message.role.name, message.content, message.toolCalls.map(::CallSnapshot), message.toolCallId,
        message.responseContext?.let { ResponseContextSnapshot(it.protocol.name, it.scope, it.items) },
        message.toolResultIsError,
    )

    fun toMessage() = LlmMessage(
        LlmRole.valueOf(role), content, toolCalls.map(CallSnapshot::toCall), toolCallId,
        responseContext?.toContext(), toolResultIsError,
    )
}

@Serializable
private data class ResponseContextSnapshot(val protocol: String, val scope: String, val items: JsonArray) {
    fun toContext(): LlmResponseContext? = LlmProtocol.entries.firstOrNull { it.name == protocol }
        ?.let { LlmResponseContext(it, scope, items) }
}
