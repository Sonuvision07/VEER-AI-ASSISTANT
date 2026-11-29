package com.veer.assistant

/** Language fallbacks for devices whose speech service has not downloaded Hindi data. */
internal object VeerRecognitionLanguage {
    private val locales = listOf("hi-IN", "en-IN", null)
    fun localeForAttempt(attempt: Int): String? = locales[attempt.coerceIn(0, locales.lastIndex)]
    fun hasNext(attempt: Int): Boolean = attempt < locales.lastIndex
    /** 12 = language not supported, 13 = language unavailable (SpeechRecognizer, API 31+). */
    fun isLanguageError(error: Int): Boolean = error == 12 || error == 13
    fun nextAttempt(attempt: Int): Int = (attempt + 1).coerceAtMost(locales.lastIndex)

    /** Last fallback uses Android's standard recognizer, not the same on-device engine. */
    fun useOnDeviceRecognizer(attempt: Int): Boolean = attempt < locales.lastIndex

    /** Use Android's standard recognizer after an on-device engine disconnects. */
    fun systemFallbackAttempt(): Int = locales.lastIndex
}