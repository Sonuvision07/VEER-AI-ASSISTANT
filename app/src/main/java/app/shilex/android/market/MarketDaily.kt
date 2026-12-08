package app.shilex.android.market

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.shilex.android.Branding
import app.shilex.android.Diag
import app.shilex.android.MainActivity
import app.shilex.android.R
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Fetching quotes and the optional weekday-morning report as a notification. */
class MarketDaily(private val context: Context) {
    private val prefs = context.getSharedPreferences("market", Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    val enabled: Boolean get() = prefs.getBoolean("on", false)
    val hour: Int get() = prefs.getInt("hour", 8)
    val minute: Int get() = prefs.getInt("minute", 30)
    val watch: List<String> get() = prefs.getString("watch", null)?.split(',')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: Markets.DEFAULT_WATCH

    fun configure(on: Boolean, hour: Int?, minute: Int?, symbols: List<String>) {
        prefs.edit().putBoolean("on", on)
            .apply { if (hour != null && minute != null) putInt("hour", hour).putInt("minute", minute) }
            .apply { if (symbols.isNotEmpty()) putString("watch", symbols.joinToString(",")) }
            .apply()
        if (on) schedule() else alarms.cancel(pending())
    }

    fun schedule() {
        if (!enabled) return
        val millis = Markets.nextRun(LocalDateTime.now(), hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pending())
    }

    /** Quotes for [list], and the names that could not be fetched. Blocking. */
    fun fetchQuotes(list: List<String>, client: OkHttpClient = CLIENT): Pair<List<Quote>, List<String>> {
        val quotes = mutableListOf<Quote>()
        val missing = mutableListOf<String>()
        list.forEach { symbol ->
            // Two Yahoo hosts: if one is blocked or busy the other usually answers.
            val quote = listOf("query1", "query2").firstNotNullOfOrNull { host ->
                try {
                    val request = Request.Builder()
                        .url("https://$host.finance.yahoo.com/v8/finance/chart/${java.net.URLEncoder.encode(symbol, "UTF-8")}?range=5d&interval=1d")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                        .build()
                    client.newCall(request).execute().use { r -> if (r.isSuccessful) Markets.parseQuote(r.body?.string().orEmpty()) else null }
                } catch (e: IOException) {
                    null
                } catch (e: org.json.JSONException) {
                    null
                }
            }
            if (quote != null) quotes += quote else missing += Markets.nameOf(symbol, "")
        }
        return quotes to missing
    }

    /** Fetches [symbols] one by one; blocking, so call it off the main thread. */
    fun build(symbols: List<String>, client: OkHttpClient = CLIENT): String {
        fun fetch(list: List<String>) = fetchQuotes(list, client)
        val (mine, missingMine) = fetch(symbols)
        val (global, missingGlobal) = fetch(Markets.GLOBAL_CUES.filter { it !in symbols })
        return Markets.report(java.time.LocalDate.now(), mine, global, missingMine + missingGlobal)
    }

    internal fun fire() {
        schedule() // the next morning, before anything can fail
        if (!enabled) return
        val text = try {
            build(watch)
        } catch (e: Exception) {
            Diag.w("market: report failed (${Diag.clean(e.message)})")
            "Couldn't get the market data this morning. Ask ${Branding.ASSISTANT_NAME} for the report later."
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Market report", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${Branding.ASSISTANT_NAME} market report")
            .setContentText(text.lineSequence().firstOrNull { it.startsWith("•") } ?: "Tap to open")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }.onFailure { Diag.w("market: notification blocked") }
        Diag.i("market: report sent")
    }

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, NOTIFICATION_ID, Intent(context, MarketReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "market"
        private const val NOTIFICATION_ID = 7301
        val CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    }

    class MarketReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val result = goAsync()
            thread {
                try {
                    MarketDaily(context.applicationContext).fire()
                } finally {
                    result.finish()
                }
            }
        }
    }

    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) MarketDaily(context.applicationContext).schedule()
        }
    }
}
