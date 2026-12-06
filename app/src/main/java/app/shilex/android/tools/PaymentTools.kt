package app.shilex.android.tools

import android.content.Intent
import android.provider.Settings
import app.shilex.android.payment.PaymentMode
import org.json.JSONObject

/** "Payment mode": makes the phone calm for PhonePe, banking apps and the like. */
object PaymentTools {
    fun all(): List<PhoneTool> = listOf(Mode)

    private object Mode : PhoneTool {
        override val name = "payment_mode"

        override fun declaration() = Schema.function(
            name,
            "Turns payment mode on or off. On: the floating orb and screen control (accessibility) are switched off and remembered " +
                "notifications are cleared, so banking and payment apps (PhonePe, Google Pay) do not warn about screen-reading apps. " +
                "Use when the user says they want to pay, use PhonePe or a banking app, or says 'payment mode'. Off restores the orb.",
            Schema.boolean("on", "true to turn on, false to turn off.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val mode = PaymentMode(host.context)
            if (args.optBoolean("on", true)) return Results.done(mode.enable())
            val (message, openSettings) = mode.disable()
            if (!openSettings) return Results.done(message)
            return host.openApp(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                "Accessibility settings",
                "$message Accessibility settings are opening so the user can switch Jarvis back on.",
            )
        }
    }
}
