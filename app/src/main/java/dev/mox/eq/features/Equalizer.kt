package dev.mox.eq.features

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import dev.mox.eq.ui.*
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** Which parametric filter is selected on the node graph (-1 = none). */
object EqSel { var index by mutableIntStateOf(-1) }

fun hz(f: Float) = if (f >= 1000f) "%.2f kHz".format(f / 1000f) else "${f.roundToInt()} Hz"

@Composable
fun EqualizerScreen() {
    val lk = LocalLook.current
    AnalyzerLoop()
    Panes(left = {
        GraphPermission()
        Panel {
            if (Nav.eqTab == 1) EqNodeGraph(Modifier.fillMaxWidth().height(if (window().short) 150.dp else 270.dp), EqSel.index) { EqSel.index = it }
            else EqGraph(if (window().short) 154.dp else 260.dp)
            FlowRow(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pk = remember(AudioState.revision) { AudioState.peakDb() }
                Column(Modifier.widthIn(min = 110.dp)) {
                    T("Peak ${pk.db()} dB", size = 13, mono = true, color = if (pk > 0f) Warn else lk.text)
                    T(AudioState.presetName, size = 12, color = lk.muted, maxLines = 1)
                }
                IconKey(KEY_UNDO, AudioState.canUndo) { AudioState.undo() }
                IconKey(KEY_REDO, AudioState.canRedo) { AudioState.redo() }
                Chip("A", AudioState.slot == 1) { AudioState.selectSlot(1) }
                Chip("B", AudioState.slot == 2) { AudioState.selectSlot(2) }
                if (AudioState.slot != 0) {
                    Chip(if (AudioState.slot == 1) "A → B" else "B → A", false) { AudioState.copyToOther() }
                    Chip("End", false) { AudioState.endCompare() }
                }
            }
            if (AudioState.slot != 0) Note("A/B compare · Listening to ${if (AudioState.slot == 1) "A" else "B"}. Tap the arrow to copy this setup to the other slot.")
        }
    }, right = {
        Segmented(listOf("Graphic", "Parametric", "Effects", "Engine", "Devices"), Nav.eqTab) { Nav.eqTab = it }
        when (Nav.eqTab) { 0 -> GraphicTab(); 1 -> ParametricTab(); 2 -> EffectsTab(); 3 -> EngineTab(); else -> DevicesContent() }
    })
}

@Composable
private fun BandColumn(i: Int, modifier: Modifier) {
    val lk = LocalLook.current
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val g = AudioState.gains[i]; val f = AudioState.freqs[i]
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        T(g.db(), size = 10, mono = true, maxLines = 1, color = if (g == 0f) lk.muted else lk.text)
        VFader(g, -15f..15f, { AudioState.setBand(i, it) }, Modifier.fillMaxWidth().height(if (window().short) 120.dp else if (landscape || Prefs.bandView == 1 && AudioState.freqs.size > 15) 160.dp else 224.dp), label = "${hz(f)} band gain",
            hot = if (g > 9f) Warn else null)
        T(BandLayouts.label(f), Modifier.tap {
            Ui.input("Band frequency (Hz)", f.fmt(), "Between its neighbours", number = true) { s ->
                val v = s.toFloatOrNull()
                if (v == null || !AudioState.setBandFreq(i, v)) Ui.say("Enter a frequency between the neighbouring bands")
            } }.padding(vertical = 6.dp), size = 10, color = lk.muted, mono = true, maxLines = 1)
    }
}

@Composable
private fun GraphicTab() {
    val n = AudioState.freqs.size
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T("Bands", size = 12, color = LocalLook.current.muted, caps = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BandLayouts.counts.forEach { c -> Chip("$c", n == c && !AudioState.customLayout) { AudioState.setBandCount(c) } }
        }
    }
    T("Band view", size = 12, color = LocalLook.current.muted, caps = true)
    Segmented(listOf("Faders", "Show all", "List"), Prefs.bandView) { Prefs.bandView = it }
    if (AudioState.customLayout) Note("Custom band frequencies. Pick a band count to return to a standard layout.")
    Panel {
        when (Prefs.bandView) {
            // Every band on screen at once: they wrap into as many rows as the width needs.
            1 -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val perRow = (maxWidth.value / 30f).toInt().coerceAtLeast(5)
                val rows = (n + perRow - 1) / perRow
                val size = (n + rows - 1) / rows
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0 until n).chunked(size).forEach { line ->
                        Row(Modifier.fillMaxWidth()) {
                            line.forEach { BandColumn(it, Modifier.weight(1f)) }
                            repeat(size - line.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            2 -> for (i in 0 until n) {
                val g = AudioState.gains[i]
                SliderRow(hz(AudioState.freqs[i]), "${g.db()} dB", g, -15f..15f, step = .5f, origin = 0f, reset = 0f) { AudioState.setBand(i, it) }
            }
            else -> if (n <= 10) Row(Modifier.fillMaxWidth()) { for (i in 0 until n) BandColumn(i, Modifier.weight(1f)) }
                else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { for (i in 0 until n) BandColumn(i, Modifier.width(if (landscape) 34.dp else 40.dp)) }
        }
        SliderRow("Preamp", "${AudioState.preamp.db()} dB", AudioState.preamp, -24f..12f, step = .5f, origin = 0f, reset = 0f,
            hot = if (AudioState.preamp > 0f) Warn else null) { AudioState.setPreampDb(it) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("Auto headroom") { AudioState.tune() }
        Btn("Reset bands") { AudioState.resetEq() }
        Btn("Save as preset", primary = true) { Ui.input("Preset name", if (AudioState.edited) AudioState.presetName + " custom" else "My preset") { if (it.isNotBlank()) { PresetStore.saveCurrent(it); Ui.say("Preset saved") } } }
        val p = PresetStore.find(AudioState.presetId)
        if (p != null && !p.builtin && AudioState.edited) Btn("Update \"${p.name}\"") { PresetStore.update(p.id); Ui.say("Preset updated") }
    }
    Note("Drag a fader to set a band, double-tap to reset it, tap its frequency to change it. Auto headroom smooths the curve and lowers the preamp so the response stays under 0 dB.")
}

@Composable
private fun ParametricTab() {
    val lk = LocalLook.current
    AudioState.filters.forEachIndexed { i, f ->
        Panel(title = (if (EqSel.index == i) "● " else "") + "Filter ${i + 1}  ·  ${FilterType.labels[f.type]}", trailing = { MoxSwitch(f.on, { AudioState.setFilter(i, f.copy(on = it)) }, label = "Filter ${i + 1} enabled") }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterType.labels.forEachIndexed { t, n -> Chip(n, f.type == t) { AudioState.setFilter(i, f.copy(type = t)) } }
            }
            SliderRow("Frequency", hz(f.freq), ln(f.freq), ln(20f)..ln(20000f), enabled = f.on) { AudioState.setFilter(i, f.copy(freq = exp(it).let { v -> if (v < 200f) v.roundToInt().toFloat() else (v / 10f).roundToInt() * 10f }.coerceIn(20f, 20000f))) }
            if (FilterType.hasGain(f.type)) SliderRow("Gain", "${f.gain.db()} dB", f.gain, -15f..15f, step = .5f, origin = 0f, reset = 0f, enabled = f.on) { AudioState.setFilter(i, f.copy(gain = it)) }
            SliderRow("Q", "%.2f".format(f.q), ln(f.q), ln(.1f)..ln(20f), reset = 0f, enabled = f.on) { AudioState.setFilter(i, f.copy(q = ((exp(it) * 100).roundToInt() / 100f).coerceIn(.1f, 20f))) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Link("Duplicate") { val n = AudioState.duplicateFilter(i); if (n < 0) Ui.say("All $MAX_FILTERS filters are in use") else EqSel.index = n }
                Link("Type exact values") { Ui.input("Frequency in Hz", f.freq.fmt(), "20 to 20000", number = true) { s -> s.toFloatOrNull()?.let { AudioState.setFilter(i, f.copy(freq = it.coerceIn(20f, 20000f))) } } }
                Link("Remove", color = lk.muted) { AudioState.removeFilter(i); EqSel.index = -1 }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("Add filter", primary = true, enabled = AudioState.filters.size < MAX_FILTERS) { AudioState.addFilter() }
        if (AudioState.filters.isNotEmpty()) Btn("Remove all") { AudioState.resetFilters() }
    }
    Note("Drag the numbered points on the graph to move a filter: sideways for frequency, up and down for gain. " +
        "Up to $MAX_FILTERS filters: peak, low and high shelf, high-pass, low-pass, notch, band-pass and all-pass, each with frequency, gain and Q. " +
        "MOX DSP paths (Sound Lab and the capture engine) run these filters exactly. The system engine cannot run arbitrary filters, so it reproduces their combined curve at one-third-octave resolution; very narrow notches are wider there.")
}

/** One notice naming what has to be switched on before these controls can be heard. */
@Composable
private fun Needs(defs: List<FxDef>) {
    val capture = CaptureEngine.running && !CaptureEngine.monitor
    when {
        !capture && defs.any { it.path == FxPath.DSP } -> Banner("\"MOX DSP only\" controls need the capture engine for other apps (or play a file in Sound Lab).", action = "Engine") { Nav.eqTab = 3 }
        capture && defs.any { it.path == FxPath.SYSTEM } -> Banner("\"System engine\" controls pause while the capture engine runs.", action = "Engine") { Nav.eqTab = 3 }
    }
}

private val fxSections = listOf("Tone", "Bass", "Dynamics", "Stereo", "Reverb", "Echo", "Modulation", "Special", "Character", "Output")

fun sectionOf(d: FxDef): String = when {
    d.key == "rev" || Fx.parent[d.key]?.first == "rev" -> "Reverb"
    d.key == "echo" || Fx.parent[d.key]?.first == "echo" -> "Echo"
    else -> d.group
}

/** An effect counts as on by its own control only; its detail settings do not count. */
fun isOn(d: FxDef) = d.key !in Fx.sticky && d.key != "protect" && d.key !in Fx.parent && AudioState.g(d.key) != d.def

/** Which effect sections are open; [jump] asks that section to scroll itself into view. */
object FxOpen {
    var names by mutableStateOf(setOf("Tone"))
    var jump by mutableStateOf<String?>(null)
}

/** Shows the section that holds [key] on the Audio screen. */
fun openEffect(key: String) {
    val d = Fx.map[key] ?: return
    FxOpen.names = FxOpen.names + sectionOf(d); FxOpen.jump = sectionOf(d); Nav.eqTab = 2; Nav.go(1)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FxSection(name: String) {
    val lk = LocalLook.current
    val defs = Fx.all.filter { sectionOf(it) == name }
    val open = name in FxOpen.names
    val active = defs.count { isOn(it) }
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(FxOpen.jump) { if (FxOpen.jump == name) { delay(350); bring.bringIntoView(); FxOpen.jump = null } }
    Panel(Modifier.bringIntoViewRequester(bring).animateContentSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).tap { FxOpen.names = if (open) FxOpen.names - name else FxOpen.names + name }, verticalAlignment = Alignment.CenterVertically) {
            T(name, Modifier.weight(1f), size = 15, color = if (active > 0) lk.accent else lk.text)
            T((if (active > 0) "$active on  " else "") + if (open) "▲" else "▼", size = 12, color = lk.muted)
        }
        if (open) {
            Needs(defs)
            if (name == "Echo") Segmented(EchoStyles.names, EchoStyles.values.indexOfFirst { st -> st.all { AudioState.g(it.key) == it.value } }) { AudioState.setFxMany(EchoStyles.values[it]) }
            defs.forEach { FxControl(it) }
        }
    }
}

@Composable
private fun FxControl(d: FxDef) {
    val lk = LocalLook.current
            val v = AudioState.g(d.key)
            val bad = d.path == FxPath.SYSTEM && SystemEngine.unsupported[d.key] == true
            val waiting = when {
                d.key == "etime" && AudioState.g("esync") > 0f -> "tempo sync is on, so this is ignored"
                d.key == "bpm" && AudioState.g("esync") == 0f -> "needs Echo tempo sync"
                d.key == "ceiling" && AudioState.g("limiter") == 0f -> "needs the Limiter on"
                d.key == "protect" && Profiles.routeKind != 0 -> "acts only on the phone speaker"
                else -> null
            }
            val tag = when { bad -> "not supported here"; waiting != null -> waiting; d.path == FxPath.SYSTEM -> "system engine"; d.path == FxPath.DSP -> "MOX DSP only"; else -> null }
            if (d.options != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    T(d.label, size = 14)
                    Segmented(d.options, v.toInt().coerceIn(0, d.options.lastIndex)) { AudioState.setFx(d.key, it.toFloat()) }
                    val sub = listOfNotNull(tag, d.help.ifEmpty { null }).joinToString("  ·  "); if (sub.isNotEmpty()) T(sub, size = 12, color = lk.muted)
                }
            } else if (d.toggle) ToggleRow(d.label, v > 0f, sub = listOfNotNull(tag, d.help.ifEmpty { null }).joinToString("  ·  ").ifEmpty { null }) {
                if (d.key == "limiter" && !it) Ui.ask("Turn the limiter off?", "Without the limiter, boosted audio can clip and sudden peaks reach your ears and speakers at full level.", "Turn off") { AudioState.setFx("limiter", 0f) }
                else AudioState.setFx(d.key, if (it) 1f else 0f)
            } else SliderRow(d.label, (if (d.unit == "dB") v.db() else v.fmt()) + " " + d.unit, v, d.min..d.max, step = if (d.unit == "dB") .5f else if (d.unit == "Hz" && d.max <= 20f) .1f else 1f,
                origin = if (d.min < 0f && d.max > 0f) 0f else if (d.key == "width") 100f else if (d.key == "bits") 16f else d.min, reset = d.def, sub = d.help.ifEmpty { null }, tag = tag, enabled = !bad,
                hot = if (d.key == "boost" && v > 6f) Bad else null) { AudioState.setFx(d.key, it) }
}

@Composable
private fun EffectsTab() {
    val lk = LocalLook.current
    fxSections.forEach { FxSection(it) }
    Btn("Reset all effects") { Ui.ask("Reset all effects to their defaults?") { AudioState.resetFx() } }
    Note("\"System engine\" effects use Android's own audio effects on other apps' audio and depend on the device. \"MOX DSP only\" effects are heard in Sound Lab and the capture engine; Android offers no way to apply them to other apps through the system engine.", lk.muted)
}

@Composable
private fun EngineTab() {
    val ctx = LocalContext.current
    Panel(title = "System engine") {
        InfoRow("Status", if (AudioState.on) AudioState.status else "Off")
        Segmented(listOf("Global output mix", "Player sessions"), Prefs.engineMode) { Prefs.engineMode = it; SystemEngine.releaseAll(); AudioState.applyNow() }
        Note(if (Prefs.engineMode == 0) "Attaches Android's DynamicsProcessing to the whole output mix (session 0). It affects every app, but some devices refuse it."
            else "Attaches only to players that announce their audio session to equalizer apps. More compatible, but apps that do not announce a session are not processed.")
        if (Prefs.engineMode == 1) { if (SystemEngine.sessions.isEmpty()) Note("No player has announced a session yet. Start playback in your music app.")
            SystemEngine.sessions.forEach { (id, pkg) -> InfoRow("Session $id", pkg) } }
        SystemEngine.failure?.let { Banner("Last engine error: $it", Bad) }
    }
    val gate = rememberCaptureStart(monitor = false)
    Panel(title = "MOX DSP capture engine  ·  experimental") {
        ToggleRow(if (CaptureEngine.monitor) "On at 0 %: graphs only" else if (CaptureEngine.running) "Running" else "Stopped",
            CaptureEngine.running, sub = CaptureEngine.info.ifEmpty { null }, enabled = Build.VERSION.SDK_INT >= 29) {
            if (it) gate() else ctx.stopService(Intent(ctx, EngineService::class.java)) }
        SliderRow("Processed sound level", "${(CaptureEngine.level * 100).toInt()} %", CaptureEngine.level, 0f..1f, step = .05f, reset = 1f) { CaptureEngine.setOutputLevel(it) }
        if (CaptureEngine.running && !CaptureEngine.monitor) Note(if (SystemEngine.muted > 0) "Original sound turned down in ${SystemEngine.muted} player(s): you hear only the processed sound."
            else "You are hearing the sound twice: the original and the processed copy.", if (SystemEngine.muted > 0) Ok else Warn)
        Btn("Fix double sound") { Nav.go(6, "Double sound fix") }
        Note(if (Build.VERSION.SDK_INT < 29) "Needs Android 10 or newer." else "Copies what other apps play, runs the MOX DSP effects on it and plays the result. Some apps block copying, and the copy arrives slightly later.")
    }
    Panel(title = "MOX DSP") {
        InfoRow("Filter stages in use", "${LabEngine.chain.stages} of ${DspChain.MAX_STAGES}")
        InfoRow("Sample rate (capture)", "${Prefs.dspRate} Hz")
        Note("The same chain powers the Sound Lab generator and file player, where its output is measured directly.")
    }
}

/** Asks for the permission and Android's capture consent, then starts the capture service. */
@Composable
fun rememberCaptureStart(monitor: Boolean): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == Activity.RESULT_OK && d != null) try {
            ctx.startForegroundService(Intent(ctx, EngineService::class.java).putExtra("code", r.resultCode).putExtra("data", d).putExtra("monitor", monitor))
        } catch (e: Exception) { AppLog.add(2, "Capture service could not start: ${e.message}", "ENG", error = e) }
        else AppLog.add(1, "Screen capture consent was not given", "ENG")
    }
    return rememberMicGate(if (monitor) "Graphs of other apps need the capture engine. It starts at 0 %: it reads the audio they play (not the microphone) and plays nothing back. Android requires the audio-recording permission and a screen-capture consent."
        else "The capture engine records the audio other apps play (not the microphone) so MOX DSP can process it. Android requires the audio-recording permission and a screen-capture consent for this. Nothing is stored or sent.") {
        if (!AudioState.on) AudioState.setPower(true)
        launcher.launch(ctx.getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
}

/** Shown where the always-on graph lives until Android's audio permission has been given. */
@Composable
fun GraphPermission() {
    val ctx = LocalContext.current
    val gate = rememberMicGate("The live graph reads short snapshots of what is playing. Nothing is stored or sent, and the microphone is not used.") {}
    if (Analyzer.source == Analyzer.NONE && !hasMic(ctx)) Banner("The live graph needs the audio permission.", action = "Allow") { gate() }
}

