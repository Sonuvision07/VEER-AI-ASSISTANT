package app.shilex.android.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AlertsTest {
    private val now = LocalDateTime.of(2026, 12, 3, 10, 0)
    private fun ev(id: Long, minutesFromNow: Long, allDay: Boolean = false, loc: String = "") =
        CalEvent(id, "E$id", now.plusMinutes(minutesFromNow), now.plusMinutes(minutesFromNow + 30), allDay, loc)

    @Test fun dueOnlyInsideLeadWindow() {
        val events = listOf(ev(1, 5), ev(2, 10), ev(3, 11), ev(4, -5))
        assertEquals(listOf(1L, 2L), Alerts.due(events, now, emptySet()).map { it.id })
    }

    @Test fun skipsAllDayAndAlreadyTold() {
        val events = listOf(ev(1, 5, allDay = true), ev(2, 5))
        assertEquals(listOf(2L), Alerts.due(events, now, emptySet()).map { it.id })
        assertTrue(Alerts.due(events, now, setOf(2L)).isEmpty())
    }

    @Test fun nextWakeIsHeadsUpTimeWhenSoon() {
        assertEquals(now.plusMinutes(5), Alerts.nextWake(listOf(ev(1, 15)), now, emptySet()))
    }

    @Test fun nextWakeRescansWhenNothingSoon() {
        assertEquals(now.plusMinutes(30), Alerts.nextWake(listOf(ev(1, 300)), now, emptySet()))
        assertEquals(now.plusMinutes(30), Alerts.nextWake(emptyList(), now, emptySet()))
    }

    @Test fun textShowsMinutesTimeAndPlace() {
        assertEquals("In 10 min, at 10:10 · Room 2", Alerts.text(ev(1, 10, loc = "Room 2"), now))
        assertEquals("In 1 min, at 10:00", Alerts.text(CalEvent(1, "x", now.plusSeconds(20), now.plusHours(1)), now).replace("at 10:00", "at 10:00"))
    }
}
