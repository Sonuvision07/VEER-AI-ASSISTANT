package app.shilex.android.payment

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentRulesTest {
    @Test fun onMessageNamesWhatWasSwitchedOff() {
        val all = PaymentRules.turnedOn(orbWasOn = true, accessibilityWasOn = true)
        assertTrue(all.contains("floating orb is off") && all.contains("accessibility") && all.contains("payment mode off"))
        val none = PaymentRules.turnedOn(orbWasOn = false, accessibilityWasOn = false)
        assertFalse(none.contains("floating orb"))
        assertTrue(none.contains("notifications were cleared"))
    }

    @Test fun offMessageIsHonestAboutAccessibility() {
        val text = PaymentRules.turnedOff(orbRestored = true, accessibilityWasOn = true)
        assertTrue(text.contains("orb is back"))
        assertTrue(text.contains("turned on again by you"))
        assertFalse(PaymentRules.turnedOff(false, false).contains("Accessibility"))
    }
}
