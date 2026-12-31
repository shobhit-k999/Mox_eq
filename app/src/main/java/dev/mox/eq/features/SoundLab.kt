package dev.mox.eq.features

import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import android.content.Context
import android.media.AudioManager
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import dev.mox.eq.ui.*
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.roundToInt

@Composable
fun SoundLabScreen() {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    AnalyzerLoop()
    var beforeAfter by remember { mutableStateOf(true) }
    var showCurve by remember { mutableStateOf(false) }
    val outGate = rememberMicGate("To draw the spectrum of what is playing, Android's Visualizer needs the audio-recording permission. MOX-EQ reads short 8-bit snapshots of the output mix, analyses them in memory and never stores or sends them. The microphone is not used.") {
        LabEngine.stop(); Analyzer.select(Analyzer.OUTPUT) }
    val micGate = rememberMicGate("Microphone analysis shows the spectrum and level of the sound around you, for example to check a speaker in a room. Audio is analysed live in memory and never stored or sent. It stops when you leave the app.") {
        LabEngine.start(ctx, LabEngine.MIC) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            LabEngine.fileName = try { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (e: Exception) { null } ?: "Audio file"
            LabEngine.start(ctx, LabEngine.FILE, u)
        }
    }
    var exportSrc by remember { mutableStateOf<android.net.Uri?>(null) }
    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { out -> val src = exportSrc; if (out != null && src != null) LabEngine.export(ctx, src, out) }
    val exportFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) { exportSrc = u; exportTo.launch("mox-processed.wav") } }
    fun play(m: Int) {
        if (Prefs.safeVolume && LabEngine.levelDb > -10f && m != LabEngine.OFF) Ui.ask("Loud test signal", "The generator level is ${LabEngine.levelDb.fmt()} dBFS. Test tones at high level can damage hearing and tweeters. Lower your media volume first.", "Play anyway") { LabEngine.start(ctx, m) }
        else LabEngine.start(ctx, m)
    }
    val monitorGate = rememberCaptureStart(monitor = true)
    Panes(left = {
        Btn("Visualizer  ·  full screen", Modifier.fillMaxWidth(), primary = true) { Full.open(null, 1) }
        Panel(title = "Source") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Off", Analyzer.source == Analyzer.NONE) { LabEngine.stop(); Analyzer.select(Analyzer.NONE) }
                Chip("Output mix", Analyzer.source == Analyzer.OUTPUT) { outGate() }
                Chip("Generator and player", Analyzer.source == Analyzer.LAB) { if (LabEngine.mode == LabEngine.MIC) LabEngine.stop(); Analyzer.select(Analyzer.LAB) }
                Chip("Capture engine", Analyzer.source == Analyzer.CAPTURE) {
                    LabEngine.stop(); Analyzer.select(Analyzer.CAPTURE)
                    // Choosing it starts it, at 0 %, so the graphs work without visiting the Engine tab.
                    if (!CaptureEngine.running && android.os.Build.VERSION.SDK_INT >= 29) monitorGate()
                }
                Chip("Microphone", Analyzer.source == Analyzer.MIC) { micGate() }
            }
            Note(when (Analyzer.source) {
                Analyzer.OUTPUT -> if (Analyzer.outputRunning) "Everything the device is playing, after the system engine. Android delivers this as 8-bit mono snapshots: fine for spectrum shape and rough level, but there is no stereo information and quiet detail below about -45 dB is lost."
                    else "This device did not allow output-mix analysis. See the engine log for the reason."
                Analyzer.LAB -> "MOX-EQ's own generator and file player. Measured in full precision before and after MOX DSP, in stereo."
                Analyzer.CAPTURE -> if (CaptureEngine.monitor) "Capture engine is ON at 0 %. You still hear the original; the engine only feeds these graphs, and they stop if you turn it off." else if (CaptureEngine.running) "Audio captured from other apps, measured before and after MOX DSP, in stereo." else "Capture engine is off. These graphs need it: tap Capture engine to turn it on at 0 %."
                Analyzer.MIC -> "The microphone signal (mono). Use it to look at a speaker in a room. It is not a calibrated measurement."
                else -> "Choose what to analyse. Every reading here comes from real audio; when there is no signal the views stay empty."
            })
            if (CaptureEngine.running) Btn("Turn capture engine off") { ctx.stopService(android.content.Intent(ctx, EngineService::class.java)) }
        }
        Panel(title = "Spectrum", trailing = { T(if (Analyzer.live) "live  ·  ${Analyzer.rate} Hz" else "no signal", size = 11, mono = true, color = if (Analyzer.live) lk.accent else lk.muted) }) {
            Box(Modifier.tap { Nav.page = "scope:Spectrum" }) { SpectrumView(Modifier.fillMaxWidth().height(220.dp), showPre = beforeAfter, showCurve = showCurve) }
            Link("Open full analysis  ›") { Nav.page = "scope:Spectrum" }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Before / after", beforeAfter) { beforeAfter = !beforeAfter }
                Chip("EQ curve", showCurve) { showCurve = !showCurve }
                Chip(if (Analyzer.frozen) "Frozen" else "Freeze", Analyzer.frozen) { Analyzer.frozen = !Analyzer.frozen }
            }
            InfoRow("Strongest peak", if (Analyzer.live && Analyzer.peakHz > 0f) hz(Analyzer.peakHz) else "–")
            T("FFT size", size = 11, color = lk.muted, caps = true)
            Segmented(Analyzer.fftSizes.map { "$it" }, Analyzer.fftSize) { Analyzer.fftSize = it }
            T("Window", size = 11, color = lk.muted, caps = true)
            Segmented(Fft.windows, Analyzer.window) { Analyzer.window = it }
            T("Averaging", size = 11, color = lk.muted, caps = true)
            Segmented(listOf("Off", "Light", "Medium", "Heavy"), Analyzer.average) { Analyzer.average = it }
            Link("Export spectrum as CSV") { shareText(ctx, "mox-spectrum.csv", Analyzer.spectrumCsv()) }
            if (beforeAfter) Note(if (Analyzer.barsPre != null) "Thin line: before MOX DSP. Bars: after." else "Before/after needs a source MOX DSP processes itself: the generator, the file player or the capture engine.")
        }
        Panel(title = "Spectrogram") {
            Box(Modifier.tap { Nav.page = "scope:Spectrogram" }) { SpectrogramView(Modifier.fillMaxWidth().height(180.dp)) }
            Link("Open full analysis  ›") { Nav.page = "scope:Spectrogram" }
            Note("Time runs left to right, frequency 20 Hz to 20 kHz bottom to top, brightness is level. Freeze holds it.")
        }
        Panel(title = "Oscilloscope") {
            Box(Modifier.tap { Nav.page = "scope:Oscilloscope" }) { ScopeView(Modifier.fillMaxWidth().height(160.dp)) }
            Link("Open full analysis  ›") { Nav.page = "scope:Oscilloscope" }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Segmented(listOf("11 ms", "21 ms", "43 ms", "85 ms"), Analyzer.scopeSpan) { Analyzer.scopeSpan = it }
            }
            ToggleRow("Trigger on rising zero crossing", Analyzer.scopeTrigger, sub = "Holds repeating waveforms still.") { Analyzer.scopeTrigger = it }
            SteadyNote(listOf("Time spans are for 48 kHz.", "This source is mono: one trace. Time spans are for 48 kHz."), if (Analyzer.live && !Analyzer.stereo) 1 else 0)
        }
    }, right = {
        Panel(title = "Vectorscope") {
            Box(Modifier.tap { Nav.page = "scope:Vectorscope" }) { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { VectorscopeView(Modifier.widthIn(max = 260.dp).fillMaxWidth().aspectRatio(1f)) } }
            Link("Open full analysis  ›") { Nav.page = "scope:Vectorscope" }
            // The message keeps its space whatever it says, so the cards below never move.
            val messages = listOf("No signal.",
                "This source is mono, so the trace is a vertical line. Android only gives stereo through capture.",
                "Left and right are largely out of phase: this will thin out or vanish in mono.",
                "Almost mono: left and right carry the same signal.",
                "Vertical is mono (mid), horizontal is stereo difference (side). A wider cloud is a wider image.")
            val now = when { !Analyzer.live -> 0; !Analyzer.stereo -> 1; Analyzer.corr < -.2f -> 2; Analyzer.corr > .95f -> 3; else -> 4 }
            SteadyNote(messages, now, if (now == 2) Bad else lk.muted)
        }
        Panel(title = "Loudness", trailing = { Link("Reset") { Analyzer.resetLoudness() } }) {
            Link("Open full analysis  ›") { Nav.page = "scope:Loudness" }
            fun lu(v: Float) = if (v <= -119f) "–" else "%.1f LUFS".format(v)
            InfoRow("Momentary (400 ms)", lu(Analyzer.lufsM))
            InfoRow("Short-term (3 s)", lu(Analyzer.lufsS))
            InfoRow("Integrated", lu(Analyzer.lufsI))
            InfoRow("True peak", if (Analyzer.truePeakDb <= -119f) "–" else "%.1f dBTP".format(Analyzer.truePeakDb), if (Analyzer.truePeakDb > -1f) Bad else lk.text)
            Note("K-weighted loudness after ITU-R BS.1770 with gating; true peak by 4x oversampling. Not certified against the EBU test set. The output-mix source is 8-bit, so its readings are rough.")
        }
        Panel(title = "Levels") {
            Link("Open full analysis  ›") { Nav.page = "scope:Levels" }
            LevelMeters()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).background(if (Analyzer.clip) Bad else lk.line, CircleShape))
                T(if (Analyzer.clip) "Clipping detected" else "No clipping", Modifier.weight(1f), size = 13, color = if (Analyzer.clip) Bad else lk.muted)
                if (Analyzer.clip) Link("Reset") { Analyzer.clearClip() }
            }
            Note("Solid: RMS level. Lighter: peak. Marker: peak hold. Scale is dB full scale, -60 to 0.")
            T("Stereo correlation", size = 11, color = lk.muted, caps = true)
            CorrelationMeter()
        }
        if (Analyzer.source == Analyzer.LAB) Panel(title = "Generator and player") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in LabEngine.generators) Chip(LabEngine.names[m], LabEngine.mode == m) { play(m) }
                Chip("Play a file", LabEngine.mode == LabEngine.FILE) { pick.launch(arrayOf("audio/*")) }
                if (LabEngine.mode != LabEngine.OFF) Chip("Stop", false) { LabEngine.stop() }
            }
            if (LabEngine.mode == LabEngine.FILE) {
                Note("Playing: ${LabEngine.fileName}")
                fun mmss(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
                if (LabEngine.durMs > 0) SliderRow("Position", "${mmss(LabEngine.posMs)} / ${mmss(LabEngine.durMs)}", LabEngine.posMs.toFloat().coerceIn(0f, LabEngine.durMs.toFloat()), 0f..LabEngine.durMs.toFloat()) { LabEngine.seek(it.toLong()) }
                Chip(if (LabEngine.paused) "Resume" else "Pause", LabEngine.paused) { LabEngine.paused = !LabEngine.paused }
            }
            SliderRow("Tone frequency", hz(LabEngine.freq), ln(LabEngine.freq), ln(20f)..ln(20000f)) { LabEngine.freq = exp(it).roundToInt().toFloat().coerceIn(20f, 20000f) }
            SliderRow("Level", "${LabEngine.levelDb.fmt()} dBFS", LabEngine.levelDb, -60f..0f, step = 1f, reset = -20f, hot = if (LabEngine.levelDb > -10f) Bad else null) { LabEngine.levelDb = it }
            SliderRow("Sweep length", "${LabEngine.sweepSec.fmt()} s", LabEngine.sweepSec, 2f..30f, step = 1f, reset = 10f,
                sub = if (LabEngine.mode == LabEngine.SWEEP) "Sweeping 20 Hz to 20 kHz, now at ${hz(LabEngine.sweepFreq)}" else null) { LabEngine.sweepSec = it }
            Segmented(listOf("Both channels", "Left only", "Right only"), LabEngine.channel) { LabEngine.channel = it }
            Link("Export a file through MOX DSP as WAV") { exportFrom.launch(arrayOf("audio/*")) }
            if (LabEngine.exportInfo.isNotEmpty()) Note(LabEngine.exportInfo)
            ToggleRow("Process through MOX DSP", LabEngine.throughDsp, sub = "Off plays the raw signal, for comparison.") { LabEngine.throughDsp = it }
            if (AudioState.on && Prefs.engineMode == 0) Note("The system engine is also on and processes this output a second time on its way to the speaker. The meters above show MOX DSP only. Turn processing off for a pure MOX DSP listen.", Warn)
            if (LabEngine.info.isNotEmpty()) Note(LabEngine.info)
        }
        Panel(title = "A/B comparison") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("A", AudioState.slot == 1) { AudioState.selectSlot(1) }
                Chip("B", AudioState.slot == 2) { AudioState.selectSlot(2) }
                if (AudioState.slot != 0) { Chip("Copy to other", false) { AudioState.copyToOther(); Ui.say("Copied") }; Chip("End", false) { AudioState.endCompare() } }
            }
            Note(if (AudioState.slot == 0) "Tap A to store the current sound, then B, change something or load another preset, and switch between them while listening."
                else "Hearing ${if (AudioState.slot == 1) "A" else "B"}: ${AudioState.presetName}. Each slot keeps its own complete configuration.")
        }
        Diagnostics(ctx)
    })
}

/** Shows one of [all] while always taking the height of the longest, so changing text cannot resize the card. */
@Composable
private fun SteadyNote(all: List<String>, index: Int, color: androidx.compose.ui.graphics.Color = LocalLook.current.muted) {
    Box(Modifier.fillMaxWidth()) {
        all.forEach { T(it, Modifier.alpha(0f).clearAndSetSemantics { }, size = 12) }
        T(all[index], size = 12, color = color)
    }
}

@Composable
fun Diagnostics(ctx: Context) {
    val am = remember { ctx.getSystemService(AudioManager::class.java) }
    val tick = Analyzer.peakL   // re-reads the engine counters at the analyser rate
    Panel(title = "Engine diagnostics", trailing = { Link("Engine log") { Nav.page = "log" } }) {
        InfoRow("System engine", if (AudioState.on) AudioState.status else "Off")
        InfoRow("Engine mode", if (Prefs.engineMode == 0) "Global output mix" else "Player sessions (${SystemEngine.sessions.size})")
        InfoRow("Device output rate", (am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: "unknown") + " Hz")
        val fpb = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull(); val sr = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
        InfoRow("Device output buffer", if (fpb != null && sr != null && sr > 0) "$fpb frames (${"%.1f".format(fpb * 1000f / sr)} ms)" else "unknown")
        InfoRow("Sound Lab output", if (LabEngine.mode == LabEngine.OFF) "idle" else LabEngine.info.ifEmpty { "idle" })
        InfoRow("Capture engine", if (CaptureEngine.running) CaptureEngine.info else "stopped")
        InfoRow("MOX DSP stages", "${LabEngine.chain.stages}")
        val lg = LabEngine.chain.limiterGain.let { if (tick > -200f && it < 1f) 20f * log10(it) else 0f }
        InfoRow("MOX DSP load", if (LabEngine.mode != LabEngine.OFF && tick > -200f) "%.1f %% of real time, slowest block %d µs".format(LabEngine.chain.loadPercent, LabEngine.chain.maxBlockUs) else "idle")
        InfoRow("Output underruns", "${LabEngine.underruns}", if (LabEngine.underruns > 0) Warn else LocalLook.current.text)
        InfoRow("Recovered sample faults", "${LabEngine.chain.faults + CaptureEngine.chain.faults}")
        InfoRow("MOX DSP limiter", if (lg < -.05f) "${lg.fmt()} dB gain reduction" else "not limiting")
        InfoRow("Analyser", Analyzer.sourceNames[Analyzer.source] + if (Analyzer.live) ", ${Analyzer.rate} Hz, ${if (Analyzer.stereo) "stereo" else "mono"}" else "")
        SystemEngine.installed().forEach { (k, v) -> InfoRow(k, if (v) "installed" else "not on this device", if (v) LocalLook.current.text else Warn) }
        Note("Buffer sizes are what Android reports; they are a lower bound on latency, not a measured round trip.")
    }
}
