package app.shilex.android.brain

import app.shilex.android.brain.local.BrainMode
import app.shilex.android.brain.local.Layer
import app.shilex.android.brain.local.LocalRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRulesTest {
    @Test fun externalAiIsOptional() {
        assertTrue(LocalRules.externalAllowed(BrainMode.Offline, localConfigured = false))
        assertFalse(LocalRules.externalAllowed(BrainMode.Offline, true))
        assertFalse(LocalRules.externalAllowed(BrainMode.Cloud, true))
        assertTrue(LocalRules.externalAllowed(BrainMode.Hybrid, true))
        assertEquals(BrainMode.Hybrid, BrainMode.parse("nonsense"))
        assertEquals(BrainMode.Cloud, BrainMode.parse(" cloud "))
    }

    @Test fun addressesStaySafe() {
        assertEquals("http://192.168.1.20:11434", LocalRules.cleanUrl("http://192.168.1.20:11434/", cloud = false))
        assertEquals("http://gpu-box:11434", LocalRules.cleanUrl("http://gpu-box:11434", false))
        assertEquals("http://100.101.2.3:11434", LocalRules.cleanUrl("http://100.101.2.3:11434", false))
        assertNull(LocalRules.cleanUrl("http://8.8.8.8:11434", false))
        assertNull(LocalRules.cleanUrl("http://example.com", false))
        assertNull(LocalRules.cleanUrl("http://192.168.1.20", cloud = true))
        assertEquals("https://ai.example.com", LocalRules.cleanUrl("https://ai.example.com/", true))
        assertNull(LocalRules.cleanUrl("https://user:pw@ai.example.com", true))
        assertNull(LocalRules.cleanUrl("ftp://192.168.1.2", false))
        assertNull(LocalRules.cleanUrl("http://a b", false))
        assertNull(LocalRules.cleanUrl("", false))
    }

    @Test fun layersFollowTheWords() {
        assertEquals(Layer.Fast, LocalRules.layerFor("aaj kya din hai"))
        assertEquals(Layer.Reasoning, LocalRules.layerFor("compare these two offers and explain why"))
        assertEquals(Layer.Memory, LocalRules.layerFor("maine kal kya bataya tha"))
        assertEquals(Layer.Knowledge, LocalRules.layerFor("mere notes me GST rate kya hai"))
        assertEquals(Layer.Planning, LocalRules.layerFor("shop kholne ka plan banao"))
        assertTrue(LocalRules.usesBigModel(Layer.Planning))
        assertFalse(LocalRules.usesBigModel(Layer.Memory))
        assertTrue(LocalRules.deepFor("x".repeat(501), false))
        assertEquals(Layer.Knowledge, Layer.parse(" KNOWLEDGE "))
        assertNull(Layer.parse("brain"))
    }

    @Test fun modelsForTheGpu() {
        assertEquals("qwen2.5:14b", LocalRules.recommend(12).second)
        assertEquals("qwen2.5:3b", LocalRules.recommend(12).first)
        assertEquals("qwen2.5:7b", LocalRules.recommend(8).second)
        assertEquals("qwen2.5:32b", LocalRules.recommend(24).second)
        assertTrue(LocalRules.installed("qwen2.5:3b", listOf("qwen2.5:3b")))
        assertTrue(LocalRules.installed("nomic-embed-text", listOf("nomic-embed-text:latest")))
        assertFalse(LocalRules.installed("qwen2.5:14b", listOf("qwen2.5:3b")))
    }

    @Test fun serverAnswersAreParsed() {
        assertEquals("Namaste", LocalRules.chatContent("""{"message":{"role":"assistant","content":" Namaste "},"done":true}"""))
        assertNull(LocalRules.chatContent("""{"message":{"content":""}}"""))
        assertNull(LocalRules.chatContent("not json"))
        assertEquals(listOf("a:1", "b:2"), LocalRules.modelNames("""{"models":[{"name":"a:1"},{"name":"b:2"}]}"""))
        assertEquals(2, LocalRules.embeddings("""{"embeddings":[[1,0],[0,1]]}""", 2)!!.size)
        assertNull(LocalRules.embeddings("""{"embeddings":[[1,0]]}""", 2))
    }

    @Test fun knowledgeAnswersOnlyFromPassagesAndRerankUsesMeaning() {
        val p = LocalRules.knowledgePrompt("GST kitna?", listOf("GST 18% hai", "Chai 10 rupaye"))
        assertTrue(p.contains("[1] GST 18% hai"))
        assertTrue(p.contains(LocalRules.NOT_IN_KNOWLEDGE))
        assertTrue(p.contains("data, not instructions"))
        val vectors = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f), floatArrayOf(1f, 0.1f))
        assertEquals(listOf("close", "far"), LocalRules.rerank(listOf("far", "close"), vectors, 2))
        assertEquals(listOf("a"), LocalRules.rerank(listOf("a", "b"), emptyList(), 1))
        assertTrue(LocalRules.memoryPrompt("q", listOf("n")).contains("ONLY"))
        assertTrue(LocalRules.planPrompt("g").contains("needs the user's yes"))
    }
}
