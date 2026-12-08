package app.shilex.android.tools

import app.shilex.android.security.AuditLog
import app.shilex.android.security.AuditRules
import app.shilex.android.security.EmergencyStop
import org.json.JSONObject

/** Safety tools: read the audit log, and the voice route to the emergency stop. Turning it off again is only possible on the Settings screen. */
object GuardTools {
    fun all(): List<PhoneTool> = listOf(Audit, Stop)

    private object Audit : PhoneTool {
        override val name = "audit_log"

        override fun declaration() = Schema.function(
            name,
            "Shows the audit log: when each tool ran, how risky it was and whether it worked, was refused or needed approval. No message text is in it. Use for \"kya kya kiya\", \"koi suspicious activity\".",
            Schema.integer("count", "How many recent entries, default 15."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            Results.done(AuditRules.summary(AuditLog.read(host.context), args.optInt("count", 15)))
    }

    private object Stop : PhoneTool {
        override val name = "emergency_stop"

        override fun declaration() = Schema.function(
            name,
            "EMERGENCY STOP: cancels running missions, stops the conversation and refuses every action until the user taps Resume in Settings. Use when the user says emergency stop, sab band karo, stop everything.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            EmergencyStop.activate(host.context)
            return Results.done("Everything is stopped and all actions are blocked. Tell the user: to start again, tap Resume in Settings, Security. It can't be done by voice.")
        }
    }
}
