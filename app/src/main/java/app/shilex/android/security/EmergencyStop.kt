package app.shilex.android.security

import android.content.Context
import app.shilex.android.agent.MissionRunner
import app.shilex.android.assistant.VoiceSession

/**
 * The big red button. While it is on, every tool is refused and background missions do not run. Only the Resume button on the
 * Settings screen turns it off, never a spoken request, so planted text can't undo it.
 */
object EmergencyStop {
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun frozen(context: Context): Boolean = prefs(context).getBoolean("frozen", false)

    fun activate(context: Context) {
        prefs(context).edit().putBoolean("frozen", true).apply()
        runCatching {
            val runner = MissionRunner(context)
            runner.all().filter { it.active }.forEach { runner.cancel(it.id) }
        }
        runCatching { VoiceSession.get(context).stop("Emergency stop") }
        AuditLog.event(context, "emergency_stop")
    }

    fun resume(context: Context) {
        prefs(context).edit().putBoolean("frozen", false).apply()
        AuditLog.event(context, "resume")
    }
}
