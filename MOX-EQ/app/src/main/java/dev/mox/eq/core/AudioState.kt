package dev.mox.eq.core

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import dev.mox.eq.engine.Curve
import dev.mox.eq.engine.Engines
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

fun Float.fmt(): String = if (this % 1f == 0f) toInt().toString() else "%.1f".format(this)
fun Float.db(): String = (if (this > 0f) "+" else "") + fmt()

class HistoryEntry(val time: Long, val kind: String, val name: String)

/** The live configuration the user is editing. Every change goes through apply(), which saves and updates all engines. */
object AudioState {
    var on by mutableStateOf(false)
    val freqs = mutableStateListOf<Float>()
    val gains = mutableStateListOf<Float>()
    var preamp by mutableFloatStateOf(0f)
    val filters = mutableStateListOf<Filter>()
    val fx = mutableStateMapOf<String, Float>()
    var presetId by mutableStateOf<String?>("builtin:flat")
    var presetName by mutableStateOf("Flat")
    var edited by mutableStateOf(false)
    var status by mutableStateOf("Off")
    /** Bumped on every change so graphs know when to recompute. */
    var revision by mutableIntStateOf(0)
    var slot by mutableIntStateOf(0)                 // A/B comparison: 0 off, 1 = A, 2 = B
    private val slots = arrayOfNulls<EqConfig>(3)
    private data class UndoPoint(val config: EqConfig, val presetId: String?, val presetName: String, val edited: Boolean)
    private val undoPoints = ArrayDeque<UndoPoint>()
    var canUndo by mutableStateOf(false)
        private set
    private val redoPoints = ArrayDeque<UndoPoint>()
    var canRedo by mutableStateOf(false)
        private set
    private var undoWindowOpen = false
    private val closeUndoWindow = Runnable { undoWindowOpen = false }
    val history = mutableStateListOf<HistoryEntry>()
    @Volatile var volume = 1f
    private val main = Handler(Looper.getMainLooper())
    private var pending = false; private var savePending = false
    private var ready = false

    fun g(k: String) = fx[k] ?: Fx.def(k)
    val speaker: Boolean get() = Profiles.routeKind == 0

    fun config(): EqConfig = EqConfig(freqs.toFloatArray(), gains.toFloatArray(), preamp, filters.toList(),
        fx.filter { (k, v) -> Fx.map[k] != null && v != Fx.def(k) })

    private fun snapshot() = UndoPoint(
        EqConfig(freqs.toFloatArray().copyOf(), gains.toFloatArray().copyOf(), preamp,
            filters.toList(), fx.toMap()), presetId, presetName, edited
    )

    /** Coalesces a continuous slider drag into one undo step. */
    private fun captureUndo() {
        if (!on) nudge++

        if (!ready) return
        if (!undoWindowOpen) {
            undoPoints.addLast(snapshot())
            while (undoPoints.size > 30) undoPoints.removeFirst()
            canUndo = undoPoints.isNotEmpty()
            redoPoints.clear(); canRedo = false   // a new edit starts a new branch
            undoWindowOpen = true
        }
        main.removeCallbacks(closeUndoWindow)
        main.postDelayed(closeUndoWindow, 650)
    }

    /** The next edit starts its own undo step, even if the last one was a moment ago. */
    fun newUndoStep() { main.removeCallbacks(closeUndoWindow); undoWindowOpen = false }

    fun undo() {
        val point = undoPoints.removeLastOrNull() ?: return
        main.removeCallbacks(closeUndoWindow)
        undoWindowOpen = false
        redoPoints.addLast(snapshot()); canRedo = true
        put(point.config, false)
        presetId = point.presetId
        presetName = point.presetName
        edited = point.edited
        canUndo = undoPoints.isNotEmpty()
        apply()
        AppLog.add(0, "Undo: restored previous EQ state", "EQ")
    }

    fun redo() {
        val point = redoPoints.removeLastOrNull() ?: return
        main.removeCallbacks(closeUndoWindow); undoWindowOpen = false
        undoPoints.addLast(snapshot()); canUndo = true
        put(point.config, false)
        presetId = point.presetId; presetName = point.presetName; edited = point.edited
        canRedo = redoPoints.isNotEmpty()
        apply()
        AppLog.add(0, "Redo: re-applied EQ state", "EQ")
    }

    private fun put(c: EqConfig, keepSticky: Boolean) {
        freqs.clear(); freqs.addAll(c.freqs.toList()); gains.clear(); gains.addAll(c.gains.toList())
        preamp = c.preamp; filters.clear(); filters.addAll(c.filters)
        for (d in Fx.all) if (!(keepSticky && d.key in Fx.sticky && d.key !in c.fx)) fx[d.key] = c.fx[d.key] ?: d.def
    }

    /** Replaces the live configuration. [keepLayout] re-samples the gains onto the current band layout. */
    fun load(c: EqConfig, id: String?, name: String, keepLayout: Boolean = false, keepSticky: Boolean = true) {
        captureUndo()
        val cur = freqs.toFloatArray()
        put(if (keepLayout && cur.isNotEmpty() && !cur.contentEquals(c.freqs)) EqConfig(cur, c.gainsFor(cur).round(), c.preamp, c.filters, c.fx) else c, keepSticky)
        presetId = id; presetName = name.replace(" (edited)", ""); edited = false
        apply()
    }

    private fun FloatArray.round() = FloatArray(size) { (this[it] * 2).roundToInt() / 2f }

    fun applyPreset(p: Preset, kind: String = "Preset") {
        load(p.config, p.id, p.name, keepLayout = p.builtin)
        remember(kind, p.name)
        AppLog.add(0, "Applied preset: ${p.name}", "EQ")
    }

    fun remember(kind: String, name: String) {
        history.add(0, HistoryEntry(System.currentTimeMillis(), kind, name))
        while (history.size > 20) history.removeAt(history.lastIndex)
    }

    /** A preset that has been changed is simply the person's own sound: "Custom". */
    private fun touch() {
        presetName = "Custom"
        edited = true; apply()
    }
    /** Counts edits tried while processing is off, so the power switch can draw attention to itself. */
    var nudge by mutableIntStateOf(0)
        private set
    fun setBand(i: Int, v: Float) { if (i in gains.indices) { captureUndo(); gains[i] = v.coerceIn(-15f, 15f); touch() } }
    fun setBandFreq(i: Int, f: Float): Boolean {
        if (i !in freqs.indices) return false
        val lo = if (i > 0) freqs[i - 1] * 1.05f else 10f; val hi = if (i < freqs.lastIndex) freqs[i + 1] / 1.05f else 24000f
        if (f < lo || f > hi) return false
        captureUndo(); freqs[i] = f; touch(); return true
    }
    fun setPreampDb(v: Float) { captureUndo(); preamp = v.coerceIn(-24f, 12f); touch() }
    /** Moving a detail control also switches its effect on, so that no control is silently without effect. */
    fun setFx(k: String, v: Float) {
        captureUndo(); fx[k] = Fx.clamp(k, v)
        Fx.parent[k]?.let { (main, start) -> if (g(main) == 0f && fx[k] != Fx.def(k)) fx[main] = start }
        if (k == "rtype") ReverbStyles.of(fx[k]!!.toInt()).forEach { (key, x) -> fx[key] = Fx.clamp(key, x) }
        touch()
    }

    /** Sets several effects as one undo step (echo styles). */
    fun setFxMany(values: Map<String, Float>) { captureUndo(); values.forEach { (k, v) -> fx[k] = Fx.clamp(k, v) }; touch() }
    fun setFilter(i: Int, f: Filter) { if (i in filters.indices) { captureUndo(); filters[i] = f; touch() } }
    fun addFilter() { if (filters.size < MAX_FILTERS) { captureUndo(); filters.add(Filter(FilterType.PEAK, 1000f, 0f, 1f)); touch() } }
    /** Copies filter [i] into a new slot right after it; returns the new index or -1 when the list is full. */
    fun duplicateFilter(i: Int): Int {
        if (i !in filters.indices || filters.size >= MAX_FILTERS) return -1
        captureUndo(); filters.add(i + 1, filters[i]); touch(); return i + 1
    }
    fun removeFilter(i: Int) { if (i in filters.indices) { captureUndo(); filters.removeAt(i); touch() } }

    fun setBandCount(n: Int) {
        captureUndo()
        val f = BandLayouts.freqs(n)
        val g = BandLayouts.interpolate(freqs.toFloatArray(), gains.toFloatArray(), f).round()
        freqs.clear(); freqs.addAll(f.toList()); gains.clear(); gains.addAll(g.toList())
        touch()
    }
    val customLayout: Boolean get() = !BandLayouts.freqs(freqs.size).contentEquals(freqs.toFloatArray())

    /** Brings the live layout back to 10 bands, keeping the shape of the curve. Custom layouts are left alone. */
    fun openWithTenBands() {
        if (!Prefs.tenBandStart || freqs.size == 10 || customLayout) return
        val f = BandLayouts.freqs(10)
        val g = BandLayouts.interpolate(freqs.toFloatArray(), gains.toFloatArray(), f)
        freqs.clear(); freqs.addAll(f.toList()); gains.clear(); g.forEach { gains.add((it * 2).roundToInt() / 2f) }
        apply()
    }

    fun resetEq() { captureUndo(); for (i in gains.indices) gains[i] = 0f; preamp = 0f; touch() }
    fun resetFx() { captureUndo(); Fx.all.forEach { fx[it.key] = it.def }; touch() }
    fun resetFilters() { captureUndo(); filters.clear(); touch() }

    /** Peak of the combined response in dB, including preamp and boost. Used for headroom and safety warnings. */
    fun peakDb(): Float {
        val c = config()
        return (Curve.response(Curve.filters(c, volume, speaker), Curve.logFreqs(96)).maxOrNull() ?: 0f) + preamp + g("boost")
    }

    /** Smooths the band curve and sets the preamp so the combined response does not exceed 0 dB. */
    fun tune() {
        captureUndo()
        val g = gains.toList(); val n = g.size
        for (i in 0 until n) gains[i] = ((g[maxOf(i - 1, 0)] * .25f + g[i] * .5f + g[minOf(i + 1, n - 1)] * .25f) * 2).roundToInt() / 2f
        fx["boost"] = minOf(g("boost"), 6f); fx["limiter"] = 1f
        preamp = 0f
        preamp = (-(maxOf(0f, peakDb()) * 2).roundToInt() / 2f).coerceIn(-24f, 0f)
        touch()
        AppLog.add(0, "Auto headroom: curve smoothed, preamp ${preamp.fmt()} dB, limiter on", "EQ")
    }

    fun warning(): String? {
        if (!Prefs.safeVolume) return null
        val pk = peakDb()
        return when {
            g("limiter") == 0f && pk > 0f -> "Limiter is off and the response peaks at +${pk.fmt()} dB. Loud passages will clip."
            g("boost") > 6f -> "Volume boost above 6 dB can damage hearing and speakers at high volume."
            pk > 12f -> "The response peaks at +${pk.fmt()} dB. Lower the preamp or use Auto headroom."
            else -> null
        }
    }

    // A/B comparison ---------------------------------------------------------------------------------------------
    fun hasSlot(i: Int) = slots[i] != null
    fun slotConfig(i: Int): EqConfig? = if (slot == i) null else slots[i]
    fun selectSlot(i: Int) {
        if (slot == i) return
        captureUndo()
        if (slot != 0) slots[slot] = config()
        val c = slots[i]
        if (c == null) slots[i] = config() else { put(c, false); edited = true }
        slot = i; apply()
    }
    fun copyToOther() { if (slot != 0) { slots[3 - slot] = config(); revision++ } }
    fun endCompare() { slots[1] = null; slots[2] = null; slot = 0; revision++ }

    fun setPower(v: Boolean) {
        if (on == v) return
        on = v; apply()
        if (!v) { dev.mox.eq.engine.CaptureEngine.stop(); dev.mox.eq.engine.LabEngine.stop() }
        AppLog.add(0, if (v) "Processing enabled" else "Processing disabled; effects bypassed", "SYS", detail = "preset=$presetName\nengineMode=${Prefs.engineMode}\npreamp=${preamp.fmt()} dB\nlimiter=${g("limiter")}")
    }

    // Persistence ------------------------------------------------------------------------------------------------
    fun toJson(): JSONObject = config().toJson().put("on", on).put("presetId", presetId ?: "").put("presetName", presetName).put("edited", edited)
        .put("history", JSONArray().also { a -> history.forEach { a.put(JSONObject().put("t", it.time).put("k", it.kind).put("n", it.name)) } })

    fun fromJson(o: JSONObject) {
        val c = try { EqConfig.fromJson(o) } catch (e: Exception) { AppLog.add(1, "Saved state unreadable (${e.message}); starting flat", "DATA"); EqConfig.flat() }
        put(c, false)
        undoPoints.clear(); canUndo = false; undoWindowOpen = false; redoPoints.clear(); canRedo = false
        presetId = o.optString("presetId").ifEmpty { null }; presetName = PresetCodec.cleanName(o.optString("presetName", "Custom")).ifEmpty { "Custom" }.replace(Regex("^Custom \\d+$"), "Custom")
        edited = o.optBoolean("edited", false); presetName = presetName.replace(" (edited)", ""); on = o.optBoolean("on", false)
        history.clear()
        o.optJSONArray("history")?.let { a -> for (i in 0 until minOf(a.length(), 20)) a.optJSONObject(i)?.let { h ->
            history.add(HistoryEntry(h.optLong("t"), h.optString("k").take(20), h.optString("n").take(64))) } }
    }

    fun init() {
        val o = Store.readJson("state.json")
        if (o != null) fromJson(o) else put(EqConfig.flat(), false)
        ready = true
        applyNow()
    }

    /** Coalesces rapid changes (slider drags) into at most one engine update per frame and one save per half second. */
    fun apply() {
        revision++
        if (!ready) return
        if (!pending) { pending = true; main.postDelayed({ pending = false; applyNow() }, 16) }
        if (!savePending) { savePending = true; main.postDelayed({ savePending = false; save() }, 500) }
    }

    fun applyNow() { Engines.apply(on, config(), volume, speaker) }
    fun save() { Store.write("state.json", toJson().toString()) }
}
