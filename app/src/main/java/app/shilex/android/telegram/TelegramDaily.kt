package app.shilex.android.telegram

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.shilex.android.Diag
import app.shilex.android.briefing.Briefing
import app.shilex.android.data.KeyVault
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/**
 * Everything the user's bot does on a timer: the daily post to every chosen group, copying from
 * source chats, and (if on) welcoming members, deleting links and answering the FAQ.
 */
class TelegramDaily(private val context: Context) {
    private val store = TelegramStore(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun configure(on: Boolean, hour: Int = store.hour) {
        store.on = on
        store.hour = hour
        if (on) schedule() else alarms.cancel(pending(DAILY))
        schedulePoll()
    }

    private fun arm(millis: Long, intent: PendingIntent) {
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
    }

    fun schedule() {
        schedulePoll()
        if (!store.on) return
        val at = Briefing.nextRun(LocalDateTime.now(), store.hour, 0)
        arm(at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pending(DAILY))
    }

    /** The group manager and the copy-from chats look at new messages every few minutes. */
    fun schedulePoll() {
        if (store.token == null || (!store.manage && store.sources.isEmpty() && !store.ring)) {
            alarms.cancel(pending(POLL))
            return
        }
        // Find my phone needs a quicker look than the group manager.
        if (store.ring) arm(System.currentTimeMillis() + RING_POLL_MS, pending(POLL))
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + POLL_MS, pending(POLL))
    }

    private fun bot(): TelegramBot = TelegramBot(store.token ?: throw TelegramException("No bot token yet"))

    private fun targets(): Set<Long> = store.targets.ifEmpty { throw TelegramException("No group chosen yet") }

    /** Looks for groups the bot has been added to. Leaves the updates waiting so the relay still sees them. */
    fun findChats(): List<Chat> {
        val bot = bot()
        if (store.botName.isEmpty()) store.botName = bot.me()
        store.chats = (store.chats + TelegramRules.chats(bot.updates(null))).distinctBy { it.id }
        return store.chats
    }

    /** Asks Gemini for [count] new posts and puts them in the queue. Returns how many were added. */
    fun writePosts(count: Int): Int {
        val gemini = GeminiText(KeyVault(context))
        val queue = store.queue
        val posts = TelegramRules.splitPosts(gemini.ask(TelegramRules.contentPrompt(store.topic, store.language, count, store.recent + queue.map { it.text })))
            .take(count)
        var next = queue
        posts.forEach { next = TelegramRules.push(next, QueuedPost(it)) ?: next }
        store.queue = next
        return next.size - queue.size
    }

    /** Posts the first queued item to every chosen group. Returns a short result line. */
    fun postNext(): String {
        val queue = store.queue
        val next = queue.firstOrNull() ?: return "Nothing is waiting in the queue."
        val bot = bot()
        val failed = mutableListOf<String>()
        val groups = targets()
        groups.forEach { chat ->
            try {
                if (next.video != null) bot.sendVideo(chat, next.text, Uri.parse(next.video), context.contentResolver) else bot.sendMessage(chat, next.text)
            } catch (e: TelegramException) {
                failed += "${store.nameOf(chat)} (${e.message})"
            }
        }
        if (failed.size == groups.size) throw TelegramException("Not posted anywhere: ${failed.joinToString()}")
        store.queue = queue.drop(1)
        store.recent = store.recent + next.text
        val ok = groups.size - failed.size
        return "Posted to $ok group(s). ${queue.size - 1} left in the queue." + if (failed.isNotEmpty()) " Failed: ${failed.joinToString()}" else ""
    }

    /** Posts text to every chosen group right now. Returns how many got it. */
    fun postText(text: String): Int {
        val bot = bot()
        var sent = 0
        var last = ""
        targets().forEach { chat ->
            try {
                bot.sendMessage(chat, text)
                sent++
            } catch (e: TelegramException) {
                last = e.message.orEmpty()
            }
        }
        if (sent == 0) throw TelegramException(last.ifEmpty { "Not posted" })
        return sent
    }

    /** One look at new messages: copy from sources, and run the group manager. Returns a short result. */
    fun process(): String {
        val sources = store.sources
        if (sources.isEmpty() && !store.manage && !store.ring) return ""
        val bot = bot()
        val groups = store.targets
        val updates = bot.updates(store.offset)
        var copied = 0
        if (groups.isNotEmpty()) {
            TelegramRules.toRelay(updates, sources - groups).forEach { (from, id) ->
                groups.forEach { to -> runCatching { bot.copyMessage(to, from, id) }.onSuccess { copied++ } }
            }
        }
        val notes = mutableListOf<String>()
        if (store.manage && groups.isNotEmpty()) notes += manage(bot, updates, groups)
        if (store.ring) notes += findPhone(bot, updates)
        TelegramRules.lastUpdateId(updates)?.let { store.offset = it + 1 }
        if (copied > 0) notes += "copied $copied"
        return notes.joinToString(", ")
    }

    /** /pair CODE, /ring and /stopring from the owner's private chat. */
    private fun findPhone(bot: TelegramBot, updates: org.json.JSONArray): List<String> {
        val notes = mutableListOf<String>()
        FindRules.commands(updates, store.ringOwner.takeIf { it != 0L }, store.ringCode.ifBlank { null }, System.currentTimeMillis() / 1000).forEach { c ->
            when (c.kind) {
                FindKind.Pair -> {
                    store.ringOwner = c.chat
                    store.ringCode = ""
                    runCatching { bot.sendMessage(c.chat, "Pair ho gaya. Ab /ring bhejo to phone bajega, /stopring se band.") }
                    notes += "paired"
                }
                FindKind.Ring -> {
                    Ringer.ring(context)
                    runCatching { bot.sendMessage(c.chat, "Phone baj raha hai (battery ${Ringer.battery(context)}%). Band karne ke liye /stopring.") }
                    notes += "ringing"
                }
                FindKind.Stop -> {
                    Ringer.stop(context)
                    runCatching { bot.sendMessage(c.chat, "Band kar diya.") }
                }
            }
        }
        return notes
    }

    private fun manage(bot: TelegramBot, updates: org.json.JSONArray, groups: Set<Long>): List<String> {
        var welcomed = 0
        var removed = 0
        var answered = 0
        TelegramRules.newMembers(updates, groups).forEach { m ->
            runCatching { bot.sendMessage(m.chat, TelegramRules.welcome(store.welcome, m.name)) }.onSuccess { welcomed++ }
        }
        val admins = mutableMapOf<Pair<Long, Long>, Boolean>()
        TelegramRules.links(updates, groups).forEach { l ->
            val admin = admins.getOrPut(l.chat to l.sender) { runCatching { bot.isAdmin(l.chat, l.sender) }.getOrDefault(true) }
            if (!admin) runCatching { bot.delete(l.chat, l.message) }.onSuccess { removed++ }
        }
        val gemini = GeminiText(KeyVault(context))
        if (store.faq.isNotBlank() && store.botName.isNotEmpty() && gemini.available) {
            TelegramRules.questions(updates, groups, store.botName).take(MAX_ANSWERS).forEach { q ->
                val answer = runCatching { gemini.ask(TelegramRules.faqPrompt(store.faq, q.text)) }.getOrNull()
                if (answer != null && !answer.contains("NO_ANSWER")) runCatching { bot.reply(q.chat, q.message, answer) }.onSuccess { answered++ }
            }
        }
        return listOfNotNull(
            "welcomed $welcomed".takeIf { welcomed > 0 },
            "removed $removed link(s)".takeIf { removed > 0 },
            "answered $answered".takeIf { answered > 0 },
        )
    }

    private fun guarded(block: () -> String): String = try {
        block()
    } catch (e: TelegramException) {
        Diag.w("telegram: ${Diag.clean(e.message)}")
        "Failed: ${e.message}"
    } catch (e: Exception) {
        Diag.w("telegram: ${Diag.clean(e.message)}")
        "Failed: ${e.javaClass.simpleName}"
    }

    internal fun fireDaily() {
        schedule() // tomorrow's, before anything can fail
        if (!store.on) return
        store.last = guarded {
            val seen = process()
            if (store.auto && store.queue.isEmpty() && GeminiText(KeyVault(context)).available) runCatching { writePosts(WRITE_BATCH) }
            (if (seen.isNotEmpty()) "$seen. " else "") + postNext()
        }
    }

    internal fun firePoll() {
        schedulePoll()
        val seen = guarded { process() }
        if (seen.isNotEmpty()) store.last = seen
    }

    private fun pending(kind: String): PendingIntent = PendingIntent.getBroadcast(
        context, if (kind == DAILY) 7600 else 7601,
        Intent(context, TelegramReceiver::class.java).putExtra("kind", kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val DAILY = "daily"
        private const val POLL = "poll"
        private const val POLL_MS = 10 * 60 * 1000L
        private const val RING_POLL_MS = 3 * 60 * 1000L
        private const val WRITE_BATCH = 7
        private const val MAX_ANSWERS = 5
    }

    class TelegramReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            val kind = intent.getStringExtra("kind")
            thread {
                try {
                    val daily = TelegramDaily(context.applicationContext)
                    if (kind == POLL) daily.firePoll() else daily.fireDaily()
                } finally {
                    result.finish()
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) TelegramDaily(context.applicationContext).schedule()
        }
    }
}
