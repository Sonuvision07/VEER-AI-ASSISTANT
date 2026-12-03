package app.shilex.android.briefing

import app.shilex.android.calendar.CalEvent
import app.shilex.android.reminders.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BriefingTest {
    private val now = LocalDateTime.of(2026, 12, 4, 8, 0)
    private fun ev(title: String, h: Int, allDay: Boolean = false, loc: String = "") =
        CalEvent(h.toLong(), title, now.withHour(h).withMinute(0), now.withHour(h).withMinute(0).plusHours(1), allDay, loc)

    @Test fun greetingByHour() {
        assertEquals("Good morning", Briefing.greeting(now))
        assertEquals("Good afternoon", Briefing.greeting(now.withHour(14)))
        assertEquals("Good evening", Briefing.greeting(now.withHour(19)))
        assertEquals("Hello", Briefing.greeting(now.withHour(2)))
    }

    @Test fun nextRunTodayOrTomorrow() {
        assertEquals(now.withHour(9), Briefing.nextRun(now, 9, 0))
        assertEquals(now.plusDays(1), Briefing.nextRun(now, 8, 0))
    }

    @Test fun listsEventsRemindersAndTodo() {
        val text = Briefing.build(
            now,
            listOf(ev("Standup", 10, loc = "Room 2"), ev("Holiday", 0, allDay = true)),
            listOf(Reminder(1, "Call Mom", now.withHour(18))),
            mapOf("to-do" to listOf("Pay bill", "Buy milk")),
        )
        assertTrue(text.startsWith("Good morning."))
        assertTrue(text.contains("- all day Holiday"))
        assertTrue(text.contains("- 10:00 AM Standup @ Room 2"))
        assertTrue(text.contains("- 6:00 PM Call Mom"))
        assertTrue(text.contains("To-do (2):"))
        assertTrue(text.indexOf("Holiday") < text.indexOf("Standup"))
    }

    @Test fun emptyDayIsShort() {
        val text = Briefing.build(now, emptyList(), emptyList(), emptyMap())
        assertTrue(text.contains("nothing more today"))
        assertFalse(text.contains("To-do"))
    }

    @Test fun finishedEventsAndPastRemindersAreLeftOut() {
        val late = now.withHour(15)
        val text = Briefing.build(late, listOf(ev("Early", 9)), listOf(Reminder(1, "Old", now.withHour(10))), emptyMap())
        assertFalse(text.contains("Early"))
        assertFalse(text.contains("Old"))
    }
}
