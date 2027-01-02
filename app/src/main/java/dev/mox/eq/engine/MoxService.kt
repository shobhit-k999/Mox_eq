package dev.mox.eq.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.IBinder
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.mox.eq.MainActivity
import dev.mox.eq.R
import dev.mox.eq.core.AppLog
import dev.mox.eq.core.AudioState
import dev.mox.eq.core.PresetStore
import dev.mox.eq.core.Prefs
import dev.mox.eq.core.Profiles

const val ACT_POWER = "dev.mox.eq.action.POWER"
const val ACT_NEXT = "dev.mox.eq.action.NEXT"
const val ACT_PREV = "dev.mox.eq.action.PREV"
const val ACT_REPOST = "dev.mox.eq.action.REPOST"

/** Steps through favourite presets (or all presets when there are no favourites). */
fun stepPreset(dir: Int) {
    val pool = PresetStore.list.filter { it.favorite }.ifEmpty { PresetStore.list.toList() }
    if (pool.isEmpty()) return
    val i = pool.indexOfFirst { it.id == AudioState.presetId }
    AudioState.applyPreset(pool[((if (i < 0) (if (dir > 0) -1 else 0) else i) + dir + pool.size) % pool.size])
}

/**
 * Keeps the process (and therefore the effects, device switching and automation) alive while processing is on,
 * and shows the status notification with quick controls. It does no audio work itself.
 */
class MoxService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); live = this }
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, build(this), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, build(this))
        } catch (e: Exception) { AppLog.add(1, "Background service could not start: ${e.message}", "SYS"); stopSelf() }
        return START_STICKY
    }
    override fun onDestroy() { if (live === this) live = null; super.onDestroy() }

    companion object {
        var app: Context? = null
        private var live: MoxService? = null
        private var shown = ""
        val running: Boolean get() = live != null

        private fun pi(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, ActionReceiver::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun build(ctx: Context): Notification {
            ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("status", "Status and quick controls", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            val b = Notification.Builder(ctx, "status").setSmallIcon(R.drawable.ic_mox).setOngoing(true).setOnlyAlertOnce(true)
                // Android 14 lets people swipe away ongoing notifications; this puts it straight back.
                .setDeleteIntent(pi(ctx, ACT_REPOST, 4))
                .setContentTitle(if (AudioState.on) AudioState.presetName else "Processing off")
                .setContentText(Profiles.routeName + " · " + AudioState.status)
                .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            if (Prefs.notifyControls) {
                val ic = Icon.createWithResource(ctx, R.drawable.ic_mox)
                b.addAction(Notification.Action.Builder(ic, "Previous", pi(ctx, ACT_PREV, 1)).build())
                b.addAction(Notification.Action.Builder(ic, if (AudioState.on) "Turn off" else "Turn on", pi(ctx, ACT_POWER, 2)).build())
                b.addAction(Notification.Action.Builder(ic, "Next", pi(ctx, ACT_NEXT, 3)).build())
            }
            return b.build()
        }

        fun repost(ctx: Context) {
            if (live == null || !AudioState.on || !Prefs.keepService) return
            try { ctx.getSystemService(NotificationManager::class.java).notify(1, build(ctx)) }
            catch (e: Exception) { AppLog.add(1, "Notification could not be restored: ${e.message}", "SYS") }
        }

        /** Starts, updates or stops the service so it matches the current state. Cheap to call often. */
        fun sync() {
            val ctx = app ?: return
            val want = AudioState.on && Prefs.keepService
            try {
                if (want && live == null) { shown = ""; ctx.startForegroundService(Intent(ctx, MoxService::class.java)) }
                else if (!want && live != null) { live?.stopSelf(); shown = "" }
                else if (want) {
                    val sig = AudioState.presetName + AudioState.edited + AudioState.status + Profiles.routeName + Prefs.notifyControls
                    if (sig != shown) { shown = sig; ctx.getSystemService(NotificationManager::class.java).notify(1, build(ctx)) }
                }
            } catch (e: Exception) { AppLog.add(1, "Background service unavailable right now: ${e.message}", "SYS") }
            try { TileService.requestListeningState(ctx, android.content.ComponentName(ctx, PowerTile::class.java)) } catch (e: Exception) {}
        }
    }
}

/** Notification buttons. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            ACT_POWER -> AudioState.setPower(!AudioState.on)
            ACT_NEXT -> stepPreset(1)
            ACT_PREV -> stepPreset(-1)
            ACT_REPOST -> MoxService.repost(c)
        }
    }
}

/** Players announce their audio sessions with these standard broadcasts (used in player-session mode). */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
        val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: "unknown app"
        when (i.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> SystemEngine.openSession(id, pkg)
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> SystemEngine.closeSession(id)
        }
    }
}

/** Quick Settings tile: processing on/off. */
class PowerTile : TileService() {
    override fun onStartListening() { refresh() }
    override fun onClick() { AudioState.setPower(!AudioState.on); refresh() }
    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (AudioState.on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "MOX-EQ"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (AudioState.on) AudioState.presetName else "Off"
        t.updateTile()
    }
}
