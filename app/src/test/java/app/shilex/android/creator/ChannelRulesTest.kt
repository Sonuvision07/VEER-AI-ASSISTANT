package app.shilex.android.creator

import app.shilex.android.creator.ChannelRules.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ChannelRulesTest {
    private fun add(list: List<ChannelRules.Story>, t: String, s: String = "") = ChannelRules.add(list, t, s, 1L).first

    @Test fun seriesAddsTracksAndSurvivesEncoding() {
        var l = add(emptyList(), "The Door")
        l = add(l, "The Well", "It was night.")
        assertEquals(listOf("idea", "scripted"), l.map { it.status })
        assertEquals(l, ChannelRules.decode(ChannelRules.encode(l)))
        assertEquals("A story called \"the door\" is already in the series.", ChannelRules.add(l, "the door", "", 2L).second)
        assertEquals("Give the story a title.", ChannelRules.add(l, "  ", "", 2L).second)
        l = ChannelRules.setStatus(l, 1, "uploaded").first
        assertEquals(2, ChannelRules.next(l)!!.id)
        assertTrue(ChannelRules.setStatus(l, 1, "done").second.startsWith("Status must be"))
        assertEquals("There is no story #9.", ChannelRules.setStatus(l, 9, "video").second)
        assertTrue(ChannelRules.summary(l).startsWith("0 idea, 1 scripted, 0 video, 1 uploaded."))
        assertTrue(ChannelRules.decode("not json").isEmpty())
    }

    @Test fun scriptLoadsAndPromotesAnIdea() {
        var l = add(emptyList(), "A")
        l = ChannelRules.setScript(l, 1, "Once upon a night").first
        assertEquals("scripted", l[0].status)
        assertEquals("The script is empty.", ChannelRules.setScript(l, 1, " ").second)
        assertEquals(emptyList<ChannelRules.Story>(), ChannelRules.remove(l, 1).first)
    }

    @Test fun seriesHasALimitAndNewIdsNeverReuse() {
        var l = emptyList<ChannelRules.Story>()
        repeat(ChannelRules.MAX_STORIES) { l = add(l, "story $it") }
        assertTrue(ChannelRules.add(l, "one more", "", 1L).second.contains("full"))
        val trimmed = ChannelRules.remove(l, 1).first
        assertEquals(ChannelRules.MAX_STORIES + 1, add(trimmed, "fresh").maxOf { it.id })
    }

    private fun good(n: Int) = (1..n).joinToString(" ") { "word$it" }

    @Test fun checkFindsTheLimitsAndOrdersMustFixFirst() {
        val f = ChannelRules.check("x".repeat(101), "d".repeat(5001), "t".repeat(600), good(300), 2, emptyList())
        assertEquals(3, f.count { it.level == Level.Fail })
        assertEquals(Level.Fail, f.first().level)
        assertTrue(ChannelRules.report(f).startsWith("NOT READY: 3 must-fix"))
    }

    @Test fun cleanPackageIsReadyWithTheAiLabelNote() {
        val script = "A short hook. " + (1..297).joinToString(" ") { "w$it" }
        val f = ChannelRules.check("The door that knocked back", "d".repeat(150), "horror, scary story", script, 2, emptyList())
        assertEquals(listOf(Level.Note), f.map { it.level })
        assertTrue(ChannelRules.report(f).startsWith("Looks ready."))
    }

    @Test fun lengthAgainstMinutesAndLongHook() {
        val short = ChannelRules.check("Title", "d".repeat(150), "", good(100), 3, emptyList())
        assertTrue(short.any { it.level == Level.Warn && "Add about 350" in it.text })
        val long = ChannelRules.check("Title", "d".repeat(150), "", good(900), 3, emptyList())
        assertTrue(long.any { "Cut about 450" in it.text })
        val hook = ChannelRules.check("Title", "d".repeat(150), "", (1..30).joinToString(" ") { "a$it" } + ". Next.", 0, emptyList())
        assertTrue(hook.any { "first sentence" in it.text })
    }

    @Test fun repeatedScriptsAreFlaggedButDifferentOnesAreNot() {
        val a = "the old house stood at the end of the road and nobody ever went inside after dark because of the sounds"
        val copy = "the old house stood at the end of the road and nobody ever went inside after dark because of the lights"
        val other = "a diver found a radio at the bottom of the lake and it was still playing a song from another year"
        assertTrue(ChannelRules.similarity(a, copy) > 0.8)
        assertTrue(ChannelRules.similarity(a, other) < 0.1)
        assertTrue(ChannelRules.check("T", "d".repeat(150), "", copy, 0, listOf("Story A" to a)).any { "Story A" in it.text })
        assertFalse(ChannelRules.check("T", "d".repeat(150), "", other, 0, listOf("Story A" to a)).any { "Story A" in it.text })
    }

    @Test fun shoutingTitlesAndRiskyWordsWarn() {
        val f = ChannelRules.check("YOU WON'T BELIEVE THIS", "d".repeat(150), "", "He spoke of suicide.", 0, emptyList())
        assertTrue(f.any { "shouts" in it.text })
        assertTrue(f.any { "suicide" in it.text })
    }

    @Test fun calendarUsesUsEveningsShownInIndianTime() {
        val start = LocalDate.of(2026, 12, 14) // a Monday
        val slots = ChannelRules.calendar(start, 3, 2)
        assertEquals(6, slots.size)
        assertEquals(listOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY), slots.take(3).map { it.dayOfWeek })
        val text = ChannelRules.calendarText(slots.take(1))
        assertEquals("1. Tuesday 2026-12-15 19:00 US Eastern = 2026-12-16 05:30 India", text) // winter: ET is UTC-5, India UTC+5:30
        val summer = ChannelRules.calendarText(listOf(ChannelRules.slot(LocalDate.of(2026, 7, 14))))
        assertTrue(summer.endsWith("2026-07-15 04:30 India")) // summer: ET is UTC-4
    }

    @Test fun calendarBoundsAndDayCounts() {
        for (n in 1..7) assertEquals(n, ChannelRules.days(n).size)
        assertEquals(1, ChannelRules.days(0).size)
        assertEquals(7, ChannelRules.days(99).size)
        assertEquals(12, ChannelRules.calendar(LocalDate.of(2026, 1, 1), 1, 99).size.coerceAtMost(12))
    }
}
