package dev.mox.eq.core

import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** An audio output Android currently reports. kind: 0 phone speaker, 1 wired, 2 Bluetooth, 3 USB. */
class Output(val kind: Int, val name: String, val type: Int)

/**
 * A device profile. [kind] and [match] decide when it is picked automatically (kind -1 = manual only, blank match = any device of that kind).
 * [config] is the profile's own EQ; when it is null the assigned [presetId] is used.
 */
class DeviceProfile(val id: String, val name: String, val category: Int, val kind: Int, val match: String,
                    val presetId: String?, val config: EqConfig?, val configName: String, val auto: Boolean) {
    fun copy(name: String = this.name, category: Int = this.category, kind: Int = this.kind, match: String = this.match,
             presetId: String? = this.presetId, config: EqConfig? = this.config, configName: String = this.configName, auto: Boolean = this.auto) =
        DeviceProfile(id, name, category, kind, match, presetId, config, configName, auto)
}

object Profiles {
    val categories = listOf("Wired headphones", "Wired earphones", "Bluetooth headphones", "Bluetooth earphones", "Speakers", "Custom devices")
    val kinds = listOf("Phone speaker", "Wired", "Bluetooth", "USB")
    val outputs = mutableStateListOf<Output>()
    val list = mutableStateListOf<DeviceProfile>()
    var route by mutableStateOf<Output?>(null)
    var activeId by mutableStateOf<String?>(null)
    /** True when the user picked the active profile by hand; automatic switching resumes on the next route change. */
    var manual by mutableStateOf(false)
    val routeKind: Int get() = route?.kind ?: 0
    val active: DeviceProfile? get() = list.firstOrNull { it.id == activeId }
    val routeName: String get() = route?.let { if (it.kind == 0) "Phone speaker" else it.name.ifBlank { kinds[it.kind] } } ?: "Unknown output"

    fun kindOf(type: Int): Int? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 0
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_AUX_LINE -> 1
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_HEARING_AID, 26 /* BLE_HEADSET */, 27 /* BLE_SPEAKER */ -> 2
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> 3
        else -> null
    }

    fun init() {
        val o = Store.readJson("devices.json")
        list.clear()
        if (o != null) { fromJson(o); activeId = o.optString("active").ifEmpty { null } }
        ensureMain()
    }

    private val mainNames = listOf("Phone speaker", "Wired output", "Bluetooth output", "USB output")
    private val mainCategories = intArrayOf(4, 0, 2, 0)

    /** One general profile per kind of output always exists. */
    private fun ensureMain() {
        var added = false
        for (k in 0..3) if (list.none { it.kind == k && it.match.isBlank() }) {
            list.add(DeviceProfile(newId(), mainNames[k], mainCategories[k], k, "", null, null, "", true)); added = true
        }
        if (added) save()
    }
    fun isMain(p: DeviceProfile) = p.kind >= 0 && p.match.isBlank() && list.firstOrNull { it.kind == p.kind && it.match.isBlank() }?.id == p.id

    /** A Bluetooth or USB device seen for the first time gets its own profile, starting from the general one's sound. */
    private fun ensureDevice(o: Output) {
        if ((o.kind != 2 && o.kind != 3) || o.name.isBlank() || list.any { it.kind == o.kind && PresetCodec.cleanName(it.match).equals(PresetCodec.cleanName(o.name), true) }) return
        val base = list.firstOrNull { it.kind == o.kind && it.match.isBlank() }
        val p = create(o.name, mainCategories[o.kind], o.kind, o.name)
        if (base != null) replace(p.id) { it.copy(presetId = base.presetId, config = base.config, configName = base.configName) }
    }
    private fun newId() = UUID.randomUUID().toString()

    fun toJson(): JSONObject = JSONObject().put("version", 1).put("active", activeId ?: "").put("profiles", JSONArray().also { a ->
        list.forEach { p -> a.put(JSONObject().put("id", p.id).put("name", p.name).put("category", p.category).put("kind", p.kind).put("match", p.match)
            .put("preset", p.presetId ?: "").put("configName", p.configName).put("auto", p.auto).apply { p.config?.let { put("config", it.toJson()) } }) }
    })

    /** Tolerant reader used for both the store and backup restore; invalid entries are skipped. */
    fun fromJson(o: JSONObject) {
        val a = o.optJSONArray("profiles") ?: return
        val out = ArrayList<DeviceProfile>()
        for (i in 0 until minOf(a.length(), 100)) {
            val p = a.optJSONObject(i) ?: continue
            val name = PresetCodec.cleanName(p.optString("name")); if (name.isEmpty()) continue
            val cfg = p.optJSONObject("config")?.let { try { EqConfig.fromJson(it) } catch (e: Exception) { null } }
            out.add(DeviceProfile(p.optString("id").ifEmpty { newId() }, name, p.optInt("category", 5).coerceIn(0, 5), p.optInt("kind", -1).coerceIn(-1, 3),
                PresetCodec.cleanName(p.optString("match")), p.optString("preset").ifEmpty { null }, cfg, PresetCodec.cleanName(p.optString("configName")), p.optBoolean("auto", true)))
        }
        if (out.isNotEmpty()) { list.clear(); list.addAll(out.distinctBy { it.id }) }
    }
    fun save() { Store.write("devices.json", toJson().toString()) }

    private fun replace(id: String, f: (DeviceProfile) -> DeviceProfile) { val i = list.indexOfFirst { it.id == id }; if (i >= 0) { list[i] = f(list[i]); save() } }

    fun create(name: String, category: Int, kind: Int, match: String): DeviceProfile {
        val p = DeviceProfile(newId(), PresetCodec.cleanName(name).ifEmpty { "Device" }, category, kind, match.trim(), null, null, "", true)
        list.add(p); save(); AppLog.add(0, "Created device profile ${p.name}", "DEV"); return p
    }
    fun rename(id: String, name: String) { val n = PresetCodec.cleanName(name); if (n.isNotEmpty()) replace(id) { it.copy(name = n) } }
    fun setCategory(id: String, c: Int) = replace(id) { it.copy(category = c) }
    fun setAuto(id: String, v: Boolean) = replace(id) { it.copy(auto = v) }
    fun bind(id: String, kind: Int, match: String) = replace(id) { it.copy(kind = kind, match = match) }
    fun delete(id: String) { if (list.any { it.id == id && isMain(it) }) return; list.removeAll { it.id == id }; if (activeId == id) activeId = null; save() }

    /** Assigning a preset clears the profile's own EQ so the preset is what loads next time. */
    fun assignPreset(id: String, presetId: String?) {
        replace(id) { it.copy(presetId = presetId, config = null, configName = "") }
        if (id == activeId) PresetStore.find(presetId)?.let { AudioState.applyPreset(it, "Profile") }
    }
    fun saveCurrent(id: String) {
        replace(id) { it.copy(config = AudioState.config(), configName = AudioState.presetName) }
        AppLog.add(0, "Saved current EQ to profile ${list.firstOrNull { it.id == id }?.name}", "DEV")
    }
    fun clearConfig(id: String) = replace(id) { it.copy(config = null, configName = "") }

    /** Makes a profile active. The outgoing profile keeps the live EQ as its own configuration (per-device memory). */
    fun select(id: String, byUser: Boolean, fire: Boolean = true) {
        val p = list.firstOrNull { it.id == id } ?: return
        val old = active
        if (old != null && old.id != id) replace(old.id) { it.copy(config = AudioState.config(), configName = AudioState.presetName) }
        activeId = id; manual = byUser
        val cfg = p.config
        val preset = PresetStore.find(p.presetId)
        when {
            cfg != null -> AudioState.load(cfg, p.presetId, p.configName.ifEmpty { p.name }, keepSticky = false)
            preset != null -> AudioState.load(preset.config, preset.id, preset.name, keepLayout = preset.builtin)
            else -> AudioState.apply()
        }
        AudioState.remember("Profile", p.name)
        save()
        AppLog.add(0, "Device profile: ${p.name}" + if (byUser) " (manual)" else " (automatic)", "DEV")
        if (fire) Automation.fire(Trigger.PROFILE, id)
    }

    fun matchFor(o: Output): DeviceProfile? {
        val c = list.filter { it.auto && it.kind == o.kind }
        return c.firstOrNull { it.match.isNotBlank() && it.match.equals(o.name, true) } ?: c.firstOrNull { it.match.isBlank() }
    }

    /**
     * Re-reads the outputs Android reports. Android has no public API for "the output music is playing on", so the active
     * route is inferred: Bluetooth, then USB, then wired, then the phone speaker. Manual selection is always available.
     */
    fun refresh(am: AudioManager, initial: Boolean = false) {
        val found = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d -> kindOf(d.type)?.let { // Some phones report a plain 3.5 mm headset by its internal driver name.
            val raw = d.productName?.toString()?.trim() ?: ""
            Output(it, if (it == 1 && (raw.isEmpty() || raw.equals("h2w", true))) "Wired headphones" else raw, d.type) } }
            .distinctBy { it.kind to it.name }
        outputs.clear(); outputs.addAll(found)
        ensureMain()
        found.forEach { ensureDevice(it) }
        val r = listOf(2, 3, 1, 0).firstNotNullOfOrNull { k -> found.firstOrNull { it.kind == k } }
        val changed = r?.kind != route?.kind || r?.name != route?.name
        route = r
        if (!changed && !initial) return
        if (r != null) AppLog.add(0, "Output: ${routeName} (${kinds[r.kind]})", "DEV")
        val m = r?.let { matchFor(it) }
        if (Prefs.autoSwitch && m != null && m.id != activeId) select(m.id, false) else AudioState.apply()
        if (initial) AudioState.openWithTenBands()
    }
}
