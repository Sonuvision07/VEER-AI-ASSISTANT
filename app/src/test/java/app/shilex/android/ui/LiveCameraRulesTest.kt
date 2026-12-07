package app.shilex.android.ui

import app.shilex.android.live.LiveProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCameraRulesTest {
    @Test fun aboutOneFramePerSecond() {
        assertTrue(LiveCameraRules.shouldSend(5_000, 0))
        assertFalse(LiveCameraRules.shouldSend(5_500, 5_000))
        assertTrue(LiveCameraRules.shouldSend(6_000, 5_000))
    }

    @Test fun closesByItself() {
        assertEquals(5 * 60 * 1000L, LiveCameraRules.MAX_MS)
    }

    @Test fun notesKeepJarvisQuiet() {
        assertTrue(LiveCameraRules.START_NOTE.contains("Do NOT speak"))
        assertTrue(LiveCameraRules.STOP_NOTE.contains("off"))
    }

    @Test fun frameMessageHasTheJpeg() {
        val json = JSONObject(LiveProtocol.videoMessage(byteArrayOf(1, 2, 3))).getJSONObject("realtimeInput").getJSONObject("video")
        assertEquals("image/jpeg", json.getString("mimeType"))
        assertEquals("AQID", json.getString("data"))
    }
}
