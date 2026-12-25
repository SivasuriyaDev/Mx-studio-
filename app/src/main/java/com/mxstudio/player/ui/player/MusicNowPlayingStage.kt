package com.mxstudio.player.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mxstudio.player.data.DemoMedia
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.player.PlayerPlaybackSnapshot
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.OutfitFontFamily
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val MusicBgTop = Color(0xFF171D15)
private val MusicBgMid = Color(0xFF10150F)
private val MusicBgBottom = Color(0xFF070907)
private val MusicSubtext = Color(0xFFA2A8A2)
private val MusicMuted = Color(0xFF7B827B)
private val MusicActiveDot = Color(0xFF22C55E)

@Composable
internal fun MusicNowPlayingStage(
    item: MediaItem,
    snapshot: PlayerPlaybackSnapshot,
    queueCount: Int,
    isDspActive: Boolean,
    isDolbyAtmosActive: Boolean,
    isMuted: Boolean,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSkipPrev: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenAddToPlaylist: () -> Unit,
    onOpenVolume: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenAudioStudio: () -> Unit,
    onOpenSleepTimer: () -> Unit
) {
    val context = LocalContext.current
    var overflowExpanded by remember { mutableStateOf(false) }

    val cachedArtFile = remember(item.id) {
        File(context.cacheDir, "covers/art_${item.id.hashCode()}.jpg").takeIf { it.exists() && it.length() > 0L }
    }

    val totalMs = snapshot.durationMs.takeIf { it > 0L } ?: (item.durationSec * 1000L).coerceAtLeast(1000L)
    val progressRatio = (snapshot.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(MusicBgTop, MusicBgMid, Color(0xFF0B0E0A), MusicBgBottom)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Utility Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("music_stage_back_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Minimize player",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            IconButton(
                onClick = onOpenVolume,
                modifier = Modifier.testTag("music_stage_volume_btn")
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = "Audio volume",
                    tint = Color.White,
                    modifier = Modifier.size(23.dp)
                )
            }

            IconButton(
                onClick = onOpenAudioStudio,
                modifier = Modifier.testTag("music_stage_dsp_btn")
            ) {
                Box(modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Equalizer,
                        contentDescription = "Equalizer and DSP Studio",
                        tint = Color.White,
                        modifier = Modifier
                            .size(24.dp)
                            .align(Alignment.Center)
                    )
                    if (isDspActive) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(MusicActiveDot)
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { overflowExpanded = true },
                    modifier = Modifier.testTag("music_stage_more_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More music options",
                        tint = Color.White,
                        modifier = Modifier.size(23.dp)
                    )
                }
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { overflowExpanded = false },
                    containerColor = Color(0xFF171B16)
                ) {
                    DropdownMenuItem(
                        text = { Text("DSP & Equalizer", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Equalizer, contentDescription = null, tint = MusicActiveDot) },
                        onClick = {
                            overflowExpanded = false
                            onOpenAudioStudio()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Sleep Timer", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Bedtime, contentDescription = null, tint = Color.White) },
                        onClick = {
                            overflowExpanded = false
                            onOpenSleepTimer()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Up Next Queue ($queueCount)", color = Color.White) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = Color.White) },
                        onClick = {
                            overflowExpanded = false
                            onOpenQueue()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist", color = Color.White) },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = Color.White) },
                        onClick = {
                            overflowExpanded = false
                            onOpenAddToPlaylist()
                        }
                    )
                }
            }
        }

        Spacer(Modifier.weight(0.35f))

        // Large Rounded Square Album Artwork
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF232B21), Color(0xFF151A14))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center
            ) {
                val resId = DemoMedia.drawableForName(item.drawableResName)
                when {
                    resId != null -> {
                        Image(
                            painter = painterResource(resId),
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    !item.thumbnailUrl.isNullOrBlank() -> {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    cachedArtFile != null -> {
                        AsyncImage(
                            model = cachedArtFile,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = item.title,
                            tint = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(84.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // Centered Track Title, Artists, and Dolby / Format Tag
        Text(
            text = item.title,
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 23.sp,
            lineHeight = 29.sp,
            color = Color(0xFFF6F8F6),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        )

        Spacer(Modifier.height(6.dp))

        val artistSubtitle = remember(item.artist, item.album, item.folder) {
            listOfNotNull(
                item.artist?.takeIf { it.isNotBlank() },
                item.album?.takeIf { it.isNotBlank() }
            ).ifEmpty { listOf(item.folder) }.joinToString("; ")
        }
        Text(
            text = artistSubtitle,
            fontFamily = ManropeFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            color = MusicSubtext,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(8.dp))

        val formatBadge = remember(isDolbyAtmosActive, item.codec) {
            when {
                isDolbyAtmosActive -> "Dolby Atmos"
                item.codec.isNotBlank() -> item.codec
                else -> "Studio Audio"
            }
        }
        Text(
            text = formatBadge,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            letterSpacing = 0.7.sp,
            color = MusicMuted,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(18.dp))

        // Centered Horizontal Pill Waveform Visualizer
        MusicPillWaveform(
            progress = progressRatio,
            isPlaying = snapshot.isPlaying,
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .height(34.dp)
        )

        Spacer(Modifier.weight(0.45f))

        // Quick Action Row: Queue Count, Heart Favorite, Add to Playlist (+)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = false),
                        onClick = onOpenQueue
                    )
                    .testTag("music_stage_queue_pill"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "Up Next Queue",
                        tint = Color(0xFFDADEDA),
                        modifier = Modifier.size(21.dp)
                    )
                    Text(
                        text = queueCount.toString(),
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        color = Color(0xFFDADEDA)
                    )
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.testTag("music_stage_favorite_btn")
            ) {
                Icon(
                    imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = if (item.isFavorite) "Remove from favorites" else "Add to favorites",
                    tint = if (item.isFavorite) MxRose else Color(0xFFE7EAE7),
                    modifier = Modifier.size(24.dp)
                )
            }

            IconButton(
                onClick = onOpenAddToPlaylist,
                modifier = Modifier.testTag("music_stage_add_playlist_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Add to playlist",
                    tint = Color(0xFFE7EAE7),
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Minimal White Scrubber
        SleekMediaSeekBar(
            positionMs = snapshot.positionMs,
            durationMs = totalMs,
            onSeekToMs = onSeekToMs,
            activeTrackColor = Color.White,
            inactiveTrackColor = Color(0xFF3E433E),
            thumbColor = Color.White,
            thumbBorderColor = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("music_stage_slider")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatMusicTime((snapshot.positionMs / 1000L).toInt()),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.sp,
                color = MusicSubtext
            )
            Text(
                text = formatMusicTime((totalMs / 1000L).toInt()),
                fontFamily = JetBrainsMonoFamily,
                fontSize = 12.sp,
                color = MusicSubtext
            )
        }

        Spacer(Modifier.height(14.dp))

        // Bottom 5-Icon Transport Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleShuffle,
                modifier = Modifier.testTag("music_stage_shuffle")
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (shuffleEnabled) MxEmerald else MusicMuted,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = onSkipPrev,
                modifier = Modifier.testTag("music_stage_prev")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .size(64.dp)
                    .testTag("music_stage_play_pause")
            ) {
                Icon(
                    imageVector = if (snapshot.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(44.dp)
                )
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier.testTag("music_stage_next")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next track",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier.testTag("music_stage_repeat")
            ) {
                Icon(
                    imageVector = if (repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = "Repeat mode",
                    tint = if (repeatMode != RepeatMode.OFF) MxEmerald else MusicMuted,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun MusicPillWaveform(
    progress: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val barWeights = remember {
        floatArrayOf(
            0.22f, 0.34f, 0.28f, 0.44f, 0.36f, 0.52f, 0.42f, 0.46f, 0.58f, 0.50f,
            0.66f, 0.78f, 0.88f, 0.96f, 0.72f, 0.86f, 0.78f, 0.60f, 0.48f, 0.42f,
            0.36f, 0.44f, 0.32f, 0.30f, 0.26f, 0.24f, 0.20f
        )
    }

    val pulsePhase = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "music_wave")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = AnimRepeatMode.Restart
            ),
            label = "wave_phase"
        )
        phase
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val count = barWeights.size
        val slotWidth = size.width / count
        val barWidth = (slotWidth * 0.46f).coerceIn(3.dp.toPx(), 4.5.dp.toPx())
        val maxHeight = size.height
        val minHeight = 4.dp.toPx()

        for (i in 0 until count) {
            val base = barWeights[i]
            val mod = if (isPlaying) {
                1f + 0.14f * sin(pulsePhase + i * 0.55f)
            } else {
                1f
            }
            val barH = (maxHeight * base * mod).coerceIn(minHeight, maxHeight)
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val top = (size.height - barH) / 2f
            val ratio = (i + 0.5f) / count
            val barColor = if (ratio <= progress + 0.02f) {
                Color(0xFFE4E7E4)
            } else {
                Color(0xFF5E635E)
            }

            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
internal fun SleekMediaSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeekToMs: (Long) -> Unit,
    activeTrackColor: Color,
    inactiveTrackColor: Color,
    thumbColor: Color,
    thumbBorderColor: Color,
    modifier: Modifier = Modifier,
    bufferedPositionMs: Long = 0L,
    bufferedTrackColor: Color = Color.White.copy(alpha = 0.34f),
    markerFractions: List<Float> = emptyList(),
    abLoopFractions: Pair<Float, Float?>? = null,
    onScrubStateChanged: ((isScrubbing: Boolean, previewMs: Long) -> Unit)? = null
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    var widthPx by remember { mutableIntStateOf(1) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val currentFraction = if (isDragging) {
        dragFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val bufferedFraction = (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .height(48.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(safeDuration) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx.toFloat()).coerceIn(0f, 1f)
                    val target = (frac * safeDuration).toLong()
                    onSeekToMs(target)
                    onScrubStateChanged?.invoke(false, target)
                }
            }
            .pointerInput(safeDuration) {
                detectHorizontalDragGestures(
                    onDragStart = { start ->
                        isDragging = true
                        dragFraction = (start.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        val target = (dragFraction * safeDuration).toLong()
                        onScrubStateChanged?.invoke(true, target)
                    },
                    onDragEnd = {
                        val target = (dragFraction * safeDuration).toLong()
                        onSeekToMs(target)
                        isDragging = false
                        onScrubStateChanged?.invoke(false, target)
                    },
                    onDragCancel = {
                        isDragging = false
                        onScrubStateChanged?.invoke(false, positionMs)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / widthPx.toFloat()).coerceIn(0f, 1f)
                        val target = (dragFraction * safeDuration).toLong()
                        onSeekToMs(target)
                        onScrubStateChanged?.invoke(true, target)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
        ) {
            val trackHeight = if (isDragging) 4.5.dp.toPx() else 3.dp.toPx()
            val thumbRadius = if (isDragging) 8.5.dp.toPx() else 7.dp.toPx()
            val usableWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
            val cy = size.height / 2f
            val cx = thumbRadius + usableWidth * currentFraction
            val bx = thumbRadius + usableWidth * bufferedFraction

            // Inactive background track
            drawRoundRect(
                color = inactiveTrackColor,
                topLeft = Offset(thumbRadius, cy - trackHeight / 2f),
                size = Size(usableWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            )

            // Buffered progress track
            if (bx > thumbRadius) {
                drawRoundRect(
                    color = bufferedTrackColor,
                    topLeft = Offset(thumbRadius, cy - trackHeight / 2f),
                    size = Size((bx - thumbRadius).coerceAtLeast(0f), trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // A-B loop highlight span
            if (abLoopFractions != null) {
                val ax = thumbRadius + usableWidth * abLoopFractions.first.coerceIn(0f, 1f)
                val bFrac = abLoopFractions.second?.coerceIn(0f, 1f)
                if (bFrac != null && bFrac > abLoopFractions.first) {
                    val abx = thumbRadius + usableWidth * bFrac
                    drawRoundRect(
                        color = MxCyan.copy(alpha = 0.72f),
                        topLeft = Offset(ax, cy - trackHeight / 2f),
                        size = Size((abx - ax).coerceAtLeast(2f), trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    )
                    drawCircle(color = MxCyan, radius = 4.dp.toPx(), center = Offset(abx, cy))
                }
                drawCircle(color = MxCyan, radius = 4.dp.toPx(), center = Offset(ax, cy))
            }

            // Active progress track
            if (cx > thumbRadius) {
                drawRoundRect(
                    color = activeTrackColor,
                    topLeft = Offset(thumbRadius, cy - trackHeight / 2f),
                    size = Size((cx - thumbRadius).coerceAtLeast(0f), trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                )
            }

            // Scene Bookmark tick markers
            markerFractions.forEach { frac ->
                val mx = thumbRadius + usableWidth * frac.coerceIn(0f, 1f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = 2.6.dp.toPx(),
                    center = Offset(mx, cy)
                )
            }

            // Active drag halo
            if (isDragging) {
                drawCircle(
                    color = thumbColor.copy(alpha = 0.28f),
                    radius = 14.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }

            // Thumb fill + crisp ring
            drawCircle(
                color = thumbColor,
                radius = thumbRadius,
                center = Offset(cx, cy)
            )
            if (thumbBorderColor != thumbColor) {
                drawCircle(
                    color = thumbBorderColor,
                    radius = thumbRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}

private fun formatMusicTime(seconds: Int): String {
    val safe = maxOf(0, seconds)
    val hrs = safe / 3600
    val mins = (safe % 3600) / 60
    val secs = safe % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
    }
}
