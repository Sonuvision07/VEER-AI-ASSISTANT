package app.shilex.android.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import app.shilex.android.tools.ImageParse
import androidx.media3.effect.TextureOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class VideoException(message: String) : Exception(message)

/** Makes a 9:16 Short on the phone: Gemini plans it, draws the pictures and speaks it; Media3 puts it together. */
class VideoMaker(private val context: Context, private val voice: String) {
    private val vault = KeyVault(context)
    private val client = OkHttpClient.Builder().callTimeout(120, TimeUnit.SECONDS).readTimeout(100, TimeUnit.SECONDS).build()
    private val work = File(context.cacheDir, "short").also { it.mkdirs() }

    /** Returns the saved video's Uri (in Movies/VEER). [progress] gets short status lines. */
    suspend fun make(idea: String, language: String, scenes: Int, progress: (String) -> Unit): Pair<Plan, Uri> = withContext(Dispatchers.IO) {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: throw VideoException("No Gemini key in the app yet")
        work.listFiles()?.forEach { it.delete() }

        progress("Writing the script")
        val plan = VideoRules.parsePlan(GeminiText(vault, client).ask(VideoRules.planPrompt(idea, language, scenes.coerceIn(VideoRules.MIN_SCENES, VideoRules.MAX_SCENES))))
            ?: throw VideoException("Gemini didn't write a usable plan. Try again with a clearer idea.")

        progress("Drawing ${plan.scenes.size} pictures")
        val images = drawPictures(key, plan)

        progress("Recording the voice")
        val wav = speak(key, plan.scenes.joinToString(" ") { it.narration })
        val audioUs = durationUs(wav)
        if (audioUs < 2_000_000) throw VideoException("The voice came out empty")

        progress("Putting the video together")
        val out = File(work, "short.mp4")
        withContext(Dispatchers.Main) { compose(plan, images, wav, audioUs, out) }

        progress("Saving")
        plan to save(out)
    }

    // ---- pictures ----

    private fun drawPictures(key: String, plan: Plan): List<File> {
        val models = client.newCall(Request.Builder().url("$API/models?pageSize=200").header("x-goog-api-key", key).build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        val model = ImageParse.pickModel(models.ifEmpty { "{}" })
            ?: throw VideoException("This Gemini key has no picture model. Pictures may need billing turned on in Google AI Studio.")
        val files = mutableListOf<File>()
        var failures = 0
        plan.scenes.forEachIndexed { i, scene ->
            val file = File(work, "scene$i.img")
            val picture = runCatching { image(key, model, scene.imagePrompt) }.getOrNull()
            if (picture != null) {
                file.writeBytes(picture.bytes)
                files += file
            } else {
                failures++
                // Keep going with the previous picture rather than losing the whole video.
                val previous = files.lastOrNull() ?: return@forEachIndexed
                previous.copyTo(file, overwrite = true)
                files += file
            }
        }
        if (files.size < plan.scenes.size) throw VideoException("Gemini couldn't draw the pictures (limit or billing). Try again later.")
        if (failures > plan.scenes.size / 2) throw VideoException("Most pictures failed. Try again later.")
        return files
    }

    private fun image(key: String, model: String, prompt: String): ImageParse.Picture? {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$prompt. Vertical 9:16 composition, no text or letters in the picture.")))))
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
            .toString().toRequestBody(JSON)
        client.newCall(Request.Builder().url("$API/models/$model:generateContent").header("x-goog-api-key", key).post(body).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            return ImageParse.picture(r.body?.string().orEmpty())
        }
    }

    // ---- voice ----

    private suspend fun speak(key: String, text: String): File {
        val wav = File(work, "voice.wav")
        val geminiVoice = runCatching { geminiSpeech(key, text, wav) }.getOrDefault(false)
        if (!geminiVoice) systemSpeech(text, wav)
        return wav
    }

    private fun geminiSpeech(key: String, text: String, out: File): Boolean {
        val models = client.newCall(Request.Builder().url("$API/models?pageSize=200").header("x-goog-api-key", key).build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        val model = VideoRules.pickTtsModel(models.ifEmpty { "{}" }) ?: return false
        val config = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))),
            )
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "Say warmly and energetically: $text")))))
            .put("generationConfig", config).toString().toRequestBody(JSON)
        client.newCall(Request.Builder().url("$API/models/$model:generateContent").header("x-goog-api-key", key).post(body).build()).execute().use { r ->
            if (!r.isSuccessful) return false
            val audio = VideoRules.ttsAudio(r.body?.string().orEmpty()) ?: return false
            out.writeBytes(VideoRules.wav(audio.pcm, audio.rate))
            return true
        }
    }

    /** The phone's own speech engine, when Gemini's speech isn't available for this key. */
    private suspend fun systemSpeech(text: String, out: File) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                val tts = engine
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    if (cont.isActive) cont.resumeWithException(VideoException("No voice available on this phone"))
                    return@TextToSpeech
                }
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        tts.shutdown()
                        if (cont.isActive) cont.resume(Unit)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        tts.shutdown()
                        if (cont.isActive) cont.resumeWithException(VideoException("The phone's voice failed"))
                    }
                })
                tts.synthesizeToFile(text, Bundle(), out, "short")
            }
            cont.invokeOnCancellation { engine?.shutdown() }
        }
    }

    private fun durationUs(file: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
        } catch (_: Exception) {
            0L
        } finally {
            r.release()
        }
    }

    // ---- video ----

    private fun caption(text: String): Effect {
        val wrapped = VideoRules.wrap(text.uppercase())
        val span = SpannableString(wrapped).apply {
            setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(AbsoluteSizeSpan(78, false), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(BackgroundColorSpan(0xAA000000.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val settings = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.35f).build()
        return OverlayEffect(listOf<TextureOverlay>(TextOverlay.createStaticTextOverlay(span, settings)))
    }

    private suspend fun compose(plan: Plan, images: List<File>, wav: File, audioUs: Long, out: File) {
        val lengths = VideoRules.durations(audioUs, plan.scenes.map { it.narration })
        val items = plan.scenes.mapIndexed { i, scene ->
            val d = lengths[i]
            val zoom = MatrixTransformation { t ->
                val s = VideoRules.zoom(t.toFloat() / d, i)
                Matrix().apply { postScale(s, s) }
            }
            val effects = listOf<Effect>(
                zoom,
                Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                caption(scene.caption),
            )
            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(images[i])))
                .setDurationUs(d).setFrameRate(30).setEffects(Effects(emptyList(), effects)).build()
        }
        val audio = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(wav))).build()
        val composition = Composition.Builder(listOf(EditedMediaItemSequence(items), EditedMediaItemSequence(listOf(audio)))).build()
        suspendCancellableCoroutine<Unit> { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resumeWithException(VideoException("The video couldn't be put together (${exportException.errorCodeName})"))
                    }
                })
                .build()
            out.delete()
            transformer.start(composition, out.absolutePath)
            cont.invokeOnCancellation { transformer.cancel() }
        }
    }

    private fun save(file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "VEER-short-${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/VEER")
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw VideoException("Couldn't save the video")
        try {
            resolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } } ?: throw VideoException("Couldn't save the video")
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            throw VideoException("Couldn't save the video")
        }
        return uri
    }

    private companion object {
        const val API = "https://generativelanguage.googleapis.com/v1beta"
        val JSON = "application/json".toMediaType()
    }
}
