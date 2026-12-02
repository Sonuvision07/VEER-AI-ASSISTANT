package app.shilex.android.tools

import app.shilex.android.market.MarketDaily
import app.shilex.android.market.Markets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object MarketTools {
    fun all(): List<PhoneTool> = listOf(MarketReport, MarketDailySet)

    private object MarketReport : PhoneTool {
        override val name = "market_report"

        override fun declaration() = Schema.function(
            name,
            "Gets the latest closing numbers for Indian indices and shares (and global cues: S&P 500, Nasdaq, Brent, dollar) " +
                "from Yahoo Finance. Without symbols it uses the user's saved list (default Nifty, Sensex, Bank Nifty). " +
                "Read the numbers out in a few short lines; say they can be delayed and are not investment advice.",
            Schema.string("symbols", "Optional, comma separated names the user said: \"nifty, reliance, tcs\"."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val daily = MarketDaily(host.context)
            val asked = Markets.resolveAll(args.text("symbols"))
            val text = withContext(Dispatchers.IO) { daily.build(asked.ifEmpty { daily.watch }, host.http) }
            return Results.done(text)
        }
    }

    private object MarketDailySet : PhoneTool {
        override val name = "market_daily_set"

        override fun declaration() = Schema.function(
            name,
            "Turns the weekday-morning market report notification on or off, and sets its time and list. " +
                "Example: \"roz subah 8:30 par Nifty aur Reliance ki report\".",
            Schema.boolean("on", "true to turn it on, false to turn it off."),
            Schema.integer("hour", "Hour 0-23, when turning it on (default 8)."),
            Schema.integer("minute", "Minute 0-59 (default 30)."),
            Schema.string("symbols", "Optional comma separated names for the list."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val daily = MarketDaily(host.context)
            val on = if (args.has("on")) args.optBoolean("on") else true
            val hour = if (args.has("hour")) args.optInt("hour", 8) else null
            val minute = if (args.has("minute")) args.optInt("minute", 30) else if (hour != null) 0 else null
            if ((hour != null && hour !in 0..23) || (minute != null && minute !in 0..59)) {
                return Results.failed("bad_time", "That time isn't valid. Ask for a time like 8:30.")
            }
            daily.configure(on, hour, minute, Markets.resolveAll(args.text("symbols")))
            return Results.done(
                if (on) {
                    "The market report comes every weekday at %d:%02d as a notification, for: %s. Android needs notifications allowed for it."
                        .format(daily.hour, daily.minute, daily.watch.joinToString { Markets.nameOf(it, "") })
                } else {
                    "The morning market report is off."
                },
            )
        }
    }
}
