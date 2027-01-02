package com.mxstudio.player.player

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.mxstudio.player.model.BufferProfile
import com.mxstudio.player.model.DecoderMode
import com.mxstudio.player.model.DspEngineState
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.service.NotificationArtworkHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import com.mxstudio.player.model.MediaItem as MxMediaItem

data class EmbeddedAudioTrackInfo(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean
)

data class PlayerPlaybackSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val bufferedPercentage: Int = 0,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val errorMessage: String? = null,
    val embeddedAudioTracks: List<EmbeddedAudioTrackInfo> = emptyList(),
    val isDemoVisualMode: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val videoPixelRatio: Float = 1.0f,
    val videoCodecLabel: String = "",
    val audioCodecLabel: String = "",
    val glVideoEnhanceActive: Boolean = false,
    val glFallbackTriggered: Boolean = false
)

@OptIn(UnstableApi::class)
class MxPlayerController(context: Context) {
    private val appContext = context.applicationContext
    val dspEngine = DspAudioEngine()

    private var exoPlayer: ExoPlayer? = null
    private var onEndedCallback: (() -> Unit)? = null
    private var currentDecoder: DecoderMode = DecoderMode.HW_PLUS
    private var currentBuffer: BufferProfile = BufferProfile.SMOOTH
    private var lastLoadedItem: MxMediaItem? = null
    private var lastLoadedResumeSec: Double = 0.0
    private var lastLoadRetriedCleanHeaders: Boolean = false
    private var lastLoadRetriedDecoderFallback: Boolean = false

    @Volatile var onSkipNextRequested: (() -> Unit)? = null
    @Volatile var onSkipPreviousRequested: (() -> Unit)? = null
    @Volatile var onToggleFavoriteRequested: (() -> Unit)? = null
    @Volatile var onToggleShuffleRequested: (() -> Unit)? = null
    @Volatile var onCycleRepeatRequested: (() -> Unit)? = null
    @Volatile var onClosePlaybackRequested: (() -> Unit)? = null
    @Volatile var onNotificationStateChanged: (() -> Unit)? = null
    @Volatile var onPlayerRecreated: ((ExoPlayer) -> Unit)? = null
    @Volatile var onDecoderFallbackRequested: ((DecoderMode) -> Unit)? = null

    @Volatile var currentTitle: String = "MX Studio"
        private set
    @Volatile var currentSubtitle: String = "Hi-Fi Audio"
        private set
    @Volatile var currentAlbum: String = "MX Studio"
        private set
    @Volatile var currentIsAudio: Boolean = true
        private set
    @Volatile var currentIsFavorite: Boolean = false
        private set
    @Volatile var currentShuffleEnabled: Boolean = false
        private set
    @Volatile var currentRepeatMode: RepeatMode = RepeatMode.OFF
        private set
    @Volatile var currentArtworkUri: Uri? = null
        private set
    @Volatile var currentDrawableResName: String? = null
        private set
    @Volatile var currentMediaId: String = "none"
        private set
    @Volatile var currentIsLive: Boolean = false
        private set
    @Volatile var currentCodecLabel: String = ""
        private set
    @Volatile var currentVolumePercent: Int = -1
        private set
    @Volatile var currentIsMuted: Boolean = false
        private set
    @Volatile private var lastDspState: DspEngineState = DspEngineState()
    @Volatile private var currentPictureSettings: VideoPictureSettings = VideoPictureSettings()
    private val hdRemasterEffect = HdRemasterGlEffect()
    @Volatile private var glEffectsSupported: Boolean = true
    @Volatile private var activeGlEffectsAttached: Boolean = false

    private val _snapshot = MutableStateFlow(PlayerPlaybackSnapshot())
    val snapshot: StateFlow<PlayerPlaybackSnapshot> = _snapshot.asStateFlow()

    val playerOrNull: ExoPlayer? get() = exoPlayer

    fun syncNotificationState(
        isFavorite: Boolean? = null,
        shuffleEnabled: Boolean? = null,
        repeatMode: RepeatMode? = null
    ) {
        if (isFavorite != null) currentIsFavorite = isFavorite
        if (shuffleEnabled != null) currentShuffleEnabled = shuffleEnabled
        if (repeatMode != null) currentRepeatMode = repeatMode
        onNotificationStateChanged?.invoke()
    }

    companion object {
        @Volatile
        private var instance: MxPlayerController? = null

        fun getInstance(context: Context): MxPlayerController {
            return instance ?: synchronized(this) {
                instance ?: MxPlayerController(context.applicationContext).also { instance = it }
            }
        }

        fun isDisallowedPrivateFilePath(context: Context, rawPath: String?): Boolean {
            if (rawPath.isNullOrBlank()) return true
            return runCatching {
                val appContext = context.applicationContext
                val target = File(rawPath).canonicalPath
                val dataRoot = appContext.applicationInfo.dataDir?.let { File(it).canonicalPath }
                    ?: return@runCatching false
                val allowedAppDirs = listOf(
                    File(appContext.cacheDir, "torrent_stream").canonicalPath,
                    File(appContext.filesDir, "downloads").canonicalPath,
                    appContext.cacheDir.canonicalPath + File.separator + "demo_"
                )
                if (target.startsWith(dataRoot + File.separator) || target == dataRoot) {
                    allowedAppDirs.none { allowed ->
                        target == allowed || target.startsWith(allowed + File.separator) ||
                            (allowed.endsWith("demo_") && target.startsWith(allowed))
                    }
                } else {
                    false
                }
            }.getOrDefault(true)
        }

        fun isDisallowedPrivateFileUri(context: Context, uri: Uri): Boolean {
            return uri.scheme.equals("file", ignoreCase = true) &&
                isDisallowedPrivateFilePath(context, uri.path)
        }
    }

    fun ensurePlayer(
        decoder: DecoderMode = currentDecoder,
        bufferProfile: BufferProfile = currentBuffer
    ): ExoPlayer {
        val existing = exoPlayer
        if (existing != null && decoder == currentDecoder && bufferProfile == currentBuffer) {
            return existing
        }

        val wasPos = existing?.currentPosition ?: 0L
        val prevMedia = existing?.currentMediaItem
        val prevPlay = existing?.playWhenReady ?: false

        releasePlayerOnly()
        currentDecoder = decoder
        currentBuffer = bufferProfile

        val extMode = when (decoder) {
            DecoderMode.HW_PLUS -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            DecoderMode.HW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
            DecoderMode.SW -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }

        val renderersFactory = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val channelMixer = ChannelMixingAudioProcessor().apply {
                    for (ch in 3..8) {
                        putChannelMixingMatrix(ChannelMixingMatrix.createForConstantPower(ch, 2))
                    }
                }
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(channelMixer))
                    .build()
            }
        }
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)

        val loadControl = when (bufferProfile) {
            BufferProfile.SMOOTH -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(4000, 32000, 1500, 3000)
                .build()
            BufferProfile.FAST -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(1500, 15000, 500, 1000)
                .build()
        }

        val httpFactory = OkHttpDataSource.Factory(ConnectivityRepository.streamClient)
            .setUserAgent(ConnectivityRepository.DESKTOP_BROWSER_UA)
        val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)

        val player = ExoPlayer.Builder(appContext, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onEndedCallback?.invoke()
                }
                syncSnapshot()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncSnapshot()
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                dspEngine.attachToSession(audioSessionId)
                dspEngine.applyState(lastDspState, readEffectiveVolumePercent())
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    _snapshot.update {
                        it.copy(
                            videoWidth = videoSize.width,
                            videoHeight = videoSize.height,
                            videoPixelRatio = videoSize.pixelWidthHeightRatio.takeIf { r -> r > 0f } ?: 1.0f
                        )
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val list = mutableListOf<EmbeddedAudioTrackInfo>()
                var detectedVideoCodec = ""
                var detectedAudioCodec = ""
                tracks.groups.forEachIndexed { gIdx, group ->
                    if (group.type == C.TRACK_TYPE_VIDEO) {
                        for (tIdx in 0 until group.length) {
                            if (group.isTrackSelected(tIdx) || detectedVideoCodec.isEmpty()) {
                                val fmt = group.getTrackFormat(tIdx)
                                detectedVideoCodec = fmt.codecs?.substringBefore('.')?.uppercase()
                                    ?: fmt.sampleMimeType?.substringAfter('/')?.uppercase()
                                    ?: ""
                            }
                        }
                    } else if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val label = listOfNotNull(
                                fmt.label?.takeIf { it.isNotBlank() },
                                fmt.language?.uppercase()?.takeIf { it.isNotBlank() },
                                fmt.codecs?.takeIf { it.isNotBlank() }
                            ).joinToString(" · ").ifBlank { "Track ${list.size + 1}" }
                            val selected = group.isTrackSelected(tIdx)
                            if (selected || detectedAudioCodec.isEmpty()) {
                                detectedAudioCodec = fmt.codecs?.substringBefore('.')?.uppercase()
                                    ?: fmt.sampleMimeType?.substringAfter('/')?.uppercase()
                                    ?: ""
                            }
                            list.add(
                                EmbeddedAudioTrackInfo(
                                    groupIndex = gIdx,
                                    trackIndex = tIdx,
                                    label = label,
                                    selected = selected
                                )
                            )
                        }
                    }
                }
                _snapshot.update {
                    it.copy(
                        embeddedAudioTracks = list,
                        videoCodecLabel = detectedVideoCodec,
                        audioCodecLabel = detectedAudioCodec
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val activeItem = lastLoadedItem
                val curPos = player.currentPosition.coerceAtLeast(0L)
                val isVideoEffectErr = error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
                if (activeItem != null && activeGlEffectsAttached && (isVideoEffectErr || curPos < 2500L)) {
                    glEffectsSupported = false
                    activeGlEffectsAttached = false
                    runCatching { player.stop(); player.setVideoEffects(emptyList()) }
                    _snapshot.update { it.copy(glVideoEnhanceActive = false, glFallbackTriggered = true) }
                    loadMediaInternal(
                        item = activeItem,
                        decoder = currentDecoder,
                        bufferProfile = currentBuffer,
                        resumeSec = (curPos / 1000.0).coerceAtLeast(lastLoadedResumeSec),
                        onEnded = onEndedCallback ?: {},
                        isHeaderRetry = true
                    )
                    return
                }
                val hasCustomHeaders = activeItem != null && (
                    !activeItem.streamOrigin.isNullOrBlank() ||
                        !activeItem.streamReferer.isNullOrBlank()
                    )
                if (activeItem != null && hasCustomHeaders && !lastLoadRetriedCleanHeaders && curPos < 2500L) {
                    val srcLower = activeItem.sourceUrl?.lowercase().orEmpty()
                    val isPlaylist = ".m3u8" in srcLower || ".mpd" in srcLower || "/hls/" in srcLower
                    if (!isPlaylist) {
                        lastLoadRetriedCleanHeaders = true
                        val strippedItem = activeItem.copy(
                            streamOrigin = null,
                            streamReferer = null
                        )
                        loadMediaInternal(
                            item = strippedItem,
                            decoder = currentDecoder,
                            bufferProfile = currentBuffer,
                            resumeSec = lastLoadedResumeSec,
                            onEnded = onEndedCallback ?: {},
                            isHeaderRetry = true
                        )
                        return
                    }
                }
                val rootCause = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
                val isRendererOrCodecErr =
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                        rootCause.any {
                            it is MediaCodecRenderer.DecoderInitializationException ||
                                it is AudioSink.InitializationException ||
                                it.message?.contains("NO_UNSUPPORTED_TYPE", ignoreCase = true) == true
                        }
                if (activeItem != null && !lastLoadRetriedDecoderFallback && isRendererOrCodecErr && currentDecoder != DecoderMode.HW_PLUS) {
                    lastLoadRetriedDecoderFallback = true
                    onDecoderFallbackRequested?.invoke(DecoderMode.HW_PLUS)
                    loadMediaInternal(
                        item = activeItem,
                        decoder = DecoderMode.HW_PLUS,
                        bufferProfile = currentBuffer,
                        resumeSec = (curPos / 1000.0).coerceAtLeast(lastLoadedResumeSec),
                        onEnded = onEndedCallback ?: {},
                        isHeaderRetry = true
                    )
                    return
                }
                val httpCodeErr = rootCause.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
                val httpErr = rootCause.filterIsInstance<HttpDataSource.HttpDataSourceException>().firstOrNull()
                val parserErr = rootCause.filterIsInstance<ParserException>().firstOrNull()
                val diagnosticMsg = when {
                    httpCodeErr != null -> {
                        val code = httpCodeErr.responseCode
                        when (code) {
                            403, 401 -> "Mirror blocked access (HTTP $code) — try next server"
                            404, 410 -> "Video link expired or missing (HTTP $code) — try next server"
                            429 -> "Mirror rate limited (HTTP 429) — try next server"
                            in 500..599 -> "Mirror server error (HTTP $code) — try next server"
                            else -> "Mirror returned HTTP $code — try next server"
                        }
                    }
                    isRendererOrCodecErr -> {
                        val fmtMime = (error as? ExoPlaybackException)?.rendererFormat?.sampleMimeType
                            ?: rootCause.filterIsInstance<MediaCodecRenderer.DecoderInitializationException>().firstOrNull()?.mimeType
                        val codecHint = fmtMime?.substringAfter('/')?.uppercase()?.let { " ($it)" }.orEmpty()
                        "Unsupported codec$codecHint on ${currentDecoder.label} decoder — try switching decoder or server"
                    }
                    parserErr != null -> "Mirror returned invalid media or HTML page instead of video"
                    httpErr != null -> "Network or SSL error connecting to stream mirror"
                    else -> error.localizedMessage ?: "Playback error (${error.errorCodeName})"
                }
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = diagnosticMsg
                    )
                }
            }
        })

        exoPlayer = player
        onPlayerRecreated?.invoke(player)

        if (prevMedia != null) {
            player.setMediaItem(prevMedia, wasPos)
            player.prepare()
            player.playWhenReady = prevPlay
        }
        return player
    }

    fun loadMedia(
        item: MxMediaItem,
        decoder: DecoderMode,
        bufferProfile: BufferProfile,
        resumeSec: Double,
        onEnded: () -> Unit
    ) {
        loadMediaInternal(item, decoder, bufferProfile, resumeSec, onEnded, isHeaderRetry = false)
    }

    private fun loadMediaInternal(
        item: MxMediaItem,
        decoder: DecoderMode,
        bufferProfile: BufferProfile,
        resumeSec: Double,
        onEnded: () -> Unit,
        isHeaderRetry: Boolean,
        autoPlayOverride: Boolean = true
    ) {
        if (!isHeaderRetry) {
            lastLoadedItem = item
            lastLoadedResumeSec = resumeSec
            lastLoadRetriedCleanHeaders = false
            lastLoadRetriedDecoderFallback = false
        }
        onEndedCallback = onEnded
        val player = ensurePlayer(decoder, bufferProfile)
        val src = item.sourceUrl?.trim().orEmpty()

        val uri: Uri
        val isDemoMode: Boolean
        if (src.isBlank()) {
            // Curated showcase item without an external URL: generate playable studio ambient audio file
            val demoFile = ensureDemoAmbientWav(item)
            uri = Uri.fromFile(demoFile)
            isDemoMode = item.kind == MediaKind.VIDEO
        } else {
            val parsed = Uri.parse(src)
            if (parsed.scheme.equals("file", ignoreCase = true) && isDisallowedPrivateFilePath(parsed.path)) {
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = "Blocked unsafe file path"
                    )
                }
                return
            }
            uri = parsed
            isDemoMode = false
        }

        val httpFactory = OkHttpDataSource.Factory(ConnectivityRepository.streamClient)
        val headers = mutableMapOf<String, String>()
        item.streamReferer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        item.streamCookie?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        item.streamOrigin?.takeIf { it.isNotBlank() }?.let { headers["Origin"] = it }
        if (headers.isNotEmpty()) httpFactory.setDefaultRequestProperties(headers)
        httpFactory.setUserAgent(item.streamUserAgent?.takeIf { it.isNotBlank() } ?: ConnectivityRepository.DESKTOP_BROWSER_UA)

        val sourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(appContext, httpFactory))
        if (!item.clearKeyKid.isNullOrBlank() && !item.clearKeyKey.isNullOrBlank()) {
            runCatching {
                val drmManager = buildClearKeyDrmManager(item.clearKeyKid, item.clearKeyKey)
                sourceFactory.setDrmSessionManagerProvider { drmManager }
            }
        }

        val resolvedArtworkUri = resolveArtworkUri(item, src)
        val artistBase = item.artist?.takeIf { it.isNotBlank() } ?: item.folder
        val codecBadge = item.codec.uppercase().takeIf { it.isNotBlank() }.orEmpty()
        val artistLabel = listOfNotNull(
            artistBase.takeIf { it.isNotBlank() },
            codecBadge.takeIf { it.isNotBlank() }
        ).joinToString(" · ")

        currentMediaId = item.id
        currentTitle = item.title
        currentSubtitle = artistLabel.ifBlank { item.folder }
        currentAlbum = item.album?.takeIf { it.isNotBlank() } ?: item.folder
        currentIsAudio = item.kind == MediaKind.AUDIO
        currentIsFavorite = item.isFavorite
        currentIsLive = item.isLiveStream
        currentCodecLabel = codecBadge
        currentArtworkUri = resolvedArtworkUri
        currentDrawableResName = item.drawableResName

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(item.title)
            .setDisplayTitle(item.title)
            .setSubtitle(artistLabel)
            .setArtist(artistLabel)
            .setAlbumTitle(currentAlbum)
            .setMediaType(if (item.kind == MediaKind.AUDIO) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
        if (resolvedArtworkUri != null) {
            metadataBuilder.setArtworkUri(resolvedArtworkUri)
        }
        // Provide embedded artwork bytes for bundled drawables / tracks without external URI so lock screen always renders rich art
        if (resolvedArtworkUri == null || resolvedArtworkUri.scheme == "file" || resolvedArtworkUri.scheme == "content") {
            val artBytes = runCatching {
                NotificationArtworkHelper.getOrCreateArtworkJpeg(
                    context = appContext,
                    cacheKey = item.id,
                    artworkUri = resolvedArtworkUri,
                    drawableResName = item.drawableResName,
                    isAudio = item.kind == MediaKind.AUDIO
                )
            }.getOrNull()
            if (artBytes != null && artBytes.isNotEmpty()) {
                metadataBuilder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
        }
        val metadata = metadataBuilder.build()

        val srcLower = src.lowercase()
        val explicitMime = when {
            item.codec.equals("HLS", true) || ".m3u8" in srcLower || "/hls/" in srcLower -> MimeTypes.APPLICATION_M3U8
            item.codec.equals("DASH", true) || ".mpd" in srcLower -> MimeTypes.APPLICATION_MPD
            else -> null
        }

        val mediaItemBuilder = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(item.id)
            .setMediaMetadata(metadata)
        if (explicitMime != null && src.isNotBlank()) {
            mediaItemBuilder.setMimeType(explicitMime)
        }
        val mediaItem = mediaItemBuilder.build()

        val mediaSource = sourceFactory.createMediaSource(mediaItem)
        val startMs = if (!item.isLiveStream && resumeSec > 0.5) (resumeSec * 1000.0).toLong() else 0L

        val shouldAttachGl = item.kind == MediaKind.VIDEO &&
            !isDemoMode &&
            glEffectsSupported &&
            currentPictureSettings.needsGlPipeline
        hdRemasterEffect.updateSettings(currentPictureSettings)
        val glAppliedOk = runCatching {
            player.stop()
            player.setVideoEffects(if (shouldAttachGl) hdRemasterEffect.buildEffects() else emptyList())
            shouldAttachGl
        }.getOrElse {
            glEffectsSupported = false
            runCatching { player.setVideoEffects(emptyList()) }
            false
        }
        activeGlEffectsAttached = glAppliedOk

        _snapshot.update {
            it.copy(
                errorMessage = null,
                isDemoVisualMode = isDemoMode,
                embeddedAudioTracks = emptyList(),
                videoWidth = 0,
                videoHeight = 0,
                videoPixelRatio = 1.0f,
                glVideoEnhanceActive = glAppliedOk,
                glFallbackTriggered = !glEffectsSupported
            )
        }

        player.setMediaSource(mediaSource, startMs)
        player.volume = if (currentIsMuted || currentVolumePercent == 0) 0f else 1f
        player.prepare()
        player.playWhenReady = autoPlayOverride
        if (player.audioSessionId > 0) {
            dspEngine.attachToSession(player.audioSessionId)
            dspEngine.applyState(lastDspState, readEffectiveVolumePercent())
        }
        syncSnapshot()
        onNotificationStateChanged?.invoke()
    }

    fun updateVideoPictureSettings(settings: VideoPictureSettings, allowReconfigure: Boolean = true) {
        val prev = currentPictureSettings
        currentPictureSettings = settings
        hdRemasterEffect.updateSettings(settings)

        val p = exoPlayer
        val activeItem = lastLoadedItem
        val needsPipelineToggle = prev.needsGlPipeline != settings.needsGlPipeline ||
            (settings.needsGlPipeline && prev.upscale1080p != settings.upscale1080p)

        if (allowReconfigure &&
            p != null &&
            activeItem != null &&
            activeItem.kind == MediaKind.VIDEO &&
            !snapshot.value.isDemoVisualMode &&
            glEffectsSupported &&
            needsPipelineToggle
        ) {
            val curPosMs = p.currentPosition.coerceAtLeast(0L)
            val wasPlaying = p.playWhenReady
            loadMediaInternal(
                item = activeItem,
                decoder = currentDecoder,
                bufferProfile = currentBuffer,
                resumeSec = curPosMs / 1000.0,
                onEnded = onEndedCallback ?: {},
                isHeaderRetry = true,
                autoPlayOverride = wasPlaying
            )
        } else {
            _snapshot.update {
                it.copy(
                    glVideoEnhanceActive = activeGlEffectsAttached && settings.needsGlPipeline,
                    glFallbackTriggered = !glEffectsSupported
                )
            }
        }
    }

    fun selectEmbeddedAudioTrack(groupIndex: Int, trackIndex: Int) {
        val player = exoPlayer ?: return
        val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        val player = exoPlayer ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !enabled)
            .build()
    }

    fun setPlayWhenReady(play: Boolean) {
        exoPlayer?.playWhenReady = play
        syncSnapshot()
    }

    fun togglePlayPause() {
        val p = exoPlayer ?: return
        p.playWhenReady = !p.isPlaying
        syncSnapshot()
    }

    fun seekToMs(ms: Long) {
        val p = exoPlayer ?: return
        val clamped = ms.coerceIn(0L, maxOf(0L, p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
        p.seekTo(clamped)
        syncSnapshot()
    }

    fun seekBySec(deltaSec: Int) {
        val p = exoPlayer ?: return
        seekToMs(p.currentPosition + deltaSec * 1000L)
    }

    fun setSpeed(speed: Float) {
        val safe = speed.coerceIn(0.25f, 4.0f)
        exoPlayer?.playbackParameters = PlaybackParameters(safe)
        syncSnapshot()
    }

    fun readCurrentSystemVolumePercent(): Int {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return 70
        val maxSys = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curSys = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).coerceIn(0, maxSys)
        return ((curSys.toFloat() / maxSys.toFloat()) * 100f).toInt().coerceIn(0, 100)
    }

    fun readEffectiveVolumePercent(): Int {
        if (currentIsMuted) return 0
        val cached = currentVolumePercent
        return if (cached in 0..200) cached else readCurrentSystemVolumePercent()
    }

    fun updateUserVolume(volumePercent: Int, muted: Boolean) {
        val safePercent = volumePercent.coerceIn(0, 200)
        currentVolumePercent = safePercent
        currentIsMuted = muted
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        if (am != null) {
            val maxSys = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val targetSys = if (muted || safePercent <= 0) 0 else ((safePercent.coerceIn(0, 100) / 100f) * maxSys).toInt().coerceIn(0, maxSys)
            runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, targetSys, 0) }
        }
        // Keep player gain binary (muted vs 1.0f) so we never double-attenuate against STREAM_MUSIC
        exoPlayer?.volume = if (muted || safePercent <= 0) 0f else 1f
        dspEngine.applyState(lastDspState, if (muted) 0 else safePercent)
    }

    fun setVolumePercent(volumePercent: Int, muted: Boolean, dspState: DspEngineState) {
        lastDspState = dspState
        updateUserVolume(volumePercent, muted)
    }

    fun applyDsp(dspState: DspEngineState, volumePercent: Int = readEffectiveVolumePercent()) {
        lastDspState = dspState
        dspEngine.applyState(dspState, volumePercent)
    }

    fun syncSnapshot() {
        val p = exoPlayer ?: return
        val dur = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        val pos = p.currentPosition.coerceAtLeast(0L)
        val bufPos = p.bufferedPosition.takeIf { it != C.TIME_UNSET && it >= 0L } ?: pos
        _snapshot.update {
            it.copy(
                isPlaying = p.isPlaying,
                isBuffering = p.playbackState == Player.STATE_BUFFERING,
                positionMs = pos,
                bufferedPositionMs = bufPos,
                bufferedPercentage = p.bufferedPercentage.coerceIn(0, 100),
                durationMs = dur,
                playbackSpeed = p.playbackParameters.speed
            )
        }
    }

    fun stopPlayback() {
        exoPlayer?.stop()
        _snapshot.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    fun resetSnapshotForPendingStream() {
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        _snapshot.update {
            it.copy(
                isPlaying = false,
                isBuffering = true,
                positionMs = 0L,
                bufferedPositionMs = 0L,
                bufferedPercentage = 0,
                durationMs = 0L,
                errorMessage = null,
                embeddedAudioTracks = emptyList(),
                isDemoVisualMode = false,
                videoWidth = 0,
                videoHeight = 0
            )
        }
    }

    private fun buildClearKeyDrmManager(kidHex: String, keyHex: String): DefaultDrmSessionManager {
        val kidB64 = hexToBase64Url(kidHex)
        val keyB64 = hexToBase64Url(keyHex)
        require(isValidBase64Url(kidB64) && isValidBase64Url(keyB64)) { "Invalid ClearKey parameters" }
        val keyObj = org.json.JSONObject()
            .put("kty", "oct")
            .put("k", keyB64)
            .put("kid", kidB64)
        val json = org.json.JSONObject()
            .put("keys", org.json.JSONArray().put(keyObj))
            .put("type", "temporary")
            .toString()
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .build(LocalMediaDrmCallback(json.toByteArray(Charsets.UTF_8)))
    }

    private fun isValidBase64Url(value: String): Boolean =
        value.isNotEmpty() && value.length <= 128 && Regex("^[A-Za-z0-9_-]+$").matches(value)

    private fun hexToBase64Url(input: String): String {
        val clean = input.trim().replace("-", "")
        if (clean.length % 2 != 0 || !Regex("^[0-9a-fA-F]+$").matches(clean)) {
            return input.trim()
        }
        val bytes = ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun ensureDemoAmbientWav(item: MxMediaItem): File {
        val targetDur = item.durationSec.coerceIn(30, 120)
        val file = File(appContext.cacheDir, "demo_${item.id.hashCode()}_$targetDur.wav")
        if (file.exists() && file.length() > 44) return file

        // Synthesize gentle ambient pad audio (C minor / Lo-Fi harmonics at low level) for showcase reels
        val sampleRate = 11025
        val numSamples = sampleRate * targetDur
        val dataSize = numSamples * 2
        val baseFreq = when {
            "monsoon" in item.id -> 196.0
            "velvet" in item.id -> 220.0
            else -> 174.61
        }
        FileOutputStream(file).use { fos ->
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray())
            hdr.putInt(36 + dataSize)
            hdr.put("WAVE".toByteArray())
            hdr.put("fmt ".toByteArray())
            hdr.putInt(16)
            hdr.putShort(1)
            hdr.putShort(1)
            hdr.putInt(sampleRate)
            hdr.putInt(sampleRate * 2)
            hdr.putShort(2)
            hdr.putShort(16)
            hdr.put("data".toByteArray())
            hdr.putInt(dataSize)
            fos.write(hdr.array())

            val chunkSamples = 4096
            val buf = ByteBuffer.allocate(chunkSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
            var idx = 0
            while (idx < numSamples) {
                buf.clear()
                val count = minOf(chunkSamples, numSamples - idx)
                for (i in 0 until count) {
                    val t = (idx + i).toDouble() / sampleRate
                    val wave = if (item.kind == MediaKind.VIDEO) {
                        // Subtle cinema room tone
                        0.0
                    } else {
                        val mod = 0.7 + 0.3 * sin(2.0 * PI * 0.25 * t)
                        (sin(2.0 * PI * baseFreq * t) * 0.08 +
                            sin(2.0 * PI * (baseFreq * 1.5) * t) * 0.05 +
                            sin(2.0 * PI * (baseFreq * 2.0) * t) * 0.03) * mod
                    }
                    buf.putShort((wave.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort())
                }
                fos.write(buf.array(), 0, count * 2)
                idx += count
            }
        }
        return file
    }

    private fun resolveArtworkUri(item: MxMediaItem, src: String): Uri? {
        val thumb = item.thumbnailUrl?.trim()
        if (!thumb.isNullOrBlank()) {
            return runCatching { Uri.parse(thumb) }.getOrNull()
        }
        if (item.kind != MediaKind.AUDIO || (!src.startsWith("content://") && !src.startsWith("file://"))) {
            return null
        }
        if (src.startsWith("file://") && isDisallowedPrivateFilePath(Uri.parse(src).path)) {
            return null
        }
        val cacheDir = File(appContext.cacheDir, "covers").apply { mkdirs() }
        val artFile = File(cacheDir, "art_${item.id.hashCode()}.jpg")
        if (artFile.exists() && artFile.length() > 0L) {
            return Uri.fromFile(artFile)
        }
        return runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                if (src.startsWith("content://")) {
                    mmr.setDataSource(appContext, Uri.parse(src))
                } else {
                    mmr.setDataSource(Uri.parse(src).path ?: return@runCatching null)
                }
                val bytes = mmr.embeddedPicture ?: return@runCatching null
                FileOutputStream(artFile).use { it.write(bytes) }
                Uri.fromFile(artFile)
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrNull()
    }

    private fun isDisallowedPrivateFilePath(rawPath: String?): Boolean =
        Companion.isDisallowedPrivateFilePath(appContext, rawPath)

    private fun releasePlayerOnly() {
        exoPlayer?.release()
        exoPlayer = null
    }

    fun release() {
        dspEngine.release()
        releasePlayerOnly()
    }
}
