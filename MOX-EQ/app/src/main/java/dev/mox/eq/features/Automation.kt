package dev.mox.eq.features

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.MoxService
import dev.mox.eq.ui.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun editTrigger(r: Rule) {
    Ui.choose("When should this rule run?", Trigger.labels) { t ->
        when (t) {
            Trigger.BT_ON, Trigger.BT_OFF -> Ui.input("Bluetooth device name", r.arg.takeIf { r.trigger == t } ?: "", "Leave empty for any device") { Automation.put(r.copy(trigger = t, arg = it)) }
            Trigger.PROFILE -> { val ps = Profiles.list.toList(); Ui.choose("Which profile?", ps.map { it.name }) { i -> Automation.put(r.copy(trigger = t, arg = ps[i].id)) } }
            Trigger.TIME -> Ui.input("Time (24-hour, HH:MM)", "08:00", "HH:MM") { s ->
                val m = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$").find(s)
                if (m == null) Ui.say("Enter a time like 08:30")
                else Ui.choose("On which days?", listOf("Every day", "Monday to Friday", "Saturday and Sunday")) { d ->
                    Automation.put(r.copy(trigger = t, arg = "%02d:%s|%s".format(m.groupValues[1].toInt(), m.groupValues[2], listOf("", "23456", "17")[d]))) }
            }
            else -> Automation.put(r.copy(trigger = t, arg = ""))
        }
    }
}

private fun addAction(r: Rule) {
    fun add(a: RuleAction) = Automation.put(r.copy(actions = r.actions + a))
    Ui.choose("Add an action", ActionType.labels) { t ->
        when (t) {
            ActionType.PRESET -> { val ps = PresetStore.list.toList(); Ui.choose("Preset", ps.map { it.name }) { add(RuleAction(t, ps[it].id, 0f)) } }
            ActionType.PROFILE -> { val ps = Profiles.list.toList(); Ui.choose("Profile", ps.map { it.name }) { add(RuleAction(t, ps[it].id, 0f)) } }
            ActionType.POWER -> Ui.choose("Processing", listOf("Turn on", "Turn off")) { add(RuleAction(t, "", if (it == 0) 1f else 0f)) }
            else -> Ui.choose("Effect", Fx.all.map { it.label }) { i ->
                val d = Fx.all[i]
                if (d.toggle) Ui.choose(d.label, listOf("On", "Off")) { add(RuleAction(t, d.key, if (it == 0) 1f else 0f)) }
                else Ui.input("${d.label} (${d.min.fmt()} to ${d.max.fmt()} ${d.unit})", d.def.fmt(), number = true) { s ->
                    val v = s.toFloatOrNull(); if (v == null) Ui.say("Enter a number") else add(RuleAction(t, d.key, Fx.clamp(d.key, v))) }
            }
        }
    }
}

fun batteryUnrestricted(ctx: Context) = try { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) } catch (e: Exception) { false }
fun notificationsAllowed(ctx: Context) = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
fun openIntent(ctx: Context, action: String, pkg: Boolean = false) {
    try { ctx.startActivity(Intent(action).apply { if (pkg) data = android.net.Uri.parse("package:" + ctx.packageName) }) } catch (e: Exception) { Ui.say("This settings page is not available on this device") }
}

@Composable
fun PermissionStatus() {
    val ctx = LocalContext.current
    Panel(title = "Permission and background status") {
        InfoRow("Background service", if (MoxService.running) "running" else if (!Prefs.keepService) "disabled in settings" else "starts when processing is on", if (MoxService.running) Ok else LocalLook.current.muted)
        InfoRow("Notifications", if (notificationsAllowed(ctx)) "allowed" else "not allowed (status notification hidden)", if (notificationsAllowed(ctx)) Ok else Warn)
        InfoRow("Battery optimisation", if (batteryUnrestricted(ctx)) "unrestricted" else "optimised (Android may stop the app)", if (batteryUnrestricted(ctx)) Ok else Warn)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!notificationsAllowed(ctx)) Link("Allow notifications") { (ctx as? dev.mox.eq.MainActivity)?.askNotifications() }
            Link("Battery settings") { openIntent(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
        }
        Note("Rules react to events only while MOX-EQ is running: when the app is open, or while processing is on and the background service is enabled. No extra permissions are needed for headphone, Bluetooth, charger or time triggers. " +
            "Time rules are checked once a minute and are skipped if Android has stopped the app; MOX-EQ does not use exact alarms or start itself at boot.")
    }
}

@Composable
fun AutomationScreen() {
    val lk = LocalLook.current
    var open by remember { mutableStateOf<String?>(null) }
    val f = remember { SimpleDateFormat("d MMM HH:mm:ss", Locale.getDefault()) }
    Screen {
        Panel(title = "Rules", trailing = { Link("New rule") { Ui.input("Rule name", "My rule") { n -> if (n.isNotBlank()) { val r = Automation.create(PresetCodec.cleanName(n)); Automation.put(r); open = r.id; editTrigger(r) } } } }) {
            if (Automation.rules.isEmpty()) Note("No rules yet. A rule runs actions (load a preset, switch profile, change an effect, turn processing on or off) when something happens: headphones connect, a time is reached, the charger is plugged in, or you run it by hand.")
            Automation.rules.forEachIndexed { idx, r ->
                Column(Modifier.fillMaxWidth().drawBehind { drawLine(lk.line, Offset(0f, size.height), Offset(size.width, size.height), 1f) }.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).tap { open = if (open == r.id) null else r.id }.padding(vertical = 6.dp)) {
                            T("${idx + 1}.  ${r.name}", size = 16, color = if (r.enabled) lk.text else lk.muted, maxLines = 1)
                            T("When: " + Automation.describe(r), size = 11, color = lk.muted)
                            T("Then: " + if (r.actions.isEmpty()) "no actions yet" else r.actions.joinToString("; ") { Automation.describe(it) }, size = 11, color = if (r.actions.isEmpty()) Warn else lk.muted)
                        }
                        MoxSwitch(r.enabled, { Automation.put(r.copy(enabled = it)) }, label = "Rule ${r.name} enabled")
                    }
                    if (open == r.id) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip("Run now", true) { Automation.run(r); Ui.say("Rule ran") }
                            Chip("Trigger", false) { editTrigger(r) }
                            Chip("Add action", false, enabled = r.actions.size < 8) { addAction(r) }
                            Chip("Rename", false) { Ui.input("Rule name", r.name) { n -> if (n.isNotBlank()) Automation.put(r.copy(name = PresetCodec.cleanName(n))) } }
                            Chip("Higher priority", false, enabled = idx > 0) { Automation.move(r.id, true) }
                            Chip("Lower priority", false, enabled = idx < Automation.rules.lastIndex) { Automation.move(r.id, false) }
                            Chip("Delete", false) { Ui.ask("Delete rule \"${r.name}\"?", yes = "Delete") { Automation.delete(r.id) } }
                        }
                        r.actions.forEachIndexed { i, a -> Row(verticalAlignment = Alignment.CenterVertically) {
                            T("${i + 1}. " + Automation.describe(a), Modifier.weight(1f), size = 13)
                            Link("Remove", color = lk.muted) { Automation.put(r.copy(actions = r.actions.filterIndexed { k, _ -> k != i })) } } }
                    }
                }
            }
            if (Automation.rules.size > 1) Note("Priority is the list order. When several rules react to the same event, lower rules run first and rule 1 runs last, so it has the final say.")
        }
        Panel(title = "Execution history", trailing = { if (Automation.history.isNotEmpty()) Link("Clear", color = lk.muted) { Automation.clearHistory() } }) {
            if (Automation.history.isEmpty()) Note("Nothing has run yet.")
            Automation.history.take(30).forEach { h ->
                Column { Row { T(h.rule, Modifier.weight(1f), size = 13, color = if (h.ok) lk.text else Warn, maxLines = 1); T(f.format(Date(h.time)), size = 11, mono = true, color = lk.muted) }
                    T(h.cause + ": " + h.result, size = 11, color = lk.muted) }
            }
        }
        PermissionStatus()
    }
}
