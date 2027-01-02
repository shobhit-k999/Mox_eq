package dev.mox.eq.features

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.Analyzer
import dev.mox.eq.ui.*
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun PencilButton(on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val lk = LocalLook.current
    // The button wears the theme: a glass drop, a metal knob, a lit key or a flat block.
    val shape = when (lk.spec.button) { Style.SWISS -> RectangleShape; Style.GRAPHITE -> RoundedCornerShape(4.dp); else -> CircleShape }
    val face = when (lk.spec.button) {
        Style.GLASS -> Modifier.clip(shape).lightGlass(shape, lk.spec.dark).background(if (on) lk.accent.copy(alpha = .85f) else Color.Transparent)
        Style.SKEUO -> Modifier.clip(shape).background(Brush.verticalGradient(if (on) listOf(lk.accent.lighter(.35f), lk.accent.darker(.25f)) else listOf(lk.panel.lighter(.3f), lk.panel.darker(.25f))))
            .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .5f), Color.Black.copy(alpha = .6f))), shape)
        Style.MOX -> Modifier.clip(shape).background(if (on) Brush.linearGradient(listOf(lk.accent, Color(0xFFFF5CC8))) else Brush.linearGradient(listOf(lk.panel, lk.panel)))
            .border(1.5.dp, Brush.linearGradient(listOf(lk.accent, Color(0xFFFF5CC8))), shape)
        else -> Modifier.clip(shape).background(if (on) lk.accent else lk.panel).border(if (lk.spec.button == Style.SWISS) 2.dp else 1.dp, if (lk.spec.button == Style.SWISS) lk.text else lk.accent.copy(alpha = .6f), shape)
    }
    Canvas(modifier.padding(4.dp).size(36.dp).then(face).semantics { contentDescription = "Draw EQ curve" }.tap(onClick)) {
        val c = if (on) lk.onAccent else lk.text
        val u = size.width / 36f
        drawLine(c, Offset(13f * u, 23f * u), Offset(24f * u, 12f * u), 5f * u)
        drawPath(Path().apply { moveTo(9f * u, 27f * u); lineTo(10.5f * u, 21.5f * u); lineTo(14.5f * u, 25.5f * u); close() }, c)
    }
}

/**
 * The response graph with its pencil. A second tap on the pencil keeps the drawing; undo and redo are the
 * buttons already beside the graph. While a knob is turned the curve fades and its value is shown here.
 */
@Composable
fun EqGraph(height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, full: Boolean = false, readout: Boolean = false) {
    val lk = LocalLook.current
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val turning = readout && Adjust.label != null
    val shown by animateFloatAsState(if (turning) 0f else 1f, tween(lk.ms(220)), label = "graph-fade")
    if (readout) DisposableEffect(Unit) { onDispose { Adjust.graphVisible = false } }
    Box(modifier.fillMaxWidth().then(if (full) Modifier.fillMaxHeight() else Modifier.height(height)).onGloballyPositioned {
        val seen = it.boundsInRoot(); bounds = seen; Draw.area = seen
        if (readout) Adjust.graphVisible = seen.height > it.size.height * .6f
    }) {
        Box(Modifier.fillMaxSize().padding(top = if (full) 0.dp else 40.dp).graphicsLayer { alpha = shown }) {
            if (Draw.on) DrawableGraph(Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().then(if (full) Modifier else Modifier.tap { Full.open(bounds) })) {
                ResponseGraph(Modifier.fillMaxSize(), spectrum = true)
            }
        }
        if (turning || shown < 1f) Column(Modifier.align(Alignment.Center).graphicsLayer { alpha = 1f - shown }, horizontalAlignment = Alignment.CenterHorizontally) {
            T(Adjust.label.orEmpty(), size = 14, color = lk.muted, caps = true)
            T(if (Adjust.label != null) Adjust.value else "", size = 46, weight = FontWeight.Black, maxLines = 1)
        }
        if (!turning) PencilButton(Draw.on, Modifier.align(Alignment.TopEnd)) { Draw.on = !Draw.on }
    }
}

/** The floating value readout, used when the graph has been scrolled out of sight. */
@Composable
fun AdjustHud(modifier: Modifier) {
    val lk = LocalLook.current
    val label = Adjust.label ?: return
    if (Adjust.graphVisible) return
    Column(modifier.background(lk.panel.copy(alpha = .97f), RoundedCornerShape(22.dp)).border(1.dp, lk.text.copy(alpha = .25f), RoundedCornerShape(22.dp))
        .padding(horizontal = 36.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T(label, size = 12, color = lk.muted, caps = true)
        T(Adjust.value, size = 34, weight = FontWeight.Black)
    }
}

/** Recent frames stacked into the distance. Drag sideways to look around. */
@Composable
private fun Ridges(frame: FloatArray, base: Float, gain: Float, modifier: Modifier) {
    val lk = LocalLook.current
    val history = remember { ArrayDeque<FloatArray>() }
    remember(frame) { history.addLast(frame); while (history.size > 28) history.removeFirst(); 0 }
    var turn by remember { mutableFloatStateOf(.35f) }
    Canvas(modifier.semantics { contentDescription = "3D history" }.pointerInput(Unit) {
        detectHorizontalDragGestures { c, d -> c.consume(); turn = (turn + d / size.width * 2f).coerceIn(-1f, 1f) }
    }) {
        frame.size   // read here so that a new frame redraws
        val count = history.size
        for ((index, f) in history.withIndex()) {
            val z = 1f - (index + 1f) / count
            val scale = 1f - .42f * z
            val floor = size.height * (base - .52f * z)
            val centre = size.width / 2 + turn * (z - .5f) * size.width * .3f
            val line = Path()
            for (i in f.indices) {
                val x = centre + (i / (f.size - 1f) - .5f) * size.width * .84f * scale
                val y = floor - f[i] * size.height * gain * scale
                if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            drawPath(line, (if (index == count - 1) lk.text else lk.accent).copy(alpha = 1f - .85f * z), style = Stroke((2.2f - 1.4f * z).dp.toPx()))
        }
    }
}

/** The vectorscope with time as depth, turned by dragging. */
@Composable
private fun Vector3D(modifier: Modifier) {
    val lk = LocalLook.current
    val l = Analyzer.scopeL; val r = Analyzer.scopeR; val live = Analyzer.live
    var angle by remember { mutableFloatStateOf(.7f) }
    Canvas(modifier.semantics { contentDescription = "3D vectorscope" }.pointerInput(Unit) {
        detectHorizontalDragGestures { c, d -> c.consume(); angle += d / size.width * 4f }
    }) {
        val cx = size.width / 2; val cy = size.height / 2
        val rad = minOf(cx, cy) * .9f
        val ca = cos(angle); val sa = sin(angle)
        fun project(x: Float, y: Float, z: Float): Offset {
            val rx = x * ca - z * sa; val rz = x * sa + z * ca
            val k = 1f / (1f + .28f * rz)
            return Offset(cx + rx * rad * k, cy - y * rad * k)
        }
        for (z in floatArrayOf(-.7f, .7f)) {
            var last = project(1f, 0f, z)
            for (i in 1..48) { val a = i / 48f * 6.2832f; val next = project(cos(a), sin(a), z); drawLine(lk.line, last, next, 1f); last = next }
        }
        drawLine(lk.muted, project(0f, -1f, 0f), project(0f, 1f, 0f), 1f)
        drawLine(lk.muted, project(-1f, 0f, 0f), project(1f, 0f, 0f), 1f)
        if (!live) return@Canvas
        for (i in l.indices) {
            val side = ((l[i] - r[i]) * .7071f).coerceIn(-1f, 1f); val mid = ((l[i] + r[i]) * .7071f).coerceIn(-1f, 1f)
            val t = i / (l.size - 1f)
            drawCircle(lk.accent.copy(alpha = .25f + .7f * t), 1.6.dp.toPx(), project(-side, mid, (t - .5f) * 1.4f))
        }
    }
}

/** Left and right as solid columns with a side and a top face. */
@Composable
private fun Towers(modifier: Modifier) {
    val lk = LocalLook.current
    val left = Analyzer.peakL; val right = Analyzer.peakR; val rl = Analyzer.rmsL; val rr = Analyzer.rmsR
    Canvas(modifier.semantics { contentDescription = "Level columns" }) {
        val depth = 18.dp.toPx(); val width = size.width * .24f; val bottom = size.height - 4.dp.toPx(); val full = size.height - depth - 8.dp.toPx()
        fun frac(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f)
        for ((n, values) in listOf(left to rl, right to rr).withIndex()) {
            val x = size.width * (.18f + .4f * n)
            val top = bottom - full * frac(values.second)
            val color = if (values.first > -1f) Bad else lk.accent
            drawRect(lk.line, Offset(x, bottom - full), androidx.compose.ui.geometry.Size(width, full), style = Stroke(1f))
            drawRect(color, Offset(x, top), androidx.compose.ui.geometry.Size(width, bottom - top))
            drawPath(Path().apply { moveTo(x + width, top); lineTo(x + width + depth, top - depth); lineTo(x + width + depth, bottom - depth); lineTo(x + width, bottom); close() }, color.copy(alpha = .45f))
            drawPath(Path().apply { moveTo(x, top); lineTo(x + depth, top - depth); lineTo(x + width + depth, top - depth); lineTo(x + width, top); close() }, color.copy(alpha = .75f))
            val peak = bottom - full * frac(values.first)
            drawLine(lk.text, Offset(x, peak), Offset(x + width, peak), 2.dp.toPx())
        }
    }
}

@Composable
private fun LoudnessHistory(modifier: Modifier, history: ArrayDeque<Float>, tick: FloatArray) {
    val lk = LocalLook.current
    Canvas(modifier.semantics { contentDescription = "Short-term loudness history" }) {
        tick.size
        fun y(v: Float) = size.height * (-v / 60f).coerceIn(0f, 1f)
        for (v in intArrayOf(-48, -36, -24, -12)) drawLine(lk.line, Offset(0f, y(v.toFloat())), Offset(size.width, y(v.toFloat())), 1f)
        drawLine(Warn, Offset(0f, y(-14f)), Offset(size.width, y(-14f)), 1.5.dp.toPx())
        val step = size.width / 299f
        var i = 0
        var last: Offset? = null
        for (v in history) {
            val at = Offset(i * step, y(v))
            last?.let { drawLine(lk.accent, it, at, 2.dp.toPx()) }
            last = at; i++
        }
    }
}

private fun dbText(v: Float) = if (v <= -119f) "–" else "%.1f dB".format(v)

private fun note(f: Float): String {
    if (f <= 0f) return "–"
    val midi = (69 + 12 * ln(f / 440f) / ln(2f)).roundToInt()
    if (midi < 0) return "–"
    return listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")[midi % 12] + (midi / 12 - 1)
}

/** One scope or meter with a large live picture and every reading the analyser has for it. */
@Composable
fun ScopePage(name: String) {
    AnalyzerLoop()
    KeepScreenOn()
    val lk = LocalLook.current
    val live = Analyzer.live
    val bars = Analyzer.bars
    val loudness = remember { ArrayDeque<Float>() }
    remember(bars) { if (Analyzer.live) { loudness.addLast(Analyzer.lufsS); while (loudness.size > 300) loudness.removeFirst() }; 0 }
    val big = Modifier.fillMaxWidth().height(if (window().short) 180.dp else 300.dp)

    Panes(leftWeight = 1.3f, left = {
        Link("‹  Back to Sound Lab") { Nav.go(2) }
        when (name) {
            "Spectrum" -> {
                val f = remember(bars) { FloatArray(bars.size) { ((bars[it] + 90f) / 90f).coerceIn(0f, 1f) } }
                Panel(title = "3D waterfall") { Ridges(f, .96f, .4f, big) }
                Panel(title = "Spectrum") { SpectrumView(Modifier.fillMaxWidth().height(180.dp)) }
            }
            "Spectrogram" -> Panel(title = "Time and frequency") { SpectrogramView(big) }
            "Oscilloscope" -> {
                val scope = Analyzer.scopeL
                Panel(title = "3D waveform") { Ridges(scope, .78f, .3f, big) }
                Panel(title = "Waveform") { ScopeView(Modifier.fillMaxWidth().height(180.dp)) }
            }
            "Vectorscope" -> {
                Panel(title = "3D stereo field") { Vector3D(big) }
                Panel(title = "Goniometer") { VectorscopeView(Modifier.fillMaxWidth().height(220.dp)) }
            }
            "Loudness" -> Panel(title = "Short-term history  ·  line at -14 LUFS") { LoudnessHistory(big, loudness, bars) }
            else -> {
                Panel(title = "Left and right") { Towers(big) }
                Panel(title = "Meters") { LevelMeters() }
            }
        }
    }, right = {
        Panel(title = "Source") {
            InfoRow("Listening to", Analyzer.sourceNames.getOrElse(Analyzer.source) { "–" })
            InfoRow("Signal", if (live) "live" else "none")
            InfoRow("Sample rate", "${Analyzer.rate} Hz")
            InfoRow("Channels", if (!live) "–" else if (Analyzer.stereo) "stereo" else "mono")
        }
        Panel(title = "Readings") {
            when (name) {
                "Spectrum", "Spectrogram" -> {
                    val peak = if (live) Analyzer.peakHz else 0f
                    InfoRow("Strongest frequency", if (peak > 0f) hz(peak) else "–")
                    InfoRow("Nearest note", note(peak))
                    var power = 0.0; var weighted = 0.0
                    for (i in bars.indices) if (bars[i] > -100f) { val p = 10.0.pow(bars[i] / 10.0); power += p; weighted += p * (Analyzer.barFreqs[i] + Analyzer.barFreqs[i + 1]) / 2 }
                    InfoRow("Spectral centre (brightness)", if (live && power > 0) hz((weighted / power).toFloat()) else "–")
                    val ranges = listOf("Sub 20–60" to (20f to 60f), "Bass 60–250" to (60f to 250f), "Low mid 250–500" to (250f to 500f),
                        "Mid 500–2k" to (500f to 2000f), "High mid 2k–4k" to (2000f to 4000f), "Presence 4k–6k" to (4000f to 6000f), "Air 6k–20k" to (6000f to 20001f))
                    for ((label, range) in ranges) {
                        var top = -120f
                        for (i in bars.indices) { val centre = (Analyzer.barFreqs[i] + Analyzer.barFreqs[i + 1]) / 2; if (centre >= range.first && centre < range.second) top = maxOf(top, bars[i]) }
                        InfoRow(label, if (live) dbText(top) else "–")
                    }
                    InfoRow("FFT size", "${Analyzer.fftSizes[Analyzer.fftSize.coerceIn(0, 2)]}")
                }
                "Loudness" -> {
                    fun lu(v: Float) = if (v <= -119f) "–" else "%.1f LUFS".format(v)
                    InfoRow("Momentary", lu(Analyzer.lufsM)); InfoRow("Short-term", lu(Analyzer.lufsS)); InfoRow("Integrated", lu(Analyzer.lufsI))
                    InfoRow("True peak", if (Analyzer.truePeakDb <= -119f) "–" else "%.1f dBTP".format(Analyzer.truePeakDb))
                    val heard = loudness.filter { it > -70f }
                    InfoRow("Short-term spread", if (heard.size < 2) "–" else "%.1f LU".format(heard.maxOf { it } - heard.minOf { it }))
                    for ((label, target) in listOf("Against streaming (-14)" to -14f, "Against podcast (-16)" to -16f, "Against broadcast (-23)" to -23f))
                        InfoRow(label, if (Analyzer.lufsI <= -119f) "–" else "%+.1f LU".format(Analyzer.lufsI - target))
                    Link("Reset measurement") { Analyzer.resetLoudness(); loudness.clear() }
                }
                else -> {
                    InfoRow("Peak left / right", if (live) "${dbText(Analyzer.peakL)}  /  ${dbText(Analyzer.peakR)}" else "–")
                    InfoRow("Average (RMS) left / right", if (live) "${dbText(Analyzer.rmsL)}  /  ${dbText(Analyzer.rmsR)}" else "–")
                    InfoRow("Headroom", if (live) dbText(-maxOf(Analyzer.peakL, Analyzer.peakR)) else "–")
                    InfoRow("Crest factor (punch)", if (live) dbText(maxOf(Analyzer.peakL, Analyzer.peakR) - maxOf(Analyzer.rmsL, Analyzer.rmsR)) else "–")
                    InfoRow("Balance (L minus R)", if (live) dbText(Analyzer.rmsL - Analyzer.rmsR) else "–")
                    InfoRow("Correlation", if (live && Analyzer.stereo) "%+.2f".format(Analyzer.corr) else "–")
                    val l = Analyzer.scopeL; val r = Analyzer.scopeR
                    var mid = 0f; var side = 0f; var offset = 0f
                    for (i in l.indices) { mid += abs(l[i] + r[i]); side += abs(l[i] - r[i]); offset += l[i] + r[i] }
                    InfoRow("Stereo width (side / mid)", if (live && Analyzer.stereo && mid > 0f) "${(side / mid * 100).roundToInt()} %" else "–")
                    InfoRow("DC offset", if (live) "%+.3f".format(offset / (2 * l.size)) else "–")
                    InfoRow("Scope window", "%.1f ms".format(Analyzer.SCOPE * (1 shl Analyzer.scopeSpan.coerceIn(0, 3)) * 1000f / Analyzer.rate))
                    InfoRow("Clipping", if (Analyzer.clip) "detected" else "none")
                }
            }
        }
        Panel(title = "How to read it") {
            T(when (name) {
                "Spectrum" -> "Left is bass, right is treble, height is level. In the 3D view the front line is now and older moments move back."
                "Spectrogram" -> "Time runs left to right, frequency bottom to top, and brighter colour means louder."
                "Oscilloscope" -> "The shape of the wave itself. Flat tops mean clipping."
                "Vectorscope" -> "A thin upright line is mono. A wider cloud is a wider stereo picture. Drag the 3D view to turn it."
                "Loudness" -> "LUFS measures how loud something sounds. The lines below compare it with common delivery targets."
                else -> "Solid columns are average level, the white line is the peak. Keep peaks below 0 dB."
            }, size = 12, color = lk.muted)
        }
    })
}

/** Like a video: the screen stays on while a live picture is being watched. */
@Composable
private fun KeepScreenOn() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
}
