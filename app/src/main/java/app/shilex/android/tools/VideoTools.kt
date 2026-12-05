package app.shilex.android.tools

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import app.shilex.android.Diag
import app.shilex.android.R
import app.shilex.android.data.Settings
import app.shilex.android.telegram.QueuedPost
import app.shilex.android.telegram.TelegramException
import app.shilex.android.telegram.TelegramRules
import app.shilex.android.telegram.TelegramStore
import app.shilex.android.video.VideoException
import app.shilex.android.video.VideoMaker
import app.shilex.android.video.VideoRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Makes a Short from an idea in the background and tells the user with a notification when it is ready. */
object VideoTools {
    fun all(): List<PhoneTool> = listOf(ShortMake)

    private val busy = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val CHANNEL = "video"
    private const val NOTIFICATION_ID = 7700

    private fun notify(context: Context, title: String, text: String, open: PendingIntent? = null, ongoing: Boolean = false) {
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

    private object ShortMake : PhoneTool {
        override val name = "short_make"

        override fun declaration() = Schema.function(
            name,
            "Makes a vertical video (30 to 120 seconds: AI pictures, voice, big captions, slow zoom) from an idea. " +
                "It runs in the background for a few minutes and the user gets a notification. Read the idea back and wait for a yes first.",
            Schema.string("idea", "What the video is about, in the user's words.", required = true),
            Schema.string("language", "Language of the captions and voice; default Hinglish."),
            Schema.integer("seconds", "Length in seconds, 30 to 120; default 45. Ask if the user did not say."),
            Schema.boolean("queue", "true to also add the finished video to the Telegram queue."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val idea = args.text("idea").take(600).ifEmpty { return Results.failed("no_idea", "Ask what the video is about.") }
            if (!busy.compareAndSet(false, true)) return Results.failed("busy", "A video is already being made. Wait for its notification.")
            val context = host.context.applicationContext
            val language = args.text("language").ifEmpty { "Hinglish" }
            val seconds = VideoRules.seconds(if (args.has("seconds")) args.optInt("seconds", 45) else 45)
            val queue = args.optBoolean("queue", false)
            scope.launch {
                try {
                    notify(context, "Making your Short", "Starting. Keep the app open for a few minutes.", ongoing = true)
                    val (plan, uri) = VideoMaker(context, Settings(context).voice).make(idea, language, seconds) { notify(context, "Making your Short", it, ongoing = true) }
                    if (queue) {
                        val store = TelegramStore(context)
                        TelegramRules.push(store.queue, QueuedPost(plan.title, uri.toString()))?.let { store.queue = it }
                    }
                    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    notify(
                        context, "Your Short is ready", plan.title + if (queue) " (added to the Telegram queue)" else " · Movies/VEER",
                        PendingIntent.getActivity(context, 0, view, PendingIntent.FLAG_IMMUTABLE),
                    )
                } catch (e: VideoException) {
                    notify(context, "The Short didn't work", e.message.orEmpty())
                } catch (e: TelegramException) {
                    notify(context, "The Short didn't work", e.message.orEmpty())
                } catch (e: Exception) {
                    Diag.w("video: failed (${Diag.clean(e.message)})")
                    notify(context, "The Short didn't work", "Something went wrong (${e.javaClass.simpleName}). Try again.")
                } finally {
                    busy.set(false)
                }
            }
            return Results.done("Started a ${seconds}-second video. It takes a few minutes (longer videos take longer); a notification says when the Short is ready in Movies/VEER. Tell the user to keep the app open meanwhile.")
        }
    }
}
