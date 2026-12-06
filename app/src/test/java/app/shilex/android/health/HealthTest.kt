package app.shilex.android.health

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTest {
    private val fine = Facts(true, true, false, false, false, true, true, true, true, 0, "", 0)

    @Test fun allGoodSaysSo() {
        val r = HealthRules.report(fine)
        assertTrue(r, r.startsWith("Everything checked looks fine."))
        assertTrue(r.contains("Working: Gemini (answered), microphone, notifications."))
    }

    @Test fun listsWhatToFixInOrder() {
        val r = HealthRules.report(fine.copy(geminiKey = false, geminiWorks = null, mic = false, batteryExempt = false))
        assertTrue(r, r.startsWith("3 thing(s) to fix:"))
        assertTrue(r.indexOf("1. Gemini key is missing") >= 0 && r.indexOf("2. Microphone") > r.indexOf("1."))
    }

    @Test fun keyThatDoesNotAnswerIsDifferentFromNoKey() {
        assertTrue(HealthRules.report(fine.copy(geminiWorks = false)).contains("did not answer"))
    }

    @Test fun warningsAreReadFromTheLog() {
        val log = "12-06 10:00:00.000 I mic: started\n12-06 10:00:01.000 W socket: lost, retry 1 of 3\n12-06 10:00:02.000 W mic: read error -3\n"
        assertEquals(listOf("socket: lost, retry 1 of 3", "mic: read error -3"), HealthRules.warnings(log))
        assertTrue(HealthRules.report(fine.copy(warnings = 6, lastWarning = "mic: read error -3")).contains("6 recent warnings"))
    }

    @Test fun backupRoundTripAndWrongPassphrase() {
        val data = "my notes".toByteArray()
        val sealed = Backup.encrypt(data, "pass123".toCharArray())
        assertArrayEquals(data, Backup.decrypt(sealed, "pass123".toCharArray()))
        assertNull(Backup.decrypt(sealed, "wrong".toCharArray()))
        assertNull(Backup.decrypt("not a backup at all, definitely".toByteArray(), "pass123".toCharArray()))
        assertTrue(!String(sealed).contains("my notes"))
    }

    @Test fun backupJsonKeepsTypesAndOnlyKnownFiles() {
        val json = Backup.toJson(mapOf("memory" to mapOf("notes" to "[1]", "on" to true, "n" to 5, "t" to 7L), "vault" to mapOf("k" to "SECRET")))
        val back = Backup.fromJson(json)!!
        assertNotNull(back["memory"])
        assertEquals("[1]", back["memory"]!!["notes"])
        assertEquals(true, back["memory"]!!["on"])
        assertEquals(5, back["memory"]!!["n"])
        assertEquals(7L, back["memory"]!!["t"])
        assertNull(back["vault"]) // keys and tokens are never restored from a file
        assertNull(Backup.fromJson("junk"))
    }
}
