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

    /** Models tried in this order when one is busy, out of quota or erroring. */
    val TEXT_MODELS = listOf("gemini-flash-latest", "gemini-flash-lite-latest", "gemini-pro-latest")

    /** For hard thinking: the strongest model first, the quicker ones as a safety net. */
    val DEEP_MODELS = listOf("gemini-pro-latest", "gemini-flash-latest", "gemini-flash-lite-latest")

    /** Busy (429, 5xx), unknown to this key (404) or timing out: the next model may still work. */
    fun shouldTryNext(code: Int): Boolean = code == 404 || code == 408 || code == 429 || code >= 500

    fun verifyPrompt(claim: String): String =
        "Fact-check this claim with current web results. Start your answer with exactly one line: " +
            "VERDICT: TRUE, FALSE, MIXED or UNCLEAR. Then in at most 4 short sentences give the evidence with dates and numbers, " +
            "and say how reliable the sources are. Do not agree just because the claim sounds plausible.\n\nClaim: ${claim.take(500)}"

    class Verdict(val label: String, val detail: String)

    /** "VERDICT: FALSE\n..." into label and details; UNCLEAR when the answer didn't follow the format. */
    fun parseVerdict(text: String): Verdict {
        val first = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val match = Regex("^VERDICT:\\s*(TRUE|FALSE|MIXED|UNCLEAR)\\b", RegexOption.IGNORE_CASE).find(first)
        val label = match?.groupValues?.get(1)?.uppercase() ?: "UNCLEAR"
        val rest = if (match != null) text.substring(text.indexOf(first) + first.length).trim() else text.trim()
        return Verdict(label, rest)
    }

    fun thinkPrompt(problem: String): String =
        "Solve this carefully. Think step by step, check the numbers and the logic a second time, consider what could be wrong, " +
            "then give the final answer first in one or two lines followed by the short reasoning. Use the language of the question.\n\n${problem.take(3000)}"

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
