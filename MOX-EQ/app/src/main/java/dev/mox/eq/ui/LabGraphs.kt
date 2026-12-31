package dev.mox.eq.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import dev.mox.eq.core.AudioState
import dev.mox.eq.core.FilterType
import dev.mox.eq.core.Prefs
import dev.mox.eq.engine.Analyzer

/** Waveform of the newest samples: left in the accent colour, right in the text colour when the source is stereo. */
@Composable
fun ScopeView(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    val l = Analyzer.scopeL; val r = Analyzer.scopeR; val live = Analyzer.live; val stereo = Analyzer.stereo
    Canvas(modifier.semantics { contentDescription = if (live) "Oscilloscope" else "Oscilloscope, no signal" }) {
        val w = size.width; val h = size.height; val mid = h / 2
        for (g in 1..3) { val x = w * g / 4f; drawLine(lk.line, Offset(x, 0f), Offset(x, h), 1f) }
        for (a in floatArrayOf(-.5f, .5f)) drawLine(lk.line, Offset(0f, mid - a * mid), Offset(w, mid - a * mid), 1f)
        drawLine(lk.muted, Offset(0f, mid), Offset(w, mid), 1.dp.toPx())
        if (!live) return@Canvas
        fun trace(d: FloatArray) = Path().apply {
            for (i in d.indices) { val x = i * w / (d.size - 1); val y = mid - d[i].coerceIn(-1f, 1f) * mid * .96f; if (i == 0) moveTo(x, y) else lineTo(x, y) }
        }
        if (stereo) drawPath(trace(r), lk.text.copy(alpha = .55f), style = Stroke(1.2.dp.toPx()))
        drawPath(trace(l), lk.accent, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Goniometer: each sample pair is a dot at (side, mid). Mono content lies on the vertical axis. */
@Composable
fun VectorscopeView(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    val l = Analyzer.scopeL; val r = Analyzer.scopeR; val live = Analyzer.live
    Canvas(modifier.semantics { contentDescription = if (live) "Stereo vectorscope" else "Stereo vectorscope, no signal" }) {
        val c = Offset(size.width / 2, size.height / 2); val rad = minOf(size.width, size.height) / 2
        drawCircle(lk.line, rad, c, style = Stroke(1f)); drawCircle(lk.line, rad / 2, c, style = Stroke(1f))
        drawLine(lk.line, Offset(c.x, c.y - rad), Offset(c.x, c.y + rad), 1f); drawLine(lk.line, Offset(c.x - rad, c.y), Offset(c.x + rad, c.y), 1f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 7f)); val k = rad * .7071f
        drawLine(lk.line, Offset(c.x - k, c.y - k), Offset(c.x + k, c.y + k), 1f, pathEffect = dash)   // left-only axis
        drawLine(lk.line, Offset(c.x + k, c.y - k), Offset(c.x - k, c.y + k), 1f, pathEffect = dash)   // right-only axis
        if (!live) return@Canvas
        val col = (if (Analyzer.corr < -.2f) Bad else lk.accent).copy(alpha = .7f)
        val dot = 1.1.dp.toPx()
        for (i in l.indices) {
            val side = (l[i] - r[i]) * .7071f; val m = (l[i] + r[i]) * .7071f
            drawCircle(col, dot, Offset(c.x - side.coerceIn(-1f, 1f) * rad, c.y - m.coerceIn(-1f, 1f) * rad))
        }
    }
}

private fun heat(t: Float, accent: Color, peak: Color): Int {
    // Silence is transparent, so the card shows through; level runs through the accent towards [peak].
    val stops = listOf(accent.copy(alpha = 0f), accent.copy(alpha = .32f), accent.copy(alpha = .85f), lerp(accent, Color(0xFFFF5CC8), .55f), peak)
    val x = t.coerceIn(0f, 1f) * (stops.size - 1); val i = x.toInt().coerceAtMost(stops.size - 2)
    return lerp(stops[i], stops[i + 1], x - i).toArgb()
}

/** Scrolling time-frequency picture built from the analyser's real spectrum history; the newest column is on the right. */
@Composable
fun SpectrogramView(modifier: Modifier = Modifier) {
    val w = Analyzer.SG_W; val hgt = Analyzer.BARS
    val bmp = remember { Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888) }
    val img = remember { bmp.asImageBitmap() }
    val px = remember { IntArray(w * hgt) }
    val lk = LocalLook.current
    val lut = remember(lk.accent, lk.spec.dark) { IntArray(256) { heat(it / 255f, lk.accent, if (lk.spec.dark) Color.White else Color(0xFF2A0A3A)) } }
    val tick = Analyzer.sgTick; val floor = Prefs.vizFloor
    val corner = androidx.compose.foundation.shape.RoundedCornerShape(lk.radius.coerceAtMost(16.dp))
    Canvas(modifier.clip(corner).background(lk.text.copy(alpha = .05f)).border(1.dp, lk.line, corner).semantics { contentDescription = "Spectrogram" }) {
        @Suppress("UNUSED_EXPRESSION") tick
        val pos = Analyzer.sgPos; val data = Analyzer.sgram
        for (x in 0 until w) {
            val col = ((pos + x) % w) * hgt
            for (y in 0 until hgt) {
                val t = ((data[col + hgt - 1 - y] - floor) / -floor).coerceIn(0f, 1f)
                px[y * w + x] = lut[(t * 255f).toInt()]
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, hgt)
        drawImage(img, IntOffset.Zero, IntSize(w, hgt), IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
        for (f in floatArrayOf(100f, 1000f, 10000f)) {
            val y = size.height * (1f - (kotlin.math.ln(f / 20f) / kotlin.math.ln(1000f)))
            drawLine(lk.line, Offset(0f, y), Offset(size.width, y), 1f)
        }
    }
}

/**
 * The response graph with one draggable point per parametric filter. Geometry matches ResponseGraph exactly
 * (log frequency 20 Hz to 20 kHz, plus or minus 18 dB, 14 dp label strip at the bottom).
 */
@Composable
fun EqNodeGraph(modifier: Modifier = Modifier, selected: Int, onSelect: (Int) -> Unit) {
    val lk = LocalLook.current
    val tm = rememberTextMeasurer()
    val sel by rememberUpdatedState(onSelect)
    val lnSpan = kotlin.math.ln(1000f)
    Box(modifier) {
        ResponseGraph(Modifier.fillMaxSize(), spectrum = true)
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Parametric filter points. Drag to change frequency and gain." }
            .pointerInput(Unit) {
                val pad = 14.dp.toPx(); val reach = 30.dp.toPx()
                val gutter = GRAPH_GUTTER.toPx()
                val plotWidth = (size.width - 2f * gutter).coerceAtLeast(1f)
                fun bottom() = size.height - pad
                fun nodeX(f: Float) = gutter + kotlin.math.ln(f / 20f) / lnSpan * plotWidth
                fun nodeY(g: Float) = bottom() / 2 - g.coerceIn(-18f, 18f) / 18f * (bottom() / 2)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var best = -1; var bd = reach
                    AudioState.filters.forEachIndexed { i, f ->
                        val d = kotlin.math.hypot(down.position.x - nodeX(f.freq), down.position.y - nodeY(if (FilterType.hasGain(f.type)) f.gain else 0f))
                        if (d < bd) { bd = d; best = i }
                    }
                    // Same rule as the sliders: a finger that moves at once is scrolling the page.
                    val scrolled = best >= 0 && withTimeoutOrNull(dev.mox.eq.core.Prefs.holdMs.toLong()) {
                        var gone = false
                        while (!gone) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (c != null && !c.pressed) sel(best)
                            gone = c == null || !c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop
                        }
                        true
                    } != null
                    if (best >= 0 && !scrolled) {
                        sel(best); down.consume()
                        drag(down.id) { ch ->
                            ch.consume()
                            val f = AudioState.filters.getOrNull(best) ?: return@drag
                            val raw = 20f * kotlin.math.exp(((ch.position.x - gutter) / plotWidth).coerceIn(0f, 1f) * lnSpan)
                            val fr = (if (raw < 200f) Math.round(raw).toFloat() else Math.round(raw / 10f) * 10f).coerceIn(20f, 20000f)
                            val g = if (FilterType.hasGain(f.type)) (Math.round(((bottom() / 2 - ch.position.y) / (bottom() / 2) * 18f).coerceIn(-15f, 15f) * 2) / 2f) else f.gain
                            if (fr != f.freq || g != f.gain) AudioState.setFilter(best, f.copy(freq = fr, gain = g))
                        }
                    }
                }
            }) {
            val bottom = size.height - 14.dp.toPx()
            AudioState.filters.forEachIndexed { i, f ->
                val gutter = GRAPH_GUTTER.toPx()
                val x = gutter + kotlin.math.ln(f.freq / 20f) / lnSpan * (size.width - 2f * gutter).coerceAtLeast(1f)
                val y = bottom / 2 - (if (FilterType.hasGain(f.type)) f.gain else 0f).coerceIn(-18f, 18f) / 18f * (bottom / 2)
                val on = i == selected; val r = (if (on) 12 else 10).dp.toPx()
                val col = if (f.on) lk.accent else lk.muted
                if (on) drawCircle(col.copy(alpha = .22f), r * 1.7f, Offset(x, y))
                drawCircle(if (on) col else lk.panel, r, Offset(x, y))
                drawCircle(col, r, Offset(x, y), style = Stroke(1.6.dp.toPx()))
                val t = tm.measure("${i + 1}", TextStyle(color = if (on) lk.bg else col, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = lk.font))
                drawText(t, topLeft = Offset(x - t.size.width / 2f, y - t.size.height / 2f))
            }
        }
    }
}
