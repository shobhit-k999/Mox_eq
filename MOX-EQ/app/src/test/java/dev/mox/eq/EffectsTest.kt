package dev.mox.eq

import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Each creative effect is run on a known signal and checked for the measurable thing it is supposed to do. */
class EffectsTest {
    private val sr = 48000
    private fun cfg(vararg fx: Pair<String, Float>) = EqConfig(BandLayouts.freqs(10), FloatArray(10), 0f, emptyList(), mapOf("limiter" to 0f) + fx)
    private fun sine(f: Double, amp: Float, frames: Int = sr) = FloatArray(frames * 2) { (amp * sin(2 * PI * f * (it / 2) / sr)).toFloat() }
    private fun run(c: EqConfig, b: FloatArray): FloatArray { val ch = DspChain(); ch.configure(c, sr); ch.process(b, b.size / 2); return b }
    private fun left(b: FloatArray, from: Int, n: Int) = FloatArray(n) { b[(from + it) * 2] }
    /** Level in dBFS of the spectral line nearest [f] in the last 4096 frames of the left channel. */
    private fun line(b: FloatArray, f: Double): Float {
        val n = 4096; val out = FloatArray(n / 2); Fft(n).spectrumDb(left(b, b.size / 2 - n, n), 0, out)
        val k = Math.round(f * n / sr).toInt(); return maxOf(out[k - 1], out[k], out[k + 1])
    }
    private fun rms(b: FloatArray, from: Int, n: Int): Double { var s = 0.0; for (i in from until from + n) s += b[2 * i] * b[2 * i]; return Math.sqrt(s / n) }

    @Test fun everyNewEffectIsRegisteredWithASaneRange() {
        for (k in listOf("chorus", "chrate", "chdepth", "flang", "flrate", "flfb", "phaser", "phrate", "vib", "vibrate", "trem", "tremrate", "apan", "apanrate",
            "wah", "ring", "ringf", "drive", "clip", "bits", "down", "dgate", "predelay", "etone", "estraight")) {
            val d = Fx.map[k] ?: throw AssertionError("missing $k"); assertTrue(k, d.def in d.min..d.max); assertEquals(k, FxPath.DSP, d.path)
        }
        assertEquals(Fx.all.size, Fx.all.map { it.key }.toSet().size)
        assertTrue(Fx.all.all { it.group in Fx.groups })
    }

    @Test fun defaultsLeaveTheSignalUntouched() {
        val a = sine(997.0, .3f); val b = run(cfg(), a.copyOf())
        for (i in a.indices) assertEquals(a[i], b[i], 1e-5f)
    }

    @Test fun tremoloModulatesTheLevelAtItsRate() {
        val b = run(cfg("trem" to 100f, "tremrate" to 5f), sine(1000.0, .5f))
        // 5 Hz: one cycle is 9600 frames. Split it in 20 windows; the loudest and quietest must differ strongly.
        val w = (0 until 20).map { rms(b, 9600 + it * 480, 480) }
        assertTrue(w.max() > .3); assertTrue(w.min() < .03)
    }

    @Test fun autoPanMovesTheSignalBetweenTheChannels() {
        val b = run(cfg("apan" to 100f, "apanrate" to 2f), sine(1000.0, .5f))
        var minL = 1f; var minR = 1f
        for (wnd in 0 until 100) { var pl = 0f; var pr = 0f
            for (i in wnd * 480 until wnd * 480 + 480) { pl = maxOf(pl, abs(b[2 * i])); pr = maxOf(pr, abs(b[2 * i + 1])) }
            minL = minOf(minL, pl); minR = minOf(minR, pr) }
        assertTrue(minL < .05f); assertTrue(minR < .05f)
    }

    @Test fun ringModulatorReplacesTheToneWithSumAndDifference() {
        val b = run(cfg("ring" to 100f, "ringf" to 440f), sine(1000.0, .5f))
        assertTrue(line(b, 1000.0) < -50f)
        assertEquals(-12f, line(b, 560.0), 2f); assertEquals(-12f, line(b, 1440.0), 2f)
    }

    @Test fun overdriveAddsOddHarmonicsAndHardClippingAddsMore() {
        val clean = line(run(cfg(), sine(500.0, .5f)), 1500.0)
        val soft = line(run(cfg("drive" to 60f), sine(500.0, .5f)), 1500.0)
        val hard9 = line(run(cfg("drive" to 60f, "clip" to 1f), sine(500.0, .5f)), 4500.0)
        val soft9 = line(run(cfg("drive" to 60f), sine(500.0, .5f)), 4500.0)
        assertTrue("clean $clean", clean < -80f); assertTrue("soft $soft", soft > -30f); assertTrue(hard9 > soft9)
    }

    @Test fun overdriveIsLevelCompensated() {
        val b = run(cfg("drive" to 100f), sine(500.0, .5f))
        assertTrue(b.all { abs(it) < .5f })
    }

    @Test fun bitCrusherQuantisesToTheChosenDepth() {
        val b = run(cfg("bits" to 4f), sine(300.0, .9f))
        for (i in 0 until 2000) { val q = b[i] * 8f; assertEquals(Math.round(q).toFloat(), q, 1e-4f) }
        assertTrue(b.toSet().size <= 17)
    }

    @Test fun sampleRateReducerHoldsSamples() {
        val b = run(cfg("down" to 8f), sine(300.0, .5f))
        for (blk in 10 until 60) for (i in 1 until 8) assertEquals(b[blk * 16], b[(blk * 8 + i) * 2], 0f)
    }

    @Test fun gateMutesQuietSignalsAndPassesLoudOnes() {
        val quiet = run(cfg("dgate" to -40f), sine(1000.0, .001f))
        assertTrue(rms(quiet, sr / 2, sr / 2) < .00002)
        val loud = run(cfg("dgate" to -40f), sine(1000.0, .1f))
        assertEquals(.1 / Math.sqrt(2.0), rms(loud, sr / 2, sr / 2), .005)
    }

    @Test fun vibratoShiftsPitchSoTheToneSpreads() {
        val b = run(cfg("vib" to 100f, "vibrate" to 6f), sine(2000.0, .5f))
        assertTrue(line(b, 2000.0) < -8f)          // energy left the carrier
        assertEquals(.5 / Math.sqrt(2.0), rms(b, sr / 2, sr / 2), .03)   // but the level is unchanged
    }

    @Test fun chorusFlangerPhaserAndWahChangeTheSoundAndStayBounded() {
        for (k in listOf("chorus", "flang", "phaser", "wah")) {
            val a = sine(440.0, .4f); val b = run(cfg(k to 100f), a.copyOf())
            var diff = 0.0; for (i in sr until a.size) diff += abs(a[i] - b[i])
            assertTrue("$k changes the signal", diff / sr > .01)
            assertTrue("$k finite and bounded", b.all { it == it && abs(it) <= 1f })
            assertTrue("$k keeps a usable level", rms(b, sr / 2, sr / 2) > .02)
        }
    }

    @Test fun reverbPreDelayPostponesTheTail() {
        fun firstSound(pre: Float): Int {
            val b = FloatArray(sr * 2); b[0] = .9f; b[1] = .9f
            run(cfg("rev" to 100f, "predelay" to pre), b)
            return (8 until sr).first { abs(b[2 * it]) > 1e-4f }
        }
        val d = firstSound(100f) - firstSound(0f)
        assertEquals(4800f, d.toFloat(), 4f)
    }

    @Test fun echoToneDarkensRepeatsAndStraightModeKeepsSides() {
        val b = FloatArray(sr * 2); b[0] = .8f   // left only
        run(cfg("echo" to 100f, "etime" to 100f, "efb" to 50f, "estraight" to 1f), b)
        assertTrue(abs(b[2 * 9600]) > .1f); assertEquals(0f, b[2 * 9600 + 1], 1e-6f)       // second repeat still left
        val p = FloatArray(sr * 2); p[0] = .8f
        run(cfg("echo" to 100f, "etime" to 100f, "efb" to 50f), p)
        assertTrue(abs(p[2 * 9600 + 1]) > .1f)                                             // ping-pong: it moved right
        val t = FloatArray(sr * 2); t[0] = .8f
        run(cfg("echo" to 100f, "etime" to 100f, "efb" to 50f, "estraight" to 1f, "etone" to 80f), t)
        assertTrue(abs(t[2 * 9600]) < abs(b[2 * 9600]) * .5f)                              // darker repeat has a lower peak
    }

    @Test fun nonFiniteInputIsCaughtAndTheChainRecovers() {
        val ch = DspChain(); ch.configure(cfg("chorus" to 50f, "rev" to 30f, "bass" to 6f), sr)
        val bad = FloatArray(200) { if (it == 50) Float.NaN else if (it == 120) Float.POSITIVE_INFINITY else .1f }
        ch.process(bad, 100)
        assertTrue(bad.all { it == it && abs(it) <= 1f }); assertTrue(ch.faults > 0)
        val good = sine(1000.0, .2f); ch.process(good, sr)
        assertTrue(good.all { it == it }); assertTrue(rms(good, sr / 2, sr / 2) > .05)
    }

    @Test fun gainChangesGlideInsteadOfStepping() {
        val ch = DspChain(); ch.configure(cfg(), sr)
        val a = FloatArray(2000) { .5f }; ch.process(a, 1000)
        ch.configure(EqConfig(BandLayouts.freqs(10), FloatArray(10), -12f, emptyList(), mapOf("limiter" to 0f)), sr)
        val b = FloatArray(9600) { .5f }; ch.process(b, 4800)
        assertTrue("no step on the first sample", b[0] > .45f)
        assertEquals(.5f * 0.2512f, b[9598], .002f)
    }

    @Test fun everythingAtOnceStaysFiniteAndInsideFullScale() {
        val all = Fx.all.filter { it.path != FxPath.SYSTEM && !it.toggle }.map { it.key to it.max }.toTypedArray()
        val ch = DspChain(); ch.configure(EqConfig(BandLayouts.freqs(10), FloatArray(10) { 12f }, 12f, emptyList(), mapOf(*all)), sr)
        var seed = 12345; val b = FloatArray(sr * 4) { seed = seed * 1103515245 + 12345; (seed shr 8) / 8388608f * .9f }
        ch.process(b, sr * 2)
        assertTrue(b.all { it == it && abs(it) <= 1f })
    }
}
