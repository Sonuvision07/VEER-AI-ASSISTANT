package app.shilex.android.tools

import app.shilex.android.telegram.QueuedPost
import app.shilex.android.telegram.TelegramDaily
import app.shilex.android.telegram.TelegramException
import app.shilex.android.telegram.TelegramRules
import app.shilex.android.telegram.TelegramStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The user's own Telegram bot: queue posts, post now, copy from source groups, and check how it stands. */
object TelegramTools {
    fun all(): List<PhoneTool> = listOf(TelegramStatus, TelegramQueueAdd, TelegramPost, TelegramRelay, TelegramWrite)

    private fun notReady(store: TelegramStore): JSONObject? = when {
        store.token == null -> Results.failed("no_token", "Telegram isn't set up. Tell the user to add the bot token in Settings → Telegram.")
        store.targets.isEmpty() -> Results.failed("no_group", "No group is chosen. Tell the user to pick one in Settings → Telegram.")
        else -> null
    }

    private object TelegramStatus : PhoneTool {
        override val name = "telegram_status"

        override fun declaration() = Schema.function(name, "How the user's Telegram posting stands: group, daily time, how many posts are queued, the last result.")

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val s = TelegramStore(host.context)
            val setup = when {
                s.token == null -> "No bot token yet."
                s.targets.isEmpty() -> "No group chosen yet."
                else -> "Posting to: ${s.targets.joinToString { s.nameOf(it) }}."
            }
            return Results.done(
                "$setup Daily posting ${if (s.on) "on at %d:00".format(s.hour) else "off"}. ${s.queue.size} post(s) queued. " +
                    "Copying from ${s.sources.size} source chat(s). Last: ${s.last.ifBlank { "nothing yet" }}",
            )
        }
    }

    private object TelegramQueueAdd : PhoneTool {
        override val name = "telegram_queue_add"

        override fun declaration() = Schema.function(
            name,
            "Adds a text post to the queue; one queued post goes to the user's Telegram group each day at the set time. " +
                "Videos are added by the user in Settings → Telegram.",
            Schema.string("text", "The post, in the user's words or a draft they approved.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = TelegramStore(host.context)
            val text = args.text("text").take(TelegramRules.MAX_TEXT)
            val next = TelegramRules.push(store.queue, QueuedPost(text))
                ?: return Results.failed("queue_full", "The queue is full or the text is empty.")
            store.queue = next
            return Results.done("Queued. ${next.size} post(s) waiting.")
        }
    }

    /** Posting is public, so the phone asks the user first when anything outside text is in play (see TurnTrust). */
    private object TelegramPost : PhoneTool {
        override val name = "telegram_post"

        override fun declaration() = Schema.function(
            name,
            "Posts a text message to all of the user's chosen Telegram groups right now. Read the text back and wait for a yes first.",
            Schema.string("text", "Exactly what to post.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = TelegramStore(host.context)
            notReady(store)?.let { return it }
            val text = args.text("text").ifEmpty { return Results.failed("no_text", "Ask what to post.") }
            return try {
                val n = withContext(Dispatchers.IO) { TelegramDaily(host.context).postText(text) }
                Results.done("Posted to $n group(s).")
            } catch (e: TelegramException) {
                Results.failed("telegram", e.message.orEmpty())
            }
        }
    }

    private object TelegramRelay : PhoneTool {
        override val name = "telegram_relay"

        override fun declaration() = Schema.function(name, "Copies new posts from the source chats the user chose into their own Telegram group, now.")

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = TelegramStore(host.context)
            notReady(store)?.let { return it }
            if (store.sources.isEmpty()) return Results.failed("no_sources", "No source chat is chosen. Tell the user to pick one in Settings → Telegram.")
            return try {
                val note = withContext(Dispatchers.IO) { TelegramDaily(host.context).process() }
                Results.done(if (note.isEmpty()) "Nothing new to copy." else "Done: $note.")
            } catch (e: TelegramException) {
                Results.failed("telegram", e.message.orEmpty())
            }
        }
    }

    private object TelegramWrite : PhoneTool {
        override val name = "telegram_write_posts"

        override fun declaration() = Schema.function(
            name,
            "Has Gemini write new posts for the user's Telegram groups (about the topic set in Settings) and puts them in the queue. They are not posted until their turn.",
            Schema.integer("count", "How many posts, 1 to 10; default 5."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val store = TelegramStore(host.context)
            if (store.topic.isEmpty()) return Results.failed("no_topic", "No topic is set. Ask the user what the groups are about, and tell them to type it in Settings → Telegram.")
            val count = (if (args.has("count")) args.optInt("count", 5) else 5).coerceIn(1, 10)
            return try {
                val n = withContext(Dispatchers.IO) { TelegramDaily(host.context).writePosts(count) }
                Results.done("Wrote $n post(s) and queued them. ${store.queue.size} waiting.")
            } catch (e: TelegramException) {
                Results.failed("telegram", e.message.orEmpty())
            }
        }
    }
}
