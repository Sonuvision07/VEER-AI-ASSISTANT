package app.shilex.android.video

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import app.shilex.android.data.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Plays a short sample of a Gemini voice so the user can pick the one they like. */
object VoicePreview {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    private var player: MediaPlayer? = null

    const val SAMPLE = "Hii, main hoon aapki Jarvis. Aaj ka din kaisa ja raha hai? Batao, main aapki kya madad karu?"

    /** Plays raw 16-bit mono PCM (e.g. an ElevenLabs sample) as a WAV. */
    fun playPcm(context: Context, pcm: ByteArray, rate: Int) {
        val file = File(context.cacheDir, "voice-preview-eleven.wav")
        file.writeBytes(VideoRules.wav(pcm, rate))
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(file.absolutePath)
                setOnCompletionListener { it.release(); if (player === it) player = null }
                prepare()
                start()
            }
        }
    }

    /** Null when it played; otherwise a short reason. */
    suspend fun play(context: Context, voice: String): String? = withContext(Dispatchers.IO) {
        val key = KeyVault(context).read(KeyVault.GEMINI_KEY) ?: return@withContext "Add your Gemini key first."
        val file = File(context.cacheDir, "voice-preview.wav")
        val ok = runCatching { GeminiSpeech(client).speak(key, SAMPLE, voice, file) }.getOrDefault(false)
        if (!ok) return@withContext "This Gemini key can't make a voice sample right now."
        withContext(Dispatchers.Main) {
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(file.absolutePath)
                setOnCompletionListener { it.release(); if (player === it) player = null }
                prepare()
                start()
            }
        }
        null
    }
}
