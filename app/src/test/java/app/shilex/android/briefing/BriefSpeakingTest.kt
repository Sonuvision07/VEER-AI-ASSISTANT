package app.shilex.android.briefing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BriefSpeakingTest {
    @Test fun plainRemovesMarkdownAndBullets() {
        val said = Briefing.plain("**Good morning!**\n- 9:00 meeting\n* `Call` Ravi\n\n# Done")
        assertEquals("Good morning! 9:00 meeting Call Ravi Done", said)
        assertFalse(said.contains('*'))
    }

    @Test fun missionLine() {
        assertEquals("", Briefing.missionLine(emptyList(), 0))
        assertEquals("Missions ready: Plan channel.", Briefing.missionLine(listOf("Plan channel"), 0))
        assertEquals("2 mission(s) still working.", Briefing.missionLine(emptyList(), 2))
        assertTrue(Briefing.missionLine(listOf("a", "b", "c", "d"), 1).contains("a; b; c"))
        assertFalse(Briefing.missionLine(listOf("a", "b", "c", "d"), 1).contains("; d"))
    }

    @Test fun promptKeepsTheFactsAndForbidsInventing() {
        val p = Briefing.spokenPrompt("Calendar: 9:00 Standup", "Veer")
        assertTrue(p.contains("9:00 Standup"))
        assertTrue(p.contains("Veer"))
        assertTrue(p.contains("do not invent"))
    }

    @Test fun speechIsCutIntoShortParts() {
        val text = (1..30).joinToString(" ") { "Sentence number $it is here." }
        val parts = BriefSpeaker.chunks(text, 100)
        assertTrue(parts.size > 3)
        assertTrue(parts.all { it.length <= 100 })
        assertEquals(text, parts.joinToString(" "))
        assertTrue(BriefSpeaker.chunks("  ").isEmpty())
    }

    @Test fun speaksByItselfOnlyWhenAllowedAndNotSilent() {
        assertTrue(Briefing.shouldSpeak(autoOn = true, ringerNormal = true))
        assertFalse(Briefing.shouldSpeak(autoOn = false, ringerNormal = true))
        assertFalse(Briefing.shouldSpeak(autoOn = true, ringerNormal = false))
    }
}
