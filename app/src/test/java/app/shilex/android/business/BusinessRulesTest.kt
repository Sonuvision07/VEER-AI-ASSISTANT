package app.shilex.android.business

import app.shilex.android.money.Entry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class BusinessRulesTest {
    private val today = LocalDate.of(2026, 12, 6) // a Sunday

    private fun e(daysAgo: Long, rupees: Long, income: Boolean, who: String = "", note: String = "") =
        Entry(daysAgo, LocalDateTime.of(today.minusDays(daysAgo), java.time.LocalTime.NOON), rupees * 100, income, who, note)

    @Test fun emptyLedgerSaysWhatToDo() {
        assertTrue(BusinessRules.insights(emptyList(), today).contains("Note income"))
    }

    @Test fun comparesThirtyDayWindows() {
        val list = listOf(
            e(5, 6000, true, "Raj"), e(10, 4000, true, "Raj"), e(12, 2000, true, "Amit"),
            e(40, 6000, true, "Raj"), e(3, 3000, false, note = "Ads"), e(8, 1000, false, note = "ads"), e(2, 500, false, note = "Tea"),
        )
        val text = BusinessRules.insights(list, today)
        assertTrue(text, text.contains("earned ₹12,000 (+100% vs"))
        assertTrue(text, text.contains("spent ₹4,500 (new"))
        assertTrue(text, text.contains("Top payers: Raj ₹10,000, Amit ₹2,000"))
        assertTrue(text, text.contains("Biggest spending: ads ₹4,000, tea ₹500"))
        assertTrue(text, text.contains("net ₹7,500"))
    }

    @Test fun warnsAboutOnePayerAndLosses() {
        val one = BusinessRules.insights(listOf(e(2, 1000, true, "Raj")), today)
        assertTrue(one.contains("all income comes from one payer"))
        val loss = BusinessRules.insights(listOf(e(2, 1000, true, "A"), e(1, 3000, false, note = "x")), today)
        assertTrue(loss.contains("loss ₹2,000"))
        assertTrue(loss.contains("spent more than you earned"))
    }

    @Test fun bestDayIsNamed() {
        val text = BusinessRules.insights(listOf(e(7, 5000, true, "A"), e(1, 100, true, "B")), today)
        assertTrue(text, text.contains("Best earning day (last 90 days): Sunday"))
    }

    @Test fun promptsAndPlatforms() {
        assertEquals("YouTube Shorts", BusinessRules.platform("Shorts"))
        assertEquals("Instagram Reels", BusinessRules.platform("reels"))
        assertEquals("YouTube", BusinessRules.platform("whatever"))
        assertTrue(BusinessRules.creatorPrompt("cooking", "YouTube").contains("Do not promise views or income"))
        assertTrue(BusinessRules.researchPrompt("EV stocks").contains("not financial advice"))
    }
}
