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
    private var kickHit = 0f; private var snareHit = 0f; private var hatHit = 0f
    /** Slowly follows how loud the music is; sets the brightness of the whole picture. */
    var glow = .6f
    /** Push from the last kick: rises in a few frames, then springs back. */
    var punch = 0f
    private var punchSpeed = 0f; private var sinceKick = 1f; private var softBeat = 0f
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
            level[i] += (target - level[i]) * min(1f, dt * if (target > level[i]) 13f else 5f)
        }
        // Hits are found separately in each range by how sharply it rises.
        fun rise(from: Int, to: Int): Float { var s = 0f; for (i in from until to) s += max(0f, raw[i] - previous[i]); return s / (to - from) }
        val rises = floatArrayOf(rise(0, 10), rise(14, 40), rise(42, 64))
        raw.copyInto(previous)
        val decay = dt * 2.5f
        kickHit = max(0f, kickHit - decay); snareHit = max(0f, snareHit - decay); hatHit = max(0f, hatHit - decay)
        if (live) {
            sinceKick += dt
            if (rises[0] > usual[0] * 1.4f + .008f && sinceKick > .17f) {
                sinceKick = 0f; kickHit = 1f
                punchSpeed += 34f * ((rises[0] - usual[0]) * 12f).coerceIn(.6f, 1f)
            }
            if (rises[1] > usual[1] * 1.6f + .010f) snareHit = 1f
            if (rises[2] > usual[2] * 1.6f + .008f) hatHit = 1f
        }
        fun glide(now: Float, to: Float) = now + (to - now) * min(1f, dt * if (to > now) 9f else 3f)
        softBeat = glide(softBeat, kickHit * .8f); snare = glide(snare, snareHit * .7f); hat = glide(hat, hatHit * .6f)
        // Small steps keep the spring stable even when a frame arrives late.
        repeat(4) {
            val step = min(dt, .05f) / 4f
            punchSpeed += (-260f * punch - 22f * punchSpeed) * step
            punch += punchSpeed * step
        }
        punch = punch.coerceIn(-.3f, 1.1f)
        beat = max(softBeat, punch.coerceAtMost(1f))
        for (k in 0 until 3) usual[k] += (rises[k] - usual[k]) * min(1f, dt * 2.5f)
        var low = 0f; var top = 0f
        for (i in 0 until 10) { low += level[i]; top = max(top, level[i]) }
        val heavy = (low / 10f * .5f + top * .5f).coerceIn(0f, 1f)
        bass += (heavy - bass) * min(1f, dt * if (heavy > bass) 8f else 3.5f)
        var sum = 0f; for (i in 0 until 64) sum += level[i]
        val loud = (bass * .65f + sum / 64f * .6f + beat * .25f).coerceIn(0f, 1f)
        glow += (loud - glow) * min(1f, dt * if (loud > glow) 6f else 2.5f)
        var m = 0f; for (i in 12 until 42) m += level[i]; mid = m / 30f
        var h = 0f; for (i in 42 until 64) h += level[i]; high = h / 22f
        travel += dt * (.28f + glow * .5f)     // unhurried; louder passages flow a little faster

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
    private var snare = 0f; private var hat = 0f; private var count = 0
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
        time = d.time; travel = d.travel; bass = d.bass; mid = d.mid; high = d.high; beat = d.beat; snare = d.snare; hat = d.hat; count = 0
        additive(true)
    }
    private fun additive(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 29) paint.blendMode = if (on) BlendMode.PLUS else null
        else paint.xfermode = if (on) PorterDuffXfermode(PorterDuff.Mode.ADD) else null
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
        val colour = if (h < 0f) 48 else (fr(h / 360f) * 48f).toInt().coerceIn(0, 47)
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
                val alpha = (strengths[strength] * (if (size == 3) faint else 1f) * .95f).coerceAtMost(1f)
                paint.color = colours[colour]; paint.alpha = (alpha * 255f).toInt()
                // Dots thinner than two pixels sparkle as they move.
                paint.strokeWidth = max(sizes[size] * scale, if (isLine) 1f else 2f)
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
        val base = colours[if (h < 0f) 48 else (fr(h / 360f) * 48f).toInt().coerceIn(0, 47)]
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
    glow(F(W) * 0.5f, midY, F(H) * 0.07f, F(H) * 0.07f, -1f, 0.6f + beat)
}

private fun Painter.spikeHalo() {
    var cx = F(W) * 0.5f
    var cy = F(H) * 0.66f
    var rx = F(W) * 0.27f * (1f + 0.10f * beat)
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
        // Many spikes overlap at the two ends of the ring, so each is drawn fainter there.
        val open = 0.45f + 0.55f * ab(sin(a))
        var h = level * level * sqrt(level) * F(H) * 0.46f * depth * (1f + 0.5f * beat) + 3f
        var x = cx + cos(a) * rx
        var y = cy + sin(a) * ry
        var tone = base_hue + 30f * level - 12f
       seg(x, y, x, y - h, tone, 0, depth * open)
       seg(x, y, x, y - h * 0.4f, tone, 1, depth * 0.7f * open)
       seg(x, y, x, y + h * 0.22f, tone, 0, 0.25f)
        pt(x, y - h, tone, 0, depth * open)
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
            var height = (arm * (0.045f + 0.11f * level * level) + fine * 0.012f * (1f + high)) * (1f - 0.3f * q) * (1f + 1.1f * beat * (1f - q))
            var x = cx + cos(a) * q * F(W) * 0.62f
            var y = cy + sin(a) * q * F(H) * 0.56f - height * F(H) * (0.6f + q)
            var depth = 0.55f + 0.45f * sin(a)
            var tone = 196f + 80f * arm * level + 70f * q
            var shine = cl(0.30f + arm * 0.5f + level * 0.4f) * (1f - 0.75f * mx(q - 0.6f, 0f) / 0.4f)
            pt(x, y, tone, pickInt(arm > 0.75f, 1f, 0f), shine * (0.45f + 0.55f * depth))
            if (arm > 0.9f && i % 5 == 0) { pt(x, y, tone, 3, 1f) }
            if (i % 3 == 0 && arm > 0.2f) { seg(x, y, x, y + height * F(H) * 0.8f, tone, 0, 0.3f) }
        }
    }
    glow(cx, cy, F(H) * 0.35f, F(H) * 0.22f, 200f, 0.25f + 0.7f * bass)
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
    glow(cx, cy, F(H) * 0.07f, F(H) * 0.05f, -1f, 0.8f)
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


/** One visualisation: either drawn point by point ([scene]) or computed per pixel ([shader]). */
class Viz internal constructor(val name: String, internal val scene: (Painter.() -> Unit)?, val shader: String?)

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
half4 light(float3 c) {
    float3 m = 1.0 - exp(-c * 1.8);
    float grey = dot(m, float3(0.299, 0.587, 0.114));
    m = clamp(mix(float3(grey), m, 1.22), 0.0, 1.0);
    return half4(m.r, m.g, m.b, 1.0);
}
"""

private const val KALEIDOSCOPE = HEAD + """
half4 main(float2 p) {
    float2 uv = centred(p) * (1.0 - 0.05 * bass - 0.04 * beat);
    float r0 = length(uv);
    float wedge = 6.28318 / 8.0;
    float a = abs(mod(atan(uv.y, uv.x) + travel * 0.06, wedge) - wedge * 0.5);
    float2 q = float2(cos(a), sin(a)) * r0;
    float3 col = float3(0.0);
    for (int i = 0; i < 4; i++) {
        float f = float(i);
        q = fract(q * 1.45 + float2(0.08 * sin(time * 0.21), 0.05 * cos(time * 0.17))) - float2(0.5, 0.5);
        float d = length(q) * exp(-r0 * 0.9);
        d = abs(sin(d * 9.0 + travel * 0.7 + f) / 9.0);
        col += neon(r0 * 0.9 + f * 0.23 + travel * 0.05) * pow(0.011 / (d + 0.0015), 1.25) * (0.55 + 0.7 * spec(f * 0.22 + r0 * 0.2));
    }
    col *= ease(1.25, 0.2, r0) * 0.5;
    return light(col);
}
"""

private const val LIQUID_MIRROR = HEAD + """
half4 main(float2 p) {
    float2 uv = centred(p);
    float2 q = float2(abs(uv.x), abs(uv.y)) * (2.6 - 0.25 * bass);
    float t = travel * 0.22;
    for (int i = 1; i < 6; i++) {
        float f = float(i);
        q = q + float2(0.55 / f * sin(f * q.y + t + 0.3 * f) + 0.06 * mid, 0.55 / f * cos(f * q.x + t * 0.8));
    }
    float v = sin(q.x * 2.0 + q.y * 1.3);
    float w = sin(q.y * 2.4 - q.x * 0.7 + t);
    float ridge = pow(1.0 - abs(v), 5.0);
    float3 col = mix(float3(0.01, 0.03, 0.16), float3(0.05, 0.35, 0.95), 0.5 + 0.5 * v);
    col += float3(0.25, 0.85, 1.0) * ridge * (0.45 + 0.9 * spec(abs(uv.x) * 0.5));
    col += float3(0.65, 0.15, 0.95) * pow(max(w, 0.0), 4.0) * 0.55;
    col *= ease(1.5, 0.15, length(uv));
    return light(col * 0.9);
}
"""

private const val ORBIT_STREAM = HEAD + """
half4 main(float2 p) {
    float2 uv = centred(p);
    float3 col = float3(0.015, 0.008, 0.04);
    float2 k = float2(uv.x + uv.y * 0.32, uv.y);
    float cell = floor(k.x * 24.0);
    float h = hash(float2(cell, 9.0));
    float stick = ease(0.16, 0.04, abs(fract(k.x * 24.0) - 0.5)) * step(0.62, h);
    float seg = step(0.42, fract(k.y * (4.0 + 5.0 * h) + h * 8.0 - travel * (0.25 + 0.3 * h)));
    col += float3(0.9, 0.28, 0.12) * stick * seg * (0.10 + 0.55 * spec(h)) * ease(0.04, 0.3, abs(uv.y));
    for (int i = 0; i < 9; i++) {
        float f = float(i);
        float x = fract(f / 9.0 - travel * 0.035) * 3.0 - 1.5;
        float level = spec(fract(f * 0.137));
        float rr = length(float2((uv.x - x) * 2.3, uv.y)) - (0.22 + 0.13 * level);
        col += float3(0.48, 0.30, 0.85) * (0.0022 / (abs(rr) + 0.006) + 0.22 * exp(-rr * rr * 900.0)) * (0.5 + level);
    }
    for (int j = 0; j < 3; j++) {
        float g = float(j);
        float gap = 0.062 + 0.012 * g;
        float u = uv.x / gap + travel * (0.45 + 0.15 * g) + g * 0.37;
        float id = floor(u);
        float x = (id + 0.5 - travel * (0.45 + 0.15 * g) - g * 0.37) * gap;
        float level = past(fract(abs(x) * 0.55 + g * 0.2), 31.0 - clamp(abs(x) * 24.0, 0.0, 30.0));
        float y = (g - 1.0) * 0.085 + 0.05 * sin(x * 4.0 + travel * 0.9 + g * 2.0) * (0.4 + level);
        float s = (0.007 + 0.019 * level * level) * (g == 1.0 ? 1.2 : 0.85);
        float d = length(uv - float2(x, y));
        float3 tint = mix(float3(1.0, 0.55, 0.75), float3(0.75, 0.7, 1.0), hash(float2(id, g)));
        col += tint * (ease(s, s * 0.7, d) * (0.45 + level) + s * s * 0.5 / (d * d + s * s) * (0.3 + level));
    }
    for (int c = 0; c < 10; c++) {
        float f = float(c);
        float h2 = hash(float2(f, 4.0));
        float t = fract(h2 * 7.0 + travel * (0.10 + 0.07 * h2));
        float2 dir = float2(0.90, -0.44);
        float2 start = float2(-0.9 + 1.7 * hash(float2(f, 8.0)), 0.55 - 0.3 * h2);
        float2 head = start + dir * t * 1.6;
        float2 d = uv - head;
        float along = d.x * dir.x + d.y * dir.y;
        float across = abs(d.x * dir.y - d.y * dir.x);
        float tail = clamp(1.0 + along / (0.10 + 0.22 * spec(h2)), 0.0, 1.0) * step(along, 0.0);
        col += float3(1.0, 0.65, 0.3) * tail * tail * (0.0014 / (across + 0.0016)) * 0.9;
    }
    col += float3(0.6, 0.5, 1.0) * exp(-uv.y * uv.y * 60.0) * (0.10 + 0.25 * bass);
    return light(col);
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
    Viz("Particle Waves", { particleWaves() }, null),
    Viz("Orbit Stream", null, ORBIT_STREAM),
    Viz("Liquid Mirror", null, LIQUID_MIRROR),
    Viz("Spike Halo", { spikeHalo() }, null),
    Viz("Sound Ripple", { soundRipple() }, null),
    Viz("Kaleidoscope", null, KALEIDOSCOPE),
    Viz("Emerald Star", null, EMERALD_STAR),
    Viz("Galaxy", { galaxy() }, null),
    Viz("Pulse Sphere", { pulseSphere() }, null))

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
    private val copy = Paint().apply { blendMode = BlendMode.PLUS; alpha = 105 }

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
    val quality = Prefs.visualQuality.coerceIn(0, 3)
    val best = floatArrayOf(.6f, .8f, 1f, 1f)[quality]
    val least = floatArrayOf(.45f, .6f, .7f, 1f)[quality]
    var detail by remember(viz.name, quality) { mutableFloatStateOf(best) }
    DisposableEffect(Unit) { Analyzer.turbo = true; onDispose { Analyzer.turbo = false } }
    LaunchedEffect(viz.name, quality) {
        var last = 0L; var average = .016f; var since = 0f
        while (true) withFrameNanos { now ->
            if (last != 0L) {
                val dt = ((now - last) / 1e9f).coerceAtMost(.05f)
                data.update(dt)
                average += (dt - average) * .08f; since += dt
                if (since > 1.2f && average > .0225f && detail > least) { detail = max(least, detail - .1f); since = 0f }
                else if (since > 5f && average < .0175f && detail < best) { detail = min(best, detail + .1f); since = 0f }
            }
            last = now; frame++
        }
    }
    val shader = remember(viz.name) { if (Build.VERSION.SDK_INT >= 33) viz.shader?.let { compileVisual(it) } else null }
    val fx = shader
    Canvas(modifier.semantics { contentDescription = "Visualisation ${viz.name}" }) {
        frame   // read so that every new frame redraws
        drawRect(Color.Black)
        val scene = viz.scene ?: VISUALS[0].scene
        val content: (android.graphics.Canvas, Int, Int) -> Unit = { c, w, h ->
            c.drawColor(android.graphics.Color.BLACK)
            val zoom = 1f + .06f * data.punch
            c.save(); c.scale(zoom, zoom, w / 2f, h / 2f)
            if (Build.VERSION.SDK_INT >= 33 && shader != null && paintShader(shader, data, bitmap, w.toFloat(), h.toFloat())) {
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { this.shader = fx })
            } else if (scene != null) {
                painter.begin(c, w, h, data); painter.scene(); painter.flush()
            }
            c.restore()
            // Quiet passages dim the picture, loud ones light it fully.
            c.drawColor(android.graphics.Color.argb((120 * (1f - data.glow)).toInt().coerceIn(0, 120), 0, 0, 0))
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            if (Build.VERSION.SDK_INT >= 29 && stage != null && native.isHardwareAccelerated)
                stage.draw(native, size.width.toInt(), size.height.toInt(), detail, bloom = shader == null && quality > 0, content = content)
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
            Painter().apply { begin(c, 640, 288, data); viz.scene.invoke(this); flush() }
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
