package app.shilex.android.elevenlabs

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** ElevenLabs text-to-speech with the user's own key. Returns 16 kHz mono PCM. */
object ElevenLabs {
    private val client = OkHttpClient.Builder().callTimeout(40, TimeUnit.SECONDS).build()

    class Failed(message: String) : IOException(message)

    fun speak(key: String, voiceId: String, text: String): ByteArray {
        val request = Request.Builder().url(ElevenRules.ttsUrl(voiceId)).header("xi-api-key", key)
            .post(ElevenRules.ttsBody(text).toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw Failed(ElevenRules.friendlyError(r.code))
            return r.body?.bytes() ?: throw Failed("ElevenLabs sent nothing.")
        }
    }

    fun voices(key: String): List<ElevenRules.Voice> {
        val request = Request.Builder().url("https://api.elevenlabs.io/v1/voices").header("xi-api-key", key).build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw Failed(ElevenRules.friendlyError(r.code))
            return ElevenRules.parseVoices(r.body?.string().orEmpty())
        }
    }
}
