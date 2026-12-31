package dev.mox.eq.engine

import android.media.audiofx.Visualizer
import androidx.compose.runtime.*
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.Prefs
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Real-time analysis of whichever audio source is selected. Audio threads only copy samples into preallocated rings;
 * the FFT and all UI state updates happen in update(), which screens call while they are visible.
 * Nothing here is simulated: when no source delivers data, [live] is false and the views say so.
 */
object Analyzer {
    const val N = 4096; const val BARS = 64
    const val NONE = 0; const val OUTPUT = 1; const val LAB = 2; const val CAPTURE = 3; const val MIC = 4
    val sourceNames = listOf("Off", "Output mix", "Sound Lab", "Capture engine", "Microphone")

    var source by mutableIntStateOf(NONE)
    var live by mutableStateOf(false)
    var bars by mutableStateOf(FloatArray(BARS) { -120f })
    var hold by mutableStateOf(FloatArray(BARS) { -120f })
    var barsPre by mutableStateOf<FloatArray?>(null)
    var peakL by mutableFloatStateOf(-120f); var peakR by mutableFloatStateOf(-120f)
    var rmsL by mutableFloatStateOf(-120f); var rmsR by mutableFloatStateOf(-120f)
    var holdL by mutableFloatStateOf(-120f); var holdR by mutableFloatStateOf(-120f)
    var corr by mutableFloatStateOf(0f)
    var stereo by mutableStateOf(false)
    var clip by mutableStateOf(false)
    var rate by mutableIntStateOf(48000)
    /** Oscilloscope and vectorscope: the newest samples of each channel, optionally aligned to a rising zero crossing. */
    const val SCOPE = 512; const val SG_W = 160
    var scopeL by mutableStateOf(FloatArray(SCOPE)); var scopeR by mutableStateOf(FloatArray(SCOPE))
    var scopeSpan by mutableIntStateOf(1)          // samples per point: 1, 2, 4 or 8
    var scopeTrigger by mutableStateOf(true)
    /** Spectrogram history in dBFS: SG_W columns of BARS values, written as a ring; [sgPos] is the next column. */
    val sgram = FloatArray(SG_W * BARS) { -140f }
    @Volatile var sgPos = 0
    var sgTick by mutableIntStateOf(0)
    /** Frequency of the strongest spectral peak in Hz (parabolic interpolation between FFT bins), 0 when there is no signal. */
    var peakHz by mutableFloatStateOf(0f)
    var frozen by mutableStateOf(false)
    /** Analysis options: FFT length (index into [fftSizes]), window (see Fft.windows) and spectrum averaging 0..3. */
    val fftSizes = intArrayOf(1024, 2048, 4096)
    var fftSize by mutableIntStateOf(2); var window by mutableIntStateOf(0); var average by mutableIntStateOf(0)
    private val avgK = floatArrayOf(0f, .5f, .8f, .93f); private val avg = FloatArray(BARS) { -140f }
    private var fftKey = -1
    /** Loudness in LUFS (momentary 400 ms, short-term 3 s, integrated since reset) and true peak in dBTP. */
    var lufsM by mutableFloatStateOf(-120f); var lufsS by mutableFloatStateOf(-120f); var lufsI by mutableFloatStateOf(-120f); var truePeakDb by mutableFloatStateOf(-120f)
    @Volatile private var loud: Loudness = Loudness(48000)
    private var loudTick = 0
    fun resetLoudness() { loud = Loudness(srcRate); lufsM = -120f; lufsS = -120f; lufsI = -120f; truePeakDb = -120f }
    private val ringL = FloatArray(N); private val ringR = FloatArray(N)
    val barFreqs = FloatArray(BARS + 1) { 20f * 1000f.pow(it / BARS.toFloat()) }

    private val post = FloatArray(N); private val pre = FloatArray(N)
    @Volatile private var wPost = 0; @Volatile private var wPre = 0
    @Volatile private var tPost = 0L; @Volatile private var tPre = 0L
    @Volatile private var srcRate = 48000; @Volatile private var srcStereo = true
    private val frame = FloatArray(1024); @Volatile private var frameN = 0
    private val lock = Any()
    private var aPkL = 0f; private var aPkR = 0f; private var aSumL = 0.0; private var aSumR = 0.0; private var aSumLR = 0.0; private var aCount = 0
    private var run = 0; @Volatile private var clipped = false
    private var fft = Fft(N); private val fftS = Fft(1024)
    private val db = FloatArray(N / 2); private val work = FloatArray(BARS)
    private var holdTL = 0L; private var holdTR = 0L
    private var viz: Visualizer? = null
    private var idle = false
    /** False while the activity is stopped, so the output tap is not reopened in the background. */
    @Volatile var foreground = true
    private var inLab = false
    private var labSource = -1

    /** Sound Lab keeps its own source choice; entering the Lab brings it back. */
    fun enterLab() {
        inLab = true
        val s = when (LabEngine.mode) { LabEngine.OFF -> if (labSource == MIC) NONE else labSource; LabEngine.MIC -> MIC; else -> LAB }
        if (s >= 0) select(s)
    }
    fun leaveLab() { if (inLab) { inLab = false; labSource = source; if (LabEngine.mode == LabEngine.MIC) LabEngine.stop() } }

    fun select(s: Int) {
        if (s == source) return
        val previous = source
        source = s; live = false; idle = false; clipped = false; clip = false; tPost = 0; tPre = 0
        // Never show meter values from the previous source as readings for the new source.
        bars = FloatArray(BARS) { -120f }; hold = FloatArray(BARS) { -120f }; barsPre = null
        peakL = -120f; peakR = -120f; rmsL = -120f; rmsR = -120f
        holdL = -120f; holdR = -120f; corr = 0f; stereo = false
        run = 0; frameN = 0; frozen = false; peakHz = 0f
        scopeL = FloatArray(SCOPE); scopeR = FloatArray(SCOPE); sgram.fill(-140f); sgTick++; avg.fill(-140f); resetLoudness()
        synchronized(lock) {
            aPkL = 0f; aPkR = 0f; aSumL = 0.0; aSumR = 0.0; aSumLR = 0.0; aCount = 0
        }
        AppLog.add(0, "Analyzer source changed", "ANALYZER", detail = "from=${sourceNames.getOrElse(previous) { "Unknown($previous)" }}\nto=${sourceNames.getOrElse(s) { "Unknown($s)" }}\nsampleRate=$srcRate\nfftSize=$N\nspectrumBands=$BARS")
        if (s == OUTPUT) startOutput() else stopOutput()
    }

    /** Interleaved stereo before processing (for before/after views). */
    fun feedPre(src: Int, b: FloatArray, frames: Int) {
        if (src != source) return
        var w = wPre
        for (i in 0 until frames) { pre[w] = (b[2 * i] + b[2 * i + 1]) * .5f; w = (w + 1) and (N - 1) }
        wPre = w; tPre = System.nanoTime()
    }

    /** Interleaved stereo after processing: spectrum, meters, correlation and clip detection. */
    fun feedPost(src: Int, b: FloatArray, frames: Int, sr: Int) {
        if (src != source) return
        val ld = loud; val meter = ld.sr == sr
        var w = wPost; var pl = 0f; var pr = 0f; var sl = 0.0; var sr2 = 0.0; var slr = 0.0; var r = run
        for (i in 0 until frames) {
            val l = b[2 * i]; val x = b[2 * i + 1]
            post[w] = (l + x) * .5f; ringL[w] = l; ringR[w] = x; w = (w + 1) and (N - 1)
            if (meter) ld.feed(l, x)
            val al = abs(l); val ar = abs(x)
            if (al > pl) pl = al
            if (ar > pr) pr = ar
            sl += l * l; sr2 += x * x; slr += l * x
            if (al >= .999f || ar >= .999f) { if (++r >= 4) clipped = true } else r = 0
        }
        wPost = w; run = r; srcRate = sr; srcStereo = true; frameN = 0
        synchronized(lock) { if (pl > aPkL) aPkL = pl; if (pr > aPkR) aPkR = pr; aSumL += sl; aSumR += sr2; aSumLR += slr; aCount += frames }
        tPost = System.nanoTime()
    }

    /** Mono float input (microphone). */
    fun feedMono(src: Int, b: FloatArray, n: Int, sr: Int) {
        if (src != source) return
        val ld = loud; val meter = ld.sr == sr
        var w = wPost; var pk = 0f; var s = 0.0; var r = run
        for (i in 0 until n) {
            val v = b[i]; post[w] = v; ringL[w] = v; ringR[w] = v; w = (w + 1) and (N - 1)
            if (meter) ld.feed(v, 0f)
            val a = abs(v); if (a > pk) pk = a
            s += v * v
            if (a >= .999f) { if (++r >= 4) clipped = true } else r = 0
        }
        wPost = w; run = r; srcRate = sr; srcStereo = false; frameN = 0
        synchronized(lock) { if (pk > aPkL) aPkL = pk; if (pk > aPkR) aPkR = pk; aSumL += s; aSumR += s; aCount += n }
        tPost = System.nanoTime()
    }

    /** One 8-bit mono frame from android.media.audiofx.Visualizer (output mix). Frames are not contiguous, so each is analysed alone. */
    private fun feedWave8(wv: ByteArray, sr: Int) {
        if (source != OUTPUT) return
        val n = minOf(wv.size, frame.size); var pk = 0f; var s = 0.0; var r = 0; var maxRun = 0
        for (i in 0 until n) {
            val v = ((wv[i].toInt() and 0xFF) - 128) / 128f; frame[i] = v
            val a = abs(v); if (a > pk) pk = a
            s += v * v
            if (a >= .99f) { r++; if (r > maxRun) maxRun = r } else r = 0
        }
        for (i in n until frame.size) frame[i] = 0f
        if (maxRun >= 4) clipped = true
        frameN = n; srcRate = sr; srcStereo = false
        synchronized(lock) { if (pk > aPkL) aPkL = pk; if (pk > aPkR) aPkR = pk; aSumL += s; aSumR += s; aCount += n }
        if (pk > 1f / 128f) tPost = System.nanoTime()
    }

    private fun startOutput() {
        if (viz != null) return
        try {
            val v = Visualizer(0)
            v.setEnabled(false)
            v.setCaptureSize(minOf(1024, Visualizer.getCaptureSizeRange()[1]))
            // The default mode normalises every frame to full scale, which pins the peak meters at -0.1 dB.
            try { v.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) } catch (_: Throwable) {}
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vz: Visualizer?, w: ByteArray?, rate: Int) { if (w != null) feedWave8(w, if (rate > 100000) rate / 1000 else rate) }
                override fun onFftDataCapture(vz: Visualizer?, f: ByteArray?, rate: Int) {}
            }, Visualizer.getMaxCaptureRate(), true, false)
            v.setEnabled(true)
            viz = v
            AppLog.add(0, "Output-mix analysis started (Visualizer, 8-bit mono)", "LAB")
        } catch (e: Throwable) {
            AppLog.add(1, "Output-mix analysis unavailable: ${e.message ?: e.javaClass.simpleName}", "LAB")
        }
    }
    private fun stopOutput() { try { viz?.release() } catch (e: Throwable) {}; viz = null }
    val outputRunning: Boolean get() = viz != null
    fun shutdown() { stopOutput() }

    private fun toBars(spec: FloatArray, n: Int, sr: Int, out: FloatArray) {
        val half = n / 2
        for (i in 0 until BARS) {
            val k0 = barFreqs[i] * n / sr; val k1 = barFreqs[i + 1] * n / sr
            var v: Float
            if (k1 - k0 < 1f) {
                val c = ((k0 + k1) * .5f).coerceIn(1f, half - 2f); val k = c.toInt(); val t = c - k
                v = spec[k] + (spec[k + 1] - spec[k]) * t
            } else {
                v = -140f
                var k = k0.toInt().coerceIn(1, half - 1); val e = k1.toInt().coerceIn(k, half - 1)
                while (k <= e) { if (spec[k] > v) v = spec[k]; k++ }
            }
            out[i] = if (barFreqs[i] > sr * .5f) -140f else v
        }
    }

    private fun dbOf(x: Float) = if (x <= 1e-6f) -120f else 20f * log10(x)

    /** Computes one display frame. Call at the display rate from a background dispatcher while a view is visible. */
    fun update() {
        if (frozen) return
        val now = System.nanoTime()
        val alive = source != NONE && now - tPost < 400_000_000L
        if (!alive && idle) return            // nothing to show and everything already at rest: no state writes, no redraws
        val fall = Prefs.spectrumFall
        val old = bars; val next = FloatArray(BARS)
        val fn = fftSizes[fftSize.coerceIn(0, 2)]
        if (fftKey != fn * 8 + window) { fftKey = fn * 8 + window; fft = Fft(fn, window.coerceIn(0, 3)) }
        if (loud.sr != srcRate && alive) loud = Loudness(srcRate)
        if (alive) {
            val n = frameN
            if (n > 0) { fftS.spectrumDb(frame, 0, db); toBars(db, 1024, srcRate, work) }
            else { fft.spectrumDb(post, (wPost - fn + N) and (N - 1), db); toBars(db, fn, srcRate, work) }
            System.arraycopy(work, 0, instant, 0, BARS)
            val k = avgK[average.coerceIn(0, 3)]
            if (k > 0f) for (i in 0 until BARS) { avg[i] = if (avg[i] < -139f) work[i] else avg[i] * k + work[i] * (1 - k); work[i] = avg[i] } else avg.fill(-140f)
            if (++loudTick >= 6) { loudTick = 0; val ld = loud
                lufsM = ld.momentary(); lufsS = ld.shortTerm(); lufsI = ld.integrated(); truePeakDb = dbOf(ld.truePeak) }
            for (i in 0 until BARS) next[i] = if (work[i] > old[i]) work[i] else maxOf(work[i], old[i] - fall)
        } else { instant.fill(-120f); for (i in 0 until BARS) next[i] = maxOf(-120f, old[i] - fall * 2) }
        bars = next
        if (alive) {
            // Dominant peak, refined between bins.
            val half = (if (frameN > 0) 1024 else fn) / 2; var kMax = 2
            for (k in 2 until half - 1) if (db[k] > db[kMax]) kMax = k
            peakHz = if (db[kMax] < -90f) 0f else {
                val a = db[kMax - 1]; val b = db[kMax]; val c = db[kMax + 1]; val den = a - 2 * b + c
                (kMax + (if (abs(den) > 1e-6f) .5f * (a - c) / den else 0f)) * srcRate / (half * 2)
            }
            val col = sgPos * BARS
            System.arraycopy(work, 0, sgram, col, BARS)
            sgPos = (sgPos + 1) % SG_W; sgTick++
            scope()
        } else peakHz = 0f
        val h = hold; val nh = FloatArray(BARS)
        for (i in 0 until BARS) nh[i] = if (next[i] > h[i]) next[i] else maxOf(next[i], h[i] - .25f)
        hold = nh
        barsPre = if (alive && now - tPre < 400_000_000L) { fft.spectrumDb(pre, (wPre - fn + N) and (N - 1), db); FloatArray(BARS).also { toBars(db, fn, srcRate, it) } } else null
        var pl: Float; var pr: Float; var sl: Double; var sr: Double; var slr: Double; var cnt: Int
        synchronized(lock) { pl = aPkL; pr = aPkR; sl = aSumL; sr = aSumR; slr = aSumLR; cnt = aCount; aPkL = 0f; aPkR = 0f; aSumL = 0.0; aSumR = 0.0; aSumLR = 0.0; aCount = 0 }
        val dl = if (alive) dbOf(pl) else -120f; val dr = if (alive) dbOf(pr) else -120f
        peakL = maxOf(dl, peakL - 1.2f); peakR = maxOf(dr, peakR - 1.2f)
        if (dl >= holdL || now - holdTL > 1_500_000_000L) { holdL = dl; holdTL = now }
        if (dr >= holdR || now - holdTR > 1_500_000_000L) { holdR = dr; holdTR = now }
        if (cnt > 0 && alive) {
            rmsL = rmsL * .6f + .4f * dbOf(sqrt(sl / cnt).toFloat()); rmsR = rmsR * .6f + .4f * dbOf(sqrt(sr / cnt).toFloat())
            if (srcStereo && sl > 1e-9 && sr > 1e-9) corr = corr * .7f + .3f * (slr / sqrt(sl * sr)).toFloat().coerceIn(-1f, 1f)
        } else if (!alive) { rmsL = -120f; rmsR = -120f }
        stereo = srcStereo; rate = srcRate; live = alive
        idle = !alive && next.all { it <= -119.5f } && nh.all { it <= -119.5f } && peakL <= -119.5f && peakR <= -119.5f && holdL <= -119.5f && holdR <= -119.5f
        if (clipped && !clip) { clip = true; AppLog.add(2, "Clipping detected (4+ consecutive full-scale samples)", "LAB") }
    }
    /** The newest spectrum before averaging and fall-off, for pictures that must hit exactly on the beat. */
    val instant = FloatArray(BARS) { -120f }
    /** Set while a visualisation is on screen: the analyser then runs at the display rate. */
    @Volatile var turbo = false

    private fun scope() {
        val sl = FloatArray(SCOPE); val sr = FloatArray(SCOPE)
        if (frameN > 0) {   // 8-bit output-mix snapshots are not contiguous: show the newest snapshot as it is
            for (i in 0 until SCOPE) { val v = frame[minOf(i, frame.size - 1)]; sl[i] = v; sr[i] = v }
        } else {
            val step = 1 shl scopeSpan.coerceIn(0, 3); val len = SCOPE * step; val w = wPost
            var start = w - len
            if (scopeTrigger) {
                // Search backwards for a rising zero crossing of the mono sum so that periodic signals stand still.
                var k = 0
                while (k < N - len - 2) {
                    val a = post[(start - k - 1) and (N - 1)]; val b = post[(start - k) and (N - 1)]
                    if (a < 0f && b >= 0f) { start -= k; break }
                    k++
                }
            }
            for (i in 0 until SCOPE) { val j = (start + i * step) and (N - 1); sl[i] = ringL[j]; sr[i] = ringR[j] }
        }
        scopeL = sl; scopeR = sr
    }
    /** The current spectrum as CSV text (band centre frequency in Hz, level in dBFS). */
    fun spectrumCsv(): String = buildString {
        append("frequency_hz,level_dbfs\n"); val b = bars
        for (i in 0 until BARS) append("%.1f,%.2f\n".format(java.util.Locale.US, kotlin.math.sqrt(barFreqs[i] * barFreqs[i + 1]), b[i]))
    }
    fun clearClip() { clipped = false; clip = false }
}
