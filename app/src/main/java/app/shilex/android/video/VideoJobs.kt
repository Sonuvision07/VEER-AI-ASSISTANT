package app.shilex.android.video

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import app.shilex.android.Diag
import app.shilex.android.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicBoolean

/** One video job at a time (Short maker or editor), run in the background with progress in a notification. */
object VideoJobs {
    val busy = AtomicBoolean(false)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val CHANNEL = "video"
    private const val NOTIFICATION_ID = 7700

    /** What the last job is doing or how it ended, so VEER can answer "did my video come out?" even if the notification was missed. */
    @Volatile var lastState = "idle"
    @Volatile var lastText = ""
    @Volatile var lastAt = 0L

    fun summary(now: Long = System.currentTimeMillis()): String = when (lastState) {
        "idle" -> "No video has been made since the app started."
        else -> "$lastState: $lastText (${(now - lastAt) / 1000} seconds ago)"
    }

    fun notify(context: Context, title: String, text: String, open: PendingIntent? = null, ongoing: Boolean = false) {
        lastState = if (ongoing) "working" else if (title.contains("ready", true)) "done" else "failed"
        lastText = text.ifEmpty { title }
        lastAt = System.currentTimeMillis()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Video maker", NotificationManager.IMPORTANCE_DEFAULT))
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
        if (open != null) builder.setContentIntent(open)
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }.onFailure { Diag.w("video: notification blocked") }
    }
}
