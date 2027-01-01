package dev.mox.eq.features

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.mox.eq.R
import dev.mox.eq.core.*
import dev.mox.eq.ui.*
import kotlinx.coroutines.delay

/** The graph and the visualisations over the whole screen, in real landscape. */
object Full {
    var shown by mutableStateOf(false)
    /** True once this layer hides the app completely, so the app need not be drawn. */
    var covering by mutableStateOf(false)
    var page = 0
    /** Where on screen the graph that opened this was, so the pane can grow out of it. */
    var from: androidx.compose.ui.geometry.Rect? = null
    /** True while the picker is open; swipes then belong to it and not to the pages. */
    var picking by mutableStateOf(false)
    fun open(origin: androidx.compose.ui.geometry.Rect?, startPage: Int = 0) { from = origin; page = startPage; shown = true }
}

private fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** Landscape, no system bars, drawing into the camera cut-out; everything is put back on leaving. */
@Composable
private fun Cinema() {
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val activity = context.activity()
        val window = activity?.window
        view.keepScreenOn = true
        if (activity != null && window != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        onDispose {
            view.keepScreenOn = false
            if (activity != null && window != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT }
            }
        }
    }
}

/** A faded box that still wears its theme: square with a red edge, brushed metal, rack key, glass pill or neon rim. */
private fun Modifier.fadedBox(lk: Look): Modifier {
    val shape = RoundedCornerShape(when (lk.spec.button) { Style.SWISS -> 0.dp; Style.GRAPHITE -> 4.dp; Style.SKEUO -> 10.dp; else -> 22.dp })
    return when (lk.spec.button) {
        Style.SWISS -> background(Color.Black.copy(alpha = .42f), shape).drawBehind { drawRect(lk.accent, Offset.Zero, Size(3.dp.toPx(), size.height)) }
            .border(1.dp, Color.White.copy(alpha = .22f), shape)
        Style.SKEUO -> background(Brush.verticalGradient(listOf(Color(0x88707580), Color(0x88202329))), shape)
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .4f), Color.Black.copy(alpha = .5f))), shape)
        Style.GRAPHITE -> background(Color(0x8C0E1013), shape).drawBehind { drawRect(lk.accent.copy(alpha = .8f), Offset(size.width * .2f, size.height - 2.dp.toPx()), Size(size.width * .6f, 2.dp.toPx())) }
            .border(1.dp, Color.White.copy(alpha = .14f), shape)
        Style.GLASS -> background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .18f), Color.White.copy(alpha = .08f))), shape)
            .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .45f), Color.White.copy(alpha = .08f))), shape)
        else -> background(Color.Black.copy(alpha = .4f), shape).border(1.dp, Brush.linearGradient(listOf(lk.accent.copy(alpha = .8f), Color(0x88FF5CC8))), shape)
    }
}

private const val ICON_GRID = 0
private const val ICON_CLOSE = 1
private const val ICON_DICE = 2

@Composable
private fun Glyph(kind: Int, color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val u = size.width / 20f; val w = 2f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
        when (kind) {
            ICON_GRID -> for (x in floatArrayOf(3f, 11.5f)) for (y in floatArrayOf(3f, 11.5f))
                drawRoundRect(color, Offset(x * u, y * u), Size(5.5f * u, 5.5f * u), CornerRadius(1.5f * u))
            ICON_CLOSE -> { line(5f, 5f, 15f, 15f); line(15f, 5f, 5f, 15f) }
            else -> {   // a die
                drawRoundRect(color, Offset(3f * u, 3f * u), Size(14f * u, 14f * u), CornerRadius(3.5f * u), style = Stroke(1.8f * u))
                for ((x, y) in listOf(7f to 7f, 13f to 13f, 10f to 10f)) drawCircle(color, 1.4f * u, Offset(x * u, y * u))
            }
        }
    }
}

@Composable
private fun FadedKey(label: String, kind: Int, text: String? = null, onClick: () -> Unit) {
    val lk = LocalLook.current
    Row(Modifier.fadedBox(lk).heightIn(min = 42.dp).semantics { contentDescription = label }.tap(onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(kind, Color.White)
        if (text != null) T(text, size = 13, color = Color.White, weight = FontWeight.Medium, maxLines = 1)
    }
}

/** Battery level bottom left and the MOX mark bottom right, both faint: there when looked for. */
@Composable
private fun Watermarks(modifier: Modifier) {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (i != null) {
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
                charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
            delay(20_000)
        }
    }
    Box(modifier.fillMaxWidth().height(58.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .62f))))) {
        Row(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 0.dp).softShadow().padding(horizontal = 14.dp, vertical = 10.dp).graphicsLayer { alpha = .72f }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Canvas(Modifier.size(24.dp, 12.dp).semantics { contentDescription = "Battery $level percent" }) {
                val body = size.width - 3.dp.toPx()
                drawRoundRect(Color.White, size = Size(body, size.height), cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(1.2.dp.toPx()))
                drawRect(Color.White, Offset(body + 1.dp.toPx(), size.height * .3f), Size(2.dp.toPx(), size.height * .4f))
                val fill = if (charging) Color(0xFF4ADE80) else if (level in 0..15) Color(0xFFFF5252) else Color.White
                drawRoundRect(fill, Offset(2.dp.toPx(), 2.dp.toPx()), Size((body - 4.dp.toPx()) * (level.coerceIn(0, 100) / 100f), size.height - 4.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            }
            T(if (level < 0) "" else "$level%", size = 12, color = Color.White)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp).softShadow().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Image(painterResource(R.drawable.mox_logo), "MOX", Modifier.height(16.dp).graphicsLayer { alpha = .6f })
        }
    }
}

/**
 * The picker: a strip of still pictures along the bottom, with the chosen one still playing above it.
 * Pinned visuals come first.
 */
@Composable
private fun VisualStrip(modifier: Modifier, onClose: () -> Unit) {
    val lk = LocalLook.current
    val now = currentVisual().name
    val pinned = visualFavorites()
    val ordered = VISUALS.filter { it.name in pinned } + VISUALS.filter { it.name !in pinned }
    Column(modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .88f), Color.Black)))
        .pointerInput(Unit) { detectTapGestures { } }.padding(top = 26.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.mox_logo), "MOX", Modifier.height(13.dp))
            Spacer(Modifier.width(10.dp))
            T("visuals", Modifier.weight(1f), size = 13, color = Color.White.copy(alpha = .75f), weight = FontWeight.Medium)
            FadedKey("Random visualisation", ICON_DICE) { Prefs.visualName = VISUALS.filter { it.name != Prefs.visualName }.random().name }
            Spacer(Modifier.width(10.dp))
            FadedKey("Close picker", ICON_CLOSE, onClick = onClose)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 22.dp)) {
            items(ordered, key = { it.name }) { viz ->
                val chosen = viz.name == now
                val shape = RoundedCornerShape(topStart = 16.dp, bottomEnd = 16.dp, topEnd = 4.dp, bottomStart = 4.dp)
                Box(Modifier.size(172.dp, 98.dp).clip(shape).border(if (chosen) 2.dp else 1.dp, if (chosen) lk.accent else Color.White.copy(alpha = .16f), shape)
                    .semantics { contentDescription = viz.name }.tap { Prefs.visualName = viz.name }) {
                    VisualThumb(viz, Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color.Black.copy(alpha = .62f)).padding(horizontal = 9.dp, vertical = 4.dp)) {
                        T(viz.name, size = 11, color = if (chosen) lk.accent else Color.White, weight = if (chosen) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                    Box(Modifier.align(Alignment.TopEnd)) { PinButton(viz.name in pinned, "Pin ${viz.name}", Color.White, 34.dp) { toggleFavorite(viz.name) } }
                }
            }
        }
    }
}

/** The visualisation alone. A tap brings up the keys; they leave again by themselves. */
@Composable
private fun VisualPage(onClose: () -> Unit) {
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    val strip = Full.picking
    DisposableEffect(Unit) { onDispose { Full.picking = false } }
    LaunchedEffect(controls, strip, touched) { if (controls && !strip) { delay(3500); controls = false } }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { if (Full.picking) Full.picking = false else controls = !controls; touched++ } }) {
        VisualStage(Modifier.fillMaxSize())
        if (!strip) MusicSyncHint(Modifier.align(Alignment.Center))
        if (!strip) Watermarks(Modifier.align(Alignment.BottomCenter))
        AnimatedVisibility(controls && !strip, Modifier.align(Alignment.TopStart).padding(start = 22.dp, top = 16.dp), enter = fadeIn(), exit = fadeOut()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FadedKey("Choose visualisation", ICON_GRID) { Full.picking = true }
                FadedKey("Random visualisation", ICON_DICE) { Prefs.visualName = VISUALS.filter { it.name != Prefs.visualName }.random().name; touched++ }
            }
        }
        AnimatedVisibility(controls && !strip, Modifier.align(Alignment.TopEnd).padding(end = 22.dp, top = 16.dp), enter = fadeIn(), exit = fadeOut()) {
            FadedKey("Leave full screen", ICON_CLOSE, onClick = onClose)
        }
        if (strip) VisualStrip(Modifier.align(Alignment.BottomCenter)) { Full.picking = false; controls = true; touched++ }
    }
}

/**
 * The visualisation over the whole screen, in true landscape. Opening: a black pane grows out of the graph that
 * was tapped, the phone turns, and the picture blooms from the middle. Closing plays it backwards.
 */
@Composable
fun FullHost() {
    if (!Full.shown) return
    val grow = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    var cinema by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    if (cinema) Cinema()
    AnalyzerLoop()
    LaunchedEffect(closing) {
        if (!closing) {
            grow.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
            cinema = true
            delay(260)          // the phone is turning behind the black pane
            reveal.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
            Full.covering = true
        } else {
            Full.covering = false
            reveal.animateTo(0f, tween(360, easing = FastOutSlowInEasing))
            cinema = false
            delay(260)
            grow.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
            Full.shown = false
        }
    }
    DisposableEffect(Unit) { onDispose { Full.covering = false; Full.picking = false } }
    BackHandler { closing = true }
    // The pane takes every touch at once, so nothing underneath can be moved while it opens or closes.
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.drawBehind {
        val t = grow.value
        val start = Full.from ?: androidx.compose.ui.geometry.Rect(size.width * .3f, size.height * .42f, size.width * .7f, size.height * .58f)
        fun mix(a: Float, b: Float) = a + (b - a) * t
        val left = mix(start.left, 0f); val top = mix(start.top, 0f)
        drawRoundRect(Color.Black, Offset(left, top), Size(mix(start.right, size.width) - left, mix(start.bottom, size.height) - top),
            CornerRadius(44f * (1f - t)), alpha = minOf(1f, t * 3f))
    }) {
        if (reveal.value > 0f || Full.covering) Box(Modifier.fillMaxSize().drawWithContent {
            val t = reveal.value
            val reach = kotlin.math.hypot(size.width, size.height) * .5f
            val opening = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, reach * t + 1f)) }
            clipPath(opening) { this@drawWithContent.drawContent() }
        }.graphicsLayer { val t = reveal.value; scaleX = 1.22f - .22f * t; scaleY = 1.22f - .22f * t; alpha = minOf(1f, t * 2f) }) {
            VisualPage { closing = true }
        }
    }
}

/** A dark, blurred patch behind a small mark, so it stands a little above whatever is moving underneath. */
private fun Modifier.softShadow(): Modifier = drawBehind {
    val reach = size.width * .72f
    // A round blur, squashed to the shape of the mark.
    scale(1f, (size.height * 1.25f) / (reach * 2f), pivot = center) {
        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = .78f), Color.Black.copy(alpha = .46f), Color.Transparent), center, reach), reach, center)
    }
}
