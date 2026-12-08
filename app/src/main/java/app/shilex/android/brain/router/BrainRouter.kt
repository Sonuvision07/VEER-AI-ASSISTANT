package app.shilex.android.brain.router

import app.shilex.android.skills.SkillMath
import java.time.LocalDateTime
import java.util.Locale

/** What kind of job a request is. Each kind goes to the cheapest engine that does it well. */
enum class Route(val engine: String) {
    Calculator("Local calculation engine (no model)"),
    Reminder("Local task engine (no model)"),
    Memory("Memory engine"),
    Knowledge("Knowledge engine (answers only from saved knowledge)"),
    Chat("Small local model"),
    Coding("Coding model"),
    Research("Research agent (live web when an external AI is allowed, else the big local model)"),
    Planning("Planning brain (big local model)"),
    Reasoning("Reasoning brain (big local model)");

    /** Only these two answer without any model at all. */
    val needsModel: Boolean get() = this != Calculator && this != Reminder
}

class ParsedReminder(val what: String, val inMinutes: Int)

/**
 * Recognises the kind of a request before any model runs, so a sum never wakes a 14B model.
 * Pure and deterministic (unit-tested). When unsure it answers Chat, the small model, never a guess that acts.
 */
object BrainRouter {
    private val TIME = Regex("""(?:\bin\s+)?(?<!\d)(\d{1,5})\s*(minutes?|mins?|hours?|hrs?|ghante|ghanta|ghantay|minute|min)\b\s*(?:baad|bad|me|mein|later)?""")
    private val REMIND = Regex("""remind me|reminder|yaad dila|याद दिला|yaad dilao|yaad dilana""")
    private val FILLER_WORDS = setOf("calculate", "calc", "what", "is", "whats", "kya", "hai", "kitna", "kitne", "hota", "hoga", "hain", "the", "of", "answer", "batao", "bata", "do", "plus", "minus", "times", "into", "multiplied", "by", "divided", "x", "percent", "ka", "ki", "please", "tell", "me", "find", "equals", "equal", "to", "jodo", "ghatao", "guna", "bhag")
    private val CODING = Regex("""\b(code|coding|function|python|kotlin|java|javascript|typescript|bug|compile|script|sql|regex|html|css|stack ?trace|exception|program|algorithm|git)\b|कोड|प्रोग्राम""")
    private val RESEARCH = Regex("""research|latest|news|trending|current (price|rate)|aaj ka (rate|bhav)|market (size|trend)|competitor|खोज""")
    private val PLAN = Regex("""\bplan\b|steps|kaise karu|roadmap|schedule banao|yojana|योजना""")
    private val MEMORY = Regex("""yaad|remember|pehle (maine|humne)|kya bataya tha|last time|maine kab|mera naam|याद""")
    private val KNOWLEDGE = Regex("""meri knowledge|mere notes|notes me|document me|verified|source se|saved knowledge""")
    private val DEEP = Regex("""analy[sz]e|compare|strategy|reason|design|explain in detail|step by step|\bwhy\b|kyun|vishlesh|tulna""")

    fun route(text: String, now: LocalDateTime = LocalDateTime.now()): Route {
        val t = text.lowercase(Locale.ROOT).trim()
        return when {
            reminder(t, now) != null -> Route.Reminder
            calculate(t) != null -> Route.Calculator
            CODING.containsMatchIn(t) -> Route.Coding
            KNOWLEDGE.containsMatchIn(t) -> Route.Knowledge
            RESEARCH.containsMatchIn(t) -> Route.Research
            MEMORY.containsMatchIn(t) -> Route.Memory
            PLAN.containsMatchIn(t) -> Route.Planning
            DEEP.containsMatchIn(t) || t.length > 300 -> Route.Reasoning
            else -> Route.Chat
        }
    }

    /** "10 minute baad chai band karne ki yaad dilana" -> chai band karne in 10 minutes. Null when no clear delay is given. */
    @Suppress("UNUSED_PARAMETER")
    fun reminder(text: String, now: LocalDateTime = LocalDateTime.now()): ParsedReminder? {
        val t = text.lowercase(Locale.ROOT).trim()
        if (!REMIND.containsMatchIn(t)) return null
        val m = TIME.find(t) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val hours = m.groupValues[2].startsWith("h") || m.groupValues[2].startsWith("g")
        val minutes = if (hours) n * 60 else n
        if (minutes !in 1..(7 * 24 * 60)) return null
        val what = t.replace(TIME, " ")
            .replace(Regex("""remind me( to)?|reminder( set)?( kar(o|do))?|yaad dila(na|o|do|dena)?( do)?|याद दिला\S*|\bmujhe\b|\bplease\b|\bki\b|\bke liye\b|\bto\b"""), " ")
            .replace(Regex("""\s+"""), " ").trim().trim(',', '.', '?')
        return ParsedReminder(what.ifEmpty { "Reminder" }, minutes)
    }

    /** The answer to a plain sum ("25 * 4", "15% of 2000", "sqrt(144)"), or null when the text isn't only a sum. */
    fun calculate(text: String): String? {
        var t = text.lowercase(Locale.ROOT).replace(",", "").replace("×", "*").replace("÷", "/").replace("=", " ").replace("?", " ").trim()
        if (t.length > 120) return null
        t = t.replace(Regex("""(\d)\s*x\s*(\d)"""), "$1*$2")
        t = t.replace(Regex("""(\d+(?:\.\d+)?)\s*(?:%|percent)\s*(?:of|ka)\s*(\d+(?:\.\d+)?)"""), "($1/100*$2)")
        t = t.replace(" plus ", "+").replace(" minus ", "-").replace(" times ", "*").replace(" into ", "*")
            .replace(" multiplied by ", "*").replace(" divided by ", "/").replace(" guna ", "*")
        val words = Regex("""[a-z]+""").findAll(t).map { it.value }.toList()
        if (words.any { it !in FILLER_WORDS && it !in SkillMath.FUNCTIONS }) return null
        val expr = t.replace(Regex("""[a-z]+(?![a-z]*\()"""), " ").replace(Regex("""\s+"""), "").ifEmpty { return null }
        if (!expr.any { it.isDigit() } || !expr.any { it in "+-*/^%" } && !expr.contains("(")) return null
        // Two or more numbers or one function: keeps a phone number or a lone digit from being "calculated".
        if (Regex("""\d+(?:\.\d+)?""").findAll(expr).count() < 2 && SkillMath.FUNCTIONS.none { expr.contains(it) }) return null
        if (Regex("""\d+-\d+-\d+|\d{7,}""").containsMatchIn(expr)) return null
        return try {
            SkillMath.format(SkillMath.eval(expr, emptyMap()), "plain")
        } catch (e: SkillMath.MathError) {
            null
        }
    }
}
