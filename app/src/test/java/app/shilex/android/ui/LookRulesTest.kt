package app.shilex.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookRulesTest {
    @Test fun unknownNamesFallBack() {
        assertEquals(LookName.Pearl, LookRules.name(null))
        assertEquals(LookName.Pearl, LookRules.name("junk"))
        assertEquals(LookName.Matrix, LookRules.name("Matrix"))
        assertEquals(LookName.Ivory, LookRules.name("Ivory"))
        assertEquals(LookMode.System, LookRules.mode("???"))
        assertEquals(LookMode.Light, LookRules.mode("Light"))
    }

    @Test fun modeDecidesDark() {
        assertTrue(LookRules.dark(LookMode.System, true))
        assertFalse(LookRules.dark(LookMode.System, false))
        assertTrue(LookRules.dark(LookMode.Dark, false))
        assertFalse(LookRules.dark(LookMode.Light, true))
    }
}
