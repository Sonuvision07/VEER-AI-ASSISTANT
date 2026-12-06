package app.shilex.android.telegram

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.BatteryManager
import androidx.core.app.NotificationCompat
import app.shilex.android.Branding
import app.shilex.android.Diag
import app.shilex.android.R
import org.json.JSONArray
import kotlin.random.Random

enum class FindKind { Pair, Ring, Stop }

data class FindCommand(val kind: FindKind, val chat: Long)

/** Pure part of "find my phone": which private-chat messages to the bot count as commands. Unit-tested. */
object FindRules {
    const val MAX_AGE_SECONDS = 300L

    fun newCode(random: Random = Random.Default): String = (100000 + random.nextInt(900000)).toString()

    /**
     * Commands from private chats only. "/pair CODE" works with the one-time [code] and pairs that chat;
     * "/ring" and "/stopring" work only from the paired [owner] chat. Messages older than five minutes
     * are ignored so an old command waiting on Telegram's side can't make the phone ring later.
     */
    fun commands(updates: JSONArray, owner: Long?, code: String?, nowSeconds: Long): List<FindCommand> {
        val out = mutableListOf<FindCommand>()
        for (i in 0 until updates.length()) {
            val message = updates.optJSONObject(i)?.optJSONObject("message") ?: continue
            val chat = message.optJSONObject("chat") ?: continue
            if (chat.optString("type") != "private") continue
            if (message.optJSONObject("from")?.optBoolean("is_bot") == true) continue
            if (nowSeconds - message.optLong("date", 0) > MAX_AGE_SECONDS) continue
            val id = chat.optLong("id")
            val parts = message.optString("text").trim().split(Regex("\\s+"))
            val word = parts.firstOrNull()?.substringBefore('@')?.lowercase().orEmpty()
            when {
                word == "/pair" && code != null && parts.getOrNull(1) == code -> out += FindCommand(FindKind.Pair, id)
                word == "/ring" && owner != null && id == owner -> out += FindCommand(FindKind.Ring, id)
                word == "/stopring" && owner != null && id == owner -> out += FindCommand(FindKind.Stop, id)
            }
        }
        return out
    }
}

/** Makes the phone loud with Android's alarm sound; stops by itself after two minutes. */
object Ringer {
    private const val CHANNEL = "find_phone"
    private const val ID = 7710
    private const val TIMEOUT_MS = 2 * 60 * 1000L

    fun ring(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Find my phone", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sound, attributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 400, 800)
                setBypassDnd(true)
            },
        )
        // The alarm sound plays at the alarm volume, so turn that all the way up.
        runCatching {
            val audio = context.getSystemService(AudioManager::class.java)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${Branding.ASSISTANT_NAME}: phone yahan hai")
            .setContentText("Telegram se /ring bheja gaya tha. Dismiss karo ya /stopring bhejo.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setTimeoutAfter(TIMEOUT_MS)
            .setAutoCancel(true)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        runCatching { manager.notify(ID, n) }.onFailure { Diag.w("ring: notification blocked") }
    }

    fun stop(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(ID) }
    }

    fun battery(context: Context): Int =
        context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
}
