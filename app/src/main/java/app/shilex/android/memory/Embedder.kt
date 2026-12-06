package app.shilex.android.memory

import app.shilex.android.data.KeyVault
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Turns short texts into meaning-vectors with the user's own Gemini key. Null whenever it can't. */
object Embedder {
    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private const val MODEL = "models/gemini-embedding-001"

    fun embed(vault: KeyVault, texts: List<String>): List<FloatArray>? {
        val key = vault.read(KeyVault.GEMINI_KEY) ?: return null
        if (texts.isEmpty()) return emptyList()
        return runCatching {
            val requests = JSONArray(texts.map {
                JSONObject().put("model", MODEL).put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", it.take(2000)))))
                    .put("outputDimensionality", Semantic.DIMS)
            })
            val body = JSONObject().put("requests", requests).toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/$MODEL:batchEmbedContents")
                .header("x-goog-api-key", key).post(body).build()
            client.newCall(request).execute().use { r ->
                if (r.isSuccessful) Semantic.parseEmbeddings(r.body?.string().orEmpty(), texts.size) else null
            }
        }.getOrNull()
    }
}
