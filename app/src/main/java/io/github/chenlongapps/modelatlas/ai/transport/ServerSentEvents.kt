package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmException
import okio.BufferedSource
import okio.ByteString.Companion.encodeUtf8

internal class ServerSentEvent(val data: String, val name: String?) {
    override fun toString() = "ServerSentEvent([redacted])"
}

/** 按字节限制 UTF-8 事件及响应体，包括注释和其他未识别字段。 */
internal class ServerSentEvents(private val source: BufferedSource) {
    private var firstLine = true
    private var afterCr = false
    private var remaining = MAX_STREAM_BYTES
    private val utf8 = Charsets.UTF_8.newDecoder()

    fun nextEvent(): ServerSentEvent? {
        var name: String? = null
        val data = mutableListOf<String>()
        var bytes = 0L
        while (true) {
            if (afterCr) {
                afterCr = false
                if (source.request(1) && source.buffer[0] == LF) {
                    source.skip(1)
                    account(1)
                }
            }
            if (source.exhausted()) break
            val length = lineLength(minOf(MAX_EVENT_BYTES - bytes, remaining))
            val raw = utf8.decodeLlmUtf8(source.readByteArray(length))
            afterCr = source.readByte() == CR
            bytes += length + 1
            account(length + 1)
            val line = if (firstLine) raw.removePrefix("\uFEFF") else raw
            firstLine = false
            if (line.isEmpty()) {
                if (data.isNotEmpty()) return ServerSentEvent(data.joinToString("\n"), name)
                name = null
                bytes = 0
                continue
            }
            val field = line.substringBefore(':')
            val value = line.substringAfter(':', "").removePrefix(" ")
            when (field) {
                "data" -> data += value
                "event" -> name = value.ifEmpty { null }
            }
        }
        // 没有空行就未完成派发，不能把半个事件视为有效 JSON。
        if (data.isNotEmpty()) throw LlmException.Protocol()
        return null
    }

    private fun lineLength(limit: Long): Long {
        var offset = 0L
        while (offset < limit && source.request(offset + 1)) {
            val end = source.buffer.indexOfElement(LINE_ENDINGS, offset)
            if (end in 0 until limit) return end
            offset = source.buffer.size
        }
        throw LlmException.Protocol()
    }

    private fun account(consumed: Long) {
        remaining -= consumed
        if (remaining < 0) throw LlmException.Protocol()
    }

    private companion object {
        val LINE_ENDINGS = "\r\n".encodeUtf8()
        const val CR: Byte = 13
        const val LF: Byte = 10
        const val MAX_STREAM_BYTES = 8L * 1024 * 1024
        const val MAX_EVENT_BYTES = 1024L * 1024
    }
}
