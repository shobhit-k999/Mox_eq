package dev.mox.eq.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.Prefs
import dev.mox.eq.core.Themes
import java.io.File

/** The picture behind the app, which every glass surface bends. Null when the theme has no glass. */
object GlassScene {
    var shader by mutableStateOf<BitmapShader?>(null)
    var soft: BitmapShader? = null
}

/*
 * One pane of liquid glass, per pixel. The rounded rectangle is a signed distance field. Its outer band follows
 * a convex squircle height profile; the slope of that profile gives the surface normal. A view ray is refracted
 * there by Snell's law (slightly differently for red, green and blue), so the background shifts by
 * height * tan(deviation). Reflection follows Schlick's Fresnel term, two lights give Blinn-Phong glints, and a
 * hairline rim catches the light. Frost mixes in a pre-blurred copy of the scene, which stays smooth.
 */
private const val GLASS = """
uniform shader scene;
uniform shader blurred;
uniform float2 size;
uniform float2 origin;
uniform float radius;
uniform float bevel;
uniform float thickness;
uniform float frost;
uniform float spread;
uniform float glow;
uniform float4 tint;

float sdf(float2 p) {
    float2 q = abs(p - size * 0.5) - size * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}
float shift(float slope, float height, float ior) {
    float t1 = atan(slope);
    float t2 = asin(sin(t1) / ior);
    return height * tan(t1 - t2);
}
half4 look(float2 c) {
    return mix(scene.eval(c), blurred.eval(c), frost);
}
half4 main(float2 p) {
    float d = sdf(p);
    float alpha = clamp(0.5 - d, 0.0, 1.0);
    if (alpha <= 0.0) return half4(0.0);
    float depth = max(-d, 0.0);
    float t = clamp(depth / bevel, 0.02, 1.0);
    float u = 1.0 - t;
    float core = max(1.0 - u * u * u * u, 0.001);
    float height = sqrt(sqrt(core)) * thickness;
    float slope = min(u * u * u / pow(core, 0.75) * thickness / bevel, 6.0);
    float2 g = float2(sdf(p + float2(1.0, 0.0)) - sdf(p - float2(1.0, 0.0)),
                      sdf(p + float2(0.0, 1.0)) - sdf(p - float2(0.0, 1.0)));
    g = g / max(length(g), 0.0001);
    float2 c = origin + p;
    float3 col;
    col.r = look(c - g * shift(slope, height, 1.50 - spread)).r;
    col.g = look(c - g * shift(slope, height, 1.50)).g;
    col.b = look(c - g * shift(slope, height, 1.50 + spread)).b;
    float grey = dot(col, float3(0.299, 0.587, 0.114));
    col = mix(float3(grey), col, 1.3);
    col = mix(col, tint.rgb, tint.a);

    float3 n = normalize(float3(g * slope, 1.0));
    float cosine = n.z;
    float fresnel = 0.04 + 0.96 * pow(1.0 - cosine, 5.0);
    float3 mirrored = blurred.eval(c + g * thickness * 1.6).rgb * 1.35 + 0.12;
    col = mix(col, mirrored, clamp(fresnel * 1.4 * glow, 0.0, 0.85));

    float3 h1 = normalize(float3(-0.50, -0.70, 0.50) + float3(0.0, 0.0, 1.0));
    float3 h2 = normalize(float3(0.50, 0.70, 0.45) + float3(0.0, 0.0, 1.0));
    float glint = pow(max(dot(n, h1), 0.0), 40.0) * 0.55 + pow(max(dot(n, h2), 0.0), 40.0) * 0.28;
    col += glint * glow * (1.0 - t);

    float rim = 1.0 - smoothstep(0.0, 1.8, depth);
    float lit = dot(g, float2(-0.6, -0.8));
    col += rim * (0.12 + 0.75 * lit * lit) * glow;
    col *= 1.0 - 0.10 * max(g.y, 0.0) * u * u;
    col = clamp(col, 0.0, 1.0);
    return half4(col * alpha, alpha);
}
"""

@RequiresApi(33)
private fun compile(source: String): RuntimeShader? = try { RuntimeShader(source) } catch (e: Exception) {
    AppLog.add(2, "Glass shader did not compile: ${e.message}", "UI"); null
}

/** Draws the refracting pane behind a surface; older Android versions get a plain frosted fill and rim. */
fun Modifier.liquidGlass(radius: Dp, bevel: Dp, dark: Boolean): Modifier = composed {
    val scene = GlassScene.shader
    val glass = remember { if (Build.VERSION.SDK_INT >= 33) compile(GLASS) else null }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(radius)
    if (Build.VERSION.SDK_INT >= 33 && glass != null && scene != null) {
        onGloballyPositioned { origin = it.positionInRoot() }.drawBehind {
            drawIntoCanvas { canvas ->
                if (canvas.nativeCanvas.isHardwareAccelerated) pane(glass, scene, origin, radius.toPx(), bevel.toPx(), dark)
                else drawRoundRect(Color.White.copy(alpha = if (dark) .10f else .65f), cornerRadius = CornerRadius(radius.toPx()))
            }
        }
    } else background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .14f else .74f), Color.White.copy(alpha = if (dark) .06f else .55f))), shape)
        .border(0.8.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .4f else .95f), Color.White.copy(alpha = if (dark) .05f else .35f), Color.White.copy(alpha = if (dark) .18f else .7f))), shape)
}

@RequiresApi(33)
private fun DrawScope.pane(s: RuntimeShader, scene: BitmapShader, origin: Offset, radius: Float, bevel: Float, dark: Boolean) {
    val corner = minOf(radius, size.minDimension / 2)
    val edge = minOf(bevel, size.minDimension / 2).coerceAtLeast(1f)
    s.setInputShader("scene", scene)
    s.setInputShader("blurred", GlassScene.soft ?: scene)
    s.setFloatUniform("size", size.width, size.height)
    s.setFloatUniform("origin", origin.x, origin.y)
    s.setFloatUniform("radius", corner)
    s.setFloatUniform("bevel", edge)
    s.setFloatUniform("thickness", edge * 2.4f * Prefs.glassBend + 1f)
    s.setFloatUniform("frost", Prefs.glassFrost.coerceIn(0f, 1f))
    s.setFloatUniform("spread", .09f * Prefs.glassColour)
    s.setFloatUniform("glow", Prefs.glassGlow)
    val t = if (dark) 0f else 1f
    s.setFloatUniform("tint", t, t, t, if (dark) .26f else .48f)
    drawRect(ShaderBrush(s))
}

/**
 * The selected-tab marker of the glass navigation bar: a soft capsule drawn behind the icon and label.
 * [lead] runs a little ahead of [trail], so it stretches while moving and settles without bouncing.
 */
fun Modifier.liquidMarker(lead: () -> Float, trail: () -> Float, count: Int, color: Color, vertical: Boolean = false): Modifier = drawBehind {
    val cell = (if (vertical) size.height else size.width) / count
    val x1 = (lead() + .5f) * cell; val x2 = (trail() + .5f) * cell
    val halfW = if (vertical) size.width * .48f else cell * .43f
    val halfH = if (vertical) cell * .46f else size.height * .47f
    val at = if (vertical) Offset(size.width / 2 - halfW, minOf(x1, x2) - halfH) else Offset(minOf(x1, x2) - halfW, size.height / 2 - halfH)
    val extent = if (vertical) Size(halfW * 2, kotlin.math.abs(x1 - x2) + halfH * 2) else Size(kotlin.math.abs(x1 - x2) + halfW * 2, halfH * 2)
    val round = CornerRadius(minOf(halfH, halfW) * if (vertical) .7f else 1f)
    drawRoundRect(color.copy(alpha = .16f), at, extent, round)
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .14f), Color.White.copy(alpha = .02f)), at.y, at.y + extent.height), at, extent, round)
    drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .45f), Color.White.copy(alpha = .06f)), at.y, at.y + extent.height), at, extent, round,
        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
}

/** Builds the scene at window size: the wallpaper, or the theme's own soft colour fields and orbs. */
private fun paintScene(w: Int, h: Int, lk: Look): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    canvas.drawColor(lk.bg.toArgb())
    val name = lk.spec.wallpaper
    if (name.isNotEmpty()) {
        try {
            val f = File(Themes.wallpaperDir, name).path
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f, o)
            var sample = 1; while (o.outWidth / sample > 1600 || o.outHeight / sample > 3200) sample *= 2
            val picture = BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = sample })
            if (picture != null) {
                // Centre crop. Blur is made by shrinking and smoothly enlarging, which works on every Android version.
                val scale = maxOf(w / picture.width.toFloat(), h / picture.height.toFloat())
                val cw = (w / scale).toInt().coerceIn(1, picture.width); val ch = (h / scale).toInt().coerceIn(1, picture.height)
                var part = Bitmap.createBitmap(picture, (picture.width - cw) / 2, (picture.height - ch) / 2, cw, ch)
                val shrink = 1f + lk.spec.blur * 14f
                if (shrink > 1.2f) part = Bitmap.createScaledBitmap(part, (w / shrink).toInt().coerceAtLeast(1), (h / shrink).toInt().coerceAtLeast(1), true)
                canvas.drawBitmap(part, null as Rect?, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
                canvas.drawColor(lk.bg.copy(alpha = .22f).toArgb())
                return bmp
            }
        } catch (e: Throwable) { AppLog.add(1, "Wallpaper could not be read: ${e.message}", "UI") }
    }
    val k = if (lk.spec.dark) 1f else .65f
    fun field(color: Color, alpha: Float, x: Float, y: Float, r: Float) {
        paint.shader = RadialGradient(w * x, h * y, w * r, color.copy(alpha = alpha * k).toArgb(), color.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
        canvas.drawCircle(w * x, h * y, w * r, paint)
    }
    fun orb(color: Color, other: Color, x: Float, y: Float, r: Float) {
        paint.shader = android.graphics.LinearGradient(w * (x - r), h * y - w * r, w * (x + r), h * y + w * r, color.copy(alpha = .85f * k).toArgb(), other.copy(alpha = .35f * k).toArgb(), Shader.TileMode.CLAMP)
        canvas.drawCircle(w * x, h * y, w * r, paint)
    }
    val violet = Color(0xFFBF5AF2); val cyan = Color(0xFF64D2FF); val pink = Color(0xFFFF375F); val amber = Color(0xFFFF9F0A)
    field(lk.accent, .55f, .05f, .08f, 1.1f); field(violet, .42f, 1.05f, .42f, 1.0f); field(cyan, .32f, .15f, .92f, 1.1f)
    // Shapes with real edges: without them there is nothing for the glass to visibly bend.
    orb(cyan, lk.accent, .86f, .13f, .17f); orb(violet, pink, .10f, .40f, .22f); orb(amber, pink, .90f, .66f, .15f); orb(lk.accent, violet, .30f, .84f, .24f)
    paint.shader = null
    return bmp
}

@Composable
fun GlassBackdrop(lk: Look) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val h = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val bmp = remember(w, h, lk.spec) { paintScene(w, h, lk) }
        val shader = remember(bmp) { BitmapShader(bmp, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR) }
        // The frosted copy: shrunk step by step and enlarged again, which blurs smoothly without ghost images.
        val soft = remember(bmp) {
            var small = bmp
            repeat(4) { small = Bitmap.createScaledBitmap(small, (small.width / 2).coerceAtLeast(1), (small.height / 2).coerceAtLeast(1), true) }
            repeat(2) { small = Bitmap.createScaledBitmap(small, small.width * 2, small.height * 2, true) }
            BitmapShader(small, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).also {
                it.setLocalMatrix(android.graphics.Matrix().apply { setScale(w / small.width.toFloat(), h / small.height.toFloat()) })
                if (Build.VERSION.SDK_INT >= 33) { it.filterMode = BitmapShader.FILTER_MODE_LINEAR; shader.filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
        }
        GlassScene.soft = soft
        DisposableEffect(shader) { GlassScene.shader = shader; onDispose { if (GlassScene.shader === shader) GlassScene.shader = null } }
        Image(remember(bmp) { bmp.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    }
}

/** Light glass for small things: a faint fill and a hairline that catches light from above. No refraction. */
fun Modifier.lightGlass(shape: androidx.compose.ui.graphics.Shape, dark: Boolean): Modifier =
    background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .11f else .62f), Color.White.copy(alpha = if (dark) .06f else .42f))), shape)
        .border(0.7.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .26f else .9f), Color.White.copy(alpha = if (dark) .05f else .35f))), shape)

/** A small surface (tile, banner, tag): light glass in the glass theme, a plain tinted fill elsewhere. */
fun Modifier.tile(tint: Color, radius: Dp): Modifier = composed {
    val lk = LocalLook.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(radius)
    if (lk.spec.card == dev.mox.eq.core.Style.GLASS) lightGlass(shape, lk.spec.dark).background(tint, shape)
    else background(tint, shape)
}
