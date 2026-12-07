package app.shilex.android.creator

/** Prompts for the YouTube/creator tools. Pure, so they are unit-tested. */
object CreatorRules {
    private val PLATFORMS = mapOf("shorts" to "YouTube Shorts", "youtube" to "YouTube", "instagram" to "Instagram Reels", "reels" to "Instagram Reels")

    fun platform(raw: String): String = PLATFORMS[raw.trim().lowercase()] ?: "YouTube"

    fun trendingPrompt(niche: String, platform: String): String =
        "Using current web results, find what is trending now on $platform for the niche \"${niche.take(150)}\" for an audience in India. " +
            "Give 8 topics, each in one line: the topic, why it is rising (news, season, event, format), and a rough competition level (low, medium or high). " +
            "Say which 2 are worth making this week. Be honest when you can't see real numbers; never invent view counts. Plain text, max 1500 characters."

    fun competitorPrompt(niche: String, channels: String): String =
        "Using current public web results, analyse the competition on YouTube for \"${niche.take(150)}\"" +
            (if (channels.isBlank()) "" else " (the user named: ${channels.take(200)})") + ". " +
            "Give: 4 to 5 leading channels with what they post and how often; their typical title and thumbnail style; what formats work for them; " +
            "what viewers complain about or ask for in comments; and 3 clear gaps the user could fill. Use only public information, " +
            "never invent subscriber or view numbers (say 'not visible' instead). Plain text, max 1800 characters."

    fun scriptPrompt(idea: String, minutes: Int, style: String): String =
        "Write a complete video script in the language of the idea (Hinglish if it is Hinglish), about $minutes minute(s) long, style: ${style.ifBlank { "friendly, energetic" }}. " +
            "Idea: ${idea.take(400)}\n\nFormat, plain text: HOOK (first 5 seconds, a line that stops the scroll); then numbered SCENES, each with " +
            "'VOICE:' the exact words to say, 'VISUAL:' what is shown, 'TEXT:' the short on-screen words; then CTA (one clear ask). " +
            "Keep sentences short for voiceover. Do not make claims you can't back up, and do not promise results or income."

    fun titlePrompt(topic: String): String =
        "For a YouTube video about \"${topic.take(300)}\" give: 5 title options (under 60 characters each, curiosity without lying, with the reason each should work), " +
            "and 3 thumbnail concepts, each with: the big text (at most 4 words), the main picture, the colours and the face/emotion to show. " +
            "Mark the best title + thumbnail pair. No clickbait that the video doesn't deliver. Plain text, max 1500 characters, in the language of the topic."

    fun thumbnailPrompt(text: String, scene: String): String =
        "A YouTube thumbnail, 16:9 landscape, bold high-contrast colours, one clear subject on one side, plenty of empty space for text, " +
            "dramatic lighting. Scene: ${scene.take(300)}." +
            (if (text.isBlank()) " No text in the picture." else " Large, simple, readable text in the picture saying exactly: \"${text.take(30)}\".")

    fun uploadPrompt(title: String, topic: String): String =
        "Prepare the upload for a YouTube video titled \"${title.take(100)}\" about \"${topic.take(300)}\". Give, plain text: " +
            "1) a description (first 2 lines are the hook; then the summary; then a placeholder line 'Chapters:' with 00:00 style times to fill), " +
            "2) 12 tags, 3) 3 hashtags, 4) the best category, 5) a pinned comment that starts a discussion, 6) a short community-post text, " +
            "7) the best time to publish for India and why, 8) a checklist before publishing: captions on, 'made for kids' answered, " +
            "end screen, cards, thumbnail added, no copyrighted music, claims checked. Language of the title. Max 2000 characters."

    fun reviewPrompt(stats: String): String =
        "A creator shares these YouTube numbers or notes about their channel:\n${stats.take(3000)}\n\n" +
            "Be a sharp, honest growth analyst. Give: 1) what is working (with the evidence in the numbers), 2) what is not, " +
            "3) the 3 most likely reasons, 4) a plan for the next 7 days: 3 videos with title idea, format and why, 5) one experiment to run and how to judge it. " +
            "Use only the numbers given; if something is missing say what to look up in YouTube Studio. Never promise views or income. Plain text, max 1800 characters."

    fun clipboardText(title: String, description: String): String =
        listOf(title.trim(), description.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
}
