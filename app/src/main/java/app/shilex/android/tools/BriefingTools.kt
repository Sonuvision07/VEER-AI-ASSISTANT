package app.shilex.android.tools

import app.shilex.android.briefing.MorningBrief
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** "Good morning" / "what's my day": calendar, reminders and to-do in one go, and the daily notification. */
object BriefingTools {
    fun all(): List<PhoneTool> = listOf(DayBrief, BriefingDailySet)

    private object DayBrief : PhoneTool {
        override val name = "day_brief"

        override fun declaration() = Schema.function(
            name,
            "Today's summary from this phone: calendar events, reminders and the to-do list. " +
                "Use for \"good morning\", \"aaj ka plan\", \"what's my day\".",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            Results.done(withContext(Dispatchers.IO) { MorningBrief(host.context).text() })
    }

    private object BriefingDailySet : PhoneTool {
        override val name = "briefing_daily_set"

        override fun declaration() = Schema.function(
            name,
            "Turns the every-morning briefing notification on or off, and sets the hour. " +
                "Example: \"roz subah 7 baje mera din bata do\".",
            Schema.boolean("on", "true to turn it on, false to turn it off."),
            Schema.integer("hour", "Hour 0-23 when turning it on (default 8)."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val brief = MorningBrief(host.context)
            val on = if (args.has("on")) args.optBoolean("on") else true
            val hour = if (args.has("hour")) args.optInt("hour", 8) else brief.hour
            if (hour !in 0..23) return Results.failed("bad_time", "That hour isn't valid. Ask for an hour like 7.")
            brief.configure(on, hour)
            return Results.done(
                if (on) "The briefing comes every day at %d:00 as a notification. Android needs notifications allowed for it.".format(hour)
                else "The morning briefing is off.",
            )
        }
    }
}
