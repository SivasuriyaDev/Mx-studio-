package com.mxstudio.player.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.mxstudio.player.MainActivity
import com.mxstudio.player.R
import com.mxstudio.player.player.MxPlayerController

@OptIn(UnstableApi::class)
class MediaPlaybackService : MediaSessionService() {

    companion object {
        private const val CHANNEL_ID = "mx_media_playback"
    }

    private var mediaSession: MediaSession? = null
    private lateinit var controller: MxPlayerController

    override fun onCreate() {
        super.onCreate()
        controller = MxPlayerController.getInstance(applicationContext)

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_playback)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_mx_notif)
        setMediaNotificationProvider(notificationProvider)

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val initialPlayer = wrapPlayerForControls(controller.ensurePlayer())
        mediaSession = MediaSession.Builder(this, initialPlayer)
            .setSessionActivity(sessionActivityIntent)
            .build()

        controller.onPlayerRecreated = { updatedExo ->
            mediaSession?.player = wrapPlayerForControls(updatedExo)
        }
    }

    private fun wrapPlayerForControls(exo: ExoPlayer): Player {
        return object : ForwardingPlayer(exo) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands()
                    .buildUpon()
                    .addAll(
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    )
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true

            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                controller.onSkipNextRequested?.invoke() ?: super.seekToNext()
            }

            override fun seekToNextMediaItem() {
                controller.onSkipNextRequested?.invoke() ?: super.seekToNextMediaItem()
            }

            override fun seekToPrevious() {
                if (exo.currentPosition > 3000L) {
                    exo.seekTo(0L)
                } else {
                    controller.onSkipPreviousRequested?.invoke() ?: super.seekToPrevious()
                }
            }

            override fun seekToPreviousMediaItem() {
                if (exo.currentPosition > 3000L) {
                    exo.seekTo(0L)
                } else {
                    controller.onSkipPreviousRequested?.invoke() ?: super.seekToPreviousMediaItem()
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || !player.isPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        controller.onPlayerRecreated = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
