package app.shilex.android.tools

import android.content.Context
import app.shilex.android.creator.ChannelRules
import app.shilex.android.creator.CreatorRules
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import app.shilex.android.telegram.TelegramException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate

/** Running a story channel: its identity, the series of stories, the check before upload and the upload calendar. */
object ChannelTools {
    fun all(): List<PhoneTool> = listOf(Identity, Series, UploadCheck, Schedule)

    private fun prefs(context: Context) = context.getSharedPreferences("channel_series", Context.MODE_PRIVATE)

    private object Identity : PhoneTool {
        override val name = "channel_identity"

        override fun declaration() = Schema.function(
            name,
            "Ideas for a channel's name, tagline, promise, About text, profile picture, banner and look, for a niche and audience. The user must check each name is free on YouTube.",
            Schema.string("niche", "What the channel is about, e.g. scary true-story style horror.", required = true),
            Schema.string("audience", "Who it is for; default USA, English."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val niche = args.text("niche").trim().ifEmpty { return Results.failed("no_niche", "Ask what the channel is about.") }
            return try {
                Results.done(withContext(Dispatchers.IO) { GeminiText(KeyVault(host.context)).ask(ChannelRules.identityPrompt(niche, args.text("audience")), deep = false) }.take(3500))
            } catch (e: TelegramException) {
                Results.failed("ai_failed", e.message.orEmpty())
            }
        }
    }

    private object Series : PhoneTool {
        override val name = "story_series"

        override fun declaration() = Schema.function(
            name,
            "Keeps the channel's series of stories and where each one is: idea, scripted, video, uploaded. Actions: list, add (title, optional script), script (id, script), " +
                "status (id, status), next (the story to work on now), get (id, returns the script), remove (id). Use it to run a plan like '10 stories'.",
            Schema.string("action", "list, add, script, status, next, get or remove.", required = true),
            Schema.integer("id", "The story number."),
            Schema.string("title", "The story title (add)."),
            Schema.string("script", "The script text (add or script)."),
            Schema.string("status", "idea, scripted, video or uploaded (status)."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val p = prefs(host.context)
            val stories = ChannelRules.decode(p.getString("all", null))
            val id = args.optInt("id", -1)
            fun save(r: Pair<List<ChannelRules.Story>, String>): JSONObject {
                if (r.first !== stories) p.edit().putString("all", ChannelRules.encode(r.first)).apply()
                return Results.done(r.second)
            }
            return when (args.text("action").lowercase()) {
                "list" -> Results.done(ChannelRules.summary(stories))
                "add" -> save(ChannelRules.add(stories, args.text("title"), args.text("script"), System.currentTimeMillis()))
                "script" -> save(ChannelRules.setScript(stories, id, args.text("script")))
                "status" -> save(ChannelRules.setStatus(stories, id, args.text("status")))
                "remove" -> save(ChannelRules.remove(stories, id))
                "next" -> Results.done(ChannelRules.next(stories)?.let { "Next: #${it.id} \"${it.title}\" is at \"${it.status}\"." } ?: "Every story is uploaded, or there are none yet.")
                "get" -> stories.firstOrNull { it.id == id }?.let { Results.done("#${it.id} ${it.title} [${it.status}]\n${it.script.ifEmpty { "(no script yet)" }}") } ?: Results.failed("no_story", "There is no story #$id.")
                else -> Results.failed("bad_action", "Use list, add, script, status, next, get or remove.")
            }
        }
    }

    private object UploadCheck : PhoneTool {
        override val name = "upload_check"

        override fun declaration() = Schema.function(
            name,
            "Checks a video before upload: title and description length, tag limit, script length against the minutes, the hook, how much the script repeats the other stories in the series " +
                "(YouTube demotes repetitive videos), risky topics and the AI-label reminder. Gives must-fix and warnings. Give a story_id to use its saved script and compare it with the others.",
            Schema.string("title", "The video title.", required = true),
            Schema.string("description", "The description."),
            Schema.string("tags", "Tags separated by commas."),
            Schema.string("script", "The script (or give story_id)."),
            Schema.integer("minutes", "Planned length in minutes."),
            Schema.integer("story_id", "A story in the series, for its script."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val stories = ChannelRules.decode(prefs(host.context).getString("all", null))
            val sid = args.optInt("story_id", -1)
            val own = stories.firstOrNull { it.id == sid }
            val script = args.text("script").ifEmpty { own?.script.orEmpty() }
            val others = stories.filter { it.id != sid && it.script.isNotBlank() && it.script != script }.map { it.title to it.script }
            return Results.done(ChannelRules.report(ChannelRules.check(args.text("title"), args.text("description"), args.text("tags"), script, args.optInt("minutes", 0), others)))
        }
    }

    private object Schedule : PhoneTool {
        override val name = "upload_schedule"

        override fun declaration() = Schema.function(
            name,
            "An upload calendar for a US audience, in US Eastern time with the matching Indian time. Evening slots, horror leans to Friday and Saturday. " +
                "The slots are a starting guess; the user's own YouTube Studio 'When your viewers are on YouTube' chart decides after a month.",
            Schema.integer("per_week", "Videos a week, 1 to 7; default 3."),
            Schema.integer("weeks", "How many weeks, 1 to 12; default 4."),
            Schema.integer("hour_et", "Hour in US Eastern, 0 to 23; default 19 (7 pm)."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val slots = ChannelRules.calendar(LocalDate.now().plusDays(1), args.optInt("per_week", 3), args.optInt("weeks", 4), args.optInt("hour_et", 19))
            return Results.done(ChannelRules.calendarText(slots) + "\nPost at the same slots every week; viewers learn when to come. A new video every time matters more than a perfect time.")
        }
    }
}
