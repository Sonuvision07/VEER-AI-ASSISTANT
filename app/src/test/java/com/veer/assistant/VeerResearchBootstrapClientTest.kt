package com.veer.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class VeerResearchBootstrapClientTest {
    @Test
    fun acceptsKnownPacksAndNonNegativeCursors() {
        listOf("foundation", "india", "technology", "career", "life_skills").forEach {
            validateBootstrapRequest(it, 0)
        }
        validateBootstrapRequest("india", 12)
    }

    @Test
    fun rejectsUnknownPackAndNegativeCursor() {
        assertThrows(IllegalArgumentException::class.java) {
            validateBootstrapRequest("unknown", 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateBootstrapRequest("india", -1)
        }
    }

    @Test
    fun acceptsSuccessfulSingleTopicProgress() {
        val response = response(start = 2, next = 3, total = 4, ok = true, done = false)
        assertEquals(response, validateBootstrapResponse(response, 2))
    }

    @Test
    fun acceptsTopicFailureWithoutTreatingItAsProgressSuccess() {
        val response = response(start = 2, next = 3, total = 4, ok = false, done = false)
        assertEquals(0, validateBootstrapResponse(response, 2).optInt("succeeded"))
        assertEquals(1, response.optInt("failed"))
    }

    @Test
    fun acceptsFinalTopicAndCompletionFlag() {
        val response = response(start = 3, next = 4, total = 4, ok = true, done = true)
        validateBootstrapResponse(response, 3)
    }

    @Test
    fun rejectsWrongCursorCountsAndMalformedResults() {
        assertThrows(IOException::class.java) {
            validateBootstrapResponse(response(start = 1, next = 2, total = 4, ok = true, done = false), 0)
        }
        val wrongCounts = response(start = 0, next = 1, total = 4, ok = true, done = false)
            .put("failed", 1)
        assertThrows(IOException::class.java) { validateBootstrapResponse(wrongCounts, 0) }

        val emptyResults = response(start = 0, next = 1, total = 4, ok = true, done = false)
            .put("results", JSONArray())
        assertThrows(IOException::class.java) { validateBootstrapResponse(emptyResults, 0) }
    }

    private fun response(start: Int, next: Int, total: Int, ok: Boolean, done: Boolean): JSONObject {
        val item = JSONObject().put("topic", "Sample topic").put("ok", ok)
        if (!ok) item.put("error", "Temporary research failure")
        return JSONObject()
            .put("ok", true)
            .put("start_index", start)
            .put("next_index", next)
            .put("total_topics", total)
            .put("processed", 1)
            .put("succeeded", if (ok) 1 else 0)
            .put("failed", if (ok) 0 else 1)
            .put("done", done)
            .put("results", JSONArray().put(item))
    }
}
