package app.shilex.android.crash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashRulesTest {
    private fun boom() = IllegalStateException("user said: my secret plan")

    @Test fun stackHasNamesButNoMessages() {
        val text = CrashRules.stack(RuntimeException("outer private text", boom()))
        assertTrue(text.startsWith("java.lang.RuntimeException"))
        assertTrue(text.contains("Caused by java.lang.IllegalStateException"))
        assertFalse(text.contains("private"))
        assertFalse(text.contains("secret"))
        assertTrue(text.contains("at app.shilex.android.crash.CrashRulesTest"))
    }

    @Test fun framesAreCapped() {
        val lines = CrashRules.stack(boom()).lines()
        assertTrue(lines.size <= CrashRules.MAX_FRAMES + 1)
    }

    @Test fun keysAreBlankedAndTextIsCapped() {
        val log = (1..40).joinToString("\n") { "line $it AIzaSyABCDEFGHIJKLMNOP" }
        val tail = CrashRules.diagTail(log)
        assertEquals(CrashRules.DIAG_LINES, tail.lines().size)
        assertFalse(tail.contains("AIza"))
        assertTrue(tail.contains("line 40"))
        val report = CrashRules.report(1230, 34, "Acme X1", "main", boom(), log + "\n123456789:" + "A".repeat(35))
        assertTrue(report.length <= CrashRules.MAX_TEXT)
        assertTrue(report.startsWith("VEER Jarvis crash\nBuild 1230, Android 34, Acme X1"))
        assertFalse(report.contains("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"))
    }
}
