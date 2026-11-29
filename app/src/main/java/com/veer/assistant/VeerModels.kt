package com.veer.assistant

/** Single place for provider model IDs, so a retired model needs only one edit. */
internal object VeerModels {
    const val GEMINI = "gemini-3.8-flash"
    /** Used when the primary Gemini model is unavailable, rate limited or overloaded. */
    const val GEMINI_FALLBACK = "gemini-3.5-flash-lite"
    const val CLAUDE = "claude-sonnet-5-5"
    const val GROQ = "openai/gpt-oss-120b"
    const val GROK = "grok-4.3"

    val geminiChain = listOf(GEMINI, GEMINI_FALLBACK)
    val geminiFallbackCodes = setOf(404, 429, 500, 502, 503, 504)
}
