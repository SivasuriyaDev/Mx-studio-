package com.mxstudio.player.ui.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mxstudio.player.R
import com.mxstudio.player.data.DemoMedia
import com.mxstudio.player.data.SafMediaScanner
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.AspectMode
import com.mxstudio.player.model.DecoderMode
import com.mxstudio.player.model.LockMode
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.MediaPlaylist
import com.mxstudio.player.model.PlayerLaunchRequest
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.model.SubtitleTrack
import com.mxstudio.player.model.VideoColorProfile
import com.mxstudio.player.model.VideoEnhancePreset
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.player.MxPlayerController
import com.mxstudio.player.player.PlayerPlaybackSnapshot
import com.mxstudio.player.player.TorrentPhase
import com.mxstudio.player.player.TorrentStreamState
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.MxSlateDark
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.MxViolet
import com.mxstudio.player.ui.theme.OutfitFontFamily
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    request: PlayerLaunchRequest,
    controller: MxPlayerController,
    snapshot: PlayerPlaybackSnapshot,
    queueItems: List<MediaItem>,
    playlists: List<MediaPlaylist> = emptyList(),
    isDspActive: Boolean = false,
    isDolbyAtmosActive: Boolean = false,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    decoderMode: DecoderMode,
    seekStepSec: Int,
    backgroundPlayEnabled: Boolean,
    initialBrightness: Float = -1f,
    onSaveBrightness: (Float) -> Unit = {},
    onFallbackYouTubeTrailer: ((String) -> Unit)? = null,
    onMinimizeToMiniPlayer: () -> Unit,
    onCloseCompletely: () -> Unit,
    onToggleBackgroundPlay: (Boolean) -> Unit,
    onCycleDecoder: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onSelectQueueItem: (MediaItem) -> Unit,
    onRemoveFromQueue: (String) -> Unit,
    onSwitchMovieSource: (Int) -> Unit,
    onTryNextWorkingSource: (() -> Unit)? = null,
    onAddBookmark: (Double, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onImportSubtitleTrack: (SubtitleTrack) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onAddToPlaylist: (String, String) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, String) -> Unit = { _, _ -> },
    onOpenAudioStudio: () -> Unit,
    onRequestPip: () -> Unit,
    torrentState: TorrentStreamState = TorrentStreamState(),
    onOpenTorrentExternally: () -> Unit = {},
    onRetryTorrent: () -> Unit = {},
    subtitlesEnabled: Boolean = true,
    onToggleSubtitles: (Boolean) -> Unit = {},
    initialPictureSettings: VideoPictureSettings = VideoPictureSettings(),
    autoEnhanceLowRes: Boolean = true,
    onUpdatePictureSettings: (VideoPictureSettings) -> Unit = {},
    onToggleAutoEnhanceLowRes: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val configuration = LocalConfiguration.current
    val item = request.item
    val isAudio = item.kind == MediaKind.AUDIO
    val isTorrentLoadingStage = !isAudio && torrentState.isActive && (
        torrentState.phase == TorrentPhase.FETCHING_METADATA ||
            torrentState.phase == TorrentPhase.CONNECTING_PEERS ||
            torrentState.phase == TorrentPhase.BUFFERING
        )
    val isTorrentErrorStage = !isAudio && torrentState.isActive && torrentState.phase == TorrentPhase.ERROR
    val isTorrentOverlayActive = isTorrentLoadingStage || isTorrentErrorStage
    val isTorrentStreamingLive = !isAudio && torrentState.isActive && torrentState.phase == TorrentPhase.READY

    var controlsVisible by remember { mutableStateOf(true) }
    var hudInteractionNonce by remember { mutableIntStateOf(0) }
    var isScrubbingTimeline by remember { mutableStateOf(false) }
    var scrubPreviewMs by remember { mutableLongStateOf(0L) }

    var lockMode by remember { mutableStateOf(LockMode.NONE) }
    var lockOverlayVisible by remember { mutableStateOf(true) }
    var lockTapNonce by remember { mutableIntStateOf(0) }

    var aspectMode by remember(item.id) { mutableStateOf(AspectMode.FIT) }
    var zoomLevel by remember(item.id) { mutableFloatStateOf(1.0f) }
    var panX by remember(item.id) { mutableFloatStateOf(0f) }
    var panY by remember(item.id) { mutableFloatStateOf(0f) }
    var isMirrored by remember { mutableStateOf(false) }
    var volumePercent by remember { mutableIntStateOf(controller.readEffectiveVolumePercent()) }
    var isMuted by remember { mutableStateOf(controller.currentIsMuted) }
    var brightness by remember(item.id) {
        mutableFloatStateOf(readInitialBrightness(context, initialBrightness))
    }
    var abPointA by remember { mutableStateOf<Double?>(null) }
    var abPointB by remember { mutableStateOf<Double?>(null) }
    var sleepTimerEndMs by remember { mutableLongStateOf(0L) }
    var activeSheet by remember { mutableStateOf(PlayerSheetType.NONE) }

    var selectedSubtitleTrackIdx by remember {
        mutableIntStateOf(if (item.defaultSubtitles.isNotEmpty() || item.subtitleTracks.isNotEmpty()) 0 else -1)
    }
    var subtitleOffsetMs by remember { mutableLongStateOf(0L) }
    var subtitleSizeSp by remember { mutableFloatStateOf(18f) }
    var pictureSettings by remember { mutableStateOf(initialPictureSettings) }
    var autoEnhanceHandledForItem by remember(item.id) { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialPictureSettings) {
        pictureSettings = initialPictureSettings
    }

    val applyPictureUpdate: (VideoPictureSettings) -> Unit = { next ->
        pictureSettings = next
        onUpdatePictureSettings(next)
    }

    LaunchedEffect(item.id, snapshot.videoHeight, autoEnhanceLowRes) {
        if (!isAudio &&
            !snapshot.isDemoVisualMode &&
            autoEnhanceLowRes &&
            !autoEnhanceHandledForItem &&
            snapshot.videoHeight in 1..600
        ) {
            autoEnhanceHandledForItem = true
            if (pictureSettings.enhancePreset == VideoEnhancePreset.OFF) {
                val upgraded = VideoPictureSettings.fromPreset(
                    preset = VideoEnhancePreset.OLD_MOVIE_HD,
                    currentProfile = pictureSettings.profile,
                    splitCompare = false
                )
                pictureSettings = upgraded
                onUpdatePictureSettings(upgraded)
                gestureHudText = "Low-Res ${snapshot.videoHeight}p · HD Remaster ON"
            }
        }
    }
    var activeDragHudMode by remember { mutableStateOf("") }
    var doubleTapSide by remember { mutableIntStateOf(0) }
    var isSpeedBoosted by remember { mutableStateOf(false) }
    var preBoostSpeed by remember { mutableFloatStateOf(1.0f) }

    var viewportWidthPx by remember { mutableIntStateOf(1080) }
    var viewportHeightPx by remember { mutableIntStateOf(720) }

    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val content = SafMediaScanner.readTextFromUri(context, uri)
            if (!content.isNullOrBlank()) {
                val cues = SubtitleParser.parseSubtitles(content)
                if (cues.isNotEmpty()) {
                    onImportSubtitleTrack(SubtitleTrack(lang = "custom", label = "Imported Subtitles", cues = cues))
                    selectedSubtitleTrackIdx = item.subtitleTracks.size
                    if (!subtitlesEnabled) onToggleSubtitles(true)
                }
            }
        }
    }

    LaunchedEffect(subtitlesEnabled, item.id) {
        controller.setSubtitlesEnabled(subtitlesEnabled)
    }

    // Apply window brightness cleanly and restore system brightness + orientation on exit
    LaunchedEffect(brightness) {
        val activity = context as? Activity
        val attrs = activity?.window?.attributes
        if (attrs != null) {
            attrs.screenBrightness = brightness.coerceIn(0.02f, 1.0f)
            activity.window.attributes = attrs
        }
    }

    // Auto-rotate to horizontal landscape, hide system bars (network/battery/clock/nav), & keep screen on for video
    LaunchedEffect(item.id, isAudio, controlsVisible) {
        val activity = context as? Activity ?: return@LaunchedEffect
        val window = activity.window
        val insetsController = WindowCompat.getInsetsController(window, hostView)
        if (!isAudio) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                window.attributes = attrs
            }
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? Activity
            val window = activity?.window
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val attrs = window.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
                window.attributes = attrs
                WindowCompat.getInsetsController(window, hostView).show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Auto-fallback to embedded in-app YouTube stage or next working movie mirror if startup fails
    var lastAutoFailedUrl by remember(item.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(snapshot.errorMessage, item.id, item.sourceUrl) {
        if (snapshot.errorMessage != null) {
            if (item.id.startsWith("trailer-") && onFallbackYouTubeTrailer != null) {
                onFallbackYouTubeTrailer(item.id)
            } else if (
                snapshot.positionMs < 3000L &&
                request.candidateStreams.size > 1 &&
                onTryNextWorkingSource != null &&
                lastAutoFailedUrl != item.sourceUrl
            ) {
                lastAutoFailedUrl = item.sourceUrl
                onTryNextWorkingSource()
            }
        }
    }

    // Keep UI volume in sync with hardware buttons when opening the volume sheet (never force-reset system volume!)
    LaunchedEffect(activeSheet) {
        if (activeSheet == PlayerSheetType.VOLUME && !isMuted && volumePercent <= 100) {
            val sysPct = controller.readCurrentSystemVolumePercent()
            volumePercent = sysPct
        }
    }

    // Smart 3.8s HUD auto-hide when playing and no sheets/scrubbing active
    LaunchedEffect(
        isAudio,
        controlsVisible,
        snapshot.isPlaying,
        activeSheet,
        isScrubbingTimeline,
        lockMode,
        hudInteractionNonce
    ) {
        if (!isAudio && controlsVisible && snapshot.isPlaying && activeSheet == PlayerSheetType.NONE && !isScrubbingTimeline && lockMode == LockMode.NONE) {
            delay(3800L)
            controlsVisible = false
        }
    }

    // Lock overlay auto-hide after 3s (re-appears on tap while locked)
    LaunchedEffect(lockMode, lockOverlayVisible, lockTapNonce) {
        if (lockMode != LockMode.NONE && lockOverlayVisible) {
            delay(3000L)
            lockOverlayVisible = false
        }
    }

    // Sleep timer & A-B loop poll (idle when paused to save battery & eliminate lag)
    LaunchedEffect(snapshot.isPlaying, sleepTimerEndMs, abPointA, abPointB) {
        if (!snapshot.isPlaying && sleepTimerEndMs <= 0L) {
            controller.syncSnapshot()
            return@LaunchedEffect
        }
        while (true) {
            controller.syncSnapshot()
            val posSec = controller.snapshot.value.positionMs / 1000.0
            val a = abPointA
            val b = abPointB
            if (a != null && b != null && b > a && posSec >= b) {
                controller.seekToMs((a * 1000.0).toLong())
            }
            if (sleepTimerEndMs > 0L && System.currentTimeMillis() >= sleepTimerEndMs) {
                controller.setPlayWhenReady(false)
                sleepTimerEndMs = 0L
            }
            delay(if (snapshot.isPlaying) 300L else 1000L)
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(1100)
            gestureHudText = null
            if (activeDragHudMode.isNotEmpty()) activeDragHudMode = ""
        }
    }

    LaunchedEffect(doubleTapSide) {
        if (doubleTapSide != 0) {
            delay(650)
            doubleTapSide = 0
        }
    }

    BackHandler {
        if (activeSheet != PlayerSheetType.NONE) {
            activeSheet = PlayerSheetType.NONE
        } else if (isTorrentOverlayActive) {
            onCloseCompletely()
        } else if (lockMode != LockMode.NONE) {
            lockMode = LockMode.NONE
        } else if ((isAudio && snapshot.isPlaying) || (backgroundPlayEnabled && snapshot.isPlaying)) {
            onMinimizeToMiniPlayer()
        } else {
            onCloseCompletely()
        }
    }

    val colorMatrixFilter = remember(pictureSettings) { buildColorMatrixFilter(pictureSettings) }
    val allSubTracks = remember(item) {
        val list = mutableListOf<SubtitleTrack>()
        if (item.subtitleTracks.isNotEmpty()) {
            list.addAll(item.subtitleTracks)
        } else if (item.defaultSubtitles.isNotEmpty()) {
            list.add(SubtitleTrack("default", "Embedded Subtitles", item.defaultSubtitles))
        }
        list
    }
    val activeCues = if (subtitlesEnabled && selectedSubtitleTrackIdx >= 0) {
        allSubTracks.getOrNull(selectedSubtitleTrackIdx)?.cues.orEmpty()
    } else {
        emptyList()
    }
    val currentCue = remember(activeCues, snapshot.positionMs, subtitleOffsetMs) {
        SubtitleParser.findActiveCue(activeCues, snapshot.positionMs, subtitleOffsetMs)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged {
                viewportWidthPx = it.width.coerceAtLeast(320)
                viewportHeightPx = it.height.coerceAtLeast(320)
            }
    ) {
        if (isAudio) {
            MusicNowPlayingStage(
                item = item,
                snapshot = snapshot,
                queueCount = queueItems.size,
                isDspActive = isDspActive,
                isDolbyAtmosActive = isDolbyAtmosActive,
                isMuted = isMuted || volumePercent == 0,
                shuffleEnabled = shuffleEnabled,
                repeatMode = repeatMode,
                onBack = {
                    if (snapshot.isPlaying) onMinimizeToMiniPlayer() else onCloseCompletely()
                },
                onTogglePlayPause = { controller.togglePlayPause() },
                onSeekToMs = { controller.seekToMs(it) },
                onSkipPrev = onSkipPrev,
                onSkipNext = onSkipNext,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = { onToggleFavorite(item.id) },
                onOpenAddToPlaylist = { activeSheet = PlayerSheetType.ADD_TO_PLAYLIST },
                onOpenVolume = { activeSheet = PlayerSheetType.VOLUME },
                onOpenQueue = { activeSheet = PlayerSheetType.QUEUE },
                onOpenAudioStudio = onOpenAudioStudio,
                onOpenSleepTimer = { activeSheet = PlayerSheetType.SLEEP_TIMER }
            )
        } else {
            val density = LocalDensity.current
            val totalDurationMs = snapshot.durationMs.takeIf { it > 0L }
                ?: (item.durationSec * 1000L).coerceAtLeast(1000L)

            val videoContainerModifier = remember(aspectMode, viewportWidthPx, viewportHeightPx, density) {
                when (aspectMode) {
                    AspectMode.RATIO_16_9, AspectMode.RATIO_4_3 -> {
                        val targetRatio = if (aspectMode == AspectMode.RATIO_16_9) 16f / 9f else 4f / 3f
                        val vw = viewportWidthPx.toFloat()
                        val vh = viewportHeightPx.toFloat().coerceAtLeast(1f)
                        val (bw, bh) = if (vw / vh > targetRatio) {
                            (vh * targetRatio) to vh
                        } else {
                            vw to (vw / targetRatio)
                        }
                        with(density) {
                            Modifier.size(width = bw.toDp(), height = bh.toDp())
                        }
                    }
                    else -> Modifier.fillMaxSize()
                }
            }

            // Video Surface (TextureView-backed so zoom, pan, mirror & exact aspect modes work smoothly)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = videoContainerModifier
                        .graphicsLayer {
                            scaleX = zoomLevel * (if (isMirrored) -1f else 1f)
                            scaleY = zoomLevel
                            translationX = panX
                            translationY = panY
                        }
                ) {
                    if (snapshot.isDemoVisualMode) {
                        val resId = DemoMedia.drawableForName(item.drawableResName)
                        if (resId != null) {
                            Image(
                                painter = painterResource(resId),
                                contentDescription = item.title,
                                contentScale = when (aspectMode) {
                                    AspectMode.FIT -> ContentScale.Fit
                                    AspectMode.CROP -> ContentScale.Crop
                                    AspectMode.FILL, AspectMode.RATIO_16_9, AspectMode.RATIO_4_3 -> ContentScale.FillBounds
                                },
                                colorFilter = colorMatrixFilter,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                (LayoutInflater.from(ctx).inflate(R.layout.mx_video_player_view, null, false) as PlayerView).apply {
                                    useController = false
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    player = controller.playerOrNull
                                }
                            },
                            update = { view ->
                                if (view.player !== controller.playerOrNull) {
                                    view.player = controller.playerOrNull
                                }
                                val targetResize = when (aspectMode) {
                                    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    AspectMode.CROP -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    AspectMode.FILL, AspectMode.RATIO_16_9, AspectMode.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                }
                                if (view.resizeMode != targetResize) {
                                    view.resizeMode = targetResize
                                    view.requestLayout()
                                    view.findViewById<View?>(androidx.media3.ui.R.id.exo_content_frame)?.requestLayout()
                                }
                                view.subtitleView?.visibility = if (subtitlesEnabled) View.VISIBLE else View.GONE
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Software color grading / dim overlay for video when GPU shader pipeline is inactive
                    if (!snapshot.glVideoEnhanceActive && (pictureSettings.profile != VideoColorProfile.STANDARD || pictureSettings.brightness < 0.99f)) {
                        val tint = when (pictureSettings.profile) {
                            VideoColorProfile.CINEMA -> MxAmber.copy(alpha = 0.08f)
                            VideoColorProfile.NIGHT -> Color(0x26FF9800)
                            VideoColorProfile.NOIR -> Color(0x33000000)
                            VideoColorProfile.VIVID -> MxCyan.copy(alpha = 0.05f)
                            VideoColorProfile.STANDARD -> Color.Transparent
                        }
                        val dimAlpha = (1f - pictureSettings.brightness).coerceIn(0f, 0.7f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(tint)
                                .background(Color.Black.copy(alpha = dimAlpha))
                        )
                    }

                    // Before / After split-compare reference labels
                    if (snapshot.glVideoEnhanceActive && pictureSettings.splitCompare) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(top = 64.dp, start = 24.dp, end = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "ORIGINAL",
                                    color = MxTextSecondary,
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Surface(
                                color = MxCyan.copy(alpha = 0.24f),
                                border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.65f)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "HD REMASTER",
                                    color = MxCyan,
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            // MX Gesture Overlay
            var dragStartX by remember { mutableFloatStateOf(0f) }
            var dragMode by remember { mutableStateOf("") }
            var startVal by remember { mutableFloatStateOf(0f) }

            val currentBrightness by rememberUpdatedState(brightness)
            val currentVolume by rememberUpdatedState(volumePercent)
            val currentPosMs by rememberUpdatedState(snapshot.positionMs)
            val currentDurMs by rememberUpdatedState(snapshot.durationMs)
            val currentDecoder by rememberUpdatedState(decoderMode)
            val currentViewportWidth by rememberUpdatedState(viewportWidthPx)
            val currentViewportHeight by rememberUpdatedState(viewportHeightPx)

            val currentZoom by rememberUpdatedState(zoomLevel)
            val currentPanX by rememberUpdatedState(panX)
            val currentPanY by rememberUpdatedState(panY)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(lockMode, isTorrentOverlayActive) {
                        if (lockMode != LockMode.NONE || isTorrentOverlayActive) return@pointerInput
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var didPinch = false
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2) {
                                    didPinch = true
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val vw = currentViewportWidth.toFloat().coerceAtLeast(320f)
                                    val vh = currentViewportHeight.toFloat().coerceAtLeast(320f)
                                    val nextZoom = (currentZoom * zoomChange).coerceIn(1.0f, 4.0f)
                                    zoomLevel = nextZoom
                                    if (nextZoom <= 1.03f) {
                                        panX = 0f
                                        panY = 0f
                                    } else {
                                        val maxPanX = ((nextZoom - 1f) * vw * 0.5f).coerceAtLeast(0f)
                                        val maxPanY = ((nextZoom - 1f) * vh * 0.5f).coerceAtLeast(0f)
                                        panX = (currentPanX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (currentPanY + panChange.y).coerceIn(-maxPanY, maxPanY)
                                    }
                                    gestureHudText = if (nextZoom <= 1.03f) "Fit Screen (100%)" else "Zoom ${(nextZoom * 100f).roundToInt()}%"
                                    activeDragHudMode = "zoom"
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (didPinch && currentZoom < 1.06f) {
                                zoomLevel = 1.0f
                                panX = 0f
                                panY = 0f
                            }
                        }
                    }
                    .pointerInput(lockMode, seekStepSec, isTorrentOverlayActive) {
                        if (isTorrentOverlayActive) return@pointerInput
                        detectTapGestures(
                            onTap = {
                                if (lockMode == LockMode.NONE) {
                                    controlsVisible = !controlsVisible
                                    hudInteractionNonce++
                                } else {
                                    lockOverlayVisible = true
                                    lockTapNonce++
                                }
                            },
                            onDoubleTap = { offset ->
                                if (lockMode != LockMode.NONE) return@detectTapGestures
                                if (offset.x < currentViewportWidth * 0.38f) {
                                    controller.seekBySec(-seekStepSec)
                                    doubleTapSide = -1
                                    gestureHudText = "Rewind -${seekStepSec}s"
                                    activeDragHudMode = "seek"
                                } else if (offset.x > currentViewportWidth * 0.62f) {
                                    controller.seekBySec(seekStepSec)
                                    doubleTapSide = 1
                                    gestureHudText = "Forward +${seekStepSec}s"
                                    activeDragHudMode = "seek"
                                } else {
                                    controller.togglePlayPause()
                                }
                            },
                            onLongPress = {
                                if (lockMode != LockMode.NONE) return@detectTapGestures
                                preBoostSpeed = snapshot.playbackSpeed
                                isSpeedBoosted = true
                                controller.setSpeed(2.0f)
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isSpeedBoosted) {
                                    isSpeedBoosted = false
                                    controller.setSpeed(preBoostSpeed)
                                }
                            }
                        )
                    }
                    .pointerInput(lockMode, isTorrentOverlayActive) {
                        if (lockMode != LockMode.NONE || isTorrentOverlayActive) return@pointerInput
                        detectDragGestures(
                            onDragStart = { start ->
                                dragStartX = start.x
                                dragMode = ""
                            },
                            onDragEnd = {
                                if (dragMode == "brightness") {
                                    onSaveBrightness(currentBrightness)
                                }
                                dragMode = ""
                            },
                            onDragCancel = {
                                if (dragMode == "brightness") {
                                    onSaveBrightness(currentBrightness)
                                }
                                dragMode = ""
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val vh = currentViewportHeight.coerceAtLeast(320)
                                val vw = currentViewportWidth.coerceAtLeast(320)
                                if (dragMode.isEmpty()) {
                                    dragMode = if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y) * 1.2f) {
                                        startVal = (currentPosMs / 1000f)
                                        "seek"
                                    } else if (dragStartX < vw * 0.5f) {
                                        startVal = currentBrightness
                                        "brightness"
                                    } else {
                                        startVal = currentVolume.toFloat()
                                        "volume"
                                    }
                                    activeDragHudMode = dragMode
                                }
                                when (dragMode) {
                                    "brightness" -> {
                                        startVal = (startVal - dragAmount.y / (vh * 0.62f)).coerceIn(0.02f, 1.0f)
                                        brightness = startVal
                                        gestureHudText = "Brightness ${(brightness * 100).roundToInt()}%"
                                    }
                                    "volume" -> {
                                        val maxVol = if (currentDecoder == DecoderMode.HW) 100f else 200f
                                        startVal = (startVal - (dragAmount.y / (vh * 0.62f)) * maxVol).coerceIn(0f, maxVol)
                                        val nextVol = startVal.roundToInt()
                                        volumePercent = nextVol
                                        isMuted = nextVol == 0
                                        controller.updateUserVolume(nextVol, isMuted)
                                        gestureHudText = if (nextVol > 100) "Boost Volume $nextVol%" else "Volume $nextVol%"
                                    }
                                    "seek" -> {
                                        val durSec = (currentDurMs / 1000f).coerceAtLeast(30f)
                                        val span = (durSec * 0.4f).coerceIn(30f, 150f)
                                        startVal = (startVal + (dragAmount.x / vw) * span).coerceIn(0f, durSec)
                                        val targetMs = (startVal * 1000f).toLong()
                                        scrubPreviewMs = targetMs
                                        controller.seekToMs(targetMs)
                                        gestureHudText = SubtitleParser.formatDuration(startVal.roundToInt())
                                    }
                                }
                            }
                        )
                    }
            )

            // Subtitle Cue Display
            if (currentCue != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = if (controlsVisible) 144.dp else 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = currentCue.text,
                        color = Color.White,
                        fontSize = subtitleSizeSp.sp,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }

            // Center Buffering Spinner (shown cleanly when HUD is hidden)
            if (snapshot.isBuffering && !isTorrentOverlayActive && (!controlsVisible || lockMode != LockMode.NONE)) {
                CircularProgressIndicator(
                    color = MxAmber,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Playback Error Overlay (deferred while integrated torrent overlay owns the stage)
            if (!isTorrentOverlayActive) {
                snapshot.errorMessage?.let { err ->
                    Surface(
                        color = MxSurface1.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                            .border(1.dp, MxRose.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Stream Interrupted", style = MaterialTheme.typography.titleMedium, color = MxRose)
                            Text(err, style = MaterialTheme.typography.bodySmall, color = MxTextSecondary, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (item.id.startsWith("trailer-") && onFallbackYouTubeTrailer != null) {
                                    Button(onClick = { onFallbackYouTubeTrailer(item.id) }) {
                                        Text("In-App Player")
                                    }
                                } else {
                                    if (request.candidateStreams.size > 1) {
                                        Button(onClick = {
                                            val nextIdx = (request.activeCandidateIndex + 1) % request.candidateStreams.size
                                            onSwitchMovieSource(nextIdx)
                                        }) {
                                            Text("Next Server")
                                        }
                                        OutlinedButton(onClick = { activeSheet = PlayerSheetType.AUDIO_AND_SOURCES }) {
                                            Text("Servers")
                                        }
                                    }
                                    OutlinedButton(onClick = onCycleDecoder) {
                                        Text("Switch Decoder")
                                    }
                                }
                                OutlinedButton(onClick = onCloseCompletely) {
                                    Text("Close")
                                }
                            }
                        }
                    }
                }
            }

            // Left / Right Double-Tap Directional Seek Feedback
            DoubleTapSeekFeedback(
                visible = doubleTapSide == -1,
                isForward = false,
                seconds = seekStepSec,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 52.dp)
            )
            DoubleTapSeekFeedback(
                visible = doubleTapSide == 1,
                isForward = true,
                seconds = seekStepSec,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 52.dp)
            )

            // MX-Style Vertical Brightness Meter HUD (Left Edge)
            AnimatedVisibility(
                visible = gestureHudText != null && activeDragHudMode == "brightness",
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
            ) {
                VerticalGestureHudMeter(
                    icon = Icons.Default.BrightnessHigh,
                    progress = ((brightness - 0.02f) / 0.98f).coerceIn(0f, 1f),
                    percentLabel = "${(brightness * 100).roundToInt()}%",
                    accentColor = MxAmber
                )
            }

            // MX-Style Vertical Volume Meter HUD (Right Edge)
            AnimatedVisibility(
                visible = gestureHudText != null && activeDragHudMode == "volume",
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp)
            ) {
                val maxVol = if (decoderMode == DecoderMode.HW) 100f else 200f
                VerticalGestureHudMeter(
                    icon = if (isMuted || volumePercent == 0) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                    progress = (volumePercent / maxVol).coerceIn(0f, 1f),
                    percentLabel = "$volumePercent%",
                    accentColor = MxCyan
                )
            }

            // Top-Center Live 2.0x Hold-Speed Boost Pill
            LiveSpeedBoostBadge(
                visible = isSpeedBoosted,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .displayCutoutPadding()
                    .padding(top = 18.dp)
            )

            // Floating Live Scrub Timestamp Preview above Bottom HUD
            LiveScrubPreviewBadge(
                visible = (isScrubbingTimeline || (gestureHudText != null && activeDragHudMode == "seek" && doubleTapSide == 0)) && !item.isLiveStream,
                previewMs = if (isScrubbingTimeline) scrubPreviewMs else snapshot.positionMs,
                durationMs = totalDurationMs,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (controlsVisible) 138.dp else 44.dp)
            )

            // Generic Gesture HUD Pill (zoom/speed messages)
            AnimatedVisibility(
                visible = gestureHudText != null && activeDragHudMode != "seek" && activeDragHudMode != "brightness" && activeDragHudMode != "volume" && doubleTapSide == 0,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(
                    color = MxCanvas.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.border(1.dp, MxAmber.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                ) {
                    Text(
                        text = gestureHudText.orEmpty(),
                        color = MxAmberLight,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
            }

            // Lock Mode Indicator (toggles visibility on screen tap & starts visible when locked)
            AnimatedVisibility(
                visible = lockMode != LockMode.NONE && lockOverlayVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .displayCutoutPadding()
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.align(Alignment.TopStart),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { lockMode = LockMode.NONE },
                            modifier = Modifier.testTag("player_unlock_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(VideoHudGlassFill)
                                    .border(1.dp, MxAmber.copy(alpha = 0.6f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = "Unlock Screen", tint = MxAmber)
                            }
                        }
                        VideoHudStatusBadge(
                            text = "Locked · Tap to unlock",
                            accentColor = MxAmberLight
                        )
                    }
                }
            }

            // Integrated In-Player Torrent Loading / Error Stage
            AnimatedVisibility(
                visible = isTorrentOverlayActive,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                PlayerTorrentLoadingOverlay(
                    item = item,
                    torrentState = torrentState,
                    hasAlternateServers = request.candidateStreams.size > 1,
                    onBackOrCancel = onCloseCompletely,
                    onSwitchServer = { activeSheet = PlayerSheetType.AUDIO_AND_SOURCES },
                    onRetry = onRetryTorrent,
                    onOpenExternal = onOpenTorrentExternally
                )
            }

            // Video Controls Overlay (Cinema Gradient Scrims + Center Transport + Floating Glassmorphic Top & Bottom Pill Cards)
            AnimatedVisibility(
                visible = controlsVisible && lockMode == LockMode.NONE && !isTorrentOverlayActive,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                val activeCandidate = request.candidateStreams.getOrNull(request.activeCandidateIndex)
                val shortAudioCode = remember(snapshot.embeddedAudioTracks, item.audioTracks, activeCandidate) {
                    resolveShortAudioCode(
                        embedded = snapshot.embeddedAudioTracks,
                        logical = item.audioTracks,
                        candidateAudio = activeCandidate?.audioLabel
                    )
                }
                val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

                val bookmarkFractions = remember(item.bookmarks, totalDurationMs) {
                    if (totalDurationMs <= 0L) emptyList()
                    else item.bookmarks.map { ((it.timeSec * 1000.0) / totalDurationMs.toDouble()).toFloat().coerceIn(0f, 1f) }
                }
                val abLoopFractions = remember(abPointA, abPointB, totalDurationMs) {
                    val a = abPointA
                    if (a == null || totalDurationMs <= 0L) null
                    else {
                        val aFrac = ((a * 1000.0) / totalDurationMs.toDouble()).toFloat().coerceIn(0f, 1f)
                        val bFrac = abPointB?.let { ((it * 1000.0) / totalDurationMs.toDouble()).toFloat().coerceIn(0f, 1f) }
                        aFrac to bFrac
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Subtle top & bottom gradient scrims for crisp contrast
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Black.copy(alpha = 0.68f), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f))
                                )
                            )
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .displayCutoutPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        // Top Floating Glassmorphic Pill Card
                        Surface(
                            color = VideoHudGlassFill,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, VideoHudBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        if (isAudio && backgroundPlayEnabled && snapshot.isPlaying) onMinimizeToMiniPlayer()
                                        else onCloseCompletely()
                                    },
                                    modifier = Modifier.testTag("player_back_button")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(VideoChipDarkFill)
                                            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Back",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = Color.White,
                                        fontFamily = OutfitFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitleLabel = activeCandidate?.filename?.takeIf { it.isNotBlank() }
                                        ?: item.filename.takeIf { it.isNotBlank() }
                                        ?: item.sourceUrl?.takeIf { it.isNotBlank() }
                                        ?: buildString {
                                            append(decoderMode.label)
                                            if (item.resolution.isNotBlank()) append(" · ${item.resolution}")
                                            if (item.isLiveStream) append(" · LIVE")
                                        }
                                    Text(
                                        text = subtitleLabel,
                                        color = MxAmber,
                                        fontFamily = ManropeFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val sourcePillText = if (activeCandidate != null) {
                                        buildString {
                                            append(activeCandidate.qualityLabel)
                                            if (activeCandidate.audioLabel.isNotBlank()) append(" · ${activeCandidate.audioLabel}")
                                            if (!activeCandidate.sizeLabel.isNullOrBlank()) append(" · ${activeCandidate.sizeLabel}")
                                        }
                                    } else {
                                        buildString {
                                            append(decoderMode.label)
                                            if (snapshot.videoWidth > 0 && snapshot.videoHeight > 0) {
                                                append(" · ${snapshot.videoHeight}p")
                                            } else if (item.resolution.isNotBlank()) {
                                                append(" · ${item.resolution}")
                                            }
                                            if (item.isLiveStream) append(" · LIVE")
                                        }
                                    }
                                    VideoHudPill(
                                        text = sourcePillText,
                                        icon = Icons.Default.Refresh,
                                        iconTint = Color(0xFFFCA5A5),
                                        backgroundColor = VideoSourceBurgundyFill,
                                        borderColor = VideoSourceBurgundyBorder,
                                        textColor = Color(0xFFF8FAFC),
                                        maxTextWidth = 170.dp,
                                        onClick = {
                                            hudInteractionNonce++
                                            if (request.candidateStreams.isNotEmpty()) {
                                                activeSheet = PlayerSheetType.AUDIO_AND_SOURCES
                                            } else {
                                                onCycleDecoder()
                                            }
                                        },
                                        modifier = Modifier.testTag("player_decoder_chip")
                                    )

                                    VideoHudPill(
                                        text = shortAudioCode,
                                        icon = Icons.Default.Translate,
                                        iconTint = Color.White,
                                        backgroundColor = VideoChipDarkFill,
                                        borderColor = VideoHudBorder,
                                        textColor = Color.White,
                                        onClick = {
                                            hudInteractionNonce++
                                            activeSheet = PlayerSheetType.AUDIO_AND_SOURCES
                                        }
                                    )

                                    VideoHudPill(
                                        text = "DSP & EQ",
                                        icon = Icons.Default.Tune,
                                        iconTint = if (isDspActive) MxCyan else Color.White,
                                        backgroundColor = VideoChipDarkFill,
                                        borderColor = if (isDspActive) MxCyan.copy(alpha = 0.5f) else VideoHudBorder,
                                        textColor = Color.White,
                                        onClick = {
                                            hudInteractionNonce++
                                            onOpenAudioStudio()
                                        },
                                        modifier = Modifier.testTag("player_dsp_btn")
                                    )

                                    VideoHudPill(
                                        text = if (pictureSettings.isEnhanced) "HD ON" else "HD Remaster",
                                        icon = Icons.Default.AutoAwesome,
                                        iconTint = if (pictureSettings.isEnhanced) MxCyan else Color.White,
                                        backgroundColor = if (pictureSettings.isEnhanced) MxCyan.copy(alpha = 0.16f) else VideoChipDarkFill,
                                        borderColor = if (pictureSettings.isEnhanced) MxCyan.copy(alpha = 0.6f) else VideoHudBorder,
                                        textColor = if (pictureSettings.isEnhanced) MxCyan else Color.White,
                                        onClick = {
                                            hudInteractionNonce++
                                            activeSheet = PlayerSheetType.PICTURE
                                        },
                                        modifier = Modifier.testTag("player_hd_enhance_btn")
                                    )

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                onRequestPip()
                                            },
                                            modifier = Modifier.testTag("player_pip_top_btn")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(VideoChipDarkFill)
                                                    .border(1.dp, VideoHudBorder, RoundedCornerShape(12.dp)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.PictureInPictureAlt,
                                                    contentDescription = "Picture-in-Picture",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Orientation / Fullscreen Toggle Button
                                    IconButton(
                                        onClick = {
                                            hudInteractionNonce++
                                            val act = context as? Activity
                                            if (act != null) {
                                                act.requestedOrientation = if (isLandscape) {
                                                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                                } else {
                                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                                }
                                            }
                                        },
                                        modifier = Modifier.testTag("player_rotate_btn")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(VideoChipDarkFill)
                                                .border(1.dp, VideoHudBorder, RoundedCornerShape(12.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isLandscape) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                                                contentDescription = if (isLandscape) "Exit landscape fullscreen" else "Switch to landscape",
                                                tint = Color.White,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Active Status Badges Row below Top Bar (Reset Zoom / P2P Stream / Sleep Timer / A-B Loop)
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 66.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isTorrentStreamingLive) {
                                val p2pText = buildString {
                                    append("P2P ${torrentState.progressPercent}%")
                                    if (torrentState.seeders > 0 || torrentState.peers > 0) {
                                        append(" · S:${torrentState.seeders}")
                                    }
                                    if (torrentState.downloadSpeedBps > 0L) {
                                        append(" · ${formatPlayerTorrentSpeedShort(torrentState.downloadSpeedBps)}/s")
                                    }
                                }
                                VideoHudStatusBadge(
                                    text = p2pText,
                                    accentColor = MxEmerald,
                                    icon = Icons.Default.CloudDownload,
                                    onClick = if (request.candidateStreams.size > 1) {
                                        {
                                            hudInteractionNonce++
                                            activeSheet = PlayerSheetType.AUDIO_AND_SOURCES
                                        }
                                    } else null
                                )
                            }
                            if (zoomLevel > 1.03f) {
                                VideoHudPill(
                                    text = "Zoom ${(zoomLevel * 100f).roundToInt()}% · Reset",
                                    icon = Icons.Default.FitScreen,
                                    iconTint = MxAmber,
                                    backgroundColor = VideoHudGlassFill,
                                    borderColor = MxAmber.copy(alpha = 0.65f),
                                    textColor = MxAmberLight,
                                    onClick = {
                                        hudInteractionNonce++
                                        zoomLevel = 1.0f
                                        panX = 0f
                                        panY = 0f
                                        aspectMode = AspectMode.FIT
                                        gestureHudText = "Reset to Fit (100%)"
                                    },
                                    modifier = Modifier.testTag("player_reset_zoom_pill")
                                )
                            }
                            if (sleepTimerEndMs > 0L) {
                                val minsLeft = ((sleepTimerEndMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                                VideoHudStatusBadge(
                                    text = "Sleep ${minsLeft}m",
                                    accentColor = MxViolet,
                                    icon = Icons.Default.Bedtime,
                                    onClick = {
                                        hudInteractionNonce++
                                        activeSheet = PlayerSheetType.SLEEP_TIMER
                                    }
                                )
                            }
                            if (abPointA != null) {
                                val loopText = if (abPointB == null) "Loop A Set" else "A-B Loop Active"
                                VideoHudStatusBadge(
                                    text = loopText,
                                    accentColor = MxCyan,
                                    icon = Icons.Default.Repeat,
                                    onClick = {
                                        hudInteractionNonce++
                                        abPointA = null
                                        abPointB = null
                                        gestureHudText = "A-B Loop Cleared"
                                    }
                                )
                            }
                            if (pictureSettings.isEnhanced) {
                                val hdBadgeText = when {
                                    pictureSettings.splitCompare -> "SPLIT COMPARE"
                                    pictureSettings.upscale1080p && snapshot.videoHeight in 1..900 ->
                                        "${snapshot.videoHeight}p -> 1080p HD"
                                    else -> pictureSettings.enhancePreset.label.uppercase(Locale.ROOT)
                                }
                                VideoHudStatusBadge(
                                    text = hdBadgeText,
                                    accentColor = MxCyan,
                                    icon = Icons.Default.AutoAwesome,
                                    onClick = {
                                        hudInteractionNonce++
                                        activeSheet = PlayerSheetType.PICTURE
                                    }
                                )
                            }
                        }

                        // Centered Transport Overlay (Rewind / Play-Pause / Forward) when no error modal is shown
                        if (snapshot.errorMessage == null) {
                            CenterTransportOverlay(
                                isPlaying = snapshot.isPlaying,
                                isBuffering = snapshot.isBuffering,
                                isLiveStream = item.isLiveStream,
                                seekStepSec = seekStepSec,
                                hasQueue = queueItems.size > 1,
                                onSkipPrev = {
                                    hudInteractionNonce++
                                    onSkipPrev()
                                },
                                onRewind = {
                                    hudInteractionNonce++
                                    controller.seekBySec(-seekStepSec)
                                    doubleTapSide = -1
                                },
                                onTogglePlayPause = {
                                    hudInteractionNonce++
                                    controller.togglePlayPause()
                                },
                                onForward = {
                                    hudInteractionNonce++
                                    controller.seekBySec(seekStepSec)
                                    doubleTapSide = 1
                                },
                                onSkipNext = {
                                    hudInteractionNonce++
                                    onSkipNext()
                                },
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }

                        // Bottom Floating Glassmorphic Pill Card
                        Surface(
                            color = VideoHudGlassFill,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, VideoHudBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                if (!item.isLiveStream) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = SubtitleParser.formatDuration((snapshot.positionMs / 1000L).toInt()),
                                            color = Color.White,
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp
                                        )
                                        SleekMediaSeekBar(
                                            positionMs = snapshot.positionMs,
                                            durationMs = totalDurationMs,
                                            bufferedPositionMs = snapshot.bufferedPositionMs,
                                            markerFractions = bookmarkFractions,
                                            abLoopFractions = abLoopFractions,
                                            onSeekToMs = {
                                                hudInteractionNonce++
                                                controller.seekToMs(it)
                                            },
                                            onScrubStateChanged = { scrubbing, previewMs ->
                                                isScrubbingTimeline = scrubbing
                                                scrubPreviewMs = previewMs
                                                if (scrubbing) hudInteractionNonce++
                                            },
                                            activeTrackColor = MxAmber,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                                            thumbColor = MxAmber,
                                            thumbBorderColor = Color.White,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 10.dp)
                                                .testTag("player_seek_slider")
                                        )
                                        Text(
                                            text = SubtitleParser.formatDuration((totalDurationMs / 1000L).toInt()),
                                            color = Color(0xFFCBD5E1),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 12.sp
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Left Transport Controls
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                onToggleShuffle()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Shuffle,
                                                contentDescription = "Shuffle",
                                                tint = if (shuffleEnabled) MxAmber else Color(0xFFCBD5E1),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                onSkipPrev()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipPrevious,
                                                contentDescription = "Previous",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                controller.togglePlayPause()
                                            },
                                            modifier = Modifier.testTag("player_play_pause_btn")
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(CircleShape)
                                                    .background(MxAmber),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (snapshot.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                    contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                                    tint = MxSlateDark,
                                                    modifier = Modifier.size(23.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                onSkipNext()
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.SkipNext,
                                                contentDescription = "Next",
                                                tint = Color.White,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }

                                    Spacer(Modifier.width(4.dp))

                                    // Right Scrollable Tool Chips
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        VideoHudPill(
                                            text = "Audio · $shortAudioCode",
                                            icon = Icons.Default.Translate,
                                            iconTint = Color.White,
                                            backgroundColor = VideoChipDarkFill,
                                            borderColor = VideoHudBorder,
                                            textColor = Color.White,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.AUDIO_AND_SOURCES
                                            },
                                            modifier = Modifier.testTag("player_audio_tracks_btn")
                                        )

                                        VideoHudPill(
                                            text = if (zoomLevel > 1.03f) "${(zoomLevel * 100f).roundToInt()}%" else aspectMode.label,
                                            icon = Icons.Default.AspectRatio,
                                            iconTint = MxAmber,
                                            backgroundColor = VideoAspectAmberFill,
                                            borderColor = MxAmber.copy(alpha = 0.65f),
                                            textColor = MxAmberLight,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.VIDEO_FIT
                                            },
                                            modifier = Modifier.testTag("player_aspect_btn")
                                        )

                                        val ccActive = subtitlesEnabled && (selectedSubtitleTrackIdx >= 0 || allSubTracks.isEmpty())
                                        VideoHudPill(
                                            text = if (ccActive) "CC On" else "CC Off",
                                            icon = Icons.Default.ClosedCaption,
                                            iconTint = if (ccActive) MxAmber else Color.White,
                                            backgroundColor = VideoChipDarkFill,
                                            borderColor = if (ccActive) MxAmber.copy(alpha = 0.55f) else VideoHudBorder,
                                            textColor = Color.White,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.SUBTITLES
                                            },
                                            modifier = Modifier.testTag("player_subtitles_btn")
                                        )

                                        VideoHudPill(
                                            text = "${if (isMuted) 0 else volumePercent}%",
                                            icon = if (isMuted || volumePercent == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                            iconTint = if (isMuted || volumePercent == 0) MxRose else Color.White,
                                            backgroundColor = VideoChipDarkFill,
                                            borderColor = VideoHudBorder,
                                            textColor = Color.White,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.VOLUME
                                            },
                                            modifier = Modifier.testTag("player_volume_btn")
                                        )

                                        VideoHudPill(
                                            text = formatSpeedLabel(snapshot.playbackSpeed),
                                            icon = Icons.Default.Speed,
                                            iconTint = if (kotlin.math.abs(snapshot.playbackSpeed - 1.0f) > 0.04f) MxAmber else Color.White,
                                            backgroundColor = VideoChipDarkFill,
                                            borderColor = if (kotlin.math.abs(snapshot.playbackSpeed - 1.0f) > 0.04f) MxAmber.copy(alpha = 0.55f) else VideoHudBorder,
                                            textColor = if (kotlin.math.abs(snapshot.playbackSpeed - 1.0f) > 0.04f) MxAmberLight else Color.White,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.SPEED
                                            },
                                            modifier = Modifier.testTag("player_speed_btn")
                                        )

                                        IconButton(
                                            onClick = {
                                                hudInteractionNonce++
                                                val isZoomFitted = aspectMode == AspectMode.CROP && zoomLevel <= 1.03f
                                                zoomLevel = 1.0f
                                                panX = 0f
                                                panY = 0f
                                                if (isZoomFitted) {
                                                    aspectMode = AspectMode.FIT
                                                    gestureHudText = "Original Fit"
                                                } else {
                                                    aspectMode = AspectMode.CROP
                                                    gestureHudText = "Zoom to Fit Screen"
                                                }
                                            },
                                            modifier = Modifier.testTag("player_zoom_btn")
                                        ) {
                                            val fitActive = aspectMode == AspectMode.CROP || zoomLevel > 1.03f
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (fitActive) VideoAspectAmberFill else VideoChipDarkFill)
                                                    .border(
                                                        1.dp,
                                                        if (fitActive) MxAmber.copy(alpha = 0.7f) else VideoHudBorder,
                                                        RoundedCornerShape(10.dp)
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.FitScreen,
                                                    contentDescription = "Zoom video to fit screen",
                                                    tint = if (fitActive) MxAmber else Color.White,
                                                    modifier = Modifier.size(17.dp)
                                                )
                                            }
                                        }

                                        VideoHudPill(
                                            text = "More",
                                            icon = Icons.Default.MoreHoriz,
                                            iconTint = Color.White,
                                            backgroundColor = VideoChipDarkFill,
                                            borderColor = VideoHudBorder,
                                            textColor = Color.White,
                                            onClick = {
                                                hudInteractionNonce++
                                                activeSheet = PlayerSheetType.MORE_TOOLS
                                            },
                                            modifier = Modifier.testTag("player_more_btn")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Sub-Sheets
    if (activeSheet != PlayerSheetType.NONE) {
        ModalBottomSheet(
            onDismissRequest = { activeSheet = PlayerSheetType.NONE },
            containerColor = MxSurface1,
            contentColor = MxTextPrimary
        ) {
            when (activeSheet) {
                PlayerSheetType.SUBTITLES -> SubtitlesSheet(
                    tracks = allSubTracks,
                    selectedIdx = selectedSubtitleTrackIdx,
                    subtitlesEnabled = subtitlesEnabled,
                    offsetMs = subtitleOffsetMs,
                    fontSizeSp = subtitleSizeSp,
                    onToggleSubtitles = { enabled ->
                        onToggleSubtitles(enabled)
                        if (enabled && selectedSubtitleTrackIdx < 0 && allSubTracks.isNotEmpty()) {
                            selectedSubtitleTrackIdx = 0
                        }
                    },
                    onSelectIdx = { idx ->
                        selectedSubtitleTrackIdx = idx
                        if (idx < 0) {
                            onToggleSubtitles(false)
                        } else if (!subtitlesEnabled) {
                            onToggleSubtitles(true)
                        }
                    },
                    onChangeOffset = { subtitleOffsetMs = it },
                    onChangeFontSize = { subtitleSizeSp = it },
                    onPickSubtitleFile = { subtitlePicker.launch(arrayOf("*/*")) }
                )

                PlayerSheetType.AUDIO_AND_SOURCES -> AudioAndSourcesSheet(
                    embeddedTracks = snapshot.embeddedAudioTracks,
                    logicalTracks = item.audioTracks,
                    candidateStreams = request.candidateStreams,
                    activeCandidateIdx = request.activeCandidateIndex,
                    onSelectEmbeddedTrack = { g, t -> controller.selectEmbeddedAudioTrack(g, t) },
                    onSelectStream = { idx ->
                        activeSheet = PlayerSheetType.NONE
                        onSwitchMovieSource(idx)
                    }
                )

                PlayerSheetType.BOOKMARKS -> BookmarksSheet(
                    item = item,
                    currentPosSec = snapshot.positionMs / 1000.0,
                    onAdd = { label -> onAddBookmark(snapshot.positionMs / 1000.0, label) },
                    onJump = { sec ->
                        controller.seekToMs((sec * 1000.0).toLong())
                        activeSheet = PlayerSheetType.NONE
                    },
                    onDelete = onDeleteBookmark
                )

                PlayerSheetType.QUEUE -> QueueSheet(
                    queueItems = queueItems,
                    currentId = item.id,
                    onSelectItem = {
                        activeSheet = PlayerSheetType.NONE
                        onSelectQueueItem(it)
                    },
                    onRemove = onRemoveFromQueue
                )

                PlayerSheetType.PICTURE -> PictureSettingsSheet(
                    settings = pictureSettings,
                    snapshot = snapshot,
                    autoEnhanceLowRes = autoEnhanceLowRes,
                    isZoomFitted = aspectMode == AspectMode.CROP,
                    onUpdate = applyPictureUpdate,
                    onToggleAutoEnhance = { enabled ->
                        onToggleAutoEnhanceLowRes(enabled)
                        if (enabled && snapshot.videoHeight in 1..600 && pictureSettings.enhancePreset == VideoEnhancePreset.OFF) {
                            autoEnhanceHandledForItem = true
                            applyPictureUpdate(
                                VideoPictureSettings.fromPreset(
                                    preset = VideoEnhancePreset.OLD_MOVIE_HD,
                                    currentProfile = pictureSettings.profile,
                                    splitCompare = false
                                )
                            )
                            gestureHudText = "Low-Res ${snapshot.videoHeight}p · HD Remaster ON"
                        }
                    },
                    onToggleFillScreen = {
                        if (aspectMode == AspectMode.CROP) {
                            aspectMode = AspectMode.FIT
                            zoomLevel = 1.0f
                            panX = 0f
                            panY = 0f
                            gestureHudText = "Original Aspect (FIT)"
                        } else {
                            aspectMode = AspectMode.CROP
                            zoomLevel = 1.0f
                            panX = 0f
                            panY = 0f
                            gestureHudText = "Zoom to Fill Screen"
                        }
                    }
                )

                PlayerSheetType.SLEEP_TIMER -> SleepTimerSheet(
                    activeEndMs = sleepTimerEndMs,
                    onSetMinutes = { mins ->
                        sleepTimerEndMs = if (mins <= 0) 0L else System.currentTimeMillis() + mins * 60_000L
                        activeSheet = PlayerSheetType.NONE
                    }
                )

                PlayerSheetType.ADD_TO_PLAYLIST -> AddToPlaylistSheet(
                    playlists = playlists,
                    itemId = item.id,
                    onAddToPlaylist = { plId ->
                        onAddToPlaylist(plId, item.id)
                        activeSheet = PlayerSheetType.NONE
                    },
                    onCreatePlaylist = { name ->
                        onCreatePlaylist(name, item.id)
                        activeSheet = PlayerSheetType.NONE
                    }
                )

                PlayerSheetType.VOLUME -> VolumeControlSheet(
                    volumePercent = volumePercent,
                    isMuted = isMuted,
                    allowBoost = decoderMode != DecoderMode.HW,
                    onChangeVolume = { next ->
                        volumePercent = next
                        isMuted = next == 0
                        controller.updateUserVolume(next, isMuted)
                    },
                    onToggleMute = {
                        val nextMuted = !isMuted
                        isMuted = nextMuted
                        controller.updateUserVolume(volumePercent, nextMuted)
                    }
                )

                PlayerSheetType.VIDEO_FIT -> {
                    val effectiveVideoAspect = if (!snapshot.isDemoVisualMode && snapshot.videoWidth > 0 && snapshot.videoHeight > 0) {
                        ((snapshot.videoWidth.toFloat() * snapshot.videoPixelRatio) / snapshot.videoHeight.toFloat()).coerceIn(0.3f, 4.0f)
                    } else {
                        16f / 9f
                    }
                    val screenAspect = (viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)).coerceIn(0.3f, 4.0f)
                    val fitToScreenScale = max(screenAspect / effectiveVideoAspect, effectiveVideoAspect / screenAspect).coerceIn(1.0f, 3.5f)
                    VideoFitAndZoomSheet(
                        aspectMode = aspectMode,
                        zoomLevel = zoomLevel,
                        fitToScreenScale = fitToScreenScale,
                        onSelectAspect = { mode ->
                            aspectMode = mode
                            zoomLevel = 1.0f
                            panX = 0f
                            panY = 0f
                            gestureHudText = "Screen: ${mode.label}"
                        },
                        onZoomToFitScreen = {
                            aspectMode = AspectMode.CROP
                            zoomLevel = 1.0f
                            panX = 0f
                            panY = 0f
                            gestureHudText = "Zoom to Fit Screen"
                            activeSheet = PlayerSheetType.NONE
                        },
                        onSetZoom = { next ->
                            val clamped = next.coerceIn(1.0f, 4.0f)
                            zoomLevel = clamped
                            if (clamped <= 1.03f) {
                                panX = 0f
                                panY = 0f
                            }
                            gestureHudText = "Zoom ${(clamped * 100f).roundToInt()}%"
                        },
                        onResetAll = {
                            aspectMode = AspectMode.FIT
                            zoomLevel = 1.0f
                            panX = 0f
                            panY = 0f
                            gestureHudText = "Original Fit (100%)"
                        }
                    )
                }

                PlayerSheetType.SPEED -> PlaybackSpeedSheet(
                    currentSpeed = snapshot.playbackSpeed,
                    onSetSpeed = { nextSpeed ->
                        controller.setSpeed(nextSpeed)
                    }
                )

                PlayerSheetType.STREAM_INFO -> StreamInfoSheet(
                    item = item,
                    snapshot = snapshot,
                    decoderMode = decoderMode,
                    activeCandidate = request.candidateStreams.getOrNull(request.activeCandidateIndex)
                )

                PlayerSheetType.MORE_TOOLS -> MoreToolsSheet(
                    decoderMode = decoderMode,
                    speedLabel = formatSpeedLabel(snapshot.playbackSpeed),
                    aspectLabel = if (zoomLevel > 1.03f) "${(zoomLevel * 100f).roundToInt()}%" else aspectMode.label,
                    zoomActive = aspectMode != AspectMode.FIT || zoomLevel > 1.03f,
                    isMirrored = isMirrored,
                    abActive = abPointA != null,
                    hasBookmarks = item.bookmarks.isNotEmpty(),
                    pictureModified = pictureSettings.isEnhanced,
                    sleepActive = sleepTimerEndMs > 0L,
                    isAudio = isAudio,
                    backgroundPlayEnabled = backgroundPlayEnabled,
                    onLock = {
                        lockOverlayVisible = true
                        lockMode = LockMode.STANDARD
                        activeSheet = PlayerSheetType.NONE
                    },
                    onPip = {
                        activeSheet = PlayerSheetType.NONE
                        onRequestPip()
                    },
                    onOpenSpeed = { activeSheet = PlayerSheetType.SPEED },
                    onOpenFitZoom = { activeSheet = PlayerSheetType.VIDEO_FIT },
                    onToggleMirror = {
                        isMirrored = !isMirrored
                        gestureHudText = if (isMirrored) "Mirror Flip ON" else "Mirror Flip OFF"
                    },
                    onToggleAbLoop = {
                        val curSec = snapshot.positionMs / 1000.0
                        when {
                            abPointA == null -> { abPointA = curSec; gestureHudText = "A-B Loop: Point A Set" }
                            abPointB == null -> { abPointB = curSec; gestureHudText = "A-B Loop Active" }
                            else -> { abPointA = null; abPointB = null; gestureHudText = "A-B Loop Cleared" }
                        }
                    },
                    onCycleDecoder = onCycleDecoder,
                    onOpenPicture = { activeSheet = PlayerSheetType.PICTURE },
                    onOpenBookmarks = { activeSheet = PlayerSheetType.BOOKMARKS },
                    onOpenQueue = { activeSheet = PlayerSheetType.QUEUE },
                    onOpenSleepTimer = { activeSheet = PlayerSheetType.SLEEP_TIMER },
                    onOpenStreamInfo = { activeSheet = PlayerSheetType.STREAM_INFO },
                    onToggleBackgroundPlay = {
                        onToggleBackgroundPlay(!backgroundPlayEnabled)
                        gestureHudText = if (!backgroundPlayEnabled) "Background Audio ON" else "Background Audio OFF"
                    }
                )

                PlayerSheetType.NONE -> Unit
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun readInitialBrightness(context: Context, savedBrightness: Float): Float {
    if (savedBrightness in 0.02f..1.0f) return savedBrightness
    val windowAttr = (context as? Activity)?.window?.attributes?.screenBrightness ?: -1f
    if (windowAttr > 0f) return windowAttr.coerceIn(0.02f, 1.0f)
    val sysVal = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 160)
    }.getOrDefault(160)
    return (sysVal / 255f).coerceIn(0.05f, 1.0f)
}

@Composable
private fun PlayerTorrentLoadingOverlay(
    item: MediaItem,
    torrentState: TorrentStreamState,
    hasAlternateServers: Boolean,
    onBackOrCancel: () -> Unit,
    onSwitchServer: () -> Unit,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val isError = torrentState.phase == TorrentPhase.ERROR
    val accent = when (torrentState.phase) {
        TorrentPhase.ERROR -> MxRose
        TorrentPhase.BUFFERING -> MxEmerald
        TorrentPhase.CONNECTING_PEERS -> MxCyan
        else -> MxAmberLight
    }
    val phaseLabel = when (torrentState.phase) {
        TorrentPhase.FETCHING_METADATA -> "Fetching torrent metadata..."
        TorrentPhase.CONNECTING_PEERS -> "Connecting to peers & seeders..."
        TorrentPhase.BUFFERING -> "Buffering sequential video..."
        TorrentPhase.READY -> "Starting playback..."
        TorrentPhase.ERROR -> "Torrent Stream Unavailable"
        TorrentPhase.IDLE -> ""
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .testTag("player_torrent_loading_overlay")
    ) {
        // Subtle Cinema Backdrop Artwork
        if (!item.thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.20f,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.72f),
                            MxCanvas.copy(alpha = 0.86f),
                            Color.Black.copy(alpha = 0.92f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // Top Player Bar inside Torrent Stage
            Surface(
                color = VideoHudGlassFill,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, VideoHudBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onBackOrCancel,
                        modifier = Modifier.testTag("player_torrent_back_btn")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(VideoChipDarkFill)
                                .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = Color.White,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOfNotNull(
                                item.artist?.takeIf { it.isNotBlank() },
                                item.resolution.takeIf { it.isNotBlank() },
                                "In-App P2P Stream"
                            ).joinToString(" · "),
                            color = MxAmber,
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (hasAlternateServers) {
                        VideoHudPill(
                            text = "Switch Server",
                            icon = Icons.Default.Refresh,
                            iconTint = Color(0xFFFCA5A5),
                            backgroundColor = VideoSourceBurgundyFill,
                            borderColor = VideoSourceBurgundyBorder,
                            textColor = Color(0xFFF8FAFC),
                            onClick = onSwitchServer,
                            modifier = Modifier.testTag("player_torrent_switch_server_btn")
                        )
                    }
                }
            }

            // Center Scroll-Safe Cinema Torrent Card (fits cleanly in landscape & portrait)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = VideoHudGlassFill,
                    shape = RoundedCornerShape(22.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.16f))
                            ) {
                                if (isError) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = "Torrent error",
                                        tint = accent,
                                        modifier = Modifier.size(24.dp)
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        color = accent,
                                        strokeWidth = 2.6.dp,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = phaseLabel,
                                    color = accent,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                val subtitleFile = torrentState.fileName.takeIf { it.isNotBlank() }
                                    ?: torrentState.title.ifBlank { item.title }
                                Text(
                                    text = subtitleFile,
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (torrentState.fileSizeBytes > 0L && !isError) {
                                Surface(
                                    color = MxSurface2,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, MxBorder)
                                ) {
                                    Text(
                                        text = formatPlayerTorrentBytes(torrentState.fileSizeBytes),
                                        color = MxTextSecondary,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (isError) {
                            Text(
                                text = torrentState.errorMessage
                                    ?: "Could not buffer this torrent. Switch to a Direct link or try another mirror.",
                                color = MxTextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (torrentState.phase == TorrentPhase.BUFFERING && torrentState.progressPercent > 0) {
                                    LinearProgressIndicator(
                                        progress = { (torrentState.progressPercent / 100f).coerceIn(0f, 1f) },
                                        color = accent,
                                        trackColor = MxSurface2,
                                        strokeCap = StrokeCap.Round,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = accent,
                                        trackColor = MxSurface2,
                                        strokeCap = StrokeCap.Round,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (torrentState.phase == TorrentPhase.BUFFERING) {
                                            "Buffer ${torrentState.progressPercent}% (${formatPlayerTorrentBytes(torrentState.bufferedBytes)})"
                                        } else {
                                            "Preparing sequential stream..."
                                        },
                                        color = MxTextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Text(
                                        text = "${formatPlayerTorrentBytes(torrentState.downloadSpeedBps)}/s",
                                        color = MxAmberLight,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PlayerTorrentStatChip(
                                    icon = Icons.Filled.SupervisorAccount,
                                    label = "Seeders",
                                    value = "${torrentState.seeders}",
                                    tint = if (torrentState.seeders > 0) MxEmerald else MxTextMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                PlayerTorrentStatChip(
                                    icon = Icons.Filled.SupervisorAccount,
                                    label = "Peers",
                                    value = "${torrentState.peers}",
                                    tint = if (torrentState.peers > 0) MxCyan else MxTextMuted,
                                    modifier = Modifier.weight(1f)
                                )
                                PlayerTorrentStatChip(
                                    icon = Icons.Filled.Speed,
                                    label = "Speed",
                                    value = formatPlayerTorrentSpeedShort(torrentState.downloadSpeedBps),
                                    tint = MxAmber,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onBackOrCancel,
                                border = BorderStroke(1.dp, MxBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("player_torrent_cancel_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = MxTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text("Cancel", color = MxTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (isError) {
                                Button(
                                    onClick = onRetry,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MxAmber,
                                        contentColor = MxCanvas
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("player_torrent_retry_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text("Retry", maxLines = 1)
                                }
                            } else if (hasAlternateServers) {
                                OutlinedButton(
                                    onClick = onSwitchServer,
                                    border = BorderStroke(1.dp, MxBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("player_torrent_servers_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        tint = MxAmberLight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text("Servers", color = MxTextPrimary, maxLines = 1)
                                }
                            }
                            if (!torrentState.magnetFallbackUri.isNullOrBlank()) {
                                Button(
                                    onClick = onOpenExternal,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MxSurface2,
                                        contentColor = MxCyan
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("player_torrent_external_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text("External", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerTorrentStatChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MxSurface2,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                color = MxTextPrimary,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                color = MxTextMuted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

private fun formatPlayerTorrentBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

private fun formatPlayerTorrentSpeedShort(bps: Long): String {
    if (bps <= 0L) return "0K"
    val kb = bps / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0fK", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1fM", mb)
}
