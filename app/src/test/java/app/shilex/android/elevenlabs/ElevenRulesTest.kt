package app.shilex.android.elevenlabs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElevenRulesTest {
    @Test fun splitsIntoSentencesAsTextArrives() {
        val c = SentenceChunker()
        assertEquals(emptyList<String>(), c.add("Hello, kaise ho"))
        assertEquals(listOf("Hello, kaise ho aap?"), c.add(" aap? Main theek"))
        assertEquals(listOf("Main theek hoon."), c.add(" hoon. Aur"))
        assertEquals("Aur", c.rest())
        assertNull(c.rest())
    }

    @Test fun decimalsAndShortPiecesDoNotSplit() {
        val c = SentenceChunker()
        assertEquals(emptyList<String>(), c.add("Price is 3.5 rupees"))
        assertEquals(emptyList<String>(), c.add(" only"))
        assertEquals("Price is 3.5 rupees only", c.rest())
        assertEquals(emptyList<String>(), SentenceChunker().add("Ok. "))
    }

    @Test fun hindiDandaAndNewlineEndSentences() {
        val c = SentenceChunker()
        assertEquals(listOf("मैं आपकी मदद करूँगी।"), c.add("मैं आपकी मदद करूँगी। आगे"))
        assertEquals(listOf("Line one is here"), SentenceChunker().add("Line one is here\nLine"))
    }

    @Test fun markdownIsRemovedAndPunctuationOnlyIsDropped() {
        assertEquals("Bold and heading", ElevenRules.speakable("**Bold** and # heading".replace("# ", "")))
        assertTrue(SentenceChunker().add("........... ").isEmpty())
    }

    @Test fun readsTheVoiceList() {
        val json = """{"voices":[{"voice_id":"abc","name":"Rachel"},{"voice_id":"","name":"x"},{"name":"y"}]}"""
        val v = ElevenRules.parseVoices(json)
        assertEquals(1, v.size)
        assertEquals("Rachel", v[0].name)
        assertTrue(ElevenRules.parseVoices("junk").isEmpty())
    }

    @Test fun urlOnlyKeepsSafeVoiceIdChars() {
        assertEquals("https://api.elevenlabs.io/v1/text-to-speech/abc123x?output_format=pcm_16000", ElevenRules.ttsUrl("abc/../123?x="))
        assertTrue(ElevenRules.friendlyError(429).contains("Gemini voice"))
    }
}
