package com.veer.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryCommandUtilsTest {
    private val notes = listOf("Gym at 7 AM", "Call Mom", "Save this note")

    @Test fun findsExactMatch() { assertEquals(1, findMemoryIndex(notes, "Call Mom")) }
    @Test fun findsMatchIgnoringCase() { assertEquals(1, findMemoryIndex(notes, "cALL mOM")) }
    @Test fun trimsTargetWhitespace() { assertEquals(0, findMemoryIndex(notes, "  Gym at 7 AM  ")) }
    @Test fun returnsMinusOneForMissingNote() { assertEquals(-1, findMemoryIndex(notes, "Not saved")) }
    @Test fun rejectsBlankTarget() { assertEquals(-1, findMemoryIndex(notes, "   ")) }

    @Test fun parsesHindiExplicitSave() {
        assertEquals(MemoryCommand.Save("I work at JBM"), parseMemoryCommand("Yaad rakhna: I work at JBM"))
    }
    @Test fun parsesEnglishExplicitSave() {
        assertEquals(MemoryCommand.Save("Gym at 7 AM"), parseMemoryCommand("Remember: Gym at 7 AM"))
    }
    @Test fun parsesListCommand() {
        assertEquals(MemoryCommand.ListAll, parseMemoryCommand("Meri memories dikhao"))
    }
    @Test fun parsesDeleteCommand() {
        assertEquals(MemoryCommand.Delete("Call Mom"), parseMemoryCommand("Forget memory: Call Mom"))
    }
    @Test fun parsesSearchCommand() {
        assertEquals(MemoryCommand.Search("gym"), parseMemoryCommand("Search memory: gym"))
    }
    @Test fun searchFindsCaseInsensitivePartialMatches() {
        assertEquals(listOf("Gym at 7 AM"), searchMemories(notes, "gYm"))
    }
    @Test fun searchDoesNotExposeAssistantNameMetadata() {
        assertEquals(emptyList<String>(), searchMemories(listOf("VEER_ASSISTANT_NAME: Friday"), "Friday"))
    }
    @Test fun ordinaryChatIsNotSavedAutomatically() {
        assertNull(parseMemoryCommand("I went to the gym today"))
    }
    @Test fun rejectsEmptyOrOversizedSave() {
        assertNull(parseMemoryCommand("Remember: "))
        assertNull(parseMemoryCommand("Remember: " + "x".repeat(301)))
    }
}
