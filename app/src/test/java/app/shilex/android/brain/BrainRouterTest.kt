package app.shilex.android.brain

import app.shilex.android.brain.router.BrainRouter
import app.shilex.android.brain.router.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainRouterTest {
    @Test fun sumsAreAnsweredLocally() {
        assertEquals("100", BrainRouter.calculate("25 * 4"))
        assertEquals("100", BrainRouter.calculate("25 x 4 kitna hota hai"))
        assertEquals("300", BrainRouter.calculate("15% of 2000"))
        assertEquals("12", BrainRouter.calculate("sqrt(144)"))
        assertEquals("7", BrainRouter.calculate("what is 3 plus 4"))
        assertEquals("1000", BrainRouter.calculate("calculate 1,000 + 0"))
        assertNull(BrainRouter.calculate("5 divided by 0"))
    }

    @Test fun nonSumsAreNotCalculated() {
        assertNull(BrainRouter.calculate("call 98765-43210"))
        assertNull(BrainRouter.calculate("open youtube"))
        assertNull(BrainRouter.calculate("5"))
        assertNull(BrainRouter.calculate("2 minute baad chai"))
        assertNull(BrainRouter.calculate("what is the capital of France 2 3"))
    }

    @Test fun remindersAreParsed() {
        val a = BrainRouter.reminder("10 minute baad chai band karne ki yaad dilana")!!
        assertEquals(10, a.inMinutes); assertEquals("chai band karne", a.what)
        val b = BrainRouter.reminder("remind me to call mom in 2 hours")!!
        assertEquals(120, b.inMinutes); assertEquals("call mom", b.what)
        assertNull(BrainRouter.reminder("remind me to call mom"))
        assertNull(BrainRouter.reminder("10 minute baad chai"))
        assertNull(BrainRouter.reminder("remind me in 99999 minutes"))
    }

    @Test fun everyKindGoesToItsEngine() {
        assertEquals(Route.Calculator, BrainRouter.route("12 * 12"))
        assertEquals(Route.Reminder, BrainRouter.route("5 minute baad doodh ki yaad dilao"))
        assertEquals(Route.Memory, BrainRouter.route("maine kal kya bataya tha"))
        assertEquals(Route.Chat, BrainRouter.route("kaise ho"))
        assertEquals(Route.Coding, BrainRouter.route("python function likho jo list sort kare"))
        assertEquals(Route.Research, BrainRouter.route("latest AI news batao"))
        assertEquals(Route.Knowledge, BrainRouter.route("mere notes me GST kya hai"))
        assertEquals(Route.Planning, BrainRouter.route("shop kholne ka plan banao"))
        assertEquals(Route.Reasoning, BrainRouter.route("compare these two offers"))
        assertFalse(Route.Calculator.needsModel)
        assertFalse(Route.Reminder.needsModel)
        assertTrue(Route.Chat.needsModel)
    }
}
