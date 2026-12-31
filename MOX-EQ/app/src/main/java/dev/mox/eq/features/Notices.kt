package dev.mox.eq.features

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import dev.mox.eq.core.*
import dev.mox.eq.engine.CaptureEngine
import dev.mox.eq.engine.SystemEngine
import dev.mox.eq.ui.*
import kotlinx.coroutines.delay

private class Notice(val key: String, val level: Int, val text: String, val action: String? = null, val run: () -> Unit = {})

@Composable
private fun currentNotices(): List<Notice> {
    val rev = AudioState.revision
    val peak = remember(rev) { AudioState.peakDb() }
    if (!AudioState.on) return emptyList()   // the power switch itself draws attention instead
    val speaker = Profiles.routeKind == 0
    // 0 slight (green), 1 noticeable (yellow), 2 strong (red)
    fun grade(v: Float, low: Float, high: Float) = if (v <= low) 0 else if (v <= high) 1 else 2
    return buildList {
        if (AudioState.g("limiter") == 0f && peak > .5f) add(Notice("clip", grade(peak, 3f, 9f), "${"%.1f".format(peak)} dB over full scale with the limiter off, so it may distort."))
        val bass = AudioState.gains.indices.filter { AudioState.freqs[it] < 150f }.maxOfOrNull { AudioState.gains[it] } ?: 0f
        if (speaker && AudioState.g("protect") > 0f && (bass > 0f || Fx.all.any { it.group == "Bass" && isOn(it) }))
            add(Notice("protect", grade(bass, 3f, 8f), "Speaker protection is trimming bass on the phone speaker."))
        if (speaker && AudioState.g("virt") > 0f) add(Notice("virt", 0, "Virtualizer does little on the phone speaker. Use headphones."))
        if (CaptureEngine.running && !CaptureEngine.monitor && SystemEngine.muted == 0) add(Notice("double", 1, "The original sound is playing over the processed one, so effects sound weaker."))
        val boost = AudioState.g("boost")
        if (Prefs.safeVolume && boost > 6f) add(Notice("loud", grade(boost, 6f, 9f), "A boost this high at high volume can damage hearing and speakers."))
    }
}

/**
 * Warnings as small icons in a strip of fixed height, so nothing on the page ever moves because of them.
 * The words appear in a bubble over the page: by itself for two seconds the first time, afterwards on a tap.
 */
@Composable
fun NoticeStrip(modifier: Modifier = Modifier) {
    val lk = LocalLook.current
    val notices = currentNotices()
    var open by remember { mutableStateOf<String?>(null) }
    var automatic by remember { mutableStateOf(false) }
    val keys = notices.joinToString(",") { it.key }
    LaunchedEffect(keys) {
        val fresh = notices.firstOrNull { it.key !in Prefs.seenNotices.split(",") } ?: return@LaunchedEffect
        delay(350)   // wait until a knob that caused it has settled
        Prefs.seenNotices = Prefs.seenNotices + "," + fresh.key
        open = fresh.key; automatic = true
        delay(2000)
        if (automatic) open = null
    }
    val ctx = LocalContext.current
    val density = LocalDensity.current
    Row(modifier.height(26.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        notices.forEach { n ->
            val tone = when (n.level) { 0 -> Ok; 1 -> Warn; else -> Bad }
            val shape = RoundedCornerShape(if (lk.style == Style.SWISS) 0.dp else 7.dp)
            Box {
                Canvas(Modifier.size(22.dp).background(tone.copy(alpha = .16f), shape).border(1.dp, tone.copy(alpha = .8f), shape)
                    .semantics { contentDescription = n.text }.tap { Haptics.click(ctx); automatic = false; open = if (open == n.key) null else n.key }) {
                    val u = size.width / 22f; val w = 1.8f * u
                    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(tone, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), w, StrokeCap.Round)
                    when (n.key) {
                        "protect", "loud" -> { // a loudspeaker
                            drawPath(Path().apply { moveTo(5f * u, 9f * u); lineTo(8f * u, 9f * u); lineTo(12f * u, 5.5f * u); lineTo(12f * u, 16.5f * u); lineTo(8f * u, 13f * u); lineTo(5f * u, 13f * u); close() }, tone)
                            line(15f, 8.5f, 16.5f, 11f); line(16.5f, 11f, 15f, 13.5f)
                        }
                        "virt" -> { // headphones
                            drawArc(tone, 180f, 180f, false, Offset(5f * u, 5f * u), Size(12f * u, 13f * u), style = Stroke(w))
                            line(6f, 12f, 6f, 16f); line(16f, 12f, 16f, 16f)
                        }
                        "double" -> { drawCircle(tone, 4.5f * u, Offset(9f * u, 11f * u), style = Stroke(w)); drawCircle(tone, 4.5f * u, Offset(13f * u, 11f * u), style = Stroke(w)) }
                        else -> { line(11f, 6f, 11f, 12.5f); drawCircle(tone, 1.3f * u, Offset(11f * u, 16f * u)) }
                    }
                }
                if (open == n.key) Popup(offset = IntOffset(0, with(density) { 25.dp.roundToPx() }), onDismissRequest = { open = null }) {
                    Column {
                        // The pointer: it shows which box the words belong to.
                        Canvas(Modifier.padding(start = 4.dp).size(14.dp, 8.dp)) {
                            drawPath(Path().apply { moveTo(0f, size.height); lineTo(size.width / 2, 0f); lineTo(size.width, size.height); close() }, lk.panel.copy(alpha = 1f))
                            drawLine(tone, Offset(0f, size.height), Offset(size.width / 2, 0f), 1.5.dp.toPx())
                            drawLine(tone, Offset(size.width / 2, 0f), Offset(size.width, size.height), 1.5.dp.toPx())
                        }
                        val bubble = RoundedCornerShape(14.dp)
                        Column(Modifier.widthIn(max = 280.dp).shadow(14.dp, bubble).background(lk.panel.copy(alpha = 1f), bubble)
                            .border(1.dp, tone.copy(alpha = .7f), bubble).padding(horizontal = 14.dp, vertical = 10.dp)) {
                            T(n.text, size = 12, color = lk.text)
                        }
                    }
                }
            }
        }
    }
}
