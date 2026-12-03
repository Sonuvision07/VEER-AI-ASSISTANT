package app.shilex.android.calendar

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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.concurrent.thread

/** Notifies [Alerts.LEAD_MINUTES] minutes before a calendar event. One alarm at a time, re-armed after every run. */
class MeetingAlerts(private val context: Context) {
    private val prefs = context.getSharedPreferences("meeting_alerts", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    val enabled: Boolean get() = prefs.getBoolean("on", false)

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean("on", on).apply()
        if (on) schedule() else alarms.cancel(pending())
    }

    private fun canRead() = ContextCompat.checkSelfPermission(context, PhoneCalendar.PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun told(): Set<Long> = prefs.getStringSet("told", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    /** Arms the next wake-up. Safe to call any time (app start, boot, settings). */
    fun schedule() {
        if (!enabled) return
        val now = LocalDateTime.now()
        val events = if (canRead()) runCatching { PhoneCalendar(context).events(LocalDate.now(), 2) }.getOrDefault(emptyList()) else emptyList()
        val at = Alerts.nextWake(events, now, told())
        val millis = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
    }

    internal fun fire() {
        if (!enabled) return
        if (canRead()) {
            val now = LocalDateTime.now()
            val events = runCatching { PhoneCalendar(context).events(LocalDate.now(), 2) }.getOrDefault(emptyList())
            val seen = told()
            val due = Alerts.due(events, now, seen)
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Meeting heads-up", NotificationManager.IMPORTANCE_HIGH))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            due.forEach { event ->
                val notification = NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(event.title.ifBlank { "Meeting" })
                    .setContentText(Alerts.text(event, now))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                runCatching { manager.notify(BASE_ID + (event.id % 1000).toInt(), notification) }
                    .onFailure { Diag.w("alerts: notification blocked") }
            }
            // Remember what was announced; drop ids of events that are over so the set stays small.
            val keep = (seen + due.map { it.id }).filter { id -> events.any { it.id == id && it.start.isAfter(now.minusHours(1)) } }
            prefs.edit().putStringSet("told", keep.map { it.toString() }.toSet()).apply()
            if (due.isNotEmpty()) Diag.i("alerts: told about ${due.size} event(s) (${Branding.ASSISTANT_NAME})")
        }
        schedule()
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, BASE_ID, Intent(context, AlertReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "meeting_alerts"
        private const val BASE_ID = 7400
    }

    class AlertReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            thread {
                try {
                    MeetingAlerts(context.applicationContext).fire()
                } finally {
                    result.finish()
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) MeetingAlerts(context.applicationContext).schedule()
        }
    }
}
