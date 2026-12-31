package dev.mox.eq

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import dev.mox.eq.core.*
import dev.mox.eq.engine.MoxService
import dev.mox.eq.engine.SessionReceiver

/** Process-wide setup: stores, engines, device detection and automation triggers. */
class MoxApp : Application() {
    private var firstDevices = true

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this); Store.init(this); Prefs.init(this); MoxService.app = this
        AppLog.add(0, "Process created", "APP", detail = "package=dev.mox.eq\nandroid=${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nmanufacturer=${Build.MANUFACTURER}\nmodel=${Build.MODEL}\nabi=${Build.SUPPORTED_ABIS.joinToString()}")
        PresetStore.init(); Themes.init(); Profiles.init(); Automation.init()
        val am = getSystemService(AudioManager::class.java)
        readVolume(am)
        AudioState.init()
        dev.mox.eq.engine.SessionScan.start(this)
        Profiles.refresh(am, initial = true)
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(a: Array<out AudioDeviceInfo>?) = changed(am)
            override fun onAudioDevicesRemoved(r: Array<out AudioDeviceInfo>?) = changed(am)
        }, null)
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED); addAction(Intent.ACTION_TIME_TICK)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_POWER_CONNECTED -> Automation.fire(Trigger.CHARGE_ON)
                    Intent.ACTION_POWER_DISCONNECTED -> Automation.fire(Trigger.CHARGE_OFF)
                    Intent.ACTION_TIME_TICK -> Automation.tick()
                    else -> { readVolume(am); if (AudioState.on && AudioState.g("loud") > 0f) AudioState.apply() }
                }
            }
        }
        val sf = IntentFilter().apply { addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION); addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION) }
        androidx.core.content.ContextCompat.registerReceiver(this, r, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        androidx.core.content.ContextCompat.registerReceiver(this, SessionReceiver(), sf, androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        Backup.daily()
    }

    private fun readVolume(am: AudioManager) {
        AudioState.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC) / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1).toFloat()
    }

    private fun changed(am: AudioManager) {
        val hadWired = Profiles.outputs.any { it.kind == 1 || it.kind == 3 }
        val hadBt = Profiles.outputs.filter { it.kind == 2 }.map { it.name }.toSet()
        Profiles.refresh(am)
        if (firstDevices) { firstDevices = false; AppLog.add(0, "Initial audio-device inventory", "AUDIO", detail = Profiles.outputs.joinToString("\n") { "kind=${it.kind}, deviceType=${it.type}, name=${it.name}" }); return }   // first callback reports devices already connected
        AppLog.add(0, "Audio device inventory changed", "AUDIO", detail = Profiles.outputs.joinToString("\n") { "kind=${it.kind}, deviceType=${it.type}, name=${it.name}" })
        val wired = Profiles.outputs.any { it.kind == 1 || it.kind == 3 }
        val bt = Profiles.outputs.filter { it.kind == 2 }.map { it.name }.toSet()
        if (wired && !hadWired) Automation.fire(Trigger.WIRED_ON)
        if (!wired && hadWired) Automation.fire(Trigger.WIRED_OFF)
        (bt - hadBt).forEach { Automation.fire(Trigger.BT_ON, it.ifBlank { "Bluetooth" }) }
        (hadBt - bt).forEach { Automation.fire(Trigger.BT_OFF, it.ifBlank { "Bluetooth" }) }
    }
}
