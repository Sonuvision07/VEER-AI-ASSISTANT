package app.shilex.android.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditRulesTest {
    @Test fun windowDefaultsAndLimits() {
        assertEquals(0L to 60_000L, EditRules.window(null, null, 60_000))
        assertEquals(5_000L to 20_000L, EditRules.window(5.0, 20.0, 60_000))
        assertEquals(10_000L to 60_000L, EditRules.window(10.0, 900.0, 60_000))
        assertNull(EditRules.window(70.0, null, 60_000))
        assertNull(EditRules.window(10.0, 10.5, 60_000))
        assertNull(EditRules.window(null, null, 0))
    }

    @Test fun speedSnapsToAllowed() {
        assertEquals(1.5f, EditRules.speed(1.4f), 0.001f)
        assertEquals(2f, EditRules.speed(10f), 0.001f)
        assertEquals(0.5f, EditRules.speed(0.1f), 0.001f)
        assertEquals(10_000L, EditRules.outputMs(0, 20_000, 2f))
    }

    @Test fun parsesCaptionsFromNumbersAndClockStrings() {
        val answer = """Sure: [{"start":0.5,"end":1.8,"text":"Hello friends"},{"start":"0:02","end":"0:04.5","text":" aaj ka tip "},
            {"start":5,"end":4,"text":"bad"},{"start":6,"end":7,"text":""}]"""
        val c = EditRules.parseCaptions(answer)
        assertEquals(2, c.size)
        assertEquals(Caption(500, 1800, "Hello friends"), c[0])
        assertEquals(2000L, c[1].startMs)
        assertEquals(4500L, c[1].endMs)
        assertEquals("aaj ka tip", c[1].text)
        assertTrue(EditRules.parseCaptions("no list").isEmpty())
        assertTrue(EditRules.parseCaptions("[broken").isEmpty())
    }

    @Test fun captionTimingFollowsSpeed() {
        val c = listOf(Caption(2000, 4000, "mid"))
        assertEquals("mid", EditRules.captionAt(c, 1_000_000, 2f))
        assertNull(EditRules.captionAt(c, 1_000_000, 1f))
        assertEquals("mid", EditRules.captionAt(c, 2_500_000, 1f))
        assertNull(EditRules.captionAt(c, 4_000_000, 1f))
    }

    @Test fun hookShowsOnlyAtTheStart() {
        assertEquals("Wait for it", EditRules.hookAt("Wait for it", 1_000_000))
        assertNull(EditRules.hookAt("Wait for it", 3_500_000))
        assertNull(EditRules.hookAt("  ", 0))
    }
}
