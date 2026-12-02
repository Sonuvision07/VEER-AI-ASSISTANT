package app.shilex.android.memory

import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryDeleteRulesTest {
    @Test
    fun deletingByIdRemovesOnlyTheExactMemory() {
        val first = Note("Work shift is 8 to 8", 10L, "work")
        val second = Note("Gym schedule", 20L, "preference")
        assertEquals(listOf(second), MemoryRules.withoutId(10L, listOf(first, second)))
        assertEquals(listOf(first, second), MemoryRules.withoutId(999L, listOf(first, second)))
    }
}
