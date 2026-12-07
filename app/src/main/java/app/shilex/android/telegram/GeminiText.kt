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

    /**
     * [media] is an optional (mime type, bytes) pair sent with the prompt, e.g. speech to write down.
     * [deep] starts with the strongest model (for hard reasoning); either way, if one Gemini model is busy or
     * out of quota the next one answers, and only then the backup provider.
     */
    fun ask(prompt: String, media: Pair<String, ByteArray>? = null, deep: Boolean = false): String =
        try {
            askGemini(prompt, media, deep)
        } catch (e: TelegramException) {
            if (media == null) app.shilex.android.brain.BackupAi.ask(vault, prompt) ?: throw e else throw e
        }

    /** A Gemini answer grounded with Google Search: fresh facts plus the sources they came from. */
    fun search(query: String): String = searchRaw("Answer briefly and factually using current web results. Question: $query")

    /** Like [search] but with your own full instruction. */
    fun searchRaw(prompt: String): String {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            .toString()
        return try {
            val answer = app.shilex.android.brain.BrainRules.parseSearch(generate(app.shilex.android.brain.BrainRules.TEXT_MODELS, body))
                ?: throw TelegramException("Search gave no answer")
            app.shilex.android.brain.BrainRules.format(answer)
        } catch (e: TelegramException) {
            // No live web from Gemini: the backup provider can still answer, but it must say it isn't current.
            val backup = app.shilex.android.brain.BackupAi.ask(vault, prompt)
            if (backup != null) "(Backup AI, no live web: may be out of date)\n$backup" else throw e
        }
    }

    private fun askGemini(prompt: String, media: Pair<String, ByteArray>?, deep: Boolean): String {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (media != null) {
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", media.first).put("data", java.util.Base64.getEncoder().encodeToString(media.second))))
        }
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts))).toString()
        val models = if (deep) app.shilex.android.brain.BrainRules.DEEP_MODELS else app.shilex.android.brain.BrainRules.TEXT_MODELS
        return VisionParse.text(generate(models, body)) ?: throw TelegramException("Gemini gave no text")
    }

    /**
     * Tries each model in turn; busy, out-of-quota, missing or erroring models hand over to the next one.
     * A refused key (400/401/403) stops at once because another model would refuse too.
     */
    private fun generate(models: List<String>, body: String): String {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: throw TelegramException("No Gemini key in the app yet")
        var failure: TelegramException? = null
        var allMissing = true
        for (model in models) {
            try {
                client.newCall(Request.Builder().url("$BASE/models/$model:generateContent").header("x-goog-api-key", key)
                    .post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
                    if (r.isSuccessful) {
                        val text = r.body?.string().orEmpty()
                        if (text.isNotEmpty()) return text
                        allMissing = false
                        failure = TelegramException("Gemini gave no text")
                    } else if (app.shilex.android.brain.BrainRules.shouldTryNext(r.code)) {
                        if (r.code != 404) allMissing = false
                        failure = TelegramException(if (r.code == 429) "Gemini's limit is used up for now" else "Gemini answered ${r.code}")
                    } else {
                        throw TelegramException("Gemini answered ${r.code}")
                    }
                }
            } catch (e: java.net.UnknownHostException) {
                throw TelegramException("No connection to Gemini")
            } catch (e: IOException) {
                allMissing = false
                failure = TelegramException("No connection to Gemini")
            }
        }
        if (allMissing) {
            // Every model name was unknown to this key: ask which ones it has and use the best.
            val listed = try {
                client.newCall(Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", key).build())
                    .execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            } catch (e: IOException) {
                throw TelegramException("No connection to Gemini")
            }
            val model = VisionParse.pickModel(listed.ifEmpty { "{}" }) ?: throw TelegramException("This Gemini key has no usable text model")
            return generate(listOf(model), body)
        }
        throw failure ?: TelegramException("Gemini didn't answer")
    }

    private companion object {
        const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        val CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    }
}
