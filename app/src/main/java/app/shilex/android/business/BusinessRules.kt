package app.shilex.android.business

import app.shilex.android.money.Entry
import app.shilex.android.money.Ledger
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Business insights and prompts for creators. Pure, so it is unit-tested. */
object BusinessRules {
    private fun inRange(e: Entry, from: LocalDate, to: LocalDate) = !e.at.toLocalDate().isBefore(from) && !e.at.toLocalDate().isAfter(to)

    private fun change(now: Long, before: Long): String = when {
        before == 0L && now == 0L -> "no change"
        before == 0L -> "new (nothing in the 30 days before)"
        else -> {
            val pct = Math.round((now - before) * 100.0 / before)
            (if (pct >= 0) "+" else "") + "$pct%"
        }
    }

    /** Last 30 days against the 30 before: totals, top payers, spending groups, best weekday. */
    fun insights(entries: List<Entry>, today: LocalDate): String {
        if (entries.isEmpty()) return "No money noted yet, so there is nothing to analyse. Note income and expenses first."
        val nowFrom = today.minusDays(29)
        val prevFrom = today.minusDays(59)
        val prevTo = today.minusDays(30)
        val now = Ledger.totals(entries, nowFrom, today)
        val prev = Ledger.totals(entries, prevFrom, prevTo)
        val income = entries.filter { it.income && inRange(it, nowFrom, today) }
        val payers = income.filter { it.who.isNotBlank() }.groupBy { it.who.trim().lowercase() }
            .map { (_, list) -> list.first().who.trim() to list.sumOf { it.paise } }.sortedByDescending { it.second }.take(3)
        val spends = entries.filter { !it.income && inRange(it, nowFrom, today) }
            .groupBy { it.note.trim().lowercase().ifEmpty { "other" } }
            .map { (k, list) -> k to list.sumOf { it.paise } }.sortedByDescending { it.second }.take(3)
        val byDay = entries.filter { it.income && inRange(it, today.minusDays(89), today) }
            .groupBy { it.at.dayOfWeek }.mapValues { e -> e.value.sumOf { it.paise } }
        val best: Map.Entry<DayOfWeek, Long>? = byDay.maxByOrNull { it.value }
        return buildString {
            append("Last 30 days: earned ${Ledger.money(now.earned)} (${change(now.earned, prev.earned)} vs the 30 days before), ")
            append("spent ${Ledger.money(now.spent)} (${change(now.spent, prev.spent)}), ")
            append(if (now.net < 0) "loss ${Ledger.money(-now.net)}." else "net ${Ledger.money(now.net)}.")
            if (payers.isNotEmpty()) append("\nTop payers: ").append(payers.joinToString { "${it.first} ${Ledger.money(it.second)}" }).append('.')
            if (spends.isNotEmpty()) append("\nBiggest spending: ").append(spends.joinToString { "${it.first} ${Ledger.money(it.second)}" }).append('.')
            if (best != null && best.value > 0) append("\nBest earning day (last 90 days): ").append(best.key.getDisplayName(TextStyle.FULL, Locale.ENGLISH)).append('.')
            if (payers.size == 1 && now.earned > 0) append("\nWarning: all income comes from one payer. Find a second client.")
            if (now.net < 0) append("\nWarning: you spent more than you earned.")
        }
    }

    fun creatorPrompt(topic: String, platform: String): String =
        "You are a top $platform growth strategist. For the topic \"$topic\" give, in the language of the topic and brief: " +
            "1) 5 video ideas that fit what works on $platform now, each with a scroll-stopping hook in one line; " +
            "2) for the best idea: a title (under 60 characters), a 30-second script, a description and 5 hashtags; " +
            "3) the best time of day to post for an audience in India; 4) one thing to avoid. Max 1500 characters, plain text. " +
            "Do not promise views or income."

    fun researchPrompt(topic: String): String =
        "Research this for the user using current web results: \"$topic\". Give: key facts with numbers and dates, the main " +
            "risks or downsides, what experts or sources disagree on, and a short neutral conclusion. For money or investing topics add " +
            "that this is information, not financial advice, and that the user should check the sources. Brief, max 1500 characters."

    val PLATFORMS = listOf("youtube", "shorts", "instagram", "telegram")

    fun platform(raw: String): String = when (raw.trim().lowercase()) {
        "", "youtube" -> "YouTube"
        "shorts", "youtube shorts" -> "YouTube Shorts"
        "instagram", "reels", "insta" -> "Instagram Reels"
        "telegram" -> "Telegram channel"
        else -> "YouTube"
    }
}
