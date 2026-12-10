package app.shilex.android.selfhealth

enum class Level { Ok, Warn, Fail, Skip }

/** One thing looked at. [fix] says what the user (or an allowed repair) can do about it. */
data class Check(val area: String, val name: String, val level: Level, val detail: String, val fix: String = "")

class HealthReport(val checks: List<Check>, val at: Long) {
    val overall: Level
        get() = when {
            checks.any { it.level == Level.Fail } -> Level.Fail
            checks.any { it.level == Level.Warn } -> Level.Warn
            checks.any { it.level == Level.Ok } -> Level.Ok
            else -> Level.Skip
        }

    fun count(l: Level) = checks.count { it.level == l }

    fun text(): String = buildString {
        val head = when (overall) { Level.Ok -> "Health: all good"; Level.Warn -> "Health: needs attention"; Level.Fail -> "Health: PROBLEM"; Level.Skip -> "Health: nothing could be checked" }
        append(head).append(" (${count(Level.Ok)} ok, ${count(Level.Warn)} warnings, ${count(Level.Fail)} problems, ${count(Level.Skip)} skipped)")
        for (c in checks.filter { it.level == Level.Fail } + checks.filter { it.level == Level.Warn }) {
            append("\n").append(if (c.level == Level.Fail) "✗ " else "! ").append("[${c.area}] ${c.name}: ${c.detail}")
            if (c.fix.isNotBlank()) append(" → ${c.fix}")
        }
        val ok = checks.filter { it.level == Level.Ok }
        if (ok.isNotEmpty()) append("\nOK: ").append(ok.joinToString(", ") { it.name })
        val skipped = checks.filter { it.level == Level.Skip }
        if (skipped.isNotEmpty()) append("\nSkipped: ").append(skipped.joinToString(", ") { "${it.name} (${it.detail})" })
    }
}
