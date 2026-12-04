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
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/** Posts the next queued item to the user's group every day, and copies posts from chosen source chats. */
class TelegramDaily(private val context: Context) {
    private val store = TelegramStore(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    fun configure(on: Boolean, hour: Int = store.hour) {
        store.on = on
        store.hour = hour
        if (on) schedule() else alarms.cancel(pending())
    }

    fun schedule() {
        if (!store.on) return
        val at = Briefing.nextRun(LocalDateTime.now(), store.hour, 0)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
    }

    private fun bot(): TelegramBot {
        val token = store.token ?: throw TelegramException("No bot token yet")
        return TelegramBot(token)
    }

    private fun target(): Long = store.target.takeIf { it != 0L } ?: throw TelegramException("No group chosen yet")

    /** Looks for groups the bot has been added to. Leaves the updates waiting so the relay still sees them. */
    fun findChats(): List<Chat> {
        val found = TelegramRules.chats(bot().updates(null))
        store.chats = (store.chats + found).distinctBy { it.id }
        return store.chats
    }

    /** Posts the first queued item now. Returns a short result line. */
    fun postNext(): String {
        val queue = store.queue
        val next = queue.firstOrNull() ?: return "Nothing is waiting in the queue."
        val bot = bot()
        val chat = target()
        if (next.video != null) bot.sendVideo(chat, next.text, Uri.parse(next.video), context.contentResolver) else bot.sendMessage(chat, next.text)
        store.queue = queue.drop(1)
        return "Posted to ${store.nameOf(chat)}. ${queue.size - 1} left in the queue."
    }

    fun postText(text: String) {
        bot().sendMessage(target(), text)
    }

    /** Copies new posts from the source chats into the user's group. Returns how many were copied. */
    fun relay(): Int {
        val sources = store.sources
        if (sources.isEmpty()) return 0
        val bot = bot()
        val chat = target()
        val updates = bot.updates(store.offset)
        var copied = 0
        TelegramRules.toRelay(updates, sources - chat).forEach { (from, id) ->
            runCatching { bot.copyMessage(chat, from, id) }.onSuccess { copied++ }
        }
        TelegramRules.lastUpdateId(updates)?.let { store.offset = it + 1 }
        return copied
    }

    internal fun fire() {
        schedule() // tomorrow's, before anything can fail
        if (!store.on) return
        store.last = try {
            val copied = relay()
            val posted = postNext()
            (if (copied > 0) "Copied $copied post(s). " else "") + posted
        } catch (e: TelegramException) {
            Diag.w("telegram: ${Diag.clean(e.message)}")
            "Failed: ${e.message}"
        } catch (e: Exception) {
            Diag.w("telegram: ${Diag.clean(e.message)}")
            "Failed: ${e.javaClass.simpleName}"
        }
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, 7600, Intent(context, TelegramReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    class TelegramReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            thread {
                try {
                    TelegramDaily(context.applicationContext).fire()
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
