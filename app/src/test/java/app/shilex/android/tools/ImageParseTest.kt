package app.shilex.android.tools

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageParseTest {
    private fun model(name: String, vararg methods: String) =
        """{"name":"models/$name","supportedGenerationMethods":[${methods.joinToString(",") { "\"$it\"" }}]}"""

    private fun list(vararg models: String) = """{"models":[${models.joinToString(",")}]}"""

    @Test
    fun picksAFlashImageModelThatCanGenerate() {
        val json = list(
            model("gemini-3.8-flash", "generateContent"),
            model("imagen-4.0-generate", "predict"),
            model("gemini-3-pro-image-preview", "generateContent"),
            model("gemini-3-flash-image", "generateContent"),
            model("gemini-3-flash-image-embed", "embedContent"),
        )
        assertEquals("gemini-3-flash-image", ImageParse.pickModel(json))
    }

    @Test
    fun noImageModelMeansNull() {
        assertNull(ImageParse.pickModel(list(model("gemini-3.8-flash", "generateContent"))))
        assertNull(ImageParse.pickModel("""{}"""))
    }

    @Test
    fun readsThePictureFromAnswer() {
        val json = """{"candidates":[{"content":{"parts":[{"text":"Here you go"},
            {"inlineData":{"mimeType":"image/jpeg","data":"AQID"}}]}}]}"""
        val picture = ImageParse.picture(json)!!
        assertEquals("image/jpeg", picture.mime)
        assertArrayEquals(byteArrayOf(1, 2, 3), picture.bytes)
    }

    @Test
    fun noPictureInAnswerIsNull() {
        assertNull(ImageParse.picture("""{"candidates":[{"content":{"parts":[{"text":"Sorry"}]}}]}"""))
        assertNull(ImageParse.picture("""{"promptFeedback":{"blockReason":"SAFETY"}}"""))
    }
}
