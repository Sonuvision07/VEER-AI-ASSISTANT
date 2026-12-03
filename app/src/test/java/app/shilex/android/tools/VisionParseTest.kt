package app.shilex.android.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisionParseTest {
    @Test
    fun shrinksByPowersOfTwoToFit() {
        assertEquals(1, VisionParse.sampleSize(800, 600, 1024))
        assertEquals(2, VisionParse.sampleSize(1500, 900, 1024))
        assertEquals(2, VisionParse.sampleSize(4000, 3000, 2000))
        assertEquals(4, VisionParse.sampleSize(4000, 3000, 1024))
        assertEquals(1, VisionParse.sampleSize(0, 0, 1024))
    }

    @Test
    fun readsTheAnswerText() {
        val json = """{"candidates":[{"content":{"parts":[{"text":"A dog"},{"text":"on grass"}]}}]}"""
        assertEquals("A dog\non grass", VisionParse.text(json))
    }

    @Test
    fun picksAFastTextModelThatCanGenerate() {
        fun m(name: String, vararg methods: String) = "{\"name\":\"models/$name\",\"supportedGenerationMethods\":[${methods.joinToString(",") { "\"$it\"" }}]}"
        val json = "{\"models\":[" + listOf(
            m("gemini-3-flash", "generateContent"),
            m("gemini-3.8-flash", "generateContent"),
            m("gemini-3.8-flash-image", "generateContent"),
            m("gemini-live-flash", "bidiGenerateContent"),
            m("gemini-3.8-pro", "generateContent"),
            m("gemini-3.8-flash-tts", "generateContent"),
        ).joinToString(",") + "]}"
        assertEquals("gemini-3.8-flash", VisionParse.pickModel(json))
        assertNull(VisionParse.pickModel("{}"))
    }

    @Test
    fun noTextIsNull() {
        assertNull(VisionParse.text("""{"candidates":[{"content":{"parts":[{"text":" "}]}}]}"""))
        assertNull(VisionParse.text("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
    }
}
