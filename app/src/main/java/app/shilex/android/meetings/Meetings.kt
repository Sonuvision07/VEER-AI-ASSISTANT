package app.shilex.android.meetings

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class MeetingNote(val id: Long, val date: LocalDate, val title: String, val summary: String, val actions: List<String>)

/** Storing and formatting meeting notes. Pure, so it is unit-tested. */
object Meetings {
    const val MAX_NOTES = 50

    fun encode(notes: List<MeetingNote>): String = JSONArray().also { array ->
        notes.forEach {
            array.put(
                JSONObject().put("id", it.id).put("date", it.date.toString()).put("title", it.title)
                    .put("summary", it.summary).put("actions", JSONArray(it.actions)),
            )
        }
    }.toString()

    /** Notes from [json]; anything unreadable is skipped, never thrown. */
    fun decode(json: String?): List<MeetingNote> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
                val actions = o.optJSONArray("actions")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
                MeetingNote(o.optLong("id"), date, o.optString("title"), o.optString("summary"), actions)
            }
        } catch (e: org.json.JSONException) {
            emptyList()
        }
    }

    /** [note] added to [notes], newest first, oldest dropped beyond [MAX_NOTES]. */
    fun add(notes: List<MeetingNote>, note: MeetingNote): List<MeetingNote> = (listOf(note) + notes).take(MAX_NOTES)

    /** Notes whose title or text contain every word of [query]; all notes when it is blank. */
    fun find(notes: List<MeetingNote>, query: String): List<MeetingNote> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return notes
        return notes.filter { n ->
            val text = (n.title + " " + n.summary + " " + n.actions.joinToString(" ")).lowercase()
            words.all { it in text }
        }
    }

    fun format(note: MeetingNote): String = buildString {
        append("${note.title.ifBlank { "Meeting" }} (${note.date})\n")
        if (note.summary.isNotBlank()) append(note.summary.trim()).append('\n')
        if (note.actions.isNotEmpty()) {
            append("To do:\n")
            note.actions.forEach { append("• $it\n") }
        }
    }.trimEnd()
}
