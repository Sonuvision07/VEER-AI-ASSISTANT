package app.shilex.android.video

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Gemini's text-to-speech with one of its voices, written to a WAV file. Returns false when this key can't do it. */
class GeminiSpeech(private val client: OkHttpClient) {
    fun speak(key: String, text: String, voice: String, out: File, style: String = "Say warmly and naturally"): Boolean {
        val models = client.newCall(Request.Builder().url("$API/models?pageSize=200").header("x-goog-api-key", key).build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        val model = VideoRules.pickTtsModel(models.ifEmpty { "{}" }) ?: return false
        val config = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$style: $text")))))
            .put("generationConfig", config).toString().toRequestBody("application/json".toMediaType())
        client.newCall(Request.Builder().url("$API/models/$model:generateContent").header("x-goog-api-key", key).post(body).build()).execute().use { r ->
            if (!r.isSuccessful) return false
            val audio = VideoRules.ttsAudio(r.body?.string().orEmpty()) ?: return false
            out.writeBytes(VideoRules.wav(audio.pcm, audio.rate))
            return true
        }
    }

    private companion object {
        const val API = "https://generativelanguage.googleapis.com/v1beta"
    }
}
