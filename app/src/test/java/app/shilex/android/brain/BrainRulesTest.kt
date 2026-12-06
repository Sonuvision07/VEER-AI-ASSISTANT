package app.shilex.android.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainRulesTest {
    private val grounded = """{"candidates":[{"content":{"parts":[{"text":"Petrol is Rs 100."},{"text":" Updated today."}]},
        "groundingMetadata":{"groundingChunks":[{"web":{"uri":"https://a.com/x","title":"A"}},{"web":{"uri":"https://a.com/x","title":"A again"}},
        {"web":{"uri":"javascript:1","title":"bad"}},{"web":{"uri":"https://b.com","title":""}}]}}]}"""

    @Test fun readsGroundedAnswerWithDistinctSources() {
        val a = BrainRules.parseSearch(grounded)!!
        assertEquals("Petrol is Rs 100. Updated today.", a.text)
        assertEquals(listOf("https://a.com/x", "https://b.com"), a.sources.map { it.url })
        assertEquals("https://b.com", a.sources[1].title)
        assertTrue(BrainRules.format(a).contains("Sources:\n- A: https://a.com/x"))
    }

    @Test fun answerWithoutSourcesOrText() {
        val plain = """{"candidates":[{"content":{"parts":[{"text":"Hi"}]}}]}"""
        assertEquals("Hi", BrainRules.format(BrainRules.parseSearch(plain)!!))
        assertNull(BrainRules.parseSearch("""{"candidates":[{"content":{"parts":[{"text":" "}]}}]}"""))
        assertNull(BrainRules.parseSearch("junk"))
    }

    @Test fun backupProviderBodyAndReply() {
        assertTrue(BrainRules.chatBody("m", "hello \"x\"").contains("\"role\":\"user\""))
        assertEquals("ok", BrainRules.chatText("""{"choices":[{"message":{"content":" ok "}}]}"""))
        assertNull(BrainRules.chatText("""{"choices":[]}"""))
        assertNotNull(BrainRules.preset("groq"))
        assertNull(BrainRules.preset("nope"))
        assertTrue(BrainRules.PRESETS.all { it.base.startsWith("https://") })
    }
}
