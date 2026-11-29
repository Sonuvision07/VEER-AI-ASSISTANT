package com.veer.assistant

/** User-facing HTTP failure text. Never includes provider response bodies or credentials. */
internal object VeerProviderErrors {
    fun describe(provider: String, code: Int): String {
        val hint = when (code) {
            400 -> "Request ya API key reject hui; Settings mein key dobara paste karke SAVE karein."
            401 -> "API key galat ya revoke ho chuki hai."
            402 -> "API account mein credit ya billing check karein."
            403 -> "Is key ko access nahi hai; account permission aur billing check karein."
            404 -> "Model is key ke liye available nahi hai; VEER app update karein."
            429 -> "Free limit ya rate limit khatam; thodi der baad try karein."
            in 500..599 -> "Provider server busy hai; thodi der baad try karein."
            else -> "API key aur internet check karein."
        }
        return "$provider request failed (HTTP $code). $hint"
    }
}
