package app.shilex.android.elevenlabs

import app.shilex.android.Diag
import app.shilex.android.audio.Speaker
import app.shilex.android.data.KeyVault
import app.shilex.android.data.Settings
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks the assistant's reply text with an ElevenLabs voice instead of Gemini's. Sentences are
 * turned into speech one by one, in order, as the reply text arrives.
 */
class ElevenOutput(
    private val settings: Settings,
    private val vault: KeyVault,
    private val speaker: Speaker,
    private val onFail: (String) -> Unit,
) {
    private val chunker = SentenceChunker()
    private val pool = Executors.newSingleThreadExecutor { Thread(it, "eleven") }
    private val generation = AtomicInteger()
    private val pending = AtomicInteger()
    @Volatile private var failed = false

    /** On when the user chose it, has a key and a voice, and it has not failed in this chat. */
    val active: Boolean
        get() = !failed && settings.elevenOn && settings.elevenVoiceId.isNotBlank() && vault.read(KeyVault.ELEVEN_KEY) != null

    val busy: Boolean get() = pending.get() > 0

    fun newSession() { failed = false }

    fun add(text: String) = chunker.add(text).forEach(::speak)

    fun endTurn() { chunker.rest()?.let(::speak) }

    fun cancel() {
        generation.incrementAndGet()
        chunker.clear()
    }

    private fun speak(sentence: String) {
        val mine = generation.get()
        pending.incrementAndGet()
        pool.execute {
            try {
                val key = vault.read(KeyVault.ELEVEN_KEY)
                if (mine == generation.get() && key != null) {
                    val pcm = ElevenLabs.speak(key, settings.elevenVoiceId, sentence)
                    if (mine == generation.get()) speaker.play(pcm, ElevenRules.RATE)
                }
            } catch (e: Exception) {
                Diag.w("elevenlabs: ${e.message}")
                failed = true
                onFail(e.message ?: "ElevenLabs failed. Using the Gemini voice.")
            } finally {
                pending.decrementAndGet()
            }
        }
    }
}
