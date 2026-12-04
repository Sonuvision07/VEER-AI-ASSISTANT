package app.shilex.android.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class MoneyTest {
    private val today = LocalDate.of(2026, 12, 4) // a Friday
    private fun e(daysAgo: Long, rupees: Long, income: Boolean = true, who: String = "") =
        Entry(daysAgo, today.minusDays(daysAgo).atTime(12, 0), rupees * 100, income, who, "")

    @Test fun indianGrouping() {
        assertEquals("999", Ledger.group(999))
        assertEquals("1,000", Ledger.group(1000))
        assertEquals("12,34,567", Ledger.group(1234567))
        assertEquals("₹2,000", Ledger.money(200000))
        assertEquals("₹50.50", Ledger.money(5050))
    }

    @Test fun amountsMustBePositiveAndSane() {
        assertEquals(15050L, Ledger.toPaise(150.5))
        assertNull(Ledger.toPaise(0.0))
        assertNull(Ledger.toPaise(-5.0))
        assertNull(Ledger.toPaise(Double.NaN))
        assertNull(Ledger.toPaise(1e12))
    }

    @Test fun totalsByRange() {
        val list = listOf(e(0, 2000, who = "Rahul"), e(0, 300, income = false), e(1, 500), e(10, 999))
        val t = Ledger.totals(list, today, today)
        assertEquals(200000L, t.earned)
        assertEquals(30000L, t.spent)
        assertEquals(170000L, t.net)
        assertEquals(250000L, Ledger.totals(list, Ledger.weekStart(today), today).earned)
    }

    @Test fun reportNamesTopPayer() {
        val text = Ledger.report(listOf(e(0, 2000, who = "Rahul"), e(1, 500, who = "Sita"), e(2, 700, who = "rahul")), today)
        assertTrue(text.contains("Today: earned ₹2,000"))
        assertTrue(text.contains("Top payer this month: Rahul ₹2,700"))
        assertEquals("No money noted yet.", Ledger.report(emptyList(), today))
    }

    @Test fun roundTripAndUndo() {
        val list = listOf(e(0, 10, who = "A"), e(1, 20, income = false))
        assertEquals(list, Ledger.decode(Ledger.encode(list)))
        assertTrue(Ledger.decode("garbage").isEmpty())
        val (rest, gone) = Ledger.removeLast(list)
        assertEquals(1, rest.size)
        assertEquals(2000L, gone!!.paise)
        assertNull(Ledger.removeLast(emptyList()).second)
    }

    @Test fun briefingLineMentionsYesterdayAndMonth() {
        val line = Ledger.briefingLine(listOf(e(1, 500), e(0, 100)), today)
        assertTrue(line.contains("yesterday earned ₹500"))
        assertTrue(line.contains("this month ₹600 earned"))
        assertEquals("", Ledger.briefingLine(emptyList(), today))
    }

    @Test fun clientStatusWordsAndUpsert() {
        assertEquals("paid", Clients.status("Done"))
        assertEquals("new", Clients.status("naya"))
        assertNull(Clients.status("whatever"))
        var list = Clients.upsert(emptyList(), "Sharma Salon", null, "needs reels", today)!!
        assertEquals("new", list[0].status)
        list = Clients.upsert(list, "sharma salon", "working", "", today.plusDays(1))!!
        assertEquals(1, list.size)
        assertEquals("working", list[0].status)
        assertEquals("needs reels", list[0].note)
        assertNull(Clients.upsert(list, "  ", null, "", today))
        assertEquals("Sharma Salon", Clients.find(list, "sharma")!!.name)
    }

    @Test fun staleAndDescribeOrder() {
        val list = listOf(
            Client("Old", "talking", "", today.minusDays(5)),
            Client("Fresh", "new", "", today),
            Client("Done", "paid", "", today.minusDays(30)),
        )
        assertEquals(listOf("Old"), Clients.stale(list, today).map { it.name })
        val text = Clients.describe(list, null).lines()
        assertEquals("- Fresh [new]", text[0].replace(Regex(": .*"), ""))
        assertTrue(text.last().contains("Done"))
        assertEquals(Clients.decode(Clients.encode(list)), list)
    }
}
