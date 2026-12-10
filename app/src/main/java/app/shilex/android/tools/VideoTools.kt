package app.shilex.android.tools

import android.app.PendingIntent
import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.content.Intent
import app.shilex.android.Diag
import app.shilex.android.data.Settings
import app.shilex.android.telegram.QueuedPost
import app.shilex.android.telegram.TelegramException
import app.shilex.android.telegram.TelegramRules
import app.shilex.android.telegram.TelegramStore
import app.shilex.android.video.VideoException
import app.shilex.android.video.CaptionMode
import app.shilex.android.video.EditOptions
import app.shilex.android.video.VideoEdits
import app.shilex.android.video.VideoJobs
import app.shilex.android.video.VideoMaker
import app.shilex.android.video.VideoRules
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Makes a Short from an idea in the background and tells the user with a notification when it is ready. */
object VideoTools {
    fun all(): List<PhoneTool> = listOf(ShortMake, VideoEdit, ShortStatus)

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
            if (!VideoJobs.busy.compareAndSet(false, true)) return Results.failed("busy", "A video is already being made. Wait for its notification.")
            val context = host.context.applicationContext
            val language = args.text("language").ifEmpty { "Hinglish" }
            val seconds = VideoRules.seconds(if (args.has("seconds")) args.optInt("seconds", 45) else 45)
            val queue = args.optBoolean("queue", false)
            VideoJobs.scope.launch {
                try {
                    VideoJobs.notify(context, "Making your Short", "Starting. Keep the app open for a few minutes.", ongoing = true)
                    val (plan, uri) = VideoMaker(context, Settings(context).voice).make(idea, language, seconds) { VideoJobs.notify(context, "Making your Short", it, ongoing = true) }
                    if (queue) {
                        val store = TelegramStore(context)
                        TelegramRules.push(store.queue, QueuedPost(plan.title, uri.toString()))?.let { store.queue = it }
                    }
                    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    VideoJobs.notify(
                        context, "Your Short is ready", plan.title + if (queue) " (added to the Telegram queue)" else " · Movies/VEER",
                        PendingIntent.getActivity(context, 0, view, PendingIntent.FLAG_IMMUTABLE),
                    )
                } catch (e: VideoException) {
                    VideoJobs.notify(context, "The Short didn't work", e.message.orEmpty())
                } catch (e: TelegramException) {
                    VideoJobs.notify(context, "The Short didn't work", e.message.orEmpty())
                } catch (e: Exception) {
                    Diag.w("video: failed (${Diag.clean(e.message)})")
                    VideoJobs.notify(context, "The Short didn't work", "Something went wrong (${e.javaClass.simpleName}). Try again.")
                } finally {
                    VideoJobs.busy.set(false)
                }
            }
            val notes = if (androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) "" else " Notifications are OFF for VEER, so tell the user to turn them on or ask you with short_status."
            return Results.done("Started a ${seconds}-second video.$notes Use short_status to check on it; never say it is finished until short_status says done. It takes a few minutes (longer videos take longer); a notification says when the Short is ready in Movies/VEER. Tell the user to keep the app open meanwhile.")
        }
    }

    private object ShortStatus : PhoneTool {
        override val name = "short_status"
        override fun declaration() = Schema.function(name, "Says whether the video being made is still working, finished or failed, and why. Use it when the user asks about their video.")
        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject = Results.done(VideoJobs.summary())
    }

    private val PERMISSION =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

    /** The newest video in the gallery, or null. */
    private fun newestVideo(context: Context): Uri? = context.contentResolver.query(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID), null, null, MediaStore.Video.Media.DATE_ADDED + " DESC",
    )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }

    private object VideoEdit : PhoneTool {
        override val name = "video_edit"

        override fun declaration() = Schema.function(
            name,
            "Edits the newest video in the user's gallery for Instagram/Shorts: trim, speed, 9:16 crop, a hook line at the start, " +
                "and auto captions from the speech. Runs in the background; a notification says when it is ready. Read the plan back and wait for a yes first.",
            Schema.number("start_seconds", "Where to start, in seconds; default the beginning."),
            Schema.number("end_seconds", "Where to end, in seconds; default the end."),
            Schema.number("speed", "0.5, 1, 1.25, 1.5 or 2; default 1."),
            Schema.boolean("vertical", "Crop to 9:16; default true."),
            Schema.boolean("auto_captions", "Write captions from the speech with Gemini (sends only the sound); default false."),
            Schema.string("hook", "A big line shown for the first 3 seconds, if the user wants one."),
            Schema.boolean("queue", "true to also add the result to the Telegram queue."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            if (!host.hasPermission(PERMISSION)) {
                host.requestPermission(PERMISSION)
                return Results.needsPermission("Videos")
            }
            val context = host.context.applicationContext
            val source = newestVideo(context) ?: return Results.failed("no_video", "There is no video in the gallery.")
            if (!VideoJobs.busy.compareAndSet(false, true)) return Results.failed("busy", "A video is already being made. Wait for its notification.")
            val hook = args.text("hook")
            val mode = when {
                args.optBoolean("auto_captions", false) -> CaptionMode.Auto
                hook.isNotEmpty() -> CaptionMode.Hook
                else -> CaptionMode.None
            }
            val options = EditOptions(
                source,
                if (args.has("start_seconds")) args.optDouble("start_seconds") else null,
                if (args.has("end_seconds")) args.optDouble("end_seconds") else null,
                if (args.has("speed")) args.optDouble("speed", 1.0).toFloat() else 1f,
                if (args.has("vertical")) args.optBoolean("vertical", true) else true,
                mode,
                hook,
            )
            val queue = args.optBoolean("queue", false)
            VideoJobs.scope.launch { VideoEdits.run(context, options, queue) }
            return Results.done("Started editing the newest video. A notification says when it is ready in Movies/VEER. Tell the user to keep the app open meanwhile.")
        }
    }
}
