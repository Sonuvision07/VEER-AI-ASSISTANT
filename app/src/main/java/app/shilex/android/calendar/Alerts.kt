package app.shilex.android.calendar

import java.time.Duration
import java.time.LocalDateTime

/** Pure logic for the "meeting in 10 minutes" heads-up, so it can be tested without a phone. */
object Alerts {
    const val LEAD_MINUTES = 10L
    const val RESCAN_MINUTES = 30L

    /** Events that deserve a heads-up: timed ones that start after [now]. */
    fun upcoming(events: List<CalEvent>, now: LocalDateTime): List<CalEvent> =
        events.filter { !it.allDay && it.start.isAfter(now) }.sortedBy { it.start }

    /** Events whose heads-up time has arrived and which have not started yet. */
    fun due(events: List<CalEvent>, now: LocalDateTime, alreadyTold: Set<Long>): List<CalEvent> =
        upcoming(events, now).filter {
            it.id !in alreadyTold && !it.start.minusMinutes(LEAD_MINUTES).isAfter(now)
        }

    /** When to wake next: the next heads-up time, but never later than a rescan (new events may appear). */
    fun nextWake(events: List<CalEvent>, now: LocalDateTime, alreadyTold: Set<Long>): LocalDateTime {
        val rescan = now.plusMinutes(RESCAN_MINUTES)
        val next = upcoming(events, now)
            .filter { it.id !in alreadyTold }
            .map { it.start.minusMinutes(LEAD_MINUTES) }
            .firstOrNull { it.isAfter(now) }
        return if (next != null && next.isBefore(rescan)) next else rescan
    }

    fun text(event: CalEvent, now: LocalDateTime): String {
        val minutes = Duration.between(now, event.start).toMinutes().coerceAtLeast(1)
        val time = "%d:%02d".format(event.start.hour, event.start.minute)
        val where = if (event.location.isBlank()) "" else " · ${event.location}"
        return "In $minutes min, at $time$where"
    }
}
