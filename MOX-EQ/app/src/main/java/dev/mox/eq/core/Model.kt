package dev.mox.eq.core

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure data model of MOX-EQ (no Android dependencies, covered by JVM unit tests).
 * The on-disk format is documented in docs/PRESET_FORMAT.md.
 */
const val MOX_FORMAT = "moxeq"
const val MOX_VERSION = 2
const val MAX_BANDS = 31
const val MAX_FILTERS = 8

object FilterType {
    const val PEAK = 0; const val LOW_SHELF = 1; const val HIGH_SHELF = 2
    const val HIGH_PASS = 3; const val LOW_PASS = 4; const val NOTCH = 5; const val BAND_PASS = 6; const val ALL_PASS = 7
    val labels = listOf("Peak", "Low shelf", "High shelf", "High-pass", "Low-pass", "Notch", "Band-pass", "All-pass")
    val keys = listOf("peak", "lowshelf", "highshelf", "highpass", "lowpass", "notch", "bandpass", "allpass")
    fun hasGain(t: Int) = t <= HIGH_SHELF
}

data class Filter(val type: Int = FilterType.PEAK, val freq: Float = 1000f, val gain: Float = 0f, val q: Float = 1f, val on: Boolean = true)

/** Where an effect is processed. BOTH: system engine and MOX DSP. SYSTEM: Android AudioEffect only. DSP: MOX DSP paths only. */
object FxPath { const val BOTH = 0; const val SYSTEM = 1; const val DSP = 2 }

class FxDef(val key: String, val label: String, val group: String, val min: Float, val max: Float, val def: Float,
            val unit: String, val path: Int, val toggle: Boolean = false, val help: String = "", val options: List<String>? = null)

object Fx {
    val groups = listOf("Tone", "Bass", "Dynamics", "Stereo", "Space", "Modulation", "Special", "Character", "Output")
    val all: List<FxDef> = listOf(
        FxDef("bass", "Bass", "Tone", -12f, 12f, 0f, "dB", FxPath.BOTH, help = "Low shelf at 110 Hz."),
        FxDef("mid", "Mid", "Tone", -12f, 12f, 0f, "dB", FxPath.BOTH, help = "Broad peak at 1 kHz, where vocals live."),
        FxDef("treble", "Treble", "Tone", -12f, 12f, 0f, "dB", FxPath.BOTH, help = "High shelf at 6 kHz."),
        FxDef("tilt", "Tilt", "Tone", -6f, 6f, 0f, "dB", FxPath.BOTH, help = "Tilts the whole response: negative is warmer, positive is brighter."),
        FxDef("vocal", "Vocal clarity", "Tone", 0f, 8f, 0f, "dB", FxPath.BOTH, help = "Peak at 2.5 kHz for speech intelligibility."),
        FxDef("loud", "Loudness compensation", "Tone", 0f, 100f, 0f, "%", FxPath.BOTH, help = "Adds bass and treble as the media volume goes down."),
        FxDef("sub", "Sub-bass", "Bass", 0f, 12f, 0f, "dB", FxPath.BOTH, help = "Peak at 45 Hz. Small speakers may distort."),
        FxDef("dbass", "Bass boost (Android)", "Bass", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Android BassBoost effect. Depends on the device vendor."),
        FxDef("subh", "Subharmonic synth", "Bass", 0f, 100f, 0f, "%", FxPath.DSP, help = "Generates an octave-down tone from bass content."),
        FxDef("comp", "Compressor", "Dynamics", 0f, 100f, 0f, "%", FxPath.BOTH, help = "Evens out loud and quiet passages. Higher values compress more."),
        FxDef("cl", "Multiband: low", "Dynamics", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Extra compression below 250 Hz."),
        FxDef("cm", "Multiband: mid", "Dynamics", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Extra compression from 250 Hz to 4 kHz."),
        FxDef("ch", "Multiband: high", "Dynamics", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Extra compression above 4 kHz."),
        FxDef("deess", "De-esser", "Dynamics", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Softens harsh S sounds by compressing the highest band."),
        FxDef("gate", "Noise gate", "Dynamics", -90f, -30f, -90f, "dB", FxPath.BOTH, help = "Silences very quiet sound. -90 dB is off."),
        FxDef("expand", "Expander", "Dynamics", 0f, 100f, 0f, "%", FxPath.DSP, help = "Makes quiet passages under the threshold quieter (up to 4:1)."),
        FxDef("expthr", "Expander threshold", "Dynamics", -70f, -20f, -45f, "dB", FxPath.DSP),
        FxDef("tatk", "Transient attack", "Dynamics", -100f, 100f, 0f, "%", FxPath.DSP, help = "Positive sharpens the hit of drums and plucks, negative softens it."),
        FxDef("tsus", "Transient sustain", "Dynamics", -100f, 100f, 0f, "%", FxPath.DSP, help = "Positive lifts the tail after each hit, negative tightens it."),
        FxDef("width", "Stereo width", "Stereo", 0f, 200f, 100f, "%", FxPath.DSP, help = "Mid/side width. 100% is unchanged, 0% is mono."),
        FxDef("midg", "Mid level", "Stereo", -12f, 12f, 0f, "dB", FxPath.DSP),
        FxDef("sideg", "Side level", "Stereo", -12f, 12f, 0f, "dB", FxPath.DSP),
        FxDef("xfeed", "Crossfeed", "Stereo", 0f, 100f, 0f, "%", FxPath.DSP, help = "Blends low-passed opposite channel for a speaker-like image on headphones."),
        FxDef("haas", "Haas delay", "Stereo", -30f, 30f, 0f, "ms", FxPath.DSP, help = "Delays the left (negative) or right (positive) channel."),
        FxDef("balance", "Channel balance", "Stereo", -100f, 100f, 0f, "", FxPath.BOTH, help = "Negative is left, positive is right."),
        FxDef("mono", "Mono", "Stereo", 0f, 1f, 0f, "", FxPath.DSP, true),
        FxDef("swap", "Swap left and right", "Stereo", 0f, 1f, 0f, "", FxPath.DSP, true),
        FxDef("pol", "Invert polarity", "Stereo", 0f, 1f, 0f, "", FxPath.DSP, true),
        FxDef("virt", "Virtualizer (Android)", "Stereo", 0f, 100f, 0f, "%", FxPath.SYSTEM, help = "Android Virtualizer effect. Usually headphones only."),
        FxDef("rev", "Reverb mix", "Space", 0f, 100f, 0f, "%", FxPath.DSP),
        FxDef("rtype", "Reverb type", "Space", 0f, 7f, 0f, "", FxPath.DSP, help = "Sets the size, brightness, density and early reflections of the space.",
            options = listOf("Room", "Small room", "Large room", "Studio", "Hall", "Cathedral", "Plate", "Spring")),
        FxDef("room", "Reverb decay", "Space", 0f, 100f, 50f, "%", FxPath.DSP),
        FxDef("rdiff", "Reverb diffusion", "Space", 0f, 100f, 50f, "%", FxPath.DSP, help = "Low is grainy and echo-like, high is smooth and dense."),
        FxDef("rer", "Early reflections", "Space", 0f, 100f, 50f, "%", FxPath.DSP, help = "Level of the first six wall reflections. Plate and spring have none."),
        FxDef("rwidth", "Reverb width", "Space", 0f, 150f, 100f, "%", FxPath.DSP),
        FxDef("damp", "Reverb damping", "Space", 0f, 100f, 30f, "%", FxPath.DSP, help = "Absorbs high frequencies in the reverb tail; higher values make the space darker."),
        FxDef("predelay", "Reverb pre-delay", "Space", 0f, 120f, 0f, "ms", FxPath.DSP, help = "Gap before the reverb starts; longer keeps the direct sound clear."),
        FxDef("echo", "Echo mix", "Space", 0f, 100f, 0f, "%", FxPath.DSP, help = "Stereo ping-pong echo. Best used subtly; works in MOX DSP paths."),
        FxDef("etime", "Echo time", "Space", 80f, 900f, 280f, "ms", FxPath.DSP, help = "Time between repeats. The left and right repeats alternate."),
        FxDef("esync", "Echo tempo sync", "Space", 0f, 7f, 0f, "", FxPath.DSP, help = "Uses a note value at the tempo below instead of the echo time.",
            options = listOf("Off", "1/4", "1/4 dotted", "1/4 triplet", "1/8", "1/8 dotted", "1/8 triplet", "1/16")),
        FxDef("bpm", "Tempo", "Space", 40f, 240f, 120f, "BPM", FxPath.DSP),
        FxDef("efb", "Echo feedback", "Space", 0f, 85f, 32f, "%", FxPath.DSP, help = "How many repeats remain. Keep below 70% for a clean tail."),
        FxDef("etone", "Echo tape tone", "Space", 0f, 100f, 0f, "%", FxPath.DSP, help = "Low-pass in the feedback path: each repeat gets darker, like a tape delay."),
        FxDef("estraight", "Echo without ping-pong", "Space", 0f, 1f, 0f, "", FxPath.DSP, true, "Repeats stay on their own side instead of alternating."),
        FxDef("chorus", "Chorus", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP, help = "Two modulated delay taps, a quarter cycle apart between left and right."),
        FxDef("chrate", "Chorus rate", "Modulation", .1f, 5f, .8f, "Hz", FxPath.DSP),
        FxDef("chdepth", "Chorus depth", "Modulation", 0f, 100f, 50f, "%", FxPath.DSP),
        FxDef("flang", "Flanger", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP, help = "Very short swept delay with feedback."),
        FxDef("flrate", "Flanger rate", "Modulation", .1f, 5f, .3f, "Hz", FxPath.DSP),
        FxDef("flfb", "Flanger feedback", "Modulation", 0f, 90f, 50f, "%", FxPath.DSP),
        FxDef("phaser", "Phaser", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP, help = "Four swept all-pass stages, 200 Hz to 2 kHz."),
        FxDef("phrate", "Phaser rate", "Modulation", .1f, 5f, .5f, "Hz", FxPath.DSP),
        FxDef("vib", "Vibrato depth", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP, help = "Pitch wobble. Adds 5 ms of delay while on."),
        FxDef("vibrate", "Vibrato rate", "Modulation", .5f, 10f, 5f, "Hz", FxPath.DSP),
        FxDef("trem", "Tremolo depth", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP),
        FxDef("tremrate", "Tremolo rate", "Modulation", .5f, 20f, 5f, "Hz", FxPath.DSP),
        FxDef("apan", "Auto-pan depth", "Modulation", 0f, 100f, 0f, "%", FxPath.DSP),
        FxDef("apanrate", "Auto-pan rate", "Modulation", .1f, 10f, .5f, "Hz", FxPath.DSP),
        FxDef("wah", "Auto-wah", "Special", 0f, 100f, 0f, "%", FxPath.DSP, help = "A band-pass that opens with the level of the music."),
        FxDef("ring", "Ring modulator", "Special", 0f, 100f, 0f, "%", FxPath.DSP, help = "Multiplies the signal by a sine. Metallic and inharmonic by nature."),
        FxDef("ringf", "Ring frequency", "Special", 20f, 2000f, 440f, "Hz", FxPath.DSP),
        FxDef("rotary", "Rotary speaker", "Special", 0f, 100f, 0f, "%", FxPath.DSP, help = "Doppler pitch, level and position swirl of a spinning horn."),
        FxDef("rotfast", "Rotary fast speed", "Special", 0f, 1f, 0f, "", FxPath.DSP, true, "Speeds up and slows down gradually, like the real motor."),
        FxDef("fshift", "Frequency shifter", "Special", -500f, 500f, 0f, "Hz", FxPath.DSP, help = "Moves every frequency by the same number of hertz, which breaks harmonic relations. 0 is off."),
        FxDef("exc", "Harmonic exciter", "Character", 0f, 100f, 0f, "%", FxPath.DSP, help = "Adds harmonics above 3 kHz."),
        FxDef("tube", "Tube warmth", "Character", 0f, 100f, 0f, "%", FxPath.DSP),
        FxDef("tape", "Tape saturation", "Character", 0f, 100f, 0f, "%", FxPath.DSP),
        FxDef("drive", "Overdrive", "Character", 0f, 100f, 0f, "%", FxPath.DSP, help = "Soft-clipping distortion, level-compensated."),
        FxDef("clip", "Hard clipping", "Character", 0f, 1f, 0f, "", FxPath.DSP, true, "Overdrive clips with a hard edge instead of a soft curve."),
        FxDef("bits", "Bit depth", "Character", 4f, 16f, 16f, "bit", FxPath.DSP, help = "Bit crusher. 16 is off."),
        FxDef("down", "Sample-rate reduction", "Character", 1f, 32f, 1f, "x", FxPath.DSP, help = "Holds every Nth sample. 1 is off."),
        FxDef("boost", "Volume boost", "Output", 0f, 12f, 0f, "dB", FxPath.BOTH, help = "Extra gain into the limiter. High values can hurt speakers and ears."),
        FxDef("limiter", "Limiter", "Output", 0f, 1f, 1f, "", FxPath.BOTH, true, "Keeps peaks under the ceiling."),
        FxDef("ceiling", "Limiter ceiling", "Output", -12f, 0f, -1f, "dB", FxPath.BOTH),
        FxDef("protect", "Speaker protection", "Output", 0f, 1f, 1f, "", FxPath.BOTH, true, "On the phone speaker: cuts sub-bass and caps gain."),
        FxDef("agc", "Auto gain", "Output", 0f, 1f, 0f, "", FxPath.DSP, true),
        FxDef("dither", "Dither", "Output", 0f, 1f, 0f, "", FxPath.DSP, true)
    )
    val map: Map<String, FxDef> = all.associateBy { it.key }
    /** Detail control -> the effect it belongs to, and the amount that effect starts at. */
    val parent: Map<String, Pair<String, Float>> = buildMap {
        fun link(main: String, start: Float, vararg keys: String) = keys.forEach { put(it, main to start) }
        link("rev", 45f, "rtype", "room", "rdiff", "rer", "rwidth", "damp", "predelay")
        link("echo", 45f, "etime", "efb", "etone", "estraight", "esync", "bpm")
        link("chorus", 60f, "chrate", "chdepth"); link("flang", 60f, "flrate", "flfb"); link("phaser", 60f, "phrate")
        link("vib", 40f, "vibrate"); link("trem", 60f, "tremrate"); link("apan", 70f, "apanrate"); link("ring", 40f, "ringf")
        link("rotary", 70f, "rotfast"); link("expand", 50f, "expthr"); link("drive", 40f, "clip")
    }
    /** Keys a preset never resets when it is applied (safety and per-device output choices). */
    val sticky = setOf("limiter", "ceiling", "protect", "balance")
    fun def(k: String) = map[k]?.def ?: 0f
    fun clamp(k: String, v: Float): Float { val d = map[k] ?: return v; return if (v.isNaN()) d.def else v.coerceIn(d.min, d.max) }
}

/** What picking a reverb type sets: mix, decay, diffusion, early reflections, width, damping and pre-delay. */
object ReverbStyles {
    private val keys = listOf("rev", "room", "rdiff", "rer", "rwidth", "damp", "predelay")
    private val values = arrayOf(
        floatArrayOf(45f, 50f, 50f, 70f, 100f, 30f, 5f), floatArrayOf(40f, 30f, 45f, 80f, 90f, 35f, 0f),
        floatArrayOf(50f, 65f, 60f, 65f, 120f, 30f, 15f), floatArrayOf(35f, 35f, 70f, 55f, 100f, 45f, 8f),
        floatArrayOf(55f, 80f, 75f, 50f, 130f, 25f, 30f), floatArrayOf(65f, 95f, 85f, 40f, 150f, 20f, 50f),
        floatArrayOf(50f, 65f, 90f, 0f, 120f, 15f, 20f), floatArrayOf(50f, 55f, 25f, 0f, 80f, 40f, 0f))
    fun of(type: Int): Map<String, Float> = keys.zip(values[type.coerceIn(0, values.lastIndex)].toList()).toMap()
}

/** One-tap echo settings. */
object EchoStyles {
    val names = listOf("Off", "Slapback", "Echo", "Long", "Canyon")
    private fun of(mix: Float, ms: Float, fb: Float) = mapOf("echo" to mix, "etime" to ms, "efb" to fb, "esync" to 0f)
    val values = listOf(mapOf("echo" to 0f), of(45f, 110f, 15f), of(50f, 300f, 45f), of(55f, 520f, 60f), of(65f, 750f, 72f))
}

object BandLayouts {
    val counts = intArrayOf(5, 10, 15, 20, 31)
    fun freqs(n: Int): FloatArray = when (n) {
        5 -> floatArrayOf(60f, 230f, 910f, 3600f, 14000f)
        15 -> floatArrayOf(25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 2500f, 4000f, 6300f, 10000f, 16000f)
        20 -> floatArrayOf(22f, 31f, 44f, 63f, 88f, 125f, 177f, 250f, 354f, 500f, 707f, 1000f, 1414f, 2000f, 2828f, 4000f, 5657f, 8000f, 11314f, 16000f)
        31 -> floatArrayOf(20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f, 200f, 250f, 315f, 400f, 500f, 630f, 800f, 1000f, 1250f,
            1600f, 2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f, 12500f, 16000f, 20000f)
        else -> floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    }

    /** Q of a graphic band so that neighbouring bands meet: derived from the spacing to its neighbours in octaves. */
    fun q(freqs: FloatArray, i: Int): Float {
        if (freqs.size < 2) return 1f
        val lo = freqs[maxOf(i - 1, 0)]; val hi = freqs[minOf(i + 1, freqs.lastIndex)]
        val span = if (i == 0 || i == freqs.lastIndex) 1 else 2
        val bw = (ln(hi / lo) / ln(2f) / span).coerceIn(.1f, 4f)
        val r = 2f.pow(bw)
        return (sqrt(r) / (r - 1f)).coerceIn(.3f, 12f)
    }

    fun label(f: Float): String = when {
        f >= 1000f -> { val k = f / 1000f; (if (abs(k - Math.round(k)) < .05f) Math.round(k).toString() else "%.1f".format(k)) + "k" }
        f % 1f == 0f -> f.toInt().toString()
        else -> "%.1f".format(f)
    }

    /** Linear interpolation of gains over log-frequency; flat extension beyond the ends. */
    fun interpolate(srcF: FloatArray, srcG: FloatArray, dstF: FloatArray): FloatArray = FloatArray(dstF.size) { i ->
        val f = dstF[i]
        when {
            srcF.isEmpty() -> 0f
            f <= srcF[0] -> srcG[0]
            f >= srcF[srcF.lastIndex] -> srcG[srcF.lastIndex]
            else -> {
                var k = 0
                while (k < srcF.size - 2 && srcF[k + 1] < f) k++
                val t = ln(f / srcF[k]) / ln(srcF[k + 1] / srcF[k])
                srcG[k] + (srcG[k + 1] - srcG[k]) * t
            }
        }
    }
}

/** A complete equalizer configuration. [fx] only holds values that differ from their defaults. */
class EqConfig(val freqs: FloatArray, val gains: FloatArray, val preamp: Float = 0f,
               val filters: List<Filter> = emptyList(), val fx: Map<String, Float> = emptyMap()) {

    fun fx(k: String): Float = fx[k] ?: Fx.def(k)
    fun gainsFor(target: FloatArray): FloatArray =
        if (target.contentEquals(freqs)) gains.copyOf() else BandLayouts.interpolate(freqs, gains, target)

    fun toJson(): JSONObject = JSONObject().apply {
        put("eq", JSONObject().put("preamp", preamp.toDouble()).put("bands", JSONArray().also { a ->
            freqs.forEachIndexed { i, f -> a.put(JSONObject().put("f", f.toDouble()).put("g", gains[i].toDouble())) }
        }))
        put("filters", JSONArray().also { a ->
            filters.forEach { a.put(JSONObject().put("type", FilterType.keys[it.type]).put("f", it.freq.toDouble())
                .put("g", it.gain.toDouble()).put("q", it.q.toDouble()).put("on", it.on)) }
        })
        put("fx", JSONObject().also { o -> fx.toSortedMap().forEach { (k, v) -> o.put(k, v.toDouble()) } })
    }

    companion object {
        fun flat(n: Int = 10) = EqConfig(BandLayouts.freqs(n), FloatArray(BandLayouts.freqs(n).size))

        /** Validates and clamps. Throws IllegalArgumentException when the structure is unusable; minor problems go to [warn]. */
        fun fromJson(o: JSONObject, warn: MutableList<String> = ArrayList()): EqConfig {
            val eq = o.optJSONObject("eq") ?: throw IllegalArgumentException("missing \"eq\" object")
            val bands = eq.optJSONArray("bands") ?: throw IllegalArgumentException("missing \"eq.bands\"")
            if (bands.length() < 1 || bands.length() > MAX_BANDS) throw IllegalArgumentException("band count must be 1 to $MAX_BANDS")
            val pairs = ArrayList<Pair<Float, Float>>()
            for (i in 0 until bands.length()) {
                val b = bands.optJSONObject(i) ?: throw IllegalArgumentException("band $i is not an object")
                val f = b.optDouble("f", Double.NaN).toFloat(); val g = b.optDouble("g", 0.0).toFloat()
                if (f.isNaN() || f < 10f || f > 24000f) throw IllegalArgumentException("band $i frequency out of range")
                pairs.add(f to num("band ${BandLayouts.label(f)}", g, -15f, 15f, warn))
            }
            pairs.sortBy { it.first }
            for (i in 1 until pairs.size) if (pairs[i].first / pairs[i - 1].first < 1.02f) throw IllegalArgumentException("duplicate band frequency")
            val filters = ArrayList<Filter>()
            val fa = o.optJSONArray("filters")
            if (fa != null) for (i in 0 until fa.length()) {
                if (filters.size >= MAX_FILTERS) { warn.add("only the first $MAX_FILTERS filters were kept"); break }
                val f = fa.optJSONObject(i) ?: continue
                val t = FilterType.keys.indexOf(f.optString("type", "peak").lowercase())
                if (t < 0) { warn.add("filter $i: unknown type skipped"); continue }
                filters.add(Filter(t, num("filter $i frequency", f.optDouble("f", 1000.0).toFloat(), 20f, 20000f, warn),
                    num("filter $i gain", f.optDouble("g", 0.0).toFloat(), -15f, 15f, warn),
                    num("filter $i Q", f.optDouble("q", 1.0).toFloat(), .1f, 20f, warn), f.optBoolean("on", true)))
            }
            val fx = HashMap<String, Float>()
            val fo = o.optJSONObject("fx")
            // Two controls that did the same job were merged; older saved sounds keep their setting.
            if (fo != null) for ((old, now) in listOf("dgate" to "gate", "loudgain" to "boost")) if (fo.has(old)) {
                val d = Fx.map.getValue(now)
                fo.put(now, maxOf(fo.optDouble(old, d.def.toDouble()), fo.optDouble(now, d.def.toDouble())).coerceIn(d.min.toDouble(), d.max.toDouble()))
                fo.remove(old)
            }
            if (fo != null) for (k in fo.keys()) {
                val d = Fx.map[k]
                if (d == null) { warn.add("unknown effect \"$k\" ignored"); continue }
                val v = num(k, fo.optDouble(k, d.def.toDouble()).toFloat(), d.min, d.max, warn)
                if (v != d.def) fx[k] = v
            }
            return EqConfig(FloatArray(pairs.size) { pairs[it].first }, FloatArray(pairs.size) { pairs[it].second },
                num("preamp", eq.optDouble("preamp", 0.0).toFloat(), -24f, 12f, warn), filters, fx)
        }

        private fun num(what: String, v: Float, lo: Float, hi: Float, warn: MutableList<String>): Float {
            if (v.isNaN() || v.isInfinite()) { warn.add("$what was not a number, reset"); return 0f.coerceIn(lo, hi) }
            val r = v.coerceIn(lo, hi)
            if (r != v) warn.add("$what limited to $r")
            return r
        }
    }
}

class Preset(val id: String, val name: String, val category: String, val builtin: Boolean, val favorite: Boolean, val config: EqConfig) {
    fun copy(id: String = this.id, name: String = this.name, category: String = this.category, builtin: Boolean = this.builtin,
             favorite: Boolean = this.favorite, config: EqConfig = this.config) = Preset(id, name, category, builtin, favorite, config)
}

class ImportResult(val presets: List<Preset>, val warnings: List<String>, val error: String? = null)

object PresetCodec {
    const val MAX_BYTES = 2_000_000
    val categories = listOf("Flat", "Rock", "Pop", "Classical", "Jazz", "Acoustic", "Electronic", "Hip-Hop", "Vocal", "Podcast", "Cinema", "Gaming")
    const val SIGNATURE = "MOX Signature"
    const val EFFECTS = "Effects"
    const val USER = "User"

    fun cleanName(s: String): String = s.replace(Regex("[\\p{Cntrl}]"), " ").trim().take(64)

    fun encode(p: Preset): JSONObject = p.config.toJson().put("format", MOX_FORMAT).put("version", MOX_VERSION).put("type", "preset")
        .put("name", p.name).put("category", p.category).put("favorite", p.favorite).put("id", p.id)

    fun encodeLibrary(list: List<Preset>): JSONObject = JSONObject().put("format", MOX_FORMAT).put("version", MOX_VERSION)
        .put("type", "library").put("presets", JSONArray().also { a -> list.forEach { a.put(encode(it)) } })

    private fun decodeOne(o: JSONObject, warn: MutableList<String>, newId: (String) -> String): Preset {
        val name = cleanName(o.optString("name", ""))
        if (name.isEmpty()) throw IllegalArgumentException("preset has no name")
        val cat = cleanName(o.optString("category", USER)).ifEmpty { USER }
        val w = ArrayList<String>()
        var cfg = EqConfig.fromJson(o, w)
        if (cfg.fx["limiter"] == 0f) { cfg = EqConfig(cfg.freqs, cfg.gains, cfg.preamp, cfg.filters, cfg.fx - "limiter"); w.add("limiter off in files is ignored for safety") }
        w.forEach { warn.add("$name: $it") }
        return Preset(newId(o.optString("id", "")), name, cat, false, o.optBoolean("favorite", false), cfg)
    }

    /** Accepts a preset, a library or backup (takes its presets), or a legacy "#MOXEQ 1" text preset. Nothing is applied here. */
    fun decode(text: String, newId: (String) -> String): ImportResult {
        val warn = ArrayList<String>()
        if (text.length > MAX_BYTES) return ImportResult(emptyList(), warn, "file is larger than 2 MB")
        val t = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (t.startsWith("#MOXEQ")) return legacy(t, warn, newId)
        if (!t.startsWith("{")) return ImportResult(emptyList(), warn, "not a MOX-EQ file")
        return try {
            val o = JSONObject(t)
            if (o.optString("format") != MOX_FORMAT) return ImportResult(emptyList(), warn, "\"format\" must be \"$MOX_FORMAT\"")
            val v = o.optInt("version", -1)
            if (v < 2 || v > MOX_VERSION) return ImportResult(emptyList(), warn, "unsupported format version $v (this app reads version $MOX_VERSION)")
            when (o.optString("type")) {
                "preset" -> ImportResult(listOf(decodeOne(o, warn, newId)), warn)
                "library", "backup" -> {
                    val a = o.optJSONArray("presets") ?: return ImportResult(emptyList(), warn, "file has no presets")
                    val out = ArrayList<Preset>()
                    for (i in 0 until minOf(a.length(), 500)) try { out.add(decodeOne(a.getJSONObject(i), warn, newId)) }
                    catch (e: Exception) { warn.add("preset ${i + 1} skipped: ${e.message}") }
                    if (out.isEmpty()) ImportResult(out, warn, "no valid presets in file") else ImportResult(out, warn)
                }
                else -> ImportResult(emptyList(), warn, "unknown \"type\"")
            }
        } catch (e: Exception) { ImportResult(emptyList(), warn, "invalid file: ${e.message}") }
    }

    private val LBL = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    private fun legacy(text: String, warn: MutableList<String>, newId: (String) -> String): ImportResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(";") }
        val gains = FloatArray(10); val fx = HashMap<String, Float>()
        var name = "Imported"; var preamp = 0f
        fun c(k: String, x: Float, lo: Float, hi: Float): Float { val r = x.coerceIn(lo, hi); if (r != x) warn.add("$k limited to $r"); return r }
        fun put(k: String, v: Float) { if (v != Fx.def(k)) fx[k] = v }
        lines.drop(1).forEachIndexed { n, l ->
            if (l.startsWith("#")) return@forEachIndexed
            val m = Regex("^([A-Za-z.0-9_]+)\\s*[= ]\\s*(.+)$").find(l)
            if (m == null) { warn.add("line ${n + 2} skipped"); return@forEachIndexed }
            val k = m.groupValues[1].lowercase(); val v = m.groupValues[2].trim()
            val f = v.replace("+", "").toFloatOrNull()
            when {
                k == "name" -> name = cleanName(v).ifEmpty { "Imported" }
                k == "type" -> {}
                k == "limiter" -> if (v.lowercase() == "off") warn.add("limiter off in files is ignored for safety")
                f == null || f.isNaN() -> warn.add("line ${n + 2} skipped")
                k == "preamp" -> preamp = c(k, f, -24f, 12f)
                k == "gain" || k == "boost" -> put("boost", c(k, f, 0f, 6f))
                k == "bass" || k == "mid" || k == "treble" -> put(k, c(k, f, -12f, 12f))
                k == "balance" -> put("balance", c(k, f, -100f, 100f))
                k == "limiter.ceiling" -> put("ceiling", c(k, f, -12f, 0f))
                k.startsWith("eq.") -> {
                    val i = LBL.indexOf(k.removePrefix("eq.").replace("000", "k"))
                    if (i >= 0) gains[i] = c(k, f, -15f, 15f) else warn.add("line ${n + 2}: unknown band $k")
                }
                else -> warn.add("line ${n + 2}: unknown key $k")
            }
        }
        return ImportResult(listOf(Preset(newId(""), name, USER, false, false, EqConfig(BandLayouts.freqs(10), gains, preamp, emptyList(), fx))), warn)
    }
}

object Builtins {
    private fun p(name: String, cat: String, vararg g0: Float, fx: Map<String, Float> = emptyMap()): Preset {
        val g = FloatArray(g0.size) { (g0[it] * 1.5f).coerceIn(-12f, 12f) }
        val peak = g.maxOrNull() ?: 0f
        val pre = -(Math.round(maxOf(0f, peak) * 1.4f) / 2f)
        return Preset("builtin:" + name.lowercase().replace(' ', '-'), name, cat, true, false, EqConfig(BandLayouts.freqs(10), g, pre, emptyList(), fx))
    }
    val list: List<Preset> = listOf(
        p("Flat", "Flat", 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("Rock", "Rock", 5f, 4f, 3f, 1f, -1f, -1f, 1f, 3f, 4f, 4f),
        p("Pop", "Pop", -1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
        p("Classical", "Classical", 3f, 2f, 1f, 0f, -1f, -1f, 0f, 1f, 2f, 3f),
        p("Jazz", "Jazz", 3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f),
        p("Acoustic", "Acoustic", 3f, 3f, 2f, 1f, 1f, 1f, 2f, 2f, 2f, 1f),
        p("Electronic", "Electronic", 5f, 4f, 2f, 0f, -2f, 1f, 0f, 1f, 4f, 5f),
        p("Hip-Hop", "Hip-Hop", 5f, 5f, 3f, 1f, -1f, -1f, 1f, 0f, 2f, 3f),
        p("Vocal", "Vocal", -3f, -2f, -1f, 1f, 3f, 4f, 3f, 2f, 0f, -1f),
        p("Podcast", "Podcast", -6f, -4f, -1f, 1f, 2f, 3f, 3f, 2f, -1f, -3f, fx = mapOf("comp" to 40f)),
        p("Cinema", "Cinema", 5f, 4f, 2f, 0f, 0f, 1f, 2f, 3f, 3f, 2f),
        p("Gaming", "Gaming", 3f, 2f, 0f, -1f, 0f, 2f, 4f, 4f, 3f, 1f),
        p("MOX Crystal", PresetCodec.SIGNATURE, -1f, -1f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 5f, fx = mapOf("exc" to 20f)),
        p("MOX Deep", PresetCodec.SIGNATURE, 6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 1f, 1f, fx = mapOf("sub" to 3f)),
        p("MOX Studio", PresetCodec.SIGNATURE, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 1f, 1f, 0f),
        p("MOX Spatial", PresetCodec.SIGNATURE, 2f, 1f, 0f, 0f, -1f, 0f, 1f, 2f, 3f, 3f, fx = mapOf("width" to 135f, "virt" to 40f, "xfeed" to 15f)),
        p("MOX Warm", PresetCodec.SIGNATURE, 3f, 3f, 2f, 2f, 1f, 0f, -1f, -2f, -2f, -3f, fx = mapOf("tube" to 15f)),
        p("MOX Neutral", PresetCodec.SIGNATURE, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f),
        p("MOX Thunder", PresetCodec.SIGNATURE, 8f, 7f, 5f, 2f, 0f, 0f, 0f, 1f, 2f, 2f, fx = mapOf("sub" to 6f, "comp" to 30f)),
        p("MOX Punch", PresetCodec.SIGNATURE, 4f, 5f, 4f, 2f, 0f, 1f, 2f, 3f, 2f, 1f, fx = mapOf("comp" to 45f, "exc" to 10f)),
        p("MOX Air", PresetCodec.SIGNATURE, -2f, -1f, 0f, 0f, 1f, 2f, 4f, 5f, 6f, 6f, fx = mapOf("exc" to 35f, "width" to 130f)),
        p("MOX Live", PresetCodec.SIGNATURE, 3f, 2f, 1f, 0f, 1f, 3f, 4f, 3f, 3f, 2f, fx = mapOf("width" to 120f, "virt" to 30f, "comp" to 25f)),
        p("MOX Vocal Pro", PresetCodec.SIGNATURE, -4f, -3f, -1f, 1f, 3f, 5f, 5f, 3f, 1f, 0f, fx = mapOf("comp" to 50f)),
        p("FX Concert Hall", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("rev" to 28f, "rtype" to 4f, "room" to 70f, "predelay" to 25f)),
        p("FX Small Club", PresetCodec.EFFECTS, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("rev" to 18f, "rtype" to 1f, "room" to 35f)),
        p("FX Plate Vocal", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 0f, 0f, fx = mapOf("rev" to 22f, "rtype" to 6f, "room" to 55f, "predelay" to 40f)),
        p("FX Slapback", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("echo" to 30f, "etime" to 110f, "efb" to 0f, "estraight" to 1f)),
        p("FX Tape Echo", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("echo" to 28f, "esync" to 5f, "efb" to 45f, "etone" to 60f, "tape" to 25f)),
        p("FX Wide Chorus", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("chorus" to 55f, "chdepth" to 60f, "width" to 120f)),
        p("FX Jet Flanger", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("flang" to 70f, "flfb" to 70f, "flrate" to .2f)),
        p("FX Rotary Organ", PresetCodec.EFFECTS, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, fx = mapOf("rotary" to 80f, "tube" to 20f)),
        p("FX Lo-Fi Radio", PresetCodec.EFFECTS, -6f, -4f, -1f, 0f, 1f, 2f, 1f, -2f, -5f, -8f, fx = mapOf("bits" to 9f, "down" to 4f, "drive" to 15f, "mono" to 1f)),
        p("FX Punchy Drums", PresetCodec.EFFECTS, 2f, 1f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, 0f, fx = mapOf("tatk" to 50f, "tsus" to -20f, "comp" to 20f))
    )
}
