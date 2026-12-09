package app.shilex.android.workforce

import android.content.Context
import app.shilex.android.agent.Role
import app.shilex.android.data.SealedPrefs

/** Each agent's task history, kept encrypted on the phone (it holds the goal text). */
class AgentLog(context: Context) {
    private val prefs = SealedPrefs(context.applicationContext, "workforce")

    @Synchronized
    fun all(): List<LogEntry> = WorkforceRules.decode(prefs.getString("log", null))

    @Synchronized
    fun add(entry: LogEntry) {
        runCatching { prefs.edit().putString("log", WorkforceRules.encode(all() + entry)).apply() }
    }

    fun forRole(role: Role): List<LogEntry> = all().filter { it.roleId == role.id }

    @Synchronized
    fun clear() { prefs.edit().putString("log", "[]").apply() }
}

/**
 * "Work as the Finance agent": while it is on, the live assistant can use only that agent's tools (and the common ones).
 * It lasts [WorkforceRules.SCOPE_MINUTES] minutes, then everything is allowed again. Held in memory only.
 */
object AgentScope {
    @Volatile private var role: Role? = null
    @Volatile private var until = 0L

    fun set(r: Role?, now: Long = System.currentTimeMillis()) {
        role = r
        until = if (r == null) 0L else now + WorkforceRules.SCOPE_MINUTES * 60_000L
    }

    fun current(now: Long = System.currentTimeMillis()): Role? = role?.takeIf { now < until }

    /** Why [tool] is refused in the current scope, or null when it is allowed. */
    fun refusal(tool: String, now: Long = System.currentTimeMillis()): String? {
        val r = current(now) ?: return null
        if (WorkforceRules.allows(r, tool)) return null
        val title = WorkforceRules.agent(r)?.title ?: r.id
        return "The $title is on, and it may not use $tool. Tell the user plainly. They can say 'normal mode' to switch the agent off."
    }
}
