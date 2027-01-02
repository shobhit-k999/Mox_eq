package dev.mox.eq.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.Prefs
import dev.mox.eq.core.Style
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

fun Modifier.tap(onClick: () -> Unit): Modifier = composed {
    val hctx = androidx.compose.ui.platform.LocalContext.current
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
        onClick = { dev.mox.eq.core.Haptics.click(hctx); onClick() })
}

private val METAL = listOf(Color(0xFFF2F3F5), Color(0xFFB4B8BF), Color(0xFF7C8088), Color(0xFFC6C9CF))

// Cards ------------------------------------------------------------------------------------------------------------

@Composable
fun Panel(modifier: Modifier = Modifier, title: String? = null, trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val lk = LocalLook.current
    val shape = RoundedCornerShape(lk.radius)
    val m = when (lk.spec.card) {
        Style.SWISS -> modifier.fillMaxWidth().shadow(2.dp, shape).background(lk.panel, shape)
            .border(1.dp, lk.line.copy(alpha = .8f), shape).drawBehind { drawLine(lk.accent, Offset(0f, 0f), Offset(size.width * .16f, 0f), 3.dp.toPx()) }
            .padding(horizontal = 14.dp, vertical = 13.dp)
        // A machined metal plate: lit from above, brushed, bevelled, and held by four screws.
        Style.SKEUO -> modifier.fillMaxWidth().shadow(12.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf(lk.panel.lighter(.14f), lk.panel, lk.panel.darker(.22f))))
            .drawBehind {
                var y = 1f
                while (y < size.height) { drawLine(Color.White.copy(alpha = if (lk.spec.dark) .022f else .16f), Offset(0f, y), Offset(size.width, y), 1f); y += 4f }
                val inset = 9.dp.toPx(); val r = 3.6.dp.toPx()
                for (at in listOf(Offset(inset, inset), Offset(size.width - inset, inset), Offset(inset, size.height - inset), Offset(size.width - inset, size.height - inset))) {
                    drawCircle(Color.Black.copy(alpha = .45f), r * 1.35f, at)
                    drawCircle(Brush.linearGradient(METAL, at - Offset(r, r), at + Offset(r, r)), r, at)
                    drawLine(Color.Black.copy(alpha = .65f), at - Offset(r * .65f, r * .65f), at + Offset(r * .65f, r * .65f), 1.3.dp.toPx())
                }
            }
            .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .5f), Color.White.copy(alpha = .06f), Color.Black.copy(alpha = .7f))), shape)
            .padding(horizontal = 18.dp, vertical = 17.dp)
        // A studio rack module: dark glass face, hairline edge and lit corner marks.
        Style.GRAPHITE -> modifier.fillMaxWidth().shadow(8.dp, shape).clip(shape)
            .background(Brush.verticalGradient(listOf(lk.panel.lighter(.055f), lk.panel, lk.panel.darker(.18f))))
            .drawBehind {
                drawLine(Brush.horizontalGradient(listOf(Color.Transparent, lk.accent.copy(alpha = .75f), Color.Transparent)), Offset(0f, 1f), Offset(size.width, 1f), 2.dp.toPx())
                val arm = 11.dp.toPx(); val i = 5.dp.toPx(); val w = 1.5.dp.toPx(); val mark = lk.accent.copy(alpha = .8f)
                for ((x, sx) in listOf(i to 1f, size.width - i to -1f)) for ((y, sy) in listOf(i to 1f, size.height - i to -1f)) {
                    drawLine(mark, Offset(x, y), Offset(x + arm * sx, y), w); drawLine(mark, Offset(x, y), Offset(x, y + arm * sy), w)
                }
            }
            .border(1.dp, lk.line, shape).padding(16.dp)
        Style.GLASS -> modifier.fillMaxWidth().clip(shape).liquidGlass(lk.radius, 26.dp, lk.spec.dark).padding(18.dp)
        else -> modifier.fillMaxWidth().shadow(3.dp, shape).clip(shape)
            .background(Brush.linearGradient(listOf(lk.panel.lighter(if (lk.spec.dark) .055f else .02f), lk.panel)))
            .border(1.dp, Brush.linearGradient(listOf(lk.accent.copy(alpha = .75f), lk.line.copy(alpha = .7f), Color(0xFFFF5CC8).copy(alpha = .45f))), shape).padding(16.dp)
    }
    Column(m.settleIn(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) Row(verticalAlignment = Alignment.CenterVertically) {
            when (lk.spec.card) {
                Style.SWISS -> T(title, size = 11, weight = FontWeight.Bold, caps = true)
                Style.SKEUO -> {
                    Box(Modifier.size(8.dp).drawBehind { drawCircle(lk.accent.copy(alpha = .3f), size.minDimension); drawCircle(lk.accent) })
                    Spacer(Modifier.width(9.dp)); T(title, size = 12, weight = FontWeight.Bold, caps = true)
                }
                Style.GRAPHITE -> { Box(Modifier.size(3.dp, 11.dp).background(lk.accent)); Spacer(Modifier.width(7.dp)); T(title, size = 11, color = lk.muted, mono = true, caps = true) }
                else -> T(title, size = if (lk.spec.card == Style.GLASS) 17 else 15, weight = if (lk.spec.card == Style.GLASS) FontWeight.SemiBold else FontWeight.Medium)
            }
            // Each theme signs its titles in its own way.
            if (lk.spec.card != Style.SKEUO && lk.spec.card != Style.GRAPHITE) {
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(if (lk.spec.card == Style.GLASS) 6.dp else 22.dp, if (lk.spec.card == Style.GLASS) 6.dp else 2.dp).background(
                    if (lk.spec.card == Style.SWISS) Brush.horizontalGradient(listOf(lk.accent, lk.accent))
                    else Brush.horizontalGradient(listOf(lk.accent, Color(0xFFFF5CC8))), androidx.compose.foundation.shape.CircleShape))
            }
            Spacer(Modifier.weight(1f))
            if (lk.spec.card == Style.GRAPHITE) Box(Modifier.size(40.dp, 1.dp).background(lk.accent.copy(alpha = .5f)))
            trailing?.invoke()
        }
        content()
    }
}

// Buttons and chips ------------------------------------------------------------------------------------------------

@Composable
private fun ButtonBox(text: String, modifier: Modifier, primary: Boolean, enabled: Boolean, small: Boolean, onClick: () -> Unit, transportDirection: Int = 0) {
    val lk = LocalLook.current
    val st = lk.spec.button
    val shape = RoundedCornerShape(if (st == Style.GLASS) 50.dp else lk.radius.coerceAtMost(if (small) 16.dp else 22.dp))
    val h = if (small) (lk.touch - 12.dp) else lk.touch
    val vctx = androidx.compose.ui.platform.LocalContext.current
    // Every button sinks under the finger and springs back.
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    var transportPressed by remember { mutableStateOf(false) }
    var transportHint by remember { mutableStateOf<String?>(null) }
    val tapAction by rememberUpdatedState(onClick)
    val transportModifier = if (transportDirection == 0) {
        Modifier.clickable(touch, indication = null, enabled = enabled, role = Role.Button) {
            dev.mox.eq.core.Haptics.click(vctx); onClick()
        }
    } else Modifier.semantics {
        role = Role.Button
        contentDescription = "$text. Hold for 10 seconds seek; slide above while holding for 2x seek."
        onClick { if (enabled) tapAction(); enabled }
    }.pointerInput(transportDirection, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            transportPressed = true
            var didHold = false
            var cancelled = false
            var lifted = false
            var target = 0L
            var lastY = down.position.y
            var lastTick = down.uptimeMillis
            val started = android.os.SystemClock.elapsedRealtime()
            val trackTitle = dev.mox.eq.core.NowPlaying.title
            val trackApp = dev.mox.eq.core.NowPlaying.app
            try {
                while (!lifted) {
                    val event = withTimeoutOrNull(50L) { awaitPointerEvent() }
                    val change = event?.changes?.firstOrNull { it.id == down.id }
                    if (event != null && (change == null || change.isConsumed)) { cancelled = true; break }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (trackTitle != dev.mox.eq.core.NowPlaying.title || trackApp != dev.mox.eq.core.NowPlaying.app) { cancelled = true; break }
                    if (change != null) {
                        change.consume()
                        lifted = !change.pressed
                    }
                    if (!didHold && !lifted && now - started >= viewConfiguration.longPressTimeoutMillis) {
                        didHold = true
                        val startsAbove = (change?.position?.y ?: lastY) < -16.dp.toPx()
                        if (!dev.mox.eq.core.NowPlaying.canSeek || (!startsAbove && !dev.mox.eq.core.NowPlaying.seekBy(transportDirection * 10_000L))) {
                            Ui.say("This player does not support seeking")
                            break
                        }
                        dev.mox.eq.core.Haptics.click(vctx)
                        transportHint = if (transportDirection > 0) "+10s" else "−10s"
                        target = dev.mox.eq.core.NowPlaying.positionNow()
                        lastTick = now
                    }
                    if (didHold && !lifted) {
                        // Moving above the key changes a one-off seek into continuous 2x scrubbing.
                        val above = (change?.position?.y ?: lastY) < -16.dp.toPx()
                        if (above) {
                            if (transportHint != "2x") { target = dev.mox.eq.core.NowPlaying.positionNow(); lastTick = now }
                            transportHint = "2x"
                            if (now - lastTick >= 100L) {
                                target = dev.mox.eq.core.NowPlaying.scrubTarget(target, transportDirection, now - lastTick, dev.mox.eq.core.NowPlaying.duration)
                                if (!dev.mox.eq.core.NowPlaying.seekTo(target)) break
                                lastTick = now
                            }
                        } else {
                            transportHint = if (transportDirection > 0) "+10s" else "−10s"
                            lastTick = now
                        }
                    }
                    if (change != null) lastY = change.position.y
                }
                if (lifted && !didHold && !cancelled) {
                    dev.mox.eq.core.Haptics.click(vctx); tapAction()
                }
            } finally { transportPressed = false; transportHint = null }
        }
    }
    val sink by animateFloatAsState(if (held || transportPressed) .93f else 1f, spring(dampingRatio = .5f, stiffness = 700f), label = "button")
    var fg = lk.text
    val m: Modifier = when (st) {
        Style.SWISS -> if (primary) { fg = lk.bg; Modifier.background(lk.text, shape) } else Modifier.border(1.5.dp, lk.text, shape)
        Style.SKEUO -> { if (primary) fg = lk.onAccent
            val c = if (primary) lk.accent else lk.panel.lighter(.06f)
            Modifier.shadow(6.dp, shape).background(Brush.verticalGradient(0f to c.lighter(.32f), .48f to c.lighter(.06f), .52f to c.darker(.08f), 1f to c.darker(.3f)), shape)
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .35f), Color.Black.copy(alpha = .45f))), shape) }
        Style.GRAPHITE -> { if (primary) fg = lk.accent
            Modifier.background(Brush.verticalGradient(if (primary) listOf(lk.accent.copy(alpha = .30f), lk.accent.copy(alpha = .10f)) else listOf(lk.panel.lighter(.09f), lk.panel.darker(.1f))), shape)
                .drawBehind { if (primary) drawLine(lk.accent, Offset(size.width * .2f, size.height - 2.dp.toPx()), Offset(size.width * .8f, size.height - 2.dp.toPx()), 2.5.dp.toPx()) }
                .border(1.dp, if (primary) lk.accent else lk.text.copy(alpha = .22f), shape) }
        else -> { if (primary) fg = lk.onAccent
            if (primary) Modifier.clip(shape).background(lk.accent) else Modifier.lightGlass(shape, lk.spec.dark) }
    }
    Box(modifier.graphicsLayer { scaleX = sink; scaleY = sink }.heightIn(min = h).alpha(if (enabled) 1f else .4f).then(m).clip(shape)
        .then(transportModifier).padding(horizontal = if (small) 12.dp else 16.dp), contentAlignment = Alignment.Center) {
        T(transportHint ?: text, size = if (small) 12 else 14, color = fg, weight = if (st == Style.SWISS || primary) FontWeight.Bold else FontWeight.Medium,
            mono = st == Style.GRAPHITE, caps = st == Style.SWISS || st == Style.GRAPHITE, maxLines = 1)
    }
}

@Composable fun Btn(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) =
    ButtonBox(text, modifier, primary, enabled, false, onClick)

/** Tap skips a track; hold seeks 10 seconds; slide above the key for continuous 2x seek. */
@Composable fun TransportBtn(text: String, direction: Int, modifier: Modifier = Modifier, onClick: () -> Unit) =
    ButtonBox(text, modifier, false, true, false, onClick, transportDirection = direction)

@Composable fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    ButtonBox(text, modifier.semantics { this.selected = selected }, selected, enabled, true, onClick)

/** Text-only action, for secondary actions inside rows. */
@Composable fun Link(text: String, modifier: Modifier = Modifier, color: Color = LocalLook.current.accent, onClick: () -> Unit) {
    val lk = LocalLook.current
    val vctx = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.heightIn(min = lk.touch - 8.dp).clickable(role = Role.Button) { dev.mox.eq.core.Haptics.click(vctx); onClick() }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        T(text, size = 13, color = color, weight = FontWeight.Medium, maxLines = 1) }
}

// Switch -----------------------------------------------------------------------------------------------------------

@Composable
fun MoxSwitch(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: String = "") {
    val lk = LocalLook.current
    val st = lk.spec.button
    val vctx = androidx.compose.ui.platform.LocalContext.current
    val k by animateFloatAsState(if (on) 1f else 0f, tween(lk.ms(180)), label = "sw")
    Box(modifier.size(52.dp, lk.touch).alpha(if (enabled) 1f else .4f)
        .toggleable(on, enabled, Role.Switch) { dev.mox.eq.core.Haptics.click(vctx); onChange(it) }.semantics { if (label.isNotEmpty()) contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(46.dp, 24.dp)) {
            val h = size.height; val w = size.width
            when (st) {
                Style.SWISS -> {
                    drawRect(lerp(lk.bg, lk.text, k)); drawRect(lk.text, style = Stroke(1.5.dp.toPx()))
                    val s = h - 8.dp.toPx(); drawRect(lerp(lk.text, lk.accent, k), Offset(4.dp.toPx() + k * (w - s - 8.dp.toPx()), 4.dp.toPx()), Size(s, s))
                }
                Style.SKEUO -> {
                    drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .75f), Color.Black.copy(alpha = .4f))), cornerRadius = CornerRadius(h / 2))
                    drawRoundRect(Color.White.copy(alpha = .18f), cornerRadius = CornerRadius(h / 2), style = Stroke(1f))
                    drawCircle(lk.accent.copy(alpha = .15f + .85f * k), 3.dp.toPx(), Offset(if (k > .5f) 9.dp.toPx() else w - 9.dp.toPx(), h / 2))
                    val cx = h / 2 + k * (w - h)
                    drawCircle(Color.Black.copy(alpha = .4f), h / 2 - 1.dp.toPx(), Offset(cx, h / 2 + 1.5.dp.toPx()))
                    drawCircle(Brush.linearGradient(METAL, Offset(cx - h / 2, 0f), Offset(cx + h / 2, h)), h / 2 - 2.dp.toPx(), Offset(cx, h / 2))
                }
                Style.GRAPHITE -> {
                    val r = CornerRadius(3.dp.toPx())
                    drawRoundRect(lk.panel, cornerRadius = r); drawRoundRect(lerp(lk.line, lk.accent, k), cornerRadius = r, style = Stroke(1.dp.toPx()))
                    val s = h - 8.dp.toPx()
                    drawRoundRect(lerp(lk.muted, lk.accent, k), Offset(4.dp.toPx() + k * (w - s * 1.4f - 8.dp.toPx()), 4.dp.toPx()), Size(s * 1.4f, s), CornerRadius(2.dp.toPx()))
                }
                else -> {
                    drawRoundRect(lerp(lk.text.copy(alpha = .18f), lk.accent, k), cornerRadius = CornerRadius(h / 2))
                    val knob = Offset(h / 2 + k * (w - h), h / 2)
                    drawCircle(Color.Black.copy(alpha = .18f), h / 2 - 1.5.dp.toPx(), knob + Offset(0f, 1.5.dp.toPx()))
                    drawCircle(Color.White, h / 2 - 2.dp.toPx(), knob)
                }
            }
        }
    }
}

private fun Modifier.toggleable(on: Boolean, enabled: Boolean, role: Role, onChange: (Boolean) -> Unit): Modifier = composed {
    clickable(remember { MutableInteractionSource() }, null, enabled, role = role) { onChange(!on) }.semantics { stateDescription = if (on) "On" else "Off" }
}

// Sliders ----------------------------------------------------------------------------------------------------------

private fun DrawScope.drawSlider(st: Int, lk: Look, frac: Float, origin: Float, vertical: Boolean, hot: Color) {
    val len = if (vertical) size.height else size.width
    val c = (if (vertical) size.width else size.height) / 2
    val pad = 13.dp.toPx()
    fun a(f: Float) = pad + f.coerceIn(0f, 1f) * (len - 2 * pad)
    fun pt(al: Float, cr: Float = c) = if (vertical) Offset(cr, len - al) else Offset(al, cr)
    fun box(a0: Float, a1: Float, half: Float): Rect { val lo = minOf(a0, a1); val hi = maxOf(a0, a1)
        return if (vertical) Rect(c - half, len - hi, c + half, len - lo) else Rect(lo, c - half, hi, c + half) }
    fun rr(color: Color, r: Rect, rad: Float) = drawRoundRect(color, r.topLeft, r.size, CornerRadius(rad))
    val p = a(frac); val o = a(origin)
    when (st) {
        Style.SWISS -> {
            drawLine(lk.line, pt(a(0f)), pt(a(1f)), 1.dp.toPx())
            drawLine(lk.text, pt(o), pt(p), 3.dp.toPx())
            rr(hot, box(p - 2.dp.toPx(), p + 2.dp.toPx(), 10.dp.toPx()), 0f)
        }
        Style.SKEUO -> {
            val slot = box(a(0f) - 5.dp.toPx(), a(1f) + 5.dp.toPx(), 4.dp.toPx())
            drawRoundRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .8f), Color.Black.copy(alpha = .45f)), slot.top, slot.bottom), slot.topLeft, slot.size, CornerRadius(4.dp.toPx()))
            drawRoundRect(Color.White.copy(alpha = .16f), slot.topLeft, slot.size, CornerRadius(4.dp.toPx()), style = Stroke(1f))
            if (o != p) { rr(hot.copy(alpha = .28f), box(o, p, 4.dp.toPx()), 4.dp.toPx()); rr(hot, box(o, p, 2.dp.toPx()), 2.dp.toPx()) }
            val cap = box(p - 12.dp.toPx(), p + 12.dp.toPx(), 10.dp.toPx())
            rr(Color.Black.copy(alpha = .4f), cap.translate(Offset(0f, 2.dp.toPx())), 4.dp.toPx())
            drawRoundRect(if (vertical) Brush.verticalGradient(METAL, cap.top, cap.bottom) else Brush.horizontalGradient(METAL, cap.left, cap.right), cap.topLeft, cap.size, CornerRadius(4.dp.toPx()))
            rr(hot, box(p - 1.dp.toPx(), p + 1.dp.toPx(), 9.dp.toPx()), 1f)
        }
        Style.GRAPHITE -> {
            val n = if (vertical) 21 else 28
            val lo = minOf(origin, frac); val hi = maxOf(origin, frac)
            for (i in 0 until n) {
                val f0 = i / n.toFloat(); val f1 = (i + 1) / n.toFloat(); val mid = (f0 + f1) / 2
                val lit = mid in lo..hi && hi - lo > .5f / n
                if (lit) rr(hot.copy(alpha = .22f), box(a(f0), a(f1), 9.dp.toPx()), 3.dp.toPx())
                rr(if (lit) hot else lk.line, box(a(f0) + 1.dp.toPx(), a(f1) - 1.dp.toPx(), 5.dp.toPx()), 1.dp.toPx())
            }
            rr(lk.text, box(p - 1.5.dp.toPx(), p + 1.5.dp.toPx(), 10.dp.toPx()), 1f)
        }
        Style.MOX -> {
            val pink = Color(0xFFFF5CC8)
            val tr = box(a(0f) - 6.dp.toPx(), a(1f) + 6.dp.toPx(), 6.dp.toPx())
            rr(lk.text.copy(alpha = .08f), tr, 6.dp.toPx())
            val e = if (origin == 0f) a(0f) - 6.dp.toPx() else o
            if (e != p) {
                val fill = box(e, p, 6.dp.toPx())
                rr(hot.copy(alpha = .22f), box(e, p, 10.dp.toPx()), 10.dp.toPx())
                drawRoundRect(Brush.linearGradient(listOf(hot, pink), pt(a(0f)), pt(a(1f))), fill.topLeft, fill.size, CornerRadius(6.dp.toPx()))
            }
            drawCircle(hot.copy(alpha = .3f), 15.dp.toPx(), pt(p))
            drawCircle(Color(0xFF0B0A12), 11.dp.toPx(), pt(p))
            drawCircle(Brush.sweepGradient(listOf(hot, pink, hot), pt(p)), 11.dp.toPx(), pt(p), style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 3.5.dp.toPx(), pt(p))
        }
        else -> {
            val tr = box(a(0f) - 3.dp.toPx(), a(1f) + 3.dp.toPx(), 3.dp.toPx())
            rr(lk.text.copy(alpha = .16f), tr, 3.dp.toPx())
            val e = if (origin == 0f) a(0f) - 3.dp.toPx() else o
            if (e != p) rr(hot, box(e, p, 3.dp.toPx()), 3.dp.toPx())
            drawCircle(Color.Black.copy(alpha = .22f), 13.5.dp.toPx(), pt(p) + Offset(0f, 2.dp.toPx()))
            drawCircle(Brush.verticalGradient(listOf(Color.White, Color(0xFFD9DCE4)), pt(p).y - 13.dp.toPx(), pt(p).y + 13.dp.toPx()), 13.dp.toPx(), pt(p))
            drawCircle(hot.copy(alpha = .35f), 5.dp.toPx(), pt(p))
        }
    }
    // A visible neutral detent makes zero discoverable without adding visual clutter.
    if (origin in 0f..1f) {
        val mark = pt(o)
        if (st == Style.SKEUO) {
            drawCircle(Color.Black.copy(alpha = .30f), 3.2.dp.toPx(), mark)
            drawCircle(Color.White.copy(alpha = .9f), 1.6.dp.toPx(), mark)
        } else {
            val marker = if (st == Style.SWISS) lk.text else lk.muted
            if (vertical) drawLine(marker.copy(alpha = .9f), Offset(c - 5.dp.toPx(), mark.y), Offset(c + 5.dp.toPx(), mark.y), 1.5.dp.toPx())
            else drawLine(marker.copy(alpha = .9f), Offset(mark.x, c - 5.dp.toPx()), Offset(mark.x, c + 5.dp.toPx()), 1.5.dp.toPx())
        }
    }
}

/**
 * Telling a scroll from an adjustment. In portrait a drag along the control ([axis] 0: sideways, also used by
 * knobs) takes it at once, a finger that moves up or down first scrolls the page, and resting briefly takes it
 * too. Vertical faders ([axis] 1) need that brief rest. In landscape every control responds immediately.
 */
private fun Modifier.holdDrag(axis: Int, key1: Any?, key2: Any?, onHeld: () -> Unit, onEnd: () -> Unit = {}, onDrag: (Offset, Offset) -> Unit): Modifier = composed {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = cfg.screenWidthDp > cfg.screenHeightDp
    val held by rememberUpdatedState(onHeld)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    pointerInput(key1, key2, landscape) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!landscape && axis != 2) {
                // null: the finger rested long enough; true: it moved along the control; false: it is scrolling.
                val along = withTimeoutOrNull(Prefs.holdMs.toLong()) {
                    var decided: Boolean? = null
                    while (decided == null) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (c == null || !c.pressed) decided = false
                        else {
                            val d = c.position - down.position
                            if (d.getDistance() > viewConfiguration.touchSlop * .6f) {
                                decided = axis == 0 && kotlin.math.abs(d.x) > kotlin.math.abs(d.y)
                                if (decided == true) c.consume()
                            }
                        }
                    }
                    decided == true
                }
                if (along == false) return@awaitEachGesture
            }
            held()
            if (axis == 2) down.consume()
            try {
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    val moved = c.positionChange()
                    if (moved != Offset.Zero) { drag(c.position, moved); c.consume() }
                }
            } finally { end() }
        }
    }
}

private fun snap(v: Float, step: Float) = if (step > 0f) (v / step).roundToInt() * step else v

/** A soft centre detent: close values settle exactly on the control's neutral/origin point. */
private fun magneticSnap(v: Float, range: ClosedFloatingPointRange<Float>, origin: Float, step: Float): Float {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val threshold = maxOf(span * .018f, if (step > 0f) step * .65f else 0f)
    return (if (origin in range && kotlin.math.abs(v - origin) <= threshold) origin else snap(v, step)).coerceIn(range.start, range.endInclusive)
}

/** Horizontal slider. [origin] is the value the fill starts from (0 for bipolar controls). Double-tap resets to [reset] when given. */
@Composable
fun HSlider(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, modifier: Modifier = Modifier, label: String = "",
            step: Float = 0f, origin: Float = range.start, reset: Float? = null, enabled: Boolean = true, hot: Color? = null) {
    val lk = LocalLook.current
    val cb by rememberUpdatedState(onChange)
    val lastValue = remember { mutableFloatStateOf(value) }
    val windowCfg = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = windowCfg.screenWidthDp > windowCfg.screenHeightDp
    val density = androidx.compose.ui.platform.LocalDensity.current
    var width by remember { mutableFloatStateOf(1f) }
    val vctx = androidx.compose.ui.platform.LocalContext.current
    val span = range.endInclusive - range.start
    fun emit(raw: Float) {
        val next = magneticSnap(raw.coerceIn(range.start, range.endInclusive), range, origin, step)
        // A tick at the neutral point and at every twentieth of the travel.
        val old = lastValue.floatValue
        if (origin in range && old != origin && next == origin) dev.mox.eq.core.Haptics.detent(vctx)
        else if (((old - range.start) / span * 20).toInt() != ((next - range.start) / span * 20).toInt()) dev.mox.eq.core.Haptics.tick(vctx)
        lastValue.floatValue = next
        cb(next)
    }
    fun frac(v: Float) = ((v - range.start) / span).coerceIn(0f, 1f)
    val shown by animateFloatAsState(frac(value), tween(lk.ms(85)), label = "h-slider")
    Canvas(modifier.fillMaxWidth().height(lk.touch).alpha(if (enabled) 1f else .4f)
        .semantics { if (label.isNotEmpty()) contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            setProgress { emit(it); true } }
        .pointerInput(enabled, range, step, landscape) {
            if (!enabled) return@pointerInput
            val tapSets: ((Offset) -> Unit)? = if (!landscape) null else ({ at: Offset ->
                val pad = 13.dp.toPx(); emit(range.start + ((at.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f) * span) })
            detectTapGestures(onTap = tapSets, onDoubleTap = { if (reset != null) cb(reset) })
        }
        .then(if (enabled) Modifier.holdDrag(0, range, step, {}) { pos, _ ->
            val pad = with(density) { 13.dp.toPx() }
            emit(range.start + ((pos.x - pad) / (width - 2 * pad)).coerceIn(0f, 1f) * span)
        } else Modifier)
        .onSizeChanged { width = it.width.toFloat() }) { drawSlider(if (Prefs.sliderStyle < 0) lk.spec.slider else Prefs.sliderStyle, lk, shown, frac(origin), false, hot ?: lk.accent) }
}

/** Vertical fader for equalizer bands. Drag to set, double-tap to reset to [reset]. */
@Composable
fun VFader(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, modifier: Modifier = Modifier, label: String = "",
           step: Float = .5f, reset: Float = 0f, hot: Color? = null) {
    val lk = LocalLook.current
    val cb by rememberUpdatedState(onChange)
    val hctx = androidx.compose.ui.platform.LocalContext.current
    val span = range.endInclusive - range.start
    var last by remember { mutableIntStateOf(value.roundToInt()) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    var height by remember { mutableFloatStateOf(1f) }
    fun frac(v: Float) = ((v - range.start) / span).coerceIn(0f, 1f)
    val shown by animateFloatAsState(frac(value), tween(lk.ms(70)), label = "v-fader")
    Canvas(modifier
        .semantics { contentDescription = label; progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            setProgress { cb(magneticSnap(it.coerceIn(range.start, range.endInclusive), range, if (0f in range) 0f else reset, step)); true } }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { cb(reset) }) }
        .holdDrag(1, range, step, {}) { pos, _ ->
            val pad = with(density) { 13.dp.toPx() }
            val nv = magneticSnap(range.start + (1f - ((pos.y - pad) / (height - 2 * pad)).coerceIn(0f, 1f)) * span, range, if (0f in range) 0f else reset, step)
            cb(nv)
            if (nv.roundToInt() != last) { last = nv.roundToInt(); dev.mox.eq.core.Haptics.tick(hctx) }
        }
        .onSizeChanged { height = it.height.toFloat() }) { drawSlider(if (Prefs.sliderStyle < 0) lk.spec.slider else Prefs.sliderStyle, lk, shown, frac(reset.coerceIn(range.start, range.endInclusive)), true, hot ?: lk.accent) }
}

// Knob -------------------------------------------------------------------------------------------------------------

@Composable
fun Knob(value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, label: String, text: String, modifier: Modifier = Modifier,
         size: Dp = 62.dp, step: Float = .5f, reset: Float = range.start, origin: Float = range.start) {
    val lk = LocalLook.current
    val cb by rememberUpdatedState(onChange)
    val cur by rememberUpdatedState(value)
    val span = range.endInclusive - range.start
    val f = ((value - range.start) / span).coerceIn(0f, 1f)
    val shown by animateFloatAsState(f, tween(lk.ms(90)), label = "mox-knob")
    val of = ((origin - range.start) / span).coerceIn(0f, 1f)
    val needle = if (turning) ((live - range.start) / span).coerceIn(0f, 1f) else shown
    val density = androidx.compose.ui.platform.LocalDensity.current
    val vctx = androidx.compose.ui.platform.LocalContext.current
    var acc by remember { mutableFloatStateOf(value) }
    var turning by remember { mutableStateOf(false) }
    var live by remember { mutableFloatStateOf(value) }
    var dirty by remember { mutableStateOf(false) }
    var sentAt by remember { mutableLongStateOf(0L) }
    // How far the straight-line reading has moved the value while the path was not yet known to be a circle.
    var loose by remember { mutableFloatStateOf(0f) }
    var side by remember { mutableFloatStateOf(1f) }
    val gesture = remember { KnobGesture() }
    val grow by animateFloatAsState(if (turning) 1.12f else 1f, spring(dampingRatio = .72f, stiffness = 520f), label = "knob-grow")
    if (turning) SideEffect { Adjust.label = label; Adjust.value = text }
    DisposableEffect(Unit) { onDispose { if (turning) Adjust.label = null } }
    Column(modifier.zIndex(if (turning) 3f else 0f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.graphicsLayer { scaleX = grow; scaleY = grow }.size(size).onSizeChanged { side = it.width.toFloat() }
            .semantics { contentDescription = label; stateDescription = text; progressBarRangeInfo = ProgressBarRangeInfo(value, range)
                setProgress { cb(magneticSnap(it.coerceIn(range.start, range.endInclusive), range, origin, step)); true } }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { cb(reset) }) }
            .holdDrag(2, range, step, { acc = cur; live = cur; dirty = false; loose = 0f; turning = true; gesture.reset() },
                { if (dirty) cb(live); dirty = false; turning = false; Adjust.label = null }) { pos, d ->
                val centre = Offset(side / 2f, side / 2f)
                val turned = gesture.turn(pos, d, centre, with(density) { 4.dp.toPx() })
                // A round path follows the finger's angle one to one; a straight one goes by distance.
                val delta = if (turned != null) turned / (1.5f * PI.toFloat()) * span
                    else (if (kotlin.math.abs(d.x) > kotlin.math.abs(d.y)) d.x else -d.y) / with(density) { 220.dp.toPx() } * span
                gesture.caughtUp?.let { acc += it / (1.5f * PI.toFloat()) * span - loose }
                val was = acc
                acc = (acc + delta).coerceIn(range.start, range.endInclusive)
                loose = if (turned == null) loose + (acc - was) else 0f
                val next = magneticSnap(acc, range, origin, step)
                if (((next - range.start) / span * 20).toInt() != ((live - range.start) / span * 20).toInt()) dev.mox.eq.core.Haptics.tick(vctx)
                if (next != live) {
                    live = next; dirty = true
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - sentAt >= 40) { sentAt = now; dirty = false; cb(next) }
                }
            }) {
            val r = this.size.minDimension / 2; val ctr = center
            val a0 = 135f; val sweep = 270f
            if (turning) {
                // A soft glow and a slim guide ring just outside the knob: the path the finger can follow.
                val ring = r * 1.3f
                val tl = Offset(ctr.x - ring, ctr.y - ring); val box = Size(ring * 2, ring * 2)
                drawCircle(Brush.radialGradient(listOf(Color.Transparent, lk.accent.copy(alpha = .34f), Color.Transparent), ctr, r * 1.5f), r * 1.5f, ctr)
                drawArc(lk.text.copy(alpha = .16f), a0, sweep, false, tl, box, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                drawArc(lk.accent, a0 + of * sweep, (needle - of) * sweep, false, tl, box, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                val tip = (a0 + needle * sweep) * PI.toFloat() / 180f
                drawCircle(Color.White, 5.dp.toPx(), Offset(ctr.x + cos(tip) * ring, ctr.y + sin(tip) * ring))
            }
            val ang = (a0 + needle * sweep) * PI.toFloat() / 180f
            fun on(rad: Float, a: Float = ang) = Offset(ctr.x + cos(a) * rad, ctr.y + sin(a) * rad)
            val arcTL = Offset(ctr.x - r + 3.dp.toPx(), ctr.y - r + 3.dp.toPx()); val arcS = Size((r - 3.dp.toPx()) * 2, (r - 3.dp.toPx()) * 2)
            when (if (Prefs.knobStyle < 0) lk.spec.knob else Prefs.knobStyle) {
                Style.SWISS -> {
                    drawArc(lk.line, a0, sweep, false, arcTL, arcS, style = Stroke(1.5.dp.toPx()))
                    drawArc(lk.text, a0 + of * sweep, (needle - of) * sweep, false, arcTL, arcS, style = Stroke(3.dp.toPx()))
                    drawLine(lk.accent, ctr, on(r - 3.dp.toPx()), 3.dp.toPx())
                    drawCircle(lk.text, 3.dp.toPx(), ctr)
                }
                Style.SKEUO -> {
                    for (i in 0..10) { val a = (a0 + i * 27f) * PI.toFloat() / 180f
                        drawLine(if (i / 10f <= needle) lk.accent else lk.muted, on(r - 1.dp.toPx(), a), on(r - 5.dp.toPx(), a), 1.5.dp.toPx()) }
                    val kr = r - 9.dp.toPx()
                    drawCircle(Color.Black.copy(alpha = .45f), kr, ctr + Offset(0f, 3.dp.toPx()))
                    drawCircle(Brush.sweepGradient(listOf(Color(0xFFE9EAEC), Color(0xFF8A8E95), Color(0xFFDADCE0), Color(0xFF777B82), Color(0xFFE9EAEC)), ctr), kr, ctr)
                    drawCircle(Brush.radialGradient(listOf(Color(0xFFD0D3D8), Color(0xFF9FA3AA)), ctr - Offset(0f, kr * .3f), kr), kr - 4.dp.toPx(), ctr)
                    drawCircle(Color.Black.copy(alpha = .3f), kr, ctr, style = Stroke(1f))
                    drawLine(Color(0xFF1B1C1F), on(kr * .35f), on(kr - 3.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                }
                Style.GRAPHITE -> {
                    val n = 21
                    for (i in 0 until n) { val t = i / (n - 1f); val lit = t in minOf(of, needle)..maxOf(of, needle)
                        drawArc(if (lit) lk.accent else lk.line, a0 + t * sweep - 4f, 8f, false, arcTL, arcS, style = Stroke(4.dp.toPx())) }
                    val kr = r - 11.dp.toPx()
                    drawCircle(lk.panel.darker(.25f), kr, ctr); drawCircle(lk.line, kr, ctr, style = Stroke(1.dp.toPx()))
                    drawLine(lk.text, on(kr * .45f), on(kr - 2.dp.toPx()), 2.dp.toPx())
                }
                Style.MOX -> {
                    val pink = Color(0xFFFF5CC8)
                    drawArc(lk.text.copy(alpha = .08f), a0, sweep, false, arcTL, arcS, style = Stroke(8.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(lk.accent.copy(alpha = .25f), a0 + of * sweep, (needle - of) * sweep, false, arcTL, arcS, style = Stroke(13.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(Brush.linearGradient(listOf(lk.accent, pink)), a0 + of * sweep, (needle - of) * sweep, false, arcTL, arcS, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    val kr = r - 12.dp.toPx()
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF2A2740), Color(0xFF0B0A12)), ctr - Offset(0f, kr * .35f), kr * 1.4f), kr, ctr)
                    drawCircle(Brush.sweepGradient(listOf(lk.accent.copy(alpha = .7f), pink.copy(alpha = .15f), lk.accent.copy(alpha = .7f)), ctr), kr, ctr, style = Stroke(1.5.dp.toPx()))
                    drawCircle(pink.copy(alpha = .35f), 7.dp.toPx(), on(kr - 8.dp.toPx()))
                    drawCircle(Color.White, 3.5.dp.toPx(), on(kr - 8.dp.toPx()))
                }
                else -> {
                    drawArc(lk.text.copy(alpha = .14f), a0, sweep, false, arcTL, arcS, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(lk.accent, a0 + of * sweep, (needle - of) * sweep, false, arcTL, arcS, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    val kr = r - 11.dp.toPx()
                    drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = .35f), Color.White.copy(alpha = .06f)), ctr.y - kr, ctr.y + kr), kr, ctr)
                    drawCircle(Color.White.copy(alpha = .4f), kr, ctr, style = Stroke(1f))
                    drawCircle(Color.White, 3.dp.toPx(), on(kr - 7.dp.toPx()))
                }
            }
        }
        T(if (turning) " " else text, size = 12, mono = true, maxLines = 1)
        T(label, size = 10, color = lk.muted, caps = true, maxLines = 1)
    }
}

// Rows -------------------------------------------------------------------------------------------------------------

@Composable
fun InfoRow(label: String, value: String, valueColor: Color = LocalLook.current.text) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        T(label, Modifier.weight(1f), size = 13, color = LocalLook.current.muted)
        T(value, Modifier.weight(1f), size = 13, color = valueColor, align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
fun ToggleRow(label: String, on: Boolean, sub: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { T(label, size = 14); if (sub != null) T(sub, size = 12, color = LocalLook.current.muted) }
        MoxSwitch(on, onChange, enabled = enabled, label = label)
    }
}

@Composable
fun SliderRow(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, step: Float = 0f, origin: Float = range.start,
              reset: Float? = null, sub: String? = null, tag: String? = null, enabled: Boolean = true, hot: Color? = null, onChange: (Float) -> Unit) {
    val lk = LocalLook.current
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(label, Modifier.weight(1f), size = 14, maxLines = 3)
            T(valueText, size = 13, mono = true, color = hot ?: lk.text, maxLines = 1)
        }
        if (tag != null) T(tag, size = 9, color = lk.muted, caps = true, mono = true)
        HSlider(value, range, onChange, label = label, step = step, origin = origin, reset = reset, enabled = enabled, hot = hot)
        if (sub != null) T(sub, size = 11, color = lk.muted)
    }
}

@Composable
fun Segmented(options: List<String>, sel: Int, modifier: Modifier = Modifier, onSel: (Int) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> Chip(o, i == sel) { onSel(i) } }
    }
}

@Composable
fun Note(text: String, color: Color = LocalLook.current.muted) = T(text, size = 12, color = color)

@Composable
fun Banner(text: String, color: Color = Warn, action: String? = null, onAction: () -> Unit = {}) {
    val lk = LocalLook.current
    Row(Modifier.fillMaxWidth().tile(color.copy(alpha = .14f), lk.radius.coerceAtMost(14.dp)).border(1.dp, color.copy(alpha = .6f), RoundedCornerShape(lk.radius.coerceAtMost(14.dp))).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        T(text, Modifier.weight(1f), size = 13)
        if (action != null) Link(action, onClick = onAction)
    }
}

/** A warning with a badge drawn to suit the theme: a block, a lamp, a triangle, a drop or a bolt. */
@Composable
fun LimitBadge(text: String) {
    val lk = LocalLook.current
    val style = lk.spec.card
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(if (style == Style.SWISS) 0.dp else if (style == Style.GRAPHITE) 3.dp else 14.dp)
    Row(Modifier.fillMaxWidth().tile(Warn.copy(alpha = .10f), if (style == Style.SWISS) 0.dp else if (style == Style.GRAPHITE) 3.dp else 14.dp).border(1.dp, Warn.copy(alpha = .45f), shape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(24.dp)) {
            val w = size.width; val mid = center
            val ink = Color(0xFF111111)
            when (style) {
                Style.SWISS -> drawRect(lk.accent)
                Style.SKEUO -> { drawCircle(Warn.copy(alpha = .35f), w / 2); drawCircle(Brush.radialGradient(listOf(Color.White, Warn, Warn.darker(.35f)), mid - Offset(w * .1f, w * .1f), w * .4f), w * .33f) }
                Style.GRAPHITE -> drawPath(Path().apply { moveTo(w / 2, 1f); lineTo(w - 1f, w - 2f); lineTo(1f, w - 2f); close() }, Warn)
                Style.GLASS -> { drawCircle(lk.accent.copy(alpha = .3f), w / 2); drawCircle(Color.White.copy(alpha = .6f), w / 2, style = Stroke(1.dp.toPx())) }
                else -> drawCircle(Brush.linearGradient(listOf(lk.accent, Color(0xFFFF5CC8))), w / 2)
            }
            val mark = if (style == Style.SWISS || style == Style.GLASS || style == Style.MOX) Color.White else ink
            if (style == Style.MOX) drawPath(Path().apply { moveTo(w * .56f, w * .14f); lineTo(w * .30f, w * .55f); lineTo(w * .48f, w * .55f); lineTo(w * .42f, w * .86f); lineTo(w * .72f, w * .42f); lineTo(w * .52f, w * .42f); close() }, mark)
            else if (style != Style.SKEUO) {
                drawLine(mark, Offset(w / 2, w * .34f), Offset(w / 2, w * .62f), 2.5.dp.toPx(), StrokeCap.Round)
                drawCircle(mark, 1.6.dp.toPx(), Offset(w / 2, w * .77f))
            }
        }
        Spacer(Modifier.width(10.dp))
        T(text, Modifier.weight(1f), size = 12)
    }
}

const val KEY_PREV = 0
const val KEY_NEXT = 1
const val KEY_UNDO = 2
const val KEY_REDO = 3

/** A small key with a clear icon. Always the same size; it sinks a little while pressed. */
@Composable
fun IconKey(kind: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val lk = LocalLook.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val style = lk.spec.button
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(if (style == Style.SWISS) 0.dp else if (style == Style.GRAPHITE) 8.dp else 22.dp)
    val face = if (style == Style.GLASS) Modifier.lightGlass(shape, lk.spec.dark)
        else Modifier.background(lk.text.copy(alpha = .08f), shape).border(1.dp, lk.text.copy(alpha = if (style == Style.SWISS) .55f else .18f), shape)
    val name = listOf("Previous preset", "Next preset", "Undo", "Redo")[kind]
    val touch = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    val sink by animateFloatAsState(if (held) .86f else 1f, spring(dampingRatio = .55f, stiffness = 900f), label = "key")
    // The Material "undo" arrow on a 24 unit grid; redo is its mirror image.
    val arrow = remember { androidx.compose.ui.graphics.vector.PathParser().parsePathString(
        "M12.5,8c-2.65,0 -5.05,0.99 -6.9,2.6L2,7v9h9l-3.62,-3.62c1.39,-1.16 3.16,-1.88 5.12,-1.88c3.54,0 6.55,2.31 7.6,5.5l2.37,-0.78C21.08,11.03 17.15,8 12.5,8z").toPath() }
    val drawKey = kind == KEY_UNDO || kind == KEY_REDO
    Canvas(Modifier.size(44.dp).then(if (drawKey) Modifier.onGloballyPositioned { Draw.keys[kind] = it.boundsInRoot() } else Modifier)
        .graphicsLayer { scaleX = sink; scaleY = sink }.then(face).semantics { contentDescription = name }
        .clickable(touch, indication = null, enabled = enabled, role = Role.Button) { dev.mox.eq.core.Haptics.click(ctx); onClick() }) {
        val ink = lk.text.copy(alpha = if (enabled) 1f else .28f)
        val cx = size.width / 2; val cy = size.height / 2
        if (drawKey) {
            val unit = 22.dp.toPx() / 24f
            translate(cx - 12f * unit, cy - 12.2f * unit) {
                scale(unit, unit, pivot = Offset.Zero) {
                    if (kind == KEY_REDO) scale(-1f, 1f, pivot = Offset(12f, 12f)) { drawPath(arrow, ink) } else drawPath(arrow, ink)
                }
            }
        } else {
            val u = 1.dp.toPx(); val w = 2.4.dp.toPx(); val m = if (kind == KEY_PREV) 1f else -1f
            drawLine(ink, Offset(cx + 3f * u * m, cy - 7f * u), Offset(cx - 4f * u * m, cy), w, StrokeCap.Round)
            drawLine(ink, Offset(cx - 4f * u * m, cy), Offset(cx + 3f * u * m, cy + 7f * u), w, StrokeCap.Round)
        }
    }
}

/** A bookmark ribbon: tap to pin something to the front. Outlined until chosen, then filled. */
@Composable
fun PinButton(on: Boolean, label: String, tint: Color = LocalLook.current.text, size: androidx.compose.ui.unit.Dp = 40.dp, onClick: () -> Unit) {
    val lk = LocalLook.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val drop by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = .45f, stiffness = 500f), label = "pin")
    Canvas(Modifier.size(size).semantics { contentDescription = label }
        .clickable(role = Role.Button) { dev.mox.eq.core.Haptics.click(ctx); onClick() }) {
        val u = this.size.width / 40f
        val ribbon = Path().apply {
            moveTo(13f * u, 9f * u); lineTo(27f * u, 9f * u); lineTo(27f * u, (29f + 2f * drop) * u)
            lineTo(20f * u, (24f + drop) * u); lineTo(13f * u, (29f + 2f * drop) * u); close()
        }
        if (on) drawPath(ribbon, lk.accent) else drawPath(ribbon, tint.copy(alpha = .7f), style = Stroke(1.8f * u))
    }
}

/**
 * Tells a circling finger from a straight one. The direction of travel is watched over short pieces of path:
 * turning steadily one way means circling; a run of straight pieces, or turning right back, means a straight drag.
 * Both ways only ever add to the value, so switching between them never makes it jump.
 */
internal class KnobGesture {
    private var piece = Offset.Zero
    private var heading: Float? = null
    private var turning = 0f
    private var straight = 0
    private var circling = false
    private var swept = 0f
    /** Set only on the step where a circle is first recognised: the angle already travelled before it. */
    var caughtUp: Float? = null
        private set

    fun reset() { piece = Offset.Zero; heading = null; turning = 0f; straight = 0; circling = false; swept = 0f; caughtUp = null }

    private fun wrap(a: Float): Float = if (a > PI.toFloat()) a - 2f * PI.toFloat() else if (a < -PI.toFloat()) a + 2f * PI.toFloat() else a

    /** The angle moved round [centre] by this step if the finger is circling, otherwise null. */
    fun turn(position: Offset, step: Offset, centre: Offset, pieceLength: Float): Float? {
        val wasCircling = circling
        caughtUp = null
        piece += step
        if (piece.getDistance() >= pieceLength) {
            val now = kotlin.math.atan2(piece.y, piece.x)
            heading?.let { last ->
                val change = wrap(now - last)
                if (kotlin.math.abs(change) > 2.8f && !circling) { turning = 0f; straight = 0 }
                else {
                    turning = turning * .95f + change
                    straight = if (kotlin.math.abs(change) < .045f) straight + 1 else 0
                    val arm = position - centre
                    val tangent = if (arm.getDistance() > centre.x * .3f && step.getDistance() > 0f)
                        kotlin.math.abs(arm.x * step.y - arm.y * step.x) / (arm.getDistance() * step.getDistance()) else 0f
                    if (kotlin.math.abs(turning) > .16f && tangent > .7f) circling = true
                    if (straight >= 12) { circling = false; turning = 0f }
                }
            }
            heading = now
            piece = Offset.Zero
        }
        val arm = position - centre
        val before = position - step - centre
        // Too near the middle, an angle means nothing.
        val angle = if (arm.getDistance() < centre.x * .25f) 0f
            else wrap(kotlin.math.atan2(arm.y, arm.x) - kotlin.math.atan2(before.y, before.x))
        if (!circling) { swept += angle; return null }
        if (!wasCircling) caughtUp = swept
        swept = 0f
        return angle
    }
}

/** A card rising into place as its page opens. */
private fun Modifier.settleIn(): Modifier = composed {
    if (Prefs.reduceMotion) return@composed this
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = .78f, stiffness = 260f)) }
    graphicsLayer { val v = progress.value; alpha = v.coerceIn(0f, 1f); translationY = (1f - v) * 26.dp.toPx(); scaleX = .97f + .03f * v; scaleY = .97f + .03f * v }
}
