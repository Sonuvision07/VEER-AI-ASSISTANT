package app.shilex.android.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileFactsTest {
    @Test
    fun addsTrimmedAndDedupes() {
        val a = ProfileFacts.add(emptyList(), "  Name:   Sonu ")!!
        assertEquals(listOf("Name: Sonu"), a)
        assertEquals(a, ProfileFacts.add(a, "name: sonu"))
        assertEquals(listOf("Name: Sonu", "Sister: Riya"), ProfileFacts.add(a, "Sister: Riya"))
    }

    @Test
    fun refusesEmptyAndSecrets() {
        assertNull(ProfileFacts.add(emptyList(), "   "))
        assertNull(ProfileFacts.add(emptyList(), "my pin is 4821"))
    }

    @Test
    fun capsLengthAndCount() {
        assertEquals(ProfileFacts.MAX_FACT, ProfileFacts.add(emptyList(), "a".repeat(500))!![0].length)
        var f = emptyList<String>()
        for (i in 1..60) f = ProfileFacts.add(f, "fact number $i")!!
        assertEquals(ProfileFacts.MAX_FACTS, f.size)
        assertEquals("fact number 60", f.last())
    }

    @Test
    fun removesByWordsOrAll() {
        val f = listOf("Name: Sonu", "Sister: Riya", "Likes chai")
        assertEquals(listOf("Name: Sonu", "Likes chai") to 1, ProfileFacts.remove(f, "riya"))
        assertEquals(f to 0, ProfileFacts.remove(f, "nothing"))
        assertEquals(f to 0, ProfileFacts.remove(f, "  "))
        assertEquals(emptyList<String>() to 3, ProfileFacts.remove(f, "ALL"))
    }

    @Test
    fun roundTripsAndBadStorage() {
        val f = listOf("Name: Sonu", "Likes chai")
        assertEquals(f, ProfileFacts.decode(ProfileFacts.encode(f)))
        assertEquals(emptyList<String>(), ProfileFacts.decode("{bad"))
        assertEquals(emptyList<String>(), ProfileFacts.decode(null))
        assertEquals("- Name: Sonu\n- Likes chai", ProfileFacts.block(f))
    }
}
