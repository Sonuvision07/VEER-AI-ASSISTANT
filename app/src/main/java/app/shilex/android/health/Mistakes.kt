package app.shilex.android.health

import org.json.JSONObject
import java.io.File

/** Pure rules for the mistake log: what a failure code usually means and what to try. No user text is ever stored, only tool names and codes. */
object MistakeRules {
    class Stat(val ok: Int = 0, val failed: Int = 0, val codes: Map<String, Int> = emptyMap(), val lastFailAt: Long = 0)

    private val CAUSES = mapOf(
        "timeout" to ("The tool took too long (slow network, busy phone or a slow site).") to "Try again on better network; for long jobs use a mission.",
        "error" to ("The tool crashed inside the phone.") to "Send the crash report or run self_check; the app log has the class name.",
        "ai_failed" to ("Gemini did not answer (key, quota or network).") to "Run self_check; check the Gemini key and quota; add a backup AI key.",
        "no_key" to ("A needed key is missing.") to "Add the key in Settings.",
        "not_allowed" to ("Screen text was read this turn, so an Allow tap was needed and not given.") to "Say it again after the screen reading is done and tap Allow.",
        "locked" to ("The phone was locked, so the tool was refused.") to "Unlock the phone and ask again.",
        "unknown_tool" to ("The model asked for a tool that does not exist.") to "Rephrase; if it repeats, it is a bug to report.",
        "no_app" to ("Another app did not accept the request.") to "Check the app is installed and signed in.",
        "save_failed" to ("The file could not be saved.") to "Check free storage.",
        "not_found" to ("What was asked for was not found.") to "Give a more exact name.",
        "busy" to ("Too many missions are running.") to "Wait for one to finish or cancel one.",
    )

    fun cause(code: String): String = CAUSES[code]?.first?.first ?: "Unknown reason (code $code)."

    fun fix(code: String): String = CAUSES[code]?.second ?: "Try again; if it keeps failing, run self_check."

    fun rate(s: Stat): Int = if (s.ok + s.failed == 0) 100 else s.ok * 100 / (s.ok + s.failed)

    /** Tools with at least [min] calls, worst first. */
    fun worst(stats: Map<String, Stat>, min: Int = 3, take: Int = 5): List<Pair<String, Stat>> =
        stats.filter { it.value.ok + it.value.failed >= min && it.value.failed > 0 }.toList()
            .sortedWith(compareBy({ rate(it.second) }, { -it.second.failed })).take(take)

    fun topCode(s: Stat): String? = s.codes.maxByOrNull { it.value }?.key

    fun report(stats: Map<String, Stat>): String {
        val total = stats.values.sumOf { it.ok + it.failed }
        if (total == 0) return "No tool calls recorded yet."
        val failed = stats.values.sumOf { it.failed }
        val lines = worst(stats).map { (tool, s) ->
            val code = topCode(s).orEmpty()
            "$tool: ${rate(s)}% worked (${s.failed} failed of ${s.ok + s.failed}). Usual reason: ${cause(code)} Try: ${fix(code)}"
        }
        return "$total tool calls, $failed failed (${100 - failed * 100 / total}% ok).\n" +
            (if (lines.isEmpty()) "No tool fails often enough to worry about." else lines.joinToString("\n"))
    }

    /** Only real outcomes count: done is ok, failed is a failure; questions, permission and tap requests are neither. */
    fun counts(status: String, code: String): Boolean? = when {
        code == "duplicate" || code == "locked" -> null
        status == "done" -> true
        status == "failed" -> false
        else -> null
    }

    fun toJson(stats: Map<String, Stat>): String = JSONObject().also { root ->
        stats.forEach { (tool, s) ->
            root.put(tool, JSONObject().put("ok", s.ok).put("failed", s.failed).put("at", s.lastFailAt)
                .put("codes", JSONObject(s.codes)))
        }
    }.toString()

    fun fromJson(text: String): Map<String, Stat> = runCatching {
        val root = JSONObject(text)
        root.keys().asSequence().associateWith { tool ->
            val o = root.getJSONObject(tool)
            val c = o.optJSONObject("codes") ?: JSONObject()
            Stat(o.optInt("ok"), o.optInt("failed"), c.keys().asSequence().associateWith { c.optInt(it) }, o.optLong("at"))
        }
    }.getOrDefault(emptyMap())

    fun bump(stats: Map<String, Stat>, tool: String, ok: Boolean, code: String, now: Long): Map<String, Stat> {
        val old = stats[tool] ?: Stat()
        val next = if (ok) Stat(old.ok + 1, old.failed, old.codes, old.lastFailAt)
        else Stat(old.ok, old.failed + 1, old.codes + (code.ifEmpty { "unknown" } to (old.codes[code.ifEmpty { "unknown" }] ?: 0) + 1), now)
        return (stats + (tool to next)).let { if (it.size > 200) it.toList().sortedByDescending { p -> p.second.ok + p.second.failed }.take(200).toMap() else it }
    }
}

/** Counters on the phone: per tool, how often it worked and why it failed. Nothing leaves the phone. */
object MistakeLog {
    private const val NAME = "tool_stats.json"
    private val lock = Any()

    fun record(dir: File, tool: String, status: String, code: String, now: Long = System.currentTimeMillis()) {
        val ok = MistakeRules.counts(status, code) ?: return
        synchronized(lock) {
            runCatching {
                val file = File(dir, NAME)
                val stats = MistakeRules.fromJson(if (file.exists()) file.readText() else "")
                file.writeText(MistakeRules.toJson(MistakeRules.bump(stats, tool, ok, code, now)))
            }
        }
    }

    fun load(dir: File): Map<String, MistakeRules.Stat> = synchronized(lock) {
        runCatching { File(dir, NAME).takeIf { it.exists() }?.readText()?.let(MistakeRules::fromJson) }.getOrNull() ?: emptyMap()
    }

    fun clear(dir: File) = synchronized(lock) { File(dir, NAME).delete() }
}
