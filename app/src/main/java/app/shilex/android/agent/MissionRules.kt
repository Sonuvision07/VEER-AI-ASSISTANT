package app.shilex.android.agent

import org.json.JSONArray
import org.json.JSONObject

/** The specialist a step is handed to. Each gets its own instructions. */
enum class Role(val id: String, val brief: String) {
    Researcher("researcher", "You are a careful researcher. Use current facts, name figures and dates, and say what is uncertain."),
    Analyst("analyst", "You are a sharp analyst. Compare options with numbers, trade-offs and a clear recommendation."),
    Writer("writer", "You are a skilled writer. Write ready-to-use text in the user's language and tone, no filler."),
    Planner("planner", "You are a practical planner. Give concrete, ordered actions with who/when/how long."),
    Creator("creator", "You are a content creator for YouTube and social media. Give hooks, scripts, titles and posting ideas that fit current trends."),
    Coder("coder", "You are a senior software engineer. Give the design and the exact steps or code needed, short and correct."),
    ;

    companion object {
        fun of(id: String): Role = entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: Planner
    }
}

enum class MState { Planning, Running, Done, Failed, Cancelled }

data class MStep(val text: String, val role: Role, val result: String? = null)

data class Mission(
    val id: String,
    val goal: String,
    val state: MState,
    val steps: List<MStep> = emptyList(),
    val summary: String = "",
    val failures: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val active: Boolean get() = state == MState.Planning || state == MState.Running
}

/** Planning and bookkeeping for background missions. Pure, so it is unit-tested. */
object MissionRules {
    const val MAX_STEPS = 7
    const val MAX_MISSIONS = 10
    const val MAX_GOAL = 300
    const val MAX_RESULT = 1_500
    const val MAX_FAILURES = 3

    fun planPrompt(goal: String): String =
        "Break this goal into $MAX_STEPS or fewer concrete steps that an AI can do by itself with web research and writing " +
            "(no phone, payments, logins or sending anything). Give each step a specialist role: researcher, analyst, writer, planner, creator or coder. " +
            "Answer ONLY with JSON like [{\"step\":\"...\",\"role\":\"researcher\"}]. Write the steps in the language of the goal.\n\nGoal: $goal"

    fun parsePlan(answer: String): List<MStep> {
        val start = answer.indexOf('['); val end = answer.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            val arr = JSONArray(answer.substring(start, end + 1))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val text = o.optString("step").trim().take(300)
                if (text.isEmpty()) null else MStep(text, Role.of(o.optString("role")))
            }
        }.getOrDefault(emptyList()).take(MAX_STEPS)
    }

    /** One short line for the Missions list in Settings. */
    fun statusLine(m: Mission): String = when (m.state) {
        MState.Planning -> "Plan bana raha hai"
        MState.Running -> {
            val done = m.steps.count { it.result != null }
            "Kaam chal raha hai: step ${minOf(done + 1, m.steps.size)} / ${m.steps.size}"
        }
        MState.Done -> "Ho gaya"
        MState.Failed -> "Ruk gaya (galti aayi)"
        MState.Cancelled -> "Roka gaya"
    }

    fun nextIndex(m: Mission): Int? = m.steps.indexOfFirst { it.result == null }.takeIf { it >= 0 }

    fun stepPrompt(m: Mission, index: Int): String {
        val step = m.steps[index]
        val before = m.steps.take(index).filter { it.result != null }
            .joinToString("\n\n") { "Step: ${it.text}\nResult: ${it.result}" }
        return "${step.role.brief}\n\nOverall goal: ${m.goal}\n" +
            (if (before.isEmpty()) "" else "\nWork done so far:\n$before\n") +
            "\nYour step now: ${step.text}\n\nDo only this step. Answer in plain text (no markdown tables), at most 1200 characters, " +
            "in the language of the goal. Never claim to have done things you can't do (sending, paying, logging in)."
    }

    fun summaryPrompt(m: Mission): String =
        "Goal: ${m.goal}\n\nResults of every step:\n" +
            m.steps.joinToString("\n\n") { "- ${it.text}\n${it.result.orEmpty()}" } +
            "\n\nWrite the final answer for the user: a short summary (max 900 characters) of what was found or made, " +
            "the best next 3 actions, and anything that is uncertain. Plain text, in the language of the goal."

    fun withResult(m: Mission, index: Int, result: String): Mission =
        m.copy(steps = m.steps.mapIndexed { i, s -> if (i == index) s.copy(result = result.trim().take(MAX_RESULT)) else s }, failures = 0)

    fun progress(m: Mission): String {
        val done = m.steps.count { it.result != null }
        return when (m.state) {
            MState.Planning -> "planning"
            MState.Running -> "step ${done + 1} of ${m.steps.size}"
            MState.Done -> "done"
            MState.Failed -> "stopped: could not finish"
            MState.Cancelled -> "cancelled"
        }
    }

    /** The mission the user means: by number text, or words from its goal; the newest when empty. */
    fun pick(missions: List<Mission>, query: String): Mission? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return missions.maxByOrNull { it.createdAt }
        return missions.filter { m -> q.split(Regex("\\s+")).all { it in m.goal.lowercase() } }.maxByOrNull { it.createdAt }
    }

    fun encode(list: List<Mission>): String = JSONArray(list.map { m ->
        JSONObject().put("id", m.id).put("goal", m.goal).put("state", m.state.name).put("summary", m.summary)
            .put("failures", m.failures).put("at", m.createdAt)
            .put("steps", JSONArray(m.steps.map { JSONObject().put("t", it.text).put("r", it.role.id).apply { it.result?.let { x -> put("x", x) } } }))
    }).toString()

    fun decode(json: String?): List<Mission> = runCatching {
        val arr = JSONArray(json ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val steps = o.optJSONArray("steps") ?: JSONArray()
            Mission(
                o.optString("id"), o.optString("goal"),
                runCatching { MState.valueOf(o.optString("state")) }.getOrDefault(MState.Failed),
                (0 until steps.length()).mapNotNull { j -> steps.optJSONObject(j)?.let { MStep(it.optString("t"), Role.of(it.optString("r")), it.optString("x").ifEmpty { null }) } },
                o.optString("summary"), o.optInt("failures"), o.optLong("at"),
            ).takeIf { it.id.isNotEmpty() }
        }
    }.getOrDefault(emptyList())
}
