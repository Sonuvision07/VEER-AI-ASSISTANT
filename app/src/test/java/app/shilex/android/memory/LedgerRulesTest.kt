package app.shilex.android.memory

import app.shilex.android.assistant.ChatLog
import app.shilex.android.memory.layers.Change
import app.shilex.android.memory.layers.LedgerRules
import app.shilex.android.memory.layers.MemoryBench
import app.shilex.android.memory.layers.MemoryLayer
import app.shilex.android.memory.layers.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class LedgerRulesTest {
    private val day = 86_400_000L

    @Test fun sourceDecidesConfidence() {
        assertEquals(Source.UserSaid, Source.parse(""))
        assertEquals(Source.Web, Source.parse("web"))
        assertEquals(Source.Document, Source.parse("file"))
        assertEquals(Source.Inferred, Source.parse("something odd"))
        val list = LedgerRules.record(emptyList(), MemoryLayer.Semantic, "GST 18% hai", Source.Web, 0)
        val e = list.single()
        assertEquals(55, LedgerRules.confidence(e, 10 * day))
        assertEquals(48, LedgerRules.confidence(e, 100 * day))
        assertEquals(20, LedgerRules.confidence(e, 5000 * day))
        assertEquals("low", LedgerRules.level(48))
        assertEquals("high", LedgerRules.level(90))
        assertEquals("medium", LedgerRules.level(70))
    }

    @Test fun aChangeKeepsTheOldTextAndNeedsConfirmingAgain() {
        var list = LedgerRules.record(emptyList(), MemoryLayer.Semantic, "parked on level 3", Source.UserSaid, 1000)
        list = LedgerRules.confirm(list, "parked", 1500).first
        assertTrue(list.single().verified)
        list = LedgerRules.record(list, MemoryLayer.Semantic, "parked on level 2", Source.UserSaid, 2000, replaced = "parked on level 3")
        val e = list.single()
        assertEquals("parked on level 2", e.text)
        assertFalse(e.verified)
        assertEquals(1000L, e.createdAt)
        assertEquals(2, e.history.size)
        assertEquals("parked on level 3", e.history.last().before)
        assertEquals(1, LedgerRules.find(list, "level 2").size)
        assertEquals(0, LedgerRules.find(list, "level 3").size)
        assertTrue(LedgerRules.describe(e, 3000, ZoneId.of("UTC")).contains("changed 2x"))
    }

    @Test fun confirmingAndRemoving() {
        val list = LedgerRules.record(LedgerRules.record(emptyList(), MemoryLayer.Personal, "name: Sonu", Source.Chat, 1), MemoryLayer.Personal, "likes chai", Source.UserSaid, 2)
        val (next, n) = LedgerRules.confirm(list, "chai", 5)
        assertEquals(1, n)
        assertEquals(95, LedgerRules.confidence(next.first { it.text == "likes chai" }, 6))
        assertEquals(0, LedgerRules.confirm(next, "chai", 7).second)
        assertEquals(1, LedgerRules.remove(next, "likes chai").size)
        assertEquals(0, LedgerRules.confirm(next, "", 7).second)
    }

    @Test fun recordsSurviveStorageAndBadStorageIsEmpty() {
        val list = LedgerRules.record(LedgerRules.record(emptyList(), MemoryLayer.Project, "shop: GST number pending", Source.Document, 10), MemoryLayer.Project, "shop: GST number pending", Source.Document, 20)
        assertEquals(1, list.size)
        val back = LedgerRules.decode(LedgerRules.encode(LedgerRules.record(list, MemoryLayer.Project, "shop: GST number done", Source.UserSaid, 30, replaced = "shop: GST number pending")))
        assertEquals(1, back.size)
        assertEquals(MemoryLayer.Project, back[0].layer)
        assertEquals(Change(30, "shop: GST number pending", Source.Document), back[0].history.last())
        assertTrue(LedgerRules.decode("not json").isEmpty())
        assertTrue(LedgerRules.decode(null).isEmpty())
    }

    @Test fun recordsStayWithinTheLimit() {
        var list = emptyList<app.shilex.android.memory.layers.Entry>()
        repeat(LedgerRules.MAX_ENTRIES + 20) { list = LedgerRules.record(list, MemoryLayer.Semantic, "fact number $it", Source.UserSaid, it.toLong()) }
        assertEquals(LedgerRules.MAX_ENTRIES, list.size)
        assertTrue(list.none { it.text == "fact number 0" })
        assertTrue(LedgerRules.record(list, MemoryLayer.Semantic, "   ", Source.UserSaid, 1).size == list.size)
    }

    @Test fun questionsPickTheirLayer() {
        assertTrue(MemoryLayer.Episodic in LedgerRules.layersFor("pichhli baar maine kya kaha tha", false))
        assertTrue(MemoryLayer.Procedural in LedgerRules.layersFor("invoice kaise karte hain", false))
        assertTrue(MemoryLayer.Personal in LedgerRules.layersFor("mujhe kya pasand hai", false))
        assertTrue(MemoryLayer.Project in LedgerRules.layersFor("shop ka kaam", true))
        assertEquals(listOf(MemoryLayer.Semantic), LedgerRules.layersFor("bijli bill", false))
        assertEquals(MemoryLayer.Working, MemoryLayer.parse(" working "))
    }

    @Test fun fiveHundredOldFactsAreFoundAndFast() {
        val (facts, lines) = MemoryBench.generate(500)
        assertEquals(500, facts.size)
        assertEquals(500, facts.map { it.question }.toSet().size)
        assertEquals(2000, lines.size)
        // The chat history keeps all of them (it used to cut at 400 lines).
        assertEquals(2000, ChatLog.append(emptyList(), lines).size)
        assertNotNull(facts.first().answer)
        val r = MemoryBench.run(500)
        println("MEMBENCH " + r.summary())
        assertEquals(500, r.facts)
        assertTrue("top-3 accuracy was ${r.top3Pct}%", r.top3Pct >= 95.0)
        assertTrue("top-1 accuracy was ${r.top1Pct}%", r.top1Pct >= 80.0)
        assertTrue("average search time was ${r.avgMs} ms", r.avgMs < 100.0)
    }
}
