package dev.mox.eq.core

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Vibration with its own waveforms, sent as media vibration so the system's touch-feedback switch does not silence it. */
object Haptics {
    val styles = listOf("Crisp", "Soft", "Heavy", "Double")
    private var lastTick = 0L

    @Suppress("DEPRECATION")
    private fun vib(ctx: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    fun available(ctx: Context) = vib(ctx)?.hasVibrator() == true

    /** [base] is the pulse length in ms and [scale] the weight of this kind of event. */
    @Suppress("DEPRECATION")
    private fun buzz(ctx: Context, on: Boolean, base: Int, scale: Float) {
        if (!Prefs.haptics || !on) return
        val v = vib(ctx) ?: return
        if (!v.hasVibrator()) return
        val s = Prefs.hapticStrength.coerceIn(0f, 1f)
        val amp = ((50f + 205f * s) * scale).toInt().coerceIn(1, 255)
        val t = (base * (.7f + .9f * s)).toLong().coerceAtLeast(12L)
        try {
            val fine = v.hasAmplitudeControl()
            fun wave(times: LongArray, amps: IntArray) =
                if (fine) VibrationEffect.createWaveform(times, amps, -1)
                else VibrationEffect.createWaveform(longArrayOf(0L) + times.filterIndexed { i, _ -> i == 0 || amps[i] == 0 || amps[i - 1] == 0 }.toLongArray(), -1)
            val effect = when (Prefs.hapticStyle) {
                1 -> wave(longArrayOf(t / 2, t / 2, t / 2), intArrayOf((amp * .4f).toInt().coerceAtLeast(1), amp, (amp * .4f).toInt().coerceAtLeast(1)))
                2 -> VibrationEffect.createOneShot(t * 2, if (fine) 255.coerceAtMost(amp + 40) else VibrationEffect.DEFAULT_AMPLITUDE)
                3 -> VibrationEffect.createWaveform(longArrayOf(0L, t, 45L, t), -1)
                else -> VibrationEffect.createOneShot(t, if (fine) amp else VibrationEffect.DEFAULT_AMPLITUDE)
            }
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            else v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        } catch (e: Exception) { AppLog.add(1, "Vibration failed: ${e.message}", "UI") }
    }

    fun click(ctx: Context) = buzz(ctx, Prefs.hapticButtons, 28, .85f)
    fun nav(ctx: Context) = buzz(ctx, Prefs.hapticNav, 36, 1f)
    /** Slider travel; limited in rate so a fast drag stays a series of ticks and not one long buzz. */
    fun tick(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 60L) return
        lastTick = now; buzz(ctx, Prefs.hapticSliders, 18, .6f)
    }
    /** The neutral point of a control. */
    fun detent(ctx: Context) { lastTick = SystemClock.uptimeMillis(); buzz(ctx, Prefs.hapticSliders, 40, 1f) }
}
