package dev.mox.eq.ui

import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.mox.eq.core.Prefs
import dev.mox.eq.core.Style
import dev.mox.eq.core.ThemeSpec
import dev.mox.eq.core.Themes
import java.io.File

/** Android's built-in condensed sans, as a display face that is clearly different from the regular sans. */
val CondensedFamily: FontFamily = FontFamily(
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Normal),
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Medium),
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold))
private val CleanFamily: FontFamily = FontFamily(
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("roboto"), FontWeight.Normal),
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("roboto"), FontWeight.Medium),
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("roboto"), FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("roboto"), FontWeight.Bold))
val Ok = Color(0xFF34C77B); val Warn = Color(0xFFF2A91E); val Bad = Color(0xFFF0475A)
fun Color.lighter(t: Float) = lerp(this, Color.White, t)
fun Color.darker(t: Float) = lerp(this, Color.Black, t)

/** Everything a control needs to draw itself, resolved from a ThemeSpec plus accessibility preferences. */
class Look(val spec: ThemeSpec, hc: Boolean, large: Boolean, textScale: Float, reduce: Boolean) {
    val style = spec.style
    val accent = Color(spec.accent); val bg = Color(spec.background); val text = Color(spec.text)
    val surfaceRaw = Color(spec.surface)
    /** Opaque surface colour (glass themes store a tint, so it is blended with the background here). */
    val panel = if (style == Style.GLASS) lerp(bg, surfaceRaw, if (spec.dark) .11f else .82f) else surfaceRaw
    val muted = text.copy(alpha = if (hc) .88f else .62f)
    val line = text.copy(alpha = if (hc) .55f else .16f)
    val onAccent = if (accent.luminance() > .45f) Color.Black else Color.White
    private val clean = spec.font == 0 && style != Style.SWISS && Prefs.textFace == 0
    val font: FontFamily = if (clean) CleanFamily else when (spec.font) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace
        3 -> FontFamily.Cursive
        4 -> CondensedFamily
        else -> FontFamily.SansSerif }
    val scale = spec.fontScale * textScale
    val radius: Dp = spec.radius.dp
    val motion = if (reduce) 0f else spec.motion
    val touch: Dp = if (large) 56.dp else 44.dp
    fun sp(n: Int): TextUnit = (n * scale).sp
    fun ms(n: Int): Int = (n * motion).toInt()
}

val LocalLook = staticCompositionLocalOf { Look(Themes.builtins[0], false, false, 1f, false) }

@Composable
fun MoxTheme(spec: ThemeSpec = Themes.active, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val effective = if (spec.builtin && Prefs.themeMode == -1) spec.withMode(systemDark) else spec
    val lk = remember(effective, Prefs.highContrast, Prefs.largeTargets, Prefs.textScale, Prefs.reduceMotion, Prefs.textFace) {
        Look(effective, Prefs.highContrast, Prefs.largeTargets, Prefs.textScale, Prefs.reduceMotion) }
    val scheme = if (effective.dark) darkColorScheme(primary = lk.accent, onPrimary = lk.onAccent, background = lk.bg, surface = lk.panel, onBackground = lk.text,
        onSurface = lk.text, onSurfaceVariant = lk.muted, outline = lk.line, surfaceContainerHigh = lk.panel.lighter(.06f), surfaceContainer = lk.panel)
    else lightColorScheme(primary = lk.accent, onPrimary = lk.onAccent, background = lk.bg, surface = lk.panel, onBackground = lk.text,
        onSurface = lk.text, onSurfaceVariant = lk.muted, outline = lk.line, surfaceContainerHigh = lk.panel.darker(.03f), surfaceContainer = lk.panel)
    CompositionLocalProvider(LocalLook provides lk) { MaterialTheme(colorScheme = scheme, content = content) }
}

/** Themed text. Sizes are in sp before the theme and accessibility scale. */
@Composable
fun T(text: String, modifier: Modifier = Modifier, size: Int = 14, color: Color = LocalLook.current.text, weight: FontWeight = FontWeight.Normal,
      mono: Boolean = false, caps: Boolean = false, maxLines: Int = Int.MAX_VALUE, align: TextAlign? = null) {
    val lk = LocalLook.current
    Text(if (caps) text.uppercase() else text, modifier, color = color, fontSize = lk.sp(size), fontWeight = weight,
        fontFamily = if (mono) FontFamily.Monospace else lk.font, letterSpacing = if (caps) .09.em else TextUnit.Unspecified,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align, lineHeight = lk.sp((size * 1.3f).toInt()))
}

/** The window background of each visual identity, plus the optional wallpaper. */
@Composable
fun Backdrop(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    Box(modifier.fillMaxSize().background(lk.bg)) {
        when (lk.style) {
            Style.SKEUO -> Canvas(Modifier.fillMaxSize()) {
                // Dark stitched-hide finish under a warm lamp, so the metal plates stand out.
                drawRect(Brush.verticalGradient(listOf(lk.bg.darker(.12f), lk.bg.darker(.45f))))
                drawRect(Brush.radialGradient(listOf(lk.accent.copy(alpha = .10f), Color.Transparent), Offset(size.width / 2, 0f), size.width))
                val grain = (if (lk.spec.dark) Color.White else Color.Black).copy(alpha = .035f)
                val step = 9.dp.toPx()
                var x = -size.height
                while (x < size.width) {
                    drawLine(grain, Offset(x, 0f), Offset(x + size.height, size.height), 1f)
                    drawLine(grain, Offset(x + size.height, 0f), Offset(x, size.height), 1f)
                    x += step
                }
                drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Black.copy(alpha = if (lk.spec.dark) .45f else .18f)), center, size.maxDimension * .72f))
            }
            Style.GRAPHITE -> Canvas(Modifier.fillMaxSize()) {
                drawRect(Brush.verticalGradient(listOf(lk.bg.lighter(.04f), lk.bg.darker(.35f))))
                val grid = lk.text.copy(alpha = .045f)
                val step = 26.dp.toPx()
                var x = 0f
                while (x < size.width) { drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = 0f
                while (y < size.height) { drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                drawRect(Brush.radialGradient(listOf(lk.accent.copy(alpha = .14f), Color.Transparent), Offset(size.width / 2, -size.width * .2f), size.width * .95f))
            }
            Style.GLASS -> {}   // drawn by GlassBackdrop below
            Style.MOX -> Canvas(Modifier.fillMaxSize()) {
                val k = if (lk.spec.dark) 1f else .55f
                drawRect(Brush.radialGradient(listOf(lk.accent.copy(alpha = .22f * k), Color.Transparent), Offset(size.width, 0f), size.width * 1.1f))
                drawRect(Brush.radialGradient(listOf(Color(0xFFFF5CC8).copy(alpha = .12f * k), Color.Transparent), Offset(0f, size.height * .62f), size.width))
                drawRect(Brush.radialGradient(listOf(Color(0xFF39D0FF).copy(alpha = .09f * k), Color.Transparent), Offset(size.width, size.height), size.width))
            }
            else -> Canvas(Modifier.fillMaxSize()) {
                // Swiss: the page's column grid, barely visible.
                for (i in 1..5) { val x = size.width * i / 6f; drawLine(lk.text.copy(alpha = .045f), Offset(x, 0f), Offset(x, size.height), 1f) }
                drawRect(lk.accent, Offset(0f, 0f), androidx.compose.ui.geometry.Size(5.dp.toPx(), size.height * .14f))
            }
        }
        // Glass surfaces need the picture behind them as a texture, wallpaper included.
        val glassy = lk.style == Style.GLASS || lk.spec.card == Style.GLASS
        if (glassy) GlassBackdrop(lk)
        val wp = if (glassy) "" else lk.spec.wallpaper
        if (wp.isNotEmpty()) {
            val bmp = remember(wp) { try {
                val f = File(Themes.wallpaperDir, wp).path
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f, o)
                var s = 1; while (o.outWidth / s > 1400 || o.outHeight / s > 2800) s *= 2
                BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            } catch (e: Throwable) { null } }
            if (bmp != null) {
                val m = if (Build.VERSION.SDK_INT >= 31 && lk.spec.blur > 0f) Modifier.fillMaxSize().blur((lk.spec.blur * 40f).dp) else Modifier.fillMaxSize()
                Image(bmp, null, m, contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(lk.bg.copy(alpha = if (lk.style == Style.GLASS) .35f else .6f)))
            }
        }
    }
}
