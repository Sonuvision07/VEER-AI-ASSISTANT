package app.shilex.android.voiceprint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

class VoicePrintTest {
    /** A fake voice: harmonics of [pitch] shaped by two formant-like peaks, with syllable-like on/off. */
    private fun voice(pitch: Double, f1: Double, f2: Double, seconds: Double, seed: Long): ShortArray {
        val r = Random(seed)
        val n = (seconds * VoicePrint.RATE).toInt()
        val out = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / VoicePrint.RATE
            val p = pitch * (1 + 0.03 * sin(2 * PI * 3 * t))
            phase += 2 * PI * p / VoicePrint.RATE
            var s = 0.0
            for (h in 1..30) {
                val f = p * h
                val g = 1.0 / (1 + Math.pow((f - f1) / 120, 2.0)) + 0.7 / (1 + Math.pow((f - f2) / 200, 2.0)) + 0.02
                s += g * sin(h * phase + h)
            }
            val syll = if (((t * 3.3).toInt() % 5) == 4) 0.0 else 1.0
            out[i] = (s * 1200 * syll + r.nextGaussian() * 15).toInt().toShort()
        }
        return out
    }

    private val me = { seed: Long, sec: Double -> voice(120.0, 600.0, 1500.0, sec, seed) }
    private val other = { seed: Long, sec: Double -> voice(210.0, 850.0, 2300.0, sec, seed) }

    @Test fun enrolsFromTenSecondsAndRecognisesSameVoice() {
        val profile = VoicePrint.enroll(me(1, 12.0))
        assertNotNull(profile)
        assertTrue(VoicePrint.matches(profile!!, me(2, 1.5)))
        assertTrue(VoicePrint.matches(profile, me(3, 1.5)))
    }

    @Test fun rejectsADifferentVoice() {
        val profile = VoicePrint.enroll(me(1, 12.0))!!
        assertFalse(VoicePrint.matches(profile, other(4, 1.5)))
        assertFalse(VoicePrint.matches(profile, voice(180.0, 700.0, 1900.0, 1.5, 5)))
    }

    @Test fun silenceAndTooShortGiveNothing() {
        assertNull(VoicePrint.enroll(ShortArray(VoicePrint.RATE * 12)))
        assertNull(VoicePrint.features(ShortArray(VoicePrint.WINDOW)))
        assertNull(VoicePrint.enroll(me(1, 3.0)))
    }

    @Test fun profileSurvivesSaving() {
        val p = VoicePrint.enroll(me(1, 12.0))!!
        val back = VoicePrint.Profile.decode(p.encode())!!
        assertEquals(p.threshold, back.threshold, 1e-3f)
        assertTrue(VoicePrint.matches(back, me(6, 1.5)))
        assertNull(VoicePrint.Profile.decode("junk"))
    }

    private fun bytes(pcm: ShortArray, from: Int, count: Int): ByteArray {
        val b = ByteArray(count * 2)
        for (i in 0 until count) { b[2 * i] = (pcm[from + i].toInt() and 0xFF).toByte(); b[2 * i + 1] = (pcm[from + i].toInt() shr 8).toByte() }
        return b
    }

    private fun run(gate: SpeakerGate, pcm: ShortArray): Int {
        var sent = 0
        var at = 0
        while (at + 1600 <= pcm.size) { sent += gate.feed(bytes(pcm, at, 1600)).size; at += 1600 }
        return sent
    }

    @Test fun gateLetsMeThroughAndBlocksOthers() {
        val profile = VoicePrint.enroll(me(1, 12.0))!!
        val mine = run(SpeakerGate(profile), me(7, 6.0))
        val theirs = run(SpeakerGate(profile), other(8, 6.0))
        assertTrue("mine=$mine", mine >= 40)
        assertEquals(0, theirs)
    }

    @Test fun gateKeepsTheFirstSecondWhenItOpens() {
        val gate = SpeakerGate(VoicePrint.Profile(FloatArray(24), 1f)) { true }
        repeat(14) { assertTrue(gate.feed(ByteArray(3200)).isEmpty()) }
        assertEquals(15, gate.feed(ByteArray(3200)).size)
        assertEquals(1, gate.feed(ByteArray(3200)).size)
    }
}
