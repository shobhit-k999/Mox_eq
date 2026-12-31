package dev.mox.eq.engine

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.AudioState
import dev.mox.eq.core.Prefs

/**
 * Finds the audio sessions of players that never announce them, by reading Android's own audio report. That
 * needs the DUMP permission, which only the user can grant, once, with Shizuku or a computer. With a session
 * known, MOX-EQ can attach its effects to that player and silence its original while the capture engine plays.
 */
object SessionScan {
    private const val PERMISSION = "android.permission.DUMP"
    var status by mutableStateOf("Not checked yet")
        private set
    private val added = HashSet<Int>()
    private var running = false

    fun granted(ctx: Context) = ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    fun command(ctx: Context) = "pm grant ${ctx.packageName} $PERMISSION"

    private fun wanted() = Prefs.deepDetect && AudioState.on && (CaptureEngine.running || Prefs.engineMode == 1)

    /** Looks every few seconds, on its own thread, only while the result is useful. */
    fun start(context: Context) {
        if (running) return
        running = true
        val app = context.applicationContext
        Thread {
            while (true) {
                try { Thread.sleep(2500) } catch (e: InterruptedException) { return@Thread }
                if (granted(app) && (wanted() || added.isNotEmpty())) scan(app)
            }
        }.apply { isDaemon = true; name = "session-scan"; start() }
    }

    /** One look, also used by the "Check now" button. Safe to call from any thread. */
    fun scanSoon(context: Context) { val app = context.applicationContext; Thread { scan(app) }.start() }

    @Synchronized
    private fun scan(ctx: Context) {
        val found = HashMap<Int, String>()
        var message: String
        try {
            if (!granted(ctx)) message = "Permission not granted yet"
            else {
                val process = ProcessBuilder("dumpsys", "audio").redirectErrorStream(true).start()
                val report = process.inputStream.bufferedReader().use { it.readText() }
                process.waitFor()
                var players = 0
                for (line in report.lineSequence()) {
                    if (!line.contains("AudioPlaybackConfiguration")) continue
                    val uid = Regex("u/pid:\\s*(\\d+)/").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    val usage = Regex("usage=(\\w+)").find(line)?.groupValues?.get(1) ?: ""
                    if (uid < 10000 || uid == Process.myUid() || usage !in setOf("USAGE_MEDIA", "USAGE_GAME", "USAGE_UNKNOWN")) continue
                    if (line.contains("state:released")) continue
                    players++
                    val session = Regex("sessionId:\\s*(\\d+)").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
                    if (session > 0) found[session] = ctx.packageManager.getPackagesForUid(uid)?.firstOrNull() ?: "app $uid"
                }
                message = when {
                    found.isNotEmpty() -> "Found ${found.size} player session(s)"
                    players > 0 -> "Android's audio report has no session numbers on this phone"
                    report.contains("Permission Denial") -> "Android refused to give the audio report"
                    else -> "No app is playing right now"
                }
            }
        } catch (e: Exception) { message = "Could not read the audio report: ${e.message}"; AppLog.add(1, message, "ENG") }
        val use = wanted()
        Handler(Looper.getMainLooper()).post {
            status = message
            if (use) for ((id, pkg) in found) if (id !in SystemEngine.sessions) { added.add(id); SystemEngine.openSession(id, pkg) }
            for (id in added.toList()) if (!use || id !in found) { added.remove(id); SystemEngine.closeSession(id) }
        }
    }
}
