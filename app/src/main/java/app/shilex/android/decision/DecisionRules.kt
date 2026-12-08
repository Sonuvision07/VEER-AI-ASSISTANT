package app.shilex.android.decision

import app.shilex.android.task.Risk
import java.util.Locale

enum class Tier { Fast, Standard, Deep }
enum class Route { AnswerNow, UseTool, Mission, AskUser }
enum class Ask { None, Tell, Confirm, AllowTap }

class Decision(
    val route: Route,
    val tier: Tier,
    val tools: List<String>,
    val permission: Ask,
    val order: List<String>,
    val reasons: List<String>,
)

/**
 * The assistant's own rules for choosing how to do a request: which model, which tools, in what order, how much effort, when to stop
 * and when to ask the user. Plain rules (not a guess by the model), so they can be tested and they always give the same answer.
 */
object DecisionRules {
    const val MAX_FAILS = 3
    const val MAX_STEPS = 12
    const val MAX_MINUTES = 10

    private val DEEP = Regex("analy[sz]e|compare|strategy|research|report|reason|debug|design|architecture|verify|invest|legal|vishlesh|tulna|rannity|samjha|kyun|why|explain in detail|step by step|plan")
    private val SIMPLE = Regex("alarm|timer|weather|mausam|time|samay|torch|flashlight|volume|battery")
    private val BIG = Regex("research|report|poora|puri|sab kuch|full|pipeline|mission|compare|competitor")
    private val URGENT = Regex("abhi|turant|urgent|\\bnow\\b|jaldi|aaj|today")
    private val TOMORROW = Regex("kal\\b|tomorrow|parso")
    private val SEQUENCE = Regex("pehle|phir|then|uske baad|after that|first")

    private val TOOL_WORDS: List<Pair<Regex, String>> = listOf(
        Regex("alarm") to "set_alarm", Regex("timer") to "set_timer", Regex("weather|mausam") to "get_weather",
        Regex("whatsapp") to "whatsapp_send", Regex("\\bsms\\b|text message") to "sms_send", Regex("\\bcall\\b|phone kar|fone kar") to "call_contact",
        Regex("calendar|meeting|event") to "calendar_add", Regex("remind|yaad dila") to "reminder_set",
        Regex("search|dhund|latest|news|khabar") to "web_search", Regex("deep research|research|report") to "deep_research",
        Regex("photo|picture|tasveer") to "find_photos", Regex("video|short") to "short_make", Regex("invoice|bill banao") to "invoice_make",
        Regex("portfolio|holdings") to "portfolio", Regex("market|nifty|sensex") to "market_report", Regex("yaad rakh|remember") to "remember",
        Regex("\\bpc\\b|computer|laptop") to "pc_command", Regex("e-?mail|mail") to "email_compose",
        Regex("pay\\b|payment|upi|paisa bhej|paise bhej") to "payment_mode", Regex("ticket|book") to "book_tickets",
        Regex("youtube|thumbnail|script") to "creator_pipeline", Regex("naya tool|new tool|skill") to "skill_design",
        Regex("income|expense|kharch|kamai") to "money_report", Regex("trade|stop.?loss") to "trade_risk",
    )

    private fun norm(text: String) = text.lowercase(Locale.ROOT)

    fun tier(text: String, hasMedia: Boolean): Tier {
        val t = norm(text)
        return when {
            DEEP.containsMatchIn(t) || t.length > 400 -> Tier.Deep
            hasMedia -> Tier.Standard
            t.length < 70 && SIMPLE.containsMatchIn(t) -> Tier.Fast
            t.length < 40 -> Tier.Fast
            else -> Tier.Standard
        }
    }

    fun tools(text: String): List<String> {
        val t = norm(text)
        return TOOL_WORDS.filter { it.first.containsMatchIn(t) }.map { it.second }.distinct().take(6)
    }

    fun permission(risks: List<Risk>): Ask = when (risks.maxOrNull()) {
        null, Risk.Low -> Ask.None
        Risk.Medium -> Ask.Tell
        Risk.High -> Ask.Confirm
        Risk.Financial -> Ask.AllowTap
    }

    fun split(text: String): List<String> =
        text.split(Regex("\\n|;|,|\\baur\\b|\\bphir\\b|\\bthen\\b|\\band\\b|\\buske baad\\b", RegexOption.IGNORE_CASE)).map { it.trim() }.filter { it.length >= 3 }.take(6)

    /** Quick, urgent and harmless first; risky last. If the user spelled out an order ("pehle ... phir ..."), their order stays. */
    fun order(tasks: List<String>, riskOf: (String) -> Risk?, userOrder: Boolean): List<String> {
        if (userOrder || tasks.size < 2) return tasks
        fun key(task: String): Int {
            val t = norm(task)
            val urgency = if (URGENT.containsMatchIn(t)) 0 else if (TOMORROW.containsMatchIn(t)) 1 else 2
            val risk = (tools(task).mapNotNull(riskOf).maxOrNull() ?: Risk.Low).ordinal
            return urgency * 10 + risk
        }
        return tasks.withIndex().sortedWith(compareBy({ key(it.value) }, { it.index })).map { it.value }
    }

    fun decide(text: String, hasMedia: Boolean, riskOf: (String) -> Risk?): Decision {
        val t = norm(text)
        val reasons = mutableListOf<String>()
        val tier = tier(text, hasMedia)
        val tools = tools(text)
        val tasks = split(text)
        val permission = permission(tools.mapNotNull(riskOf))
        val big = BIG.containsMatchIn(t) || tasks.size > 3 || (tier == Tier.Deep && t.length > 300)
        val route = when {
            t.trim().length < 6 -> Route.AskUser.also { reasons += "The request is too short to act on." }
            big -> Route.Mission.also { reasons += "It is big or has many parts, so it runs in the background as a mission." }
            tools.isNotEmpty() -> Route.UseTool.also { reasons += "A tool does this directly." }
            else -> Route.AnswerNow.also { reasons += "No tool is needed; answer in the conversation." }
        }
        when (tier) {
            Tier.Deep -> reasons += "Needs careful thinking, so the strongest model (and verification) is worth the time."
            Tier.Fast -> reasons += "Simple, so the fastest model is enough."
            Tier.Standard -> reasons += "A normal model is enough."
        }
        if (permission == Ask.Confirm || permission == Ask.AllowTap) reasons += "It could send, spend or change something, so the user must agree first."
        val ordered = order(tasks, riskOf, SEQUENCE.containsMatchIn(t))
        return Decision(route, tier, tools, permission, ordered, reasons)
    }

    /** Why the work should stop now, or null to go on. */
    fun shouldStop(failStreak: Int, steps: Int, elapsedMs: Long, paused: Boolean, frozen: Boolean): String? = when {
        frozen -> "The emergency stop is on."
        paused -> "Risky actions are paused after unusual activity."
        failStreak >= MAX_FAILS -> "The same action failed $MAX_FAILS times in a row."
        steps >= MAX_STEPS -> "It has taken $MAX_STEPS steps without finishing."
        elapsedMs > MAX_MINUTES * 60_000L -> "It has run for more than $MAX_MINUTES minutes."
        else -> null
    }

    fun render(d: Decision): String = buildString {
        append("Decision\n")
        append("• Way: ${when (d.route) { Route.AnswerNow -> "answer in the conversation"; Route.UseTool -> "use a tool"; Route.Mission -> "run as a background mission (mission_start / deep_research)"; Route.AskUser -> "ask the user what they mean" }}\n")
        append("• Model: ${when (d.tier) { Tier.Fast -> "fast (flash-lite)"; Tier.Standard -> "standard (flash)"; Tier.Deep -> "deep (pro, then verify the result with verify_fact or think_hard)" }}\n")
        append("• Effort: ${if (d.route == Route.Mission || d.tier == Tier.Deep) "high, may take minutes; tell the user it is running" else "low, answer now"}\n")
        if (d.tools.isNotEmpty()) append("• Tools likely: ${d.tools.joinToString()}\n")
        if (d.order.size > 1) append("• Order: " + d.order.mapIndexed { i, s -> "${i + 1}) $s" }.joinToString("  ") + "\n")
        append("• Permission: ${when (d.permission) { Ask.None -> "none needed"; Ask.Tell -> "no question needed, but say what you are doing"; Ask.Confirm -> "read it back and wait for a clear yes before doing it"; Ask.AllowTap -> "money is involved: the user must tap Allow or Pay themselves" }}\n")
        append("• Stop when: the same action fails $MAX_FAILS times, it passes $MAX_STEPS steps or $MAX_MINUTES minutes, the user says stop, or an emergency stop or pause is on. Then say plainly why and what you tried.\n")
        append("Why: ${d.reasons.joinToString(" ")}")
    }
}
