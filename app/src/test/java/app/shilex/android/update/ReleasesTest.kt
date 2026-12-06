package app.shilex.android.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest

class ReleasesTest {
    private val base = "https://github.com/Sonuvision07/VEER-AI-ASSISTANT/releases/download"

    private fun release(
        tag: String,
        url: String = "$base/$tag/VEER-Jarvis.apk",
        name: String = "VEER-Jarvis.apk",
        flags: String = "",
        digest: String = "null",
    ) = """{"tag_name":"$tag",$flags"assets":[{"name":"$name","size":10,"digest":$digest,"browser_download_url":"$url"}]}"""

    private fun list(vararg releases: String) = releases.joinToString(",", "[", "]")

    @Test
    fun picksTheHighestNewerBuild() {
        val json = list(release("jarvis-v1002"), release("jarvis-v1010"), release("jarvis-v1009"))
        val found = Releases.newest(json, 1002)!!
        assertEquals(1010L, found.code)
        assertEquals("$base/jarvis-v1010/VEER-Jarvis.apk", found.url)
        assertEquals(10L, found.size)
        assertNull(found.sha256)
    }

    @Test
    fun nothingNewerMeansNoUpdate() {
        assertNull(Releases.newest(list(release("jarvis-v1002")), 1002))
        assertNull(Releases.newest("[]", 3))
    }

    @Test
    fun ignoresDraftsOtherReleasesAndForeignFiles() {
        val json = list(
            release("jarvis-v2000", flags = "\"draft\":true,"),
            release("jarvis-v2001", flags = "\"prerelease\":true,"),
            release("v9999"),
            release("jarvis-v2002", name = "other.apk"),
            release("jarvis-v2003", url = "https://example.com/VEER-Jarvis.apk"),
            release("jarvis-v2004", url = "https://github.com/someone/else/releases/download/x/VEER-Jarvis.apk"),
        )
        assertNull(Releases.newest(json, 3))
    }

    @Test
    fun anErrorReplyIsNotAReleaseList() {
        assertThrows(Exception::class.java) { Releases.newest("""{"message":"rate limited"}""", 3) }
    }

    @Test
    fun readsTheDigest() {
        val json = list(release("jarvis-v5", digest = "\"sha256:abc123\""))
        assertEquals("abc123", Releases.newest(json, 3)!!.sha256)
    }

    private val bytes = ByteArray(200_000) { (it % 251).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun copy(size: Long, sha256: String?): Pair<ByteArray, List<Int>> {
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        Releases.copy(ByteArrayInputStream(bytes), out, Update(5, "u", size, sha256)) { progress += it }
        return out.toByteArray() to progress
    }

    @Test
    fun copiesAMatchingFile() {
        val (copied, progress) = copy(bytes.size.toLong(), hash.uppercase())
        assertArrayEquals(bytes, copied)
        assertEquals(100, progress.last())
        assertEquals(progress.sorted().distinct(), progress)
    }

    @Test
    fun refusesAWrongSizeOrHash() {
        assertThrows(IOException::class.java) { copy(bytes.size + 1L, null) }
        assertThrows(IOException::class.java) { copy(bytes.size - 1L, null) }
        assertThrows(IOException::class.java) { copy(bytes.size.toLong(), "00") }
    }
}

class AutoUpdateTest {
    @org.junit.Test fun downloadsOnlyWhenAllowedAndOnWifi() {
        org.junit.Assert.assertTrue(AutoUpdate.shouldDownload(autoOn = true, canInstall = true, metered = false))
        org.junit.Assert.assertFalse(AutoUpdate.shouldDownload(autoOn = false, canInstall = true, metered = false))
        org.junit.Assert.assertFalse(AutoUpdate.shouldDownload(autoOn = true, canInstall = false, metered = false))
        org.junit.Assert.assertFalse(AutoUpdate.shouldDownload(autoOn = true, canInstall = true, metered = true))
        org.junit.Assert.assertTrue(AutoUpdate.notificationText(Update(1215, "https://x", 1, null)).contains("1215"))
    }

    @org.junit.Test fun backgroundLookFollowsTheSwitch() {
        org.junit.Assert.assertTrue(AutoUpdate.shouldCheckInBackground(true))
        org.junit.Assert.assertFalse(AutoUpdate.shouldCheckInBackground(false))
        org.junit.Assert.assertTrue(AutoUpdate.BACKGROUND_EVERY_MS >= 60 * 60 * 1000L)
        org.junit.Assert.assertTrue(AutoUpdate.foundText(Update(1220, "https://x", 1, null)).contains("1220"))
    }
}
