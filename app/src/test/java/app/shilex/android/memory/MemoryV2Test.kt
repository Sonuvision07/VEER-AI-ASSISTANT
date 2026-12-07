package app.shilex.android.memory

import app.shilex.android.assistant.ChatSearch
import app.shilex.android.assistant.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryV2Test {
    @Test fun sameThingReplacesButDifferentThingsStay() {
        assertTrue(MemoryRules.sameThing("car parked on level 2", "car parked on level 3"))
        assertFalse(MemoryRules.sameThing("car parked on level 2", "shoe size is 9"))
        assertEquals(0.0, MemoryRules.similarity("", "abc"), 0.0)
    }

    @Test fun projectNamesAreShortAndPlain() {
        assertEquals("youtube channel", MemoryRules.projectName("  YouTube   Channel!! "))
        assertEquals("", MemoryRules.projectName("???"))
        assertEquals(30, MemoryRules.projectName("a".repeat(80)).length)
    }

    @Test fun onlyWhatTheUserSaidIsKept() {
        val said = listOf("mera naam Sonu hai", "main Jaipur me rehta hoon")
        assertTrue(MemoryRules.supported("naam Sonu", said))
        assertTrue(MemoryRules.supported("Jaipur me rehta hai", said))
        assertFalse(MemoryRules.supported("Sonu ke paas teen kutte hain", said))
        assertFalse(MemoryRules.supported("", said))
    }

    @Test fun aKeyedFactCorrectsTheOldOne() {
        val first = ProfileFacts.add(emptyList(), "City: Delhi")!!
        val second = ProfileFacts.add(first + "Likes: chai", "city: Pune")!!
        assertEquals(listOf("Likes: chai", "city: Pune"), second)
        // Free text without a key is only added, never replaces.
        assertEquals(3, ProfileFacts.add(second, "Works at night")!!.size)
        assertEquals("city", ProfileFacts.key("City: Pune"))
        assertEquals(null, ProfileFacts.key("no colon here"))
    }

    @Test fun oldChatsAreFoundByWords() {
        val lines = listOf(
            Said(true, "mera channel ka naam Veer Tech hai", 1),
            Said(false, "theek hai, yaad rakhunga", 2),
            Said(true, "kal ka mausam kaisa hai", 3),
        )
        assertEquals("mera channel ka naam Veer Tech hai", ChatSearch.find(lines, "channel naam").first().text)
        assertEquals(1, ChatSearch.find(lines, "mausam").size)
        assertEquals(3L, ChatSearch.find(lines, "").first().time)
        assertTrue(ChatSearch.find(lines, "bijli").isEmpty())
    }
}
