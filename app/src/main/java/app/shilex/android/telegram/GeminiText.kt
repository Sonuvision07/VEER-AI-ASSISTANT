package app.shilex.android.telegram

import app.shilex.android.brain.local.BrainConfig
import app.shilex.android.brain.local.BrainMode
import app.shilex.android.brain.local.LocalBrain
import app.shilex.android.brain.local.LocalBrainException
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
    val available: Boolean get() = vault.read(KeyVault.GEMINI_KEY) != null || LocalBrain.configured(vault)

    /** Your own server first when one is set up. Offline and own-cloud modes never reach an external AI; Hybrid may, when the server fails. */
    private fun askLocalFirst(prompt: String, media: Pair<String, ByteArray>?, deep: Boolean): String? {
        if (!LocalBrain.configured(vault)) return null
        val hybrid = BrainConfig.mode(vault) == BrainMode.Hybrid
        if (media != null) {
            if (hybrid) return null
            throw TelegramException("Pictures and files need an external AI, which this brain mode doesn't use")
        }
        return try {
            LocalBrain.ask(vault, prompt, deep)
        } catch (e: LocalBrainException) {
            if (hybrid) null else throw TelegramException("Local brain: ${e.message}")
        }
    }

    fun ask(prompt: String, media: Pair<String, ByteArray>? = null, deep: Boolean = false): String =
        askLocalFirst(prompt, media, deep) ?: try { askGemini(prompt, media, deep) }
        catch (e: TelegramException) {
            if (media == null) app.shilex.android.brain.BackupAi.ask(vault, prompt) ?: throw e else throw e
        }

    /** Raw JSON of the models this key can use. */
    fun modelList(): String {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: throw TelegramException("No Gemini key")
        return try {
            client.newCall(Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", key).build())
                .execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else throw TelegramException("Gemini refused the model list") }
        } catch (e: IOException) { throw TelegramException("No connection to Gemini") }
    }

    /** Sends one tiny question to [model]; returns the answer time in ms, or null if it did not answer. */
    fun probe(model: String): Long? {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: return null
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "What is 12 times 12? Reply with the number only.")))))
        val start = System.currentTimeMillis()
        return try {
            client.newCall(Request.Builder().url("$BASE/models/$model:generateContent").header("x-goog-api-key", key)
                .post(body.toString().toRequestBody("application/json".toMediaType())).build())
                .execute().use { r -> if (r.isSuccessful && (r.body?.string().orEmpty()).contains("144")) System.currentTimeMillis() - start else null }
        } catch (e: IOException) { null }
    }

    fun search(query: String): String {
        app.shilex.android.brain.SearchCache.get(query)?.let { return it }
        val answer = searchRaw("Answer briefly and factually using current web results. Question: $query", query)
        if (!answer.startsWith("(")) app.shilex.android.brain.SearchCache.put(query, answer)
        return answer
    }

    fun searchRaw(prompt: String, query: String? = null): String {
        // Live web search is Google's. In the local-only modes the local brain answers from what it knows, and says so.
        if (LocalBrain.configured(vault) && BrainConfig.mode(vault) != BrainMode.Hybrid) {
            return "(Local brain, no live web: may be out of date)\n" + (askLocalFirst(prompt, null, false) ?: "")
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject()))).toString()
        return try {
            val answer = app.shilex.android.brain.BrainRules.parseSearch(generate(app.shilex.android.brain.BrainRules.TEXT_MODELS, body))
                ?: throw TelegramException("Search gave no answer")
            app.shilex.android.brain.BrainRules.format(answer)
        } catch (e: TelegramException) {
            // Gemini's free search limit is used up (or it is down): a key-less search still gives live results.
            query?.let { app.shilex.android.brain.FreeSearch.lookup(it) }?.let {
                return "(Free web search, Gemini's search limit is used up. Raw results, read them and answer briefly)\n$it"
            }
            val backup = app.shilex.android.brain.BackupAi.ask(vault, prompt)
            if (backup != null) "(Backup AI, no live web: may be out of date)\n$backup" else throw e
        }
    }

    private fun askGemini(prompt: String, media: Pair<String, ByteArray>?, deep: Boolean): String {
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (media != null) parts.put(JSONObject().put("inline_data",
            JSONObject().put("mime_type", media.first).put("data", java.util.Base64.getEncoder().encodeToString(media.second))))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts))).toString()
        val models = if (deep) app.shilex.android.brain.BrainRules.DEEP_MODELS else app.shilex.android.brain.BrainRules.TEXT_MODELS
        return VisionParse.text(generate(models, body)) ?: throw TelegramException("Gemini gave no text")
    }

    /**
     * Tries each model in turn. Model discovery is deliberately one-shot: if the discovered model
     * is also unavailable, return the error instead of recursively listing models forever.
     */
    private fun generate(models: List<String>, body: String, allowDiscovery: Boolean = true): String {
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
                    } else throw TelegramException("Gemini answered ${r.code}")
                }
            } catch (e: java.net.UnknownHostException) {
                throw TelegramException("No connection to Gemini")
            } catch (e: IOException) {
                allMissing = false
                failure = TelegramException("No connection to Gemini")
            }
        }
        if (app.shilex.android.brain.BrainRules.shouldDiscoverModel(allMissing, allowDiscovery)) {
            val listed = try {
                client.newCall(Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", key).build())
                    .execute().use { if (it.isSuccessful) it.body?.string().orEmpty() else "" }
            } catch (e: IOException) { throw TelegramException("No connection to Gemini") }
            val model = VisionParse.pickModel(listed.ifEmpty { "{}" })
                ?: throw TelegramException("This Gemini key has no usable text model")
            return generate(listOf(model), body, allowDiscovery = false)
        }
        throw failure ?: TelegramException("Gemini didn't answer")
    }

    private companion object {
        const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        val CLIENT: OkHttpClient = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    }
}
