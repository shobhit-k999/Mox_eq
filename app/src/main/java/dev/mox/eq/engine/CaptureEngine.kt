package dev.mox.eq.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.compose.runtime.*
import dev.mox.eq.R
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.Prefs

/**
 * Experimental capture engine: records other apps' playback with MediaProjection (Android 10+), runs it through the
 * MOX DSP chain and plays the result. Android gives no way to silence the original stream, so the unprocessed sound
 * is heard as well unless the source app is muted by other means; apps may also opt out of capture.
 */
object CaptureEngine {
    val chain = DspChain()
    var running by mutableStateOf(false)
    var level by mutableFloatStateOf(1f)
        private set
    fun setOutputLevel(v: Float) {
        level = v.coerceIn(0f, 1f); try { output?.setVolume(level) } catch (_: Throwable) {}
        if (running) dev.mox.eq.core.AudioState.applyNow()   // mutes or unmutes the originals
    }
    /** Analysis only: captured audio feeds the analyser in stereo and is never played back, so nothing is doubled. */
    /** Running at 0 %: it only feeds the graphs and the original sound is left alone. */
    val monitor get() = running && level <= 0f
    var info by mutableStateOf("")
    @Volatile var rate = 48000
        private set
    @Volatile private var run = false
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var output: AudioTrack? = null
    @Volatile private var worker: Thread? = null
    private val lifecycle = Any()
    var onStopped: (() -> Unit)? = null

    /** The caller (CaptureService) checks RECORD_AUDIO first; a SecurityException is still caught and logged below. */
    @android.annotation.SuppressLint("MissingPermission")
    fun start(mp: MediaProjection, monitorOnly: Boolean = false) {
        synchronized(lifecycle) {
            if (run || worker?.isAlive == true) return
            if (Build.VERSION.SDK_INT < 29) {
                info = "Playback capture requires Android 10 or newer"
                AppLog.add(2, info, "ENG"); return
            }
            var rec: AudioRecord? = null
            var track: AudioTrack? = null
            try {
                val sr = if (Prefs.dspRate == 44100) 44100 else 48000
                val cap = AudioPlaybackCaptureConfiguration.Builder(mp)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(Process.myUid()).build()
                rec = AudioRecord.Builder().setAudioPlaybackCaptureConfig(cap).setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()).build()
                check(rec.state == AudioRecord.STATE_INITIALIZED) { "Android could not initialise the capture input" }
                if (monitorOnly) level = 0f else if (level <= 0f) level = 1f
                track = run {
                    val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
                    check(min > 0) { "Android returned an invalid output buffer size ($min)" }
                    AudioTrack.Builder()
                        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                        .setTransferMode(AudioTrack.MODE_STREAM).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                        .setBufferSizeInBytes(min * (1 shl Prefs.dspBuffer.coerceIn(0, 2))).build()
                        .also { check(it.state == AudioTrack.STATE_INITIALIZED) { it.release(); "Android could not initialise the capture output" } }
                }
                rate = sr
                chain.reset()
                dev.mox.eq.core.AudioState.applyNow()
                info = if (level <= 0f) "$sr Hz stereo · 0 %: graphs only, nothing is heard from the engine"
                    else "$sr Hz stereo float · buffer ${track.bufferSizeInFrames * 1000 / sr} ms"
                AppLog.add(0, "Capture I/O configured", "ENG", detail = "inputState=${rec.state}\ninputBufferFrames=${rec.bufferSizeInFrames}\nmonitorOnly=$monitorOnly\noutputBufferFrames=${track?.bufferSizeInFrames ?: 0}\nchannels=stereo")
                recorder = rec; output = track; run = true; running = true
                track?.setVolume(level)
                dev.mox.eq.core.AudioState.applyNow()   // mutes the originals now that capture is running
                val input = requireNotNull(rec); val sink = track
                worker = Thread({
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                    val buf = FloatArray(1024)
                    try {
                        input.startRecording(); sink?.play()
                        AppLog.add(0, "Capture engine started ($info)", "ENG")
                        while (run && !Thread.currentThread().isInterrupted) {
                            val n = input.read(buf, 0, buf.size, AudioRecord.READ_BLOCKING)
                            if (n > 0) {
                                val frames = n / 2
                                if (frames > 0 && (sink == null || level <= 0f)) Analyzer.feedPost(Analyzer.CAPTURE, buf, frames, sr)
                                else if (frames > 0 && sink != null) {
                                    Analyzer.feedPre(Analyzer.CAPTURE, buf, frames)
                                    chain.process(buf, frames)
                                    Analyzer.feedPost(Analyzer.CAPTURE, buf, frames, sr)
                                    val written = sink.write(buf, 0, frames * 2, AudioTrack.WRITE_BLOCKING)
                                    if (written < 0 && run) throw IllegalStateException("Audio output write failed ($written)")
                                }
                            } else if (n < 0 && run) throw IllegalStateException("Audio capture read failed ($n)")
                        }
                    } catch (e: Throwable) {
                        if (run) { info = "Capture stopped: ${e.message ?: e.javaClass.simpleName}"; AppLog.add(2, info, "ENG") }
                    } finally {
                        try { if (input.recordingState == AudioRecord.RECORDSTATE_RECORDING) input.stop() } catch (_: Throwable) {}
                        try { sink?.pause() } catch (_: Throwable) {}
                        input.release(); sink?.release()
                        synchronized(lifecycle) {
                            if (recorder === input) recorder = null
                            if (output === sink) output = null
                            run = false; running = false; worker = null
                        }
                        AppLog.add(0, "Capture engine stopped", "ENG")
                        dev.mox.eq.core.AudioState.apply()     // unmutes and restores the system effects
                        onStopped?.invoke()
                    }
                }, "mox-capture").also { it.start() }
            } catch (e: Throwable) {
                try { rec?.release() } catch (_: Throwable) {}
                try { track?.release() } catch (_: Throwable) {}
                recorder = null; output = null; worker = null; run = false; running = false
                info = "Capture unavailable: ${e.message ?: e.javaClass.simpleName}"
                AppLog.add(2, info, "ENG")
            }
        }
    }

    fun stop() {
        synchronized(lifecycle) {
            if (!run && worker == null) return
            run = false
            // Stop the blocking read/write so the worker can reach its single cleanup path.
            try { recorder?.stop() } catch (_: Throwable) {}
            try { output?.stop() } catch (_: Throwable) {}
        }
    }
}

class EngineService : Service() {
    private var mp: MediaProjection? = null
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("engine", "Capture engine", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "engine").setContentTitle("MOX-EQ capture engine")
            .setContentText(if (i?.getBooleanExtra("monitor", false) == true) "Stereo analysis of playback" else "Processing captured playback").setSmallIcon(R.drawable.ic_mox).build()
        CaptureEngine.onStopped = { stopSelf() }
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(2, n)
        } catch (e: Exception) { AppLog.add(2, "Capture service could not start: ${e.message}", "ENG"); stopSelf(); return START_NOT_STICKY }
        @Suppress("DEPRECATION") val data = i?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            AppLog.add(2, "Capture engine not started: the audio-recording permission is not granted", "ENG"); stopSelf(); return START_NOT_STICKY
        }
        try {
            val m = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), data)
            m.registerCallback(object : MediaProjection.Callback() { override fun onStop() { CaptureEngine.stop() } }, null)
            mp = m
            CaptureEngine.start(m, i.getBooleanExtra("monitor", false))
        } catch (e: Exception) { AppLog.add(2, "Capture engine failed to start: ${e.message}", "ENG"); stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() { CaptureEngine.stop(); try { mp?.stop() } catch (e: Exception) {}; super.onDestroy() }
}
