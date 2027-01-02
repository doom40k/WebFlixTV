package com.tvwebdav.mobile.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.tvwebdav.mobile.MobileMainActivity
import com.tvwebdav.mobile.MobileWebDavApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground Media3 [MediaSessionService] enabling low-power background audio playback
 * (both lossless music and video audio-only background listening) with Android lock-screen
 * artwork, media notification controls, and Bluetooth/headset media button support.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class MobilePlaybackService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val controller = (application as MobileWebDavApp).playbackController
        serviceScope.launch {
            controller.activePlayer.collectLatest { player ->
                rebindSession(player)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        releaseSession()
        super.onDestroy()
    }

    private fun rebindSession(player: Player?) {
        if (mediaSession?.player === player && player != null) return
        releaseSession()
        if (player == null) return

        val openPlayerIntent = Intent(this, MobileMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ACTIVE_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            1001,
            openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val session = MediaSession.Builder(this, player)
            .setId("webflix_mobile_session")
            .setSessionActivity(sessionActivity)
            .build()
        mediaSession = session
        addSession(session)
    }

    private fun releaseSession() {
        val existing = mediaSession ?: return
        mediaSession = null
        removeSession(existing)
        existing.release()
    }

    companion object {
        const val EXTRA_OPEN_ACTIVE_PLAYER = "extra_open_active_player"
    }
}
