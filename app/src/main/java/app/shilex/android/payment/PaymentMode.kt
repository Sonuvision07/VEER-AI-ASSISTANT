package app.shilex.android.payment

import android.content.Context
import app.shilex.android.control.ControlService
import app.shilex.android.data.Settings
import app.shilex.android.notify.NotificationWatch
import app.shilex.android.orb.FloatingOrb

/** What the payment mode did, in words for the user. Pure, so it is unit-tested. */
object PaymentRules {
    fun turnedOn(orbWasOn: Boolean, accessibilityWasOn: Boolean): String {
        val done = buildList {
            if (orbWasOn) add("floating orb is off")
            if (accessibilityWasOn) add("screen control (accessibility) is off")
            add("remembered notifications were cleared")
        }
        return "Payment mode is on: " + done.joinToString(", ") + ". Open your payment app now. " +
            "Say 'payment mode off' when you are done."
    }

    fun turnedOff(orbRestored: Boolean, accessibilityWasOn: Boolean): String =
        "Payment mode is off." + (if (orbRestored) " The floating orb is back." else "") +
            (if (accessibilityWasOn) " Screen control must be turned on again by you in Accessibility settings (Android does not let an app do that itself)." else "")
}

/**
 * One switch for using payment apps: banking apps warn when a screen-reading or overlay app is active.
 * It turns off the floating orb and screen control, and remembers what to bring back.
 */
class PaymentMode(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("payment_mode", Context.MODE_PRIVATE)
    private val settings = Settings(app)

    val on: Boolean get() = prefs.getBoolean("on", false)

    fun enable(): String {
        if (on) return "Payment mode is already on."
        val orbWas = settings.floatingOrb
        val accessibilityWas = ControlService.instance != null
        prefs.edit().putBoolean("on", true).putBoolean("orb", orbWas).putBoolean("acc", accessibilityWas).apply()
        if (orbWas) {
            settings.floatingOrb = false
            FloatingOrb.sync(app)
        }
        runCatching { ControlService.instance?.disableSelf() }
        NotificationWatch.clear()
        return PaymentRules.turnedOn(orbWas, accessibilityWas)
    }

    /** Returns the words for the user and whether the accessibility settings should now be opened. */
    fun disable(): Pair<String, Boolean> {
        if (!on) return "Payment mode was not on." to false
        val orb = prefs.getBoolean("orb", false)
        val acc = prefs.getBoolean("acc", false)
        prefs.edit().putBoolean("on", false).apply()
        if (orb) {
            settings.floatingOrb = true
            FloatingOrb.sync(app)
        }
        return PaymentRules.turnedOff(orb, acc) to acc
    }
}
