package app.shilex.android.security

import app.shilex.android.data.Sealed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class GuardTest {
    @Test fun sealedRoundTripAndMigration() {
        val enc = { s: String -> s.reversed() }
        val dec = { s: String -> s.reversed() }
        val sealed = Sealed.seal("[{\"t\":\"hello\"}]", enc)
        assertTrue(sealed.startsWith(Sealed.MARK))
        assertFalse(sealed.contains("hello"))
        assertEquals("[{\"t\":\"hello\"}]", Sealed.open(sealed, dec))
        assertEquals("old plain text", Sealed.open("old plain text", dec))
        assertEquals(sealed, Sealed.seal(sealed, enc))
        assertNull(Sealed.open(Sealed.MARK + "x") { error("bad key") })
        assertEquals("keep me", Sealed.seal("keep me") { error("keystore gone") })
    }

    @Test fun burstOfRiskyCallsPausesThenRecovers() {
        var now = 1_000_000L
        val s = Suspicion { now }
        repeat(5) { assertFalse(s.note(true, false)); now += 1000 }
        assertFalse(s.paused())
        assertTrue(s.note(true, false))
        assertTrue(s.paused())
        now += Suspicion.PAUSE_MS + 1
        assertFalse(s.paused())
    }

    @Test fun slowCallsAreFineAndRefusalsAdd() {
        var now = 0L
        val s = Suspicion { now }
        repeat(20) { assertFalse(s.note(true, false)); now += 20_000 }
        val t = Suspicion { now }
        repeat(4) { assertFalse(t.note(false, true)) }
        assertTrue(t.note(false, true))
        assertTrue("duplicate" in Suspicion.BLOCKED_CODES)
    }

    @Test fun auditLinesHaveNoContentAndTrim() {
        val line = AuditRules.line(0L, ZoneId.of("UTC"), "send_sms; DROP|x", "High", "done", "")
        assertEquals("1970-01-01 00:00:00|send_smsDROPx|High|done|", line)
        assertEquals(5, line.split('|').size)
        assertEquals(AuditRules.KEEP, AuditRules.trim(List(AuditRules.MAX + 1) { "l$it" }).size)
        assertEquals(3, AuditRules.trim(listOf("a", "b", "c")).size)
        val s = AuditRules.summary(listOf(line, AuditRules.line(1000L, ZoneId.of("UTC"), "x", "Low", "failed", "timeout")), 5)
        assertTrue(s.contains("2 entries"))
        assertTrue(s.indexOf("x  Low") < s.indexOf("send_smsDROPx"))
        assertTrue(s.contains("(timeout)"))
        assertEquals("The audit log is empty.", AuditRules.summary(emptyList(), 5))
    }
}
