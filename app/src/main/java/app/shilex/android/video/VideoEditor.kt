package app.shilex.android.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import app.shilex.android.data.KeyVault
import app.shilex.android.telegram.GeminiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class EditOptions(
    val source: Uri,
    val startSec: Double? = null,
    val endSec: Double? = null,
    val speed: Float = 1f,
    val vertical: Boolean = true,
    val captions: CaptionMode = CaptionMode.None,
    val hook: String = "",
)

class EditResult(val uri: Uri, val seconds: Int, val note: String)

/** Edits the user's own clip on the phone: trim, speed, 9:16 crop, a hook line and auto captions. */
class VideoEditor(private val context: Context) {
    private val client = OkHttpClient.Builder().callTimeout(120, TimeUnit.SECONDS).readTimeout(100, TimeUnit.SECONDS).build()
    private val work = File(context.cacheDir, "edit").also { it.mkdirs() }

    suspend fun edit(options: EditOptions, progress: (String) -> Unit): EditResult = withContext(Dispatchers.IO) {
        work.listFiles()?.forEach { it.delete() }
        val durationMs = sourceDurationMs(options.source)
        val (startMs, endMs) = EditRules.window(options.startSec, options.endSec, durationMs)
            ?: throw VideoException("That start and end don't fit the video (it is ${durationMs / 1000} seconds long).")
        val speed = EditRules.speed(options.speed)
        val clipped = MediaItem.Builder().setUri(options.source)
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build())
            .build()

        var note = ""
        var captions = emptyList<Caption>()
        if (options.captions == CaptionMode.Auto) {
            progress("Listening for words")
            captions = try {
                writeCaptions(clipped)
            } catch (e: Exception) {
                note = "Captions were skipped (${(e as? VideoException)?.message ?: "Gemini couldn't write them"})."
                emptyList()
            }
            if (captions.isEmpty() && note.isEmpty()) note = "No speech was found, so there are no captions."
        }

        progress("Editing the video")
        val out = File(work, "edit.mp4")
        withContext(Dispatchers.Main) { export(clipped, options, speed, captions, out) }
        progress("Saving")
        EditResult(save(out), (EditRules.outputMs(startMs, endMs, speed) / 1000).toInt(), note)
    }

    private fun sourceDurationMs(uri: Uri): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            throw VideoException("Couldn't open that video")
        } finally {
            r.release()
        }
    }

    /** Only the sound of the clip goes to Gemini (a small audio file), never the picture. */
    private suspend fun writeCaptions(clipped: MediaItem): List<Caption> {
        val audio = File(work, "audio.mp4")
        withContext(Dispatchers.Main) { runTransformer(EditedMediaItem.Builder(clipped).setRemoveVideo(true).build(), audio, "audio") }
        val bytes = audio.readBytes()
        if (bytes.size > 15_000_000) throw VideoException("the clip is too long for captions")
        val gemini = GeminiText(KeyVault(context), client)
        val answer = try {
            gemini.ask(EditRules.captionPrompt(), "video/mp4" to bytes)
        } catch (_: Exception) {
            gemini.ask(EditRules.captionPrompt(), "audio/mp4" to bytes)
        }
        return EditRules.parseCaptions(answer)
    }

    private fun styled(text: String, size: Int): SpannableString = SpannableString(VideoRules.wrap(text.uppercase())).apply {
        setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(AbsoluteSizeSpan(size, false), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(BackgroundColorSpan(0xAA000000.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** A text that changes with time; a single space when nothing should show. */
    private fun timedText(anchorY: Float, size: Int, textAt: (Long) -> String?): TextureOverlay {
        val settings = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, anchorY).build()
        return object : TextOverlay() {
            override fun getText(presentationTimeUs: Long): SpannableString {
                val text = textAt(presentationTimeUs)
                return if (text.isNullOrBlank()) SpannableString(" ") else styled(text, size)
            }

            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings
        }
    }

    private suspend fun export(clipped: MediaItem, options: EditOptions, speed: Float, captions: List<Caption>, out: File) {
        val audioEffects = mutableListOf<AudioProcessor>()
        val videoEffects = mutableListOf<Effect>()
        if (speed != 1f) {
            audioEffects += SonicAudioProcessor().apply { setSpeed(speed) }
            videoEffects += SpeedChangeEffect(speed)
        }
        if (options.vertical) {
            videoEffects += Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        }
        val overlays = mutableListOf<TextureOverlay>()
        if (options.captions == CaptionMode.Hook && options.hook.isNotBlank()) {
            overlays += timedText(0.55f, 80) { EditRules.hookAt(options.hook, it) }
        }
        if (captions.isNotEmpty()) overlays += timedText(-0.45f, 70) { EditRules.captionAt(captions, it, speed) }
        if (overlays.isNotEmpty()) videoEffects += OverlayEffect(overlays)
        val item = EditedMediaItem.Builder(clipped).setEffects(Effects(audioEffects, videoEffects)).build()
        runTransformer(item, out, "video")
    }

    private suspend fun runTransformer(item: EditedMediaItem, out: File, what: String) = suspendCancellableCoroutine<Unit> { cont ->
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (cont.isActive) cont.resume(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    if (cont.isActive) cont.resumeWithException(VideoException("The $what couldn't be edited (${exportException.errorCodeName})"))
                }
            })
            .build()
        out.delete()
        transformer.start(item, out.absolutePath)
        cont.invokeOnCancellation { transformer.cancel() }
    }

    private fun save(file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "VEER-edit-${System.currentTimeMillis()}.mp4")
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
}
