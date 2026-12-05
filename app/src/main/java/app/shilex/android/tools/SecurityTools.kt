package app.shilex.android.tools

import app.shilex.android.security.ScamCheck
import app.shilex.android.security.SecurityScan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Helps the user stay safe: is this message or link a scam, and is this phone set up safely. */
object SecurityTools {
    fun all(): List<PhoneTool> = listOf(ScamCheckTool, SecurityCheckTool)

    private object ScamCheckTool : PhoneTool {
        override val name = "scam_check"

        override fun declaration() = Schema.function(
            name,
            "Checks a message or link the user got (SMS, WhatsApp, email) for signs of a scam or phishing. " +
                "Use when they say \\"ye message asli hai?\\" or read out a suspicious link.",
            Schema.string("text", "The message or link, as the user read it out or pasted it.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val text = args.text("text").take(2000).ifEmpty { return Results.failed("no_text", "Ask them to read out or paste the message.") }
            return Results.done(ScamCheck.describe(ScamCheck.assess(text)) + "\nSay it in a few short lines, warmly. It is a rule-of-thumb check, not proof.")
        }
    }

    private object SecurityCheckTool : PhoneTool {
        override val name = "security_check"

        override fun declaration() = Schema.function(
            name,
            "A check-up of this phone's safety: screen lock, security update, accessibility apps, and apps with risky permissions.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject =
            Results.done(withContext(Dispatchers.IO) { SecurityScan.run(host.context) })
    }
}
