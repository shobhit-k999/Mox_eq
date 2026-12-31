package dev.mox.eq

import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

/** Second effect batch (reverb types, tempo echo, expander, transient shaper, shifter, all-pass) and the loudness meter. */
class Effects2Test {
    private val sr = 48000
    private fun cfg(vararg fx: Pair<String, Float>, filters: List<Filter> = emptyList()) = EqConfig(BandLayouts.freqs(10), FloatArray(10), 0f, filters, mapOf("limiter" to 0f) + fx)
    private fun sine(f: Double, amp: Float, frames: Int = sr, phase: Double = 0.0) = FloatArray(frames * 2) { (amp * sin(2 * PI * f * (it / 2) / sr + phase)).toFloat() }
    private fun run(c: EqConfig, b: FloatArray): FloatArray { val ch = DspChain(); ch.configure(c, sr); ch.process(b, b.size / 2); return b }
    private fun rms(b: FloatArray, from: Int, n: Int): Double { var s = 0.0; for (i in from until from + n) s += b[2 * i] * b[2 * i]; return Math.sqrt(s / n) }
    private fun line(b: FloatArray, f: Double): Float {
        val n = 4096; val out = FloatArray(n / 2); Fft(n).spectrumDb(FloatArray(n) { b[(b.size / 2 - n + it) * 2] }, 0, out)
        val k = Math.round(f * n / sr).toInt(); return maxOf(out[k - 1], out[k], out[k + 1])
    }
    private fun impulse(seconds: Int = 2) = FloatArray(sr * 2 * seconds).also { it[0] = .9f; it[1] = .9f }

    @Test fun reverbTypesDifferAndBiggerRoomsRingLonger() {
        fun tail(type: Float) = rms(run(cfg("rev" to 100f, "rtype" to type), impulse()), sr / 2, sr / 2)
        val all = (0..7).map { tail(it.toFloat()) }
        assertEquals(8, all.map { Math.round(it * 1e9) }.toSet().size)        // eight different spaces
        assertTrue("cathedral rings longer than a small room", all[5] > all[1] * 4)
        assertTrue("hall rings longer than a studio", all[4] > all[3] * 2)
    }

    @Test fun earlyReflectionsArriveBeforeTheTailAndCanBeTurnedOff() {
        fun early(er: Float) = run(cfg("rev" to 100f, "rer" to er), impulse(1)).let { b -> (200 until 1100).maxOf { abs(b[2 * it]) } }
        assertTrue(early(100f) > .05f); assertEquals(0f, early(0f), 1e-6f)
    }

    @Test fun reverbWidthZeroIsMono() {
        val b = run(cfg("rev" to 100f, "rwidth" to 0f), impulse(1))
        for (i in 2000 until 20000) assertEquals(b[2 * i], b[2 * i + 1], 1e-6f)
    }

    @Test fun tempoSyncSetsTheEchoTime() {
        assertEquals(500f, EchoSync.ms(1, 120f, 280f), .01f); assertEquals(250f, EchoSync.ms(4, 120f, 280f), .01f)
        assertEquals(375f, EchoSync.ms(5, 120f, 280f), .01f); assertEquals(280f, EchoSync.ms(0, 120f, 280f), .01f)
        val b = run(cfg("echo" to 100f, "esync" to 4f, "bpm" to 120f, "efb" to 0f, "estraight" to 1f), impulse(1))
        assertTrue(abs(b[2 * 12000]) > .3f)                                   // 1/8 note at 120 BPM = 250 ms = 12000 frames
        assertEquals(0f, b[2 * 13440], 1e-6f)                                 // and not at the free-running 280 ms
    }

    @Test fun expanderLowersQuietSignalsOnly() {
        val quiet = rms(run(cfg("expand" to 100f, "expthr" to -45f), sine(1000.0, .001f)), sr / 2, sr / 2)
        assertTrue(20 * log10(quiet / (.001 / Math.sqrt(2.0))) < -20)
        val loud = rms(run(cfg("expand" to 100f, "expthr" to -45f), sine(1000.0, .2f)), sr / 2, sr / 2)
        assertEquals(.2 / Math.sqrt(2.0), loud, .003)
    }

    @Test fun transientShaperLiftsTheAttackAndLeavesSteadyLevelAlone() {
        fun burst() = FloatArray(sr * 2) { val i = it / 2; if (i < sr / 2) 0f else (.2 * sin(2 * PI * 1000.0 * i / sr)).toFloat() }
        fun head(b: FloatArray) = (sr / 2 until sr / 2 + 200).maxOf { abs(b[2 * it]) }
        val dry = run(cfg(), burst()); val hit = run(cfg("tatk" to 100f), burst()); val soft = run(cfg("tatk" to -100f), burst())
        assertTrue(head(hit) > head(dry) * 1.3f); assertTrue(head(soft) < head(dry) * .8f)
        assertEquals(rms(dry, sr - 4800, 4800), rms(hit, sr - 4800, 4800), .004)
    }

    @Test fun frequencyShifterMovesATonesFrequencyByHertz() {
        val up = run(cfg("fshift" to 200f), sine(1000.0, .5f))
        assertTrue("shifted line ${line(up, 1200.0)}", line(up, 1200.0) > -9f)
        assertTrue("original gone ${line(up, 1000.0)}", line(up, 1000.0) < -40f)
        assertTrue("mirror image suppressed ${line(up, 800.0)}", line(up, 800.0) < -35f)
        val down = run(cfg("fshift" to -300f), sine(1000.0, .5f))
        assertTrue(line(down, 700.0) > -9f); assertTrue(line(down, 1300.0) < -35f)
    }

    @Test fun rotaryChangesTheSoundAndStaysBounded() {
        val a = sine(440.0, .4f, sr * 2); val b = run(cfg("rotary" to 100f, "rotfast" to 1f), a.copyOf())
        var d = 0.0; for (i in sr until a.size) d += abs(a[i] - b[i])
        assertTrue(d / sr > .01); assertTrue(b.all { it == it && abs(it) <= 1f })
    }

    @Test fun allPassKeepsLevelButChangesPhase() {
        val c = cfg(filters = listOf(Filter(FilterType.ALL_PASS, 1000f, 0f, .7f)))
        for (f in listOf(200.0, 1000.0, 5000.0)) assertEquals(.3 / Math.sqrt(2.0), rms(run(c, sine(f, .3f)), sr / 2, sr / 2), .002)
        val a = sine(1000.0, .3f); val b = run(c, a.copyOf())
        assertTrue(abs(a[sr] - b[sr]) + abs(a[sr + 20] - b[sr + 20]) > .1f)
        val p = Preset("x", "AP", "User", false, false, c)
        assertEquals(FilterType.ALL_PASS, PresetCodec.decode(PresetCodec.encode(p).toString()) { "id" }.presets[0].config.filters[0].type)
    }

    @Test fun factoryEffectPresetsAreValid() {
        val fx = Builtins.list.filter { it.category == PresetCodec.EFFECTS }
        assertEquals(10, fx.size)
        for (p in fx) for ((k, v) in p.config.fx) { val d = Fx.map[k] ?: throw AssertionError("${p.name}: $k"); assertTrue("${p.name} $k", v in d.min..d.max) }
        assertEquals(Builtins.list.size, Builtins.list.map { it.id }.toSet().size)
    }

    @Test fun loudnessOfAStereoSineEqualsItsPeakLevel() {
        val l = Loudness(sr)
        for (i in 0 until sr * 5) { val s = (.1 * sin(2 * PI * 997.0 * i / sr)).toFloat(); l.feed(s, s) }
        assertEquals(-20f, l.integrated(), .3f); assertEquals(-20f, l.momentary(), .3f); assertEquals(-20f, l.shortTerm(), .3f)
    }

    @Test fun integratedLoudnessIgnoresSilenceBetweenPassages() {
        val l = Loudness(sr)
        for (i in 0 until sr * 3) { val s = (.1 * sin(2 * PI * 997.0 * i / sr)).toFloat(); l.feed(s, s) }
        for (i in 0 until sr * 6) l.feed(0f, 0f)
        assertEquals(-20f, l.integrated(), .5f)          // the gate removes the silent blocks
        assertTrue(l.momentary() < -100f)
        assertEquals(-120f, Loudness(sr).integrated(), 0f)
    }

    @Test fun truePeakFindsThePeakBetweenSamples() {
        val l = Loudness(sr); var samplePeak = 0f
        for (i in 0 until sr) { val s = (.5 * sin(2 * PI * 12000.0 * i / sr + PI / 4)).toFloat(); samplePeak = maxOf(samplePeak, abs(s)); l.feed(s, s) }
        assertEquals(.3536f, samplePeak, .001f)           // the samples themselves never reach the real peak
        assertEquals(0.0, 20 * log10(l.truePeak / .5), .6)
    }

    @Test fun everyWindowReadsAFullScaleSineAsZeroDb() {
        val n = 4096; val f = 96.0 * sr / n
        for (w in Fft.windows.indices) {
            val out = FloatArray(n / 2); Fft(n, w).spectrumDb(FloatArray(n) { sin(2 * PI * f * it / sr).toFloat() }, 0, out)
            assertEquals(Fft.windows[w], 0f, out[96], .3f)
        }
    }
}
