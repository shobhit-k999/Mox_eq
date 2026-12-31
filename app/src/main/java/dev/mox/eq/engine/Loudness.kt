package dev.mox.eq.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Programme loudness after ITU-R BS.1770 / EBU R 128 (K-weighting, 400 ms blocks every 100 ms, absolute gate at
 * -70 LUFS and relative gate 10 LU below the ungated mean) and inter-sample "true" peak by 4x oversampling.
 * feed() is called per stereo sample on the audio thread and allocates nothing; the read functions run elsewhere.
 * This is an independent implementation and has not been certified against the EBU test set.
 */
class Loudness(val sr: Int) {
    companion object { const val MAX_HOPS = 36000 }   // one hour of history for the integrated value
    private val c = DoubleArray(10); private val z = DoubleArray(8)
    private val hop = sr / 10
    private val hopE = DoubleArray(MAX_HOPS)
    private var acc = 0.0; private var accN = 0
    @Volatile var hops = 0L; private set
    private val taps = 12
    private val fir = Array(4) { ph -> FloatArray(taps) { k ->
        val n = ph + 4 * (taps - 1 - k); val x = (n - 23.5) / 4.0
        ((if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)) * (.5 - .5 * cos(2 * PI * (n + .5) / 48))).toFloat() } }
    private val hl = FloatArray(taps); private val hr = FloatArray(taps); private var hi = 0
    @Volatile var truePeak = 0f; private set

    init {
        var k = tan(PI * 1681.974450955533 / sr); val vh = 10.0.pow(3.999843853973347 / 20); val vb = vh.pow(.4996667741545416); var q = .7071752369554196
        var a0 = 1 + k / q + k * k
        c[0] = (vh + vb * k / q + k * k) / a0; c[1] = 2 * (k * k - vh) / a0; c[2] = (vh - vb * k / q + k * k) / a0; c[3] = 2 * (k * k - 1) / a0; c[4] = (1 - k / q + k * k) / a0
        k = tan(PI * 38.13547087602444 / sr); q = .5003270373238773; a0 = 1 + k / q + k * k
        c[5] = 1.0; c[6] = -2.0; c[7] = 1.0; c[8] = 2 * (k * k - 1) / a0; c[9] = (1 - k / q + k * k) / a0
    }

    private fun bq(o: Int, s: Int, x: Double): Double {
        val y = c[o] * x + z[s]; z[s] = c[o + 1] * x - c[o + 3] * y + z[s + 1]; z[s + 1] = c[o + 2] * x - c[o + 4] * y; return y
    }

    fun feed(l: Float, r: Float) {
        val kl = bq(5, 2, bq(0, 0, l + 1e-20)); val kr = bq(5, 6, bq(0, 4, r + 1e-20))
        acc += kl * kl + kr * kr
        if (++accN >= hop) { hopE[(hops % MAX_HOPS).toInt()] = acc / hop; hops++; acc = 0.0; accN = 0 }
        hl[hi] = l; hr[hi] = r; hi = if (hi + 1 == taps) 0 else hi + 1
        var pk = maxOf(abs(l), abs(r))
        for (ph in 0 until 4) {
            val f = fir[ph]; var a = 0f; var b = 0f; var j = hi
            for (k in 0 until taps) { a += hl[j] * f[k]; b += hr[j] * f[k]; j = if (j + 1 == taps) 0 else j + 1 }
            if (a < 0) a = -a; if (b < 0) b = -b
            if (a > pk) pk = a; if (b > pk) pk = b
        }
        if (pk > truePeak) truePeak = pk
    }

    fun resetPeak() { truePeak = 0f }
    private fun lufs(e: Double) = if (e <= 1e-12) -120f else (-0.691 + 10 * log10(e)).toFloat()
    private fun mean(last: Int): Double {
        val n = hops; if (n < last) return 0.0
        var s = 0.0; for (i in 0 until last) s += hopE[((n - 1 - i) % MAX_HOPS).toInt()]
        return s / last
    }
    /** Loudness of the last 400 ms. */
    fun momentary() = lufs(mean(4))
    /** Loudness of the last 3 seconds. */
    fun shortTerm() = lufs(mean(30))
    /** Gated loudness of everything since the measurement started (at most the last hour). */
    fun integrated(): Float {
        val n = hops; val cnt = minOf(n, MAX_HOPS.toLong()).toInt(); if (cnt < 4) return -120f
        val first = n - cnt
        fun block(j: Long): Double { var s = 0.0; for (i in 0 until 4) s += hopE[((j - i) % MAX_HOPS).toInt()]; return s / 4 }
        val absGate = 10.0.pow((-70 + 0.691) / 10)
        var s = 0.0; var m = 0
        for (j in first + 3 until n) { val e = block(j); if (e > absGate) { s += e; m++ } }
        if (m == 0) return -120f
        val rel = s / m * .1
        var s2 = 0.0; var m2 = 0
        for (j in first + 3 until n) { val e = block(j); if (e > absGate && e > rel) { s2 += e; m2++ } }
        return if (m2 == 0) -120f else lufs(s2 / m2)
    }
}
