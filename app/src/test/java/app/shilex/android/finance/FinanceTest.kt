package app.shilex.android.finance

import app.shilex.android.market.Quote
import app.shilex.android.money.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class FinanceTest {
    @Test fun tradeRiskSizesAndWarns() {
        val r = TradeRisk.analyse(100000.0, 100.0, 98.0, 106.0, null, 1.0)
        assertTrue(r.ok)
        assertTrue(r.text.contains("about 500 unit"))
        assertTrue(r.text.contains("Reward to risk 1 : 3.00"))
        assertTrue(r.text.contains("not advice"))
        val big = TradeRisk.analyse(100000.0, 100.0, 98.0, null, 2000.0, null)
        assertTrue(big.text.contains("bigger than your capital"))
        assertTrue(big.text.contains("More than 2%"))
    }

    @Test fun tradeRiskChecksInput() {
        assertFalse(TradeRisk.analyse(0.0, 100.0, 98.0, null, null, null).ok)
        assertFalse(TradeRisk.analyse(1000.0, 100.0, 100.0, null, null, null).ok)
        assertTrue(TradeRisk.analyse(1000.0, 100.0, 110.0, 90.0, null, null).text.contains("Short"))
        assertTrue(TradeRisk.analyse(1000.0, 100.0, 90.0, 95.0, null, null).text.contains("wrong side"))
        assertTrue(TradeRisk.analyse(1000.0, 100.0, 50.0, null, null, 1.0).text.contains("too wide"))
    }

    @Test fun portfolioRoundTripAndView() {
        var l = PortfolioRules.upsert(emptyList(), Holding("TCS.NS", 10.0, 3000.0))!!
        l = PortfolioRules.upsert(l, Holding("TCS.NS", 20.0, 3100.0))!!
        l = PortfolioRules.upsert(l, Holding("RELIANCE.NS", 5.0, 1000.0))!!
        assertEquals(2, l.size)
        assertEquals(l, PortfolioRules.decode(PortfolioRules.encode(l)))
        assertTrue(PortfolioRules.tradable("TCS.NS"))
        assertFalse(PortfolioRules.tradable("^NSEI"))
        val view = PortfolioRules.view(l, listOf(Quote("TCS.NS", "TCS", 3410.0, 3400.0)))
        assertTrue(view.contains("profit/loss +10.0%"))
        assertTrue(view.contains("No price for: RELIANCE.NS"))
        assertTrue(view.contains("Not investment advice"))
        assertTrue(PortfolioRules.view(emptyList(), emptyList()).contains("empty"))
        assertEquals(emptyList<Holding>(), PortfolioRules.decode("garbage"))
    }

    @Test fun portfolioWarnsOnBigBet() {
        val l = listOf(Holding("A.NS", 10.0, 100.0), Holding("B.NS", 1.0, 100.0))
        val v = PortfolioRules.view(l, listOf(Quote("A.NS", "A", 100.0, 100.0), Quote("B.NS", "B", 100.0, 100.0)))
        assertTrue(v.contains("big single bet"))
    }

    @Test fun invoiceItemsAndTotals() {
        val items = InvoiceRules.parseItems("Logo design x1 @ 5000; Hosting x2 @ 1200.50\nbad line\nSEO @ 300")
        assertEquals(3, items.size)
        assertEquals(500000L, items[0].totalPaise)
        assertEquals(240100L, items[1].totalPaise)
        assertEquals(30000L, items[2].totalPaise)
        val sub = InvoiceRules.subtotal(items)
        assertEquals(1030100L, sub)
        assertEquals(185418L, InvoiceRules.gst(sub, 18.0))
        assertEquals("INV-2026-0007", InvoiceRules.number(2026, 7))
        val text = InvoiceRules.text("INV-2026-0001", LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 15), "Me", "Rahul", items, 18.0, "UPI x@y")
        assertTrue(text.contains("TOTAL: ₹12,154.18"))
        assertTrue(text.contains("GST 18%"))
        assertTrue(InvoiceRules.parseItems("Nothing x0 @ 10; Free @ 0").isEmpty())
    }

    @Test fun csvNeutralisesFormulasAndHasTotals() {
        val at = LocalDateTime.of(2026, 12, 3, 10, 0)
        val rows = listOf(
            Entry(1, at, 200000, true, "=HYPERLINK(\"x\")", "web, design"),
            Entry(2, at.plusDays(1), 50000, false, "", "chai"),
            Entry(3, at.minusMonths(2), 99900, true, "old", ""),
        )
        val csv = LedgerExport.csv(rows, LocalDate.of(2026, 12, 1))
        assertTrue(csv.contains("'=HYPERLINK"))
        assertTrue(csv.contains("\"web, design\""))
        assertTrue(csv.contains("Total income,2000.00"))
        assertTrue(csv.contains("Profit,1500.00"))
        assertFalse(csv.contains("old"))
        assertTrue(LedgerExport.csv(rows, null).contains("old"))
    }

    @Test fun promptsAreHonest() {
        assertTrue(FinanceRules.ideasPrompt("cooking", "50000", "Pune").contains("Pune"))
        assertTrue(FinanceRules.competitorPrompt(listOf("A", "B"), "cafe").contains("A, B"))
        assertTrue(FinanceRules.investPrompt("TCS").contains("not advice"))
        assertTrue(FinanceRules.incomePrompt("youtube", "").contains("Partner Programme"))
        assertTrue(FinanceRules.incomePrompt("general", "").contains("scams"))
        assertNull(null)
    }
}
