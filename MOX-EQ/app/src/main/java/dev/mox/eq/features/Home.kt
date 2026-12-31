package dev.mox.eq.features

import androidx.compose.ui.zIndex
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.*
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import dev.mox.eq.engine.Analyzer
import dev.mox.eq.engine.CaptureEngine
import dev.mox.eq.engine.LabEngine
import dev.mox.eq.engine.stepPreset
import dev.mox.eq.ui.*

fun activeEffects(): String {
    val l = Fx.all.filter { it.key !in setOf("limiter", "ceiling", "protect") && AudioState.g(it.key) != it.def }.map { it.label }
    return if (l.isEmpty()) "None" else l.joinToString(", ")
}

/** A glass indicator bead. [level] 0..1 is how hard the thing it stands for is working; there is no blinking. */
@Composable
private fun Lamp(color: Color, label: String, level: Float) {
    val lk = LocalLook.current
    val v by animateFloatAsState(level.coerceIn(0f, 1f), tween(160), label = "lamp")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(15.dp).drawBehind {
            val r = size.minDimension / 2
            val glow = if (v > 0f) .25f + .75f * v else 0f
            // Light spilling out of the bead.
            if (glow > 0f) drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .55f * glow), color.copy(alpha = .16f * glow), Color.Transparent), center, r * (1.6f + 1.4f * v)), r * (1.6f + 1.4f * v))
            // The dome: dark tinted glass, lit from inside as the level rises.
            drawCircle(lerp(lk.bg, color, .28f))
            drawCircle(Brush.radialGradient(listOf(lerp(color, Color.White, .55f * v).copy(alpha = glow), color.copy(alpha = glow * .9f), color.copy(alpha = glow * .35f)), center, r), r)
            // Surface reflection above, focused light below, and the rim: what makes it read as glass.
            drawOval(Color.White.copy(alpha = .55f), Offset(center.x - r * .55f, center.y - r * .72f), Size(r * .75f, r * .45f))
            drawArc(Color.White.copy(alpha = .15f + .35f * v), 30f, 120f, false, Offset(center.x - r * .66f, center.y - r * .66f), Size(r * 1.32f, r * 1.32f), style = Stroke(1.2.dp.toPx()))
            drawCircle(Color.White.copy(alpha = .28f), r, style = Stroke(1.dp.toPx()))
        })
        T(label, size = 10, color = if (v > 0f) lk.text else lk.muted, caps = true, weight = FontWeight.Medium)
    }
}

@Composable
private fun Tag(text: String, strong: Boolean = false, onClick: () -> Unit) {
    val lk = LocalLook.current
    Box(Modifier.tap(onClick).tile(if (strong) lk.accent.copy(alpha = .18f) else lk.text.copy(alpha = .06f), lk.radius.coerceAtMost(12.dp)).padding(horizontal = 9.dp, vertical = 5.dp)) {
        T(text, size = 11, color = if (strong) lk.accent else lk.text, maxLines = 1)
    }
}

@Composable
private fun Shortcut(label: String, hint: String, modifier: Modifier, onClick: () -> Unit) {
    val lk = LocalLook.current
    Column(modifier.heightIn(min = 56.dp).tile(lk.text.copy(alpha = .05f), lk.radius.coerceAtMost(16.dp)).tap(onClick).padding(horizontal = 12.dp, vertical = 9.dp)) {
        T(label, size = 13, weight = FontWeight.SemiBold, maxLines = 1)
        T(hint, size = 10, color = lk.muted, maxLines = 1)
    }
}

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    AnalyzerLoop()
    val landscape = window().wide
    val limGain = minOf(LabEngine.chain.limiterGain, CaptureEngine.chain.limiterGain)
    val limiting = Analyzer.live && limGain < .98f && (Analyzer.source == Analyzer.LAB || (Analyzer.source == Analyzer.CAPTURE && !CaptureEngine.monitor))
    val bandsOn = AudioState.gains.count { it != 0f }; val filtersOn = AudioState.filters.count { it.on }
    val fxOn = Fx.all.filter { it.key !in setOf("limiter", "ceiling", "protect") && isOn(it) }
    val peak = remember(AudioState.revision) { AudioState.peakDb() }

    val status: @Composable () -> Unit = {
        // Engine state line: four lamps, each bound to a real condition.
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val live = Analyzer.live
            Lamp(Ok, if (AudioState.on) "Engine on" else "Bypass", if (AudioState.on) 1f else 0f)
            Lamp(lk.accent, "Signal", if (live) (maxOf(Analyzer.rmsL, Analyzer.rmsR) + 48f) / 42f else 0f)
            // Full brightness at 6 dB of gain reduction.
            // How many dB the limiter is taking away: measured for MOX DSP, estimated from the curve for the system engine.
            val rev = AudioState.revision
            val over = remember(rev) { AudioState.peakDb() - AudioState.g("ceiling") }
            val held = if (limiting) -20f * kotlin.math.log10(limGain.coerceAtLeast(.001f))
                else if (Analyzer.live && AudioState.on && AudioState.g("limiter") > 0f && Analyzer.source == Analyzer.OUTPUT) over.coerceAtLeast(0f) else 0f
            Box(Modifier.tap { Ui.say(if (held > .5f) "Limiter is holding back ${"%.1f".format(held)} dB" else "Limiter is not holding anything back") }) {
                Lamp(if (held > 9f) Bad else Warn, "Limiter", held / 6f)
            }
            Lamp(Bad, "Clip", if (Analyzer.clip) 1f else if (live) (maxOf(Analyzer.peakL, Analyzer.peakR) + 4f) / 4f else 0f)
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T(if (AudioState.edited) "Your sound" else PresetStore.find(AudioState.presetId)?.category ?: "Your sound", size = 10, color = lk.accent, caps = true, weight = FontWeight.Bold)
                    T(AudioState.presetName, size = 26, weight = FontWeight.Bold, maxLines = 1)
                }
                // While drawing, the two arrows are undo and redo.
                if (Draw.on) {
                    IconKey(KEY_UNDO, AudioState.canUndo) { AudioState.undo() }
                    Spacer(Modifier.width(6.dp))
                    IconKey(KEY_REDO, AudioState.canRedo) { AudioState.redo() }
                } else {
                    IconKey(KEY_PREV) { stepPreset(-1) }
                    Spacer(Modifier.width(6.dp))
                    IconKey(KEY_NEXT) { stepPreset(1) }
                }
            }
            EqGraph(if (window().short) 110.dp else if (landscape) 130.dp else 160.dp, readout = true)
            VolumeControls()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat("OUTPUT", Profiles.routeName, Modifier.weight(1.3f))
                MiniStat("MODE", when { CaptureEngine.running -> if (CaptureEngine.monitor) "Monitor" else "Capture"; Prefs.engineMode == 0 -> "Global mix"; else -> "Player sessions" }, Modifier.weight(1f))
                MiniStat("PEAK", "${peak.db()} dB", Modifier.weight(1f), if (peak > 0f && AudioState.g("limiter") == 0f) Bad else if (peak > 6f) Warn else null)
            }
            if (AudioState.on) T(AudioState.status, size = 11, color = lk.muted, maxLines = 2)
        }
    }
    val meters: @Composable () -> Unit = {
        Panel(title = "OUTPUT METER", trailing = { Link(if (Analyzer.live) Analyzer.sourceNames[Analyzer.source] else "Sound Lab") { Nav.go(2) } }) {
            // Keep exactly the same meter space when the analyser becomes idle.
            SpectrumView(Modifier.fillMaxWidth().height(84.dp), showPre = false)
            LevelMeters()
            Row { T("Short-term loudness", Modifier.weight(1f), size = 12, color = lk.muted); T(if (Analyzer.live && Analyzer.lufsS > -119f) "%.1f LUFS".format(Analyzer.lufsS) else "–", size = 12, mono = true) }
            Row { T("Limiter gain reduction", Modifier.weight(1f), size = 12, color = lk.muted); T("%.1f dB".format(if (limiting) 20f * kotlin.math.log10(limGain.coerceAtLeast(.001f)) else 0f), size = 12, mono = true, color = if (limiting) Warn else lk.muted) }
        }
    }
    val controls: @Composable () -> Unit = {
        Panel(title = "QUICK CONTROLS") {
            // Master is the phone's output volume; Preamp is the level going into the equaliser. They are separate.
            val ctx = LocalContext.current
            val audio = remember { ctx.getSystemService(android.media.AudioManager::class.java) }
            val stream = android.media.AudioManager.STREAM_MUSIC
            val top = remember { (audio?.getStreamMaxVolume(stream) ?: 15).coerceAtLeast(1) }
            var master by remember { mutableFloatStateOf((audio?.getStreamVolume(stream) ?: 0) * 100f / top) }
            LaunchedEffect(Unit) {
                while (true) {
                    val now = audio?.getStreamVolume(stream) ?: 0
                    if (Adjust.label != "Master" && now != kotlin.math.round(master * top / 100f).toInt()) master = now * 100f / top
                    kotlinx.coroutines.delay(400)
                }
            }
            Row(Modifier.fillMaxWidth().zIndex(2f), horizontalArrangement = Arrangement.SpaceEvenly) {
                Knob(master, 0f..100f, {
                    master = it
                    try { audio?.setStreamVolume(stream, kotlin.math.round(it * top / 100f).toInt(), 0) } catch (e: SecurityException) { Ui.say("Android did not allow the volume change") }
                }, "Master", "${master.toInt()} %", size = 82.dp, step = 1f, reset = master, origin = 0f)
                Knob(AudioState.preamp, -24f..12f, { AudioState.setPreampDb(it) }, "Preamp", "${AudioState.preamp.db()} dB", size = 82.dp, reset = 0f, origin = 0f)
            }
            Row(Modifier.fillMaxWidth().zIndex(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                Knob(AudioState.g("bass"), -12f..12f, { AudioState.setFx("bass", it) }, "Bass", "${AudioState.g("bass").db()} dB", size = 82.dp, reset = 0f, origin = 0f)
                Knob(AudioState.g("treble"), -12f..12f, { AudioState.setFx("treble", it) }, "Treble", "${AudioState.g("treble").db()} dB", size = 82.dp, reset = 0f, origin = 0f)
            }
            ToggleRow("Limiter", AudioState.g("limiter") > 0f, sub = "Stops loud boosts from distorting. Off is louder but can crackle.") { AudioState.setFx("limiter", if (it) 1f else 0f) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Shortcut("Equalizer", "${AudioState.freqs.size} bands", Modifier.weight(1f)) { Nav.eqTab = 0; Nav.go(1) }
                Shortcut("Effects", "${fxOn.size} active", Modifier.weight(1f)) { Nav.eqTab = 2; Nav.go(1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Shortcut("Sound Lab", if (Analyzer.live) "live" else "analyser", Modifier.weight(1f)) { Nav.go(2) }
                Shortcut("Devices", Profiles.routeName, Modifier.weight(1f)) { Nav.eqTab = 4; Nav.go(1) }
            }
        }
    }
    val chain: @Composable () -> Unit = {
        Panel(title = "PROCESSING CHAIN") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag("Preamp ${AudioState.preamp.db()} dB", AudioState.preamp != 0f) { Nav.eqTab = 0; Nav.go(1) }
                Tag("EQ  $bandsOn / ${AudioState.freqs.size} bands", bandsOn > 0) { Nav.eqTab = 0; Nav.go(1) }
                if (filtersOn > 0) Tag("$filtersOn parametric", true) { Nav.eqTab = 1; Nav.go(1) }
                fxOn.take(9).forEach { d -> Tag(d.label, true) { openEffect(d.key) } }
                if (fxOn.size > 9) Tag("+${fxOn.size - 9} more") { Nav.eqTab = 2; Nav.go(1) }
                Tag(if (AudioState.g("limiter") > 0f) "Limiter ${AudioState.g("ceiling").fmt()} dB" else "Limiter off", AudioState.g("limiter") > 0f) { openEffect("limiter") }
            }
            if (fxOn.any { it.path == FxPath.DSP } && (!CaptureEngine.running || CaptureEngine.monitor)) T("Some active effects are MOX DSP only: they are heard in Sound Lab and the capture engine, not on other apps through the system engine.", size = 11, color = lk.muted)
        }
    }
    val playing: @Composable () -> Unit = {
        Panel(title = "NOW PLAYING", trailing = { Link("REFRESH") { NowPlaying.start(ctx) } }) {
            if (!NowPlaying.access) {
                T("Media controls unavailable", size = 13, color = lk.muted)
                Link("Enable notification access") { try { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (e: Exception) { Ui.say("Settings page not available") } }
            } else {
                T(NowPlaying.title.ifBlank { "Nothing playing" }, size = 16, maxLines = 1, weight = FontWeight.Medium)
                T(listOf(NowPlaying.artist, NowPlaying.app).filter { it.isNotBlank() }.joinToString("  ·  "), size = 11, color = lk.muted, maxLines = 1)
                PlayProgress()
                if (Prefs.musicBars != 0) Box(Modifier.fillMaxWidth().tap { Prefs.musicBars = Prefs.musicBars % (MUSIC_BAR_STYLES.size - 1) + 1 }) {
                    MusicBars(Modifier.fillMaxWidth().height(48.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransportBtn("PREV", -1, Modifier.weight(1f)) { NowPlaying.prev() }
                    Btn(if (NowPlaying.playing) "PAUSE" else "PLAY", Modifier.weight(1f), primary = true) { NowPlaying.playPause() }
                    TransportBtn("NEXT", 1, Modifier.weight(1f)) { NowPlaying.next() }
                }
            }
        }
    }
    Screen {
        GraphPermission()
        if (landscape) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // Landscape: status and meters on the left, controls on the right, so nothing needs a long scroll.
            Column(Modifier.weight(1.15f), verticalArrangement = Arrangement.spacedBy(12.dp)) { status(); meters() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls(); chain(); playing() }
        } else { status(); meters(); controls(); chain(); playing() }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier, hot: Color? = null) {
    val lk = LocalLook.current
    Column(modifier.tile(lk.accent.copy(alpha = if (lk.spec.dark) .10f else .07f), 14.dp).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        T(label, size = 9, color = lk.accent, caps = true, weight = FontWeight.Bold)
        T(value, size = 12, weight = FontWeight.SemiBold, maxLines = 2, color = hot ?: lk.text)
    }
}

/** Drag the track position; commit one seek when the finger is released. */
@Composable
private fun PlayProgress() {
    val lk = LocalLook.current
    val total = NowPlaying.duration
    // With no track the bar stays, disabled, so the page does not jump.
    val known = total > 0L
    var at by remember(NowPlaying.title, total) { mutableStateOf(NowPlaying.positionNow()) }
    var dragging by remember(NowPlaying.title, total) { mutableStateOf(false) }
    LaunchedEffect(NowPlaying.playing, NowPlaying.title, total) {
        while (true) { if (!dragging) at = NowPlaying.positionNow(); kotlinx.coroutines.delay(100) }
    }
    val done = if (known) (at.toFloat() / total).coerceIn(0f, 1f) else 0f
    fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        androidx.compose.material3.Slider(
            value = done,
            onValueChange = { dragging = true; at = (it.toDouble() * total).toLong().coerceIn(0L, total) },
            onValueChangeFinished = {
                if (!NowPlaying.seekTo(at)) Ui.say("This player does not support seeking")
                dragging = false
                at = NowPlaying.positionNow()
            },
            enabled = known && NowPlaying.canSeek,
            modifier = Modifier.fillMaxWidth().height(32.dp),
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = lk.text, activeTrackColor = lk.accent, inactiveTrackColor = lk.text.copy(alpha = .16f)
            )
        )
        Row {
            T(if (known) clock(at.coerceAtMost(total)) else "–:––", size = 10, mono = true, color = lk.muted)
            Spacer(Modifier.weight(1f))
            T(if (known) clock(total) else "–:––", size = 10, mono = true, color = lk.muted)
        }
    }
}

/** A booster that adds gain in front of the limiter, so that boosted peaks are held rather than clipped. */
@Composable
private fun VolumeControls() {
    val boost = AudioState.g("boost")
    SliderRow("Volume booster", if (boost == 0f) "off" else "+${"%.1f".format(boost)} dB", boost / 12f * 100f, 0f..100f, step = 1f, reset = 0f) {
        AudioState.setFx("boost", it * .12f)
        // The limiter with a -1 dB ceiling is what keeps the boosted peaks clean.
        if (it > 0f) {
            if (AudioState.g("limiter") == 0f) AudioState.setFx("limiter", 1f)
            if (AudioState.g("ceiling") > -1f) AudioState.setFx("ceiling", -1f)
        }
    }
}
