package io.github.chenlongapps.modelatlas.ai.orchestration

import io.github.chenlongapps.modelatlas.ai.tools.PreparedToolCall
import io.github.chenlongapps.modelatlas.ai.tools.ToolResult
import io.github.chenlongapps.modelatlas.ai.tools.ToolSession
import kotlinx.serialization.json.JsonObject

/** 用固定大小的近期样本确认重复，工具及文本原文仍正常回传和保存。 */
internal class LoopDetector {
    private data class Step(
        val name: String,
        val arguments: Map<String, Any>?,
        val invalidArguments: String?,
        val result: ToolResult,
    )

    private val recent = ArrayDeque<Step>()

    fun recordTools(calls: List<PreparedToolCall>, results: List<ToolResult>, session: ToolSession): Boolean {
        val start = (calls.size - TOOL_WINDOW).coerceAtLeast(0)
        for (index in start until calls.size) {
            val call = calls[index]
            if (recent.size == TOOL_WINDOW) recent.removeFirst()
            recent.addLast(Step(
                call.call.name,
                call.arguments?.let { session.comparableArguments(call.call.name, it) },
                if (call.arguments == null) call.call.arguments.trim() else null,
                results[index].forComparison(),
            ))
        }
        return (1..TOOL_WINDOW / 3).any { period ->
            // 同批调用由模型一次发出。出现跨批的重复，且最新整批都在循环内，才触发兜底。
            val repetitions = if (period == 1) 4 else 3
            val length = period * repetitions
            length <= recent.size && length > calls.size &&
                (recent.size - length until recent.size - period).all { recent[it] == recent[it + period] }
        }
    }

    private fun ToolResult.forComparison(): ToolResult = when (this) {
        is ToolResult.Success -> {
            val page = data as? JsonObject
            val comparableData = if (page != null && "next_cursor" in page) {
                JsonObject(page - "next_cursor")
            } else data
            copy(data = comparableData, dataRef = null, displayData = null)
        }
        else -> this
    }

    /** 正文和推理各使用一个尾部窗口。比较时跳过空白，流出的内容保留原样。 */
    class Text {
        private val tail = StringBuilder()
        private var untilCheck = CHECK_INTERVAL

        /** 返回确认重复时已接收的字符数，以保留此前的流式内容。 */
        fun repeatedThrough(delta: String): Int? {
            for (index in delta.indices) {
                val char = delta[index]
                if (char.isWhitespace()) continue
                tail.append(char)
                untilCheck--
                if (untilCheck == 0) {
                    untilCheck = CHECK_INTERVAL
                    if (tail.length >= 2 * TEXT_WINDOW) tail.delete(0, tail.length - TEXT_WINDOW)
                    if (hasLoop()) return index + 1
                }
            }
            return null
        }

        fun hasLoop(): Boolean {
            val last = tail.lastIndex
            if (tail.length < MIN_LONG_PERIOD * TEXT_REPETITIONS) return false
            for (period in 1..minOf(MAX_PERIOD, tail.length / TEXT_REPETITIONS)) {
                if (tail[last] != tail[last - period] || tail[last - 31] != tail[last - period - 31]) continue
                val length = maxOf(MIN_LONG_PERIOD, period) * TEXT_REPETITIONS
                if (!repeats(period, length)) continue
                // 确认最短周期后，短句需要更长的重复才算异常。装饰性分隔符不计入。
                return (period >= MIN_LONG_PERIOD || repeats(period, MIN_SHORT_RUN)) &&
                    (tail.length - period..last).any { tail[it].isLetterOrDigit() }
            }
            return false
        }

        private fun repeats(period: Int, length: Int): Boolean =
            tail.length >= length &&
                (tail.lastIndex downTo tail.length - length + period).all { tail[it] == tail[it - period] }
    }

    private companion object {
        const val TOOL_WINDOW = 24
        const val MIN_LONG_PERIOD = 64
        const val MIN_SHORT_RUN = 768
        const val MAX_PERIOD = 4_096
        const val TEXT_REPETITIONS = 4
        const val TEXT_WINDOW = MAX_PERIOD * TEXT_REPETITIONS
        const val CHECK_INTERVAL = 128
    }
}
