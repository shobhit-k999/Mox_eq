package dev.mox.eq.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.ui.*

private fun bindingText(p: DeviceProfile) = when {
    p.kind < 0 -> "Manual selection only"
    !p.auto -> "Automatic switching off for this profile"
    p.match.isBlank() -> "Automatic for any ${Profiles.kinds[p.kind].lowercase()} output"
    else -> "Automatic for ${Profiles.kinds[p.kind]}: ${p.match}"
}

private fun bind(p: DeviceProfile) {
    val o = listOf("Manual selection only") + Profiles.kinds.map { "Any $it output" } + Profiles.outputs.filter { it.kind != 0 && it.name.isNotBlank() }.map { "Connected now: ${it.name} (${Profiles.kinds[it.kind]})" }
    Ui.choose("When should \"${p.name}\" be used?", o) { i ->
        when {
            i == 0 -> Profiles.bind(p.id, -1, "")
            i <= 4 -> Profiles.bind(p.id, i - 1, "")
            else -> Profiles.outputs.filter { it.kind != 0 && it.name.isNotBlank() }.getOrNull(i - 5)?.let { Profiles.bind(p.id, it.kind, it.name) }
        }
    }
}

@Composable
fun DevicesScreen() = Screen { DevicesContent() }

/** The devices section, also shown inside the Audio screen. */
@Composable
fun DevicesContent() {
    val lk = LocalLook.current
    var open by remember { mutableStateOf<String?>(null) }
        Panel(title = "Connected outputs") {
            if (Profiles.outputs.isEmpty()) Note("Android reports no audio outputs.")
            Profiles.outputs.forEach { o ->
                val cur = Profiles.route?.let { it.kind == o.kind && it.name == o.name } == true
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(if (o.kind == 0) "Phone speaker" else o.name.ifBlank { Profiles.kinds[o.kind] + " output" }, size = 15, weight = if (cur) FontWeight.Bold else FontWeight.Normal)
                        T(Profiles.kinds[o.kind] + if (cur) "  ·  assumed active route" else "", size = 11, color = if (cur) lk.accent else lk.muted)
                    }
                }
            }
            ToggleRow("Automatic profile switching", Prefs.autoSwitch, sub = "Switch to the matching profile when the output changes.") { Prefs.autoSwitch = it }
            Note("Android does not tell apps which output is really in use, and Bluetooth devices do not all report a name. MOX-EQ assumes Bluetooth, then USB, then wired, then the speaker. If that is wrong for your setup, pick a profile by hand below; your choice stays until the output changes.")
        }
        val (main, devices) = Profiles.list.partition { Profiles.isMain(it) }
        fun toggle(id: String) { open = if (open == id) null else id }
        Panel(title = "Main profiles") {
            main.sortedBy { it.kind }.forEach { p -> ProfileCard(p, true, open == p.id) { toggle(p.id) } }
        }
        Panel(title = "Your devices") {
            if (devices.isEmpty()) Note("Connect a Bluetooth or USB device and its profile appears here by itself.")
            val here = Profiles.outputs.map { it.kind to it.name.lowercase() }.toSet()
            devices.sortedByDescending { (it.kind to it.match.lowercase()) in here }.forEach { p -> ProfileCard(p, false, open == p.id) { toggle(p.id) } }
            Note("Each profile remembers its own sound. When you leave a profile, the sound you had is stored in it and comes back the next time it is used. Profiles are included in backups.")
        }
}

@Composable
private fun ProfileCard(p: DeviceProfile, main: Boolean, isOpen: Boolean, onToggle: () -> Unit) {
    val lk = LocalLook.current
                val active = Profiles.activeId == p.id
                Column(Modifier.fillMaxWidth().drawBehind { drawLine(lk.line, Offset(0f, size.height), Offset(size.width, size.height), 1f) }.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).tap { Profiles.select(p.id, true) }.padding(vertical = 6.dp)) {
                            T(p.name, size = 16, weight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) lk.accent else lk.text, maxLines = 1)
                            T(Profiles.categories[p.category] + if (active) (if (Profiles.manual) "  ·  active (manual)" else "  ·  active") else "", size = 11, color = lk.muted)
                            T(bindingText(p), size = 11, color = lk.muted)
                            T(when { p.config != null -> "Own EQ: " + p.configName.ifEmpty { "saved" }
                                p.presetId != null -> "Preset: " + (PresetStore.find(p.presetId)?.name ?: "missing")
                                else -> "No EQ stored yet: keeps the current sound and remembers it when you switch away" }, size = 11, color = lk.muted)
                        }
                        Link(if (isOpen) "Close" else "Edit", color = lk.muted) { onToggle() }
                    }
                    if (isOpen) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Use now", false) { Profiles.select(p.id, true) }
                        Chip("Assign preset", false) { val ps = PresetStore.list.toList()
                            Ui.choose("Preset for \"${p.name}\"", listOf("No preset") + ps.map { it.name }) { i -> Profiles.assignPreset(p.id, if (i == 0) null else ps[i - 1].id) } }
                        Chip("Save current EQ here", false) { Profiles.saveCurrent(p.id); Ui.say("Saved to ${p.name}") }
                        if (p.config != null) Chip("Clear own EQ", false) { Profiles.clearConfig(p.id) }
                        if (!main) Chip("Device", false) { bind(p) }
                        if (p.kind >= 0) Chip(if (p.auto) "Automatic: on" else "Automatic: off", p.auto) { Profiles.setAuto(p.id, !p.auto) }
                        Chip("Rename", false) { Ui.input("Rename profile", p.name) { Profiles.rename(p.id, it) } }
                        Chip("Category", false) { Ui.choose("Category", Profiles.categories) { Profiles.setCategory(p.id, it) } }
                        if (!main) Chip("Delete", false) { Ui.ask("Delete profile \"${p.name}\"?", yes = "Delete") { Profiles.delete(p.id) } }
                    }
                }
}
