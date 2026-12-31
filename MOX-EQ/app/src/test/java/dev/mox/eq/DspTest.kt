package dev.mox.eq

import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

class DspTest {
    private fun cfg(gains: FloatArray = FloatArray(10), preamp: Float = 0f, filters: List<Filter> = emptyList(), fx: Map<String, Float> = emptyMap()) =
        EqConfig(BandLayouts.freqs(10), gains, preamp, filters, fx)

    /** Plays a sine through the chain and returns the steady-state level of the left channel in dB relative to the input. */
    private fun gainAt(c: EqConfig, f: Double, amp: Float = .05f, sr: Int = 48000, peak: Boolean = false): Double {
        val ch = DspChain(); ch.configure(c, sr)
        val n = sr; val b = FloatArray(n * 2)
        for (i in 0 until n) { val s = (amp * sin(2 * PI * f * i / sr)).toFloat(); b[2 * i] = s; b[2 * i + 1] = s }
        ch.process(b, n)
        var pk = 0f; var sq = 0.0
        for (i in n / 2 until n) { pk = maxOf(pk, abs(b[2 * i])); sq += b[2 * i] * b[2 * i] }
        return if (peak) 20 * log10(pk / amp.toDouble()) else 10 * log10(sq / (n / 2) / (amp * amp / 2.0))
    }

    @Test fun flatChainIsTransparent() { assertEquals(0.0, gainAt(cfg(), 1000.0), 0.05) }

    @Test fun peakFilterBoostsItsCentreByItsGain() {
        val c = cfg(filters = listOf(Filter(FilterType.PEAK, 1000f, 6f, 1.4f)))
        assertEquals(6.0, gainAt(c, 1000.0), 0.1)
        assertEquals(0.0, gainAt(c, 60.0), 0.3)
    }

    @Test fun measuredGainMatchesTheDrawnCurve() {
        val c = cfg(gains = floatArrayOf(4f, 2f, 0f, -3f, 0f, 5f, 0f, -2f, 3f, 1f), fx = mapOf("bass" to 3f, "treble" to -2f))
        val fs = Curve.filters(c)
        for (f in listOf(50.0, 250.0, 1000.0, 4000.0, 12000.0)) {
            val drawn = Curve.response(fs, floatArrayOf(f.toFloat()))[0].toDouble()
            assertEquals("at $f Hz", drawn, gainAt(c, f, .01f), 0.15)
        }
    }

    @Test fun shelvesAndPassFilters() {
        assertEquals(6.0, gainAt(cfg(filters = listOf(Filter(FilterType.LOW_SHELF, 200f, 6f, .707f))), 30.0), 0.3)
        assertEquals(-4.0, gainAt(cfg(filters = listOf(Filter(FilterType.HIGH_SHELF, 4000f, -4f, .707f))), 16000.0), 0.3)
        assertEquals(-3.0, gainAt(cfg(filters = listOf(Filter(FilterType.HIGH_PASS, 1000f, 0f, .707f))), 1000.0), 0.2)
        assertTrue(gainAt(cfg(filters = listOf(Filter(FilterType.HIGH_PASS, 1000f, 0f, .707f))), 100.0) < -35)
        assertTrue(gainAt(cfg(filters = listOf(Filter(FilterType.LOW_PASS, 1000f, 0f, .707f))), 10000.0) < -35)
        assertTrue(gainAt(cfg(filters = listOf(Filter(FilterType.NOTCH, 1000f, 0f, 4f))), 1000.0) < -40)
        assertEquals(0.0, gainAt(cfg(filters = listOf(Filter(FilterType.BAND_PASS, 1000f, 0f, 2f))), 1000.0), 0.1)
    }

    @Test fun disabledFilterDoesNothing() {
        assertEquals(0.0, gainAt(cfg(filters = listOf(Filter(FilterType.PEAK, 1000f, 9f, 1f, on = false))), 1000.0), 0.05)
    }

    @Test fun preampAndBoostAreGains() {
        assertEquals(-6.0, gainAt(cfg(preamp = -6f), 1000.0), 0.05)
        assertEquals(4.0, gainAt(cfg(fx = mapOf("boost" to 4f)), 1000.0), 0.05)
    }

    @Test fun limiterHoldsTheCeiling() {
        val c = cfg(preamp = 12f, fx = mapOf("ceiling" to -3f))
        val out = gainAt(c, 1000.0, amp = .9f, peak = true) + 20 * log10(.9)
        assertTrue("peak $out dBFS", out <= -2.9)
    }

    @Test fun outputNeverExceedsFullScaleEvenWithLimiterOff() {
        val ch = DspChain(); ch.configure(cfg(preamp = 12f, fx = mapOf("limiter" to 0f, "boost" to 12f)), 48000)
        val b = FloatArray(9600) { if (it % 2 == 0) .9f else -.9f }
        ch.process(b, 4800)
        assertTrue(b.all { abs(it) <= 1f })
    }

    @Test fun balanceAttenuatesOneSide() {
        val ch = DspChain(); ch.configure(cfg(fx = mapOf("balance" to 100f)), 48000)
        val b = FloatArray(2000) { .1f }
        ch.process(b, 1000)
        assertTrue(abs(b[1998]) < .01f); assertEquals(.1f, b[1999], .001f)
    }

    @Test fun monoAndWidthZeroCollapseTheImage() {
        for (fx in listOf(mapOf("mono" to 1f), mapOf("width" to 0f))) {
            val ch = DspChain(); ch.configure(cfg(fx = fx), 48000)
            val b = FloatArray(200) { if (it % 2 == 0) .2f else -.1f }
            ch.process(b, 100)
            assertEquals(b[198], b[199], 1e-5f)
        }
    }

    @Test fun speakerProtectionCutsSubBassAndCapsBoost() {
        val ch = DspChain(); ch.configure(cfg(fx = mapOf("boost" to 12f)), 48000, 1f, speaker = true)
        val fs = Curve.filters(cfg(), 1f, true)
        assertTrue(Curve.response(fs, floatArrayOf(40f))[0] < -15f)
        assertTrue(Curve.filters(cfg(fx = mapOf("protect" to 0f)), 1f, true).isEmpty())
    }

    @Test fun echoProducesARepeatAtTheConfiguredTime() {
        val ch = DspChain()
        ch.configure(cfg(fx = mapOf("echo" to 100f, "etime" to 120f, "efb" to 0f, "limiter" to 0f)), 48000)
        val b = FloatArray(48000 * 2)
        b[0] = .5f; b[1] = .5f
        ch.process(b, 48000)
        val expected = 120 * 48
        val peak = (expected - 8..expected + 8).maxOf { abs(b[it * 2]) }
        assertTrue("echo repeat should be audible near 120 ms", peak > .05f)
    }

    @Test fun fftFindsASineAtFullScale() {
        val n = 4096; val x = FloatArray(n) { sin(2 * PI * 1000.0 * it / 48000).toFloat() }
        val out = FloatArray(n / 2); Fft(n).spectrumDb(x, 0, out)
        val k = out.indices.maxByOrNull { out[it] }!!
        assertEquals(1000.0, k * 48000.0 / n, 12.0)
        assertEquals(0f, out[k], 1.5f)
    }

    @Test fun graphicBandLayouts() {
        for (n in BandLayouts.counts) { val f = BandLayouts.freqs(n); assertEquals(n, f.size); for (i in 1 until n) assertTrue(f[i] > f[i - 1]) }
        val g = BandLayouts.interpolate(BandLayouts.freqs(10), floatArrayOf(6f, 6f, 6f, 0f, 0f, 0f, 0f, 0f, -6f, -6f), BandLayouts.freqs(31))
        assertEquals(6f, g[0], .01f); assertEquals(-6f, g[30], .01f); assertEquals(0f, g[17], .01f)
    }
}
