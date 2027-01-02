package dev.mox.eq.ui

import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mox.eq.core.AudioState
import dev.mox.eq.core.EqConfig
import dev.mox.eq.core.Prefs
import dev.mox.eq.core.Style
import dev.mox.eq.core.fmt
import dev.mox.eq.engine.Analyzer
import dev.mox.eq.engine.Curve
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.ln

/** Runs the analyser while the calling screen is visible; nothing is computed otherwise. */
@Composable
fun AnalyzerLoop() {
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { while (isActive) { synchronized(Analyzer) { Analyzer.update() }; delay(if (Analyzer.turbo) 14L else 1000L / Prefs.vizFps.coerceIn(10, 60)) } } }
}

private val GRID_F = floatArrayOf(20f, 50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10000f, 20000f)
private val LABEL_F = mapOf(20f to "20", 100f to "100", 1000f to "1k", 10000f to "10k", 20000f to "20k")
private fun fx(f: Float, w: Float) = (ln(f / 20f) / ln(1000f)) * w

private fun DrawScope.freqGrid(lk: Look, tm: TextMeasurer, bottom: Float) {
    val st = TextStyle(color = lk.muted, fontSize = 9.sp, fontFamily = lk.font)
    for (f in GRID_F) {
        val x = fx(f, size.width)
        drawLine(lk.line, Offset(x, 0f), Offset(x, bottom), 1f)
        LABEL_F[f]?.let { val l = tm.measure(it, st); drawText(l, topLeft = Offset((x - l.size.width / 2f).coerceIn(0f, size.width - l.size.width), bottom + 2.dp.toPx())) }
    }
}

private fun curveOf(c: EqConfig, fr: FloatArray): FloatArray {
    val r = Curve.response(Curve.filters(c, AudioState.volume, AudioState.speaker), fr)
    val off = c.preamp
    return FloatArray(r.size) { r[it] + off }
}

/** The real combined response of the current configuration (bands, tone, parametric filters, preamp and boost), computed from the same biquads the DSP runs. */
@Composable
fun ResponseGraph(modifier: Modifier = Modifier, spectrum: Boolean = false, labels: Boolean = true) {
    val lk = LocalLook.current
    val tm = rememberTextMeasurer()
    val rev = AudioState.revision
    val fr = remember { Curve.logFreqs(160) }
    val curve = remember(rev) { curveOf(AudioState.config(), fr) }
    val other = remember(rev) { (if (AudioState.slot != 0) AudioState.slotConfig(3 - AudioState.slot) else null)?.let { curveOf(it, fr) } }
    val peak = curve.maxOrNull() ?: 0f
    val bars = if (spectrum) Analyzer.bars else null
    Canvas(modifier.semantics { contentDescription = "Frequency response graph, peak ${peak.fmt()} decibels" }) {
        val bottom = if (labels) size.height - 14.dp.toPx() else size.height
        val range = 18f
        fun y(db: Float) = bottom / 2 - db.coerceIn(-range, range) / range * (bottom / 2)
        val st = TextStyle(color = lk.muted, fontSize = 9.sp, fontFamily = lk.font)
        // The decibel numbers have their own margin, so the curve and bars never run over them.
        val gutter = if (labels) GRAPH_GUTTER.toPx() else 0f
        if (labels) for (d in intArrayOf(-12, -6, 0, 6, 12)) {
            val word = tm.measure((if (d > 0) "+" else "") + d, st)
            drawText(word, topLeft = Offset(gutter - word.size.width - 5.dp.toPx(), y(d.toFloat()) - word.size.height / 2f))
        }
        inset(left = gutter, top = 0f, right = gutter, bottom = 0f) {
        if (labels) freqGrid(lk, tm, bottom)
        for (d in intArrayOf(-12, -6, 6, 12)) drawLine(lk.line, Offset(0f, y(d.toFloat())), Offset(size.width, y(d.toFloat())), 1f)
        drawLine(lk.muted, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx())
        if (bars != null) {
            val floor = Prefs.vizFloor; val bw = size.width / Analyzer.BARS
            for (i in bars.indices) { val h = ((bars[i] - floor) / -floor).coerceIn(0f, 1f) * bottom
                drawRect(lk.text.copy(alpha = .13f), Offset(i * bw, bottom - h), Size(bw - 1f, h)) }
        }
        fun path(c: FloatArray) = Path().apply { for (i in c.indices) { val x = fx(fr[i], size.width); if (i == 0) moveTo(x, y(c[i])) else lineTo(x, y(c[i])) } }
        if (other != null) drawPath(path(other), lk.muted, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
        val p = path(curve)
        val ink = if (peak > 0.05f && AudioState.g("limiter") == 0f) Bad else lk.accent
        if (lk.style != Style.SWISS) {
            val fill = Path().apply { addPath(p); lineTo(size.width, y(0f)); lineTo(0f, y(0f)); close() }
            drawPath(fill, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(ink.copy(alpha = .30f), ink.copy(alpha = .05f), ink.copy(alpha = .30f)), 0f, bottom))
            drawPath(p, ink.copy(alpha = .22f), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round))   // soft glow
        }
        drawPath(p, ink, style = Stroke((if (lk.style == Style.SWISS) 2.5f else 2.2f).dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** Live spectrum of the selected source; existing bars decay to the floor on silence. */
@Composable
fun SpectrumView(modifier: Modifier = Modifier, showPre: Boolean = true, showCurve: Boolean = false, demo: Boolean = false, styleOverride: Int? = null) {
    val lk = LocalLook.current
    val tm = rememberTextMeasurer()
    val demoT = if (demo) androidx.compose.animation.core.rememberInfiniteTransition(label = "demo").animateFloat(0f, 6.2832f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3000, easing = androidx.compose.animation.core.LinearEasing)), label = "t").value else 0f
    val bars = if (demo) FloatArray(Analyzer.BARS) { i -> Prefs.vizFloor * (1f - (.4f + .3f * kotlin.math.sin(demoT * 2f + i * .5f) * kotlin.math.cos(demoT + i * .2f)) * (1f - i / Analyzer.BARS.toFloat() * .5f)) } else Analyzer.bars
    val hold = Analyzer.hold; val pre = if (showPre && !demo) Analyzer.barsPre else null
    val live = Analyzer.live; val style = styleOverride ?: Prefs.spectrumStyle; val floor = Prefs.vizFloor
    val rev = AudioState.revision
    val fr = remember { Curve.logFreqs(120) }
    val curve = remember(rev, showCurve) { if (showCurve) curveOf(AudioState.config(), fr) else null }
    Canvas(modifier.semantics { contentDescription = if (live) "Live spectrum analyser" else "Spectrum analyser, no signal" }) {
        val bottom = size.height - 14.dp.toPx()
        val gutter = GRAPH_GUTTER.toPx()
        val st = TextStyle(color = lk.muted, fontSize = 9.sp, fontFamily = lk.font)
        var d = -12f
        while (d > floor) {
            val y = d / floor * bottom
            val word = tm.measure(d.toInt().toString(), st)
            drawText(word, topLeft = Offset(gutter - word.size.width - 5.dp.toPx(), y - word.size.height / 2f))
            d -= if (floor < -70f) 24f else 12f
        }
        inset(left = gutter, top = 0f, right = gutter, bottom = 0f) {
        freqGrid(lk, tm, bottom)
        d = -12f
        while (d > floor) {
            val y = d / floor * bottom
            drawLine(lk.line, Offset(0f, y), Offset(size.width, y), 1f)
            d -= if (floor < -70f) 24f else 12f
        }
        fun h(v: Float) = ((v - floor) / -floor).coerceIn(0f, 1f) * bottom
        val bw = size.width / Analyzer.BARS
        fun col(i: Int, v: Float): androidx.compose.ui.graphics.Color = when (Prefs.vizColor) {
            1 -> if (v > .85f * bottom) Bad else if (v > .6f * bottom) Warn else androidx.compose.ui.graphics.Color(0xFF3DDC84)
            2 -> androidx.compose.ui.graphics.Color.hsv((260f + i * 100f / Analyzer.BARS) % 360f, .55f, 1f)
            else -> lk.accent
        }
        if (pre != null) {
            val p = Path(); for (i in pre.indices) { val x = (i + .5f) * bw; val y = bottom - h(pre[i]); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            drawPath(p, lk.muted, style = Stroke(1.5.dp.toPx()))
        }
        when (style) {
            1 -> { val p = Path(); for (i in bars.indices) { val x = (i + .5f) * bw; val y = bottom - h(bars[i]); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
                val f = Path().apply { addPath(p); lineTo(size.width, bottom); lineTo(0f, bottom); close() }
                drawPath(f, lk.accent.copy(alpha = .18f)); drawPath(p, lk.accent, style = Stroke(2.dp.toPx())) }
            2 -> { val rows = 22; val dh = bottom / rows
                for (i in bars.indices) { val n = (h(bars[i]) / dh).toInt()
                    for (j in 0 until n) drawCircle(col(i, (j + 1) * dh), minOf(bw, dh) * .32f, Offset((i + .5f) * bw, bottom - (j + .5f) * dh)) } }
            3 -> { val seg = 14; val dh = bottom / seg
                for (i in bars.indices) { val n = (h(bars[i]) / dh).toInt()
                    for (j in 0 until n) drawRoundRect(col(i, (j + 1) * dh), Offset(i * bw + 1f, bottom - (j + 1) * dh + 2f), Size(bw - 2f, dh - 4f), androidx.compose.ui.geometry.CornerRadius(3f)) } }
            4 -> for (i in bars.indices) { val v = h(bars[i]) / 2; if (v > 0f) drawRoundRect(col(i, v * 2), Offset(i * bw + 1f, bottom / 2 - v), Size(bw - 2f, v * 2), androidx.compose.ui.geometry.CornerRadius(bw / 2)) }
            else -> for (i in bars.indices) { val v = h(bars[i]); if (v > 0f) drawRect(col(i, v), Offset(i * bw + 1f, bottom - v), Size(bw - 2f, v)) }
        }
        if (Prefs.peakHold) for (i in hold.indices) { val v = h(hold[i]); if (v > 1f) drawRect(lk.text, Offset(i * bw + 1f, bottom - v - 1.5f), Size(bw - 2f, 1.5f)) }
        if (curve != null) {
            val p = Path(); for (i in curve.indices) { val x = fx(fr[i], size.width); val y = bottom / 2 - curve[i].coerceIn(-18f, 18f) / 18f * bottom / 2; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            drawPath(p, lk.text, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))))
        }
        }
    }
}

private fun mfrac(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f)

@Composable
private fun BarMeter(name: String, rms: Float, peak: Float, hold: Float) {
    val lk = LocalLook.current
    val animatedRms by androidx.compose.animation.core.animateFloatAsState(mfrac(rms), androidx.compose.animation.core.tween(90), label = "${name}-rms")
    val animatedPeak by androidx.compose.animation.core.animateFloatAsState(mfrac(peak), androidx.compose.animation.core.tween(55), label = "${name}-peak")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T(name, Modifier.width(14.dp), size = 12, mono = true, color = lk.muted)
        Canvas(Modifier.weight(1f).height(18.dp).semantics { contentDescription = "$name level ${if (peak <= -119f) "silent" else peak.toInt().toString() + " decibels full scale"}" }) {
            val w = size.width; val h = size.height
            val t = 10.dp.toPx(); val top = (h - t) / 2
            val round = CornerRadius(t / 2)
            // One continuous rounded bar: the colour turns at -6 dB and -1 dB.
            val scale = Brush.horizontalGradient(0f to lk.accent, mfrac(-9f) to lk.accent, mfrac(-6f) to Warn, mfrac(-2f) to Warn, mfrac(-1f) to Bad, 1f to Bad, startX = 0f, endX = w)
            drawRoundRect(lk.text.copy(alpha = .10f), Offset(0f, top), Size(w, t), round)
            val peakF = animatedPeak.coerceIn(0f, 1f); val rmsF = animatedRms.coerceIn(0f, 1f)
            if (peakF > 0f) drawRoundRect(scale, Offset(0f, top), Size((w * peakF).coerceAtLeast(t), t), round, alpha = .4f)
            if (rmsF > 0f) drawRoundRect(scale, Offset(0f, top), Size((w * rmsF).coerceAtLeast(t), t), round)
            if (hold > -60f) drawCircle(lk.text, t * .32f, Offset((w * mfrac(hold)).coerceIn(t / 2, w - t / 2), h / 2))
        }
        T(if (hold <= -119f) "–" else hold.fmt(), Modifier.width(46.dp), size = 12, mono = true, align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Level and peak meters for the selected source. Mono sources show one identical reading on both channels. */
@Composable
fun LevelMeters(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BarMeter("L", Analyzer.rmsL, Analyzer.peakL, Analyzer.holdL)
        BarMeter("R", Analyzer.rmsR, Analyzer.peakR, Analyzer.holdR)
    }
}

@Composable
fun CorrelationMeter(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    val ok = Analyzer.live && Analyzer.stereo
    val c = Analyzer.corr
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(12.dp).semantics { contentDescription = if (ok) "Stereo correlation ${"%.2f".format(c)}" else "Stereo correlation not available" }) {
            drawRect(lk.line)
            drawLine(lk.muted, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx())
            if (ok) { val x = (c + 1f) / 2f * size.width
                drawRect(if (c < 0f) Bad else lk.accent, Offset(minOf(x, size.width / 2), 0f), Size(kotlin.math.abs(x - size.width / 2), size.height))
                drawRect(lk.text, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height)) }
        }
        Row { T("-1", size = 10, mono = true, color = lk.muted); Spacer(Modifier.weight(1f))
            T(if (!Analyzer.live) "no signal" else if (!Analyzer.stereo) "not available: this source is mono" else "%+.2f".format(c) + if (c < 0f) "  out of phase" else "", size = 10, mono = true, color = lk.muted)
            Spacer(Modifier.weight(1f)); T("+1", size = 10, mono = true, color = lk.muted) }
    }
}

val GRAPH_GUTTER = 26.dp

/** The response graph with a finger pencil: draw a shape across it and the bands are set to follow it. */
@Composable
fun DrawableGraph(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    var points by remember { androidx.compose.runtime.mutableStateOf(listOf<Offset>()) }
    androidx.compose.foundation.layout.Box(modifier) {
        ResponseGraph(Modifier.matchParentSize(), spectrum = true)
        Canvas(Modifier.matchParentSize().pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val line = mutableListOf(down.position)
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    c.consume()
                    if (!c.pressed) break
                    line.add(c.position); points = line.toList()
                }
                val gutter = GRAPH_GUTTER.toPx()
                if (line.size > 1) applyDrawing(line.map { Offset(it.x - gutter, it.y) }, (size.width - 2f * gutter).coerceAtLeast(1f), size.height - 14.dp.toPx())
                points = emptyList()
            }
        }) {
            for (i in 1 until points.size) drawLine(lk.text, points[i - 1], points[i], 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** Sets every band under the drawn line. Neighbouring filters overlap, so the gains are corrected a few times. */
private fun applyDrawing(line: List<Offset>, width: Float, bottom: Float) {
    val sorted = line.sortedBy { it.x }
    AudioState.newUndoStep()
    // The drawn height is the wanted sound, so it starts from a preamp of zero.
    AudioState.setPreampDb(0f)
    val freqs = AudioState.freqs.toFloatArray()
    val target = HashMap<Int, Float>()
    for (i in freqs.indices) {
        val x = fx(freqs[i], width).coerceIn(0f, width)
        if (x < sorted.first().x - 12f || x > sorted.last().x + 12f) continue
        val right = sorted.indexOfFirst { it.x >= x }.let { if (it < 0) sorted.lastIndex else it }
        val a = sorted[maxOf(0, right - 1)]; val b = sorted[right]
        val y = if (b.x - a.x < .5f) b.y else a.y + (b.y - a.y) * ((x - a.x) / (b.x - a.x)).coerceIn(0f, 1f)
        target[i] = ((bottom / 2 - y) / (bottom / 2) * 18f).coerceIn(-15f, 15f)
    }
    repeat(5) {
        val now = curveOf(AudioState.config(), freqs)
        target.forEach { (i, want) -> AudioState.setBand(i, AudioState.gains[i] + (want - now[i]) * .6f) }
    }
    target.keys.forEach { AudioState.setBand(it, kotlin.math.round(AudioState.gains[it] * 2f) / 2f) }
}

val MUSIC_BAR_STYLES = listOf("Off", "Bars", "Mirror", "Dots", "Wave")

/** The playing sound as a small row of bars; style and count come from settings. */
@Composable
fun MusicBars(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    val bars = Analyzer.bars
    Canvas(modifier.semantics { contentDescription = "Music bars" }) {
        val count = Prefs.musicBarCount.coerceIn(8, 64)
        val w = size.width / count
        val wave = Path()
        for (i in 0 until count) {
            val db = bars[i * bars.size / count]
            val v = ((db - Prefs.vizFloor) / -Prefs.vizFloor).coerceIn(0.02f, 1f)
            val color = when (Prefs.vizColor) {
                1 -> if (v > .85f) Bad else if (v > .6f) Warn else Color(0xFF3DDC84)
                2 -> Color.hsv((260f + i * 100f / count) % 360f, .55f, 1f)
                else -> lk.accent
            }
            val x = i * w + w * .18f
            val bw = w * .64f
            val h = v * size.height
            when (Prefs.musicBars) {
                2 -> drawRoundRect(color, Offset(x, (size.height - h) / 2), Size(bw, h), CornerRadius(bw / 2))
                3 -> { var y = size.height - bw / 2; while (y > size.height - h) { drawCircle(color, bw / 2, Offset(x + bw / 2, y)); y -= bw * 1.35f } }
                4 -> { val px = x + bw / 2; val py = size.height - h; if (i == 0) wave.moveTo(px, py) else wave.lineTo(px, py) }
                else -> drawRoundRect(color, Offset(x, size.height - h), Size(bw, h), CornerRadius(2.dp.toPx()))
            }
        }
        if (Prefs.musicBars == 4) drawPath(wave, lk.accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}
