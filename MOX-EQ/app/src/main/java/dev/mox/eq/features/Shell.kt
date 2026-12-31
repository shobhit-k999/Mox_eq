package dev.mox.eq.features

import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Brush
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.mox.eq.core.*
import dev.mox.eq.engine.Analyzer
import dev.mox.eq.engine.CaptureEngine
import kotlinx.coroutines.delay
import dev.mox.eq.ui.*
import java.io.File

object Nav {
    val sections = listOf("Home", "Equalizer", "Sound Lab", "Presets", "Devices", "Automation", "Settings")
    val short = listOf("Home", "EQ", "Lab", "Presets", "Devices", "Auto", "Settings")
    var tab by mutableIntStateOf(0)
    /** Sub-page inside the current section (settings category, theme editor); null = section root. */
    var page by mutableStateOf<String?>(null)
    var eqTab by mutableIntStateOf(0)
    var restored = false
    fun go(t: Int, p: String? = null) { tab = t; page = p }
    /** Navigation buttons: tapping the section you are already in goes Home. */
    fun press(t: Int) { if (tab == t && page == null && t != 0) go(0) else go(t) }
}

// File helpers: everything goes through the system file picker or share sheet, so no storage permission is needed. -------------

fun readText(ctx: Context, u: Uri, limit: Int = 8_000_000): String? = try {
    ctx.contentResolver.openInputStream(u)?.use { s -> val b = s.readNBytesCompat(limit + 1); if (b.size > limit) null else String(b) }
} catch (e: Exception) { AppLog.add(2, "Could not read file: ${e.message}", "DATA", error = e); null }

private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384)
    while (out.size() < n) { val r = read(buf, 0, minOf(buf.size, n - out.size())); if (r < 0) break; out.write(buf, 0, r) }
    return out.toByteArray()
}

@Composable
fun rememberOpenText(onText: (String) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { val t = readText(ctx, u); if (t == null) Ui.say("That file could not be read") else onText(t) } }
    return { l.launch(arrayOf("*/*")) }
}

@Composable
fun rememberSaveText(): (String, String) -> Unit {
    val ctx = LocalContext.current
    val pending = remember { arrayOf("") }
    val l = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u ->
        if (u != null) try { ctx.contentResolver.openOutputStream(u)?.use { it.write(pending[0].toByteArray()) }; Ui.say("Saved") }
        catch (e: Exception) { Ui.say("Could not save the file"); AppLog.add(2, "Export failed: ${e.message}", "DATA", error = e) } }
    return { name, text -> pending[0] = text; l.launch(name) }
}

fun shareText(ctx: Context, name: String, text: String) {
    try {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, name.replace(Regex("[^A-Za-z0-9._ -]"), "_")); f.writeText(text)
        val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share $name"))
    } catch (e: Exception) { Ui.say("Sharing is not available"); AppLog.add(2, "Share failed: ${e.message}", "DATA", error = e) }
}

fun hasMic(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Explains why the audio-capture permission is needed, asks for it, then runs [then]. */
@Composable
fun rememberMicGate(reason: String, then: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val cb by rememberUpdatedState(then)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) cb() else Ui.info = "Permission not granted" to "Without the audio permission this feature stays off. You can grant it later in Android settings, Apps, MOX-EQ, Permissions." }
    return { if (hasMic(ctx)) cb() else Ui.ask("Audio permission", reason, "Continue") { l.launch(Manifest.permission.RECORD_AUDIO) } }
}

val LocalNavSpace = compositionLocalOf { 0.dp }

/** The shape of the window the app has been given, which in split screen is not the shape of the phone. */
class Win(val wide: Boolean, val short: Boolean)

@Composable
fun window(): Win {
    val c = androidx.compose.ui.platform.LocalConfiguration.current
    val w = c.screenWidthDp; val h = c.screenHeightDp
    return Win(w >= 600 || (w > h && w >= 500), h < 500)
}

/** Two independently scrolling columns on wide windows; one page, left part first, otherwise. */
@Composable
fun Panes(leftWeight: Float = 1f, left: @Composable ColumnScope.() -> Unit, right: @Composable ColumnScope.() -> Unit) {
    if (!window().wide) { Screen { left(); right() }; return }
    val gap = Arrangement.spacedBy(if (Prefs.compact) 12.dp else 16.dp)
    val bottom = 10.dp + LocalNavSpace.current
    Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(leftWeight).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = bottom), verticalArrangement = gap, content = left)
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = bottom), verticalArrangement = gap, content = right)
    }
}

/** A page of cards that flows into two columns on wide windows, each card going to the shorter column. */
@Composable
fun CardScreen(content: @Composable () -> Unit) {
    if (!window().wide) { Screen { content() }; return }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 10.dp + LocalNavSpace.current)) {
        androidx.compose.ui.layout.Layout(content, Modifier.fillMaxWidth()) { items, limits ->
            val gap = 12.dp.roundToPx()
            val width = (limits.maxWidth - gap) / 2
            val placed = items.map { it.measure(androidx.compose.ui.unit.Constraints(minWidth = width, maxWidth = width)) }
            val heights = intArrayOf(0, 0)
            val spots = placed.map { p ->
                val col = if (heights[0] <= heights[1]) 0 else 1
                val spot = androidx.compose.ui.unit.IntOffset(col * (width + gap), heights[col])
                heights[col] += p.height + gap
                spot
            }
            layout(limits.maxWidth, maxOf(heights[0], heights[1])) { placed.forEachIndexed { i, p -> p.place(spots[i].x, spots[i].y) } }
        }
    }
}

@Composable
fun Screen(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 10.dp + LocalNavSpace.current),
            verticalArrangement = Arrangement.spacedBy(if (Prefs.compact) 12.dp else 20.dp), content = content)
    }
}

@Composable
private fun NavGlyph(i: Int, color: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Canvas(modifier) {
        val w = size.width; val h = size.height; val s = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round)
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) = drawLine(color, Offset(x0 * w, y0 * h), Offset(x1 * w, y1 * h), s.width, StrokeCap.Round)
        when (i) {
            0 -> { drawPath(Path().apply { moveTo(.12f * w, .5f * h); lineTo(.5f * w, .14f * h); lineTo(.88f * w, .5f * h) }, color, style = s)
                drawRect(color, Offset(.24f * w, .5f * h), Size(.52f * w, .36f * h), style = s) }
            1 -> { line(.2f, .12f, .2f, .88f); line(.5f, .12f, .5f, .88f); line(.8f, .12f, .8f, .88f)
                drawCircle(color, .1f * w, Offset(.2f * w, .62f * h)); drawCircle(color, .1f * w, Offset(.5f * w, .32f * h)); drawCircle(color, .1f * w, Offset(.8f * w, .52f * h)) }
            2 -> drawPath(Path().apply { moveTo(.05f * w, .5f * h); lineTo(.25f * w, .5f * h); lineTo(.36f * w, .15f * h); lineTo(.52f * w, .85f * h); lineTo(.66f * w, .32f * h); lineTo(.75f * w, .5f * h); lineTo(.95f * w, .5f * h) }, color, style = s)
            3 -> { line(.14f, .24f, .86f, .24f); line(.14f, .5f, .86f, .5f); line(.14f, .76f, .56f, .76f); drawCircle(color, .09f * w, Offset(.78f * w, .76f * h)) }
            4 -> { drawArc(color, 180f, 180f, false, Offset(.16f * w, .18f * h), Size(.68f * w, .68f * h), style = s)
                drawRoundRect(color, Offset(.1f * w, .52f * h), Size(.18f * w, .32f * h), CornerRadius(3f)); drawRoundRect(color, Offset(.72f * w, .52f * h), Size(.18f * w, .32f * h), CornerRadius(3f)) }
            5 -> drawPath(Path().apply { moveTo(.58f * w, .08f * h); lineTo(.24f * w, .56f * h); lineTo(.5f * w, .56f * h); lineTo(.42f * w, .92f * h); lineTo(.76f * w, .44f * h); lineTo(.5f * w, .44f * h); close() }, color, style = s)
            else -> { line(.1f, .28f, .9f, .28f); line(.1f, .72f, .9f, .72f); drawCircle(color, .11f * w, Offset(.66f * w, .28f * h)); drawCircle(color, .11f * w, Offset(.34f * w, .72f * h)) }
        }
    }
}

@Composable
private fun BarItem(i: Int, label: String, on: Boolean, compact: Boolean, modifier: Modifier, iconOnly: Boolean = false, ownMark: Boolean = true, onClick: () -> Unit) {
    val lk = LocalLook.current
    val ctx = LocalContext.current
    val c = if (on) (if (lk.style == Style.SWISS) lk.text else lk.accent) else lk.muted
    val base = modifier.heightIn(min = if (iconOnly) 34.dp else if (compact) 42.dp else 54.dp).semantics { contentDescription = label; selected = on; role = Role.Tab }
        .clickable(remember { MutableInteractionSource() }, null) { Haptics.nav(ctx); onClick() }
        .drawBehind { if (on && ownMark) when (lk.style) {
            Style.SWISS -> drawRect(lk.accent, Offset(size.width * .2f, 0f), Size(size.width * .6f, 3.dp.toPx()))
            Style.GRAPHITE -> drawRect(lk.accent, Offset(size.width * .1f, size.height - 3.dp.toPx()), Size(size.width * .8f, 3.dp.toPx()))
            Style.GLASS -> drawRoundRect(lk.accent.copy(alpha = .18f), Offset(2.dp.toPx(), 2.dp.toPx()), Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(size.height / 2))
            else -> drawCircle(lk.accent, 2.5.dp.toPx(), Offset(size.width / 2, 5.dp.toPx())) } }
    val text: @Composable () -> Unit = {
        T(label, size = 10, color = c, weight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
            caps = lk.style == Style.SWISS || lk.style == Style.GRAPHITE, mono = lk.style == Style.GRAPHITE)
    }
    if (iconOnly) Box(base, contentAlignment = Alignment.Center) { NavGlyph(i, c, Modifier.size(20.dp)) }
    else if (compact) Row(base, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        NavGlyph(i, c, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); text()
    } else Column(base, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        NavGlyph(i, c); Spacer(Modifier.height(3.dp)); text()
    }
}

/** The navigation bar stood on its side, for landscape and short split-screen windows. */
@Composable
private fun NavRail(modifier: Modifier) {
    val lk = LocalLook.current
    val tiny = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 300
    val shape = RoundedCornerShape(if (lk.style == Style.SWISS) 14.dp else if (lk.style == Style.GRAPHITE) 16.dp else 40.dp)
    val fill = androidx.compose.ui.graphics.lerp(lk.bg, Color.White, if (lk.spec.dark) .14f else .92f)
    val glass = lk.style == Style.GLASS
    val index = barIndex()
    val (lead, trail) = markerPosition(index)
    Box(modifier.fillMaxHeight().padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.width(if (tiny) 52.dp else 82.dp)
            .shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .then(if (glass) Modifier.clip(shape).liquidGlass(40.dp, 22.dp, lk.spec.dark)
                else Modifier.background(Brush.verticalGradient(listOf(fill, androidx.compose.ui.graphics.lerp(fill, Color.Black, if (lk.spec.dark) .25f else .04f))), shape)
                    .border(1.2.dp, Brush.verticalGradient(listOf(lk.text.copy(alpha = .55f), lk.text.copy(alpha = .2f))), shape))
            .padding(horizontal = 5.dp, vertical = if (tiny) 6.dp else 14.dp)) {
            Column(Modifier.fillMaxWidth().then(if (glass && index >= 0) Modifier.liquidMarker({ lead() }, { trail() }, 4, lk.accent, vertical = true) else Modifier)) {
                val m = Modifier.fillMaxWidth().height(if (tiny) 40.dp else 62.dp)
                BarItem(1, "Audio", Nav.tab == 1 && Nav.page == null, false, m, tiny, !glass) { Nav.press(1) }
                BarItem(3, "Presets", Nav.tab == 3 && Nav.page == null, false, m, tiny, !glass) { Nav.press(3) }
                BarItem(2, "Sound Lab", Nav.tab == 2 && Nav.page == null, false, m, tiny, !glass) { Nav.press(2) }
                BarItem(6, "Settings", Nav.tab == 6, false, m, tiny, !glass) { Nav.press(6) }
            }
        }
    }
}

/** Bar order: Audio, Presets, Sound Lab, Settings; -1 when the page is none of them. */
private fun barIndex() = if (Nav.tab == 6) 3 else if (Nav.page != null) -1 else when (Nav.tab) { 1 -> 0; 3 -> 1; 2 -> 2; else -> -1 }

@Composable
private fun markerPosition(index: Int): Pair<() -> Float, () -> Float> {
    val lead = animateFloatAsState(index.coerceAtLeast(0).toFloat(), spring(dampingRatio = 1f, stiffness = 520f), label = "drop-lead")
    val trail = animateFloatAsState(index.coerceAtLeast(0).toFloat(), spring(dampingRatio = 1f, stiffness = 300f), label = "drop-trail")
    return Pair({ lead.value }, { trail.value })
}

/** The floating navigation bar, raised from the page by its own lighter fill, a clear rim and a shadow. */
@Composable
private fun NavBar(compact: Boolean, modifier: Modifier) {
    val lk = LocalLook.current
    val shape = RoundedCornerShape(if (lk.style == Style.SWISS) 14.dp else if (lk.style == Style.GRAPHITE) 16.dp else 40.dp)
    val fill = androidx.compose.ui.graphics.lerp(lk.bg, if (lk.spec.dark) Color.White else Color.White, if (lk.spec.dark) .14f else .92f)
    val glass = lk.style == Style.GLASS
    val index = barIndex()
    val (lead, trail) = markerPosition(index)
    Box(modifier.padding(horizontal = 18.dp, vertical = if (compact) 6.dp else 12.dp)
        .widthIn(max = 460.dp).fillMaxWidth()
        .shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
        .then(if (glass) Modifier.clip(shape).liquidGlass(40.dp, 22.dp, lk.spec.dark)
            else Modifier.background(Brush.verticalGradient(listOf(fill, androidx.compose.ui.graphics.lerp(fill, Color.Black, if (lk.spec.dark) .25f else .04f))), shape)
                .border(1.2.dp, Brush.verticalGradient(listOf(lk.text.copy(alpha = .55f), lk.text.copy(alpha = .2f))), shape))
        .padding(horizontal = 8.dp, vertical = if (compact) 3.dp else 5.dp)) {
      Row(Modifier.fillMaxWidth().then(if (glass && index >= 0) Modifier.liquidMarker({ lead() }, { trail() }, 4, lk.accent) else Modifier)) {
        BarItem(1, "Audio", Nav.tab == 1 && Nav.page == null, compact, Modifier.weight(1f), ownMark = !glass) { Nav.press(1) }
        BarItem(3, "Presets", Nav.tab == 3 && Nav.page == null, compact, Modifier.weight(1f), ownMark = !glass) { Nav.press(3) }
        BarItem(2, "Sound Lab", Nav.tab == 2 && Nav.page == null, compact, Modifier.weight(1f), ownMark = !glass) { Nav.press(2) }
        BarItem(6, "Settings", Nav.tab == 6, compact, Modifier.weight(1f), ownMark = !glass) { Nav.press(6) }
    }
      }
}

@Composable
private fun Header() {
    val lk = LocalLook.current
    val short = window().short
    val title = when (Nav.page) { null -> Nav.sections[Nav.tab]; "theme" -> "Theme Studio"; "log" -> "Engine log"; else -> Nav.page!!.removePrefix("scope:") }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 0.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).tap { Nav.go(0) }) {
            if (short) T(title, size = 18, weight = FontWeight.Bold, maxLines = 1) else when (lk.style) {
                Style.SWISS -> { T("MOX-EQ  /  0${Nav.tab + 1}", size = 10, weight = FontWeight.Bold, caps = true, color = lk.accent)
                    T(title, size = 32, weight = FontWeight.Black, maxLines = 1) }
                Style.SKEUO -> { T("MOX-EQ", size = 10, color = lk.muted, caps = true, weight = FontWeight.Medium); T(title, size = 22, weight = FontWeight.Medium, caps = true, maxLines = 1) }
                Style.GRAPHITE -> { T("MOX-EQ // 0${Nav.tab + 1}", size = 10, color = lk.accent, mono = true); T(title, size = 20, mono = true, caps = true, maxLines = 1) }
                else -> T(title, size = 27, weight = FontWeight.Medium, maxLines = 1)
            }
            if (Nav.page != null) Link("Back to ${Nav.sections[Nav.tab]}") { Nav.page = null }
            else if (!short) NoticeStrip(Modifier.fillMaxWidth())
        }
        if (short && Nav.page == null) NoticeStrip(Modifier.padding(end = 12.dp).widthIn(min = 120.dp))
        Column(horizontalAlignment = Alignment.End) {
            val pulse = remember { androidx.compose.animation.core.Animatable(0f) }
            val context = LocalContext.current
            LaunchedEffect(Unit) {
                var seen = AudioState.nudge
                androidx.compose.runtime.snapshotFlow { AudioState.nudge }.collect { n ->
                    if (n == seen || AudioState.on) { seen = n; return@collect }
                    Haptics.nav(context)
                    repeat(2) { pulse.animateTo(1f, tween(170)); pulse.animateTo(0f, tween(230)) }
                    seen = AudioState.nudge
                }
            }
            Box(Modifier.graphicsLayer { val v = pulse.value; scaleX = 1f + .18f * v; scaleY = 1f + .18f * v; alpha = 1f - .45f * v }) {
                MoxSwitch(AudioState.on, { AudioState.setPower(it) }, label = "Processing power")
            }
            if (!short) T(if (AudioState.on) "On" else "Off", size = 10, color = if (AudioState.on) lk.accent else lk.muted, caps = true, mono = lk.style == Style.GRAPHITE)
        }
    }
}

@Composable
private fun Content(modifier: Modifier) {
    val lk = LocalLook.current
    val style = if (Prefs.reduceMotion) 0 else Prefs.pageAnim
    AnimatedContent(Nav.tab to Nav.page, modifier, transitionSpec = {
        val out = lk.ms(if (style == 0) 90 else 150); val into = lk.ms(if (style == 0) 200 else 320)
        val enter = fadeIn(tween(into, delayMillis = out))
        val exit = fadeOut(tween(out))
        when (style) {
            1 -> (enter + slideInHorizontally(tween(into, delayMillis = out, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith (exit + slideOutHorizontally(tween(out)) { -it / 3 })
            2 -> (enter + scaleIn(tween(into, delayMillis = out, easing = FastOutSlowInEasing), initialScale = .82f)) togetherWith (exit + scaleOut(tween(out), targetScale = 1.12f))
            4 -> (enter + scaleIn(tween(into, delayMillis = out, easing = FastOutSlowInEasing), initialScale = 1.18f) + slideInVertically(tween(into, delayMillis = out)) { it / 10 }) togetherWith
                (exit + scaleOut(tween(out), targetScale = .86f))
            else -> enter togetherWith exit
        }
    }, label = "page") { (t, p) ->
        // Flip: the leaving page turns edge-on, then the new one turns in from the other side.
        val turn by transition.animateFloat(
            { if (targetState == EnterExitState.Visible) tween(lk.ms(320), delayMillis = lk.ms(150), easing = FastOutSlowInEasing) else tween(lk.ms(150)) },
            label = "flip") { state -> when (state) { EnterExitState.PreEnter -> -75f; EnterExitState.Visible -> 0f; EnterExitState.PostExit -> 75f } }
        Box(Modifier.fillMaxSize().graphicsLayer { if (style == 3) { rotationY = turn; cameraDistance = 14f * density } }) {
        when {
            p == "theme" -> ThemeStudio()
            p == "log" -> LogScreen()
            p?.startsWith("scope:") == true -> ScopePage(p.removePrefix("scope:"))
            t == 6 && p != null -> SettingsPage(p)
            t == 0 -> HomeScreen()
            t == 1 -> EqualizerScreen()
            t == 2 -> SoundLabScreen()
            t == 3 -> PresetsScreen()
            t == 4 -> DevicesScreen()
            t == 5 -> AutomationScreen()
            else -> SettingsScreen()
        }
        }
    }
}

/** Home and the Audio screens always analyse live playback; Sound Lab keeps its own source choice. */
@Composable
private fun AnalyzerRouting() {
    val ctx = LocalContext.current
    val lab = Nav.tab == 2 && (Nav.page == null || Nav.page?.startsWith("scope:") == true)
    LaunchedEffect(lab) {
        if (lab) { Analyzer.enterLab(); return@LaunchedEffect }
        // Let the Lab page finish leaving before its source is changed under it.
        delay(220)
        Analyzer.leaveLab()
        while (true) {
            if (Analyzer.foreground) Analyzer.select(when { CaptureEngine.running -> Analyzer.CAPTURE; hasMic(ctx) -> Analyzer.OUTPUT; else -> Analyzer.NONE })
            delay(300)
        }
    }
}

@Composable
fun App() {
    AnalyzerRouting()
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!Nav.restored) {
            Nav.restored = true
            Nav.tab = Prefs.lastTab.coerceIn(0, Nav.sections.lastIndex); Nav.eqTab = Prefs.lastEqTab.coerceIn(0, 4)
            FxOpen.names = Prefs.lastSections.split(",").filter { it.isNotEmpty() }.toSet()
        }
        restored = true
    }
    if (restored) LaunchedEffect(Nav.tab, Nav.eqTab, FxOpen.names) { Prefs.lastTab = Nav.tab; Prefs.lastEqTab = Nav.eqTab; Prefs.lastSections = FxOpen.names.joinToString(",") }
    val lk = LocalLook.current
    val view = androidx.compose.ui.platform.LocalView.current
    val cr = remember(view) { if (android.os.Build.VERSION.SDK_INT >= 31) (0..3).maxOf { view.rootWindowInsets?.getRoundedCorner(it)?.radius ?: 0 } else 0 }
    val corner = with(androidx.compose.ui.platform.LocalDensity.current) { (cr * .3f).toDp() }
    BackHandler(Nav.page != null || Nav.tab != 0) { if (Nav.page != null) Nav.page = null else Nav.tab = 0 }
    // Once the full-screen layer covers everything, the app underneath is not drawn at all.
    val behind = if (Full.covering) Modifier.graphicsLayer { alpha = 0f } else Modifier
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        // Watches touches without taking them: drawing mode ends when something else is touched.
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (Draw.on && e.type == PointerEventType.Press) e.changes.firstOrNull()?.let { Draw.touched(it.position.x, it.position.y, 44.dp.toPx()) }
            }
        }
    }) {
      Box(Modifier.fillMaxSize().then(behind)) {
        Backdrop()
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = corner, end = corner, bottom = corner / 2)) {
            val short = window().short
            // The window shape, not the space left above a keyboard, decides where the navigation goes.
            val cfg = androidx.compose.ui.platform.LocalConfiguration.current
            if (cfg.screenWidthDp > cfg.screenHeightDp) Row(Modifier.fillMaxSize()) {
                NavRail(Modifier)
                Column(Modifier.weight(1f)) { Header(); Content(Modifier.weight(1f)) }
            } else Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Header()
                    // Pages run behind the floating bar; each scroll view adds the room for its last controls.
                    CompositionLocalProvider(LocalNavSpace provides if (short) 62.dp else 82.dp) { Content(Modifier.weight(1f)) }
                }
                NavBar(short, Modifier.align(Alignment.BottomCenter))
            }
            Ui.toast?.let { Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp, start = 24.dp, end = 24.dp)
                .background(lk.text, RoundedCornerShape(lk.radius.coerceAtMost(14.dp))).padding(horizontal = 16.dp, vertical = 10.dp)) { T(it, size = 13, color = lk.bg) } }
        }
      }
        AdjustHud(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 84.dp))
        LaunchedEffect(Nav.tab, Nav.page) { Draw.on = false; Adjust.label = null }
        FullHost()
        DialogHost()
        if (Splash.show && Prefs.startAnim && Prefs.sp != null) StartSplash { Splash.show = false }
    }
}
