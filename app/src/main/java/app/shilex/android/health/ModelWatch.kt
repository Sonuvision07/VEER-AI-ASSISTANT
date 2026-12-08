package app.shilex.android.health

import org.json.JSONObject

/** Pure: what the Gemini model list says compared with what the app uses. */
object ModelWatch {
    /** Names of models that can generate text, without the "models/" prefix. */
    fun textModels(json: String): List<String> = runCatching {
        val arr = JSONObject(json).getJSONArray("models")
        (0 until arr.length()).map { arr.getJSONObject(it) }.filter { m ->
            val methods = m.optJSONArray("supportedGenerationMethods")
            methods != null && (0 until methods.length()).any { methods.getString(it) == "generateContent" }
        }.map { it.optString("name").removePrefix("models/") }.filter { it.startsWith("gemini") }
    }.getOrDefault(emptyList())

    /** Stable text models only: no previews, experiments, image, audio or embedding variants. */
    fun stable(models: List<String>): List<String> =
        models.filter { n -> listOf("preview", "exp", "image", "audio", "tts", "live", "thinking", "learnlm", "robotics", "computer", "native").none { n.contains(it) } }

    fun summary(all: List<String>, used: List<String>): String {
        val stable = stable(all).sorted()
        if (all.isEmpty()) return "Could not read the model list."
        val flash = stable.filter { "flash" in it && "lite" !in it }
        val pro = stable.filter { "pro" in it }
        return "The app uses the always-latest names: ${used.joinToString()}.\n" +
            "Your key can use ${all.size} Gemini models. Newest stable looking ones: flash: ${flash.takeLast(3).joinToString().ifEmpty { "none" }}; " +
            "pro: ${pro.takeLast(3).joinToString().ifEmpty { "none" }}.\n" +
            "Preview models are listed apart: ${all.filter { "preview" in it }.take(4).joinToString().ifEmpty { "none" }}."
    }

    /** One of each family to probe: newest stable flash, flash-lite and pro, plus the always-latest names the app uses. */
    fun candidates(all: List<String>, used: List<String>): List<String> {
        val stable = stable(all).sorted()
        val picks = listOf(
            stable.filter { "flash" in it && "lite" !in it }.lastOrNull(),
            stable.filter { "flash" in it && "lite" in it }.lastOrNull(),
            stable.filter { "pro" in it }.lastOrNull(),
        )
        return (used + picks.filterNotNull()).distinct().take(6)
    }

    fun probeReport(results: List<Pair<String, Long?>>): String =
        if (results.isEmpty()) "No model was tested." else results.joinToString("\n") { (m, ms) ->
            if (ms == null) "$m: did not answer correctly" else "$m: answered right in ${ms} ms"
        } + "\nThis checks a quick maths question and speed only, not every skill."
}
