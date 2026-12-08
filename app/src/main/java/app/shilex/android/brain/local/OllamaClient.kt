package app.shilex.android.brain.local

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class LocalBrainException(message: String) : Exception(message)

/** Talks to an Ollama server (on the home network or your own cloud server). No external AI company is involved. */
class OllamaClient(private val baseUrl: String, private val token: String?, private val client: OkHttpClient = CLIENT) {
    private fun request(path: String) = Request.Builder().url(baseUrl + path).apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }

    private fun call(req: Request): String = try {
        client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            when {
                r.isSuccessful -> body
                r.code == 401 || r.code == 403 -> throw LocalBrainException("The server refused the token")
                r.code == 404 -> throw LocalBrainException("The model is not installed on the server (ollama pull it)")
                else -> throw LocalBrainException("The server answered ${r.code}")
            }
        }
    } catch (e: IOException) {
        throw LocalBrainException("Can't reach the server (is it on, and are you on the same network?)")
    }

    /** One non-streaming chat turn. [history] is (user, assistant) pairs, oldest first. */
    fun chat(model: String, system: String?, user: String, history: List<Pair<String, String>> = emptyList()): String {
        val messages = JSONArray()
        if (!system.isNullOrBlank()) messages.put(JSONObject().put("role", "system").put("content", system))
        history.forEach { (u, a) ->
            messages.put(JSONObject().put("role", "user").put("content", u))
            messages.put(JSONObject().put("role", "assistant").put("content", a))
        }
        messages.put(JSONObject().put("role", "user").put("content", user))
        val body = JSONObject().put("model", model).put("messages", messages).put("stream", false)
            .put("options", JSONObject().put("temperature", 0.3).put("num_ctx", 4096)).toString()
        val answer = call(request("/api/chat").post(body.toRequestBody("application/json".toMediaType())).build())
        return LocalRules.chatContent(answer) ?: throw LocalBrainException("The server gave an empty answer")
    }

    fun models(): List<String> = LocalRules.modelNames(call(request("/api/tags").get().build()))

    /** Meaning-vectors for [texts]; null if the server or the embedding model can't do it. */
    fun embed(model: String, texts: List<String>): List<FloatArray>? = try {
        val body = JSONObject().put("model", model).put("input", JSONArray(texts)).toString()
        LocalRules.embeddings(call(request("/api/embed").post(body.toRequestBody("application/json".toMediaType())).build()), texts.size)
    } catch (e: LocalBrainException) {
        null
    }

    companion object {
        val CLIENT: OkHttpClient = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(170, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    }
}
