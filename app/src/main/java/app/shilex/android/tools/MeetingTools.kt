package app.shilex.android.tools

import app.shilex.android.meetings.MeetingNote
import app.shilex.android.meetings.Meetings
import org.json.JSONObject
import java.time.LocalDate

object MeetingTools {
    fun all(): List<PhoneTool> = listOf(MeetingNotes)

    private object MeetingNotes : PhoneTool {
        override val name = "meeting_notes"

        override fun declaration() = Schema.function(
            name,
            "Keeps the user's meeting notes on the phone. action=save stores a title, a short summary and the to-do items " +
                "(you write the summary and list from what the user dictated; keep their language). action=find returns matching " +
                "or the latest notes (query is optional). To turn to-dos into reminders, call the reminder tool afterwards.",
            Schema.string("action", "save or find.", required = true, choices = listOf("save", "find")),
            Schema.string("title", "Meeting name, for save."),
            Schema.string("summary", "Short summary, for save."),
            Schema.strings("action_items", "To-do items from the meeting, for save."),
            Schema.string("query", "Words to look for, for find."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val prefs = host.context.getSharedPreferences("meetings", android.content.Context.MODE_PRIVATE)
            val notes = Meetings.decode(prefs.getString("notes", null))
            return when (args.text("action")) {
                "save" -> {
                    val summary = args.text("summary")
                    val items = args.optJSONArray("action_items")?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
                    if (summary.isEmpty() && items.isEmpty()) return Results.failed("empty", "Ask what was discussed or decided in the meeting.")
                    val note = MeetingNote(System.currentTimeMillis(), LocalDate.now(), args.text("title"), summary, items)
                    prefs.edit().putString("notes", Meetings.encode(Meetings.add(notes, note))).apply()
                    Results.done("Saved: ${Meetings.format(note)}")
                }
                "find" -> {
                    val found = Meetings.find(notes, args.text("query")).take(3)
                    if (found.isEmpty()) Results.done("No meeting notes found.") else Results.done(found.joinToString("\n\n") { Meetings.format(it) })
                }
                else -> Results.failed("bad_action", "Use action save or find.")
            }
        }
    }
}
