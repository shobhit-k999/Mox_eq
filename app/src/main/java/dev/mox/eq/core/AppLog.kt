package dev.mox.eq.core

import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.HandlerThread
import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.io.File
import org.json.JSONObject

/** Detailed, logcat-style diagnostics for MOX-EQ's own process. It does not read other apps or Android's private system log. */
object AppLog {
    data class Entry(
        val time: String,
        val level: Int,
        val text: String,
        val tag: String,
        val pid: Int,
        val tid: Int,
        val thread: String,
        val sequence: Long,
        val detail: String = ""
    )

    // level: 0 DEBUG/INFO, 1 WARN, 2 ERROR
    val entries = mutableStateListOf<Entry>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val seq = AtomicLong(0)
    @Volatile var paused = false
    @Volatile private var logFile: File? = null
    @Volatile private var writer: Handler? = null

    /** Starts a private, rotating diagnostic file. No log data leaves the app unless exported by the user. */
    fun init(context: Context) {
        if (logFile != null) return
        val file = File(context.applicationContext.filesDir, "mox-eq.log")
        logFile = file
        val thread = HandlerThread("mox-log-writer").apply { start() }
        writer = Handler(thread.looper)
        if (file.exists()) try {
            file.readLines().takeLast(2000).asReversed().forEach { line ->
                try {
                    val j = JSONObject(line)
                    val restoredSequence = j.optLong("sequence")
                    seq.updateAndGet { current -> maxOf(current, restoredSequence) }
                    entries.add(Entry(j.optString("time"), j.optInt("level"), j.optString("text"), j.optString("tag"),
                        j.optInt("pid"), j.optInt("tid"), j.optString("thread"), restoredSequence, j.optString("detail")))
                } catch (_: Exception) { }
            }
            while (entries.size > 2000) entries.removeAt(0)
        } catch (_: Exception) { }
        add(0, "Diagnostic log initialized", "LOG", detail = "file=${file.name}\nretainedEntries=${entries.size}\nrotation=1 MiB x 3")
    }

    fun add(level: Int, text: String, tag: String = "MOX", error: Throwable? = null, detail: String = "") {
        val safeLevel = level.coerceIn(0, 2)
        val stamp = synchronized(fmt) { fmt.format(Date()) }
        val thread = Thread.currentThread()
        val stack = error?.let { Log.getStackTraceString(it) }.orEmpty()
        val fullDetail = listOf(detail, stack).filter { it.isNotBlank() }.joinToString("\n")
        val e = Entry(stamp, safeLevel, text, tag.take(23), Process.myPid(), Process.myTid(), thread.name, seq.incrementAndGet(), fullDetail)
        val priority = when (safeLevel) { 2 -> Log.ERROR; 1 -> Log.WARN; else -> Log.INFO }
        // Also publish to Android's native log buffer under our own tag.
        Log.println(priority, "MOX/${e.tag}", "${e.text}${if (fullDetail.isNotBlank()) "\n$fullDetail" else ""}")
        val put = Runnable {
            if (!paused) {
                entries.add(0, e)
                while (entries.size > 2000) entries.removeAt(entries.lastIndex)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) put.run() else main.post(put)
        val target = logFile
        writer?.post {
            try {
                if (target != null) {
                    if (target.exists() && target.length() > 1_048_576L) {
                        File(target.parentFile, "mox-eq.log.3").delete()
                        File(target.parentFile, "mox-eq.log.2").renameTo(File(target.parentFile, "mox-eq.log.3"))
                        File(target.parentFile, "mox-eq.log.1").renameTo(File(target.parentFile, "mox-eq.log.2"))
                        target.renameTo(File(target.parentFile, "mox-eq.log.1"))
                    }
                    val json = JSONObject().put("time", e.time).put("level", e.level).put("text", e.text).put("tag", e.tag)
                        .put("pid", e.pid).put("tid", e.tid).put("thread", e.thread).put("sequence", e.sequence).put("detail", e.detail)
                    target.appendText(json.toString() + "\n")
                }
            } catch (t: Throwable) { Log.e("MOX/LOG", "Could not persist diagnostic entry", t) }
        }
    }

    fun clear() {
        entries.clear()
        writer?.post {
            try {
                val f = logFile ?: return@post
                f.delete()
                File(f.parentFile, "mox-eq.log.1").delete()
                File(f.parentFile, "mox-eq.log.2").delete()
                File(f.parentFile, "mox-eq.log.3").delete()
            } catch (_: Exception) { }
        }
    }

    fun dump(): String = buildString {
        appendLine("--------- beginning of mox-eq log ---------")
        appendLine("Process: ${Process.myPid()} | Entries: ${entries.size}")
        appendLine("Format: time pid tid priority tag: message")
        entries.reversed().forEach { e ->
            val p = when (e.level) { 2 -> 'E'; 1 -> 'W'; else -> 'I' }
            appendLine("${e.time} ${e.pid} ${e.tid} $p MOX/${e.tag}: ${e.text}")
            if (e.detail.isNotBlank()) e.detail.lineSequence().forEach { appendLine("    $it") }
        }
    }
}
