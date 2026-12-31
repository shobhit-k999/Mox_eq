package dev.mox.eq.core

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import androidx.compose.runtime.*

class MoxListener : NotificationListenerService()

object NowPlaying {
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var app by mutableStateOf("")
    var playing by mutableStateOf(false)
    var access by mutableStateOf(false)
    var duration by mutableStateOf(0L)
    private var position = 0L; private var stamp = 0L; private var speed = 1f
    /** Where the track is now, carried forward from the player's last report. */
    fun positionNow(): Long {
        val raw = if (playing && stamp > 0L) position + ((android.os.SystemClock.elapsedRealtime() - stamp) * speed).toLong() else position
        return clampPosition(raw, duration)
    }
    fun clampPosition(at: Long, total: Long): Long = at.coerceIn(0L, if (total > 0L) total else Long.MAX_VALUE)
    fun scrubTarget(at: Long, direction: Int, elapsedMs: Long, total: Long): Long =
        clampPosition(at + direction.coerceIn(-1, 1) * elapsedMs.coerceAtLeast(0L) * 2L, total)
    val canSeek: Boolean get() = ctl?.playbackState?.actions?.let { it and PlaybackState.ACTION_SEEK_TO != 0L } == true
    fun seekTo(at: Long): Boolean {
        val c = ctl ?: return false
        if (!canSeek) return false
        val target = clampPosition(at, duration)
        return try {
            c.transportControls.seekTo(target)
            position = target
            stamp = android.os.SystemClock.elapsedRealtime()
            true
        } catch (_: Exception) { false }
    }
    fun seekBy(delta: Long): Boolean = seekTo(positionNow() + delta)
    private var ctl: MediaController? = null
    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = read()
        override fun onPlaybackStateChanged(state: PlaybackState?) = read()
    }

    private fun pick(l: List<MediaController>?) {
        ctl?.unregisterCallback(cb)
        ctl = l?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: l?.firstOrNull()
        ctl?.registerCallback(cb)
        read()
    }

    fun start(ctx: Context) {
        try {
            val msm = ctx.getSystemService(MediaSessionManager::class.java)
            val cn = ComponentName(ctx, MoxListener::class.java)
            pick(msm.getActiveSessions(cn))
            msm.addOnActiveSessionsChangedListener({ l -> pick(l) }, cn)
            if (!access) AppLog.add(0, "Media session access granted", "MEDIA")
            access = true
        } catch (e: SecurityException) { access = false }
    }

    private fun read() {
        val c = ctl
        title = c?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        artist = c?.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        app = c?.packageName ?: ""
        playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        duration = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val st = c?.playbackState
        position = st?.position?.coerceAtLeast(0L) ?: 0L; stamp = st?.lastPositionUpdateTime ?: 0L; speed = st?.playbackSpeed ?: 1f
    }

    fun playPause() { if (playing) ctl?.transportControls?.pause() else ctl?.transportControls?.play() }
    fun next() { ctl?.transportControls?.skipToNext() }
    fun prev() { ctl?.transportControls?.skipToPrevious() }
    fun search(q: String) { ctl?.transportControls?.playFromSearch(q, null) }
}
