package app.shilex.android.voiceprint

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A light "whose voice is this" check, all on the phone. It turns speech into a short list of
 * numbers (average mel-cepstrum + spread) and compares distances. Good enough to ignore other
 * people talking nearby; it is NOT a security lock.
 */
object VoicePrint {
    const val RATE = 16_000
    const val WINDOW = RATE * 3 / 2 // 1.5 s
    private const val FRAME = 400
    private const val HOP = 160
    private const val FFT = 512
    private const val MELS = 26
    private const val COEFS = 12
    private const val MIN_FRAMES = 25
    private const val ENERGY_FLOOR = 2.0e5

    class Profile(val mean: FloatArray, val threshold: Float) {
        fun encode(): String = threshold.toString() + ";" + mean.joinToString(",")

        companion object {
            fun decode(text: String): Profile? = runCatching {
                val (t, m) = text.split(";", limit = 2)
                val mean = m.split(",").map { it.toFloat() }.toFloatArray()
                if (mean.size != COEFS * 2) null else Profile(mean, t.toFloat())
            }.getOrNull()
        }
    }

    private val hamming = FloatArray(FRAME) { (0.54 - 0.46 * cos(2 * PI * it / (FRAME - 1))).toFloat() }
    private val filters: Array<FloatArray> = melBank()
    private val dct = Array(COEFS) { k -> FloatArray(MELS) { n -> cos(PI * (k + 1) * (n + 0.5) / MELS).toFloat() } }

    /** Feature vector of one stretch of speech, or null if there is too little voiced sound in it. */
    fun features(pcm: ShortArray, from: Int = 0, to: Int = pcm.size): FloatArray? {
        val cepstra = ArrayList<FloatArray>()
        val energies = ArrayList<Double>()
        var start = from
        val re = FloatArray(FFT)
        val im = FloatArray(FFT)
        val frames = ArrayList<FloatArray>()
        while (start + FRAME <= to) {
            var e = 0.0
            for (i in 0 until FRAME) e += pcm[start + i].toDouble() * pcm[start + i]
            energies.add(e / FRAME)
            val spec = FloatArray(MELS)
            re.fill(0f); im.fill(0f)
            var prev = 0f
            for (i in 0 until FRAME) {
                val x = pcm[start + i].toFloat()
                re[i] = (x - 0.97f * prev) * hamming[i]
                prev = x
            }
            fft(re, im)
            for (m in 0 until MELS) {
                var s = 0.0
                val f = filters[m]
                for (b in f.indices) if (f[b] > 0f) s += f[b] * (re[b] * re[b] + im[b] * im[b])
                spec[m] = ln(s + 1.0).toFloat()
            }
            frames.add(spec)
            start += HOP
        }
        if (frames.isEmpty()) return null
        val cut = max(ENERGY_FLOOR, energies.max() * 0.15)
        for (i in frames.indices) {
            if (energies[i] < cut) continue
            cepstra.add(FloatArray(COEFS) { k -> var s = 0f; for (n in 0 until MELS) s += frames[i][n] * dct[k][n]; s })
        }
        if (cepstra.size < MIN_FRAMES) return null
        val out = FloatArray(COEFS * 2)
        for (k in 0 until COEFS) {
            val mean = cepstra.sumOf { it[k].toDouble() } / cepstra.size
            val sd = sqrt(cepstra.sumOf { (it[k] - mean) * (it[k] - mean) } / cepstra.size)
            out[k] = mean.toFloat()
            out[COEFS + k] = (sd * 0.5).toFloat()
        }
        return out
    }

    fun distance(a: FloatArray, b: FloatArray): Float {
        var s = 0.0
        for (i in a.indices) s += (a[i] - b[i]) * (a[i] - b[i])
        return sqrt(s).toFloat()
    }

    /** Builds a profile from a recording of the owner talking (about 10 s or more). Null if too little speech. */
    fun enroll(pcm: ShortArray): Profile? {
        val vectors = ArrayList<FloatArray>()
        var at = 0
        while (at + WINDOW <= pcm.size) {
            features(pcm, at, at + WINDOW)?.let { vectors.add(it) }
            at += WINDOW / 2
        }
        if (vectors.size < 5) return null
        val mean = FloatArray(COEFS * 2) { i -> vectors.sumOf { it[i].toDouble() }.toFloat() / vectors.size }
        val own = vectors.map { distance(it, mean) }
        val threshold = max(own.max() * 1.4f, own.average().toFloat() * 2.2f)
        return Profile(mean, threshold)
    }

    fun matches(profile: Profile, pcm: ShortArray): Boolean {
        val v = features(pcm) ?: return false
        return distance(v, profile.mean) <= profile.threshold
    }

    /** True if the stretch has enough voiced sound to judge at all. */
    fun hasSpeech(pcm: ShortArray): Boolean = features(pcm) != null

    private fun melBank(): Array<FloatArray> {
        fun mel(f: Double) = 2595 * kotlin.math.log10(1 + f / 700)
        fun inv(m: Double) = 700 * (Math.pow(10.0, m / 2595) - 1)
        val lo = mel(80.0)
        val hi = mel(4000.0)
        val pts = DoubleArray(MELS + 2) { inv(lo + (hi - lo) * it / (MELS + 1)) * FFT / RATE }
        return Array(MELS) { m ->
            FloatArray(FFT / 2 + 1) { b ->
                val l = pts[m]; val c = pts[m + 1]; val r = pts[m + 2]
                when {
                    b <= l || b >= r -> 0f
                    b <= c -> ((b - l) / (c - l)).toFloat()
                    else -> ((r - b) / (r - c)).toFloat()
                }
            }
        }
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t; val u = im[i]; im[i] = im[j]; im[j] = u }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat(); val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f; var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k; val b = i + k + len / 2
                    val tr = re[b] * cr - im[b] * ci
                    val ti = re[b] * ci + im[b] * cr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                    val nr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = nr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
