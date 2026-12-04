package app.shilex.android.briefing

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.shilex.android.Branding
import app.shilex.android.Diag
import app.shilex.android.MainActivity
import app.shilex.android.R
import app.shilex.android.calendar.PhoneCalendar
import app.shilex.android.lists.Lists
import app.shilex.android.reminders.Reminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/** Gathers today's briefing from this phone, and optionally posts it as a notification every morning. */
class MorningBrief(private val context: Context) {
    private val prefs = context.getSharedPreferences("briefing", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    val enabled: Boolean get() = prefs.getBoolean("on", false)
    val hour: Int get() = prefs.getInt("hour", 8)

    fun configure(on: Boolean, hour: Int = this.hour) {
        prefs.edit().putBoolean("on", on).putInt("hour", hour).apply()
        if (on) schedule() else alarms.cancel(pending())
    }

    fun schedule() {
        if (!enabled) return
        val at = Briefing.nextRun(LocalDateTime.now(), hour, 0)
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
    }

    /** Reads calendar (if allowed), reminders and the to-do list. Blocking; call off the main thread. */
    fun text(): String {
        val now = LocalDateTime.now()
        val events = if (ContextCompat.checkSelfPermission(context, PhoneCalendar.PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            runCatching { PhoneCalendar(context).events(LocalDate.now(), 1) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val lists = Lists.decode(context.getSharedPreferences("lists", Context.MODE_PRIVATE).getString("all", null))
        val store = app.shilex.android.money.MoneyStore(context)
        val money = app.shilex.android.money.Ledger.briefingLine(store.entries, LocalDate.now())
        val stale = app.shilex.android.money.Clients.stale(store.clients, LocalDate.now()).take(3)
        val followUp = if (stale.isEmpty()) "" else "Follow up: " + stale.joinToString { it.name } + "."
        return Briefing.build(now, events, Reminders(context).all(), lists, listOf(money, followUp).filter { it.isNotEmpty() }.joinToString("\n"))
    }

    internal fun fire() {
        schedule() // tomorrow's, before anything can fail
        if (!enabled) return
        val text = try {
            text()
        } catch (e: Exception) {
            Diag.w("briefing: failed (${Diag.clean(e.message)})")
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Morning briefing", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${Branding.ASSISTANT_NAME} briefing")
            .setContentText(text.lineSequence().drop(1).firstOrNull() ?: "Tap to open")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }.onFailure { Diag.w("briefing: notification blocked") }
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, BriefReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "briefing"
        private const val NOTIFICATION_ID = 7500
    }

    class BriefReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            thread {
                try {
                    MorningBrief(context.applicationContext).fire()
                } finally {
                    result.finish()
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) MorningBrief(context.applicationContext).schedule()
        }
    }
}
