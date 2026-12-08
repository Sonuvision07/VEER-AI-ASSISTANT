package app.shilex.android.finance

/** Prompts for the business and money research tools. Pure, so they are unit-tested. */
object FinanceRules {
    private const val HONEST = "Use only what current sources say; never invent numbers, say 'not found' instead. Never promise profit or income. "

    fun ideasPrompt(skills: String, budget: String, city: String): String =
        "Market research for a new small business in India. The person's skills/interest: ${skills.take(200).ifBlank { "not said" }}; budget: ${budget.take(60).ifBlank { "not said" }}; " +
            "place: ${city.take(60).ifBlank { "India" }}. Using current web results give 5 business ideas that fit. For each: what it is, who pays and why now (demand evidence), " +
            "how crowded it is, rough start-up cost range, the first 3 steps, and the main risk. Then say which 1 or 2 to test first and how to test cheaply in 2 weeks. " + HONEST +
            "Plain text, max 2000 characters, in the person's language."

    fun competitorPrompt(names: List<String>, business: String): String =
        "Competitor check for ${business.take(100).ifBlank { "this business" }}. Competitors: ${names.joinToString { it.take(60) }}. For each, from the last 30 days of public web results: " +
            "new products or launches, price or offer changes, funding or news, customer complaints or praise, hiring or expansion. Say 'nothing new found' when so. " +
            "End with 2 things the user could do in response. " + HONEST + "Public information only. Plain text, max 1800 characters."

    fun investPrompt(asset: String): String =
        "Investment research on \"${asset.take(100)}\" for a retail investor in India. Using current web results give: what it is, how it makes money, " +
            "recent results and news, valuation in simple terms, the bull case, the bear case, the main risks, and what to check before deciding. " + HONEST +
            "End with: this is information, not advice. Plain text, max 1800 characters, with the sources' names."

    fun incomePrompt(focus: String, skills: String): String =
        (if (focus.equals("youtube", true))
            "Explain the real income opportunities from YouTube for someone in India with these skills/interests: ${skills.take(200).ifBlank { "not said" }}. " +
                "Using the current official YouTube Partner Programme rules, say the exact eligibility needs (subscribers, watch hours or Shorts views) and the usual money routes: " +
                "ads, Shorts revenue, memberships, brand deals, affiliate links, own products or services. For each: what it needs, how long it usually takes, and the honest odds. " +
                "Say clearly that most channels earn little at first. "
        else
            "Find realistic new income sources for someone in India with these skills/interests: ${skills.take(200).ifBlank { "not said" }}. Using current web results give 6 options " +
                "(freelancing, services, content, products, local work) with: what it needs, time to first income, a realistic range only if sources give one, and the risk. " +
                "Warn about common scams (guaranteed returns, pay-to-join schemes). ") + HONEST + "Plain text, max 1800 characters."
}
