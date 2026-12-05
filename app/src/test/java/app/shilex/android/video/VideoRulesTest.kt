package app.shilex.android.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class VideoRulesTest {
    private fun plan(n: Int) = """```json
        {"title":"Wake up early","scenes":[""" + (1..n).joinToString(",") { """{"caption":"Cap $it","narration":"Line number $it is here.","image":"A sunrise $it"}""" } + """]}
        ```"""

    @Test fun parsesPlanInsideFence() {
        val p = VideoRules.parsePlan(plan(5))!!
        assertEquals("Wake up early", p.title)
        assertEquals(5, p.scenes.size)
        assertEquals("A sunrise 1", p.scenes[0].imagePrompt)
    }

    @Test fun rejectsTooFewOrBroken() {
        assertNull(VideoRules.parsePlan(plan(2)))
        assertNull(VideoRules.parsePlan("no json here"))
        assertNull(VideoRules.parsePlan("{broken"))
    }

    @Test fun lengthsMapToScenes() {
        assertEquals(30, VideoRules.seconds(5))
        assertEquals(120, VideoRules.seconds(900))
        assertEquals(4, VideoRules.scenesFor(30))
        assertEquals(8, VideoRules.scenesFor(60))
        assertEquals(15, VideoRules.scenesFor(120))
        assertTrue(VideoRules.planPrompt("x", "Hindi", 60).contains("exactly 8 scenes"))
    }

    @Test fun capsSceneCount() = assertEquals(VideoRules.MAX_SCENES, VideoRules.parsePlan(plan(20))!!.scenes.size)

    @Test fun wrapsCaptions() {
        assertEquals("Subah jaldi\nuthne ke 3\nfayde", VideoRules.wrap("Subah jaldi uthne ke 3 fayde", 12))
        assertEquals("Hi", VideoRules.wrap("  Hi  "))
        assertEquals("", VideoRules.wrap(""))
    }

    @Test fun durationsAddUpAndFollowWords() {
        val d = VideoRules.durations(30_000_000, listOf("one two three four five six", "one two"))
        assertEquals(30_000_000L, d.sum())
        assertTrue(d[0] > d[1])
        assertTrue(d.all { it >= VideoRules.MIN_SCENE_US })
        assertTrue(VideoRules.durations(1_000_000, emptyList()).isEmpty())
    }

    @Test fun zoomMovesInThenOut() {
        assertEquals(1f, VideoRules.zoom(0f, 0), 0.001f)
        assertEquals(1.12f, VideoRules.zoom(1f, 0), 0.001f)
        assertEquals(1.12f, VideoRules.zoom(0f, 1), 0.001f)
        assertEquals(1f, VideoRules.zoom(1f, 1), 0.001f)
        assertEquals(1.12f, VideoRules.zoom(5f, 0), 0.001f)
    }

    @Test fun wavHeaderIsRight() {
        val pcm = ByteArray(100)
        val wav = VideoRules.wav(pcm, 24000)
        assertEquals(144, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(24000, b.getInt(24))
        assertEquals(100, b.getInt(40))
    }

    @Test fun readsTtsAnswer() {
        val data = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
        val json = """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=22050","data":"$data"}}]}}]}"""
        val a = VideoRules.ttsAudio(json)!!
        assertEquals(22050, a.rate)
        assertEquals(4, a.pcm.size)
        assertNull(VideoRules.ttsAudio("{}"))
        assertNull(VideoRules.ttsAudio("junk"))
    }

    @Test fun picksTtsModel() {
        val json = """{"models":[
          {"name":"models/gemini-2.5-pro-preview-tts","supportedGenerationMethods":["generateContent"]},
          {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]},
          {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]}]}"""
        assertEquals("gemini-2.5-flash-preview-tts", VideoRules.pickTtsModel(json))
        assertNotNull(VideoRules.planPrompt("x", "", 45))
        assertNull(VideoRules.pickTtsModel("""{"models":[]}"""))
    }
}
