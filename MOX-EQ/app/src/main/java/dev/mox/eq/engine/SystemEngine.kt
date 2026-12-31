package dev.mox.eq.engine

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.compose.runtime.*
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.BandLayouts
import dev.mox.eq.core.EqConfig
import dev.mox.eq.core.Prefs
import java.util.UUID

private class SysParams(val cfg: EqConfig, val volume: Float, val speaker: Boolean) {
    val filters = Curve.filters(cfg, volume, speaker)
    val protecting = speaker && cfg.fx("protect") > 0f
    val total = cfg.preamp + (if (protecting) minOf(cfg.fx("boost"), 4f) else cfg.fx("boost"))
    val bal = cfg.fx("balance")
    val ceil = if (protecting) minOf(cfg.fx("ceiling"), -3f) else cfg.fx("ceiling")
    fun gains(freqs: FloatArray) = Curve.response(filters, freqs).also { for (i in it.indices) it[i] = it[i].coerceIn(-36f, 18f) }
}

/** The Android AudioEffect objects attached to one audio session (0 = global output mix). */
private class EffectRack(val session: Int, val pkg: String) {
    private var dp: DynamicsProcessing? = null
    private var vz: Virtualizer? = null; private var bb: BassBoost? = null; private var le: LoudnessEnhancer? = null
    var vzBad = false; var bbBad = false; var leBad = false
    private var freqs = BandLayouts.freqs(31)

    private fun create(): DynamicsProcessing {
        var last: Exception? = null
        for (n in intArrayOf(31, 10)) try {
            freqs = BandLayouts.freqs(n)
            val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, n, true, 3, false, 0, true).build()
            val d = DynamicsProcessing(0, session, cfg)
            d.setPreEqAllChannelsTo(DynamicsProcessing.Eq(true, true, n))
            d.setMbcAllChannelsTo(DynamicsProcessing.Mbc(true, true, 3))
            AppLog.add(0, "DynamicsProcessing created on session $session ($n-band pre-EQ, 3-band compressor, limiter)", "ENG")
            return d
        } catch (e: Exception) { last = e }
        throw last ?: IllegalStateException("DynamicsProcessing unavailable")
    }

    fun apply(p: SysParams) {
        val d = dp ?: create().also { dp = it }
        val g = p.gains(freqs); val n = freqs.size
        for (i in 0 until n) {
            val cut = if (i == n - 1) 20000f else kotlin.math.sqrt(freqs[i] * freqs[i + 1])
            d.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, cut, g[i]))
        }
        d.setInputGainbyChannel(0, p.total + if (p.bal > 0) -p.bal * .3f else 0f)
        d.setInputGainbyChannel(1, p.total + if (p.bal < 0) p.bal * .3f else 0f)
        d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, p.cfg.fx("limiter") > 0f, 0, 5f, 280f, 10f, p.ceil, 0f))
        val comp = p.cfg.fx("comp"); val gate = p.cfg.fx("gate")
        val amt = floatArrayOf(p.cfg.fx("cl") + comp, p.cfg.fx("cm") + comp, p.cfg.fx("ch") + comp + p.cfg.fx("deess"))
        val cuts = floatArrayOf(250f, 4000f, 20000f)
        for (b in 0 until 3) {
            val a = amt[b].coerceIn(0f, 100f) / 100f; val hi = b == 2
            d.setMbcBandAllChannelsTo(b, DynamicsProcessing.MbcBand(true, cuts[b], if (hi) 2f else 10f, if (hi) 50f else 100f,
                1f + 7f * a, -6f - 34f * a, 6f, gate, if (gate > -90f) 2f else 1f, 0f, a * 4f))
        }
        d.setEnabled(true)
        val virt = p.cfg.fx("virt"); val dbass = p.cfg.fx("dbass"); val lg = 0f
        if (!vzBad) try {
            if (virt > 0f || vz != null) { val v = vz ?: Virtualizer(0, session).also { vz = it }; v.setStrength((virt * 10).toInt().toShort()); v.setEnabled(virt > 0f) }
        } catch (e: Throwable) { vzBad = true; vz = null; AppLog.add(1, "Virtualizer unsupported on session $session: ${e.message}", "ENG") }
        if (!bbBad) try {
            if (dbass > 0f || bb != null) { val b = bb ?: BassBoost(0, session).also { bb = it }; b.setStrength((dbass * 10).toInt().toShort()); b.setEnabled(dbass > 0f) }
        } catch (e: Throwable) { bbBad = true; bb = null; AppLog.add(1, "BassBoost unsupported on session $session: ${e.message}", "ENG") }
        if (!leBad) try {
            if (lg > 0f || le != null) { val l = le ?: LoudnessEnhancer(session).also { le = it }; l.setTargetGain((lg * 100).toInt()); l.setEnabled(lg > 0f) }
        } catch (e: Throwable) { leBad = true; le = null; AppLog.add(1, "LoudnessEnhancer unsupported on session $session: ${e.message}", "ENG") }
    }

    fun bypass() { try { dp?.setEnabled(false); vz?.setEnabled(false); bb?.setEnabled(false); le?.setEnabled(false) } catch (e: Throwable) {} }
    fun release() { listOf(dp, vz, bb, le).forEach { try { it?.release() } catch (e: Throwable) {} }; dp = null; vz = null; bb = null; le = null }
}

/**
 * System engine: Android AudioEffect processing of other apps' audio.
 * Mode 0 attaches to the global output mix (session 0), which many but not all devices allow.
 * Mode 1 attaches to the sessions that players announce with the standard "open audio effect control session" broadcast.
 */
object SystemEngine {
    val sessions = mutableStateMapOf<Int, String>()
    var failure by mutableStateOf<String?>(null)
    /** Effect key -> whether the last attempt worked; filled in as effects are tried. */
    val unsupported = mutableStateMapOf<String, Boolean>()
    private val racks = HashMap<Int, EffectRack>()
    private var last: SysParams? = null; private var lastOn = false
    /** While the capture engine plays the processed copy, the original session is turned down to silence. */
    private val muters = HashMap<Int, DynamicsProcessing>()
    var muted by mutableIntStateOf(0)
        private set

    private fun unmute() { muters.values.forEach { try { it.release() } catch (_: Throwable) {} }; muters.clear(); muted = 0 }
    private fun muteOriginals() {
        muters.keys.filter { it !in sessions }.forEach { id -> try { muters.remove(id)?.release() } catch (_: Throwable) {} }
        for ((id, pkg) in sessions.toMap()) if (id !in muters) try {
            muters[id] = DynamicsProcessing(Int.MAX_VALUE, id, null).apply { setInputGainAllChannelsTo(-200f); setEnabled(true) }
            AppLog.add(0, "Original sound muted for $pkg (session $id)", "ENG")
        } catch (e: Throwable) { AppLog.add(1, "Could not mute the original of session $id: ${e.message}", "ENG") }
        muted = muters.size
    }
    /** Sessions the device refused. They are not retried on every change, only after a power cycle or a mode change. */
    private val refused = HashSet<Int>()

    fun installed(): Map<String, Boolean> {
        val types = try { AudioEffect.queryEffects()?.map { it.type } ?: emptyList() } catch (e: Throwable) { emptyList<UUID>() }
        return linkedMapOf("DynamicsProcessing (EQ, compressor, limiter)" to (AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING in types),
            "BassBoost" to (AudioEffect.EFFECT_TYPE_BASS_BOOST in types), "Virtualizer" to (AudioEffect.EFFECT_TYPE_VIRTUALIZER in types))
    }

    fun openSession(id: Int, pkg: String) {
        if (id <= 0) return
        sessions[id] = pkg
        AppLog.add(0, "Player session $id opened by $pkg", "ENG")
        last?.let { apply(lastOn, it.cfg, it.volume, it.speaker) }
    }
    fun closeSession(id: Int) {
        refused.remove(id)
        if (sessions.remove(id) != null) AppLog.add(0, "Player session $id closed", "ENG")
        racks.remove(id)?.release()
        muters.remove(id)?.release(); muted = muters.size
    }

    /** Returns the status line shown in the UI. */
    fun apply(on: Boolean, cfg: EqConfig, volume: Float, speaker: Boolean): String {
        val p = SysParams(cfg, volume, speaker); last = p
        val wasOn = lastOn
        if (on && !wasOn) refused.clear()
        lastOn = on
        if (on && CaptureEngine.running && !CaptureEngine.monitor) {
            // Our own effects on the original would process the sound twice and block the muting.
            racks.values.forEach { it.release() }; racks.clear()
            muteOriginals()
            return if (muted > 0) "Capture engine: original muted in $muted player(s)" else "Capture engine: the original sound is also playing"
        }
        unmute()
        if (!on) { if (wasOn) AppLog.add(0, "System effects bypassed", "ENG", detail = "activeRacks=${racks.size}"); racks.values.forEach { it.bypass() }; return "Bypassed" }
        if (!wasOn) AppLog.add(0, "System effects activation requested", "ENG", detail = "engineMode=${Prefs.engineMode}\nvolume=$volume\nspeaker=$speaker\nknownPlayerSessions=${sessions.size}\navailableEffects=${installed().filterValues { it }.keys.joinToString()}")
        val want: Map<Int, String> = if (Prefs.engineMode == 0) mapOf(0 to "output mix") else sessions.toMap()
        racks.keys.filter { it !in want }.forEach { racks.remove(it)?.release() }
        var okCount = 0
        for ((id, pkg) in want) {
            if (id in refused) continue
            val r = racks.getOrPut(id) { EffectRack(id, pkg) }
            try { r.apply(p); okCount++; failure = null }
            catch (e: Throwable) {
                failure = e.message ?: e.javaClass.simpleName
                AppLog.add(2, "System engine error on session $id: $failure", "ENG", error = e, detail = "session=$id\nclient=$pkg\nengineMode=${Prefs.engineMode}")
                r.release(); racks.remove(id); refused.add(id)
            }
            unsupported["virt"] = r.vzBad; unsupported["dbass"] = r.bbBad
        }
        return when {
            Prefs.engineMode == 0 && okCount == 1 -> "Active on the global output mix"
            Prefs.engineMode == 0 -> "Global output mix refused by this device. Try player-session mode in Settings, Audio."
            want.isEmpty() -> "Waiting for a player to announce its audio session"
            okCount == 0 -> "Could not attach to the player session"
            else -> "Active on $okCount player session" + if (okCount > 1) "s" else ""
        }
    }

    fun releaseAll() { unmute(); racks.values.forEach { it.release() }; racks.clear(); refused.clear(); failure = null }
}

/** One place that pushes a configuration to every engine. */
object Engines {
    fun apply(on: Boolean, cfg: EqConfig, volume: Float, speaker: Boolean) {
        dev.mox.eq.core.AudioState.status = try { SystemEngine.apply(on, cfg, volume, speaker) } catch (e: Throwable) { "Engine error: ${e.message}" }
        CaptureEngine.chain.configure(cfg, CaptureEngine.rate, volume, speaker)
        LabEngine.chain.configure(cfg, LabEngine.rate, 1f, false)
        if (!on && CaptureEngine.running) CaptureEngine.stop()
        MoxService.sync()
    }
}
