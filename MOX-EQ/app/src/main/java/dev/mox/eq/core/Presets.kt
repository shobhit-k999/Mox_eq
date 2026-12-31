package dev.mox.eq.core

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Preset library: read-only built-ins plus user presets stored in presets.json. */
object PresetStore {
    val list = mutableStateListOf<Preset>()
    private val favBuiltin = HashSet<String>()
    fun newId() = UUID.randomUUID().toString()

    fun init() {
        val o = Store.readJson("presets.json")
        favBuiltin.clear()
        o?.optJSONArray("builtinFavorites")?.let { for (i in 0 until it.length()) favBuiltin.add(it.optString(i)) }
        val user = ArrayList<Preset>()
        if (o != null) {
            val r = PresetCodec.decode(JSONObject().put("format", MOX_FORMAT).put("version", MOX_VERSION).put("type", "library")
                .put("presets", o.optJSONArray("presets") ?: JSONArray()).toString()) { it.ifEmpty { newId() } }
            if (r.presets.isNotEmpty()) user.addAll(r.presets.distinctBy { it.id })
        }
        rebuild(user)
    }

    private fun rebuild(user: List<Preset>) {
        list.clear()
        list.addAll(Builtins.list.map { it.copy(favorite = it.id in favBuiltin) })
        list.addAll(user)
    }

    val user: List<Preset> get() = list.filter { !it.builtin }
    fun find(id: String?): Preset? = if (id == null) null else list.firstOrNull { it.id == id }

    fun toJson(): JSONObject = JSONObject().put("version", MOX_VERSION)
        .put("presets", JSONArray().also { a -> user.forEach { a.put(PresetCodec.encode(it)) } })
        .put("builtinFavorites", JSONArray(favBuiltin.toList()))

    private fun save() { Store.write("presets.json", toJson().toString()) }

    private fun unique(name: String, exceptId: String? = null): String {
        var n = name; var i = 2
        while (list.any { it.name.equals(n, true) && it.id != exceptId }) n = "$name ${i++}"
        return n
    }

    /** Saves the live configuration as a new user preset and makes it the active one. */
    fun saveCurrent(name: String, category: String = PresetCodec.USER): Preset {
        val p = Preset(newId(), unique(PresetCodec.cleanName(name).ifEmpty { "Custom" }), category, false, false, AudioState.config())
        list.add(p); save()
        AudioState.presetId = p.id; AudioState.presetName = p.name; AudioState.edited = false; AudioState.apply()
        AppLog.add(0, "Saved preset ${p.name}", "DATA")
        return p
    }

    private fun replace(id: String, f: (Preset) -> Preset): Preset? {
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return null
        list[i] = f(list[i]); save()
        return list[i]
    }

    /** Overwrites a user preset with the live configuration (the "edit" workflow). */
    fun update(id: String) { replace(id) { it.copy(config = AudioState.config()) }?.let {
        AudioState.presetId = it.id; AudioState.presetName = it.name; AudioState.edited = false; AppLog.add(0, "Updated preset ${it.name}", "DATA") } }

    fun rename(id: String, name: String) {
        val n = PresetCodec.cleanName(name); if (n.isEmpty()) return
        replace(id) { it.copy(name = unique(n, id)) }?.let { if (AudioState.presetId == id) AudioState.presetName = it.name }
    }
    fun setCategory(id: String, c: String) { replace(id) { it.copy(category = PresetCodec.cleanName(c).ifEmpty { PresetCodec.USER }) } }

    fun toggleFavorite(id: String) {
        val p = find(id) ?: return
        if (p.builtin) { if (!favBuiltin.remove(id)) favBuiltin.add(id) }
        replace(id) { it.copy(favorite = !it.favorite) }
    }

    fun duplicate(id: String): Preset? {
        val p = find(id) ?: return null
        val c = Preset(newId(), unique(p.name + " copy"), if (p.builtin) PresetCodec.USER else p.category, false, false, p.config)
        list.add(c); save(); return c
    }

    fun delete(id: String) {
        val p = find(id) ?: return
        if (p.builtin) return
        list.remove(p); save()
        AppLog.add(0, "Deleted preset ${p.name}", "DATA")
    }

    /** Adds already validated presets. Imported presets are never applied automatically. */
    fun addAll(ps: List<Preset>): Int {
        ps.forEach { list.add(it.copy(id = newId(), name = unique(it.name), builtin = false)) }
        save(); return ps.size
    }

    fun import(text: String): ImportResult {
        val r = PresetCodec.decode(text) { newId() }
        r.warnings.forEach { AppLog.add(1, "Import: $it", "DATA") }
        if (r.error != null) AppLog.add(2, "Import failed: ${r.error}", "DATA")
        else { addAll(r.presets); AppLog.add(0, "Imported ${r.presets.size} preset(s)", "DATA") }
        return r
    }

    /** Removes all user presets and built-in favourites. Callers create a backup first. */
    fun restoreDefaults() { favBuiltin.clear(); rebuild(emptyList()); save(); AppLog.add(0, "Preset library restored to defaults", "DATA") }

    fun replaceUser(ps: List<Preset>, favs: List<String>) {
        favBuiltin.clear(); favBuiltin.addAll(favs.filter { f -> Builtins.list.any { it.id == f } })
        rebuild(ps.filter { !it.id.startsWith("builtin:") && it.id.isNotEmpty() }.distinctBy { it.id }.map { it.copy(builtin = false) }); save()
    }
    fun builtinFavorites(): List<String> = favBuiltin.toList()
}
