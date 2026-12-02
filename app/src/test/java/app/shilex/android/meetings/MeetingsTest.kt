package app.shilex.android.meetings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MeetingsTest {
    private val day = LocalDate.of(2026, 12, 2)
    private fun note(id: Long, title: String, summary: String = "", vararg actions: String) =
        MeetingNote(id, day, title, summary, actions.toList())

    @Test
    fun roundTrips() {
        val notes = listOf(note(2, "Budget", "Cut ads", "Send sheet", "Call Ravi"), note(1, "Sync"))
        assertEquals(notes, Meetings.decode(Meetings.encode(notes)))
    }

    @Test
    fun badStorageIsEmptyNotACrash() {
        assertEquals(emptyList<MeetingNote>(), Meetings.decode(null))
        assertEquals(emptyList<MeetingNote>(), Meetings.decode("{not json"))
        assertEquals(1, Meetings.decode("""[{"id":1,"date":"2026-12-02","title":"A"},{"id":2,"date":"bad"}]""").size)
    }

    @Test
    fun newestFirstAndCapped() {
        var notes = emptyList<MeetingNote>()
        for (i in 1..60) notes = Meetings.add(notes, note(i.toLong(), "m$i"))
        assertEquals(Meetings.MAX_NOTES, notes.size)
        assertEquals("m60", notes.first().title)
    }

    @Test
    fun findNeedsEveryWordAndIsCaseBlind() {
        val notes = listOf(note(2, "Budget review", "cut ads", "send sheet"), note(1, "Sync", "hiring"))
        assertEquals(listOf(2L), Meetings.find(notes, "BUDGET sheet").map { it.id })
        assertEquals(listOf(1L), Meetings.find(notes, "hiring").map { it.id })
        assertEquals(2, Meetings.find(notes, "  ").size)
        assertEquals(0, Meetings.find(notes, "budget hiring").size)
    }

    @Test
    fun formatShowsTitleSummaryAndTodos() {
        val text = Meetings.format(note(1, "Budget", "Cut ads", "Send sheet"))
        assertTrue(text.startsWith("Budget (2026-12-02)\nCut ads\nTo do:\n• Send sheet"))
        assertTrue(Meetings.format(note(1, "")).startsWith("Meeting (2026-12-02)"))
    }
}
