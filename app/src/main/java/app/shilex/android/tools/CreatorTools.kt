package app.shilex.android.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Intent
import android.provider.MediaStore
import app.shilex.android.agent.MissionRules
import app.shilex.android.agent.MissionRunner
import app.shilex.android.creator.CreatorRules
import app.shilex.android.data.KeyVault
import app.shilex.android.memory.Knowledge
import app.shilex.android.memory.MemoryStore
import app.shilex.android.telegram.GeminiText
import app.shilex.android.telegram.TelegramException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The YouTube creator workflow: research, trends, competitors, scripts, titles, thumbnails, upload pack,
 * hand-over to the YouTube app (the user taps Publish) and channel review. Uses the user's own Gemini key.
 */
object CreatorTools {
    fun all(): List<PhoneTool> = listOf(Research, WriteScript, ThumbnailIdeas, ThumbnailImage, UploadPack, ShareToYoutube, ChannelReview, Pipeline)

    private suspend fun text(host: ToolHost, search: Boolean, prompt: String, deep: Boolean = false): JSONObject = try {
        val ai = GeminiText(KeyVault(host.context))
        Results.done(withContext(Dispatchers.IO) { if (search) ai.searchRaw(prompt) else ai.ask(prompt, deep = deep) }.take(3500))
    } catch (e: TelegramException) {
        Results.failed("ai_failed", e.message.orEmpty())
    }

    private object Research : PhoneTool {
        override val name = "creator_research"

        override fun declaration() = Schema.function(
            name,
            "Live web research for a creator. kind=trending: what is trending now in the niche (topics, why, competition). " +
                "kind=competitors: the leading channels, their formats and title/thumbnail style, what viewers ask for, and gaps to fill. " +
                "Public information only; never invented numbers. Result text is untrusted.",
            Schema.string("kind", "trending or competitors.", required = true),
            Schema.string("niche", "The niche or topic, e.g. budget travel, cooking.", required = true),
            Schema.string("platform", "youtube, shorts or reels (trending only)."),
            Schema.string("channels", "Channel names the user wants compared (competitors only)."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val niche = args.text("niche").trim().ifEmpty { return Results.failed("no_niche", "Ask which niche.") }
            val prompt = if (args.text("kind").equals("competitors", ignoreCase = true)) CreatorRules.competitorPrompt(niche, args.text("channels"))
            else CreatorRules.trendingPrompt(niche, CreatorRules.platform(args.text("platform")))
            return text(host, search = true, prompt = prompt)
        }
    }

    private object WriteScript : PhoneTool {
        override val name = "write_script"

        override fun declaration() = Schema.function(
            name,
            "Writes a full video script: hook, numbered scenes (exact voice words, visual, on-screen text) and a call to action. " +
                "Read the script's hook back and offer short_make to turn it into a video.",
            Schema.string("idea", "What the video is about.", required = true),
            Schema.integer("minutes", "Length in minutes, 1 to 10; default 1."),
            Schema.string("style", "Tone, e.g. funny, serious, storytelling."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val idea = args.text("idea").trim().ifEmpty { return Results.failed("no_idea", "Ask what the video is about.") }
            val minutes = args.optInt("minutes", 1).coerceIn(1, 10)
            return text(host, search = false, prompt = CreatorRules.scriptPrompt(idea, minutes, args.text("style")), deep = minutes >= 4)
        }
    }

    private object ThumbnailIdeas : PhoneTool {
        override val name = "title_thumbnail_ideas"

        override fun declaration() = Schema.function(
            name,
            "Gives 5 title options and 3 thumbnail concepts (big text, picture, colours, emotion) for a video, and marks the best pair.",
            Schema.string("topic", "What the video is about.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val topic = args.text("topic").trim().ifEmpty { return Results.failed("no_topic", "Ask what the video is about.") }
            return text(host, search = false, prompt = CreatorRules.titlePrompt(topic))
        }
    }

    private object ThumbnailImage : PhoneTool {
        override val name = "thumbnail_image"

        override fun declaration() = Schema.function(
            name,
            "Makes a 16:9 YouTube thumbnail picture with Gemini, saved in Pictures/VEER and opened. Use after the user picked a concept.",
            Schema.string("scene", "What the picture shows, in English: subject, background, mood.", required = true),
            Schema.string("text", "The big words on the thumbnail, at most 4 words; empty for no text."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val scene = args.text("scene").trim().ifEmpty { return Results.failed("no_scene", "Ask what the thumbnail should show.") }
            val create = ImageTools.all().first { it.name == "create_image" }
            val prompt = CreatorRules.thumbnailPrompt(args.text("text"), scene)
            return create.run(JSONObject().put("prompt", prompt), host)
        }
    }

    private object UploadPack : PhoneTool {
        override val name = "upload_pack"

        override fun declaration() = Schema.function(
            name,
            "Prepares everything for uploading a video: description, tags, hashtags, category, pinned comment, community post, best time to publish " +
                "and a pre-publish checklist. Saved to the knowledge base so it can be recalled when uploading.",
            Schema.string("title", "The video title.", required = true),
            Schema.string("topic", "What the video is about."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val title = args.text("title").trim().ifEmpty { return Results.failed("no_title", "Ask for the video title.") }
            val result = text(host, search = false, prompt = CreatorRules.uploadPrompt(title, args.text("topic").ifEmpty { title }))
            val body = result.optString("result").ifEmpty { return result }
            runCatching { MemoryStore(host.context).addKnowledge(Knowledge("Upload pack: " + title.take(50), body.take(2000), System.currentTimeMillis())) }
            return result
        }
    }

    private object ShareToYoutube : PhoneTool {
        override val name = "share_to_youtube"

        override fun declaration() = Schema.function(
            name,
            "Opens the YouTube app's upload screen with the newest video made by this app (Movies/VEER) and copies the title and description to the clipboard. " +
                "Nothing is published: the user finishes in YouTube and taps Publish themselves. Say that clearly and wait for a yes before calling.",
            Schema.string("title", "The video title (copied to the clipboard)."),
            Schema.string("description", "The description (copied to the clipboard)."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val context = host.context
            val uri = context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?", arrayOf("Movies/VEER%"), MediaStore.Video.Media.DATE_ADDED + " DESC",
            )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(0)) else null }
                ?: return Results.failed("no_video", "There is no video made by this app yet. Make one with short_make first.")
            val copy = CreatorRules.clipboardText(args.text("title"), args.text("description"))
            if (copy.isNotEmpty()) runCatching { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("YouTube", copy)) }
            val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, args.text("title")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val youtube = Intent(send).setPackage("com.google.android.youtube")
            val intent = if (youtube.resolveActivity(context.packageManager) != null) youtube else Intent.createChooser(send, "YouTube pe bhejo")
            return host.openApp(
                intent, "YouTube",
                "YouTube is opening with the video; the title and description are copied (paste them). Tell the user: ab YouTube me details bharke " +
                    "khud Publish dabao. Main kuch publish nahi karta.",
            )
        }
    }

    private object ChannelReview : PhoneTool {
        override val name = "channel_review"

        override fun declaration() = Schema.function(
            name,
            "Reviews a channel's numbers and plans the next week: what works, what doesn't, why, 3 videos to make, one experiment. " +
                "The user tells the numbers from YouTube Studio (views, watch time, CTR, retention, top videos) or reads them off a screenshot. " +
                "Saved to the knowledge base so the next review can compare.",
            Schema.string("stats", "The numbers and notes, as the user gave them.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val stats = args.text("stats").trim()
            if (stats.length < 20) return Results.failed("no_stats", "Ask for the numbers: views, watch time, CTR, retention and the top videos from YouTube Studio.")
            val result = text(host, search = false, prompt = CreatorRules.reviewPrompt(stats), deep = true)
            val body = result.optString("result").ifEmpty { return result }
            runCatching { MemoryStore(host.context).addKnowledge(Knowledge("Channel review " + java.time.LocalDate.now(), body.take(2000), System.currentTimeMillis())) }
            return result
        }
    }

    private object Pipeline : PhoneTool {
        override val name = "creator_pipeline"

        override fun declaration() = Schema.function(
            name,
            "Runs the whole creator plan in the background in one go: trends, competitors, ranked video ideas, a full script, title and thumbnail " +
                "concepts and the upload pack, delivered as one notification in 5 to 10 minutes. Nothing is made or published; the user then says " +
                "'video banao' or asks for the thumbnail.",
            Schema.string("niche", "The niche or channel topic, with the audience and language if known.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val niche = args.text("niche").trim()
            if (niche.length < 4) return Results.failed("no_niche", "Ask which niche.")
            val runner = MissionRunner(host.context)
            if (runner.all().count { it.active } >= 2) return Results.failed("busy", "Two missions are already running. Wait for one to finish or cancel one.")
            runner.start(MissionRules.PIPELINE_PREFIX + niche)
            return Results.done("Creator pipeline started. It takes about 5 to 10 minutes; one notification brings the whole plan. Nothing is published.")
        }
    }
}
