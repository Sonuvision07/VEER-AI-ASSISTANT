package app.shilex.android.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

private const val DAY = 86_400_000L

private fun src(title: String, text: String, kind: String = "web", url: String? = null, at: Long = 0, pub: Long? = null, trust: Int = LibraryRules.trust(url, kind)) =
    Source(LibraryRules.idFor(url, title), title, url, kind, pub, trust, null, listOf(Version(1, at, LibraryRules.sha256(text), text, "first copy")))

class LibraryTest {
    private fun tmp(): File = Files.createTempDirectory("lib").toFile().also { it.deleteOnExit() }

    // ---- ids, trust, search

    @Test fun sameLinkSameIdWhateverTheTrackingAndFragment() {
        val a = LibraryRules.idFor("https://Example.com/a/?utm_source=x&id=3#top", "t")
        val b = LibraryRules.idFor("https://example.com/a?id=3", "t")
        assertEquals(a, b)
        assertTrue(a != LibraryRules.idFor("https://example.com/a?id=4", "t"))
    }

    @Test fun trustFollowsWhereItCameFrom() {
        assertTrue(LibraryRules.trust("https://www.who.int/x", "web") >= 85)
        assertTrue(LibraryRules.trust("https://rbi.org.in/x", "web") >= 85)
        assertTrue(LibraryRules.trust("https://arxiv.org/abs/1", "paper") in 60..75)
        assertTrue(LibraryRules.trust("https://someone.blogspot.com/p", "web") < 50)
        assertTrue(LibraryRules.trust("https://x.com/a/status/1", "web") <= 30)
        assertEquals(60, LibraryRules.trust(null, "document"))
    }

    @Test fun searchFindsTheRightPassageOffline() {
        val s = listOf(
            src("GST", "GST return filing is due on the 20th of every month.\nLate fee is 50 rupees per day."),
            src("Cooking", "Boil the rice for twenty minutes.\nAdd salt and serve with dal."),
        )
        val hits = LibraryRules.search(s, "gst late fee")
        assertEquals("GST", hits.first().source.title)
        assertTrue(LibraryRules.search(s, "quantum chromodynamics").isEmpty())
        assertTrue(LibraryRules.search(emptyList(), "gst").isEmpty())
    }

    @Test fun rareWordsCountMoreAndTrustBreaksTies() {
        val a = src("Blog", "bitcoin halving explained simply", url = "https://x.blogspot.com/a")
        val b = src("Bank", "bitcoin halving explained simply", url = "https://rbi.org.in/a")
        assertEquals("Bank", LibraryRules.search(listOf(a, b), "bitcoin halving").first().source.title)
    }

    // ---- freshness and versions

    @Test fun priceFactsGoStaleInADayButPapersLastYears() {
        val now = 1_000 * DAY
        val price = src("Gold price today", "Gold price is 70000 per 10 grams today.", at = now - 3 * DAY)
        assertEquals(Fresh.Stale, StaleRules.check(price, now).state)
        val paper = src("Paper", "Abstract\nWe study things.", kind = "paper", at = now - 400 * DAY)
        assertEquals(Fresh.Fresh, StaleRules.check(paper, now).state)
        val rule = src("GST rules", "The GST deadline and tax rules for filing.", at = now - 120 * DAY)
        assertEquals(Fresh.Aging, StaleRules.check(rule, now).state)
        assertEquals(Fresh.Stale, StaleRules.check(rule.copy(versions = listOf(rule.latest.copy(at = now - 200 * DAY))), now).state)
    }

    @Test fun publishedDateCountsBeforeSavedDate() {
        val now = 2_000 * DAY
        val old = src("Guide", "A calm general guide to gardens and soil.", at = now - 1 * DAY, pub = now - 900 * DAY)
        assertEquals(Fresh.Stale, StaleRules.check(old, now).state)
        assertTrue(StaleRules.check(old, now).reason.contains("published"))
    }

    @Test fun aPageThatSaysLatestButOnlyKnowsOldYearsIsStale() {
        val now = 20_000L * DAY // year ~2024
        val y = StaleRules.year(now)
        val s = src("Latest news on schemes", "The latest scheme was announced in ${y - 4}. Current status is as of ${y - 4}.", at = now - 2 * DAY)
        assertEquals(Fresh.Stale, StaleRules.check(s, now).state)
    }

    @Test fun diffSaysWhatChanged() {
        val d = Versions.diff("The fee is 100 rupees today.\nThe office is open on Monday.", "The fee is 150 rupees today.\nThe office is open on Monday.")
        assertEquals(1, d.added.size); assertEquals(1, d.removed.size)
        assertTrue(d.summary().contains("150"))
        assertFalse(Versions.diff("Same sentence stays here.", "Same sentence stays here.").changed)
    }

    // ---- store

    @Test fun storeKeepsVersionsAndReportsWhatChanged() {
        var now = 1000L
        val store = LibraryStore(tmp(), clock = { now })
        val first = store.add("Fee page", "https://gov.in/fee", "web", "The fee is 100 rupees.\nPay at the counter.", null)
        assertTrue(first is Added.New)
        now = 2000
        assertTrue(store.add("Fee page", "https://gov.in/fee", "web", "The fee is 100 rupees.\nPay at the counter.", null) is Added.Unchanged)
        assertEquals(2000L, store.all().single().fetchedAt) // looked at again, so freshness counts from now
        now = 3000
        val upd = store.add("Fee page", "https://gov.in/fee", "web", "The fee is 150 rupees.\nPay at the counter.", null) as Added.Updated
        assertTrue(upd.diff.summary().contains("150"))
        assertEquals(2, store.all().single().versions.size)
        assertEquals(2, store.all().single().latest.n)
    }

    @Test fun onlyTheNewestTwoVersionsKeepTheirText() {
        var now = 0L
        val store = LibraryStore(tmp(), clock = { ++now })
        repeat(5) { store.add("P", "https://a.com/p", "web", "version number $it of this page with enough words in it.", null) }
        val vs = store.all().single().versions
        assertEquals(5, vs.size)
        assertEquals(listOf(false, false, false, true, true), vs.map { it.text != null })
        assertTrue(vs[0].note == "first copy" && vs[1].note.contains("added"))
    }

    @Test fun storeSurvivesARestartAndEncryptsWhenAsked() {
        val dir = tmp()
        val key = 7
        val enc = { s: String -> s.map { (it.code xor key).toChar() }.joinToString("") }
        val a = LibraryStore(dir, seal = enc, open = enc)
        a.add("Secretish", null, "note", "private words about the plan for the month", 5L)
        assertFalse(dir.listFiles()!!.single().readText().contains("private"))
        assertEquals("Secretish", LibraryStore(dir, seal = enc, open = enc).all().single().title)
        assertTrue(LibraryStore(dir, seal = { it }, open = { null }).all().isEmpty()) // a wrong key reads nothing, doesn't crash
    }

    @Test fun findAndRemoveAndLimit() {
        val store = LibraryStore(tmp())
        store.add("GST filing guide", null, "note", "steps for filing", null)
        assertNotNull(store.find("gst"))
        assertNull(store.find("zzz"))
        assertTrue(store.remove(store.find("gst")!!.id))
        assertTrue(store.all().isEmpty())
    }

    @Test fun corruptFileIsSkippedNotFatal() {
        val dir = tmp()
        val store = LibraryStore(dir)
        store.add("Good", null, "note", "a good note with words", null)
        File(dir, "bad.json").writeText("{not json")
        assertEquals(1, LibraryStore(dir).all().size)
    }

    @Test fun publishedDateIsReadFromPageMeta() {
        val html = """<html><head><meta property="article:published_time" content="2024-03-09T10:00:00+05:30"></head><body>x</body></html>"""
        val t = PageMeta.published(html)!!
        assertEquals(2024, StaleRules.year(t))
        assertNull(PageMeta.published("<html><body>no date</body></html>"))
        assertEquals(2023, StaleRules.year(PageMeta.published("""<script>{"datePublished":"2023-12-31"}</script>""")!!) )
    }

    // ---- compare and verify

    @Test fun numbersUnderstandLakhAndPercent() {
        assertEquals(listOf(250000.0), Compare.numbers("Cost is 2.5 lakh"))
        assertEquals(listOf(1500.0), Compare.numbers("Rs 1,500 only"))
        assertEquals(listOf(7.0), Compare.numbers("growth of 7%"))
    }

    @Test fun compareFindsAgreementAndConflict() {
        val a = "India GDP growth in the year was 7.2 percent according to the ministry.\nThe population of the city is 12 million people."
        val b = "According to the report India GDP growth in the year was 6.5 percent overall.\nThe population of the city is 12 million people."
        val f = Compare.compare(a, b)
        assertEquals(1, f.count { it.agree })
        assertEquals(1, f.count { !it.agree })
        assertTrue(Compare.compare("Tea is grown in Assam, 40 estates exist.", "The moon orbits the earth every 27 days.").isEmpty())
    }

    @Test fun twoSourcesSupportOneSourceDoesNot() {
        val a = src("A", "The GST late fee is 50 rupees per day for filing returns.", url = "https://gst.gov.in/a")
        val b = src("B", "Late fee under GST is 50 rupees per day for delayed return filing.", url = "https://thehindu.com/b")
        assertEquals(Outcome.Supported, Verify.against("GST late fee is 50 rupees per day", listOf(a, b)).outcome)
        assertEquals(Outcome.OnlyOne, Verify.against("GST late fee is 50 rupees per day", listOf(a)).outcome)
    }

    @Test fun wrongNumberIsContradictedAndDisagreementIsMixed() {
        val a = src("A", "The GST late fee is 50 rupees per day for filing returns.")
        val b = src("B", "The GST late fee is 200 rupees per day for filing returns.")
        assertEquals(Outcome.Contradicted, Verify.against("GST late fee is 100 rupees per day", listOf(a, b)).outcome)
        assertEquals(Outcome.Mixed, Verify.against("GST late fee is 50 rupees per day", listOf(a, b)).outcome)
        assertEquals(Outcome.NotFound, Verify.against("GST late fee is 50 rupees per day", emptyList()).outcome)
        assertEquals(Outcome.NotFound, Verify.against("hello", listOf(a)).outcome)
    }

    @Test fun aDenialContradictsAPlainClaim() {
        val a = src("A", "Drinking hot water does not cure the virus infection.")
        val r = Verify.against("Drinking hot water cures the virus infection", listOf(a))
        assertEquals(Outcome.Contradicted, r.outcome)
    }

    // ---- graph

    @Test fun graphFindsNamesLinksAndChains() {
        val s = listOf(
            src("One", "Narendra Modi met Joe Biden in Delhi. Reserve Bank of India raised rates."),
            src("Two", "Joe Biden visited Washington. The IMF praised Reserve Bank of India."),
        )
        val g = GraphRules.build(s)
        assertTrue(g.mentions.containsKey("Joe Biden"))
        assertTrue(GraphRules.related(g, "Joe Biden").any { it.first == "Narendra Modi" })
        assertEquals("Joe Biden", GraphRules.find(g, "biden"))
        assertEquals(2, g.mentions["Joe Biden"]!!.size)
        val p = GraphRules.path(g, "Narendra Modi", "Washington")
        assertEquals(listOf("Narendra Modi", "Joe Biden", "Washington"), p)
        assertNull(GraphRules.path(g, "Narendra Modi", "Nowhere"))
    }

    @Test fun commonWordsAreNotNames() {
        val e = GraphRules.entities("The results were good. However, Table 2 shows March data. WHO released a report in Geneva.")
        assertFalse(e.any { it == "The" || it == "However" || it == "March" })
        assertTrue("WHO" in e && "Geneva" in e)
    }

    // ---- paper

    @Test fun paperChecklistSpotsWarningSigns() {
        val weak = """
            Abstract
            We show that coffee cures fatigue and the result is significant.
            Methods
            We recruited n = 12 participants.
            Results
            Fatigue fell. This preprint is not peer reviewed.
            References
        """.trimIndent()
        val a = PaperRules.analyze(weak)
        assertTrue(a.sections.containsAll(listOf("Abstract", "Methods", "Results", "References")))
        assertEquals(listOf(12), a.sampleSizes)
        val f = a.flags.joinToString("\n")
        assertTrue(f, f.contains("preprint") && f.contains("very small") && f.contains("significant") && f.contains("limitations") && f.contains("Strong words"))
    }

    @Test fun aSolidPaperHasFewFlags() {
        val good = """
            Abstract
            Randomised trial.
            Methods
            n = 1,200 adults were enrolled. Funded by the National Health Fund. No conflicts of interest.
            Results
            The effect was significant (p < 0.01, 95% CI 1.2 to 2.4).
            Limitations
            Single country sample.
            References
        """.trimIndent()
        val a = PaperRules.analyze(good)
        assertEquals(listOf(1200), a.sampleSizes)
        assertEquals(emptyList<String>(), a.flags)
        assertTrue(a.hasInterval && a.pValues.isNotEmpty())
    }

    // ---- speed of the offline path

    @Test fun searchOver200SourcesIsQuick() {
        val s = (1..200).map { src("S$it", (1..8).joinToString("\n") { p -> "Paragraph $p of source $it talks about topic${it % 13} and subject${p % 7} in some detail here." }) }
        val t0 = System.nanoTime()
        repeat(5) { LibraryRules.search(s, "topic5 subject3 detail") }
        val ms = (System.nanoTime() - t0) / 1_000_000 / 5
        assertTrue("search took $ms ms for 200 sources", ms < 1500)
    }
}
