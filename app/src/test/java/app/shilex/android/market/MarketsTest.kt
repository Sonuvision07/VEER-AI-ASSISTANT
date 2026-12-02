package app.shilex.android.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class MarketsTest {
    @Test
    fun resolvesWhatPeopleSay() {
        assertEquals("^NSEI", Markets.resolve("Nifty"))
        assertEquals("^NSEBANK", Markets.resolve(" bank nifty "))
        assertEquals("RELIANCE.NS", Markets.resolve("reliance"))
        assertEquals("TCS.NS", Markets.resolve("TCS"))
        assertEquals("AAPL", Markets.resolve("aapl.us".replace(".us", "")).removeSuffix(".NS"))
        assertEquals("^GSPC", Markets.resolve("S&P 500"))
        assertNull(Markets.resolve(""))
        assertNull(Markets.resolve("a very long phrase that is not a company"))
        assertEquals(listOf("^NSEI", "INFY.NS"), Markets.resolveAll("nifty, infy; nifty"))
    }

    private fun chart(price: Double, closes: String, symbol: String = "^NSEI") =
        """{"chart":{"result":[{"meta":{"symbol":"$symbol","shortName":"NIFTY 50","regularMarketPrice":$price,"chartPreviousClose":1},
            "indicators":{"quote":[{"close":$closes}]}}]}}"""

    @Test
    fun usesTheCloseBeforeTodayWhenTodayIsInTheList() {
        val q = Markets.parseQuote(chart(110.0, "[98.0, 100.0, null, 110.0]"))!!
        assertEquals(100.0, q.previous, 0.0001)
        assertEquals(10.0, q.percent, 0.0001)
        assertEquals("Nifty 50", q.name)
    }

    @Test
    fun usesTheLastCloseWhenPriceIsNotInTheList() {
        val q = Markets.parseQuote(chart(95.0, "[98.0, 100.0]"))!!
        assertEquals(100.0, q.previous, 0.0001)
        assertEquals(-5.0, q.percent, 0.0001)
    }

    @Test
    fun badAnswersAreNull() {
        assertNull(Markets.parseQuote("""{"chart":{"result":null,"error":{"code":"Not Found"}}}"""))
        assertNull(Markets.parseQuote("""{"chart":{"result":[{"meta":{"symbol":"X"}}]}}"""))
    }

    @Test
    fun reportListsEverythingAndTheDisclaimer() {
        val text = Markets.report(
            LocalDate.of(2026, 12, 2),
            listOf(Quote("^NSEI", "Nifty 50", 24350.1, 24250.0)),
            listOf(Quote("^GSPC", "S&P 500", 6000.0, 6010.0)),
            listOf("Sensex"),
        )
        assertTrue(text.contains("Wednesday, 2 December"))
        assertTrue(text.contains("• Nifty 50 24,350.10 (+0.41%)"))
        assertTrue(text.contains("• S&P 500 6,000.00 (-0.17%)"))
        assertTrue(text.contains("No data for: Sensex."))
        assertTrue(text.contains("Not investment advice"))
    }

    @Test
    fun nextRunSkipsWeekendsAndThePast() {
        // Wednesday 2 Dec 2026, 07:00 -> same day 08:30
        assertEquals(LocalDateTime.of(2026, 12, 2, 8, 30), Markets.nextRun(LocalDateTime.of(2026, 12, 2, 7, 0), 8, 30))
        // after 08:30 -> Thursday
        assertEquals(LocalDateTime.of(2026, 12, 3, 8, 30), Markets.nextRun(LocalDateTime.of(2026, 12, 2, 9, 0), 8, 30))
        // Friday evening -> Monday
        assertEquals(LocalDateTime.of(2026, 12, 7, 8, 30), Markets.nextRun(LocalDateTime.of(2026, 12, 4, 20, 0), 8, 30))
        // exactly the time is already past
        assertEquals(LocalDateTime.of(2026, 12, 3, 8, 30), Markets.nextRun(LocalDateTime.of(2026, 12, 2, 8, 30), 8, 30))
    }
}
