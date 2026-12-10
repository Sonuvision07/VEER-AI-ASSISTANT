package app.shilex.android.selfhealth

import app.shilex.android.health.MistakeRules
import app.shilex.android.library.LibraryRules
import org.json.JSONArray
import org.json.JSONObject

/** Is the memory database readable and sane? Works on the stored JSON text, so it can be tested with plain strings. */
object MemoryDiag {
    /** [text] null with [present] true means it is stored but could not be opened (lost key or damaged). */
    class Raw(val present: Boolean, val text: String?)

    fun inspect(name: String, raw: Raw, textKey: String, cap: Int): List<Check> {
        if (!raw.present) return listOf(Check("memory", name, Level.Ok, "empty (nothing saved yet)"))
        val text = raw.text ?: return listOf(Check("memory", name, Level.Fail, "stored but cannot be opened (damaged, or the phone's key changed)", "Restore from a backup or the pre-update snapshot in Settings before saving anything new."))
        val arr = try { JSONArray(text) } catch (e: Exception) {
            return listOf(Check("memory", name, Level.Fail, "the stored data is damaged and cannot be read; the app shows it as empty, and the next save would overwrite it", "Restore from a backup or the pre-update snapshot in Settings now."))
        }
        val items = (0 until arr.length()).map { arr.optJSONObject(it) }
        val bad = items.count { it == null || it.optString(textKey).isBlank() }
        val texts = items.filterNotNull().map { it.optString(textKey).trim().lowercase() }.filter { it.isNotEmpty() }
        val dup = texts.size - texts.toSet().size
        val out = ArrayList<Check>()
        val problems = ArrayList<String>()
        if (bad > 0) problems += "$bad broken or empty entries"
        if (dup > 0) problems += "$dup duplicates"
        if (items.size >= cap * 9 / 10) problems += "${items.size} of $cap, nearly full (the oldest are dropped first)"
        out += if (problems.isEmpty()) Check("memory", name, Level.Ok, "${items.size} entries, readable")
        else Check("memory", name, if (bad > 0) Level.Warn else Level.Warn, "${items.size} entries; " + problems.joinToString("; "), if (dup > 0 || bad > 0) "Ask VEER to clean up or forget the broken ones." else "Forget what you no longer need.")
        return out
    }

    fun inspectRoutines(raw: Raw): Check {
        if (!raw.present) return Check("memory", "routines", Level.Ok, "none saved")
        val text = raw.text ?: return Check("memory", "routines", Level.Fail, "stored but cannot be opened", "Restore from a backup.")
        return try {
            val a = JSONArray(text)
            val bad = (0 until a.length()).count { a.optJSONObject(it)?.optJSONArray("steps")?.length().let { n -> n == null || n == 0 } }
            if (bad == 0) Check("memory", "routines", Level.Ok, "${a.length()} routines, readable") else Check("memory", "routines", Level.Warn, "$bad routines have no steps", "Save them again.")
        } catch (e: Exception) {
            Check("memory", "routines", Level.Fail, "the stored routines are damaged", "Restore from a backup.")
        }
    }
}

/** What keeps going wrong, from the failure counters and the log. No message text is ever involved, only tool names and codes. */
object ErrorAnalysis {
    class ToolError(val tool: String, val failed: Int, val total: Int, val topCode: String?, val recent: Boolean) {
        val rate get() = if (total == 0) 0 else failed * 100 / total
    }

    class Report(val tools: List<ToolError>, val warningGroups: List<Pair<String, Int>>, val totalFailures: Int)

    fun analyse(stats: Map<String, MistakeRules.Stat>, warnings: List<String>, now: Long, minRuns: Int = 3): Report {
        val tools = stats.mapNotNull { (tool, s) ->
            val total = s.ok + s.failed
            if (s.failed == 0 || total < minRuns) null
            else ToolError(tool, s.failed, total, MistakeRules.topCode(s), now - s.lastFailAt < 86_400_000L)
        }.sortedWith(compareByDescending<ToolError> { it.recent }.thenByDescending { it.rate }.thenByDescending { it.failed }).take(6)
        // "timeout after 8123 ms" and "timeout after 9004 ms" are one problem.
        val groups = warnings.groupingBy { it.replace(Regex("\\d+"), "#").take(60) }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key to it.value }
        return Report(tools, groups, stats.values.sumOf { it.failed })
    }

    fun text(r: Report): String {
        if (r.tools.isEmpty() && r.warningGroups.isEmpty()) return "No repeating errors found."
        return buildString {
            r.tools.forEach { t ->
                append("• ${t.tool}: failed ${t.failed} of ${t.total} (${t.rate}%)")
                t.topCode?.let { append(", mostly '$it': ").append(MistakeRules.cause(it)).append(" Try: ").append(MistakeRules.fix(it)) }
                if (t.recent) append(" [happened in the last 24 h]")
                append('\n')
            }
            r.warningGroups.forEach { (m, n) -> append("• log warning x$n: $m\n") }
        }.trim()
    }
}

/** A server (the home AI server, the sync server): reachable, quick enough, and has the models that are wanted. */
object ServerRules {
    fun evaluate(name: String, latencyMs: Long?, error: String?, installed: List<String>, wanted: List<String>): List<Check> {
        if (error != null) return listOf(Check("server", name, Level.Fail, "not reachable: $error", "Check the server is on, on the same network (or Tailscale), and the address and token in Settings."))
        val out = ArrayList<Check>()
        out += when {
            latencyMs == null -> Check("server", name, Level.Ok, "reachable")
            latencyMs > 3000 -> Check("server", "$name speed", Level.Warn, "answers slowly ($latencyMs ms)", "Check the network, or whether the server is busy loading a model.")
            else -> Check("server", name, Level.Ok, "answers in $latencyMs ms")
        }
        val have = installed.map { norm(it) }.toSet()
        val missing = wanted.filter { norm(it) !in have }
        if (wanted.isNotEmpty()) out += if (missing.isEmpty()) Check("model", "$name models", Level.Ok, "${wanted.size} wanted models installed")
        else Check("model", "$name models", Level.Fail, "missing on the server: ${missing.joinToString()}", "On the server run: " + missing.joinToString("; ") { "ollama pull $it" })
        return out
    }

    private fun norm(m: String) = m.trim().lowercase().removeSuffix(":latest")
}

/** Several starts in a few minutes, after a crash, means the app is in a loop: do the minimum until it is looked at. */
object CrashLoop {
    const val WINDOW_MS = 5 * 60_000L
    const val STARTS = 3

    fun record(starts: List<Long>, now: Long): List<Long> = (starts + now).takeLast(10)

    fun inLoop(starts: List<Long>, now: Long, crashSaved: Boolean): Boolean =
        crashSaved && starts.count { now - it in 0..WINDOW_MS } >= STARTS
}

object UpdateVerdict {
    enum class State { NoChange, Healthy, Unhealthy }

    fun decide(previousBuild: Int, nowBuild: Int, regressionFailures: Int, healthFailures: Int): State = when {
        previousBuild == nowBuild -> State.NoChange
        regressionFailures > 0 || healthFailures > 0 -> State.Unhealthy
        else -> State.Healthy
    }
}

class RegressionCase(val name: String, val run: () -> Boolean)

class RegressionResult(val passed: List<String>, val failed: List<String>) {
    fun text() = if (failed.isEmpty()) "Regression check: all ${passed.size} cases passed." else "Regression check: ${failed.size} of ${passed.size + failed.size} FAILED: ${failed.joinToString()}."
}

object Regression {
    fun run(cases: List<RegressionCase>): RegressionResult {
        val ok = ArrayList<String>(); val bad = ArrayList<String>()
        for (c in cases) if (runCatching { c.run() }.getOrDefault(false)) ok += c.name else bad += c.name
        return RegressionResult(ok, bad)
    }
}
