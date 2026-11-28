package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VeerOpenAiStreamChunkParserTest {
    @Test
    fun extractsOnlyVisibleTextDelta() {
        val payload = """{"choices":[{"index":0,"delta":{"role":"assistant","content":"Namaste"}}]}"""
        assertEquals("Namaste", VeerOpenAiStreamChunkParser.textDelta(payload))
    }

    @Test
    fun ignoresToolCallFragmentsAndMetadata() {
        val tool = """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"send_email","arguments":"{"}}]}}]}"""
        val role = """{"choices":[{"delta":{"role":"assistant"}}]}"""
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta(tool))
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta(role))
    }

    @Test
    fun ignoresDoneSentinelAndMalformedPayload() {
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta("[DONE]"))
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta("not-json"))
        assertTrue(VeerOpenAiStreamChunkParser.isFinished("[DONE]"))
    }

    @Test
    fun detectsFinishReasonWithoutTreatingItAsText() {
        val payload = """{"choices":[{"delta":{},"finish_reason":"stop"}]}"""
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta(payload))
        assertTrue(VeerOpenAiStreamChunkParser.isFinished(payload))
        assertFalse(VeerOpenAiStreamChunkParser.isFinished("""{"choices":[{"delta":{"content":"hi"},"finish_reason":null}]}"""))
    }

    @Test
    fun ignoresUsageOnlyChunks() {
        val payload = """{"choices":[],"usage":{"total_tokens":12}}"""
        assertEquals(null, VeerOpenAiStreamChunkParser.textDelta(payload))
        assertFalse(VeerOpenAiStreamChunkParser.isFinished(payload))
    }
}
