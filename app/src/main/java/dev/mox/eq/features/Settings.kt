package dev.mox.eq.features

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.*
import dev.mox.eq.ui.*

val CHANGELOG = """1.1.0
- Smoother, calmer movement.
- Brightness now follows the loudness of the music.
- Stronger, springy movement on the bass.
- Less sparkle and glare in the visuals.
- Knobs follow the finger without lag. Taller response graphs.
- Richer colours and a Visual quality setting: Low, Medium, High or Max.
- New visuals: Orbit Stream and Liquid Mirror. Kaleidoscope redesigned.
- Removed Light Rain, Prism Strands, Wire Waves and Hyper Tunnel.
- Full screen now asks for the audio permission it needs to follow your music.

1.0.0
- First release."""

val LICENSES = """MOX-EQ contains only its own code plus these libraries:

Jetpack Compose (UI, Foundation, Animation, Runtime, Material 3), AndroidX Activity, AndroidX Core, AndroidX Lifecycle and their AndroidX dependencies. Copyright The Android Open Source Project. Apache License 2.0.

Kotlin standard library and kotlinx.coroutines. Copyright JetBrains s.r.o. and contributors. Apache License 2.0.

Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0

Audio algorithms are independent implementations of published techniques: Robert Bristow-Johnson's Audio EQ Cookbook biquad formulas, a Schroeder/Freeverb-style reverb topology, and Paul Kellet's pink-noise filter coefficients (public domain). No code, graphics or branding from other equalizer apps is included. All icons and visuals are drawn in code."""

private val CATEGORIES = listOf(
    "Audio" to "Engine mode, sessions, sample rate, buffer",
    "What runs where" to "Which engine each control belongs to",
    "Double sound fix" to "Shizuku or ADB, find every player",
    "Appearance" to "Theme, controls, music bars, page animation",
    "Visualization" to "Spectrum style, meters, frame rate",
    "Automation" to "Rules, triggers, history",
    "Background and notifications" to "Battery, notification, quick tile",
    "Accessibility" to "Text size, contrast, touch targets, motion",
    "Vibration" to "Strength, feel, what vibrates",
    "Privacy" to "Permissions, data, erase",
    "Engine log" to "Live diagnostics, export and share",
    "Updates and messages" to "New versions, notes from the developer",
    "About" to "Version, changelog, licences")

@Composable
fun SettingsScreen() {
    val lk = LocalLook.current
    Screen {
        val columns = if (window().wide) 2 else 1
        Column {
            CATEGORIES.chunked(columns).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    line.forEach { (n, _) ->
                        Row(Modifier.weight(1f).heightIn(min = lk.touch + 12.dp).drawBehind { drawLine(lk.line, Offset(0f, size.height), Offset(size.width, size.height), 1f) }
                            .tap { if (n == "Automation") Nav.go(5) else Nav.page = if (n == "Engine log") "log" else n }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(n, Modifier.weight(1f), size = 16, weight = FontWeight.Medium)
                            T("\u203A", size = 22, color = lk.muted)
                        }
                    }
                    if (line.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun SettingsPage(name: String) {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    CardScreen {
        when (name) {
            "What runs where" -> EngineMapPage()
            "Updates and messages" -> OnlinePage()
            "Double sound fix" -> DoubleSoundPage()
            "Audio" -> {
                Panel(title = "Engine configuration") {
                    InfoRow("Status", if (AudioState.on) AudioState.status else "Off")
                    Segmented(listOf("Global output mix", "Player sessions"), Prefs.engineMode) { Prefs.engineMode = it; SystemEngine.releaseAll(); AudioState.applyNow() }
                    Note("Global output mix processes every app but is refused by some devices. Player sessions works with players that announce their session to equalizer apps.")
                }
                Panel(title = "Audio sessions") {
                    if (SystemEngine.sessions.isEmpty()) Note("No player session announced.") else SystemEngine.sessions.forEach { (id, pkg) -> InfoRow("Session $id", pkg) }
                }
                Panel(title = "Equalizer and processing") {
                    ToggleRow("Always open with 10 bands", Prefs.tenBandStart, sub = "Off keeps the band count you used last.") { Prefs.tenBandStart = it }
                    ToggleRow("Safe volume warnings", Prefs.safeVolume, sub = "Warn about large boosts, a disabled limiter and loud test tones.") { Prefs.safeVolume = it }
                }
                Panel(title = "MOX DSP and output") {
                    T("Capture engine sample rate", size = 11, color = lk.muted, caps = true)
                    Segmented(listOf("44.1 kHz", "48 kHz"), if (Prefs.dspRate == 44100) 0 else 1) { Prefs.dspRate = if (it == 0) 44100 else 48000 }
                    T("Output buffer", size = 11, color = lk.muted, caps = true)
                    Segmented(listOf("Low latency", "Balanced", "Stable"), Prefs.dspBuffer) { Prefs.dspBuffer = it }
                    Note("Applies to the Sound Lab player and the capture engine the next time they start. Larger buffers avoid glitches on slow devices and add delay.")
                    val am = remember { ctx.getSystemService(AudioManager::class.java) }
                    InfoRow("Current output", Profiles.routeName)
                    InfoRow("Device output rate", (am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: "unknown") + " Hz")
                }
                Panel(title = "Feature availability") {
                    Note("Where each feature really works on this device.")
                    SystemEngine.installed().forEach { (k, v) -> InfoRow(k, if (v) "installed" else "not on this device", if (v) Ok else Warn) }
                    InfoRow("Capture engine", if (Build.VERSION.SDK_INT >= 29) "available (Android 10+)" else "needs Android 10", if (Build.VERSION.SDK_INT >= 29) Ok else Warn)
                    InfoRow("Wallpaper blur", if (Build.VERSION.SDK_INT >= 31) "available" else "needs Android 12", if (Build.VERSION.SDK_INT >= 31) Ok else Warn)
                    Fx.all.filter { SystemEngine.unsupported[it.key] == true }.forEach { d -> InfoRow(d.label, "refused by this device", Warn) }
                }
            }
            "Appearance" -> {
                Panel(title = "Visual quality") {
                    Segmented(listOf("Low", "Medium", "High", "Max"), Prefs.visualQuality) { Prefs.visualQuality = it }
                    Note("How heavy the full-screen visuals run. Lower it if the phone gets warm or the picture stutters. Max is sharpest and uses more battery.")
                }
                Panel(title = "Page animation") {
                    Segmented(listOf("Fade", "Slide", "Zoom", "Flip", "Depth"), Prefs.pageAnim) { Prefs.pageAnim = it }
                }
                Panel(title = "Theme") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Themes.all.forEach { t -> Chip(t.name, Prefs.themeId == t.id) { Themes.select(t.id) } } }
                    T("Light or dark", size = 11, color = lk.muted, caps = true)
                    Segmented(listOf("Follow system", "Light", "Dark"), Prefs.themeMode + 1) { Prefs.themeMode = it - 1; Themes.resolve() }
                    if (!Themes.active.builtin) Note("Your own themes carry their own light or dark setting; change it in Theme Studio.")
                    Btn("Open Theme Studio", primary = true) { Nav.page = "theme" }
                    Note("Theme Studio edits colours, typography, corner radius, buttons, sliders, knobs, cards, animation, wallpaper and blur, and imports or exports themes.")
                }
                IconPanel()
                Panel(title = "Layout") {
                    ToggleRow("Compact spacing", Prefs.compact) { Prefs.compact = it }
                }
                Panel(title = "Controls") {
                    T("Sliders and knobs", size = 14)
                    Segmented(listOf("Theme", "Swiss", "Skeuo", "Graphite", "Glass", "MOX"), Prefs.sliderStyle + 1) { Prefs.sliderStyle = it - 1; Prefs.knobStyle = it - 1 }
                    T("Glass strength", size = 14)
                    Segmented(listOf("Soft", "Normal", "Strong"), Prefs.glassLevel) { Prefs.glassLevel = it }
                    T("Music bars on Home", size = 14)
                    Segmented(MUSIC_BAR_STYLES, Prefs.musicBars) { Prefs.musicBars = it }
                }
            }
            "Visualization" -> {
                Panel(title = "Spectrum") {
                    val lk = LocalLook.current
                    Note("Tap a design. Every tile is a live demo of that design.")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("Bars", "Line", "Dots", "Blocks", "Mirror").forEachIndexed { i, n ->
                            Column(Modifier.tap { Prefs.spectrumStyle = i }, horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                SpectrumView(Modifier.size(96.dp, 64.dp).border(if (Prefs.spectrumStyle == i) 2.dp else 1.dp, if (Prefs.spectrumStyle == i) lk.accent else lk.line, RoundedCornerShape(10.dp)),
                                    showPre = false, demo = true, styleOverride = i)
                                T(n, size = 11, color = if (Prefs.spectrumStyle == i) lk.text else lk.muted)
                            }
                        }
                    }
                    T("Colour", size = 12, color = lk.muted)
                    Segmented(listOf("Accent", "Level colours", "Spectrum"), Prefs.vizColor) { Prefs.vizColor = it }
                    SliderRow("Fall speed", "${Prefs.spectrumFall.fmt()} dB per frame", Prefs.spectrumFall, .5f..6f, step = .5f, reset = 1.5f) { Prefs.spectrumFall = it }
                    SliderRow("Lowest level shown", "${Prefs.vizFloor.fmt()} dB", Prefs.vizFloor, -108f..-48f, step = 6f, reset = -84f) { Prefs.vizFloor = it }
                }
                Panel(title = "Meters") { ToggleRow("Peak hold", Prefs.peakHold, sub = "Keeps the highest level visible for a moment, on meters and spectrum.") { Prefs.peakHold = it } }
                Panel(title = "Animation") {
                    T("Analyser frame rate", size = 11, color = lk.muted, caps = true)
                    Segmented(listOf("15", "30", "60"), listOf(15, 30, 60).indexOf(Prefs.vizFps).coerceAtLeast(0)) { Prefs.vizFps = listOf(15, 30, 60)[it] }
                    Note("The analyser only runs while a screen that shows it is visible, and never on the audio thread.")
                }
            }
            "Background and notifications" -> {
                Panel(title = "Background") {
                    ToggleRow("Keep running while processing is on", Prefs.keepService, sub = "A small service with a notification keeps effects, device switching and automation alive.") { Prefs.keepService = it; MoxService.sync() }
                    InfoRow("Battery optimisation", if (batteryUnrestricted(ctx)) "unrestricted" else "optimised", if (batteryUnrestricted(ctx)) Ok else Warn)
                    Note("If effects stop after a while with the screen off, allow MOX-EQ to run unrestricted.")
                    Link("Battery settings") { openIntent(ctx, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }
                }
                Panel(title = "Notification and tile") {
                    InfoRow("Permission", if (notificationsAllowed(ctx)) "allowed" else "not allowed", if (notificationsAllowed(ctx)) Ok else Warn)
                    if (!notificationsAllowed(ctx)) Btn("Allow notifications") { (ctx as? dev.mox.eq.MainActivity)?.askNotifications() }
                    ToggleRow("Quick controls", Prefs.notifyControls, sub = "Previous preset, on/off and next preset buttons.") { Prefs.notifyControls = it; MoxService.sync() }
                    Note("Add the MOX-EQ tile in Android's Quick Settings editor to switch processing without opening the app.")
                }
            }
            "Privacy" -> {
                Panel(title = "Permissions") {
                    InfoRow("Audio recording", if (hasMic(ctx)) "granted" else "not granted")
                    Note("Used only for output-mix analysis, microphone analysis and the capture engine, and asked for when you first turn one on.")
                    InfoRow("Notifications", if (notificationsAllowed(ctx)) "allowed" else "not allowed")
                    InfoRow("Notification access", if (NowPlaying.access) "granted" else "not granted")
                    Note("Optional. Only used to read the current track and send play, pause and skip.")
                    InfoRow("Internet", "updates and messages only")
                    Link("Android app settings") { openIntent(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }
                }
                Panel(title = "Data handling") {
                    Note("MOX-EQ uses the internet only to read its releases and developer messages from GitHub, when you open Updates and messages. No audio, settings or logs are sent; GitHub sees your IP address, as with any website. Audio is processed and analysed in memory and never saved. Presets, themes, device profiles, rules and settings are stored only in the app's private storage. Files leave the app only when you export or share them. Diagnostic logs are stored in app-private storage with a rotating size limit; they leave the app only when you export or share them.")
                }
                Panel(title = "Local storage") {
                    InfoRow("Stored data", "${Store.usage() / 1024} kB")
                    InfoRow("Local backups", "${Backup.files.size}")
                    Btn("Erase all MOX-EQ data") { Ui.ask("Erase everything?", "All your presets, profiles, rules, themes and settings return to defaults. A local backup is made first so this can be undone under Presets.", "Erase") { Backup.factoryReset(); Ui.say("Everything was reset") } }
                }
            }
            "Accessibility" -> {
                Panel(title = "Reading") {
                    SliderRow("Text size", "${(Prefs.textScale * 100).toInt()}%", Prefs.textScale, .85f..1.5f, step = .05f, reset = 1f, sub = "Applied on top of your Android font size.") { Prefs.textScale = it }
                    ToggleRow("High contrast", Prefs.highContrast, sub = "Stronger secondary text and lines in every theme.") { Prefs.highContrast = it }
                }
                Panel(title = "Touch and motion") {
                    ToggleRow("Larger touch targets", Prefs.largeTargets, sub = "Buttons, switches and sliders become 56 dp tall.") { Prefs.largeTargets = it }
                    ToggleRow("Reduce motion", Prefs.reduceMotion) { Prefs.reduceMotion = it }
                }
                Panel(title = "Screen readers") { Note("Every slider, fader, knob, switch and meter announces its name and value and can be adjusted with the screen reader's volume-key or swipe adjustment. Graphs describe themselves in words.") }
            }
            "Vibration" -> {
                Panel(title = "Vibration") {
                    ToggleRow("Vibration", Prefs.haptics) { Prefs.haptics = it }
                    SliderRow("Strength", "${(Prefs.hapticStrength * 100).toInt()} %", Prefs.hapticStrength, 0f..1f, step = .05f, reset = .6f, enabled = Prefs.haptics) { Prefs.hapticStrength = it }
                    T("Feel", size = 14)
                    Segmented(dev.mox.eq.core.Haptics.styles, Prefs.hapticStyle) { Prefs.hapticStyle = it; dev.mox.eq.core.Haptics.nav(ctx) }
                    if (!dev.mox.eq.core.Haptics.available(ctx)) Note("This device reports no vibrator.", Warn)
                    else Note("Nothing felt? Check that media vibration is on in Android's sound and vibration settings, and that battery saver is off.")
                }
                Panel(title = "What vibrates") {
                    ToggleRow("Buttons and switches", Prefs.hapticButtons, enabled = Prefs.haptics) { Prefs.hapticButtons = it }
                    ToggleRow("Sliders, knobs and faders", Prefs.hapticSliders, enabled = Prefs.haptics) { Prefs.hapticSliders = it }
                    ToggleRow("Navigation bar", Prefs.hapticNav, enabled = Prefs.haptics) { Prefs.hapticNav = it }
                }
            }
            else -> {
                Panel(title = "MOX-EQ") {
                    InfoRow("Version", "${dev.mox.eq.BuildConfig.VERSION_NAME} (build ${dev.mox.eq.BuildConfig.VERSION_CODE})"); InfoRow("Package", ctx.packageName)
                    Note("An audio control ecosystem for Android: equalizer, effects, Sound Lab, presets, device profiles, automation and Theme Studio. Built with Kotlin and Jetpack Compose.")
                }
                Panel(title = "Changelog") { T(CHANGELOG, size = 13) }
                Panel(title = "Credits") { Note("Built by MOX.dev with the help of AI. Main controls and features made with Claude, instructions by GPT, UI help from Lovable.") }
                Panel(title = "Open-source licences") { T(LICENSES, size = 12, color = lk.muted) }
                Panel(title = "Diagnostic information", trailing = { Link("Engine log") { Nav.page = "log" } }) {
                    InfoRow("Device", "${Build.MANUFACTURER} ${Build.MODEL}"); InfoRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    InfoRow("Engine", if (AudioState.on) AudioState.status else "Off"); InfoRow("Log entries", "${AppLog.entries.size}")
                }
            }
        }
    }
}

@Composable
fun LogScreen() {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    var min by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableLongStateOf(-1L) }
    var paused by remember { mutableStateOf(AppLog.paused) }
    val save = rememberSaveText()
    val all = AppLog.entries.toList()
    val list = all.filter { e ->
        e.level >= min && (query.isBlank() || listOf(e.text, e.tag, e.thread, e.detail, e.pid.toString(), e.tid.toString())
            .any { it.contains(query, ignoreCase = true) })
    }
    Screen {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("LIVE PROCESS LOG", Modifier.weight(1f), size = 11, mono = true, color = lk.accent, weight = FontWeight.Bold)
            T("${all.size} / 2000", size = 10, mono = true, color = lk.muted)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { T("Filter tag, message, PID, thread…", color = lk.muted, size = 12) })
        Segmented(listOf("All", "Warnings", "Errors"), min) { min = it }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (paused) "Resume" else "Pause") { paused = !paused; AppLog.paused = paused }
            Btn("Export") { save("mox-eq-log.txt", AppLog.dump()) }
            Btn("Share") { shareText(ctx, "mox-eq-log.txt", AppLog.dump()) }
            Btn("Clear") { AppLog.clear(); expanded = -1L }
        }
        Note("Logcat-style diagnostics for MOX-EQ's own process, retained privately across launches (1 MiB rotating files). Includes timestamps, PID/TID, thread and stack traces. Android does not let an ordinary app read other apps' private logcat streams.")
        T("${list.size} MATCHING ENTRIES  •  NEWEST FIRST", size = 10, mono = true, color = lk.muted, weight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            list.take(500).forEach { e ->
                val open = expanded == e.sequence
                Panel(modifier = Modifier.fillMaxWidth(), title = "${e.time}   ${e.pid}/${e.tid}", trailing = {
                    T(when (e.level) { 2 -> "E"; 1 -> "W"; else -> "I" }, size = 12, mono = true,
                        color = when (e.level) { 2 -> Bad; 1 -> Warn; else -> lk.accent }, weight = FontWeight.Bold)
                }) {
                    Row(Modifier.fillMaxWidth().tap { expanded = if (open) -1L else e.sequence }, verticalAlignment = Alignment.Top) {
                        T("MOX/${e.tag}", size = 10, mono = true, color = lk.accent)
                        Spacer(Modifier.width(8.dp))
                        T(e.text, Modifier.weight(1f), size = 12, mono = true)
                        T(if (open) "−" else "+", size = 14, color = lk.muted)
                    }
                    if (open) {
                        T("THREAD  ${e.thread}", size = 10, mono = true, color = lk.muted)
                        if (e.detail.isNotBlank()) T(e.detail, size = 10, mono = true, color = lk.muted)
                        else T("No additional exception or diagnostic payload.", size = 10, color = lk.muted)
                    }
                }
            }
        }
    }
}
