package dev.mox.eq.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.reflect.KProperty

/** App-private JSON files. Writes are atomic (temp file, fsync, rename) and the previous version is kept as .bak. */
object Store {
    lateinit var dir: File
        private set
    fun init(ctx: Context) { dir = ctx.filesDir }

    fun write(name: String, text: String) {
        try {
            val main = File(dir, name); val tmp = File(dir, "$name.tmp"); val bak = File(dir, "$name.bak")
            FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
            if (main.exists()) { bak.delete(); main.renameTo(bak) }
            if (!tmp.renameTo(main)) throw java.io.IOException("rename failed")
        } catch (e: Exception) { AppLog.add(2, "Could not save $name: ${e.message}", "DATA") }
    }

    /** Reads the file, falling back to the .bak copy when the main file is missing or damaged. */
    fun readJson(name: String): JSONObject? {
        for (n in listOf(name, "$name.bak")) try {
            val f = File(dir, n)
            if (f.exists()) { val o = JSONObject(f.readText()); if (n != name) AppLog.add(1, "$name was damaged, restored from its previous version", "DATA"); return o }
        } catch (e: Exception) { AppLog.add(1, "Could not read $n: ${e.message}", "DATA") }
        return null
    }

    fun usage(): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

/** A preference backed by SharedPreferences and observable from Compose. */
class Pref<T : Any>(val key: String, val def: T) {
    private val s = mutableStateOf(def)
    operator fun getValue(t: Any?, p: KProperty<*>): T = s.value
    operator fun setValue(t: Any?, p: KProperty<*>, v: T) { set(v) }
    fun get(): T = s.value
    fun set(v: T) {
        s.value = v
        val e = Prefs.sp?.edit() ?: return
        when (v) { is Boolean -> e.putBoolean(key, v); is Int -> e.putInt(key, v); is Float -> e.putFloat(key, v); is Long -> e.putLong(key, v); else -> e.putString(key, v.toString()) }
        e.apply()
    }
    @Suppress("UNCHECKED_CAST")
    fun load(sp: SharedPreferences) {
        s.value = try { when (def) {
            is Boolean -> sp.getBoolean(key, def); is Int -> sp.getInt(key, def); is Float -> sp.getFloat(key, def)
            is Long -> sp.getLong(key, def); else -> sp.getString(key, def as String) ?: def
        } as T } catch (e: Exception) { def }
    }
    /** Sets from untrusted JSON (backup restore); wrong types are ignored. */
    @Suppress("UNCHECKED_CAST")
    fun setAny(v: Any?) {
        when (def) {
            is Boolean -> (v as? Boolean)?.let { set(it as T) }
            is Int -> (v as? Number)?.let { set(it.toInt() as T) }
            is Float -> (v as? Number)?.let { if (!it.toFloat().isNaN()) set(it.toFloat() as T) }
            is Long -> (v as? Number)?.let { set(it.toLong() as T) }
            else -> (v as? String)?.let { set(it.take(200) as T) }
        }
    }
}

/** Application preferences. Each one is a real switch that some code reads. */
object Prefs {
    internal var sp: SharedPreferences? = null
    private val all = ArrayList<Pref<*>>()
    private fun <T : Any> pref(k: String, d: T) = Pref(k, d).also { all.add(it) }

    val themeIdP = pref("themeId", "mox"); var themeId by themeIdP
    val themeModeP = pref("themeMode", -1); var themeMode by themeModeP            // -1 theme default, 0 light, 1 dark (built-in themes)
    val engineModeP = pref("engineMode", 0); var engineMode by engineModeP          // 0 global output mix, 1 announced player sessions
    val keepServiceP = pref("keepService", true); var keepService by keepServiceP   // background service + notification while powered
    val notifyControlsP = pref("notifyControls", true); var notifyControls by notifyControlsP
    val hapticsP = pref("haptics", true); var haptics by hapticsP
    val hapticStrengthP = pref("hapticStrength", .6f); var hapticStrength by hapticStrengthP
    val hapticButtonsP = pref("hapticButtons", true); var hapticButtons by hapticButtonsP
    val hapticSlidersP = pref("hapticSliders", true); var hapticSliders by hapticSlidersP
    val hapticNavP = pref("hapticNav", true); var hapticNav by hapticNavP
    val hapticStyleP = pref("hapticStyle", 0); var hapticStyle by hapticStyleP
    val holdMsP = pref("holdShort", 60); var holdMs by holdMsP                          // press this long before a control moves
    val tenBandStartP = pref("tenBandKeep", false); var tenBandStart by tenBandStartP
    val bandViewP = pref("bandView", 0); var bandView by bandViewP                    // 0 faders, 1 all at once, 2 list
    val textFaceP = pref("textFace", 0); var textFace by textFaceP                    // 0 clean, 1 the phone's font
    val glassLevelP = pref("glassLevel", 0); var glassLevel by glassLevelP          // 0 soft, 1 normal, 2 strong
    val glassBend: Float get() = floatArrayOf(.3f, .45f, .65f)[glassLevel.coerceIn(0, 2)]
    val glassFrost: Float get() = floatArrayOf(.6f, .45f, .3f)[glassLevel.coerceIn(0, 2)]
    val glassColour: Float get() = floatArrayOf(.12f, .25f, .45f)[glassLevel.coerceIn(0, 2)]
    val glassGlow: Float get() = floatArrayOf(.32f, .45f, .65f)[glassLevel.coerceIn(0, 2)]
    val musicBarsP = pref("musicBars", 1); var musicBars by musicBarsP
    val musicBarCountP = pref("musicBarCount", 32); var musicBarCount by musicBarCountP
    val sliderStyleP = pref("sliderStyle", -1); var sliderStyle by sliderStyleP      // -1 follows the theme
    val knobStyleP = pref("knobStyle", -1); var knobStyle by knobStyleP
    val seenNoticesP = pref("seenNotices", ""); var seenNotices by seenNoticesP
    val deepDetectP = pref("deepDetect", true); var deepDetect by deepDetectP
    val visualNameP = pref("visualName", "Sonic Terrain"); var visualName by visualNameP
    val visualFavsP = pref("visualFavs", ""); var visualFavs by visualFavsP
    val visualQualityP = pref("visualQuality", 2); var visualQuality by visualQualityP
    val pageAnimP = pref("pageAnim", 3); var pageAnim by pageAnimP                  // 0 fade, 1 slide, 2 zoom, 3 flip, 4 depth
    val lastTabP = pref("lastTab", 0); var lastTab by lastTabP
    val lastEqTabP = pref("lastEqTab", 0); var lastEqTab by lastEqTabP
    val lastSectionsP = pref("lastSections", "Tone"); var lastSections by lastSectionsP
    val startAnimP = pref("startAnim", true); var startAnim by startAnimP
    val appIconP = pref("appIcon", 0); var appIcon by appIconP
    val vizColorP = pref("vizColor", 0); var vizColor by vizColorP
    val safeVolumeP = pref("safeVolume", true); var safeVolume by safeVolumeP
    val autoBackupP = pref("autoBackup", true); var autoBackup by autoBackupP
    val lastBackupP = pref("lastBackup", 0L); var lastBackup by lastBackupP
    val autoSwitchP = pref("autoSwitch", true); var autoSwitch by autoSwitchP
    val spectrumStyleP = pref("spectrumStyle", 0); var spectrumStyle by spectrumStyleP  // 0 bars, 1 line, 2 dots
    val spectrumFallP = pref("spectrumFall", 1.5f); var spectrumFall by spectrumFallP   // dB per frame
    val spectrumOnEqP = pref("spectrumOnEq", true); var spectrumOnEq by spectrumOnEqP
    val peakHoldP = pref("peakHold", true); var peakHold by peakHoldP
    val vizFpsP = pref("vizFps", 30); var vizFps by vizFpsP
    val vizFloorP = pref("vizFloor", -84f); var vizFloor by vizFloorP
    val highContrastP = pref("highContrast", false); var highContrast by highContrastP
    val largeTargetsP = pref("largeTargets", false); var largeTargets by largeTargetsP
    val textScaleP = pref("textScale", 1f); var textScale by textScaleP
    val reduceMotionP = pref("reduceMotion", false); var reduceMotion by reduceMotionP
    val dspRateP = pref("dspRate", 48000); var dspRate by dspRateP
    val dspBufferP = pref("dspBuffer", 1); var dspBuffer by dspBufferP              // 0 low latency, 1 balanced, 2 stable
    val compactP = pref("compact", false); var compact by compactP

    fun init(ctx: Context) { val p = ctx.getSharedPreferences("mox", Context.MODE_PRIVATE); sp = p; all.forEach { it.load(p) } }
    fun toJson() = JSONObject().also { o -> all.forEach { if (it.key != "lastBackup") o.put(it.key, it.get()) } }
    fun fromJson(o: JSONObject) { all.forEach { if (o.has(it.key) && it.key != "lastBackup") it.setAny(o.opt(it.key)) } }
    fun reset() { all.forEach { @Suppress("UNCHECKED_CAST") (it as Pref<Any>).set(it.def) } }
}
