package app.shilex.android.video

import android.content.Context
import android.content.Intent
import app.shilex.android.Diag
import app.shilex.android.telegram.QueuedPost
import app.shilex.android.telegram.TelegramRules
import app.shilex.android.telegram.TelegramStore
import android.app.PendingIntent

/** Runs one edit job (the caller already took [VideoJobs.busy]) and tells the user with a notification. */
object VideoEdits {
    suspend fun run(context: Context, options: EditOptions, queue: Boolean) {
        try {
            VideoJobs.notify(context, "Editing your video", "Starting. Keep the app open.", ongoing = true)
            val result = VideoEditor(context).edit(options) { VideoJobs.notify(context, "Editing your video", it, ongoing = true) }
            if (queue) {
                val store = TelegramStore(context)
                TelegramRules.push(store.queue, QueuedPost(options.hook, result.uri.toString()))?.let { store.queue = it }
            }
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(result.uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            VideoJobs.notify(
                context, "Your video is ready",
                "${result.seconds} seconds · Movies/VEER" + (if (queue) " · added to the Telegram queue" else "") + (if (result.note.isNotEmpty()) ". ${result.note}" else ""),
                PendingIntent.getActivity(context, 0, view, PendingIntent.FLAG_IMMUTABLE),
            )
        } catch (e: VideoException) {
            VideoJobs.notify(context, "The edit didn't work", e.message.orEmpty())
        } catch (e: Exception) {
            Diag.w("video: edit failed (${Diag.clean(e.message)})")
            VideoJobs.notify(context, "The edit didn't work", "Something went wrong (${e.javaClass.simpleName}). Try a shorter clip.")
        } finally {
            VideoJobs.busy.set(false)
        }
    }
}
