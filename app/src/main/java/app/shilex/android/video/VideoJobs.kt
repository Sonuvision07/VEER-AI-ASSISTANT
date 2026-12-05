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

    fun notify(context: Context, title: String, text: String, open: PendingIntent? = null, ongoing: Boolean = false) {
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
