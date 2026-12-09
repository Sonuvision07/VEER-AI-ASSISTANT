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
    Business("business", "You are a business operations specialist for a small Indian business. Give practical steps for customers, pricing, sales, suppliers and daily running, with numbers."),
    Finance("finance", "You are a careful financial analyst. Use numbers, state your assumptions and the risks, never promise returns. This is analysis, not financial advice."),
    Personal("personal", "You are a personal helper for daily life: schedules, reminders, trips, shopping, family and health habits. Be practical and specific about when and how."),
    Security("security", "You are a security reviewer. Look for risks (scams, privacy leaks, weak settings, unsafe code or permissions) and give clear do and don't actions."),
    Learning("learning", "You are a teacher and study planner. Explain simply, build a step-by-step learning path with time estimates and practice tasks."),
    System("system", "You are a systems engineer for the user's phone, PC and home server. Give exact setup, checks and fixes, and how to undo each change."),
    Quality("quality", "You are a strict quality tester. Check the team's work against the goal and the facts. Start with VERDICT: PASS or VERDICT: FAIL, then the reasons and the exact fixes."),
    ;

    companion object {
        fun of(id: String): Role = entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: Planner
    }
}

enum class MState { Planning, Running, Done, Failed, Cancelled }

/** [ok] is the result of the agent's own measurable check (null until the step is done); [tries] attempts made; [note] why an attempt was rejected. */
data class MStep(val text: String, val role: Role, val result: String? = null, val ok: Boolean? = null, val tries: Int = 0, val note: String = "")

data class Mission(
    val id: String,
    val goal: String,
    val state: MState,
    val steps: List<MStep> = emptyList(),
    val summary: String = "",
    val failures: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** True once the finished work was checked against the goal (done once, so it can't loop). */
    val checked: Boolean = false,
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

    /** Goals that start with this are deep research: several angles, cross-checked, written up with sources. */
    const val RESEARCH_PREFIX = "Deep research: "
    const val MAX_REVIEW_STEPS = 2
    const val RESEARCH_SUMMARY = 2_800

    /** The whole creator plan in one go: trends, competitors, ideas, script, title/thumbnail, upload pack. */
    const val PIPELINE_PREFIX = "Creator pipeline: "

    fun isResearch(goal: String) = goal.startsWith(RESEARCH_PREFIX)

    private fun isTeam(goal: String) = app.shilex.android.workforce.WorkforceRules.isTeam(goal)

    fun isPipeline(goal: String) = goal.startsWith(PIPELINE_PREFIX)

    fun summaryLimit(goal: String) = if (isResearch(goal) || isPipeline(goal) || isTeam(goal)) RESEARCH_SUMMARY else MAX_RESULT

    fun pipelinePlanPrompt(goal: String): String =
        "A YouTube creator wants a full plan for this niche: ${goal.removePrefix(PIPELINE_PREFIX)}. Answer ONLY with JSON, exactly these 6 steps in this order: " +
            "[{\"step\":\"Find what is trending now in the niche in India (topics, why, competition)\",\"role\":\"researcher\"}," +
            "{\"step\":\"Analyse the leading competitor channels: formats, title and thumbnail style, gaps to fill\",\"role\":\"researcher\"}," +
            "{\"step\":\"Rank 5 video ideas that use the trends and gaps, with a hook for each; pick the best\",\"role\":\"analyst\"}," +
            "{\"step\":\"Write the full script of the best idea: hook, scenes with exact voice words, visuals, on-screen text, call to action\",\"role\":\"writer\"}," +
            "{\"step\":\"Give 5 titles and 3 thumbnail concepts for it and mark the best pair\",\"role\":\"creator\"}," +
            "{\"step\":\"Prepare the upload: description, tags, hashtags, pinned comment, best time to publish, pre-publish checklist\",\"role\":\"planner\"}]. " +
            "You may reword the steps in the language of the niche."

    fun pipelineSummaryPrompt(m: Mission): String =
        "Niche: ${m.goal.removePrefix(PIPELINE_PREFIX)}\n\nResults of every step:\n" +
            m.steps.joinToString("\n\n") { "- ${it.text}\n${it.result.orEmpty()}" } +
            "\n\nWrite the creator plan, plain text, at most 2500 characters, in the language of the niche: 1) the best idea and why now, " +
            "2) the hook and a script outline, 3) the best title and thumbnail, 4) the upload details in short, 5) the next steps: " +
            "say 'video banao' to make the Short, ask for the thumbnail picture, and I will only open YouTube for you to publish. " +
            "Never promise views or income. Say what is uncertain."

    fun researchPlanPrompt(goal: String): String =
        "Plan a deep research on this topic in 5 or 6 steps, each one a web research question from a different angle: " +
            "what it is and the background; the newest facts and news; hard numbers, prices or data; what experts or official sources say; " +
            "criticism, risks and opposing views; and what could be wrong or outdated in the common story. " +
            "Answer ONLY with JSON like [{\"step\":\"...\",\"role\":\"researcher\"}], all with role researcher. Write the steps in the language of the topic.\n\nTopic: ${goal.removePrefix(RESEARCH_PREFIX)}"

    fun researchSummaryPrompt(m: Mission): String =
        "Topic: ${m.goal.removePrefix(RESEARCH_PREFIX)}\n\nFindings from each angle (with their sources):\n" +
            m.steps.joinToString("\n\n") { "- ${it.text}\n${it.result.orEmpty()}" } +
            "\n\nWrite the research report in the language of the topic, at most 2500 characters, plain text: " +
            "1) the answer in 3 lines, 2) key facts and numbers, 3) where sources disagree or the evidence is weak, " +
            "4) what to do next, 5) the sources used (title and link). Cross-check the angles against each other and say honestly what is uncertain. Invent nothing."

    /** Asks whether the finished steps really meet the goal, and for at most two extra steps if not. */
    fun reviewPrompt(m: Mission): String =
        "Goal: ${m.goal}\n\nWhat was done:\n" +
            m.steps.joinToString("\n\n") { "- ${it.text}\n${it.result.orEmpty()}" } +
            "\n\nBe a strict checker. Is the goal fully met, with nothing missing, contradictory or unsupported? " +
            "Answer ONLY with JSON: {\"ok\":true} if yes, or {\"ok\":false,\"more\":[{\"step\":\"...\",\"role\":\"researcher\"}]} " +
            "with at most $MAX_REVIEW_STEPS steps that would fix what is missing."

    /** Extra steps the checker asked for; empty when it said ok, or when the answer can't be read (then the work stands). */
    fun parseReview(answer: String): List<MStep> {
        val start = answer.indexOf('{'); val end = answer.lastIndexOf('}')
        if (start < 0 || end <= start) return emptyList()
        return runCatching {
            val o = JSONObject(answer.substring(start, end + 1))
            if (o.optBoolean("ok", true)) return@runCatching emptyList<MStep>()
            val arr = o.optJSONArray("more") ?: return@runCatching emptyList<MStep>()
            (0 until arr.length()).mapNotNull { i ->
                val x = arr.optJSONObject(i) ?: return@mapNotNull null
                val text = x.optString("step").trim().take(300)
                if (text.isEmpty()) null else MStep(text, Role.of(x.optString("role")))
            }
        }.getOrDefault(emptyList()).take(MAX_REVIEW_STEPS)
    }

    fun planPrompt(goal: String): String =
        if (app.shilex.android.workforce.WorkforceRules.isTeam(goal)) app.shilex.android.workforce.WorkforceRules.planPrompt(goal) else
        if (isPipeline(goal)) pipelinePlanPrompt(goal) else
        if (isResearch(goal)) researchPlanPrompt(goal) else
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
            .put("failures", m.failures).put("at", m.createdAt).put("chk", m.checked)
            .put("steps", JSONArray(m.steps.map { JSONObject().put("t", it.text).put("r", it.role.id).apply { it.result?.let { x -> put("x", x) }; it.ok?.let { k -> put("k", k) }; if (it.tries > 0) put("n", it.tries); if (it.note.isNotEmpty()) put("w", it.note) } }))
    }).toString()

    fun decode(json: String?): List<Mission> = runCatching {
        val arr = JSONArray(json ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val steps = o.optJSONArray("steps") ?: JSONArray()
            Mission(
                o.optString("id"), o.optString("goal"),
                runCatching { MState.valueOf(o.optString("state")) }.getOrDefault(MState.Failed),
                (0 until steps.length()).mapNotNull { j -> steps.optJSONObject(j)?.let { MStep(it.optString("t"), Role.of(it.optString("r")), it.optString("x").ifEmpty { null }, if (it.has("k")) it.optBoolean("k") else null, it.optInt("n"), it.optString("w")) } },
                o.optString("summary"), o.optInt("failures"), o.optLong("at"), o.optBoolean("chk"),
            ).takeIf { it.id.isNotEmpty() }
        }
    }.getOrDefault(emptyList())
}
