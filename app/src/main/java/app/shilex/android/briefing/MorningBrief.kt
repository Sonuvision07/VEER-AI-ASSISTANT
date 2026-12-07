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
import app.shilex.android.agent.MState
import app.shilex.android.agent.MissionRunner
import app.shilex.android.calendar.PhoneCalendar
import app.shilex.android.data.KeyVault
import app.shilex.android.data.Settings
import app.shilex.android.telegram.GeminiText
import app.shilex.android.tools.Weather
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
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

    /** Read it aloud by itself when the alarm fires (not on silent or vibrate). */
    var autoSpeak: Boolean
        get() = prefs.getBoolean("auto_speak", false)
        set(v) = prefs.edit().putBoolean("auto_speak", v).apply()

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
        val weather = weatherLine()
        val missions = MissionRunner(context).all()
        val missionLine = Briefing.missionLine(
            missions.filter { it.state == MState.Done && it.id !in announced() }.map { it.goal },
            missions.count { it.active },
        )
        val extras = listOf(weather, money, followUp, missionLine).filter { it.isNotEmpty() }.joinToString("\n")
        return Briefing.build(now, events, Reminders(context).all(), lists, extras)
    }

    private fun weatherLine(): String {
        val city = Settings(context).homeCity
        if (city.isEmpty()) return ""
        return runCatching { Weather.fetch(OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build(), city) }
            .getOrNull()?.let { "Weather: $it" }.orEmpty()
    }

    private fun announced(): Set<String> = prefs.getStringSet("announced", emptySet()).orEmpty()

    /** The facts said like a friend would (Gemini, own key); the plain facts when that isn't possible. */
    fun spoken(): String {
        val facts = text()
        val gemini = GeminiText(KeyVault(context))
        val said = if (gemini.available) {
            runCatching { Briefing.plain(gemini.ask(Briefing.spokenPrompt(facts, Branding.ASSISTANT_NAME))) }.getOrNull()
        } else {
            null
        }
        return (said?.takeIf { it.length > 20 } ?: Briefing.plain(facts)).also { prefs.edit().putString("last_spoken", it).apply() }
    }

    fun lastSpoken(): String = prefs.getString("last_spoken", "").orEmpty()

    private fun markAnnounced() {
        val done = MissionRunner(context).all().filter { it.state == MState.Done }.map { it.id }.toSet()
        prefs.edit().putStringSet("announced", done).apply()
    }

    internal fun fire() {
        schedule() // tomorrow's, before anything can fail
        if (!enabled) return
        val text = try {
            spoken().also { markAnnounced() }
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
            .addAction(0, "Sunao", PendingIntent.getActivity(
                context, 1, Intent(context, MainActivity::class.java).putExtra(EXTRA_SPEAK, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }.onFailure { Diag.w("briefing: notification blocked") }
        val ringerNormal = context.getSystemService(android.media.AudioManager::class.java).ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL
        if (Briefing.shouldSpeak(autoSpeak, ringerNormal)) runCatching { BriefSpeaker.speakBest(context, text) }
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, BriefReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val EXTRA_SPEAK = "speak_brief"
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
