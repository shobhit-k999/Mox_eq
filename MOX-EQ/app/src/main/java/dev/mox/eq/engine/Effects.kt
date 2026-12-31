package dev.mox.eq.engine

import dev.mox.eq.core.EqConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/** Immutable parameter block of the creative effects rack, built off the audio thread. */
class RackParams(private val cfg: EqConfig, val sr: Int) {
    private fun v(k: String) = cfg.fx(k)
    private fun inc(hz: Float) = (2 * PI * hz / sr).toFloat()
    val gateOn = v("gate") > -89.5f
    val gateThr = 10f.pow(v("gate") / 20f)
    val drive = v("drive") / 100f
    val drivePre = 1f + 20f * drive
    /** Loudness compensation so that more drive adds harmonics rather than mostly level. */
    val driveComp = 1f / drivePre.pow(.6f)
    val hard = v("clip") > 0f
    val crushOn = v("bits") < 15.99f
    val crushSteps = 2f.pow(v("bits") - 1f)
    val down = v("down").roundToInt().coerceAtLeast(1)
    val wah = v("wah") / 100f
    val phaser = v("phaser") / 100f; val phaserInc = inc(v("phrate"))
    val flanger = v("flang") / 100f; val flangerInc = inc(v("flrate")); val flangerFb = v("flfb") / 100f
    val chorus = v("chorus") / 100f; val chorusInc = inc(v("chrate")); val chorusDepth = v("chdepth") / 100f * .005f * sr
    val vibrato = v("vib") / 100f; val vibratoInc = inc(v("vibrate"))
    val ring = v("ring") / 100f; val ringInc = inc(v("ringf"))
    val tremolo = v("trem") / 100f; val tremoloInc = inc(v("tremrate"))
    val pan = v("apan") / 100f; val panInc = inc(v("apanrate"))
    val expand = v("expand") / 100f; val expThr = v("expthr"); val expSlope = 3f * expand
    val tAtk = v("tatk") / 100f; val tSus = v("tsus") / 100f
    val rotary = v("rotary") / 100f; val rotaryInc = inc(if (v("rotfast") > 0f) 6.5f else .8f)
    val shiftOn = abs(v("fshift")) >= .5f; val shiftInc = inc(v("fshift"))
    val active = expand > 0f || tAtk != 0f || tSus != 0f || rotary > 0f || shiftOn || gateOn || drive > 0f || crushOn || down > 1 || wah > 0f || phaser > 0f || flanger > 0f || chorus > 0f ||
        vibrato > 0f || ring > 0f || tremolo > 0f || pan > 0f
}

/** Stereo delay line with linear-interpolated fractional read. Size is a power of two. */
private class ModDelay(size: Int) {
    private val mask = size - 1
    val l = FloatArray(size); val r = FloatArray(size)
    private var w = 0
    fun read(b: FloatArray, delay: Float): Float {
        val p = w - delay; val f = floor(p); val i = f.toInt(); val t = p - f
        val a = b[i and mask]; return a + (b[(i + 1) and mask] - a) * t
    }
    fun write(x: Float, y: Float) { l[w] = x; r[w] = y; w = (w + 1) and mask }
    fun clear() { l.fill(0f); r.fill(0f) }
}

/**
 * Creative effects: gate, overdrive, bit crusher, sample-rate reducer, auto-wah, phaser, flanger, chorus, vibrato,
 * ring modulator, tremolo and auto-pan. One instance per sample rate; process() allocates nothing and every
 * stage is skipped entirely while its amount is zero.
 */
class FxRack(val sr: Int) {
    private val size = Integer.highestOneBit((sr * .06f).toInt()) * 2
    private val chorusLine = ModDelay(size); private val flangerLine = ModDelay(size); private val vibratoLine = ModDelay(size)
    var outL = 0f; private set
    var outR = 0f; private set
    private var gateEnv = 0f; private var gateGain = 1f
    private val gateRel = 1f - exp(-1f / (.120f * sr)); private val gateOpen = 1f - exp(-1f / (.002f * sr)); private val gateClose = 1f - exp(-1f / (.080f * sr))
    private var holdL = 0f; private var holdR = 0f; private var holdN = 0
    private var wahEnv = 0f; private val wahAtk = 1f - exp(-1f / (.005f * sr)); private val wahRel = 1f - exp(-1f / (.120f * sr))
    private var wLowL = 0f; private var wBandL = 0f; private var wLowR = 0f; private var wBandR = 0f
    private val apX = FloatArray(8); private val apY = FloatArray(8); private var apA = 0f; private var apN = 0; private var phFbL = 0f; private var phFbR = 0f
    private var phPh = 0f; private var flPh = 0f; private var chPh = 0f; private var viPh = 0f; private var riPh = 0f; private var trPh = 0f; private var paPh = 0f
    private val twoPi = (2 * PI).toFloat()
    private var expEnv = 0f; private var expGain = 1f
    private val expAtk = 1f - exp(-1f / (.010f * sr)); private val expRel = 1f - exp(-1f / (.150f * sr)); private val expSm = 1f - exp(-1f / (.020f * sr))
    private var tFast = 0f; private var tSlow = 0f
    private val tFastK = 1f - exp(-1f / (.002f * sr)); private val tSlowK = 1f - exp(-1f / (.040f * sr))
    private val rotaryLine = ModDelay(size); private var roPh = 0f; private var roInc = 0f
    // 90-degree phase splitter for the frequency shifter: two chains of four all-pass sections (Olli Niemitalo's
    // published coefficients), stored squared. Index: channel * 8 + path * 4 + section.
    private val hA = floatArrayOf(.6923878f, .9360654322959f, .9882295226860f, .9987488452737f, .4021921162426f, .8561710882420f, .9722909545651f, .9952884791278f).let { c -> FloatArray(8) { c[it] * c[it] } }
    private val hx1 = FloatArray(16); private val hx2 = FloatArray(16); private val hy1 = FloatArray(16); private val hy2 = FloatArray(16)
    private val hDelay = FloatArray(2); private var shPh = 0f

    private fun hilbert(ch: Int, path: Int, x0: Float): Float {
        var x = x0
        for (k in 0 until 4) {
            val i = ch * 8 + path * 4 + k
            val y = hA[path * 4 + k] * (x + hy2[i]) - hx2[i] + 1e-18f
            hx2[i] = hx1[i]; hx1[i] = x; hy2[i] = hy1[i]; hy1[i] = y; x = y
        }
        return x
    }

    fun reset() {
        chorusLine.clear(); flangerLine.clear(); vibratoLine.clear(); rotaryLine.clear(); apX.fill(0f); apY.fill(0f)
        hx1.fill(0f); hx2.fill(0f); hy1.fill(0f); hy2.fill(0f); hDelay.fill(0f); expEnv = 0f; expGain = 1f; tFast = 0f; tSlow = 0f
        gateEnv = 0f; gateGain = 1f; holdN = 0; wahEnv = 0f; wLowL = 0f; wBandL = 0f; wLowR = 0f; wBandR = 0f; phFbL = 0f; phFbR = 0f
    }

    private fun adv(ph: Float, inc: Float): Float { val n = ph + inc; return if (n >= twoPi) n - twoPi else n }

    fun process(inL: Float, inR: Float, p: RackParams) {
        var l = inL; var r = inR
        if (p.gateOn) {
            val pk = maxOf(abs(l), abs(r))
            gateEnv = if (pk > gateEnv) pk else gateEnv + (pk - gateEnv) * gateRel
            val target = if (gateEnv >= p.gateThr) 1f else 0f
            gateGain += (target - gateGain) * (if (target > gateGain) gateOpen else gateClose)
            l *= gateGain; r *= gateGain
        }
        if (p.expand > 0f) {
            val pk = maxOf(abs(l), abs(r))
            expEnv += (pk - expEnv) * (if (pk > expEnv) expAtk else expRel)
            val under = p.expThr - 20f * kotlin.math.log10(expEnv + 1e-9f)
            val target = if (under > 0f) 10f.pow(-minOf(under * p.expSlope, 60f) / 20f) else 1f
            expGain += (target - expGain) * expSm
            l *= expGain; r *= expGain
        }
        if (p.tAtk != 0f || p.tSus != 0f) {
            // Fast and slow envelopes: their ratio is above 1 during an attack and below 1 while a sound dies away.
            val pk = maxOf(abs(l), abs(r))
            tFast += (pk - tFast) * tFastK; tSlow += (pk - tSlow) * tSlowK
            val ratio = (tFast + 1e-5f) / (tSlow + 1e-5f)
            val g = (if (ratio > 1f) ratio.pow(p.tAtk) else ratio.pow(-p.tSus)).coerceIn(.25f, 4f)
            l *= g; r *= g
        }
        if (p.drive > 0f) {
            val dl: Float; val dr: Float
            if (p.hard) { dl = (l * p.drivePre).coerceIn(-1f, 1f); dr = (r * p.drivePre).coerceIn(-1f, 1f) }
            else { dl = tanh(l * p.drivePre); dr = tanh(r * p.drivePre) }
            l = dl * p.driveComp; r = dr * p.driveComp
        }
        if (p.down > 1) {
            if (holdN == 0) { holdL = l; holdR = r }
            if (++holdN >= p.down) holdN = 0
            l = holdL; r = holdR
        }
        if (p.crushOn) { l = Math.round(l * p.crushSteps) / p.crushSteps; r = Math.round(r * p.crushSteps) / p.crushSteps }
        if (p.wah > 0f) {
            val pk = (abs(l) + abs(r)) * .5f
            wahEnv += (pk - wahEnv) * (if (pk > wahEnv) wahAtk else wahRel)
            // The envelope sweeps a band-pass from 300 Hz to 3 kHz (Chamberlin state-variable filter).
            val fc = 300f * 10f.pow((wahEnv * 4f).coerceAtMost(1f))
            val f = (twoPi * fc / sr).coerceAtMost(.9f)
            wLowL += f * wBandL; wBandL += f * (l - wLowL - .3f * wBandL) + 1e-18f
            wLowR += f * wBandR; wBandR += f * (r - wLowR - .3f * wBandR) + 1e-18f
            l += (wBandL * 1.6f - l) * p.wah; r += (wBandR * 1.6f - r) * p.wah
        }
        if (p.phaser > 0f) {
            if (apN == 0) {   // coefficient at control rate: tan() every 32 samples, not every sample
                val fc = 200.0 * 10.0.pow((sin(phPh) + 1.0) * .5)
                val t = tan(PI * fc / sr); apA = ((t - 1) / (t + 1)).toFloat()
            }
            apN = (apN + 1) and 31; phPh = adv(phPh, p.phaserInc)
            var a = l + phFbL * .5f; var b = r + phFbR * .5f
            for (k in 0 until 4) {
                val ya = apA * a + apX[k] - apA * apY[k]; apX[k] = a; apY[k] = ya + 1e-18f; a = ya
                val yb = apA * b + apX[k + 4] - apA * apY[k + 4]; apX[k + 4] = b; apY[k + 4] = yb + 1e-18f; b = yb
            }
            phFbL = a; phFbR = b
            l += (a - l) * p.phaser * .5f; r += (b - r) * p.phaser * .5f
        }
        if (p.flanger > 0f) {
            val s = sin(flPh); flPh = adv(flPh, p.flangerInc)
            val d = maxOf(2f, (.0015f + .0012f * s) * sr)
            val wl = flangerLine.read(flangerLine.l, d); val wr = flangerLine.read(flangerLine.r, d)
            flangerLine.write(l + wl * p.flangerFb + 1e-18f, r + wr * p.flangerFb + 1e-18f)
            val norm = 1f / (1f + .5f * p.flanger)
            l = (l + wl * p.flanger) * norm; r = (r + wr * p.flanger) * norm
        }
        if (p.chorus > 0f) {
            val base = .012f * sr
            val wl = chorusLine.read(chorusLine.l, base + p.chorusDepth * sin(chPh))
            val wr = chorusLine.read(chorusLine.r, base + p.chorusDepth * sin(chPh + 1.5708f))
            chPh = adv(chPh, p.chorusInc)
            chorusLine.write(l, r)
            l = l * (1f - .3f * p.chorus) + wl * .7f * p.chorus; r = r * (1f - .3f * p.chorus) + wr * .7f * p.chorus
        }
        if (p.vibrato > 0f) {
            val d = (.005f + .003f * p.vibrato * sin(viPh)) * sr; viPh = adv(viPh, p.vibratoInc)
            val wl = vibratoLine.read(vibratoLine.l, d); val wr = vibratoLine.read(vibratoLine.r, d)
            vibratoLine.write(l, r)
            l = wl; r = wr
        }
        if (p.rotary > 0f) {
            roInc += (p.rotaryInc - roInc) * (1.2f / sr)   // the motor takes about a second to change speed
            val s = sin(roPh); val c = sin(roPh + 1.5708f); roPh = adv(roPh, roInc)
            val wl = rotaryLine.read(rotaryLine.l, (.002f + .0006f * s) * sr); val wr = rotaryLine.read(rotaryLine.r, (.002f - .0006f * s) * sr)
            rotaryLine.write(l, r)
            l += (wl * (1f + .35f * c) - l) * p.rotary; r += (wr * (1f - .35f * c) - r) * p.rotary
        }
        if (p.shiftOn) {
            val sn = sin(shPh); val cs = sin(shPh + 1.5708f); shPh = adv(shPh, p.shiftInc); if (shPh < 0f) shPh += twoPi
            val iL = hDelay[0]; hDelay[0] = hilbert(0, 0, l); val qL = hilbert(0, 1, l)
            val iR = hDelay[1]; hDelay[1] = hilbert(1, 0, r); val qR = hilbert(1, 1, r)
            l = iL * cs + qL * sn; r = iR * cs + qR * sn
        }
        if (p.ring > 0f) { val m = sin(riPh); riPh = adv(riPh, p.ringInc); l += (l * m - l) * p.ring; r += (r * m - r) * p.ring }
        if (p.tremolo > 0f) { val g = 1f - p.tremolo * (.5f + .5f * sin(trPh)); trPh = adv(trPh, p.tremoloInc); l *= g; r *= g }
        if (p.pan > 0f) { val x = sin(paPh) * p.pan; paPh = adv(paPh, p.panInc); if (x > 0f) l *= 1f - x else r *= 1f + x }
        outL = l; outR = r
    }
}
