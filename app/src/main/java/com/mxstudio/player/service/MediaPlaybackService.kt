package com.mxstudio.player.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.mxstudio.player.MainActivity
import com.mxstudio.player.R
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.player.MxPlayerController

@OptIn(UnstableApi::class)
class MediaPlaybackService : MediaSessionService() {

    companion object {
        private const val CHANNEL_ID = "mx_media_playback_v2"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_PREV = "com.mxstudio.player.action.PREV"
        const val ACTION_PLAY_PAUSE = "com.mxstudio.player.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.mxstudio.player.action.NEXT"
        const val ACTION_TOGGLE_FAVORITE = "com.mxstudio.player.action.TOGGLE_FAVORITE"
        const val ACTION_TOGGLE_SHUFFLE = "com.mxstudio.player.action.TOGGLE_SHUFFLE"
        const val ACTION_CYCLE_REPEAT = "com.mxstudio.player.action.CYCLE_REPEAT"
        const val ACTION_REWIND_10 = "com.mxstudio.player.action.REWIND_10"
        const val ACTION_FORWARD_10 = "com.mxstudio.player.action.FORWARD_10"
        const val ACTION_CLOSE = "com.mxstudio.player.action.CLOSE"
    }

    private var mediaSession: MediaSession? = null
    private lateinit var controller: MxPlayerController
    private val mainHandler = Handler(Looper.getMainLooper())

    private val cmdFavorite = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)
    private val cmdShuffle = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
    private val cmdRepeat = SessionCommand(ACTION_CYCLE_REPEAT, Bundle.EMPTY)
    private val cmdRewind10 = SessionCommand(ACTION_REWIND_10, Bundle.EMPTY)
    private val cmdForward10 = SessionCommand(ACTION_FORWARD_10, Bundle.EMPTY)
    private val cmdClose = SessionCommand(ACTION_CLOSE, Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        controller = MxPlayerController.getInstance(applicationContext)

        setMediaNotificationProvider(MxMediaNotificationProvider())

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
            .setCallback(MxSessionCallback())
            .build()

        syncCustomButtons()

        controller.onPlayerRecreated = { updatedExo ->
            mainHandler.post {
                mediaSession?.player = wrapPlayerForControls(updatedExo)
                syncCustomButtons()
                onUpdateNotification(mediaSession ?: return@post, updatedExo.isPlaying)
            }
        }
        controller.onNotificationStateChanged = {
            mainHandler.post {
                syncCustomButtons()
                val session = mediaSession ?: return@post
                onUpdateNotification(session, session.player.isPlaying)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (!action.isNullOrBlank()) {
            handleControlAction(action)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun handleControlAction(action: String) {
        val exo = controller.playerOrNull
        when (action) {
            ACTION_PREV -> {
                if (exo != null && exo.currentPosition > 3000L) {
                    exo.seekTo(0L)
                } else {
                    controller.onSkipPreviousRequested?.invoke()
                }
            }
            ACTION_PLAY_PAUSE -> controller.togglePlayPause()
            ACTION_NEXT -> controller.onSkipNextRequested?.invoke()
            ACTION_TOGGLE_FAVORITE -> {
                val callback = controller.onToggleFavoriteRequested
                if (callback != null) {
                    callback.invoke()
                } else {
                    controller.syncNotificationState(isFavorite = !controller.currentIsFavorite)
                }
            }
            ACTION_TOGGLE_SHUFFLE -> {
                val callback = controller.onToggleShuffleRequested
                if (callback != null) {
                    callback.invoke()
                } else {
                    controller.syncNotificationState(shuffleEnabled = !controller.currentShuffleEnabled)
                }
            }
            ACTION_CYCLE_REPEAT -> {
                val callback = controller.onCycleRepeatRequested
                if (callback != null) {
                    callback.invoke()
                } else {
                    val next = when (controller.currentRepeatMode) {
                        RepeatMode.OFF -> RepeatMode.ALL
                        RepeatMode.ALL -> RepeatMode.ONE
                        RepeatMode.ONE -> RepeatMode.OFF
                    }
                    controller.syncNotificationState(repeatMode = next)
                }
            }
            ACTION_REWIND_10 -> controller.seekBySec(-10)
            ACTION_FORWARD_10 -> controller.seekBySec(10)
            ACTION_CLOSE -> {
                val callback = controller.onClosePlaybackRequested
                if (callback != null) {
                    callback.invoke()
                } else {
                    controller.stopPlayback()
                }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }
        syncCustomButtons()
        mediaSession?.let { session ->
            onUpdateNotification(session, session.player.isPlaying)
        }
    }

    private fun buildCommandButtons(): ImmutableList<CommandButton> {
        val isFav = controller.currentIsFavorite
        val isShuffle = controller.currentShuffleEnabled
        val repeatMode = controller.currentRepeatMode
        val isLive = controller.currentIsLive

        val favBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdFavorite)
            .setDisplayName(if (isFav) "Unfavorite" else "Favorite")
            .setCustomIconResId(
                if (isFav) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline
            )
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatIcon = when (repeatMode) {
            RepeatMode.OFF -> R.drawable.ic_notif_repeat_off
            RepeatMode.ALL -> R.drawable.ic_notif_repeat_all
            RepeatMode.ONE -> R.drawable.ic_notif_repeat_one
        }
        val repeatLabel = when (repeatMode) {
            RepeatMode.OFF -> "Repeat Off"
            RepeatMode.ALL -> "Repeat All"
            RepeatMode.ONE -> "Repeat One"
        }
        val repeatBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdRepeat)
            .setDisplayName(repeatLabel)
            .setCustomIconResId(repeatIcon)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdShuffle)
            .setDisplayName(if (isShuffle) "Shuffle On" else "Shuffle Off")
            .setCustomIconResId(
                if (isShuffle) R.drawable.ic_notif_shuffle_on else R.drawable.ic_notif_shuffle_off
            )
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val rewindBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdRewind10)
            .setDisplayName("Rewind 10s")
            .setCustomIconResId(R.drawable.ic_notif_rewind_10)
            .setEnabled(!isLive)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val forwardBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdForward10)
            .setDisplayName("Forward 10s")
            .setCustomIconResId(R.drawable.ic_notif_forward_10)
            .setEnabled(!isLive)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        val closeBtn = CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setSessionCommand(cmdClose)
            .setDisplayName("Close")
            .setCustomIconResId(R.drawable.ic_notif_close)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

        return ImmutableList.of(favBtn, repeatBtn, shuffleBtn, rewindBtn, forwardBtn, closeBtn)
    }

    private fun syncCustomButtons() {
        val session = mediaSession ?: return
        val buttons = buildCommandButtons()
        runCatching {
            session.setCustomLayout(buttons)
            session.setMediaButtonPreferences(buttons)
        }
    }

    private inner class MxSessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val baseResult = super.onConnect(session, controllerInfo)
            val sessionCommands = baseResult.availableSessionCommands.buildUpon()
                .add(cmdFavorite)
                .add(cmdShuffle)
                .add(cmdRepeat)
                .add(cmdRewind10)
                .add(cmdForward10)
                .add(cmdClose)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(baseResult.availablePlayerCommands)
                .setCustomLayout(buildCommandButtons())
                .setMediaButtonPreferences(buildCommandButtons())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            handleControlAction(customCommand.customAction)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private inner class MxMediaNotificationProvider : MediaNotification.Provider {
        override fun createNotification(
            mediaSession: MediaSession,
            customLayout: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback
        ): MediaNotification {
            ensureNotificationChannel()
            val player = mediaSession.player
            val isPlaying = player.isPlaying
            val metadata = player.mediaMetadata

            val title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
                ?: controller.currentTitle
            val subtitle = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: controller.currentSubtitle
            val subText = buildString {
                append("MX Studio")
                val codec = controller.currentCodecLabel
                if (codec.isNotBlank()) {
                    append(" · ")
                    append(codec)
                }
            }

            val artworkBitmap = NotificationArtworkHelper.getOrCreateArtworkBitmap(
                context = this@MediaPlaybackService,
                cacheKey = controller.currentMediaId,
                artworkUri = controller.currentArtworkUri ?: metadata.artworkUri,
                drawableResName = controller.currentDrawableResName,
                isAudio = controller.currentIsAudio
            )

            val accentColor = if (controller.currentIsAudio) {
                Color.parseColor("#10E594")
            } else {
                Color.parseColor("#F59E0B")
            }

            val closeIntent = serviceActionIntent(ACTION_CLOSE, 90)
            val mediaStyle = MediaStyleNotificationHelper.MediaStyle(mediaSession)
                .setShowActionsInCompactView(0, 1, 2)
                .setShowCancelButton(true)
                .setCancelButtonIntent(closeIntent)

            val isFav = controller.currentIsFavorite
            val isShuffle = controller.currentShuffleEnabled
            val repeatMode = controller.currentRepeatMode

            val repeatIcon = when (repeatMode) {
                RepeatMode.OFF -> R.drawable.ic_notif_repeat_off
                RepeatMode.ALL -> R.drawable.ic_notif_repeat_all
                RepeatMode.ONE -> R.drawable.ic_notif_repeat_one
            }
            val repeatTitle = when (repeatMode) {
                RepeatMode.OFF -> "Repeat Off"
                RepeatMode.ALL -> "Repeat All"
                RepeatMode.ONE -> "Repeat One"
            }

            val builder = NotificationCompat.Builder(this@MediaPlaybackService, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mx_notif)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setSubText(subText)
                .setLargeIcon(artworkBitmap)
                .setColor(accentColor)
                .setColorized(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setShowWhen(false)
                .setOngoing(isPlaying)
                .setContentIntent(mediaSession.sessionActivity)
                .setDeleteIntent(closeIntent)
                .setStyle(mediaStyle)
                // Primary compact trio (0, 1, 2)
                .addAction(
                    R.drawable.ic_notif_prev,
                    "Previous",
                    serviceActionIntent(ACTION_PREV, 10)
                )
                .addAction(
                    if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                    if (isPlaying) "Pause" else "Play",
                    serviceActionIntent(ACTION_PLAY_PAUSE, 20)
                )
                .addAction(
                    R.drawable.ic_notif_next,
                    "Next",
                    serviceActionIntent(ACTION_NEXT, 30)
                )
                // Extended all-controls row (Favorite, Shuffle, Repeat, -10s, +10s, Close)
                .addAction(
                    if (isFav) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline,
                    if (isFav) "Remove Favorite" else "Add Favorite",
                    serviceActionIntent(ACTION_TOGGLE_FAVORITE, 40)
                )
                .addAction(
                    if (isShuffle) R.drawable.ic_notif_shuffle_on else R.drawable.ic_notif_shuffle_off,
                    if (isShuffle) "Shuffle On" else "Shuffle Off",
                    serviceActionIntent(ACTION_TOGGLE_SHUFFLE, 50)
                )
                .addAction(
                    repeatIcon,
                    repeatTitle,
                    serviceActionIntent(ACTION_CYCLE_REPEAT, 60)
                )
                .addAction(
                    R.drawable.ic_notif_rewind_10,
                    "-10s",
                    serviceActionIntent(ACTION_REWIND_10, 70)
                )
                .addAction(
                    R.drawable.ic_notif_forward_10,
                    "+10s",
                    serviceActionIntent(ACTION_FORWARD_10, 80)
                )
                .addAction(
                    R.drawable.ic_notif_close,
                    "Close",
                    closeIntent
                )

            return MediaNotification(NOTIFICATION_ID, builder.build())
        }

        override fun handleCustomCommand(
            session: MediaSession,
            action: String,
            extras: Bundle
        ): Boolean {
            handleControlAction(action)
            return true
        }
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MediaPlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_playback),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Rich playback controls on notification shade and lock screen"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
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
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_BACK,
                        Player.COMMAND_SEEK_FORWARD,
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_SET_SHUFFLE_MODE,
                        Player.COMMAND_SET_REPEAT_MODE
                    )
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SEEK_BACK,
                    Player.COMMAND_SEEK_FORWARD,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_SET_REPEAT_MODE -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun getShuffleModeEnabled(): Boolean = controller.currentShuffleEnabled

            override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
                handleControlAction(ACTION_TOGGLE_SHUFFLE)
            }

            override fun getRepeatMode(): Int = when (controller.currentRepeatMode) {
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            }

            override fun setRepeatMode(repeatMode: Int) {
                handleControlAction(ACTION_CYCLE_REPEAT)
            }

            override fun hasNextMediaItem(): Boolean = true

            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekBack() {
                controller.seekBySec(-10)
            }

            override fun seekForward() {
                controller.seekBySec(10)
            }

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
        val isVideo = !controller.currentIsAudio
        if (isVideo || player == null || !player.playWhenReady || player.mediaItemCount == 0 || !player.isPlaying) {
            controller.setPlayWhenReady(false)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        controller.onPlayerRecreated = null
        controller.onNotificationStateChanged = null
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
