package app.shilex.android.security

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Spots a burst of risky or refused requests (for example text planted on a screen steering the assistant) and pauses risky work for a while. */
class Suspicion(private val clock: () -> Long = System::currentTimeMillis) {
    private val risky = ArrayDeque<Long>()
    private val blocked = ArrayDeque<Long>()
    @Volatile private var pausedUntil = 0L

    fun paused(): Boolean = clock() < pausedUntil

    /** Counts one request. Returns true when this one tipped it over and the pause just began. */
    @Synchronized
    fun note(isRisky: Boolean, isBlocked: Boolean): Boolean {
        val now = clock()
        risky.removeAll { now - it > WINDOW_MS }
        blocked.removeAll { now - it > WINDOW_MS }
        if (isRisky) risky.addLast(now)
        if (isBlocked) blocked.addLast(now)
        if (risky.size >= RISKY_LIMIT || blocked.size >= BLOCKED_LIMIT) {
            risky.clear()
            blocked.clear()
            pausedUntil = now + PAUSE_MS
            return true
        }
        return false
    }

    companion object {
        const val WINDOW_MS = 60_000L
        const val PAUSE_MS = 300_000L
        const val RISKY_LIMIT = 6
        const val BLOCKED_LIMIT = 5
        val BLOCKED_CODES = setOf("unknown_tool", "not_allowed", "duplicate", "locked")
    }
}

/** The audit log lines: when, what, how risky, what came out. Never any content, names or messages. */
object AuditRules {
    const val MAX = 600
    const val KEEP = 400
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private fun clean(s: String) = s.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40)

    fun line(at: Long, zone: ZoneId, tool: String, risk: String, status: String, code: String): String =
        "${STAMP.format(Instant.ofEpochMilli(at).atZone(zone))}|${clean(tool)}|${clean(risk)}|${clean(status)}|${clean(code)}"

    fun trim(lines: List<String>): List<String> = if (lines.size > MAX) lines.takeLast(KEEP) else lines

    fun summary(lines: List<String>, count: Int): String {
        if (lines.isEmpty()) return "The audit log is empty."
        val shown = lines.takeLast(count.coerceIn(1, 40)).asReversed().map { l ->
            val p = l.split('|')
            if (p.size < 5) l else "${p[0]}  ${p[1]}  ${p[2]}  ${p[3]}${if (p[4].isNotEmpty()) " (${p[4]})" else ""}"
        }
        return "${lines.size} entries kept; newest first:\n" + shown.joinToString("\n")
    }
}
