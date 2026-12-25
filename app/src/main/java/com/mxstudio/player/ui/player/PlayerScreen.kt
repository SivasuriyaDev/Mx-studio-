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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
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
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.PlayerLaunchRequest
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.model.SubtitleTrack
import com.mxstudio.player.model.VideoColorProfile
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.player.EmbeddedAudioTrackInfo
import com.mxstudio.player.player.MxPlayerController
import com.mxstudio.player.player.PlayerPlaybackSnapshot
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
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
import kotlin.math.max
import kotlin.math.roundToInt

private enum class PlayerSheetType {
    NONE,
    SUBTITLES,
    AUDIO_AND_SOURCES,
    BOOKMARKS,
    QUEUE,
    PICTURE,
    SLEEP_TIMER,
    ADD_TO_PLAYLIST,
    VOLUME,
    VIDEO_FIT,
    MORE_TOOLS
}

private val VideoHudGlassFill = Color(0xE60B0E13)
private val VideoHudBorder = Color(0x24FFFFFF)
private val VideoChipDarkFill = Color(0xFF1A1E25)
private val VideoSourceBurgundyFill = Color(0xFF281117)
private val VideoSourceBurgundyBorder = Color(0xFF6B2130)
private val VideoAspectAmberFill = Color(0xFF2A2009)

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
    onAddBookmark: (Double, String) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onImportSubtitleTrack: (SubtitleTrack) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onAddToPlaylist: (String, String) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, String) -> Unit = { _, _ -> },
    onOpenAudioStudio: () -> Unit,
    onRequestPip: () -> Unit
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val configuration = LocalConfiguration.current
    val item = request.item
    val isAudio = item.kind == MediaKind.AUDIO

    var controlsVisible by remember { mutableStateOf(true) }
    var lockMode by remember { mutableStateOf(LockMode.NONE) }
    var aspectMode by remember(item.id) { mutableStateOf(AspectMode.FIT) }
    var zoomLevel by remember(item.id) { mutableFloatStateOf(1.0f) }
    var panX by remember(item.id) { mutableFloatStateOf(0f) }
    var panY by remember(item.id) { mutableFloatStateOf(0f) }
    var isMirrored by remember { mutableStateOf(false) }
    var volumePercent by remember { mutableIntStateOf(100) }
    var isMuted by remember { mutableStateOf(false) }
    var brightness by remember(item.id) {
        mutableFloatStateOf(readInitialBrightness(context, initialBrightness))
    }
    var abPointA by remember { mutableStateOf<Double?>(null) }
    var abPointB by remember { mutableStateOf<Double?>(null) }
    var sleepTimerEndMs by remember { mutableLongStateOf(0L) }
    var activeSheet by remember { mutableStateOf(PlayerSheetType.NONE) }

    var selectedSubtitleTrackIdx by remember { mutableIntStateOf(if (item.defaultSubtitles.isNotEmpty() || item.subtitleTracks.isNotEmpty()) 0 else -1) }
    var subtitleOffsetMs by remember { mutableLongStateOf(0L) }
    var subtitleSizeSp by remember { mutableFloatStateOf(18f) }
    var pictureSettings by remember { mutableStateOf(VideoPictureSettings()) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var activeDragHudMode by remember { mutableStateOf("") }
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
                }
            }
        }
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

    // Auto-fallback to embedded in-app YouTube stage if direct trailer stream errors out
    LaunchedEffect(snapshot.errorMessage, item.id) {
        if (snapshot.errorMessage != null && item.id.startsWith("trailer-") && onFallbackYouTubeTrailer != null) {
            onFallbackYouTubeTrailer(item.id)
        }
    }

    // Apply system media volume alongside DSP loudness enhancer
    LaunchedEffect(volumePercent, isMuted) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            val maxSys = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val targetSys = if (isMuted || volumePercent <= 0) 0 else ((volumePercent.coerceIn(0, 100) / 100f) * maxSys).roundToInt()
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, targetSys, 0) }
        }
    }

    // Auto-hide controls & sleep timer & A-B loop poll (idle when paused to save battery & eliminate lag)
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

    BackHandler {
        if (activeSheet != PlayerSheetType.NONE) {
            activeSheet = PlayerSheetType.NONE
        } else if (lockMode != LockMode.NONE) {
            lockMode = LockMode.NONE
        } else if ((isAudio || backgroundPlayEnabled) && snapshot.isPlaying) {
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
    val activeCues = allSubTracks.getOrNull(selectedSubtitleTrackIdx)?.cues.orEmpty()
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
            val effectiveVideoAspect = remember(snapshot.videoWidth, snapshot.videoHeight, snapshot.videoPixelRatio, snapshot.isDemoVisualMode) {
                if (!snapshot.isDemoVisualMode && snapshot.videoWidth > 0 && snapshot.videoHeight > 0) {
                    ((snapshot.videoWidth.toFloat() * snapshot.videoPixelRatio) / snapshot.videoHeight.toFloat()).coerceIn(0.3f, 4.0f)
                } else {
                    16f / 9f
                }
            }
            val screenAspect = (viewportWidthPx.toFloat() / viewportHeightPx.toFloat().coerceAtLeast(1f)).coerceIn(0.3f, 4.0f)
            val fitToScreenScale = remember(effectiveVideoAspect, screenAspect) {
                max(screenAspect / effectiveVideoAspect, effectiveVideoAspect / screenAspect).coerceIn(1.0f, 3.5f)
            }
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
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Software color grading / dim overlay for video
                    if (pictureSettings.profile != VideoColorProfile.STANDARD || pictureSettings.brightness < 0.99f) {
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
                    .pointerInput(lockMode) {
                        if (lockMode != LockMode.NONE) return@pointerInput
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
                    .pointerInput(lockMode, seekStepSec) {
                        detectTapGestures(
                            onTap = {
                                if (lockMode == LockMode.NONE) controlsVisible = !controlsVisible
                            },
                            onDoubleTap = { offset ->
                                if (lockMode != LockMode.NONE) return@detectTapGestures
                                if (offset.x < currentViewportWidth * 0.38f) {
                                    controller.seekBySec(-seekStepSec)
                                    gestureHudText = "Rewind -${seekStepSec}s"
                                    activeDragHudMode = "seek"
                                } else if (offset.x > currentViewportWidth * 0.62f) {
                                    controller.seekBySec(seekStepSec)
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
                                gestureHudText = "2.0x Hold Speed"
                                activeDragHudMode = "seek"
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
                    .pointerInput(lockMode) {
                        if (lockMode != LockMode.NONE) return@pointerInput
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
                                        volumePercent = startVal.roundToInt()
                                        isMuted = volumePercent == 0
                                        gestureHudText = if (volumePercent > 100) "Boost Volume $volumePercent%" else "Volume $volumePercent%"
                                    }
                                    "seek" -> {
                                        val durSec = (currentDurMs / 1000f).coerceAtLeast(30f)
                                        val span = (durSec * 0.4f).coerceIn(30f, 150f)
                                        startVal = (startVal + (dragAmount.x / vw) * span).coerceIn(0f, durSec)
                                        controller.seekToMs((startVal * 1000f).toLong())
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
                        .padding(horizontal = 24.dp, vertical = if (controlsVisible) 136.dp else 36.dp)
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

            // Buffering & Error State
            if (snapshot.isBuffering) {
                CircularProgressIndicator(
                    color = MxAmber,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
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
                            } else if (request.candidateStreams.size > 1) {
                                Button(onClick = { activeSheet = PlayerSheetType.AUDIO_AND_SOURCES }) {
                                    Text("Switch Server")
                                }
                            }
                            OutlinedButton(onClick = onCloseCompletely) {
                                Text("Close")
                            }
                        }
                    }
                }
            }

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

            // Gesture HUD Pill
            AnimatedVisibility(
                visible = gestureHudText != null,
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

            // Lock Mode Indicator
            if (lockMode != LockMode.NONE) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .displayCutoutPadding()
                        .padding(16.dp)
                ) {
                    IconButton(
                        onClick = { lockMode = LockMode.NONE },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .clip(CircleShape)
                            .background(MxCanvas.copy(alpha = 0.7f))
                            .testTag("player_unlock_button")
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Unlock Screen", tint = MxAmber)
                    }
                }
            }

            // Video Controls Overlay (Floating Glassmorphic Top & Bottom Pill Cards)
            AnimatedVisibility(
                visible = controlsVisible && lockMode == LockMode.NONE,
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
                                    if (backgroundPlayEnabled && snapshot.isPlaying) onMinimizeToMiniPlayer()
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
                                // Stream Source / Mirror Pill (or Decoder chip on local files)
                                val sourcePillText = if (activeCandidate != null) {
                                    buildString {
                                        append(activeCandidate.qualityLabel)
                                        if (activeCandidate.audioLabel.isNotBlank()) append(" · ${activeCandidate.audioLabel}")
                                        if (!activeCandidate.sizeLabel.isNullOrBlank()) append(" · ${activeCandidate.sizeLabel}")
                                    }
                                } else {
                                    buildString {
                                        append(decoderMode.label)
                                        if (item.resolution.isNotBlank()) append(" · ${item.resolution}")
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
                                        if (request.candidateStreams.isNotEmpty()) {
                                            activeSheet = PlayerSheetType.AUDIO_AND_SOURCES
                                        } else {
                                            onCycleDecoder()
                                        }
                                    },
                                    modifier = Modifier.testTag("player_decoder_chip")
                                )

                                // Audio Track Language Code Pill
                                VideoHudPill(
                                    text = shortAudioCode,
                                    icon = Icons.Default.Translate,
                                    iconTint = Color.White,
                                    backgroundColor = VideoChipDarkFill,
                                    borderColor = VideoHudBorder,
                                    textColor = Color.White,
                                    onClick = { activeSheet = PlayerSheetType.AUDIO_AND_SOURCES }
                                )

                                // DSP & EQ Pill
                                VideoHudPill(
                                    text = "DSP & EQ",
                                    icon = Icons.Default.Tune,
                                    iconTint = if (isDspActive) MxCyan else Color.White,
                                    backgroundColor = VideoChipDarkFill,
                                    borderColor = if (isDspActive) MxCyan.copy(alpha = 0.5f) else VideoHudBorder,
                                    textColor = Color.White,
                                    onClick = onOpenAudioStudio,
                                    modifier = Modifier.testTag("player_dsp_btn")
                                )

                                // Orientation / Fullscreen Toggle Button
                                IconButton(
                                    onClick = {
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

                    // Floating Reset Zoom Pill when manually zoomed in
                    if (zoomLevel > 1.03f) {
                        VideoHudPill(
                            text = "Zoom ${(zoomLevel * 100f).roundToInt()}% · Reset",
                            icon = Icons.Default.FitScreen,
                            iconTint = MxAmber,
                            backgroundColor = VideoHudGlassFill,
                            borderColor = MxAmber.copy(alpha = 0.65f),
                            textColor = MxAmberLight,
                            onClick = {
                                zoomLevel = 1.0f
                                panX = 0f
                                panY = 0f
                                aspectMode = AspectMode.FIT
                                gestureHudText = "Reset to Fit (100%)"
                            },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 66.dp)
                                .testTag("player_reset_zoom_pill")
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
                                val totalMs = snapshot.durationMs.takeIf { it > 0L }
                                    ?: (item.durationSec * 1000L).coerceAtLeast(1000L)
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
                                        durationMs = totalMs,
                                        onSeekToMs = { controller.seekToMs(it) },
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
                                        text = SubtitleParser.formatDuration((totalMs / 1000L).toInt()),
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = onToggleShuffle) {
                                        Icon(
                                            imageVector = Icons.Default.Shuffle,
                                            contentDescription = "Shuffle",
                                            tint = if (shuffleEnabled) MxAmber else Color(0xFFCBD5E1),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(onClick = onSkipPrev) {
                                        Icon(
                                            imageVector = Icons.Default.SkipPrevious,
                                            contentDescription = "Previous",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { controller.togglePlayPause() },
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
                                    IconButton(onClick = onSkipNext) {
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
                                        onClick = { activeSheet = PlayerSheetType.AUDIO_AND_SOURCES },
                                        modifier = Modifier.testTag("player_audio_tracks_btn")
                                    )

                                    VideoHudPill(
                                        text = if (zoomLevel > 1.03f) "${(zoomLevel * 100f).roundToInt()}%" else aspectMode.label,
                                        icon = Icons.Default.AspectRatio,
                                        iconTint = MxAmber,
                                        backgroundColor = VideoAspectAmberFill,
                                        borderColor = MxAmber.copy(alpha = 0.65f),
                                        textColor = MxAmberLight,
                                        onClick = { activeSheet = PlayerSheetType.VIDEO_FIT },
                                        modifier = Modifier.testTag("player_aspect_btn")
                                    )

                                    VideoHudPill(
                                        text = if (selectedSubtitleTrackIdx >= 0) "CC On" else "CC Off",
                                        icon = Icons.Default.ClosedCaption,
                                        iconTint = if (selectedSubtitleTrackIdx >= 0) MxAmber else Color.White,
                                        backgroundColor = VideoChipDarkFill,
                                        borderColor = if (selectedSubtitleTrackIdx >= 0) MxAmber.copy(alpha = 0.55f) else VideoHudBorder,
                                        textColor = Color.White,
                                        onClick = { activeSheet = PlayerSheetType.SUBTITLES },
                                        modifier = Modifier.testTag("player_subtitles_btn")
                                    )

                                    VideoHudPill(
                                        text = "${if (isMuted) 0 else volumePercent}%",
                                        icon = if (isMuted || volumePercent == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                        iconTint = if (isMuted || volumePercent == 0) MxRose else Color.White,
                                        backgroundColor = VideoChipDarkFill,
                                        borderColor = VideoHudBorder,
                                        textColor = Color.White,
                                        onClick = { activeSheet = PlayerSheetType.VOLUME },
                                        modifier = Modifier.testTag("player_volume_btn")
                                    )

                                    VideoHudPill(
                                        text = formatSpeedLabel(snapshot.playbackSpeed),
                                        icon = null,
                                        iconTint = Color.White,
                                        backgroundColor = VideoChipDarkFill,
                                        borderColor = if (snapshot.playbackSpeed != 1.0f) MxAmber.copy(alpha = 0.55f) else VideoHudBorder,
                                        textColor = if (snapshot.playbackSpeed != 1.0f) MxAmberLight else Color.White,
                                        onClick = {
                                            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                            val idx = speeds.indexOfFirst { kotlin.math.abs(it - snapshot.playbackSpeed) < 0.05f }
                                            val next = speeds[(idx + 1) % speeds.size]
                                            controller.setSpeed(next)
                                            gestureHudText = "Speed ${formatSpeedLabel(next)}"
                                        },
                                        modifier = Modifier.testTag("player_speed_btn")
                                    )

                                    IconButton(
                                        onClick = {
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
                                        onClick = { activeSheet = PlayerSheetType.MORE_TOOLS },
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
                    offsetMs = subtitleOffsetMs,
                    fontSizeSp = subtitleSizeSp,
                    onSelectIdx = { selectedSubtitleTrackIdx = it },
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
                    onUpdate = { pictureSettings = it }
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
                    },
                    onToggleMute = { isMuted = !isMuted }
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

                PlayerSheetType.MORE_TOOLS -> MoreToolsSheet(
                    decoderMode = decoderMode,
                    aspectLabel = if (zoomLevel > 1.03f) "${(zoomLevel * 100f).roundToInt()}%" else aspectMode.label,
                    zoomActive = aspectMode != AspectMode.FIT || zoomLevel > 1.03f,
                    isMirrored = isMirrored,
                    abActive = abPointA != null,
                    hasBookmarks = item.bookmarks.isNotEmpty(),
                    pictureModified = pictureSettings.profile != VideoColorProfile.STANDARD,
                    sleepActive = sleepTimerEndMs > 0L,
                    backgroundPlayEnabled = backgroundPlayEnabled,
                    onLock = {
                        lockMode = LockMode.STANDARD
                        activeSheet = PlayerSheetType.NONE
                    },
                    onPip = {
                        activeSheet = PlayerSheetType.NONE
                        onRequestPip()
                    },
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

@Composable
private fun VideoHudPill(
    text: String,
    icon: ImageVector?,
    iconTint: Color,
    backgroundColor: Color,
    borderColor: Color,
    textColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    maxTextWidth: androidx.compose.ui.unit.Dp = 200.dp
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(backgroundColor)
                .border(1.dp, borderColor, RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                color = textColor,
                fontFamily = ManropeFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = maxTextWidth)
            )
        }
    }
}

@Composable
private fun VideoFitAndZoomSheet(
    aspectMode: AspectMode,
    zoomLevel: Float,
    fitToScreenScale: Float,
    onSelectAspect: (AspectMode) -> Unit,
    onZoomToFitScreen: () -> Unit,
    onSetZoom: (Float) -> Unit,
    onResetAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Video Fit & Zoom", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
            OutlinedButton(
                onClick = onResetAll,
                modifier = Modifier.testTag("fit_sheet_reset_btn")
            ) {
                Text("Reset")
            }
        }

        Button(
            onClick = onZoomToFitScreen,
            colors = ButtonDefaults.buttonColors(
                containerColor = MxAmber,
                contentColor = MxSlateDark
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fit_sheet_zoom_to_fit_btn")
        ) {
            Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Zoom to Fit Screen (${(fitToScreenScale * 100f).roundToInt()}%)",
                fontWeight = FontWeight.Bold
            )
        }

        Text("Screen Aspect Mode", style = MaterialTheme.typography.labelLarge, color = MxTextSecondary)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val modeDescs = listOf(
                AspectMode.FIT to "Original",
                AspectMode.CROP to "Fill · Crop",
                AspectMode.FILL to "Stretch",
                AspectMode.RATIO_16_9 to "Wide",
                AspectMode.RATIO_4_3 to "Classic"
            )
            modeDescs.forEach { (mode, desc) ->
                val selected = aspectMode == mode && zoomLevel <= 1.03f
                Surface(
                    onClick = { onSelectAspect(mode) },
                    color = if (selected) MxAmber.copy(alpha = 0.2f) else MxSurface2,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (selected) MxAmber else VideoHudBorder),
                    modifier = Modifier.testTag("fit_mode_${mode.name.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = mode.label,
                            color = if (selected) MxAmberLight else MxTextPrimary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = desc,
                            color = MxTextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Manual Zoom", style = MaterialTheme.typography.labelLarge, color = MxTextSecondary)
            Text(
                text = "${(zoomLevel * 100f).roundToInt()}%",
                color = MxAmberLight,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(
            value = zoomLevel.coerceIn(1.0f, 4.0f),
            onValueChange = onSetZoom,
            valueRange = 1.0f..4.0f,
            modifier = Modifier.testTag("fit_sheet_zoom_slider")
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(1.0f to "100%", 1.15f to "115%", 1.33f to "133%", 1.5f to "150%", 2.0f to "200%").forEach { (valScale, label) ->
                FilterChip(
                    selected = kotlin.math.abs(zoomLevel - valScale) < 0.04f,
                    onClick = { onSetZoom(valScale) },
                    label = { Text(label) }
                )
            }
        }
        Text(
            text = "Tip: Pinch with two fingers directly on the video to zoom & pan freely.",
            color = MxTextMuted,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun MoreToolsSheet(
    decoderMode: DecoderMode,
    aspectLabel: String,
    zoomActive: Boolean,
    isMirrored: Boolean,
    abActive: Boolean,
    hasBookmarks: Boolean,
    pictureModified: Boolean,
    sleepActive: Boolean,
    backgroundPlayEnabled: Boolean,
    onLock: () -> Unit,
    onPip: () -> Unit,
    onOpenFitZoom: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleAbLoop: () -> Unit,
    onCycleDecoder: () -> Unit,
    onOpenPicture: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onToggleBackgroundPlay: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Player Controls & Tools", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Lock Screen", Icons.Default.Lock, false, onLock, Modifier.weight(1f).testTag("player_lock_btn"))
            MoreToolTile("PiP Window", Icons.Default.PictureInPictureAlt, false, onPip, Modifier.weight(1f).testTag("player_pip_btn"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Fit & Zoom ($aspectLabel)", Icons.Default.FitScreen, zoomActive, onOpenFitZoom, Modifier.weight(1f).testTag("player_fit_zoom_tile"))
            MoreToolTile("Mirror Flip", Icons.Default.Flip, isMirrored, onToggleMirror, Modifier.weight(1f).testTag("player_mirror_btn"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("A-B Loop", Icons.Default.Repeat, abActive, onToggleAbLoop, Modifier.weight(1f).testTag("player_ab_loop_btn"))
            MoreToolTile("Decoder: ${decoderMode.label}", Icons.Default.Speed, true, onCycleDecoder, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Color & Picture", Icons.Default.Palette, pictureModified, onOpenPicture, Modifier.weight(1f).testTag("player_picture_btn"))
            MoreToolTile("Bookmarks", Icons.Default.Bookmark, hasBookmarks, onOpenBookmarks, Modifier.weight(1f).testTag("player_bookmarks_btn"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Up Next Queue", Icons.AutoMirrored.Filled.QueueMusic, false, onOpenQueue, Modifier.weight(1f).testTag("player_queue_btn"))
            MoreToolTile("Sleep Timer", Icons.Default.Bedtime, sleepActive, onOpenSleepTimer, Modifier.weight(1f).testTag("player_sleep_btn"))
        }
        MoreToolTile(
            label = if (backgroundPlayEnabled) "Background Audio: ON" else "Background Audio: OFF",
            icon = Icons.Default.Headphones,
            active = backgroundPlayEnabled,
            onClick = onToggleBackgroundPlay,
            modifier = Modifier.fillMaxWidth().testTag("player_bg_play_btn")
        )
    }
}

@Composable
private fun MoreToolTile(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (active) MxAmber.copy(alpha = 0.16f) else MxSurface2,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (active) MxAmber.copy(alpha = 0.55f) else VideoHudBorder),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = if (active) MxAmber else MxTextPrimary, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                color = if (active) MxAmberLight else MxTextPrimary,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VolumeControlSheet(
    volumePercent: Int,
    isMuted: Boolean,
    allowBoost: Boolean,
    onChangeVolume: (Int) -> Unit,
    onToggleMute: () -> Unit
) {
    val maxVol = if (allowBoost) 200f else 100f
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Audio Volume (${if (isMuted) 0 else volumePercent}%)", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
            OutlinedButton(onClick = onToggleMute) {
                Icon(
                    imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isMuted) "Unmute" else "Mute")
            }
        }
        Slider(
            value = (if (isMuted) 0f else volumePercent.toFloat()).coerceIn(0f, maxVol),
            onValueChange = { onChangeVolume(it.roundToInt()) },
            valueRange = 0f..maxVol
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(25, 50, 100).forEach { level ->
                OutlinedButton(onClick = { onChangeVolume(level) }) {
                    Text("$level%")
                }
            }
            if (allowBoost) {
                OutlinedButton(onClick = { onChangeVolume(150) }) {
                    Text("150% Boost")
                }
            }
        }
    }
}

@Composable
private fun AddToPlaylistSheet(
    playlists: List<MediaPlaylist>,
    itemId: String,
    onAddToPlaylist: (String) -> Unit,
    onCreatePlaylist: (String) -> Unit
) {
    var newName by remember { mutableStateOf("") }
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Add to Playlist", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                placeholder = { Text("Create new playlist") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val clean = newName.trim()
                    if (clean.isNotEmpty()) {
                        onCreatePlaylist(clean)
                        newName = ""
                    }
                }
            ) {
                Text("Create")
            }
        }
        if (playlists.isEmpty()) {
            Text("No playlists yet. Enter a name above to create one.", color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
        } else {
            playlists.forEach { pl ->
                val alreadyIn = itemId in pl.itemIds
                Surface(
                    onClick = { onAddToPlaylist(pl.id) },
                    color = if (alreadyIn) MxEmerald.copy(alpha = 0.16f) else MxSurface2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(pl.name, color = MxTextPrimary, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (alreadyIn) "Added · ${pl.itemIds.size}" else "${pl.itemIds.size} tracks",
                            color = if (alreadyIn) MxEmerald else MxTextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }
    }
}

private fun resolveShortAudioCode(
    embedded: List<EmbeddedAudioTrackInfo>,
    logical: List<String>,
    candidateAudio: String?
): String {
    val active = embedded.firstOrNull { it.selected }?.label
        ?: logical.firstOrNull()
        ?: candidateAudio
        ?: "Tamil"
    val lower = active.lowercase()
    return when {
        "tamil" in lower || lower.startsWith("ta") -> "TA"
        "telugu" in lower || lower.startsWith("te") -> "TE"
        "malayalam" in lower || lower.startsWith("ml") -> "ML"
        "kannada" in lower || lower.startsWith("kn") -> "KN"
        "hindi" in lower || lower.startsWith("hi") -> "HI"
        "english" in lower || lower.startsWith("en") -> "EN"
        "japanese" in lower || lower.startsWith("ja") -> "JA"
        else -> active.trim().take(2).uppercase().ifBlank { "AU" }
    }
}

private fun formatSpeedLabel(speed: Float): String {
    val rounded = ((speed * 100f).roundToInt()) / 100f
    return if (rounded == rounded.toInt().toFloat()) {
        "${rounded.toInt()}x"
    } else {
        "${rounded.toString().trimEnd('0').trimEnd('.')}x"
    }
}

@Composable
private fun SubtitlesSheet(
    tracks: List<SubtitleTrack>,
    selectedIdx: Int,
    offsetMs: Long,
    fontSizeSp: Float,
    onSelectIdx: (Int) -> Unit,
    onChangeOffset: (Long) -> Unit,
    onChangeFontSize: (Float) -> Unit,
    onPickSubtitleFile: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Subtitles & Sync", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            FilterChip(
                selected = selectedIdx < 0,
                onClick = { onSelectIdx(-1) },
                label = { Text("Off") }
            )
            tracks.forEachIndexed { idx, track ->
                FilterChip(
                    selected = selectedIdx == idx,
                    onClick = { onSelectIdx(idx) },
                    label = { Text(track.label) }
                )
            }
        }
        Button(onClick = onPickSubtitleFile, modifier = Modifier.fillMaxWidth().testTag("import_sub_btn")) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Import .SRT / .VTT / .ASS")
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Sync Offset: ${offsetMs / 1000f}s", color = MxTextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onChangeOffset(offsetMs - 500L) }) { Text("-0.5s") }
                OutlinedButton(onClick = { onChangeOffset(0L) }) { Text("Reset") }
                OutlinedButton(onClick = { onChangeOffset(offsetMs + 500L) }) { Text("+0.5s") }
            }
        }
        Text("Text Size: ${fontSizeSp.roundToInt()}sp", color = MxTextSecondary)
        Slider(value = fontSizeSp, onValueChange = onChangeFontSize, valueRange = 13f..28f)
    }
}

@Composable
private fun AudioAndSourcesSheet(
    embeddedTracks: List<EmbeddedAudioTrackInfo>,
    logicalTracks: List<String>,
    candidateStreams: List<MovieStreamOption>,
    activeCandidateIdx: Int,
    onSelectEmbeddedTrack: (Int, Int) -> Unit,
    onSelectStream: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Audio Tracks", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        if (embeddedTracks.isNotEmpty()) {
            embeddedTracks.forEach { t ->
                Surface(
                    onClick = { onSelectEmbeddedTrack(t.groupIndex, t.trackIndex) },
                    color = if (t.selected) MxAmber.copy(alpha = 0.16f) else MxSurface2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        t.label,
                        color = if (t.selected) MxAmberLight else MxTextPrimary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            logicalTracks.forEach { label ->
                Surface(color = MxSurface2, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(label, color = MxTextPrimary, modifier = Modifier.padding(14.dp))
                }
            }
        }

        if (candidateStreams.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Movie Stream Sources", style = MaterialTheme.typography.titleMedium, color = MxCyan)
            candidateStreams.forEachIndexed { idx, s ->
                val active = idx == activeCandidateIdx
                Surface(
                    onClick = { onSelectStream(idx) },
                    color = if (active) MxCyan.copy(alpha = 0.16f) else MxSurface2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(s.title, style = MaterialTheme.typography.titleSmall, color = if (active) MxCyan else MxTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${s.providerName} · ${s.qualityLabel} · ${s.audioLabel}", style = MaterialTheme.typography.labelSmall, color = MxTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarksSheet(
    item: MediaItem,
    currentPosSec: Double,
    onAdd: (String) -> Unit,
    onJump: (Double) -> Unit,
    onDelete: (String) -> Unit
) {
    var note by remember { mutableStateOf("") }
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Scene Bookmarks", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                placeholder = { Text("Bookmark at ${SubtitleParser.formatDuration(currentPosSec.roundToInt())}") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                onAdd(note.ifBlank { "Scene ${item.bookmarks.size + 1}" })
                note = ""
            }) {
                Text("Add")
            }
        }
        item.bookmarks.forEach { bm ->
            Surface(
                onClick = { onJump(bm.timeSec) },
                color = MxSurface2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(SubtitleParser.formatDuration(bm.timeSec.roundToInt()), color = MxAmber, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(12.dp))
                    Text(bm.label, color = MxTextPrimary, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onDelete(bm.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Bookmark", tint = MxTextMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSheet(
    queueItems: List<MediaItem>,
    currentId: String,
    onSelectItem: (MediaItem) -> Unit,
    onRemove: (String) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Up Next Queue (${queueItems.size})", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(queueItems, key = { it.id }) { qItem ->
                val active = qItem.id == currentId
                Surface(
                    onClick = { onSelectItem(qItem) },
                    color = if (active) MxAmber.copy(alpha = 0.16f) else MxSurface2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(qItem.title, color = if (active) MxAmberLight else MxTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${qItem.folder} · ${SubtitleParser.formatDuration(qItem.durationSec)}", style = MaterialTheme.typography.labelSmall, color = MxTextSecondary)
                        }
                        if (!active) {
                            IconButton(onClick = { onRemove(qItem.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove from queue", tint = MxTextMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PictureSettingsSheet(
    settings: VideoPictureSettings,
    onUpdate: (VideoPictureSettings) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Color Grading & Picture", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VideoColorProfile.entries.forEach { profile ->
                FilterChip(
                    selected = settings.profile == profile,
                    onClick = { onUpdate(settings.copy(profile = profile)) },
                    label = { Text(profile.label) }
                )
            }
        }
        Text("Software Brightness (${(settings.brightness * 100).roundToInt()}%)", color = MxTextSecondary)
        Slider(
            value = settings.brightness,
            onValueChange = { onUpdate(settings.copy(brightness = it)) },
            valueRange = 0.4f..1.3f
        )
    }
}

@Composable
private fun SleepTimerSheet(
    activeEndMs: Long,
    onSetMinutes: (Int) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Sleep Timer", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        if (activeEndMs > 0L) {
            val minsLeft = ((activeEndMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
            Text("Playback will pause automatically in ~$minsLeft min.", color = MxViolet)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf(0 to "Off", 15 to "15m", 30 to "30m", 45 to "45m", 60 to "60m", 90 to "90m").forEach { (m, label) ->
                Button(
                    onClick = { onSetMinutes(m) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (m == 0) MxSurface2 else MxAmber.copy(alpha = 0.2f),
                        contentColor = if (m == 0) MxTextSecondary else MxAmberLight
                    )
                ) {
                    Text(label)
                }
            }
        }
    }
}

private fun buildColorMatrixFilter(settings: VideoPictureSettings): ColorFilter? {
    val cm = ColorMatrix()
    when (settings.profile) {
        VideoColorProfile.NOIR -> cm.setToSaturation(0f)
        VideoColorProfile.VIVID -> cm.setToSaturation(1.35f)
        VideoColorProfile.CINEMA -> cm.setToSaturation(1.08f)
        VideoColorProfile.NIGHT -> cm.setToSaturation(0.85f)
        VideoColorProfile.STANDARD -> if (settings.brightness == 1.0f) return null
    }
    return ColorFilter.colorMatrix(cm)
}

@Composable
private fun VerticalGestureHudMeter(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    progress: Float,
    percentLabel: String,
    accentColor: Color
) {
    Surface(
        color = MxCanvas.copy(alpha = 0.85f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(124.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(progress.coerceIn(0.02f, 1f))
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Text(percentLabel, color = Color.White, style = MaterialTheme.typography.labelSmall)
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
