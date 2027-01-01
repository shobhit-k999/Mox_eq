package dev.mox.eq.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.Prefs
import dev.mox.eq.engine.Analyzer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The sound as the pictures see it. Levels follow an automatic gain, so quiet and loud music both move the
 * picture fully; bass drives size and speed and a sharp rise in it fires a beat.
 */
class VizData {
    val level = FloatArray(64)
    val wave = FloatArray(64)
    val history = Array(64) { FloatArray(64) }          // oldest first
    var bass = 0f; var mid = 0f; var high = 0f; var beat = 0f; var time = 0f; var travel = 0f
    var snare = 0f; var hat = 0f
    private var peak = .5f
    private val binPeak = FloatArray(64)
    private val previous = FloatArray(64)
    private val usual = floatArrayOf(.02f, .02f, .02f)        // typical rise per band: kick, snare, hat
    private var sinceRow = 0f
    /** Row 0 spectrum, row 1 waveform, rows 2..33 recent history. Read by the shaders. */
    val pixels = IntArray(64 * 34)

    fun update(dt: Float) {
        time += dt
        val live = Analyzer.live
        val source = Analyzer.instant
        var loudest = 0f
        val raw = FloatArray(64) { i ->
            val v = if (live) ((source[i * source.size / 64] + 90f) / 90f).coerceIn(0f, 1f)
                else .28f + .09f * sin(time * 1.4f + i * .23f) + .06f * sin(time * .8f - i * .61f)
            if (v > loudest) loudest = v
            v
        }
        peak = max(max(peak - dt * .10f, loudest), .42f)
        for (i in 0 until 64) {
            // Every band has its own gain, so quiet highs move as fully as loud bass.
            binPeak[i] = max(max(binPeak[i] - dt * .16f, raw[i]), peak - .34f)
            val target = ((raw[i] - (binPeak[i] - .30f)) / .30f).coerceIn(0f, 1f)
            level[i] = if (target > level[i]) level[i] + (target - level[i]) * .65f else level[i] + (target - level[i]) * min(1f, dt * 8f)
        }
        // Neighbouring bands are blended a little so shapes flow instead of jittering.
        var left = level[0]
        for (i in 0 until 64) {
            val here = level[i]
            level[i] = left * .2f + here * .6f + level[min(i + 1, 63)] * .2f
            left = here
        }
        // Hits are found separately in each range by how sharply it rises.
        fun rise(from: Int, to: Int): Float { var s = 0f; for (i in from until to) s += max(0f, raw[i] - previous[i]); return s / (to - from) }
        val rises = floatArrayOf(rise(0, 10), rise(14, 40), rise(42, 64))
        raw.copyInto(previous)
        val decay = dt * 7f
        beat = max(0f, beat - decay * .45f); snare = max(0f, snare - decay); hat = max(0f, hat - decay * 1.4f)
        if (live) {
            if (rises[0] > usual[0] * 1.7f + .012f) beat = 1f
            if (rises[1] > usual[1] * 1.6f + .010f) snare = 1f
            if (rises[2] > usual[2] * 1.6f + .008f) hat = 1f
        }
        for (k in 0 until 3) usual[k] += (rises[k] - usual[k]) * min(1f, dt * 2.5f)
        var low = 0f; var top = 0f
        for (i in 0 until 10) { low += level[i]; top = max(top, level[i]) }
        val heavy = (low / 10f * .5f + top * .5f).coerceIn(0f, 1f)
        bass = if (heavy > bass) bass + (heavy - bass) * .8f else bass + (heavy - bass) * min(1f, dt * 11f)
        var m = 0f; for (i in 12 until 42) m += level[i]; mid = m / 30f
        var h = 0f; for (i in 42 until 64) h += level[i]; high = h / 22f
        travel += dt * (.45f + bass * 1.6f + beat * 1.5f + snare * .8f)     // movement itself follows the hits

        val scope = if (live) Analyzer.scopeL else null
        for (i in 0 until 64) wave[i] = if (scope != null) (scope[i * scope.size / 64] * 1.8f).coerceIn(-1f, 1f) else .25f * sin(i * .3f + time * 4f)
        sinceRow += dt
        if (sinceRow > .04f) {
            sinceRow = 0f
            for (r in 0 until 63) history[r + 1].copyInto(history[r])
            level.copyInto(history[63])
        }
        pack()
    }

    /** A fixed, lively-looking moment of sound, used to draw the thumbnails. */
    fun sample() {
        for (i in 0 until 64) {
            val u = i / 63f
            level[i] = (0.95f * kotlin.math.exp(-u * 1.8f) + 0.2f * sin(u * 31f) * sin(u * 7f) + 0.14f).coerceIn(0f, 1f)
            wave[i] = 0.6f * sin(u * 19f) * sin(u * 3.14159f) + 0.15f * sin(u * 61f)
            for (r in 0 until 64) {
                val e = 0.62f + 0.38f * sin(r * 0.27f) * sin(r * 0.11f + 1f)
                history[r][i] = (level[i] * e + 0.16f * sin(u * 23f + r * 0.35f) + 0.05f * sin(u * 57f - r * 0.9f)).coerceIn(0f, 1f)
            }
        }
        time = 9.3f; travel = 14.2f; bass = .8f; mid = .55f; high = .4f; beat = .55f; snare = .3f; hat = .3f
        pack()
    }

    private fun pack() {
        for (i in 0 until 64) { pixels[i] = grey(level[i]); pixels[64 + i] = grey(.5f + .5f * wave[i]) }
        for (r in 0 until 32) for (i in 0 until 64) pixels[(r + 2) * 64 + i] = grey(history[32 + r][i])
    }
    private fun grey(v: Float): Int { val g = (v.coerceIn(0f, 1f) * 255f).toInt(); return (0xFF shl 24) or (g shl 16) or (g shl 8) or g }
}

/**
 * Draws tens of thousands of glowing points and lines at the screen's full resolution. They are gathered by
 * colour, size and brightness and sent to the GPU in a few hundred calls, adding up like light.
 */
internal class Painter {
    var W = 1; var H = 1; var time = 0f; var travel = 0f; var bass = 0f; var mid = 0f; var high = 0f; var beat = 0f
    private var snare = 0f; private var hat = 0f; 
    private var hueBase = -1f; private var hueRef = 0f; private var hueRange = 0f
    val PI = 3.1415927f; val TAU = 6.2831853f
    private lateinit var data: VizData
    private lateinit var canvas: android.graphics.Canvas
    private var scale = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private class Batch { var a = FloatArray(512); var n = 0 }
    private val points = arrayOfNulls<Batch>(49 * 16)
    private val lines = arrayOfNulls<Batch>(49 * 16)
    private val colours = IntArray(49) { if (it == 48) -1 else android.graphics.Color.HSVToColor(floatArrayOf(it * 7.5f, .86f, 1f)) }
    private val pointSizes = floatArrayOf(2.0f, 3.2f, 5.2f, 15f)
    private val lineSizes = floatArrayOf(1.2f, 2.0f, 3.4f, 9f)
    private val strengths = floatArrayOf(.25f, .45f, .7f, 1f)

    fun begin(target: android.graphics.Canvas, width: Int, height: Int, d: VizData) {
        canvas = target; W = width.coerceAtLeast(1); H = height.coerceAtLeast(1); data = d
        scale = max(H / 1080f, .55f)
        time = d.time; travel = d.travel; bass = d.bass; mid = d.mid; high = d.high; beat = d.beat; snare = d.snare; hat = d.hat
        additive(true)
    }
    private fun additive(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) paint.blendMode = if (on) BlendMode.PLUS else null
        else paint.xfermode = if (on) PorterDuffXfermode(PorterDuff.Mode.ADD) else null
    }

    /** Keeps a picture inside its own colour family; highlights become a pale tint of it, not plain white. */
    fun tune(viz: Viz) {
        hueBase = viz.hue; hueRef = viz.ref; hueRange = viz.range
        colours[48] = if (hueBase < 0f) -1 else android.graphics.Color.HSVToColor(floatArrayOf(hueBase, .28f, 1f))
    }
    private fun slot(h: Float): Int {
        if (h < 0f) return 48
        val tuned = if (hueBase < 0f) h else hueBase + hueRange * sin((h - hueRef) * PI / 180f)
        return (fr(tuned / 360f) * 48f).toInt().coerceIn(0, 47)
    }

    fun F(i: Int) = i.toFloat()
    fun fr(v: Float) = v - kotlin.math.floor(v)
    fun mn(a: Float, b: Float) = min(a, b)
    fun mx(a: Float, b: Float) = max(a, b)
    fun cl(v: Float) = v.coerceIn(0f, 1f)
    fun ab(v: Float) = abs(v)
    fun rnd(i: Int) = fr(sin(i * 12.9898f + 4.1414f) * 43758.547f)
    fun pickInt(c: Boolean, a: Float, b: Float) = (if (c) a else b).toInt()
    private fun read(a: FloatArray, x: Float): Float {
        val p = cl(x) * 63f; val i = p.toInt(); val j = min(i + 1, 63)
        return a[i] + (a[j] - a[i]) * (p - i)
    }
    fun sp(x: Float) = read(data.level, x)
    fun wv(x: Float) = read(data.wave, x)
    fun hs(x: Float, row: Float) = read(data.history[(cl(row) * 63f).toInt()], x)

    private fun key(h: Float, size: Int, a: Float): Int {
        val colour = slot(h)
        val strength = if (a < .35f) 0 else if (a < .57f) 1 else if (a < .85f) 2 else 3
        return (colour * 4 + size.coerceIn(0, 3)) * 4 + strength
    }
    fun pt(x: Float, y: Float, h: Float, size: Int, a: Float) {
        val k = key(h, size, a)
        val b = points[k] ?: Batch().also { points[k] = it }
        if (b.n + 2 > b.a.size) b.a = b.a.copyOf(b.a.size * 2)
        b.a[b.n++] = x; b.a[b.n++] = y
    }
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float, h: Float, width: Int, a: Float) {
        val k = key(h, width, a)
        val b = lines[k] ?: Batch().also { lines[k] = it }
        if (b.n + 4 > b.a.size) b.a = b.a.copyOf(b.a.size * 2)
        b.a[b.n++] = x1; b.a[b.n++] = y1; b.a[b.n++] = x2; b.a[b.n++] = y2
    }

    fun flush() {
        paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.shader = null
        fun send(list: Array<Batch?>, sizes: FloatArray, faint: Float, isLine: Boolean) {
            for (k in list.indices) {
                val b = list[k] ?: continue
                if (b.n == 0) continue
                val strength = k % 4; val size = k / 4 % 4; val colour = k / 16
                val alpha = (strengths[strength] * (if (size == 3) faint else 1f) * (1.2f + .55f * snare)).coerceAtMost(1f)
                paint.color = colours[colour]; paint.alpha = (alpha * 255f).toInt()
                paint.strokeWidth = sizes[size] * scale * (1f + .4f * snare)
                if (isLine) canvas.drawLines(b.a, 0, b.n, paint) else canvas.drawPoints(b.a, 0, b.n, paint)
                b.n = 0
            }
        }
        send(lines, lineSizes, .18f, true)
        send(points, pointSizes, .22f, false)
    }

    /** Covers what lies behind a ridge, so that near hills hide far ones. */
    fun hide(xs: FloatArray, ys: FloatArray, n: Int, bottom: Float, keep: Float) {
        flush()
        val path = android.graphics.Path()
        path.moveTo(xs[0], bottom)
        for (i in 0 until n) path.lineTo(xs[i], ys[i])
        path.lineTo(xs[n - 1], bottom); path.close()
        additive(false)
        paint.style = Paint.Style.FILL; paint.color = android.graphics.Color.BLACK; paint.alpha = ((1f - keep) * 255f).toInt()
        canvas.drawPath(path, paint)
        additive(true)
    }

    fun glow(cx: Float, cy: Float, rx: Float, ry: Float, h: Float, a: Float) {
        if (rx <= 1f || ry <= 1f) return
        val base = colours[slot(h)]
        fun tint(v: Float) = ((v.coerceIn(0f, 1f) * 255f).toInt() shl 24) or (base and 0x00FFFFFF)
        paint.style = Paint.Style.FILL; paint.color = android.graphics.Color.WHITE
        paint.shader = RadialGradient(cx, cy, rx, intArrayOf(tint(a), tint(a * .25f), tint(0f)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        canvas.save(); canvas.scale(1f, ry / rx, cx, cy)
        canvas.drawCircle(cx, cy, rx, paint)
        canvas.restore()
        paint.shader = null
    }
}

private fun Painter.particleWaves() {
    var midY = F(H) * 0.5f
    for (j in 0 until 46) {
        var v = F(j) / 45f
        var spread = 0.62f + 0.95f * v
        for (i in 0 until 190) {
            var u = F(i) / 189f
            var side = ab(u - 0.5f) * 2f
            var level = sp(side * 0.85f)
            var wave = 0.030f * sin(u * 15f + time * 2.1f + v * 9f) + 0.014f * sin(u * 37f - time * 3.0f + v * 19f)
                + level * level * (0.14f + 0.12f * bass) * sin(v * PI) * (0.55f + 0.45f * sin(u * 26f + travel * 2f + v * 7f))
            var x = F(W) * 0.5f + (u - 0.5f) * F(W) * spread
            var low = midY + F(H) * (0.06f + 0.46f * v * v) - wave * F(H) * (0.6f + v)
            var up = midY - F(H) * (0.06f + 0.46f * v * v) + wave * F(H) * (0.5f + v * 0.7f)
            var tone = 262f + 55f * sin(u * 4f + time * 0.3f) - 45f * v + 30f * level
            var size = (v * 2.4f).toInt()
            pt(x, low, tone, size, 0.35f + 0.65f * v)
            pt(x, up, tone - 40f, size, 0.20f + 0.45f * v)
            if (i % 9 == 0 && j % 5 == 0) { pt(x, low, tone, 3, 0.8f) }
        }
    }
    for (i in 0 until 300) {
        var u = F(i) / 299f
        var side = ab(u - 0.5f) * 2f
        var level = sp(side) * (1f - side * side * 0.6f)
        var h = level * level * F(H) * (0.30f + 0.06f * beat) * (0.55f + 0.45f * rnd(i)) + 2f
        var x = u * F(W)
       seg(x, midY, x, midY - h, 275f + 50f * side, 0, 0.9f)
       seg(x, midY, x, midY + h * 0.55f, 235f + 50f * side, 0, 0.45f)
        pt(x, midY - h, -1f, 1, 0.8f)
    }
    glow(F(W) * 0.5f, midY, F(W) * 0.55f, F(H) * 0.035f, 250f, 0.9f + bass)
    glow(F(W) * 0.5f, midY, F(H) * (0.20f + 0.20f * bass), F(H) * (0.20f + 0.20f * bass), 285f, 0.45f + 0.5f * beat)
}

private fun Painter.spikeHalo() {
    var cx = F(W) * 0.5f
    var cy = F(H) * 0.66f
    var rx = F(W) * 0.27f * (1f + 0.07f * beat)
    var ry = rx * 0.30f
    var base_hue = 76f + 40f * sin(time * 0.11f)
    for (ring in 0 until 46) {
        var q = 0.25f + F(ring) * 0.040f
        var count = 90 + ring * 7
        for (i in 0 until count) {
            var a = TAU * F(i) / F(count) + time * 0.05f + F(ring) * 0.07f
            var ripple = sin(q * 26f - travel * 3.2f + sin(a * 3f) * 1.3f)
            var near = 1f - ab(q - 1f)
            var lift = ripple * F(H) * 0.020f * (0.4f + bass) + mx(near, 0f) * sp(ab(sin(a * 0.5f))) * F(H) * 0.03f
            var x = cx + cos(a) * rx * q
            var y = cy + sin(a) * ry * q - lift
            var bright = 0.22f + 0.60f * mx(near, 0f) + 0.25f * mx(ripple, 0f)
            pt(x, y, base_hue + 70f * (q - 1f), pickInt(near > 0.8f, 1f, 0f), bright * cl(1.9f - q))
        }
    }
    for (i in 0 until 760) {
        var t = F(i) / 760f
        var a = TAU * t + time * 0.10f
        var k = ab(fr(t * 2f) * 2f - 1f)
        var level = sp(k * 0.9f) * (0.55f + 0.45f * rnd(i))
        var depth = 0.68f + 0.32f * sin(a)
        var h = level * level * sqrt(level) * F(H) * 0.46f * depth * (1f + 0.2f * beat) + 3f
        var x = cx + cos(a) * rx
        var y = cy + sin(a) * ry
        var tone = base_hue + 30f * level - 12f
       seg(x, y, x, y - h, tone, 0, depth)
       seg(x, y, x, y - h * 0.4f, tone, 1, depth * 0.7f)
       seg(x, y, x, y + h * 0.22f, tone, 0, 0.25f)
        pt(x, y - h, -1f, 0, depth)
        if (i % 4 == 0) { pt(x, y - h, tone, 3, depth); pt(x, y - h - F(H) * 0.03f * rnd(i + 7) - level * F(H) * 0.05f, tone, 0, depth * 0.7f) }
       seg(x, y, cx + cos(a + TAU / 760f) * rx, cy + sin(a + TAU / 760f) * ry, tone, 2, depth)
    }
    glow(cx, cy, rx * 1.4f, ry * 2.2f, base_hue, 0.16f + 0.3f * bass)
}

private fun Painter.soundRipple() {
    var cx = F(W) * 0.5f
    var cy = F(H) * 0.54f
    for (ring in 1 until 82) {
        var q = F(ring) / 81f
        var count = 70 + ring * 5
        var level = sp(q * 0.9f)
        for (i in 0 until count) {
            var a = TAU * F(i) / F(count)
            var arm = sin(a * 3f + q * 24f - travel * 2.4f)
            var fine = sin(a * 11f - q * 40f + time * 1.6f)
            var height = (arm * (0.045f + 0.11f * level * level) + fine * 0.012f * (1f + high)) * (1f - 0.3f * q) * (1f + 0.6f * beat * (1f - q))
            var x = cx + cos(a) * q * F(W) * 0.62f
            var y = cy + sin(a) * q * F(H) * 0.56f - height * F(H) * (0.6f + q)
            var depth = 0.55f + 0.45f * sin(a)
            var tone = 196f + 80f * arm * level + 70f * q
            var shine = cl(0.30f + arm * 0.5f + level * 0.4f)
            pt(x, y, tone, pickInt(arm > 0.75f, 1f, 0f), shine * (0.45f + 0.55f * depth))
            if (arm > 0.9f && i % 5 == 0) { pt(x, y, tone, 3, 1f) }
            if (i % 3 == 0 && arm > 0.2f) { seg(x, y, x, y + height * F(H) * 0.8f, tone, 0, 0.3f) }
        }
    }
    glow(cx, cy, F(H) * 0.35f, F(H) * 0.22f, 200f, 0.25f + 0.7f * bass)
}

private fun Painter.lightRain() {
    for (c in 0 until 190) {
        var u = F(c) / 189f
        var level = sp(ab(u - 0.5f) * 1.7f)
        var centre = F(H) * 0.52f + sin(u * 11f + time * 1.1f) * F(H) * 0.09f + wv(u) * F(H) * 0.10f
        var reach = F(H) * (0.05f + level * level * 0.40f * (1f + 0.3f * beat))
        var x = u * F(W) + (rnd(c) - 0.5f) * 4f
        var speed = 0.25f + rnd(c + 31) * 0.55f + level * 0.5f
        for (d in 0 until 46) {
            var y = fr(rnd(c * 53 + d) + travel * speed * 0.16f) * F(H)
            var away = ab(y - centre) / (reach + 1f)
            var shine = cl(1.25f - away)
            var tone = 165f + 90f * level + 40f * u
            if (shine > 0.02f) {
                pt(x, y, tone, 1, 0.3f + shine)
               seg(x, y, x, y - F(H) * (0.015f + 0.05f * shine * speed), tone, 0, shine)
                if (shine > 0.75f && d % 3 == 0) { pt(x, y, tone, 3, 1f); pt(x, y, -1f, 0, 1f) }
            } else {
                pt(x, y, 190f, 0, 0.2f)
            }
        }
       seg(x, centre - reach, x, centre + reach, 175f + 80f * level, 0, 0.30f)
        pt(x, centre - reach, -1f, 1, 0.9f)
    }
    glow(F(W) * 0.5f, F(H) * 0.52f, F(W) * 0.5f, F(H) * 0.25f, 190f, 0.10f + 0.25f * bass)
}

private fun Painter.prismStrands() {
    for (layer in 0 until 3) {
        for (i in 0 until 430) {
            var u = F(i) / 429f
            var side = ab(u - 0.5f) * 2f
            var level = sp(fr(u * 0.9f + F(layer) * 0.17f) * 0.85f)
            var env = 0.25f + 0.75f * sin(u * PI)
            var centre = F(H) * 0.5f + (sin(u * 8f + time * (1.0f + 0.3f * F(layer)) + F(layer) * 2f) * 0.10f + sin(u * 21f - travel + F(layer)) * 0.04f + wv(u) * 0.09f) * F(H) * env
            var half_h = (level * level * 0.27f * (1f + 0.3f * beat) + 0.012f) * F(H) * env * (0.55f + 0.45f * rnd(i + layer * 500))
            var x = u * F(W) + F(layer) * 2f
            var tone = u * 310f + time * 14f + F(layer) * 28f
            var lean = sin(u * 30f + time) * F(H) * 0.035f
           seg(x - lean, centre - half_h, x + lean, centre + half_h, tone, 0, 0.55f - 0.12f * F(layer))
            pt(x - lean, centre - half_h, tone, 1, 0.9f)
            pt(x + lean, centre + half_h, tone, 1, 0.7f)
            if (i % 6 == 0) { pt(x - lean, centre - half_h, tone, 3, 1f); pt(x, centre - half_h - F(H) * 0.06f * rnd(i * 3 + layer), tone, 0, 0.6f) }
        }
    }
    glow(F(W) * 0.5f, F(H) * 0.5f, F(W) * 0.55f, F(H) * 0.14f, fr(time * 0.03f) * 360f, 0.12f + 0.3f * bass)
}

private fun Painter.wireWaves() {
    val prevx = FloatArray(121)
    val prevy = FloatArray(121)
    for (layer in 0 until 18) {
        var q = F(layer) / 17f
        for (i in 0..120) {
            var u = F(i) / 120f
            var env = sin(u * PI)
            var level = sp(ab(u - 0.5f) * 1.5f + q * 0.1f)
            var spike = sin(u * 47f + F(layer) * 0.9f + time * 2.4f) * sin(u * 13f - travel * 1.3f + F(layer) * 0.5f)
            var y = F(H) * 0.5f + (q - 0.5f) * F(H) * 0.10f - spike * (level * level * 0.36f * (1f + 0.3f * beat) + 0.015f) * F(H) * env * cos((q - 0.5f) * 2.2f)
            var x = u * F(W) + (q - 0.5f) * F(W) * 0.05f
            var tone = 120f + u * 220f + q * 50f + time * 8f
            if (i % 4 == 0 && layer % 6 == 0) { pt(x, y, tone, 3, 1f) }
            if (i > 0) { seg(prevx[i - 1], prevy[i - 1], x, y, tone, 1, 0.55f) }
            if (layer > 0 && i % 2 == 0) { seg(prevx[i], prevy[i], x, y, tone, 0, 0.6f) }
            if (i > 0 && layer > 0 && i % 3 == 0) { seg(prevx[i - 1], prevy[i - 1], x, y, tone + 40f, 0, 0.25f) }
            if (ab(spike) * level > 0.55f) { pt(x, y, tone, 3, 1f); pt(x, y, -1f, 0, 1f) }
            prevx[i] = x
            prevy[i] = y
        }
    }
}

private fun Painter.hyperTunnel() {
    var cx = F(W) * 0.5f + sin(time * 0.6f) * F(W) * 0.05f
    var cy = F(H) * 0.5f + cos(time * 0.45f) * F(H) * 0.06f
    for (ring in 0 until 64) {
        var z = fr(F(ring) / 64f - travel * 0.055f)
        var dist = 0.06f + z * 1.5f
        var level = sp(fr(F(ring) * 0.0625f) * 0.9f)
        var near = cl(1.15f - z)
        var twist = travel * 0.12f + z * 2.6f
        for (i in 0 until 150) {
            var a = TAU * F(i) / 150f + twist
            var bump = 1f + level * level * 0.55f * ab(sin(a * 4f - twist * 3f)) + 0.07f * sin(a * 9f + z * 20f)
            var rad = F(H) * 0.155f * bump / dist * (1f + 0.10f * beat)
            var x = cx + cos(a) * rad
            var y = cy + sin(a) * rad
            var tone = 190f + 130f * sin(z * 5f + time * 0.4f) + 40f * level
            pt(x, y, tone, pickInt(z < 0.25f, 1f, 0f), near * (0.35f + level))
            if (i % 10 == 0) {
                var far = F(H) * 0.155f * bump / (dist + 0.09f + 0.12f * bass)
               seg(x, y, cx + cos(a) * far, cy + sin(a) * far, tone, 0, near)
                pt(x, y, tone, 3, near)
            }
        }
    }
    glow(cx, cy, F(H) * (0.22f + 0.15f * bass), F(H) * (0.22f + 0.15f * bass), 265f, 0.35f + 0.8f * beat)
}

private fun Painter.galaxy() {
    var cx = F(W) * 0.5f
    var cy = F(H) * 0.5f
    for (i in 0 until 9000) {
        var t = rnd(i)
        var radius = t * t * 0.75f + t * 0.25f
        var level = sp(radius * 0.9f)
        var scatter = (rnd(i + 9001) - 0.5f)
        var a = F(i % 4) * TAU / 4f + radius * 7.5f - travel * (0.10f + 0.22f * (1f - radius)) + scatter * scatter * scatter * 3.0f + scatter * 0.12f
        var r = radius * F(H) * 0.92f * (1f + 0.10f * beat * (1f - radius))
        var lift = (rnd(i + 77) - 0.5f) * F(H) * 0.07f * (1f - radius) + sin(radius * 30f - travel * 3f) * level * level * F(H) * 0.055f
        var x = cx + cos(a) * r * 1.30f
        var y = cy + sin(a) * r * 0.55f - lift + cos(a) * r * 0.14f
        var tone = 210f + 130f * radius + 40f * sin(F(i % 4) * 1.7f) - 30f * level
        var shine = cl(0.25f + level * 0.8f + 0.3f * (1f - radius))
        pt(x, y, tone, pickInt(rnd(i + 5) > 0.80f, 2f, 1f), shine + 0.25f)
        if (i % 90 == 0) { pt(x, y, tone, 3, 1f); pt(x, y, -1f, 1, shine) }
    }
    for (i in 0 until 260) { pt(rnd(i + 3) * F(W), rnd(i + 911) * F(H), -1f, 0, 0.2f + 0.5f * high * rnd(i)) }
    glow(cx, cy, F(H) * (0.30f + 0.12f * bass), F(H) * 0.15f, 35f, 0.55f + 0.6f * beat)
}

private fun Painter.pulseSphere() {
    var cx = F(W) * 0.5f
    var cy = F(H) * 0.5f
    var radius = F(H) * 0.31f * (1f + 0.12f * beat + 0.06f * bass)
    var spin = travel * 0.22f
    var cs = cos(spin)
    var sn = sin(spin)
    for (lat in 1 until 56) {
        var v = F(lat) / 56f
        var phi = v * PI
        var level = sp(ab(v - 0.5f) * 1.8f)
        var count = (12f + 150f * sin(phi)).toInt()
        var lastx = 0f
        var lasty = 0f
        for (i in 0..count) {
            var theta = TAU * F(i) / F(count)
            var bump = 1f + level * level * 0.55f * mx(sin(theta * 6f + time * 2f) * sin(phi * 9f - time * 1.4f), 0f) + 0.04f * sin(theta * 13f + phi * 17f + time * 3f)
            var px = sin(phi) * cos(theta) * bump
            var py = cos(phi) * bump
            var pz = sin(phi) * sin(theta) * bump
            var rx = px * cs - pz * sn
            var rz = px * sn + pz * cs
            var ty = py * 0.92f - rz * 0.39f
            var tz = py * 0.39f + rz * 0.92f
            var persp = 1f / (1f - 0.22f * tz)
            var x = cx + rx * radius * persp
            var y = cy + ty * radius * persp
            var front = cl(0.55f + tz * 0.6f)
            var tone = 185f + 140f * (bump - 1f) * 2f + 70f * v + time * 6f
            pt(x, y, tone, pickInt(bump > 1.14f, 1f, 0f), 0.20f + 0.8f * front)
            if (i > 0 && lat % 4 == 0) { seg(lastx, lasty, x, y, tone, 0, 0.15f + 0.55f * front) }
            if (bump > 1.25f && i % 3 == 0) {
                pt(x, y, tone, 3, front)
               seg(x, y, cx + rx * radius * persp * 1.22f, cy + ty * radius * persp * 1.22f, tone, 0, front * 0.7f)
            }
            lastx = x
            lasty = y
        }
    }
    for (i in 0 until 420) {
        var a = TAU * rnd(i) + time * 0.12f
        var d = radius * (1.35f + fr(rnd(i + 40) + travel * 0.05f) * 1.3f)
        pt(cx + cos(a) * d * 1.25f, cy + sin(a) * d * 0.75f, 200f + 130f * rnd(i + 2), 0, 0.25f + 0.7f * high * rnd(i + 3))
    }
    glow(cx, cy, radius * 1.7f, radius * 1.7f, 230f, 0.12f + 0.35f * bass)
}


private fun Painter.solarBloom() {
    val cx = F(W) * 0.5f
    val cy = F(H) * 0.5f
    for (ring in 0 until 7) {
        val petals = 4 + ring % 3 * 2
        val turn = time * (if (ring % 2 == 0) 0.12f else -0.09f)
        val base = F(H) * (0.07f + 0.052f * F(ring)) * (1f + 0.09f * beat)
        var lastx = 0f
        var lasty = 0f
        for (i in 0..420) {
            val a = TAU * F(i) / 420f
            val level = sp(ab(fr(F(i) / 420f * F(petals)) * 2f - 1f) * 0.8f + F(ring) * 0.02f)
            val r = base + level * level * F(H) * 0.10f + sin(a * F(petals * 3) - travel * 2f) * F(H) * 0.006f
            val x = cx + cos(a + turn) * r
            val y = cy + sin(a + turn) * r
            val tone = F(ring) * 25f + level * 60f
            if (i > 0) seg(lastx, lasty, x, y, tone, if (ring < 2) 2 else 1, 0.45f + level * 0.55f)
            if (i % 15 == 0 && level > 0.55f) { pt(x, y, tone, 3, level); pt(x, y, -1f, 1, level) }
            lastx = x
            lasty = y
        }
    }
    glow(cx, cy, F(H) * (0.20f + 0.08f * bass), F(H) * (0.20f + 0.08f * bass), 20f, 0.25f + 0.4f * beat)
}

private fun Painter.auroraVeil() {
    for (band in 0 until 4) {
        var lastx = 0f
        var lasty = 0f
        for (i in 0..220) {
            val u = F(i) / 220f
            val level = sp(fr(u * 0.8f + F(band) * 0.13f))
            val y = F(H) * (0.34f + 0.12f * F(band)) + sin(u * 7f + travel * 0.9f + F(band) * 1.8f) * F(H) * 0.07f +
                sin(u * 17f - time * 1.3f + F(band)) * F(H) * 0.025f
            val x = u * F(W)
            val tall = F(H) * (0.04f + level * level * 0.30f * (1f + 0.35f * beat))
            val tone = F(band) * 30f + u * 60f
            seg(x, y, x, y - tall, tone, 1, 0.35f + level * 0.5f)
            seg(x, y - tall, x, y - tall * 1.7f, tone + 30f, 0, 0.25f)
            if (i > 0) seg(lastx, lasty, x, y, tone, 2, 0.9f)
            if (i % 11 == 0 && level > 0.5f) pt(x, y - tall, tone, 3, level)
            lastx = x
            lasty = y
        }
    }
    glow(F(W) * 0.5f, F(H) * 0.55f, F(W) * 0.55f, F(H) * 0.28f, 40f, 0.10f + 0.25f * bass)
}

/** One visualisation: either drawn point by point ([scene]) or computed per pixel ([shader]). */
class Viz internal constructor(val name: String, internal val scene: (Painter.() -> Unit)?, val shader: String?,
    internal val hue: Float = -1f, internal val ref: Float = 0f, internal val range: Float = 0f)

private const val HEAD = """
uniform shader data;
uniform float2 size;
uniform float time;
uniform float travel;
uniform float bass;
uniform float mid;
uniform float high;
uniform float beat;
uniform float snare;
uniform float hat;
float spec(float x) { return data.eval(float2(clamp(x, 0.0, 1.0) * 63.0 + 0.5, 0.5)).r; }
float wave(float x) { return data.eval(float2(clamp(x, 0.0, 1.0) * 63.0 + 0.5, 1.5)).r * 2.0 - 1.0; }
float past(float x, float row) { return data.eval(float2(clamp(x, 0.0, 1.0) * 63.0 + 0.5, 2.5 + clamp(row, 0.0, 31.0))).r; }
float ease(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
float3 neon(float t) { return 0.5 + 0.5 * cos(6.28318 * (float3(t) + float3(0.0, 0.33, 0.67))); }
float hash(float2 q) { return fract(sin(dot(q, float2(12.9898, 78.233))) * 43758.5453); }
float2 centred(float2 p) { return (p - size * 0.5) / min(size.x, size.y); }
half4 light(float3 c) { float3 m = 1.0 - exp(-c * (1.5 + 0.9 * snare + 0.4 * hat)); return half4(m.r, m.g, m.b, 1.0); }
"""

private const val KALEIDOSCOPE = HEAD + """
half4 main(float2 p) {
    float2 uv = centred(p);
    float px = 1.5 / min(size.x, size.y);
    float r = length(uv) * (1.0 - 0.08 * bass - 0.07 * beat);
    float wedge = 6.28318 / 10.0;
    float a = abs(mod(atan(uv.y, uv.x) + time * 0.09, wedge) - wedge * 0.5);
    float2 q = float2(cos(a), sin(a)) * r;
    float3 violet = float3(0.55, 0.15, 1.0);
    float3 cyan = float3(0.05, 0.85, 1.0);
    float3 col = float3(0.0);
    for (int i = 0; i < 6; i++) {
        float f = float(i);
        float level = spec(f / 7.0);
        float c = 0.10 + 0.13 * f;
        float2 d = q - float2(c, 0.028 * sin(travel * 1.1 + f * 1.7));
        float gem = abs(abs(d.x) * 0.9 + abs(d.y) * 1.6 - 0.045 - 0.055 * level);
        col += mix(cyan, violet, f / 5.0) * (px * 1.6 / (gem + px)) * (0.35 + level);
        float arc = abs(r - c - 0.065 - 0.018 * cos(a * 30.0) * (0.4 + level));
        col += mix(violet, cyan, f / 5.0) * (px * 0.7 / (arc + px)) * (0.20 + 0.7 * level);
    }
    col += cyan * (0.004 / (abs(r - 0.05 - 0.03 * bass) + 0.004));
    col *= ease(1.2, 0.25, r);
    col = max(col - 0.08, 0.0);
    return light(col * col * 1.1 + col * 0.18);
}
"""

private const val EMERALD_STAR = HEAD + """
half4 main(float2 p) {
    float2 uv = centred(p);
    float px = 1.5 / min(size.x, size.y);
    float r = length(uv) * (1.0 - 0.10 * bass - 0.06 * beat);
    float wedge = 6.28318 / 8.0;
    float a = abs(mod(atan(uv.y, uv.x) + time * 0.07, wedge) - wedge * 0.5);
    float2 q = float2(cos(a), sin(a)) * r;
    float3 green = float3(0.12, 1.0, 0.25);
    float3 lime = float3(0.75, 1.0, 0.1);
    float3 orange = float3(1.0, 0.55, 0.08);
    float3 col = float3(0.0);
    for (int i = 0; i < 4; i++) {
        float f = float(i);
        float c = 0.17 + 0.17 * f + 0.02 * sin(travel * 0.8 + f);
        float level = spec(f / 5.0);
        float2 d = q - float2(c, 0.0);
        float len = 0.085 + 0.05 * level;
        float fat = 0.040 + 0.022 * level;
        float leaf = length(float2(d.x / len, d.y / (fat * (1.0 - 0.55 * clamp(d.x / len, -1.0, 1.0))))) - 1.0;
        col += mix(green, lime, f / 4.0) * (0.040 / (abs(leaf) + 0.045)) * (0.35 + level);
        float eye = length((d + float2(len * 0.25, 0.0)) * float2(1.0, 1.7)) - fat * 0.45;
        col += float3(0.0, 0.8, 1.0) * (0.0022 / (abs(eye) + 0.0025)) * (0.3 + level);
        float veins = abs(fract(leaf * 3.0 - travel * 0.5) - 0.5);
        col += green * step(leaf, 0.0) * ease(0.12, 0.0, veins) * 0.35;
    }
    for (int i = 0; i < 9; i++) {
        float f = float(i);
        float level = spec(f / 10.0);
        float ripple = sin(atan(uv.y, uv.x) * 8.0 + f * 0.8 + time * 0.3) * (0.014 + 0.02 * level);
        float d = abs(r - 0.10 - f * 0.085 - ripple - 0.012 * sin(a * 40.0 + travel));
        float3 tone = mix(orange, green, ease(1.0, 3.0, f));
        col += tone * (px * 0.6 / (d + px)) * (0.10 + 0.55 * level);
    }
    float core = abs(r - 0.075 - 0.028 * abs(cos(a * 24.0)) - 0.03 * bass);
    col += orange * (0.0035 / (core + 0.003));
    float spokes = abs(sin(a * 90.0));
    col += lime * ease(0.10, 0.0, spokes) * ease(0.12, 0.3, r) * ease(0.95, 0.4, r) * 0.07 * (1.0 + 4.0 * high);
    col *= ease(1.25, 0.30, r);
    col = max(col - 0.11, 0.0);
    return light(col * col * 1.25 + col * 0.12);
}
"""

val VISUALS = listOf(
    Viz("Particle Waves", { particleWaves() }, null, 278f, 262f, 38f),
    Viz("Spike Halo", { spikeHalo() }, null, 105f, 96f, 38f),
    Viz("Sound Ripple", { soundRipple() }, null, 200f, 220f, 32f),
    Viz("Kaleidoscope", null, KALEIDOSCOPE),
    Viz("Emerald Star", null, EMERALD_STAR),
    Viz("Light Rain", { lightRain() }, null, 170f, 190f, 30f),
    Viz("Prism Strands", { prismStrands() }, null, 315f, 0f, 55f),
    Viz("Wire Waves", { wireWaves() }, null, 185f, 220f, 45f),
    Viz("Hyper Tunnel", { hyperTunnel() }, null, 255f, 230f, 40f),
    Viz("Galaxy", { galaxy() }, null, 225f, 270f, 45f),
    Viz("Pulse Sphere", { pulseSphere() }, null, 195f, 220f, 40f),
    Viz("Solar Bloom", { solarBloom() }, null, 32f, 60f, 28f),
    Viz("Aurora Veil", { auroraVeil() }, null, 155f, 75f, 45f))

fun currentVisual(): Viz = VISUALS.firstOrNull { it.name == Prefs.visualName } ?: VISUALS[0]
fun visualFavorites(): List<String> = Prefs.visualFavs.split("|").filter { it.isNotEmpty() }
fun toggleFavorite(name: String) {
    val f = visualFavorites()
    Prefs.visualFavs = (if (name in f) f - name else f + name).joinToString("|")
}

@RequiresApi(33)
private fun compileVisual(source: String): RuntimeShader? = try { RuntimeShader(source) } catch (e: Exception) {
    AppLog.add(2, "Visual shader did not compile: ${e.message}", "UI"); null
}

@RequiresApi(33)
private fun paintShader(shader: RuntimeShader, data: VizData, bitmap: Bitmap, width: Float, height: Float): Boolean = try {
    bitmap.setPixels(data.pixels, 0, 64, 0, 0, 64, 34)
    val input = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    input.filterMode = BitmapShader.FILTER_MODE_LINEAR
    shader.setInputBuffer("data", input)
    shader.setFloatUniform("size", width, height)
    shader.setFloatUniform("time", data.time); shader.setFloatUniform("travel", data.travel)
    shader.setFloatUniform("bass", data.bass); shader.setFloatUniform("mid", data.mid)
    shader.setFloatUniform("high", data.high); shader.setFloatUniform("beat", data.beat)
    shader.setFloatUniform("snare", data.snare); shader.setFloatUniform("hat", data.hat)
    true
} catch (e: Exception) { AppLog.add(2, "Visual could not be drawn: ${e.message}", "UI"); false }

/**
 * Draws a frame into a GPU display list once, shows it, then shows a quarter-size blurred copy added on top.
 * The bloom costs very little because the GPU replays the same list; nothing is computed twice.
 */
@RequiresApi(29)
private class Stage {
    private val scene = RenderNode("visual")
    private val halo = RenderNode("bloom")
    private val copy = Paint().apply { blendMode = BlendMode.PLUS }

    fun draw(target: android.graphics.Canvas, width: Int, height: Int, detail: Float, bloom: Boolean, content: (android.graphics.Canvas, Int, Int) -> Unit) {
        val w = (width * detail).toInt().coerceAtLeast(2); val h = (height * detail).toInt().coerceAtLeast(2)
        scene.setPosition(0, 0, w, h)
        scene.setUseCompositingLayer(detail < .999f, null)
        val c = scene.beginRecording(w, h)
        try { content(c, w, h) } finally { scene.endRecording() }
        target.save(); target.scale(width / w.toFloat(), height / h.toFloat()); target.drawRenderNode(scene); target.restore()
        if (bloom && Build.VERSION.SDK_INT >= 31) {
            val bw = (w / 4).coerceAtLeast(2); val bh = (h / 4).coerceAtLeast(2)
            halo.setPosition(0, 0, bw, bh)
            val g = halo.beginRecording(bw, bh)
            try { g.scale(bw / w.toFloat(), bh / h.toFloat()); g.drawRenderNode(scene) } finally { halo.endRecording() }
            halo.setRenderEffect(RenderEffect.createBlurEffect(8f, 8f, Shader.TileMode.DECAL))
            halo.setUseCompositingLayer(true, copy)
            target.save(); target.scale(width / bw.toFloat(), height / bh.toFloat())
            target.drawRenderNode(halo)
            target.restore()
        }
    }
}

/** Draws the chosen visualisation, one update per display frame while it is on screen. */
@Composable
fun VisualStage(modifier: Modifier = Modifier) {
    val viz = currentVisual()
    val data = remember { VizData() }
    val painter = remember { Painter() }
    val bitmap = remember { Bitmap.createBitmap(64, 34, Bitmap.Config.ARGB_8888) }
    val stage = remember { if (Build.VERSION.SDK_INT >= 29) Stage() else null }
    var frame by remember { mutableIntStateOf(0) }
    // Full resolution while the phone keeps up; it steps down a little only when frames start arriving late.
    var detail by remember(viz.name) { mutableFloatStateOf(1f) }
    DisposableEffect(Unit) { Analyzer.turbo = true; onDispose { Analyzer.turbo = false } }
    LaunchedEffect(viz.name) {
        var last = 0L; var average = .016f; var since = 0f
        while (true) withFrameNanos { now ->
            if (last != 0L) {
                val dt = ((now - last) / 1e9f).coerceAtMost(.05f)
                data.update(dt)
                average += (dt - average) * .08f; since += dt
                if (since > 1.2f && average > .0225f && detail > .62f) { detail -= .13f; since = 0f }
                else if (since > 5f && average < .0175f && detail < .99f) { detail += .13f; since = 0f }
            }
            last = now; frame++
        }
    }
    val shader = remember(viz.name) { if (Build.VERSION.SDK_INT >= 33) viz.shader?.let { compileVisual(it) } else null }
    val fx = shader
    Canvas(modifier.semantics { contentDescription = "Visualisation ${viz.name}" }) {
        frame   // read so that every new frame redraws
        drawRect(Color.Black)
        val used = if (viz.scene != null) viz else VISUALS[0]
        val scene = used.scene
        val content: (android.graphics.Canvas, Int, Int) -> Unit = { c, w, h ->
            c.drawColor(android.graphics.Color.BLACK)
            if (Build.VERSION.SDK_INT >= 33 && shader != null && paintShader(shader, data, bitmap, w.toFloat(), h.toFloat())) {
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { this.shader = fx })
            } else if (scene != null) {
                val zoom = 1f + .05f * data.beat + .015f * data.bass
                c.save(); c.scale(zoom, zoom, w / 2f, h / 2f)
                painter.begin(c, w, h, data); painter.tune(used); painter.scene(); painter.flush()
                c.restore()
            }
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (Build.VERSION.SDK_INT >= 29 && stage != null && native.isHardwareAccelerated)
                stage.draw(native, size.width.toInt(), size.height.toInt(), detail, bloom = shader == null, content = content)
            else content(native, size.width.toInt(), size.height.toInt())
        }
    }
}

/** A still picture of a visualisation for the picker, drawn by the visualisation itself. */
@Composable
fun VisualThumb(viz: Viz, modifier: Modifier = Modifier) {
    val data = remember { VizData().also { it.sample() } }
    if (viz.scene != null) {
        val picture = remember(viz.name) {
            val bmp = Bitmap.createBitmap(640, 288, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(android.graphics.Color.BLACK)
            Painter().apply { begin(c, 640, 288, data); tune(viz); viz.scene.invoke(this); flush() }
            bmp.asImageBitmap()
        }
        Image(picture, viz.name, modifier, contentScale = ContentScale.Crop)
    } else {
        val bitmap = remember { Bitmap.createBitmap(64, 34, Bitmap.Config.ARGB_8888) }
        val shader = remember(viz.name) { if (Build.VERSION.SDK_INT >= 33) viz.shader?.let { compileVisual(it) } else null }
        Canvas(modifier) {
            drawRect(Color(0xFF06120A))
            if (Build.VERSION.SDK_INT >= 33 && shader != null && paintShader(shader, data, bitmap, size.width, size.height)) drawRect(ShaderBrush(shader))
        }
    }
}
