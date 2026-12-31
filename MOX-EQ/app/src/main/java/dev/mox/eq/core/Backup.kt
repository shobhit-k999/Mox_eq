package dev.mox.eq.core

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Full configuration export/import plus rotating local backups in app-private storage. Format: docs/PRESET_FORMAT.md. */
object Backup {
    val files = mutableStateListOf<String>()
    private val dir: File get() = File(Store.dir, "backups").apply { mkdirs() }

    fun bundle(): JSONObject = JSONObject().put("format", MOX_FORMAT).put("version", MOX_VERSION).put("type", "backup")
        .put("app", dev.mox.eq.BuildConfig.VERSION_NAME).put("created", System.currentTimeMillis())
        .put("presets", JSONArray().also { a -> PresetStore.user.forEach { a.put(PresetCodec.encode(it)) } })
        .put("builtinFavorites", JSONArray(PresetStore.builtinFavorites()))
        .put("themes", Themes.customJson()).put("devices", Profiles.toJson()).put("rules", Automation.toJson(false))
        .put("state", AudioState.toJson()).put("prefs", Prefs.toJson())

    fun refresh() { files.clear(); files.addAll(dir.listFiles()?.filter { it.extension == "json" }?.map { it.name }?.sortedDescending() ?: emptyList()) }

    /** Writes a local backup and keeps the newest ten. */
    fun local(reason: String): String? = try {
        val name = "backup-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json"
        File(dir, name).writeText(bundle().toString())
        dir.listFiles()?.sortedByDescending { it.name }?.drop(10)?.forEach { it.delete() }
        Prefs.lastBackup = System.currentTimeMillis(); refresh()
        AppLog.add(0, "Local backup created ($reason)", "DATA"); name
    } catch (e: Exception) { AppLog.add(2, "Backup failed: ${e.message}", "DATA", error = e); null }

    fun daily() { if (Prefs.autoBackup && System.currentTimeMillis() - Prefs.lastBackup > 24 * 3600_000L) local("daily") else refresh() }
    fun read(name: String): String? = try { File(dir, File(name).name).readText() } catch (e: Exception) { null }
    fun delete(name: String) { File(dir, File(name).name).delete(); refresh() }

    /** Validates a backup, saves the current configuration first, then replaces it. Returns an error message or null. */
    fun restore(text: String): String? {
        if (text.length > 8_000_000) return "file is too large"
        val o = try { JSONObject(text) } catch (e: Exception) { return "not a valid JSON file" }
        if (o.optString("format") != MOX_FORMAT || o.optString("type") != "backup") return "not a MOX-EQ backup file"
        val v = o.optInt("version", -1)
        if (v < 2 || v > MOX_VERSION) return "unsupported backup version $v"
        local("before restore")
        val presets = PresetCodec.decode(JSONObject().put("format", MOX_FORMAT).put("version", MOX_VERSION).put("type", "library")
            .put("presets", o.optJSONArray("presets") ?: JSONArray()).toString()) { it.ifEmpty { PresetStore.newId() } }
        val favs = ArrayList<String>(); o.optJSONArray("builtinFavorites")?.let { for (i in 0 until it.length()) favs.add(it.optString(i)) }
        PresetStore.replaceUser(presets.presets, favs)
        o.optJSONArray("themes")?.let { Themes.restore(it) }
        o.optJSONObject("devices")?.let { Profiles.fromJson(it); Profiles.activeId = null; Profiles.save() }
        o.optJSONObject("rules")?.let { Automation.fromJson(it, false); Automation.save() }
        o.optJSONObject("prefs")?.let { Prefs.fromJson(it) }
        o.optJSONObject("state")?.let { val on = AudioState.on; AudioState.fromJson(it); AudioState.on = on; AudioState.apply() }
        Themes.resolve()
        AppLog.add(0, "Configuration restored (${presets.presets.size} presets, ${Profiles.list.size} profiles, ${Automation.rules.size} rules)", "DATA")
        return null
    }

    /** Erases every user-created item after writing a local backup. */
    fun factoryReset() {
        local("before reset")
        PresetStore.restoreDefaults(); Prefs.reset()
        listOf("devices.json", "rules.json", "themes.json").forEach { File(Store.dir, it).delete(); File(Store.dir, "$it.bak").delete() }
        Profiles.activeId = null; Profiles.init(); Automation.init(); Themes.init()
        AudioState.load(EqConfig.flat(), "builtin:flat", "Flat", keepSticky = false)
        AppLog.add(0, "All settings reset to defaults", "DATA")
    }
}
