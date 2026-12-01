package io.github.chenlongapps.modelatlas.ai

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

enum class LlmProtocol { CHAT_COMPLETIONS, OPENAI_RESPONSES, ANTHROPIC_MESSAGES, GEMINI_GENERATE_CONTENT }

enum class LlmReasoningEffort {
    NONE, MINIMAL, LOW, MEDIUM, HIGH, XHIGH, MAX,
}

enum class LlmThinkingMode { ADAPTIVE, DISABLED }

/** baseUrl 是 API 根路径（例如 https://host/v1/）；协议客户端追加对应路径。 */
class LlmConfig(
    val baseUrl: String,
    val apiKey: String,
    val modelId: String,
    val timeouts: LlmTimeouts = LlmTimeouts(),
    val protocol: LlmProtocol = LlmProtocol.CHAT_COMPLETIONS,
    val reasoningEffort: LlmReasoningEffort? = null,
    val thinkingMode: LlmThinkingMode? = null,
) {
    init {
        require(apiKey.isValidLlmApiKey()) { "Invalid API key" }
        require(modelId.isValidLlmModelId(protocol)) { "Model ID is required" }
        val thinking = protocol.thinkingOptions()
        require(reasoningEffort == null || reasoningEffort in thinking.efforts) { "Unsupported reasoning effort" }
        require(thinkingMode == null || thinkingMode in thinking.modes) { "Unsupported thinking mode" }
    }

    internal val hasThinkingControls: Boolean
        get() = reasoningEffort != null || thinkingMode != null

    // 不使用 data class，避免自动 toString/copy/componentN 意外暴露凭据。
    override fun toString(): String = "LlmConfig([redacted])"

    /** 在提交配置时提前校验，规则与真实请求一致，不联网。 */
    fun validate() { apiBaseUrl() }
}

/** 流式 read 是相邻网络读取的空闲超时；call 是包含整个响应体的总时限，均不可无限等待。 */
data class LlmTimeouts(
    val connectMillis: Long = 15_000,
    val readMillis: Long = 60_000,
    val writeMillis: Long = 30_000,
    val callMillis: Long = 300_000,
) {
    init {
        require(listOf(connectMillis, readMillis, writeMillis, callMillis).all { it in 1..Int.MAX_VALUE.toLong() }) {
            "Timeouts must be positive milliseconds within Int range"
        }
    }
}

enum class LlmRole { SYSTEM, USER, ASSISTANT, TOOL }

data class LlmToolDefinition(val name: String, val description: String, val parameters: JsonObject)

data class LlmToolCall(val id: String, val name: String, val arguments: String)

/** 原样交回生成它的协议与模型端点；界面和工具执行器只读取可见文本与调用。 */
@ConsistentCopyVisibility
data class LlmResponseContext internal constructor(
    internal val protocol: LlmProtocol,
    internal val scope: String,
    internal val items: JsonArray,
) {
    internal val byteSize = items.toString().encodeToByteArray().size

    override fun toString(): String = "LlmResponseContext([redacted])"
}

data class LlmMessage(
    val role: LlmRole,
    val content: String?,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val toolCallId: String? = null,
    val responseContext: LlmResponseContext? = null,
    val toolResultIsError: Boolean = false,
)

data class LlmRequest(
    val messages: List<LlmMessage>,
    val temperature: Double? = null,
    val maxOutputTokens: Int? = null,
    val tools: List<LlmToolDefinition> = emptyList(),
) {
    init {
        require(messages.isNotEmpty()) { "Messages are required" }
        require(temperature == null || (temperature.isFinite() && temperature in 0.0..2.0)) { "Invalid temperature" }
        require(maxOutputTokens == null || maxOutputTokens > 0) { "Invalid output token limit" }
    }
}

data class LlmUsage(
    val inputTokens: Long?,
    val outputTokens: Long?,
    val totalTokens: Long?,
    val cachedInputTokens: Long? = null,
    val reasoningTokens: Long? = null,
    val cacheCreationInputTokens: Long? = null,
    val toolUseInputTokens: Long? = null,
)

/** One request can report several partial cumulative snapshots. A reported zero is a value. */
internal fun LlmUsage.withPrevious(previous: LlmUsage?): LlmUsage = LlmUsage(
    inputTokens ?: previous?.inputTokens,
    outputTokens ?: previous?.outputTokens,
    totalTokens ?: previous?.totalTokens,
    cachedInputTokens ?: previous?.cachedInputTokens,
    reasoningTokens ?: previous?.reasoningTokens,
    cacheCreationInputTokens ?: previous?.cacheCreationInputTokens,
    toolUseInputTokens ?: previous?.toolUseInputTokens,
)

data class LlmResponse(
    val content: String,
    val finishReason: String?,
    val id: String?,
    val modelId: String?,
    val usage: LlmUsage?,
    val toolCalls: List<LlmToolCall> = emptyList(),
    val reasoning: String = "",
    val responseContext: LlmResponseContext? = null,
)

/** 空文本可能携带 finishReason 或 usage；finishReason 不代表 SSE 已完整结束。 */
data class LlmChunk(
    val content: String = "",
    val finishReason: String? = null,
    val usage: LlmUsage? = null,
    /** 客户端收到完整结束事件后才提供已拼接的调用。 */
    val toolCalls: List<LlmToolCall> = emptyList(),
    val reasoning: String = "",
    /** 只在协议确认完成后发送。 */
    val responseContext: LlmResponseContext? = null,
)
