package dev.mox.eq.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

const val THEME_FORMAT = "moxtheme"
const val THEME_VERSION = 1

object Style { const val SWISS = 0; const val SKEUO = 1; const val GRAPHITE = 2; const val GLASS = 3; const val MOX = 4
    val labels = listOf("Swiss Minimal", "Skeuomorphic", "Studio Graphite", "Liquid Glass", "MOX Black")
    val short = listOf("Swiss", "Skeuo", "Graphite", "Glass", "MOX")
    val keys = listOf("swiss", "skeuo", "graphite", "glass", "mox") }
val FONT_KEYS = listOf("sans", "serif", "mono", "cursive", "condensed")
val FONT_LABELS = listOf("Sans", "Serif", "Mono", "Script", "Condensed")

/** A theme is pure data (colours are ARGB ints). Rendering lives in ui/, storage here. Format: docs/THEME_FORMAT.md. */
data class ThemeSpec(val id: String, val name: String, val builtin: Boolean, val style: Int, val dark: Boolean,
                     val accent: Int, val background: Int, val surface: Int, val text: Int,
                     val font: Int = 0, val fontScale: Float = 1f, val radius: Float = 0f,
                     val button: Int = style, val slider: Int = style, val knob: Int = style, val card: Int = style,
                     val motion: Float = 1f, val blur: Float = .5f, val wallpaper: String = "") {
    fun withMode(d: Boolean): ThemeSpec = if (d == dark) this else Themes.palette(style, d).let { copy(dark = d, background = it[0], surface = it[1], text = it[2]) }
}

object Themes {
    private fun c(v: Long) = v.toInt()
    /** background, surface, text for each style in light and dark. */
    fun palette(style: Int, dark: Boolean): IntArray = when (style) {
        Style.SWISS -> if (dark) intArrayOf(c(0xFF000000), c(0xFF000000), c(0xFFF5F5F2)) else intArrayOf(c(0xFFFFFFFF), c(0xFFF1F1EE), c(0xFF0A0A0A))
        Style.SKEUO -> if (dark) intArrayOf(c(0xFF25272B), c(0xFF3A3D43), c(0xFFECE9E2)) else intArrayOf(c(0xFFC4C7CC), c(0xFFE2E4E7), c(0xFF1E2024))
        Style.GRAPHITE -> if (dark) intArrayOf(c(0xFF101214), c(0xFF1B1E21), c(0xFFD9DDE0)) else intArrayOf(c(0xFFE4E6E8), c(0xFFF5F6F7), c(0xFF15181A))
        Style.MOX -> if (dark) intArrayOf(c(0xFF000000), c(0xFF111116), c(0xFFEDEBF5)) else intArrayOf(c(0xFFF6F5FA), c(0xFFFFFFFF), c(0xFF16141C))
        else -> if (dark) intArrayOf(c(0xFF05060A), c(0xFFFFFFFF), c(0xFFF5F5F7)) else intArrayOf(c(0xFFF2F2F7), c(0xFFFFFFFF), c(0xFF1C1C1E))
    }
    private fun base(id: String, style: Int, dark: Boolean, accent: Long, font: Int, radius: Float, motion: Float) =
        palette(style, dark).let { ThemeSpec(id, Style.labels[style], true, style, dark, c(accent), it[0], it[1], it[2], font, 1f, radius, motion = motion) }
    val builtins = listOf(
        base("swiss", Style.SWISS, false, 0xFFE2231A, 0, 0f, .6f),
        base("skeuo", Style.SKEUO, true, 0xFFFFA62B, 4, 10f, 1f),
        base("graphite", Style.GRAPHITE, true, 0xFF3DDC84, 2, 4f, .8f),
        base("glass", Style.GLASS, true, 0xFF0A84FF, 0, 24f, 1f),
        base("mox", Style.MOX, true, 0xFF9B7BFF, 0, 16f, 1f))

    val custom = mutableStateListOf<ThemeSpec>()
    var active by mutableStateOf(builtins[0])
        private set
    private var previewing = false

    /** Applies an unsaved Theme Studio draft app-wide without writing it to storage. */
    fun preview(t: ThemeSpec) { previewing = true; active = t }
    fun clearPreview() { if (previewing) { previewing = false; resolve() } }
    lateinit var wallpaperDir: File
        private set

    fun init() {
        wallpaperDir = File(Store.dir, "wallpapers").apply { mkdirs() }
        custom.clear()
        Store.readJson("themes.json")?.optJSONArray("themes")?.let { a ->
            for (i in 0 until minOf(a.length(), 100)) a.optJSONObject(i)?.let { o -> decode(o, true)?.let { custom.add(it) } } }
        wallpaperDir.listFiles()?.forEach { f -> if (custom.none { it.wallpaper == f.name }) f.delete() }   // drop images no theme uses
        resolve()
    }
    val all: List<ThemeSpec> get() = builtins + custom
    fun find(id: String) = all.firstOrNull { it.id == id }

    /** Recomputes the active theme from the selected id and the light/dark preference (which applies to built-in themes). */
    fun resolve() {
        previewing = false
        val t = find(Prefs.themeId) ?: builtins[0]
        active = if (t.builtin && Prefs.themeMode >= 0) t.withMode(Prefs.themeMode == 1) else t
    }
    fun select(id: String) { Prefs.themeId = id; resolve() }
    private fun save() { Store.write("themes.json", JSONObject().put("version", THEME_VERSION).put("themes", JSONArray().also { a -> custom.forEach { a.put(encode(it, true)) } }).toString()) }

    /** Stores a custom theme (new or updated) and returns it. */
    fun put(t: ThemeSpec): ThemeSpec {
        val s = t.copy(id = if (t.builtin || t.id.isEmpty()) UUID.randomUUID().toString() else t.id, builtin = false,
            name = PresetCodec.cleanName(t.name).ifEmpty { "My theme" })
        val i = custom.indexOfFirst { it.id == s.id }
        if (i >= 0) custom[i] = s else custom.add(s)
        save(); resolve(); return s
    }
    fun delete(id: String) {
        val t = custom.firstOrNull { it.id == id } ?: return
        custom.remove(t)
        if (t.wallpaper.isNotEmpty() && custom.none { it.wallpaper == t.wallpaper }) File(wallpaperDir, t.wallpaper).delete()
        if (Prefs.themeId == id) Prefs.themeId = builtins[t.style].id
        save(); resolve()
    }

    private fun hex(c: Int) = "#%08X".format(c)
    private fun color(s: String?, def: Int): Int {
        val h = s?.trim()?.removePrefix("#") ?: return def
        return try { when (h.length) { 6 -> (0xFF000000 or h.toLong(16)).toInt(); 8 -> h.toLong(16).toInt(); else -> def } } catch (e: Exception) { def }
    }

    /** [local] keeps the id and wallpaper file name (internal store); exported files never reference local files. */
    fun encode(t: ThemeSpec, local: Boolean = false): JSONObject = JSONObject().put("format", THEME_FORMAT).put("version", THEME_VERSION)
        .put("name", t.name).put("style", Style.keys[t.style]).put("dark", t.dark)
        .put("colors", JSONObject().put("accent", hex(t.accent)).put("background", hex(t.background)).put("surface", hex(t.surface)).put("text", hex(t.text)))
        .put("typography", JSONObject().put("family", FONT_KEYS[t.font]).put("scale", t.fontScale.toDouble()))
        .put("shape", JSONObject().put("radius", t.radius.toDouble()))
        .put("controls", JSONObject().put("button", Style.keys[t.button]).put("slider", Style.keys[t.slider]).put("knob", Style.keys[t.knob]).put("card", Style.keys[t.card]))
        .put("motion", t.motion.toDouble()).put("blur", t.blur.toDouble())
        .apply { if (local) { put("id", t.id); put("wallpaper", t.wallpaper) } }

    /** Validates a theme object; returns null when it is not a usable MOX theme. Out-of-range numbers are clamped. */
    fun decode(o: JSONObject, local: Boolean = false): ThemeSpec? {
        if (o.optString("format") != THEME_FORMAT || o.optInt("version", -1) !in 1..THEME_VERSION) return null
        val style = Style.keys.indexOf(o.optString("style")); if (style < 0) return null
        val name = PresetCodec.cleanName(o.optString("name")).ifEmpty { return null }
        val dark = o.optBoolean("dark", true); val pal = palette(style, dark)
        val col = o.optJSONObject("colors"); val ty = o.optJSONObject("typography"); val ctl = o.optJSONObject("controls")
        fun st(k: String) = Style.keys.indexOf(ctl?.optString(k) ?: "").let { if (it < 0) style else it }
        fun num(v: Double, lo: Float, hi: Float, def: Float) = if (v.isNaN()) def else v.toFloat().coerceIn(lo, hi)
        val wp = if (local) o.optString("wallpaper").takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,80}")) && File(wallpaperDir, it).exists() } ?: "" else ""
        return ThemeSpec(if (local) o.optString("id").ifEmpty { UUID.randomUUID().toString() } else "", name, false, style, dark,
            color(col?.optString("accent"), builtins[style].accent) or (0xFF shl 24), color(col?.optString("background"), pal[0]) or (0xFF shl 24),
            color(col?.optString("surface"), pal[1]) or (0xFF shl 24), color(col?.optString("text"), pal[2]) or (0xFF shl 24),
            FONT_KEYS.indexOf(ty?.optString("family") ?: "").coerceAtLeast(0), num(ty?.optDouble("scale", 1.0) ?: 1.0, .8f, 1.4f, 1f),
            num(o.optJSONObject("shape")?.optDouble("radius", 8.0) ?: 8.0, 0f, 32f, 8f), st("button"), st("slider"), st("knob"), st("card"),
            num(o.optDouble("motion", 1.0), 0f, 1f, 1f), num(o.optDouble("blur", .5), 0f, 1f, .5f), wp)
    }

    fun import(text: String): ThemeSpec? {
        if (text.length > 200_000) return null
        val t = try { decode(JSONObject(text)) } catch (e: Exception) { null }
        if (t == null) { AppLog.add(2, "Theme import failed: not a valid .moxtheme file", "DATA"); return null }
        return put(t).also { AppLog.add(0, "Imported theme ${it.name}", "DATA") }
    }
    fun customJson() = JSONArray().also { a -> custom.forEach { a.put(encode(it)) } }
    fun restore(a: JSONArray) { for (i in 0 until minOf(a.length(), 100)) a.optJSONObject(i)?.let { o -> decode(o)?.let { t ->
        if (custom.none { it.name == t.name }) custom.add(t.copy(id = UUID.randomUUID().toString())) } }; save() }
}
