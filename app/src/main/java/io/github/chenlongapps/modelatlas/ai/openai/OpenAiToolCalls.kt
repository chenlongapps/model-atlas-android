package io.github.chenlongapps.modelatlas.ai.openai

import io.github.chenlongapps.modelatlas.ai.LlmException
import io.github.chenlongapps.modelatlas.ai.LlmToolCall

/** 索引只用于流式组装；完成消息按索引发送，参数原文留给工具执行器校验。 */
internal class OpenAiToolCalls {
    private val calls = sortedMapOf<Int, PendingCall>()

    fun append(delta: ToolCallDto, index: Int) {
        if (index !in 0 until MAX_CALLS || (delta.type != null && delta.type != "function")) {
            throw LlmException.Protocol()
        }
        calls.getOrPut(index, ::PendingCall).apply {
            id.append(delta.id.orEmpty())
            name.append(delta.function?.name.orEmpty())
            delta.function?.arguments?.let {
                arguments.append(it)
                hasArguments = true
            }
            if (id.length > 256 || name.length > 128 || arguments.length > 65_536) {
                throw LlmException.Protocol()
            }
        }
    }

    fun finish(finishReason: String?): List<LlmToolCall> {
        if ((finishReason == "tool_calls") != calls.isNotEmpty()) throw LlmException.Protocol()
        val result = calls.values.map {
            if (it.id.isBlank() || it.name.isBlank() || !it.hasArguments) throw LlmException.Protocol()
            LlmToolCall(it.id.toString(), it.name.toString(), it.arguments.toString())
        }
        if (result.distinctBy(LlmToolCall::id).size != result.size) throw LlmException.Protocol()
        return result
    }

    private class PendingCall {
        val id = StringBuilder()
        val name = StringBuilder()
        val arguments = StringBuilder()
        var hasArguments = false
    }

    private companion object {
        const val MAX_CALLS = 128
    }
}
