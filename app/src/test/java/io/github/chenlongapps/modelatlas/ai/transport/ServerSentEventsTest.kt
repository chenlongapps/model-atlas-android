package io.github.chenlongapps.modelatlas.ai.transport

import io.github.chenlongapps.modelatlas.ai.LlmException
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerSentEventsTest {
    @Test fun acceptsMixedLineEndingsWithoutConsumingTheNextEvent() {
        val events = ServerSentEvents(Buffer().writeUtf8("\uFEFF:comment\r\r\nevent: example\rdata: 甲\r\ndata: 乙\n\rdata: tail\n\n"))
        val first = requireNotNull(events.nextEvent())
        assertEquals("example", first.name)
        assertEquals("甲\n乙", first.data)
        assertEquals("tail", events.nextEvent()?.data)
        assertNull(events.nextEvent())
    }

    @Test fun rejectsInvalidUtf8InsteadOfChangingOpaqueFields() {
        val data = Buffer().writeUtf8("data: {\"signature\":\"").writeByte(0xc3).writeUtf8("\"}\n\n")
        assertThrows(LlmException.Protocol::class.java) { ServerSentEvents(data).nextEvent() }
    }

    @Test fun capsTheEntireStreamIncludingUndispatchedComments() {
        val input = Buffer()
        val event = ":" + "中".repeat(300_000) + "\n\n"
        repeat(10) { input.writeUtf8(event) }
        assertThrows(LlmException.Protocol::class.java) { ServerSentEvents(input).nextEvent() }
    }
}
