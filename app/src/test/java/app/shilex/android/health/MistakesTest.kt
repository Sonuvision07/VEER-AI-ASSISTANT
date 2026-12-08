package app.shilex.android.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MistakesTest {
    @Test fun onlyRealOutcomesCount() {
        assertEquals(true, MistakeRules.counts("done", ""))
        assertEquals(false, MistakeRules.counts("failed", "timeout"))
        assertNull(MistakeRules.counts("needs_permission", ""))
        assertNull(MistakeRules.counts("failed", "duplicate"))
        assertNull(MistakeRules.counts("failed", "locked"))
    }

    @Test fun bumpJsonRoundTripAndWorst() {
        var s = emptyMap<String, MistakeRules.Stat>()
        repeat(2) { s = MistakeRules.bump(s, "web_search", true, "", 1) }
        repeat(2) { s = MistakeRules.bump(s, "web_search", false, "timeout", 5) }
        s = MistakeRules.bump(s, "calc", true, "", 1)
        val back = MistakeRules.fromJson(MistakeRules.toJson(s))
        assertEquals(2, back["web_search"]!!.failed)
        assertEquals(50, MistakeRules.rate(back["web_search"]!!))
        assertEquals("timeout", MistakeRules.topCode(back["web_search"]!!))
        val report = MistakeRules.report(back)
        assertTrue(report.contains("web_search: 50%"))
        assertTrue(report.contains("took too long"))
        assertEquals(emptyList<String>(), MistakeRules.worst(back, min = 10).map { it.first })
    }

    @Test fun emptyAndUnknown() {
        assertEquals("No tool calls recorded yet.", MistakeRules.report(emptyMap()))
        assertTrue(MistakeRules.cause("zzz").contains("zzz"))
        assertEquals(emptyMap<String, MistakeRules.Stat>(), MistakeRules.fromJson("not json"))
    }

    @Test fun logFileRecordsAndClears() {
        val dir = createTempDir()
        MistakeLog.record(dir, "t", "done", "")
        MistakeLog.record(dir, "t", "failed", "error")
        MistakeLog.record(dir, "t", "needs_permission", "")
        assertEquals(1, MistakeLog.load(dir)["t"]!!.failed)
        assertEquals(1, MistakeLog.load(dir)["t"]!!.ok)
        MistakeLog.clear(dir)
        assertTrue(MistakeLog.load(dir).isEmpty())
        File(dir, "x").delete()
    }

    @Test fun modelListKeepsGenerateContentGeminiOnly() {
        val json = """{"models":[
            {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
            {"name":"models/gemini-3-pro-preview","supportedGenerationMethods":["generateContent"]},
            {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
            {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}]}"""
        val all = ModelWatch.textModels(json)
        assertEquals(3, all.size)
        assertEquals(listOf("gemini-2.5-flash"), ModelWatch.stable(all))
        assertTrue(ModelWatch.summary(all, listOf("a")).contains("gemini-2.5-flash"))
        assertTrue(ModelWatch.summary(emptyList(), listOf("a")).contains("Could not"))
    }

    @Test fun candidatesAndProbeReport() {
        val all = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro", "gemini-3-pro-preview", "gemini-flash-latest")
        val c = ModelWatch.candidates(all, listOf("gemini-flash-latest"))
        assertEquals("gemini-flash-latest", c.first())
        assertTrue(c.containsAll(listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro")))
        assertEquals(c.size, c.toSet().size)
        val report = ModelWatch.probeReport(listOf("a" to 420L, "b" to null))
        assertTrue(report.contains("a: answered right in 420 ms"))
        assertTrue(report.contains("b: did not answer correctly"))
    }
}
