package dev.mox.eq.features

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mox.eq.core.*
import dev.mox.eq.engine.CaptureEngine
import dev.mox.eq.engine.SessionScan
import dev.mox.eq.engine.SystemEngine
import dev.mox.eq.ui.*

/** Why the sound can come twice, and the one-time permission that fixes it for players that stay silent about their session. */
@Composable
fun DoubleSoundPage() {
    val ctx = LocalContext.current
    val lk = LocalLook.current
    val granted = SessionScan.granted(ctx)
    val command = SessionScan.command(ctx)
    Panel(title = "Why you can hear it twice") {
        Note("The capture engine makes a copy of the music, processes it and plays the copy. The music app keeps playing its own sound too, unless MOX-EQ can turn that one down.")
        Note("To turn it down, MOX-EQ needs the player's session number. Some music apps send it (open their equalizer option once). Others never do; for those, give the permission below.")
    }
    Panel(title = "Right now") {
        InfoRow("Permission", if (granted) "given" else "not given", if (granted) Ok else Warn)
        InfoRow("Last check", SessionScan.status)
        InfoRow("Capture engine", if (CaptureEngine.monitor) "graphs only (0 %)" else if (CaptureEngine.running) "playing processed sound" else "off")
        InfoRow("Originals turned down", "${SystemEngine.muted}")
        ToggleRow("Look for players automatically", Prefs.deepDetect, sub = "While the capture engine or Player sessions mode is in use.") { Prefs.deepDetect = it }
        Btn("Check now") { SessionScan.scanSoon(ctx) }
    }
    Panel(title = "Give the permission with Shizuku (once)") {
        listOf("1.  Install Shizuku and start it (its own screen shows how, using Wireless debugging).",
            "2.  Install the aShell app and allow it when Shizuku asks.",
            "3.  Copy the command below, paste it into aShell and run it.",
            "4.  Come back here and press Check now while music is playing.").forEach { T(it, size = 13) }
        Box(Modifier.fillMaxWidth().background(lk.text.copy(alpha = .08f), RoundedCornerShape(10.dp)).padding(12.dp)) {
            T(command, size = 12, mono = true, weight = FontWeight.Medium)
        }
        Btn("Copy command", primary = true) {
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("command", command))
            Ui.say("Command copied")
        }
        Note("With a computer instead: adb shell $command")
        Note("The permission stays after a restart, and Shizuku is not needed again. Removing MOX-EQ removes it. It lets the app read Android's system reports; MOX-EQ reads only the audio one and has no internet access.")
    }
}

/** One place that says which engine each control belongs to. */
@Composable
fun EngineMapPage() {
    fun names(path: Int) = Fx.all.filter { it.path == path && it.key !in Fx.sticky }.joinToString(", ") { it.label }
    Panel(title = "The two engines") {
        T("System engine", size = 14, weight = FontWeight.Bold)
        Note("Android's own effects, attached to what other apps play. Runs whenever the power switch is on. No delay and no extra permission.")
        T("MOX DSP", size = 14, weight = FontWeight.Bold)
        Note("MOX-EQ's own processing. It runs only on audio it handles itself: the capture engine (other apps, with delay) and Sound Lab (test tones and files).")
    }
    Panel(title = "Works in both") { Note("Equalizer bands, parametric filters, preamp, " + names(FxPath.BOTH)) }
    Panel(title = "System engine only") { Note(names(FxPath.SYSTEM)) }
    Panel(title = "MOX DSP only") { Note(names(FxPath.DSP)) }
    Panel(title = "Where the same value appears twice") {
        Note("Home's Preamp, Bass, Treble, Limiter and Volume booster are shortcuts: they change the same values as Audio → Graphic and Audio → Effects. Master is different, it is the phone's media volume.")
    }
}
