package app.shilex.android.voiceprint

/**
 * Sits between the mic and Gemini. Chunks are 100 ms of 16 kHz PCM. Audio is let through only
 * while the owner's voice has been heard in the last couple of seconds; the second before it is
 * released with it so the first words are not lost.
 */
class SpeakerGate(private val profile: VoicePrint.Profile, private val check: (ShortArray) -> Boolean? = { pcm ->
    if (VoicePrint.hasSpeech(pcm)) VoicePrint.matches(profile, pcm) else null
}) {
    private val recent = ArrayDeque<ByteArray>()
    private var sinceCheck = 0
    private var openFor = 0

    /** Returns the chunks to send on now (empty while the speaker is not the owner). */
    fun feed(chunk: ByteArray): List<ByteArray> {
        recent.addLast(chunk)
        while (recent.size > WINDOW_CHUNKS) recent.removeFirst()
        if (++sinceCheck >= CHECK_EVERY && recent.size >= WINDOW_CHUNKS) {
            sinceCheck = 0
            val verdict = check(toShorts(recent))
            if (verdict == true) {
                val wasClosed = openFor == 0
                openFor = HANG_CHUNKS
                if (wasClosed) return recent.toList()
            }
        }
        if (openFor > 0) {
            openFor--
            return listOf(chunk)
        }
        return emptyList()
    }

    fun reset() { recent.clear(); sinceCheck = 0; openFor = 0 }

    private fun toShorts(chunks: Collection<ByteArray>): ShortArray {
        val total = chunks.sumOf { it.size / 2 }
        val out = ShortArray(total)
        var at = 0
        for (c in chunks) for (i in 0 until c.size / 2) out[at++] = ((c[2 * i].toInt() and 0xFF) or (c[2 * i + 1].toInt() shl 8)).toShort()
        return out
    }

    private companion object {
        const val WINDOW_CHUNKS = 15
        const val CHECK_EVERY = 5
        const val HANG_CHUNKS = 25
    }
}
