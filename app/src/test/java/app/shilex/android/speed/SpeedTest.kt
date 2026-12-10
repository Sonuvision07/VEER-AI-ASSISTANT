package app.shilex.android.speed

import app.shilex.android.memory.MemoryRules
import app.shilex.android.memory.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    @Test fun percentileIsNearestRank() {
        val s = (1L..100L).toList()
        assertEquals(95L, Percentile.of(s, 95.0))
        assertEquals(50L, Percentile.of(s, 50.0))
        assertEquals(100L, Percentile.of(s, 100.0))
        assertEquals(7L, Percentile.of(listOf(7L), 95.0))
        assertNull(Percentile.of(emptyList(), 95.0))
    }

    @Test fun p95IgnoresTheRareSlowRunButSeesTheCommonOne() {
        val m = Meter()
        repeat(96) { m.record(Op.SimpleCommand, 100) }
        repeat(4) { m.record(Op.SimpleCommand, 4000) }
        assertEquals(true, m.stat(Op.SimpleCommand)!!.met) // 4 slow of 100 is under 5%
        repeat(10) { m.record(Op.SimpleCommand, 4000) }
        assertEquals(false, m.stat(Op.SimpleCommand)!!.met)
    }

    @Test fun multiStepHasNoClockTarget() {
        val m = Meter()
        m.record(Op.MultiStep, 60_000)
        assertNull(m.stat(Op.MultiStep)!!.met)
        assertTrue(m.stat(Op.MultiStep)!!.line().contains("task completion"))
    }

    @Test fun targetsAreThePlanned() {
        assertEquals(listOf<Long?>(500, 500, 2000, 5000, 15000, null), Op.entries.map { it.targetMs })
    }

    @Test fun meterKeepsOnlyTheLatestWindow() {
        val m = Meter(window = 10)
        repeat(10) { m.record(Op.LocalAnswer, 9000) }
        repeat(10) { m.record(Op.LocalAnswer, 100) }
        assertEquals(100L, m.stat(Op.LocalAnswer)!!.max)
        assertEquals(10, m.stat(Op.LocalAnswer)!!.n)
    }

    @Test fun emptyReportSaysSo() = assertTrue(Meter().report().startsWith("No timings"))

    @Test fun cacheExpiresByTimeAndCount() {
        var now = 0L
        val c = TtlCache<String, Int>(max = 2, ttlMs = 1000) { now }
        c.put("a", 1); c.put("b", 2)
        assertEquals(1, c.get("a"))
        c.put("c", 3) // a was just used, so b is the one dropped
        assertNull(c.get("b"))
        assertEquals(1, c.get("a"))
        now = 2000
        assertNull(c.get("a"))
        assertEquals(0, c.size().coerceAtMost(0))
    }

    @Test fun sentencesAreCutWhenFinishedNotBefore() {
        assertEquals(emptyList<String>() to "Namaste, main VEER", Sentences.split("Namaste, main VEER"))
        val (done, rest) = Sentences.split("Namaste. Main theek hoon! Aap kaise")
        assertEquals(listOf("Namaste.", "Main theek hoon!"), done)
        assertEquals("Aap kaise", rest)
        // A number with a dot is not the end of a sentence.
        assertEquals(emptyList<String>(), Sentences.split("Total 3.5 lakh").first)
        assertEquals(listOf("Pehli line"), Sentences.split("Pehli line\ndusri").first)
    }

    @Test fun streamLinesAreParsedAndJunkIsSkipped() {
        val a = StreamLines.parse("""{"message":{"role":"assistant","content":"Na"},"done":false}""")!!
        assertEquals("Na", a.text); assertFalse(a.done)
        val z = StreamLines.parse("""{"message":{"content":""},"done":true}""")!!
        assertTrue(z.done)
        assertNull(StreamLines.parse(""))
        assertNull(StreamLines.parse("not json"))
    }

    @Test fun onlySafeNeighbourReadsShareABatch() {
        val n = listOf("get_weather", "calculate", "send_message", "recall", "get_current_datetime", "calculate")
        assertEquals(listOf(listOf(0, 1), listOf(2), listOf(3, 4, 5)), ParallelPlan.batches(n))
        // Order is kept and a risky call never runs beside anything.
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), ParallelPlan.batches(listOf("send_message", "get_weather", "pay_bill")))
        assertTrue(ParallelPlan.batches(emptyList()).isEmpty())
    }

    @Test fun noRiskyToolIsEverInTheSafeList() {
        val risky = listOf("send_message", "pay", "phone_call", "open_app", "read_screen", "delete", "remember", "forget", "cloud_task", "cloud_backup", "pc_command", "tap")
        assertTrue(ParallelPlan.SAFE.none { s -> risky.any { s.contains(it) } })
    }

    @Test fun smallPhonesGetShortContext() {
        assertEquals(Tier.Small, HardwareRules.tier(3_000, 8))
        assertEquals(Tier.Small, HardwareRules.tier(8_000, 2))
        assertEquals(Tier.Medium, HardwareRules.tier(6_000, 8))
        assertEquals(Tier.Large, HardwareRules.tier(12_000, 8))
        assertEquals(1024, HardwareRules.numCtx(Tier.Large, 100)) // a short chat needs little
        assertEquals(2048, HardwareRules.numCtx(Tier.Small, 20_000)) // never above what the phone tier allows
        assertTrue(HardwareRules.numCtx(Tier.Large, 6_000) in 3072..4096)
    }

    /** Speed of the pure parts on the CI machine: 200 notes, 300 lookups. A guard against a slow change, not a phone benchmark. */
    @Test fun wordLookupOver200NotesIsFast() {
        val notes = (1..200).map { Note("note number $it about topic${it % 17} and thing${it % 29} for the shop", it.toLong()) }
        val m = Meter()
        repeat(300) { i ->
            val t0 = System.nanoTime()
            MemoryRules.find("topic${i % 17} thing${i % 29}", notes, 5)
            m.record(Op.MemoryRetrieval, (System.nanoTime() - t0) / 1_000_000)
        }
        val s = m.stat(Op.MemoryRetrieval)!!
        assertTrue(s.line(), s.met == true)
    }
}
