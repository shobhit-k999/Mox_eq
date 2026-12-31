package dev.mox.eq.features

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.ui.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fileName(s: String) = s.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "preset" }

private fun report(r: ImportResult) {
    if (r.error != null) Ui.info = "Import failed" to "This file was not imported: ${r.error}."
    else if (r.warnings.isNotEmpty()) Ui.info = "Imported ${r.presets.size} preset(s)" to "Some values were adjusted to stay in safe ranges:\n\n" + r.warnings.take(12).joinToString("\n")
    else Ui.say("Imported ${r.presets.size} preset(s). Tap one to use it.")
}

@Composable
fun PresetsScreen() {
    val lk = LocalLook.current
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("All") }
    var open by remember { mutableStateOf<String?>(null) }
    val save = rememberSaveText()
    val all = PresetStore.list
    val cats = listOf("All", "Favorites", PresetCodec.SIGNATURE) + all.map { it.category }.distinct().filter { it != PresetCodec.SIGNATURE }
    val shown = all.filter { (cat == "All" || (cat == "Favorites" && it.favorite) || it.category == cat) && (q.isBlank() || it.name.contains(q.trim(), true) || it.category.contains(q.trim(), true)) }
    Panes(leftWeight = .7f, left = {
        OutlinedTextField(q, { q = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { T("Search presets", color = lk.muted) })
        if (window().wide) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { cats.forEach { c -> Chip(c, cat == c) { cat = c } } }
        else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { cats.forEach { c -> Chip(c, cat == c) { cat = c } } }
    }, right = {
        Panel(title = "${shown.size} preset${if (shown.size == 1) "" else "s"}") {
            if (shown.isEmpty()) Note(if (cat == "Favorites") "No favourites yet. Tap the bookmark next to a preset." else "Nothing matches.")
            shown.forEach { p ->
                val active = AudioState.presetId == p.id
                Column(Modifier.fillMaxWidth().drawBehind { drawLine(lk.line, Offset(0f, size.height), Offset(size.width, size.height), 1f) }.padding(bottom = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PinButton(p.favorite, if (p.favorite) "Remove ${p.name} from favourites" else "Add ${p.name} to favourites") { PresetStore.toggleFavorite(p.id) }
                        Column(Modifier.weight(1f).tap { AudioState.applyPreset(p) }.padding(vertical = 8.dp)) {
                            T(p.name, size = 16, weight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) lk.accent else lk.text, maxLines = 1)
                            T(p.category + "  ·  ${p.config.freqs.size} bands" + (if (p.config.filters.isNotEmpty()) "  ·  ${p.config.filters.size} filter${if (p.config.filters.size == 1) "" else "s"}" else "") +
                                (if (active) (if (AudioState.edited) "  ·  active, edited" else "  ·  active") else ""), size = 11, color = lk.muted, maxLines = 1)
                        }
                        Link(if (open == p.id) "Close" else "More", color = lk.muted) { open = if (open == p.id) null else p.id }
                    }
                    if (open == p.id) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Apply", false) { AudioState.applyPreset(p) }
                        Chip("Duplicate", false) { PresetStore.duplicate(p.id)?.let { Ui.say("Created ${it.name}") } }
                        if (!p.builtin) {
                            Chip("Rename", false) { Ui.input("Rename preset", p.name) { PresetStore.rename(p.id, it) } }
                            Chip("Category", false) { val o = PresetCodec.categories + PresetCodec.USER + "New category\u2026"
                                Ui.choose("Category", o) { i -> if (i == o.lastIndex) Ui.input("New category") { PresetStore.setCategory(p.id, it) } else PresetStore.setCategory(p.id, o[i]) } }
                            Chip("Overwrite with current", false) { Ui.ask("Overwrite \"${p.name}\" with the current sound?") { PresetStore.update(p.id) } }
                        }
                        Chip("Export", false) { save(fileName(p.name) + ".moxeq", PresetCodec.encode(p).toString(2)) }
                        Chip("Share", false) { shareText(ctx, fileName(p.name) + ".moxeq", PresetCodec.encode(p).toString(2)) }
                        if (!p.builtin) Chip("Delete", false) { Ui.ask("Delete \"${p.name}\"?", "This cannot be undone, except from a backup.", "Delete") { PresetStore.delete(p.id); open = null } }
                        if (p.builtin) Note("Built-in presets cannot be changed. Duplicate one to edit it.")
                    }
                }
            }
        }
        LibraryPanel()
        BackupPanel()
    })
}

@Composable
fun LibraryPanel() {
    val ctx = LocalContext.current
    val save = rememberSaveText()
    val open = rememberOpenText { report(PresetStore.import(it)) }
    Panel(title = "Library") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Save current sound", primary = true) { Ui.input("Preset name", "My preset") { if (it.isNotBlank()) { PresetStore.saveCurrent(it); Ui.say("Preset saved") } } }
            Btn("Import file") { open() }
            Btn("Export my presets", enabled = PresetStore.user.isNotEmpty()) { save("mox-presets.moxeq", PresetCodec.encodeLibrary(PresetStore.user).toString(2)) }
            Btn("Share my presets", enabled = PresetStore.user.isNotEmpty()) { shareText(ctx, "mox-presets.moxeq", PresetCodec.encodeLibrary(PresetStore.user).toString(2)) }
            Btn("Restore defaults") { Ui.ask("Restore the default library?", "Your ${PresetStore.user.size} own preset(s) and favourites are removed. A local backup is made first.", "Restore") {
                Backup.local("before restoring defaults"); PresetStore.restoreDefaults() } }
        }
        Note("Imports are checked before anything is added: wrong files are rejected, out-of-range values are clamped, and a file can never switch the limiter off. Imported presets are added to the library, not applied. Version 1 text presets from older MOX-EQ builds are accepted.")
    }
}

@Composable
fun BackupPanel() {
    val ctx = LocalContext.current
    val save = rememberSaveText()
    val open = rememberOpenText { t -> Ui.ask("Restore this configuration?", "Presets, device profiles, automation rules, themes and settings are replaced. Your current setup is saved as a local backup first.", "Restore") {
        Backup.restore(t)?.let { Ui.info = "Restore failed" to "Nothing was changed: $it." } ?: Ui.say("Configuration restored") } }
    val f = remember { SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()) }
    LaunchedEffect(Unit) { Backup.refresh() }
    Panel(title = "Backup and restore") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Back up now") { if (Backup.local("manual") != null) Ui.say("Backup created") }
            Btn("Export configuration") { save("mox-eq-backup.json", Backup.bundle().toString(2)) }
            Btn("Share configuration") { shareText(ctx, "mox-eq-backup.json", Backup.bundle().toString(2)) }
            Btn("Import configuration") { open() }
        }
        ToggleRow("Daily automatic backup", Prefs.autoBackup, sub = if (Prefs.lastBackup > 0) "Last backup: " + f.format(Date(Prefs.lastBackup)) else "No backup yet") { Prefs.autoBackup = it }
        Backup.files.forEach { n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(n.removePrefix("backup-").removeSuffix(".json"), Modifier.weight(1f), size = 13, mono = true)
                Link("Restore") { Ui.ask("Restore this backup?", "Your current setup is saved as a new backup first.", "Restore") { Backup.read(n)?.let { t -> Backup.restore(t)?.let { Ui.say("Restore failed: $it") } ?: Ui.say("Configuration restored") } } }
                Link("Delete", color = LocalLook.current.muted) { Ui.ask("Delete this backup?") { Backup.delete(n) } }
            }
        }
        Note("Local backups stay inside the app's private storage (the newest ten are kept) and are removed if you uninstall the app. Use Export to keep a copy elsewhere.")
    }
}
