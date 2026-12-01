package com.veer.assistant

import org.junit.Assert.*
import org.junit.Test

class AgentMemoryIndexTest {
    @Test fun storesAndSearchesExplicitFactsCaseInsensitively() {
        var now = 100L
        val memory = AgentMemoryIndex(clockMillis = { now })
        memory.upsert("work", "User works as an electrician", "profile")
        now = 200L
        memory.upsert("goal", "Wants to build a personal AI assistant", "project")

        assertEquals("goal", memory.search("PERSONAL assistant").first().id)
        assertEquals("work", memory.search("electrician").first().id)
    }

    @Test fun updatingEntryPreservesCreationTimeAndMovesItToRecentPosition() {
        var now = 10L
        val memory = AgentMemoryIndex(maxEntries = 2, clockMillis = { now })
        memory.upsert("a", "first fact")
        now = 20L
        memory.upsert("b", "second fact")
        now = 30L
        val updated = memory.upsert("a", "updated first fact")!!

        assertEquals(10L, updated.createdAtMillis)
        assertEquals(30L, updated.updatedAtMillis)
        assertEquals(listOf("b", "a"), memory.snapshot().map { it.id })
    }

    @Test fun evictsOldestWhenCapacityIsExceeded() {
        val memory = AgentMemoryIndex(maxEntries = 2)
        memory.upsert("one", "first")
        memory.upsert("two", "second")
        memory.upsert("three", "third")

        assertNull(memory.snapshot().find { it.id == "one" })
        assertEquals(listOf("two", "three"), memory.snapshot().map { it.id })
    }

    @Test fun sanitizesAndBoundsValues() {
        val memory = AgentMemoryIndex(maxEntryChars = 12)
        val entry = memory.upsert("id\u0000one", "  hello\nworld\u0000more text  ")!!

        assertEquals("id one", entry.id)
        assertEquals("hello world", entry.text)
        assertFalse(entry.text.contains("\n"))
    }

    @Test fun rejectsBlankEntriesAndSupportsRemovalAndClear() {
        val memory = AgentMemoryIndex()
        assertNull(memory.upsert(" ", "fact"))
        assertNull(memory.upsert("id", " \n "))
        memory.upsert("keep", "a fact")
        assertTrue(memory.remove("keep"))
        assertFalse(memory.remove("keep"))
        memory.upsert("again", "another fact")
        memory.clear()
        assertTrue(memory.snapshot().isEmpty())
    }

    @Test fun searchReturnsNoResultsForEmptyOrUnmatchedQuery() {
        val memory = AgentMemoryIndex()
        memory.upsert("fact", "User likes concise answers")
        assertTrue(memory.search(" ").isEmpty())
        assertTrue(memory.search("mountain").isEmpty())
    }
}
