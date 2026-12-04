package app.shilex.android.briefing

import app.shilex.android.calendar.CalEvent
import app.shilex.android.reminders.Reminder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The morning summary: what is on today, reminders and the to-do list. Pure, so it is unit-tested. */
object Briefing {
    private val TIME = DateTimeFormatter.ofPattern("h:mm a")
    private const val MAX_EVENTS = 8
    private const val MAX_TODO = 5
    private const val MAX_TEXT = 60

    fun greeting(now: LocalDateTime): String = when (now.hour) {
        in 4..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Hello"
    }

    /** The next time [hour]:[minute] happens after [now] (today if still ahead, else tomorrow). */
    fun nextRun(now: LocalDateTime, hour: Int, minute: Int): LocalDateTime {
        val today = now.toLocalDate().atTime(hour, minute)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun build(
        now: LocalDateTime,
        events: List<CalEvent>,
        reminders: List<Reminder>,
        lists: Map<String, List<String>>,
        money: String = "",
    ): String = buildString {
        val day: LocalDate = now.toLocalDate()
        append(greeting(now)).append(".\n")

        val todays = events.filter { it.start.toLocalDate() == day || (it.allDay && !it.start.toLocalDate().isAfter(day)) }
            .filter { it.allDay || it.end.isAfter(now) }
            .sortedWith(compareBy({ !it.allDay }, { it.start }))
        if (todays.isEmpty()) {
            append("Calendar: nothing more today.\n")
        } else {
            append("Calendar today:\n")
            todays.take(MAX_EVENTS).forEach { e ->
                append("- ").append(if (e.allDay) "all day" else e.start.format(TIME)).append(' ')
                append(short(e.title.ifBlank { "(no title)" }))
                if (e.location.isNotBlank()) append(" @ ").append(short(e.location))
                append('\n')
            }
            if (todays.size > MAX_EVENTS) append("- …and ${todays.size - MAX_EVENTS} more\n")
        }

        val due = reminders.filter { it.at.toLocalDate() == day && it.at.isAfter(now) }.sortedBy { it.at }
        if (due.isNotEmpty()) {
            append("Reminders today:\n")
            due.take(MAX_EVENTS).forEach { append("- ").append(it.at.format(TIME)).append(' ').append(short(it.text)).append('\n') }
        }

        val todo = lists.entries.firstOrNull { it.key == "to-do" || it.key == "todo" || it.key == "to do" }?.value.orEmpty()
        if (todo.isNotEmpty()) {
            append("To-do (").append(todo.size).append("):\n")
            todo.take(MAX_TODO).forEach { append("- ").append(short(it)).append('\n') }
            if (todo.size > MAX_TODO) append("- …and ${todo.size - MAX_TODO} more\n")
        }
        if (money.isNotBlank()) append(money).append('\n')
    }.trimEnd()

    private fun short(text: String): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= MAX_TEXT) flat else flat.take(MAX_TEXT - 1) + "…"
    }
}
