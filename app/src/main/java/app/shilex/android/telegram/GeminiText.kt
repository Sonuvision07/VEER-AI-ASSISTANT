package app.shilex.android.telegram

import app.shilex.android.data.KeyVault
import app.shilex.android.tools.VisionParse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One plain-text Gemini call with the user's own key, for writing posts and answering group questions. */
class GeminiText(private val vault: KeyVault, private val client: OkHttpClient = CLIENT) {
    val available: Boolean get() = vault.read(KeyVault.GEMINI_KEY) != null

    /** [media] is an optional (mime type, bytes) pair sent with the prompt, e.g. speech to write down. */
    fun ask(prompt: String, media: Pair<String, ByteArray>? = null): String {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: throw TelegramException("No Gemini key in the app yet")
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (media != null) {
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", media.first).put("data", java.util.Base64.getEncoder().encodeToString(media.second))))
        }
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .toString().toRequestBody("application/json".toMediaType())
        fun call(model: String) = client.newCall(Request.Builder().url("$BASE/models/$model:generateContent").header("x-goog-api-key", key).post(body).build()).execute()
        try {
            var response = call(FIRST_MODEL)
            if (response.code == 404) {
                response.close()
                val listed = client.newCall(Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", key).build())
                    .execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
                val model = VisionParse.pickModel(listed.ifEmpty { "{}" }) ?: throw TelegramException("This Gemini key has no usable text model")
                response = call(model)
            }
            response.use { r ->
                if (!r.isSuccessful) throw TelegramException(if (r.code == 429) "Gemini's limit is used up for now" else "Gemini answered ${r.code}")
                return VisionParse.text(r.body?.string().orEmpty()) ?: throw TelegramException("Gemini gave no text")
            }
        } catch (e: IOException) {
            throw TelegramException("No connection to Gemini")
        }
    }

    private companion object {
        const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        const val FIRST_MODEL = "gemini-flash-latest"
        val CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    }
}
