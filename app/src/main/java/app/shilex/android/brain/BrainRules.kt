package app.shilex.android.brain

import org.json.JSONArray
import org.json.JSONObject

/** Pure helpers for web search answers and the backup AI provider. */
object BrainRules {
    class Source(val title: String, val url: String)
    class Answer(val text: String, val sources: List<Source>)

    /** Reads a Gemini answer that was grounded with Google Search: text plus up to 5 distinct sources. */
    fun parseSearch(json: String): Answer? = runCatching {
        val cand = JSONObject(json).getJSONArray("candidates").getJSONObject(0)
        val parts = cand.getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
        if (text.isEmpty()) return@runCatching null
        val chunks = cand.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks") ?: JSONArray()
        val seen = HashSet<String>()
        val sources = (0 until chunks.length()).mapNotNull { i ->
            val web = chunks.getJSONObject(i).optJSONObject("web") ?: return@mapNotNull null
            val url = web.optString("uri")
            if (!url.startsWith("http") || !seen.add(url)) null else Source(web.optString("title").ifBlank { url }, url)
        }.take(5)
        Answer(text, sources)
    }.getOrNull()

    fun format(answer: Answer): String =
        answer.text + if (answer.sources.isEmpty()) "" else "\nSources:\n" + answer.sources.joinToString("\n") { "- ${it.title}: ${it.url}" }

    class Preset(val id: String, val label: String, val base: String, val model: String)

    val PRESETS = listOf(
        Preset("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        Preset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openrouter/auto"),
        Preset("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    )

    fun preset(id: String?): Preset? = PRESETS.firstOrNull { it.id == id }

    fun chatBody(model: String, prompt: String): String = JSONObject()
        .put("model", model)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        .toString()

    fun chatText(json: String): String? = runCatching {
        JSONObject(json).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim().ifEmpty { null }
    }.getOrNull()
}
