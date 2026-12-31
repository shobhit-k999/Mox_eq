package dev.mox.eq.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import dev.mox.eq.core.IconVariant
import dev.mox.eq.core.Prefs
import kotlin.math.floor
import kotlin.math.sin

object Splash { var show by mutableStateOf(true) }

/** The launcher icon drawn at any size: used for the picker previews. Same geometry as the icon resources. */
@Composable
fun AppIconArt(v: IconVariant, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 108f
        drawRoundRect(Color(v.bg), cornerRadius = CornerRadius(size.minDimension * .26f))
        val xs = floatArrayOf(33f, 48f, 63f); val hs = floatArrayOf(24f, 44f, 34f); val dots = intArrayOf(2, 4, 3)
        for (j in 0..2) {
            if (v.round) for (k in 0 until dots[j]) drawCircle(Color(v.fg), 5.5f * u, Offset((xs[j] + 6f) * u, (70.5f - 12f * k) * u))
            else drawRoundRect(Color(v.fg), Offset(xs[j] * u, (76f - hs[j]) * u), Size(12f * u, hs[j] * u), CornerRadius(6f * u))
        }
    }
}

private fun rnd(k: Int): Float { val s = sin(k * 12.9898f + 78.233f) * 43758.547f; return s - floor(s) }
private fun back(x: Float): Float { val y = x - 1f; return 1f + 2.70158f * y * y * y + 1.70158f * y * y }

/** Bubbles rise, pop, and the icon bars grow out of bubbles. Tap to skip. Uses the active theme's colours. */
@Composable
fun StartSplash(onDone: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val own = remember { CustomSplash.file(ctx).takeIf { it.exists() }?.let { CustomSplash.decode(it) } }
    if (own != null) { OwnSplash(own, onDone); return }
    val lk = LocalLook.current
    val total = if (Prefs.reduceMotion) 700f else 2400f
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val t0 = withFrameNanos { it }
        do { val n = withFrameNanos { it }; t = ((n - t0) / 1_000_000f / total).coerceAtMost(1f) } while (t < 1f)
        onDone()
    }
    val fade = if (t > .84f) 1f - (t - .84f) / .16f else 1f
    val word = ((t - .55f) / .2f).coerceIn(0f, 1f)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade }.background(lk.bg).tap(onDone), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(300.dp)) {
                val u = size.minDimension / 108f
                val accent = lk.accent
                for (i in 0 until 16) {
                    val sd = rnd(i); val sd2 = rnd(i + 40)
                    val p = (t * 2.4f - sd * .8f).coerceIn(0f, 1f)
                    if (p <= 0f || p >= 1f) continue
                    val x = (20f + 68f * sd2) * u + sin(p * 6f + i) * 3f * u
                    val y = (112f - p * 112f * (.6f + .4f * sd)) * u
                    val r = (1.8f + 3.2f * sd) * u
                    if (p < .85f) {
                        drawCircle(accent.copy(alpha = .35f * (1f - p * .5f)), r, Offset(x, y))
                        drawCircle(Color.White.copy(alpha = .25f), r * .25f, Offset(x - r * .3f, y - r * .3f))
                    } else drawCircle(accent.copy(alpha = ((1f - p) * 6f).coerceIn(0f, 1f)), r * (1f + (p - .85f) * 8f), Offset(x, y), style = Stroke(1.2f * u))
                }
                val cx = floatArrayOf(39f, 54f, 69f); val hs = floatArrayOf(24f, 44f, 34f)
                val R = 6f * u
                for (j in 0..2) {
                    val d = .12f + .1f * j
                    val a = ((t - d) / .22f).coerceIn(0f, 1f)
                    val g = ((t - d - .16f) / .34f).coerceIn(0f, 1f)
                    if (a <= 0f) continue
                    val x = cx[j] * u + sin(t * 18f + j) * (1f - g) * 1.6f * u
                    val h = lerp(2f * R, hs[j] * u, back(g))
                    val top = 76f * u - h + (1f - back(a)) * 22f * u
                    drawRoundRect(Brush.verticalGradient(listOf(accent.copy(alpha = a), accent.copy(alpha = .55f * a)), top, top + h), Offset(x - R, top), Size(2f * R, h), CornerRadius(R))
                    drawCircle(Color.White.copy(alpha = .38f * a), R * .26f, Offset(x - R * .38f, top + R * .7f))
                }
            }
            Box(Modifier.graphicsLayer { alpha = word }) { T("MOX-EQ", size = 24, color = lk.text) }
        }
    }
}

/** A picture, GIF or animated WebP chosen by the user, shown instead of the built-in start animation. */
object CustomSplash {
    fun file(ctx: android.content.Context) = java.io.File(ctx.filesDir, "splash_custom")
    fun decode(f: java.io.File): android.graphics.drawable.Drawable? = try {
        android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(f)) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 1080) d.setTargetSize(info.size.width * 1080 / big, info.size.height * 1080 / big)
        }
    } catch (e: Throwable) { null }

    /** Copies the chosen file into the app. False if it is over 15 MB or Android cannot decode it. */
    fun import(ctx: android.content.Context, uri: android.net.Uri): Boolean {
        val tmp = java.io.File(ctx.cacheDir, "splash_import")
        return try {
            var total = 0L
            ctx.contentResolver.openInputStream(uri)!!.use { src -> tmp.outputStream().use { out ->
                val buf = ByteArray(16384)
                while (true) { val n = src.read(buf); if (n < 0) break; total += n; check(total <= 15_000_000); out.write(buf, 0, n) } } }
            (decode(tmp) != null).also { ok -> if (ok) tmp.copyTo(file(ctx), overwrite = true) }
        } catch (e: Throwable) { false } finally { tmp.delete() }
    }
}

@Composable
private fun OwnSplash(d: android.graphics.drawable.Drawable, onDone: () -> Unit) {
    LaunchedEffect(Unit) {
        (d as? android.graphics.drawable.AnimatedImageDrawable)?.start()
        kotlinx.coroutines.delay(if (Prefs.reduceMotion) 700L else if (d is android.graphics.drawable.AnimatedImageDrawable) 3000L else 1800L)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(LocalLook.current.bg).tap(onDone), contentAlignment = Alignment.Center) {
        androidx.compose.ui.viewinterop.AndroidView({ c -> android.widget.ImageView(c).apply { setImageDrawable(d); adjustViewBounds = true } }, Modifier.fillMaxSize(.7f))
    }
}
