package dev.mox.eq.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.net.Uri
import androidx.compose.runtime.*
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.Prefs
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Sound Lab audio: test tone, sweep and noise generators, a local file player, and microphone analysis.
 * Generator and player audio runs through the MOX DSP chain inside the app, so its before/after measurements are exact.
 */
object LabEngine {
    const val OFF = 0; const val TONE = 1; const val SWEEP = 2; const val WHITE = 3; const val PINK = 4; const val FILE = 5; const val MIC = 6
    const val SQUARE = 7; const val TRIANGLE = 8; const val SAW = 9; const val IMPULSE = 10
    val names = listOf("Off", "Sine tone", "Sweep", "White noise", "Pink noise", "File", "Microphone", "Square", "Triangle", "Sawtooth", "Impulse")
    /** Generator modes in the order the screen offers them. */
    val generators = intArrayOf(TONE, SQUARE, TRIANGLE, SAW, SWEEP, WHITE, PINK, IMPULSE)
    /** Band-limiting correction for square and sawtooth edges (polyBLEP), so they do not alias audibly. */
    private fun blep(t0: Double, dt: Double): Double {
        var t = t0
        return if (t < dt) { t /= dt; t + t - t * t - 1.0 } else if (t > 1.0 - dt) { t = (t - 1.0) / dt; t * t + t + t + 1.0 } else 0.0
    }
    var mode by mutableIntStateOf(OFF)
    var freq by mutableFloatStateOf(1000f)
    var levelDb by mutableFloatStateOf(-20f)
    var sweepSec by mutableFloatStateOf(10f)
    var channel by mutableIntStateOf(0)            // 0 both, 1 left, 2 right
    var throughDsp by mutableStateOf(true)
    var sweepFreq by mutableFloatStateOf(20f)
    var info by mutableStateOf("")
    var fileName by mutableStateOf("")
    val chain = DspChain()
    /** Output underruns reported by Android for the current Sound Lab stream. */
    var underruns by mutableIntStateOf(0)
    /** File player transport. */
    var paused by mutableStateOf(false)
    var posMs by mutableLongStateOf(0L); var durMs by mutableLongStateOf(0L)
    @Volatile private var seekReq = -1L
    fun seek(ms: Long) { seekReq = ms.coerceAtLeast(0L); posMs = ms }
    @Volatile var rate = 48000
        private set
    @Volatile private var run = false
    private var th: Thread? = null

    private fun track(sr: Int): AudioTrack {
        val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(fmt).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(min * (1 shl Prefs.dspBuffer.coerceIn(0, 2))).build()
        info = "$sr Hz stereo float, output buffer ${t.bufferSizeInFrames * 1000 / sr} ms"
        return t
    }

    private fun setRate(sr: Int) { rate = sr; chain.reset(); dev.mox.eq.core.AudioState.applyNow() }

    fun stop() {
        run = false
        val t = th; th = null
        if (t != null && t != Thread.currentThread()) try { t.join(600) } catch (e: InterruptedException) {}
        mode = OFF; paused = false; seekReq = -1L
        AppLog.add(0, "Sound Lab stop requested", "LAB")
    }

    fun start(ctx: Context, m: Int, uri: Uri? = null) {
        stop()
        if (m == OFF) return
        run = true; mode = m
        AppLog.add(0, "Sound Lab session requested: ${names[m]}", "LAB", detail = "sampleRate=$rate\nthroughDsp=$throughDsp\nfrequency=${freq} Hz\nlevel=${levelDb} dBFS\nchannel=$channel\nbufferMultiplier=${Prefs.dspBuffer}")
        Analyzer.select(if (m == MIC) Analyzer.MIC else Analyzer.LAB)
        val app = ctx.applicationContext
        th = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            try {
                when (m) { MIC -> mic(); FILE -> file(app, uri!!); else -> generate(m) }
            } catch (e: Throwable) { AppLog.add(2, "Sound Lab audio error: ${e.message ?: e.javaClass.simpleName}", "LAB", error = e) }
            run = false
            if (th == Thread.currentThread() || th == null) mode = OFF
        }, "mox-lab").also { it.start() }
    }

    var exportInfo by mutableStateOf("")
    @Volatile private var exporting = false

    /**
     * Decodes [input], runs it through a separate MOX DSP chain with the current settings, and writes a 16-bit
     * stereo WAV to [output]. Runs on its own thread, faster than real time; only files the user picked are touched.
     */
    fun export(ctx: Context, input: Uri, output: Uri) {
        if (exporting) return
        exporting = true; exportInfo = "Exporting…"
        val app = ctx.applicationContext; val cfg = dev.mox.eq.core.AudioState.config()
        Thread({
            val ex = MediaExtractor(); var codec: MediaCodec? = null; var frames = 0L; var sr = 48000
            try {
                ex.setDataSource(app, input, null)
                var fmt: MediaFormat? = null
                for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { ex.selectTrack(i); fmt = f; break } }
                if (fmt == null) throw IllegalArgumentException("no audio track in this file")
                val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); codec = c
                c.configure(fmt, null, null, 0); c.start()
                sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var chs = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val dur = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
                val dsp = DspChain(); var configured = false
                val bi = MediaCodec.BufferInfo(); val block = 1024; val buf = FloatArray(block * 2); val bytes = ByteArray(block * 4)
                val pfd = app.contentResolver.openFileDescriptor(output, "rwt") ?: throw java.io.IOException("cannot open the destination")
                pfd.use { fd -> java.io.FileOutputStream(fd.fileDescriptor).use { out ->
                    out.write(ByteArray(44))
                    var inDone = false; var done = false
                    while (!done && exporting) {
                        if (!inDone) { val ii = c.dequeueInputBuffer(5000)
                            if (ii >= 0) { val n = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                                if (n < 0) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true } else { c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() } } }
                        val oi = c.dequeueOutputBuffer(bi, 5000)
                        if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val o = c.outputFormat; sr = o.getInteger(MediaFormat.KEY_SAMPLE_RATE); chs = o.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                        else if (oi >= 0) {
                            if (!configured) { dsp.configure(cfg, sr); configured = true }
                            val sb = c.getOutputBuffer(oi)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val total = bi.size / 2 / chs; var pos = 0
                            while (pos < total) {
                                val n = minOf(block, total - pos)
                                for (i in 0 until n) { val l = sb.get((pos + i) * chs) / 32768f; buf[2 * i] = l; buf[2 * i + 1] = if (chs > 1) sb.get((pos + i) * chs + 1) / 32768f else l }
                                dsp.process(buf, n)
                                for (i in 0 until n * 2) { val v = Math.round(buf[i] * 32767f).coerceIn(-32768, 32767); bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte() }
                                out.write(bytes, 0, n * 4); frames += n; pos += n
                            }
                            if (dur > 0) exportInfo = "Exporting… ${(bi.presentationTimeUs * 100 / dur).coerceIn(0, 100)} %"
                            c.releaseOutputBuffer(oi, false)
                            if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                        }
                    }
                    // Go back and fill in the WAV header now that the length is known.
                    val data = frames * 4
                    val h = java.nio.ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                    h.put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
                        .putInt(sr).putInt(sr * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(data.toInt())
                    out.channel.position(0); out.write(h.array())
                } }
                exportInfo = "Exported %.1f s at %d Hz, 16-bit stereo WAV".format(frames.toFloat() / sr, sr)
                AppLog.add(0, "Processed audio exported", "LAB", detail = "frames=$frames\nsampleRate=$sr\nformat=WAV PCM 16-bit stereo\ndspFaults=${dsp.faults}")
            } catch (e: Throwable) {
                exportInfo = "Export failed: ${e.message ?: e.javaClass.simpleName}"
                AppLog.add(2, "Processed-audio export failed: ${e.message ?: e.javaClass.simpleName}", "LAB", error = e)
            } finally { try { codec?.stop() } catch (e: Throwable) {}; codec?.release(); ex.release(); exporting = false }
        }, "mox-export").start()
    }

    private fun generate(m: Int) {
        val sr = 48000; setRate(sr)
        val t = track(sr); val frames = 480; val buf = FloatArray(frames * 2)
        var phase = 0.0; var pos = 0.0; var seed = 0x13579BDF; var tick = 0
        var b0 = 0f; var b1 = 0f; var b2 = 0f; var b3 = 0f; var b4 = 0f; var b5 = 0f; var b6 = 0f
        t.play()
        AppLog.add(0, "Generator started: ${names[m]}", "LAB", detail = "sampleRate=$sr Hz\nformat=PCM_FLOAT\nchannels=stereo\nblockFrames=$frames\noutputBufferFrames=${t.bufferSizeInFrames}")
        try {
            while (run) {
                val amp = 10f.pow(levelDb / 20f); val f = freq.toDouble(); val dur = sweepSec.toDouble(); val ch = channel
                for (i in 0 until frames) {
                    val s: Float = when (m) {
                        TONE -> { phase += 2 * PI * f / sr; if (phase > 2 * PI) phase -= 2 * PI; sin(phase).toFloat() }
                        SWEEP -> {
                            val cf = 20.0 * 1000.0.pow(pos / dur)
                            phase += 2 * PI * cf / sr; if (phase > 2 * PI) phase -= 2 * PI
                            pos += 1.0 / sr; if (pos >= dur) pos = 0.0
                            sin(phase).toFloat()
                        }
                        SQUARE, SAW, TRIANGLE -> {
                            val dt = (f / sr).coerceIn(1e-5, .45); phase += dt; if (phase >= 1.0) phase -= 1.0
                            when (m) {
                                SAW -> (2 * phase - 1 - blep(phase, dt)).toFloat()
                                SQUARE -> ((if (phase < .5) 1.0 else -1.0) + blep(phase, dt) - blep((phase + .5) % 1.0, dt)).toFloat() * .8f
                                else -> (4 * kotlin.math.abs(phase - .5) - 1).toFloat()
                            }
                        }
                        IMPULSE -> { val o = if (tick == 0) 1f else 0f; if (++tick >= sr) tick = 0; o }   // one single-sample click per second
                        else -> {
                            seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5)
                            val w = seed / 2147483648f
                            if (m == WHITE) w * .5f else {   // Paul Kellet's pink filter
                                b0 = .99886f * b0 + w * .0555179f; b1 = .99332f * b1 + w * .0750759f; b2 = .96900f * b2 + w * .1538520f
                                b3 = .86650f * b3 + w * .3104856f; b4 = .55000f * b4 + w * .5329522f; b5 = -.7616f * b5 - w * .0168980f
                                val o = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * .5362f) * .11f; b6 = w * .115926f; o
                            }
                        }
                    } * amp
                    buf[2 * i] = if (ch == 2) 0f else s; buf[2 * i + 1] = if (ch == 1) 0f else s
                }
                if (m == SWEEP) sweepFreq = (20.0 * 1000.0.pow(pos / dur)).toFloat()
                Analyzer.feedPre(Analyzer.LAB, buf, frames)
                if (throughDsp) chain.process(buf, frames)
                Analyzer.feedPost(Analyzer.LAB, buf, frames, sr)
                if (t.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING) < 0) break
                val u = t.underrunCount; if (u != underruns) underruns = u
            }
        } finally { t.release(); AppLog.add(0, "Generator stopped", "LAB") }
    }

    private fun mic() {
        val sr = 48000
        val min = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        @Suppress("MissingPermission")
        val rec = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.UNPROCESSED)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sr).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(min, 8192)).build()
        val buf = FloatArray(1024)
        info = "Microphone, $sr Hz mono. Analysed live in memory, never stored."
        try {
            rec.startRecording()
            AppLog.add(0, "Microphone analysis started", "LAB")
            while (run) {
                val n = rec.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                if (n > 0) Analyzer.feedMono(Analyzer.MIC, buf, n, sr) else if (n < 0) break
            }
        } finally { rec.release(); AppLog.add(0, "Microphone analysis stopped", "LAB") }
    }

    private fun file(ctx: Context, uri: Uri) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null; var t: AudioTrack? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) { val f = ex.getTrackFormat(i); if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { ex.selectTrack(i); fmt = f; break } }
            if (fmt == null) { AppLog.add(2, "No audio track in this file", "LAB"); return }
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!); codec = c
            c.configure(fmt, null, null, 0); c.start()
            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE); var chs = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val bi = MediaCodec.BufferInfo(); val frames = 1024; val buf = FloatArray(frames * 2)
            var inDone = false
            AppLog.add(0, "Playing file through MOX DSP ($sr Hz, $chs ch)", "LAB")
            durMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            posMs = 0L
            while (run) {
                val sk = seekReq
                if (sk >= 0) { seekReq = -1L; ex.seekTo(sk * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC); c.flush(); inDone = false }
                if (paused) { t?.pause(); try { Thread.sleep(30) } catch (e: InterruptedException) {}; continue } else t?.play()
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(ii)!!, 0)
                        if (n < 0) { c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = c.dequeueOutputBuffer(bi, 5000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { val o = c.outputFormat; sr = o.getInteger(MediaFormat.KEY_SAMPLE_RATE); chs = o.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
                else if (oi >= 0) {
                    if (t == null) { setRate(sr); t = track(sr).also { it.play() } }
                    val sb = c.getOutputBuffer(oi)!!.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val total = bi.size / 2 / chs; var done = 0
                    while (done < total && run) {
                        val n = minOf(frames, total - done)
                        for (i in 0 until n) {
                            val l = sb.get((done + i) * chs) / 32768f
                            val r = if (chs > 1) sb.get((done + i) * chs + 1) / 32768f else l
                            buf[2 * i] = l; buf[2 * i + 1] = r
                        }
                        Analyzer.feedPre(Analyzer.LAB, buf, n)
                        if (throughDsp) chain.process(buf, n)
                        Analyzer.feedPost(Analyzer.LAB, buf, n, sr)
                        t!!.write(buf, 0, n * 2, AudioTrack.WRITE_BLOCKING)
                        done += n
                    }
                    posMs = bi.presentationTimeUs / 1000
                    t?.let { val u = it.underrunCount; if (u != underruns) underruns = u }
                    c.releaseOutputBuffer(oi, false)
                    if (bi.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            try { codec?.stop() } catch (e: Throwable) {}
            codec?.release(); ex.release(); t?.release()
            AppLog.add(0, "File playback stopped", "LAB")
        }
    }
}
