package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.StringReader

class VeerSseEventDecoderTest {
    @Test
    fun decodesDataAndMetadataAndIgnoresHeartbeatComments() {
        val events = mutableListOf<VeerSseEventDecoder.Event>()
        VeerSseEventDecoder.read(
            StringReader(": keep-alive\nevent: message\nid: 7\ndata: first\ndata: second\n\n")
        ) { events += it }

        assertEquals(
            listOf(VeerSseEventDecoder.Event("first\nsecond", "message", "7")),
            events
        )
    }

    @Test
    fun dispatchesMultipleEventsAndFlushesFinalEventAtEof() {
        val events = mutableListOf<String>()
        VeerSseEventDecoder.read(StringReader("data: one\r\n\r\ndata: two")) {
            events += it.data
        }

        assertEquals(listOf("one", "two"), events)
    }

    @Test
    fun ignoresUnknownFieldsAndEmptyDataEvents() {
        val events = mutableListOf<String>()
        VeerSseEventDecoder.read(StringReader("retry: 1000\nunknown: x\ndata\n\n")) {
            events += it.data
        }

        assertEquals(listOf(""), events)
    }

    @Test
    fun rejectsOversizedEvent() {
        val oversized = "x".repeat(VeerSseEventDecoder.MAX_EVENT_CHARS + 1)
        assertThrows(IllegalArgumentException::class.java) {
            VeerSseEventDecoder.read(StringReader("data: $oversized\n\n")) { }
        }
    }
}
