package dev.mox.eq.engine

import dev.mox.eq.core.AppLog
import dev.mox.eq.core.BandLayouts
import dev.mox.eq.core.EqConfig
import dev.mox.eq.core.Filter
import dev.mox.eq.core.FilterType
import kotlin.math.*

/** RBJ audio-EQ-cookbook biquads. Coefficients are stored normalised as b0, b1, b2, a1, a2. */
object Biquad {
    fun design(type: Int, f: Double, gDb: Double, q: Double, sr: Double, c: DoubleArray, o: Int) {
        val w = 2 * PI * f.coerceIn(10.0, sr * .45) / sr
        val cw = cos(w); val al = sin(w) / (2 * q.coerceIn(.1, 20.0)); val a = 10.0.pow(gDb / 40)
        val b0: Double; val b1: Double; val b2: Double; val a0: Double; val a1: Double; val a2: Double
        when (type) {
            FilterType.LOW_SHELF -> { val s = 2 * sqrt(a) * al
                b0 = a * ((a + 1) - (a - 1) * cw + s); b1 = 2 * a * ((a - 1) - (a + 1) * cw); b2 = a * ((a + 1) - (a - 1) * cw - s)
                a0 = (a + 1) + (a - 1) * cw + s; a1 = -2 * ((a - 1) + (a + 1) * cw); a2 = (a + 1) + (a - 1) * cw - s }
            FilterType.HIGH_SHELF -> { val s = 2 * sqrt(a) * al
                b0 = a * ((a + 1) + (a - 1) * cw + s); b1 = -2 * a * ((a - 1) + (a + 1) * cw); b2 = a * ((a + 1) + (a - 1) * cw - s)
                a0 = (a + 1) - (a - 1) * cw + s; a1 = 2 * ((a - 1) - (a + 1) * cw); a2 = (a + 1) - (a - 1) * cw - s }
            FilterType.HIGH_PASS -> { b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2; a0 = 1 + al; a1 = -2 * cw; a2 = 1 - al }
            FilterType.LOW_PASS -> { b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2; a0 = 1 + al; a1 = -2 * cw; a2 = 1 - al }
            FilterType.NOTCH -> { b0 = 1.0; b1 = -2 * cw; b2 = 1.0; a0 = 1 + al; a1 = -2 * cw; a2 = 1 - al }
            FilterType.ALL_PASS -> { b0 = 1 - al; b1 = -2 * cw; b2 = 1 + al; a0 = 1 + al; a1 = -2 * cw; a2 = 1 - al }
            FilterType.BAND_PASS -> { b0 = al; b1 = 0.0; b2 = -al; a0 = 1 + al; a1 = -2 * cw; a2 = 1 - al }
            else -> { b0 = 1 + al * a; b1 = -2 * cw; b2 = 1 - al * a; a0 = 1 + al / a; a1 = -2 * cw; a2 = 1 - al / a }
        }
        c[o] = b0 / a0; c[o + 1] = b1 / a0; c[o + 2] = b2 / a0; c[o + 3] = a1 / a0; c[o + 4] = a2 / a0
    }

    /** Magnitude in dB of one biquad at frequency f. */
    fun magDb(c: DoubleArray, o: Int, f: Double, sr: Double): Double {
        val w = 2 * PI * f / sr
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = c[o] + c[o + 1] * c1 + c[o + 2] * c2; val ni = -(c[o + 1] * s1 + c[o + 2] * s2)
        val dr = 1 + c[o + 3] * c1 + c[o + 4] * c2; val di = -(c[o + 3] * s1 + c[o + 4] * s2)
        return 10 * log10(((nr * nr + ni * ni) / (dr * dr + di * di)).coerceAtLeast(1e-12))
    }
}

/** Turns a configuration into the one filter list that every engine and every graph uses. */
object Curve {
    /** [volume] is the media volume 0..1 (loudness compensation). [speaker] is true when speaker protection must act. */
    fun filters(cfg: EqConfig, volume: Float = 1f, speaker: Boolean = false): List<Filter> {
        val out = ArrayList<Filter>(cfg.freqs.size + 16)
        for (i in cfg.freqs.indices) if (abs(cfg.gains[i]) > .01f)
            out.add(Filter(FilterType.PEAK, cfg.freqs[i], cfg.gains[i], BandLayouts.q(cfg.freqs, i)))
        fun add(t: Int, f: Float, g: Float, q: Float) { if (abs(g) > .01f) out.add(Filter(t, f, g, q)) }
        add(FilterType.LOW_SHELF, 110f, cfg.fx("bass"), .707f)
        add(FilterType.PEAK, 1000f, cfg.fx("mid"), .7f)
        add(FilterType.HIGH_SHELF, 6000f, cfg.fx("treble"), .707f)
        val tilt = cfg.fx("tilt")
        add(FilterType.LOW_SHELF, 250f, -tilt, .5f); add(FilterType.HIGH_SHELF, 2500f, tilt, .5f)
        add(FilterType.PEAK, 2500f, cfg.fx("vocal"), 1f)
        add(FilterType.PEAK, 45f, cfg.fx("sub"), 1.2f)
        val lc = cfg.fx("loud") / 100f * (1f - volume.coerceIn(0f, 1f))
        add(FilterType.LOW_SHELF, 100f, lc * 8f, .707f); add(FilterType.HIGH_SHELF, 9000f, lc * 4f, .707f)
        for (f in cfg.filters) if (f.on && (!FilterType.hasGain(f.type) || abs(f.gain) > .01f)) out.add(f)
        if (speaker && cfg.fx("protect") > 0f) out.add(Filter(FilterType.HIGH_PASS, 150f, 0f, .707f))
        return out
    }

    fun logFreqs(n: Int, lo: Float = 20f, hi: Float = 20000f) = FloatArray(n) { lo * (hi / lo).pow(it / (n - 1f)) }

    /** Summed response in dB (without preamp) at each frequency. */
    fun response(filters: List<Filter>, freqs: FloatArray, sr: Double = 48000.0): FloatArray {
        val c = DoubleArray(5); val out = FloatArray(freqs.size)
        for (f in filters) {
            Biquad.design(f.type, f.freq.toDouble(), f.gain.toDouble(), f.q.toDouble(), sr, c, 0)
            for (i in freqs.indices) out[i] += Biquad.magDb(c, 0, freqs[i].toDouble().coerceAtMost(sr * .499), sr).toFloat()
        }
        return out
    }
}

private class Comb(n: Int) {
    val b = FloatArray(n); var len = n; var i = 0; var s = 0f
    fun run(x: Float, fb: Float, damp: Float): Float {
        val o = b[i]; s = o * (1 - damp) + s * damp + 1e-18f; b[i] = x + s * fb
        if (++i >= len) i = 0
        return o
    }
}

private class AllP(n: Int) {
    val b = FloatArray(n); var i = 0
    fun run(x: Float, g: Float): Float { val o = b[i]; b[i] = x + o * g; if (++i == b.size) i = 0; return o - x }
}

/** Character of each reverb type: comb-length scale, feedback bias, damping bias, early-reflection level. */
object ReverbTypes {
    val names = listOf("Room", "Small room", "Large room", "Studio", "Hall", "Cathedral", "Plate", "Spring")
    val scale = floatArrayOf(1f, .6f, 1.3f, .8f, 1.7f, 2.2f, .9f, .5f)
    val fbBias = floatArrayOf(0f, -.06f, .02f, -.10f, .05f, .08f, .04f, .06f)
    val dampBias = floatArrayOf(0f, .10f, 0f, .15f, -.05f, -.10f, -.20f, .05f)
    val early = floatArrayOf(.30f, .45f, .30f, .20f, .20f, .10f, 0f, 0f)
    /** All-pass gain offset: plates are dense, springs are sparse and fluttery. */
    val diffBias = floatArrayOf(0f, 0f, 0f, .08f, .04f, .08f, .18f, -.18f)
}

/**
 * Schroeder/Freeverb-style reverb with switchable room types, pre-delay, six early reflections, adjustable
 * diffusion and stereo width. Delay lengths are scaled from 44.1 kHz to the working rate and by the room type.
 */
private class Reverb(val sr: Int) {
    private fun n(x: Int) = maxOf(8, (x.toLong() * sr / 44100).toInt())
    private val baseL = intArrayOf(1116, 1188, 1277, 1356); private val baseR = intArrayOf(1139, 1211, 1300, 1379)
    private val cl = Array(4) { Comb(n(baseL[it]) * 23 / 10 + 4) }
    private val cr = Array(4) { Comb(n(baseR[it]) * 23 / 10 + 4) }
    private val al = Array(2) { AllP(n(intArrayOf(556, 441)[it])) }
    private val ar = Array(2) { AllP(n(intArrayOf(579, 464)[it])) }
    private val pd = FloatArray(sr / 4 + 2); private var pi = 0
    private val tapMs = floatArrayOf(7f, 11f, 17f, 23f, 31f, 41f); private val tapG = floatArrayOf(.8f, .7f, .6f, .5f, .4f, .3f)
    private val taps = IntArray(6)
    private var type = -1
    var oL = 0f; var oR = 0f
    fun clear() { for (c in cl) { c.b.fill(0f); c.s = 0f }; for (c in cr) { c.b.fill(0f); c.s = 0f }; for (x in al) x.b.fill(0f); for (x in ar) x.b.fill(0f); pd.fill(0f); oL = 0f; oR = 0f }
    private fun setType(t: Int) {
        type = t; val sc = ReverbTypes.scale[t]
        for (k in 0 until 4) {
            cl[k].len = (n(baseL[k]) * sc).toInt().coerceIn(8, cl[k].b.size); if (cl[k].i >= cl[k].len) cl[k].i = 0
            cr[k].len = (n(baseR[k]) * sc).toInt().coerceIn(8, cr[k].b.size); if (cr[k].i >= cr[k].len) cr[k].i = 0
        }
        for (k in 0 until 6) taps[k] = (tapMs[k] * sc * sr / 1000f).toInt()
    }
    fun run(l: Float, r: Float, fb: Float, damp: Float, pre: Int, t: Int, diff: Float, early: Float, width: Float) {
        if (t != type) setType(t)
        pd[pi] = (l + r) * .03f
        var ri = pi - pre; if (ri < 0) ri += pd.size
        val x = pd[ri]
        var a = 0f; var b = 0f
        for (k in 0 until 4) { a += cl[k].run(x, fb, damp); b += cr[k].run(x, fb, damp) }
        for (k in 0 until 2) { a = al[k].run(a, diff); b = ar[k].run(b, diff) }
        a *= 4f; b *= 4f
        if (early > 0f) {
            var el = 0f; var er = 0f
            for (k in 0 until 6) { var j = ri - taps[k]; if (j < 0) j += pd.size; val v = pd[j] * tapG[k]; if (k and 1 == 0) { el += v; er += v * .3f } else { er += v; el += v * .3f } }
            a += el * early * 20f; b += er * early * 20f
        }
        if (++pi == pd.size) pi = 0
        val m = (a + b) * .5f; val sd = (a - b) * .5f * width
        oL = m + sd; oR = m - sd
    }
}

/** Tempo-synchronised echo times: a note value at a tempo instead of milliseconds. */
object EchoSync {
    val names = listOf("Off", "1/4", "1/4 dotted", "1/4 triplet", "1/8", "1/8 dotted", "1/8 triplet", "1/16")
    private val beats = floatArrayOf(0f, 1f, 1.5f, 2f / 3f, .5f, .75f, 1f / 3f, .25f)
    fun ms(mode: Int, bpm: Float, freeMs: Float): Float =
        if (mode <= 0 || mode >= beats.size) freeMs else (60000f / bpm.coerceIn(30f, 300f) * beats[mode]).coerceIn(20f, 1990f)
}

/** Stereo ping-pong delay. Buffers are allocated once; process() is allocation-free. */
private class StereoEcho(private val sr: Int) {
    private val capacity = sr * 2
    private val left = FloatArray(capacity)
    private val right = FloatArray(capacity)
    private var write = 0
    var outL = 0f; private set
    var outR = 0f; private set
    private var lpL = 0f; private var lpR = 0f
    /** [tone] 0..1 low-passes the feedback path (tape-style darkening); [straight] keeps repeats on their own side. */
    fun run(l: Float, r: Float, delayMs: Float, feedback: Float, tone: Float, straight: Boolean) {
        val d = (delayMs * sr / 1000f).toInt().coerceIn(1, capacity - 1)
        val read = (write - d + capacity) % capacity
        outL = left[read]
        outR = right[read]
        val k = 1f - tone * .92f
        lpL += (outL - lpL) * k + 1e-18f; lpR += (outR - lpR) * k + 1e-18f
        // Cross-feedback creates alternating stereo repeats without an artificial widening stage.
        left[write] = (l + (if (straight) lpL else lpR) * feedback).coerceIn(-2f, 2f)
        right[write] = (r + (if (straight) lpR else lpL) * feedback).coerceIn(-2f, 2f)
        if (++write == capacity) write = 0
    }
    fun clear() { left.fill(0f); right.fill(0f); write = 0; outL = 0f; outR = 0f; lpL = 0f; lpR = 0f }
}

/**
 * Stereo float processing chain used by every MOX DSP path (Sound Lab generator and player, playback capture).
 * configure() runs on any thread and publishes an immutable parameter block; process() allocates nothing.
 */
class DspChain {
    private class P(val sr: Int, val n: Int, val c: DoubleArray, val aux: DoubleArray, val pre: Double, val postL: Double, val postR: Double,
                    val pol: Boolean, val swap: Boolean, val mono: Boolean, val echoMix: Float, val echoTime: Float, val echoFb: Float, val tube: Float, val tape: Float, val tubeD: Float, val tapeD: Float,
                    val tubeDen: Float, val tapeDen: Float, val exc: Float, val sub: Float, val mg: Float, val sg: Float, val xf: Float,
                    val haas: Int, val wet: Float, val fb: Float, val damp: Float, val comp: Boolean, val thr: Float, val slope: Float,
                    val makeup: Float, val atk: Float, val rel: Float, val agc: Boolean, val limOn: Boolean, val lim: Float, val limRel: Float,
                    val dither: Boolean, val rack: RackParams, val preDelay: Int, val echoTone: Float, val echoStraight: Boolean,
                    val rvType: Int, val rvDiff: Float, val rvEarly: Float, val rvWidth: Float)

    companion object { const val MAX_STAGES = 64; private const val HB = 4096; private val T25 = tanh(.25f) }

    @Volatile private var p: P? = null
    @Volatile private var rv: Reverb = Reverb(48000)
    @Volatile private var echo: StereoEcho = StereoEcho(48000)
    @Volatile private var rack: FxRack = FxRack(48000)
    // Smoothed gains: a preamp, boost or balance change glides over about 10 ms instead of stepping (no clicks).
    private var sPre = -1.0; private var sPostL = 1f; private var sPostR = 1f
    /** Number of times a non-finite sample was caught and the chain state was cleared. */
    @Volatile var faults = 0
    private val z = DoubleArray(MAX_STAGES * 4)
    private val za = DoubleArray(4 * 4)
    private val hb = Array(2) { FloatArray(HB) }
    private var hi = 0; private var flip = 1f; private var prev = 0.0
    private var env = 1f; private var cenv = 0f; private var rms = .01f; private var agc = 1f; private var seed = 0x2545F491
    /** Share of real time spent in process() over the last second, in percent, and the slowest block in microseconds. */
    @Volatile var loadPercent = 0f; @Volatile var maxBlockUs = 0
    private var perfNs = 0L; private var perfFrames = 0; private var perfMax = 0L
    /** Current limiter gain 0..1 and compressor gain reduction in dB, for diagnostics. */
    @Volatile var limiterGain = 1f; @Volatile var compReduction = 0f
    @Volatile private var lastDiagSignature = 0
    @Volatile private var lastDiagAt = 0L
    val sampleRate: Int get() = p?.sr ?: 48000
    val stages: Int get() = p?.n ?: 0

    fun configure(cfg: EqConfig, sr: Int, volume: Float = 1f, speaker: Boolean = false) {
        val fs = Curve.filters(cfg, volume, speaker).take(MAX_STAGES)
        // Emit a compact, throttled DSP configuration record rather than logging every audio block.
        val diag = buildString {
            append(sr).append('|').append(speaker).append('|').append((volume * 100).toInt()).append('|')
            append(cfg.toJson().toString())
        }
        val signature = diag.hashCode()
        val now = android.os.SystemClock.elapsedRealtime()
        if (signature != lastDiagSignature && now - lastDiagAt >= 750L) {
            lastDiagSignature = signature; lastDiagAt = now
            val active = dev.mox.eq.core.Fx.all.filter { kotlin.math.abs(cfg.fx(it.key) - it.def) > 0.001f }
                .joinToString { "${it.key}=${"%.2f".format(java.util.Locale.US, cfg.fx(it.key))}${it.unit}" }
            AppLog.add(0, "DSP chain configured", "DSP", detail = "sampleRate=$sr Hz\ninputVolume=${"%.2f".format(java.util.Locale.US, volume)}\nspeakerProtection=$speaker\nbiquadStages=${fs.size}/$MAX_STAGES\ncustomFilters=${cfg.filters.count { it.on }}\npreamp=${cfg.preamp} dB\nactiveParameters=${active.ifBlank { "defaults" }}\nlimiter=${cfg.fx("limiter") > 0f}\nceiling=${cfg.fx("ceiling")} dB")
        }
        val c = DoubleArray(fs.size * 5)
        fs.forEachIndexed { i, f -> Biquad.design(f.type, f.freq.toDouble(), f.gain.toDouble(), f.q.toDouble(), sr.toDouble(), c, i * 5) }
        val aux = DoubleArray(20)
        Biquad.design(FilterType.HIGH_PASS, 3000.0, 0.0, .707, sr.toDouble(), aux, 0)
        Biquad.design(FilterType.LOW_PASS, 100.0, 0.0, .707, sr.toDouble(), aux, 5)
        Biquad.design(FilterType.LOW_PASS, 60.0, 0.0, .707, sr.toDouble(), aux, 10)
        Biquad.design(FilterType.LOW_PASS, 700.0, 0.0, .707, sr.toDouble(), aux, 15)
        fun v(k: String) = cfg.fx(k)
        val protecting = speaker && v("protect") > 0f
        val boost = if (protecting) minOf(v("boost"), 4f) else v("boost")
        val bal = v("balance")
        val post = 10.0.pow(boost / 20.0)
        val tube = v("tube") / 100f; val tape = v("tape") / 100f
        val tubeD = 1f + 4f * tube; val tapeD = 1f + 3f * tape
        val a = v("comp") / 100f
        val ceil = if (protecting) minOf(v("ceiling"), -3f) else v("ceiling")
        val rt = v("rtype").toInt().coerceIn(0, ReverbTypes.names.lastIndex)
        val echoMs = EchoSync.ms(v("esync").toInt(), v("bpm"), v("etime"))
        if (rv.sr != sr) { rv = Reverb(sr); echo = StereoEcho(sr); rack = FxRack(sr) }
        p = P(sr, fs.size, c, aux, 10.0.pow(cfg.preamp / 20.0),
            post * 10.0.pow((if (bal > 0) -bal * .3 else 0.0) / 20), post * 10.0.pow((if (bal < 0) bal * .3 else 0.0) / 20),
            v("pol") > 0, v("swap") > 0, v("mono") > 0, v("echo") / 100f, echoMs, v("efb") / 100f, tube, tape, tubeD, tapeD, tanh(tubeD + .25f) - T25, tanh(tapeD),
            v("exc") / 100f, v("subh") / 100f, 10f.pow(v("midg") / 20), 10f.pow(v("sideg") / 20) * v("width") / 100f, v("xfeed") / 100f * .6f,
            (v("haas") * sr / 1000f).toInt().coerceIn(-(HB - 1), HB - 1), v("rev") / 100f,
            (.7f + .28f * v("room") / 100f + ReverbTypes.fbBias[rt]).coerceIn(.4f, .985f), (v("damp") / 100f + ReverbTypes.dampBias[rt]).coerceIn(0f, .95f),
            a > 0f, -6f - 30f * a, 1f - 1f / (1f + 5f * a), a * 6f, 1f - exp(-1f / (.010f * sr)), 1f - exp(-1f / (.150f * sr)),
            v("agc") > 0, v("limiter") > 0, 10f.pow(ceil / 20), 1f - exp(-1f / (.280f * sr)), v("dither") > 0,
            RackParams(cfg, sr), (v("predelay") * sr / 1000f).toInt().coerceIn(0, sr / 8), v("etone") / 100f, v("estraight") > 0,
            rt, (.2f + .6f * v("rdiff") / 100f + ReverbTypes.diffBias[rt]).coerceIn(.1f, .85f), ReverbTypes.early[rt] * v("rer") / 50f, v("rwidth") / 100f)
    }

    fun reset() { z.fill(0.0); za.fill(0.0); hb[0].fill(0f); hb[1].fill(0f); echo.clear(); rv.clear(); rack.reset(); prev = 0.0; sPre = -1.0; env = 1f; cenv = 0f; rms = .01f; agc = 1f }

    private fun aux(c: DoubleArray, k: Int, zo: Int, x: Double): Double {
        val o = k * 5
        val y = c[o] * x + za[zo]
        za[zo] = c[o + 1] * x - c[o + 3] * y + za[zo + 1]
        za[zo + 1] = c[o + 2] * x - c[o + 4] * y
        return y
    }

    private fun noise(): Float { seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5); return seed / 2147483648f }

    /** In-place processing of [frames] interleaved stereo frames. */
    fun process(b: FloatArray, frames: Int) {
        val p = p ?: return
        val t0 = System.nanoTime()
        val c = p.c; val n = p.n; val ax = p.aux; val rv = rv; val rack = rack; val rp = p.rack
        if (sPre < 0) { sPre = p.pre; sPostL = p.postL.toFloat(); sPostR = p.postR.toFloat() }
        val smooth = 1f - exp(-1f / (.010f * p.sr))
        var cg = 0f
        for (i in 0 until frames) {
            var l = b[2 * i].toDouble() + 1e-20; var r = b[2 * i + 1].toDouble() + 1e-20
            // A non-finite input sample is replaced by silence before it can reach any filter or delay line.
            if (l != l || r != r || abs(l) > 1e6 || abs(r) > 1e6) { l = 0.0; r = 0.0; faults++ }
            if (p.pol) { l = -l; r = -r }
            if (p.swap) { val t = l; l = r; r = t }
            if (p.mono) { l = (l + r) * .5; r = l }
            sPre += (p.pre - sPre) * smooth
            l *= sPre; r *= sPre
            var k = 0
            while (k < n) {
                val o = k * 5; val s = k * 4
                var y = c[o] * l + z[s]; z[s] = c[o + 1] * l - c[o + 3] * y + z[s + 1]; z[s + 1] = c[o + 2] * l - c[o + 4] * y; l = y
                y = c[o] * r + z[s + 2]; z[s + 2] = c[o + 1] * r - c[o + 3] * y + z[s + 3]; z[s + 3] = c[o + 2] * r - c[o + 4] * y; r = y
                k++
            }
            var fl = l.toFloat(); var fr = r.toFloat()
            if (p.tube > 0f) {
                fl += ((tanh(p.tubeD * fl + .25f) - T25) / p.tubeDen - fl) * p.tube
                fr += ((tanh(p.tubeD * fr + .25f) - T25) / p.tubeDen - fr) * p.tube
            }
            if (p.tape > 0f) { fl += (tanh(p.tapeD * fl) / p.tapeDen - fl) * p.tape; fr += (tanh(p.tapeD * fr) / p.tapeDen - fr) * p.tape }
            if (p.exc > 0f) {
                fl += tanh(3f * aux(ax, 0, 0, fl.toDouble()).toFloat()) * p.exc * .3f
                fr += tanh(3f * aux(ax, 0, 2, fr.toDouble()).toFloat()) * p.exc * .3f
            }
            if (p.sub > 0f) {
                val lo = aux(ax, 1, 4, (fl + fr) * .5)
                if (lo > 0 && prev <= 0) flip = -flip
                prev = lo
                val s = aux(ax, 2, 6, flip * abs(lo)).toFloat() * p.sub * 2f
                fl += s; fr += s
            }
            if (rp.active) { rack.process(fl, fr, rp); fl = rack.outL; fr = rack.outR }
            val mid = (fl + fr) * .5f * p.mg; val side = (fl - fr) * .5f * p.sg
            fl = mid + side; fr = mid - side
            if (p.xf > 0f) {
                val a = aux(ax, 3, 8, fl.toDouble()).toFloat(); val d = aux(ax, 3, 10, fr.toDouble()).toFloat()
                val dry = 1f - p.xf * .5f
                fl = fl * dry + d * p.xf; fr = fr * dry + a * p.xf
            }
            if (p.haas != 0) {
                val ch = if (p.haas > 0) 1 else 0
                val d = (hi - abs(p.haas) + HB) and (HB - 1)
                hb[ch][hi] = if (ch == 1) fr else fl
                if (ch == 1) fr = hb[1][d] else fl = hb[0][d]
                hi = (hi + 1) and (HB - 1)
            }
            // Advance time-based buffers while bypassed, but stop feeding new input.
            // Existing tails decay instead of freezing and reappearing when re-enabled.
            val reverbInL = if (p.wet > 0f) fl else 0f
            val reverbInR = if (p.wet > 0f) fr else 0f
            rv.run(reverbInL, reverbInR, p.fb, p.damp, p.preDelay, p.rvType, p.rvDiff, p.rvEarly, p.rvWidth)
            if (p.wet > 0f) {
                // Equal-power blend avoids the level jump caused by adding wet on top of dry.
                // Dry stays at full level up to 50%, and the wet side rises early so the effect is obvious.
                val dry = if (p.wet <= .5f) 1f else cos((p.wet - .5f) * PI.toFloat()).toFloat()
                val wet = sin(minOf(1f, p.wet * 1.5f) * (PI * .5f)).toFloat()
                fl = fl * dry + rv.oL * wet
                fr = fr * dry + rv.oR * wet
            }
            val echoInL = if (p.echoMix > 0f) fl else 0f
            val echoInR = if (p.echoMix > 0f) fr else 0f
            echo.run(echoInL, echoInR, p.echoTime, p.echoFb, p.echoTone, p.echoStraight)
            if (p.echoMix > 0f) {
                val dry = if (p.echoMix <= .5f) 1f else cos((p.echoMix - .5f) * PI.toFloat()).toFloat()
                val wet = sin(minOf(1f, p.echoMix * 1.5f) * (PI * .5f)).toFloat()
                fl = fl * dry + echo.outL * wet
                fr = fr * dry + echo.outR * wet
            }
            if (p.comp) {
                val pk = max(abs(fl), abs(fr))
                cenv += (pk - cenv) * (if (pk > cenv) p.atk else p.rel)
                val over = 20f * log10(cenv + 1e-9f) - p.thr
                cg = if (over > 0f) -over * p.slope else 0f
                val g = 10f.pow((cg + p.makeup) / 20f)
                fl *= g; fr *= g
            }
            sPostL += (p.postL.toFloat() - sPostL) * smooth; sPostR += (p.postR.toFloat() - sPostR) * smooth
            fl *= sPostL; fr *= sPostR
            if (p.agc) {
                rms = rms * .9995f + (fl * fl + fr * fr) * .5f * .0005f
                agc += ((.126f / sqrt(rms + 1e-8f)).coerceIn(.25f, 4f) - agc) * .0002f
                fl *= agc; fr *= agc
            }
            if (p.limOn) {
                val pk = max(abs(fl), abs(fr))
                val tg = if (pk > p.lim) p.lim / pk else 1f
                env = if (tg < env) tg else env + (tg - env) * p.limRel
                fl *= env; fr *= env
            }
            if (p.dither) { fl += (noise() - noise()) / 65536f; fr += (noise() - noise()) / 65536f }
            // NaN/Infinity guard: a non-finite value would otherwise live on in the filter states forever.
            if (fl != fl || fr != fr || abs(fl) > 1e6f || abs(fr) > 1e6f) { reset(); faults++; fl = 0f; fr = 0f }
            b[2 * i] = if (fl > 1f) 1f else if (fl < -1f) -1f else fl
            b[2 * i + 1] = if (fr > 1f) 1f else if (fr < -1f) -1f else fr
        }
        limiterGain = env; compReduction = cg
        val dt = System.nanoTime() - t0
        perfNs += dt; perfFrames += frames; if (dt > perfMax) perfMax = dt
        if (perfFrames >= p.sr) {
            loadPercent = (perfNs / (perfFrames * 1e9 / p.sr) * 100).toFloat(); maxBlockUs = (perfMax / 1000).toInt()
            perfNs = 0; perfFrames = 0; perfMax = 0
        }
    }
}

/** Radix-2 FFT with a Hann window. All buffers are preallocated. */
class Fft(val n: Int, window: Int = 0) {
    companion object { val windows = listOf("Hann", "Hamming", "Blackman", "Rectangular") }
    private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
    private val win = FloatArray(n) { val t = 2 * PI * it / (n - 1); when (window) {
        1 -> .54 - .46 * cos(t); 2 -> .42 - .5 * cos(t) + .08 * cos(2 * t); 3 -> 1.0; else -> .5 - .5 * cos(t) }.toFloat() }
    /** Half the window sum: the magnitude a full-scale sine produces in its bin, so 0 dB always means full scale. */
    private val norm = win.sum().let { (it / 2f) * (it / 2f) }
    private val re = FloatArray(n); private val im = FloatArray(n)
    private val rev = IntArray(n).also { r -> val bits = Integer.numberOfTrailingZeros(n); for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits) }

    /** Reads n samples from the ring [x] starting at [start]; writes n/2 values in dBFS (0 dB = full-scale sine) to [outDb]. */
    fun spectrumDb(x: FloatArray, start: Int, outDb: FloatArray) {
        for (i in 0 until n) { re[rev[i]] = x[(start + i) % x.size] * win[i]; im[rev[i]] = 0f }
        var len = 2
        while (len <= n) {
            val half = len / 2; val step = n / len
            var i = 0
            while (i < n) {
                for (j in 0 until half) {
                    val wr = cosT[j * step]; val wi = -sinT[j * step]
                    val a = i + j; val b = a + half
                    val tr = re[b] * wr - im[b] * wi; val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                }
                i += len
            }
            len = len shl 1
        }
        for (k in 0 until n / 2) outDb[k] = 10f * log10((re[k] * re[k] + im[k] * im[k]) / norm + 1e-12f)
    }
}
