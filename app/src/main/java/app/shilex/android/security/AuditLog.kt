package app.shilex.android.security

import android.content.Context
import java.io.File
import java.time.ZoneId

/** A private, plain list of what the assistant did and what was refused. No message text, names or screen content. */
object AuditLog {
    private const val NAME = "audit.log"
    private val lock = Any()

    fun record(context: Context, tool: String, risk: String, status: String, code: String) =
        append(context, AuditRules.line(System.currentTimeMillis(), ZoneId.systemDefault(), tool, risk, status, code))

    /** Something that is not a tool call: emergency_stop, app_unlock_failed, suspicious_pause, resume. */
    fun event(context: Context, what: String) = record(context, what, "event", "-", "")

    fun read(context: Context): List<String> = synchronized(lock) {
        runCatching { File(context.filesDir, NAME).takeIf { it.exists() }?.readLines() }.getOrNull() ?: emptyList()
    }

    private fun append(context: Context, line: String) = synchronized(lock) {
        runCatching {
            val file = File(context.filesDir, NAME)
            file.appendText(line + "\n")
            val lines = file.readLines()
            if (lines.size > AuditRules.MAX) file.writeText(AuditRules.trim(lines).joinToString("\n") + "\n")
        }
        Unit
    }
}
