package dev.mox.eq.features

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.ui.*
import java.io.File
import java.util.UUID

@Composable
private fun ColorEditor(label: String, argb: Int, swatches: List<Long>, onChange: (Int) -> Unit) {
    val lk = LocalLook.current
    var open by remember { mutableStateOf(false) }
    val hsv = remember(argb) { FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) } }
    fun set(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) = onChange(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(28.dp).background(Color(argb), CircleShape).border(1.dp, lk.muted, CircleShape))
            T(label, Modifier.weight(1f), size = 14)
            T("#%06X".format(argb and 0xFFFFFF), Modifier.tap { Ui.input("$label (hex RRGGBB)", "%06X".format(argb and 0xFFFFFF)) { s ->
                val v = s.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16); if (v == null) Ui.say("Enter six hex digits, like 3DDC84") else onChange(v or (0xFF shl 24)) } }.padding(8.dp), size = 12, mono = true, color = lk.muted)
            Link(if (open) "Done" else "Adjust") { open = !open }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { swatches.forEach { c ->
            Box(Modifier.size(30.dp).background(Color(c.toInt()), CircleShape).border(if (c.toInt() == argb) 2.dp else 1.dp, if (c.toInt() == argb) lk.text else lk.line, CircleShape).tap { onChange(c.toInt()) }) } }
        if (open) {
            SliderRow("Hue", "${hsv[0].toInt()}\u00B0", hsv[0], 0f..360f, step = 1f) { set(h = it) }
            SliderRow("Saturation", "${(hsv[1] * 100).toInt()}%", hsv[1], 0f..1f) { set(s = it) }
            SliderRow("Brightness", "${(hsv[2] * 100).toInt()}%", hsv[2], 0f..1f) { set(v = it) }
        }
    }
}

private val ACCENTS = listOf(0xFFE2231A, 0xFFFFA62B, 0xFF3DDC84, 0xFF5EC8FF, 0xFF9B7BFF, 0xFFF050C8, 0xFFFFFFFF, 0xFF111111)

@Composable
fun ThemeStudio() {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf(Themes.active) }
    var original by remember { mutableStateOf(Themes.active) }
    val save = rememberSaveText()
    val open = rememberOpenText { t -> Themes.import(t)?.let { Themes.select(it.id); d = it; original = it; Ui.say("Theme imported and applied") } ?: run { Ui.info = "Import failed" to "This is not a valid MOX-EQ theme file (.moxtheme)." } }
    val wall = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) try {
            val name = UUID.randomUUID().toString() + ".img"
            val f = File(Themes.wallpaperDir, name)
            ctx.contentResolver.openInputStream(u)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            if (f.length() > 25_000_000L || android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { android.graphics.BitmapFactory.decodeFile(f.path, it) }.outWidth <= 0) { f.delete(); Ui.say("That file is not a usable image") }
            else d = d.copy(wallpaper = name)
        } catch (e: Exception) { Ui.say("Could not read that image") }
    }
    val dirty = d != original
    // Draft changes are reflected by the entire app (including dialogs and sheets), not only this preview card.
    SideEffect { Themes.preview(d) }
    DisposableEffect(Unit) { onDispose { Themes.clearPreview() } }
    Screen {
        Panel(title = "Themes") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Themes.all.forEach { t -> Chip(t.name, Prefs.themeId == t.id && !dirty) { Themes.select(t.id); d = Themes.active; original = Themes.active } }
            }
            Note("Four built-in identities and your own themes. Pick one, or change anything below and save it as your own.")
        }
        // Live preview of the draft, rendered with the draft's own look.
        MoxTheme(d) {
            val p = LocalLook.current
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.bg).border(1.dp, LocalLook.current.line, RoundedCornerShape(12.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                T("Preview", size = 11, color = p.muted, caps = true)
                var sv by remember { mutableFloatStateOf(3f) }; var sw by remember { mutableStateOf(true) }; var kv by remember { mutableFloatStateOf(-2f) }
                Panel(title = d.name) {
                    T("MOX Crystal", size = 24)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Knob(kv, -12f..12f, { kv = it }, "Bass", kv.db(), reset = 0f, origin = 0f)
                        Column(Modifier.weight(1f)) { SliderRow("Treble", "${sv.db()} dB", sv, -12f..12f, step = .5f, origin = 0f) { sv = it } }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn("Primary", primary = true) {}; Btn("Button") {}; Chip("Chip", sw) { sw = !sw }; MoxSwitch(sw, { sw = it }, label = "Preview switch")
                    }
                }
            }
        }
        Panel(title = "Identity") {
            Row(verticalAlignment = Alignment.CenterVertically) { T(d.name, Modifier.weight(1f), size = 16); Link("Rename") { Ui.input("Theme name", d.name) { if (it.isNotBlank()) d = d.copy(name = PresetCodec.cleanName(it)) } } }
            T("Base style", size = 11, color = LocalLook.current.muted, caps = true)
            Segmented(Style.labels, d.style) { s -> val pal = Themes.palette(s, d.dark); val b = Themes.builtins[s]
                d = d.copy(style = s, background = pal[0], surface = pal[1], text = pal[2], accent = b.accent, button = s, slider = s, knob = s, card = s, radius = b.radius, font = b.font) }
            ToggleRow("Dark mode", d.dark, sub = "Switches background, surface and text to the style's dark or light palette.") { d = d.withMode(it) }
        }
        Panel(title = "Colours") {
            ColorEditor("Accent", d.accent, ACCENTS) { d = d.copy(accent = it) }
            val pal = Themes.palette(d.style, d.dark)
            ColorEditor("Background", d.background, listOf(pal[0].toLong() and 0xFFFFFFFFL, 0xFF000000, 0xFF101214, 0xFF1D2330, 0xFFEFEDE6, 0xFFFFFFFF)) { d = d.copy(background = it) }
            ColorEditor("Surface", d.surface, listOf(pal[1].toLong() and 0xFFFFFFFFL, 0xFF171717, 0xFF22262B, 0xFF3A3D43, 0xFFF1F1EE, 0xFFFFFFFF)) { d = d.copy(surface = it) }
            ColorEditor("Text", d.text, listOf(pal[2].toLong() and 0xFFFFFFFFL, 0xFFFFFFFF, 0xFFD9DDE0, 0xFF0A0A0A, 0xFF2B2B2B)) { d = d.copy(text = it) }
        }
        Panel(title = "Typography") {
            Segmented(FONT_LABELS, d.font) { d = d.copy(font = it) }
            SliderRow("Font size", "${(d.fontScale * 100).toInt()}%", d.fontScale, .8f..1.4f, step = .05f, reset = 1f) { d = d.copy(fontScale = it) }
        }
        Panel(title = "Shape and controls") {
            SliderRow("Corner radius", "${d.radius.toInt()} dp", d.radius, 0f..32f, step = 1f) { d = d.copy(radius = it) }
            T("Buttons", size = 11, color = LocalLook.current.muted, caps = true); Segmented(Style.short, d.button) { d = d.copy(button = it) }
            T("Sliders and faders", size = 11, color = LocalLook.current.muted, caps = true); Segmented(Style.short, d.slider) { d = d.copy(slider = it) }
            T("Knobs", size = 11, color = LocalLook.current.muted, caps = true); Segmented(Style.short, d.knob) { d = d.copy(knob = it) }
            T("Cards", size = 11, color = LocalLook.current.muted, caps = true); Segmented(Style.short, d.card) { d = d.copy(card = it) }
        }
        Panel(title = "Motion and wallpaper") {
            SliderRow("Animation intensity", "${(d.motion * 100).toInt()}%", d.motion, 0f..1f, step = .05f, sub = "0% turns transitions off. Audio processing is never animated.") { d = d.copy(motion = it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(if (d.wallpaper.isEmpty()) "Choose wallpaper" else "Change wallpaper") { wall.launch(arrayOf("image/*")) }
                if (d.wallpaper.isNotEmpty()) Btn("Remove wallpaper") { d = d.copy(wallpaper = "") }
            }
            SliderRow("Wallpaper blur", "${(d.blur * 100).toInt()}%", d.blur, 0f..1f, step = .05f, enabled = Build.VERSION.SDK_INT >= 31 && d.wallpaper.isNotEmpty(),
                sub = if (Build.VERSION.SDK_INT < 31) "Blur needs Android 12 or newer; on this device the wallpaper is shown sharp." else if (d.wallpaper.isEmpty()) "Blur applies to the wallpaper. Choose one first." else null) { d = d.copy(blur = it) }
            Note("The image is copied into the app's private storage. It is not included in exported theme files.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!d.builtin) Btn("Save changes", primary = true, enabled = dirty) { val s = Themes.put(d); Themes.select(s.id); d = Themes.active; original = Themes.active; Ui.say("Theme saved") }
            Btn("Save as new theme", primary = d.builtin, enabled = dirty || d.builtin) { Ui.input("Theme name", if (d.builtin) "My " + d.name else d.name + " 2") { n ->
                if (n.isNotBlank()) { val s = Themes.put(d.copy(id = "", builtin = true, name = n)); Themes.select(s.id); d = Themes.active; original = Themes.active; Ui.say("Theme saved and applied") } } }
            if (dirty) Btn("Discard changes") { d = original }
            Btn("Export") { save(d.name.replace(Regex("[^A-Za-z0-9 _-]"), "").ifEmpty { "theme" } + ".moxtheme", Themes.encode(d).toString(2)) }
            Btn("Share") { shareText(ctx, d.name.replace(Regex("[^A-Za-z0-9 _-]"), "").ifEmpty { "theme" } + ".moxtheme", Themes.encode(d).toString(2)) }
            Btn("Import") { open() }
            if (!d.builtin && Themes.custom.any { it.id == d.id }) Btn("Delete theme") { Ui.ask("Delete theme \"${d.name}\"?", yes = "Delete") { Themes.delete(d.id); d = Themes.active; original = Themes.active } }
        }
    }
}
