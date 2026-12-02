package app.shilex.android.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPermissionPolicyTest {
    @Test
    fun lowAndMediumCapabilitiesMayRunWithoutExtraConsentMetadata() {
        assertTrue(ActionPermissionPolicy.mayRun(Capability("read", "Read", Risk.Low)))
        assertTrue(ActionPermissionPolicy.mayRun(Capability("tap", "Tap", Risk.Medium)))
    }

    @Test
    fun highImpactAutomaticActionFailsClosed() {
        assertFalse(ActionPermissionPolicy.mayRun(Capability("send", "Send", Risk.High)))
        assertFalse(ActionPermissionPolicy.mayRun(Capability("pay", "Pay", Risk.Financial)))
    }

    @Test
    fun externalHandoffRequiresUserToFinishInAnotherApp() {
        val valid = Capability(
            "message", "Message", Risk.High, Finish.User,
            authorization = AuthorizationMode.ExternalConfirmation,
        )
        val invalid = valid.copy(finish = Finish.Phone)
        assertTrue(ActionPermissionPolicy.mayRun(valid))
        assertFalse(ActionPermissionPolicy.mayRun(invalid))
    }

    @Test
    fun spokenConsentIsOnlyForPhoneCompletedActions() {
        val valid = Capability(
            "reply_send", "Send reply", Risk.High,
            authorization = AuthorizationMode.SpokenConfirmation,
        )
        assertTrue(ActionPermissionPolicy.mayRun(valid))
        assertFalse(ActionPermissionPolicy.mayRun(valid.copy(finish = Finish.User)))
    }

    @Test
    fun hybridConsentSupportsCallDialerHandoffAndLockedScreenConfirmation() {
        val call = Capabilities.of("call_contact")!!
        assertEquals(AuthorizationMode.HybridConfirmation, call.authorization)
        assertTrue(ActionPermissionPolicy.mayRun(call))
    }

    @Test
    fun everyRegisteredHighImpactCapabilityHasAnExplicitConsentPath() {
        val all = Capabilities.tools.mapNotNull(Capabilities::of)
        assertEquals(emptyList<String>(), ActionPermissionPolicy.unprotectedHighImpact(all))
    }
}
