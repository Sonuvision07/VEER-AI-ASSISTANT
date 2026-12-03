package app.shilex.android.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListsTest {
    @Test
    fun addsWithoutDuplicatesAndTrims() {
        val a = Lists.add(emptyMap(), "Grocery ", listOf(" milk", "Eggs", "MILK", ""))
        assertEquals(mapOf("grocery" to listOf("milk", "Eggs")), a)
        assertEquals(listOf("milk", "Eggs", "bread"), Lists.add(a, "grocery", listOf("bread"))["grocery"])
        assertEquals(setOf("to-do"), Lists.add(emptyMap(), " ", listOf("call")).keys)
    }

    @Test
    fun removesByWordAndDropsEmptyLists() {
        val a = mapOf("grocery" to listOf("milk 2 packets", "eggs", "bread"))
        val (b, n) = Lists.remove(a, "grocery", listOf("MILK", "eggs"))
        assertEquals(2, n)
        assertEquals(listOf("bread"), b["grocery"])
        val (c, m) = Lists.remove(b, "grocery", listOf("bread"))
        assertEquals(1, m)
        assertTrue(c.isEmpty())
        assertEquals(0, Lists.remove(a, "other", listOf("x")).second)
    }

    @Test
    fun roundTripsAndSurvivesBadStorage() {
        val a = mapOf("grocery" to listOf("milk"), "to-do" to listOf("call Ravi"))
        assertEquals(a, Lists.decode(Lists.encode(a)))
        assertEquals(emptyMap<String, List<String>>(), Lists.decode("{bad"))
        assertEquals(emptyMap<String, List<String>>(), Lists.decode(null))
    }

    @Test
    fun capsListsAndItems() {
        var a = emptyMap<String, List<String>>()
        for (i in 1..40) a = Lists.add(a, "l$i", listOf("x"))
        assertEquals(Lists.MAX_LISTS, a.size)
        val big = Lists.add(emptyMap(), "big", (1..300).map { "i$it" })
        assertEquals(Lists.MAX_ITEMS, big["big"]!!.size)
    }

    @Test
    fun clearAndFormat() {
        assertTrue(Lists.clear(mapOf("a" to listOf("x")), "A").isEmpty())
        assertEquals("grocery (2):\n• milk\n• eggs", Lists.format("Grocery", listOf("milk", "eggs")))
        assertEquals("grocery: empty", Lists.format("grocery", emptyList()))
    }
}
