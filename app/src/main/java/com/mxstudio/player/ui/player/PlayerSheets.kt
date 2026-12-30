package com.mxstudio.player.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.AspectMode
import com.mxstudio.player.model.DecoderMode
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaPlaylist
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.SubtitleTrack
import com.mxstudio.player.model.VideoColorProfile
import com.mxstudio.player.model.VideoEnhancePreset
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.player.EmbeddedAudioTrackInfo
import com.mxstudio.player.player.PlayerPlaybackSnapshot
import com.mxstudio.player.player.VideoEnhanceMath
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxSlateDark
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.MxViolet
import kotlin.math.roundToInt

internal enum class PlayerSheetType {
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
    SPEED,
    STREAM_INFO,
    MORE_TOOLS
}

@Composable
internal fun PlaybackSpeedSheet(
    currentSpeed: Float,
    onSetSpeed: (Float) -> Unit
) {
    val safeSpeed = currentSpeed.coerceIn(0.25f, 3.0f)
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Playback Speed", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
            Text(
                text = formatSpeedLabel(safeSpeed),
                color = MxAmberLight,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold
            )
        }

        Slider(
            value = safeSpeed,
            onValueChange = onSetSpeed,
            valueRange = 0.25f..3.0f,
            modifier = Modifier.testTag("speed_sheet_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onSetSpeed((safeSpeed - 0.05f).coerceIn(0.25f, 3.0f)) },
                modifier = Modifier.weight(1f)
            ) {
                Text("-0.05x")
            }
            Button(
                onClick = { onSetSpeed(1.0f) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MxAmber.copy(alpha = 0.2f),
                    contentColor = MxAmberLight
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text("1.0x Normal")
            }
            OutlinedButton(
                onClick = { onSetSpeed((safeSpeed + 0.05f).coerceIn(0.25f, 3.0f)) },
                modifier = Modifier.weight(1f)
            ) {
                Text("+0.05x")
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f).forEach { preset ->
                FilterChip(
                    selected = kotlin.math.abs(safeSpeed - preset) < 0.03f,
                    onClick = { onSetSpeed(preset) },
                    label = { Text(formatSpeedLabel(preset)) }
                )
            }
        }
    }
}

@Composable
internal fun StreamInfoSheet(
    item: MediaItem,
    snapshot: PlayerPlaybackSnapshot,
    decoderMode: DecoderMode,
    activeCandidate: MovieStreamOption?
) {
    val resText = when {
        snapshot.videoWidth > 0 && snapshot.videoHeight > 0 -> "${snapshot.videoWidth} x ${snapshot.videoHeight}"
        item.resolution.isNotBlank() -> item.resolution
        else -> "Auto"
    }
    val videoCodec = snapshot.videoCodecLabel.ifBlank { item.codec.ifBlank { "Adaptive" } }
    val audioCodec = snapshot.audioCodecLabel.ifBlank {
        snapshot.embeddedAudioTracks.firstOrNull { it.selected }?.label ?: "AAC / Auto"
    }
    val sourceOrigin = activeCandidate?.providerName
        ?: if (item.sourceUrl?.startsWith("http://127.0.0.1:") == true) "P2P Torrent Loopback" else item.folder

    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Stream & Media Diagnostics", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)
        StreamInfoRow("Title", item.title)
        StreamInfoRow("File / Label", activeCandidate?.filename ?: item.filename)
        StreamInfoRow("Resolution", resText)
        StreamInfoRow("Video Codec", videoCodec)
        StreamInfoRow("Audio Stream", audioCodec)
        StreamInfoRow("Decoder Engine", decoderMode.label)
        StreamInfoRow("Buffer Health", "${snapshot.bufferedPercentage}%")
        StreamInfoRow("Source", sourceOrigin)
    }
}

@Composable
private fun StreamInfoRow(label: String, value: String) {
    Surface(
        color = MxSurface2,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = MxTextSecondary, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                color = MxTextPrimary,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun VideoFitAndZoomSheet(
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
internal fun MoreToolsSheet(
    decoderMode: DecoderMode,
    speedLabel: String,
    aspectLabel: String,
    zoomActive: Boolean,
    isMirrored: Boolean,
    abActive: Boolean,
    hasBookmarks: Boolean,
    pictureModified: Boolean,
    sleepActive: Boolean,
    isAudio: Boolean,
    backgroundPlayEnabled: Boolean,
    onLock: () -> Unit,
    onPip: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenFitZoom: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleAbLoop: () -> Unit,
    onCycleDecoder: () -> Unit,
    onOpenPicture: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenStreamInfo: () -> Unit,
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
            MoreToolTile("Speed: $speedLabel", Icons.Default.Speed, speedLabel != "1x", onOpenSpeed, Modifier.weight(1f).testTag("player_speed_tile"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("HD Enhance & Color", Icons.Default.AutoAwesome, pictureModified, onOpenPicture, Modifier.weight(1f).testTag("player_picture_btn"))
            MoreToolTile("Bookmarks", Icons.Default.Bookmark, hasBookmarks, onOpenBookmarks, Modifier.weight(1f).testTag("player_bookmarks_btn"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Up Next Queue", Icons.AutoMirrored.Filled.QueueMusic, false, onOpenQueue, Modifier.weight(1f).testTag("player_queue_btn"))
            MoreToolTile("Sleep Timer", Icons.Default.Bedtime, sleepActive, onOpenSleepTimer, Modifier.weight(1f).testTag("player_sleep_btn"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MoreToolTile("Decoder: ${decoderMode.label}", Icons.Default.Speed, true, onCycleDecoder, Modifier.weight(1f))
            MoreToolTile("Stream Info", Icons.Default.Info, false, onOpenStreamInfo, Modifier.weight(1f).testTag("player_stream_info_btn"))
        }
        if (isAudio) {
            MoreToolTile(
                label = if (backgroundPlayEnabled) "Background Audio: ON" else "Background Audio: OFF",
                icon = Icons.Default.Headphones,
                active = backgroundPlayEnabled,
                onClick = onToggleBackgroundPlay,
                modifier = Modifier.fillMaxWidth().testTag("player_bg_play_btn")
            )
        } else {
            MoreToolTile(
                label = "Background Video: OFF (stops on exit)",
                icon = Icons.Default.Headphones,
                active = false,
                onClick = {},
                modifier = Modifier.fillMaxWidth().testTag("player_bg_video_disabled_info")
            )
        }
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
internal fun VolumeControlSheet(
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
internal fun AddToPlaylistSheet(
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

internal fun resolveShortAudioCode(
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

internal fun formatSpeedLabel(speed: Float): String {
    val rounded = ((speed * 100f).roundToInt()) / 100f
    return if (rounded == rounded.toInt().toFloat()) {
        "${rounded.toInt()}x"
    } else {
        "${rounded.toString().trimEnd('0').trimEnd('.')}x"
    }
}

@Composable
internal fun SubtitlesSheet(
    tracks: List<SubtitleTrack>,
    selectedIdx: Int,
    subtitlesEnabled: Boolean,
    offsetMs: Long,
    fontSizeSp: Float,
    onToggleSubtitles: (Boolean) -> Unit,
    onSelectIdx: (Int) -> Unit,
    onChangeOffset: (Long) -> Unit,
    onChangeFontSize: (Float) -> Unit,
    onPickSubtitleFile: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Subtitles & Sync", style = MaterialTheme.typography.titleMedium, color = MxTextPrimary)

        Surface(
            color = if (subtitlesEnabled) MxAmber.copy(alpha = 0.14f) else MxSurface2,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (subtitlesEnabled) MxAmber.copy(alpha = 0.55f) else MxBorderStrong),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ClosedCaption,
                    contentDescription = null,
                    tint = if (subtitlesEnabled) MxAmber else MxTextMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (subtitlesEnabled) "Subtitles ON" else "Subtitles OFF",
                        color = MxTextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (subtitlesEnabled) {
                            "Showing embedded & imported subtitles"
                        } else {
                            "Hidden for all videos until turned on"
                        },
                        color = MxTextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Switch(
                    checked = subtitlesEnabled,
                    onCheckedChange = onToggleSubtitles,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MxCanvas,
                        checkedTrackColor = MxAmber
                    ),
                    modifier = Modifier.testTag("subtitles_toggle_switch")
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            FilterChip(
                selected = !subtitlesEnabled || selectedIdx < 0,
                onClick = { onSelectIdx(-1) },
                label = { Text("Off") },
                modifier = Modifier.testTag("subtitles_chip_off")
            )
            tracks.forEachIndexed { idx, track ->
                FilterChip(
                    selected = subtitlesEnabled && selectedIdx == idx,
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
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
internal fun AudioAndSourcesSheet(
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
internal fun BookmarksSheet(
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
internal fun QueueSheet(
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
internal fun PictureSettingsSheet(
    settings: VideoPictureSettings,
    snapshot: PlayerPlaybackSnapshot,
    autoEnhanceLowRes: Boolean,
    isZoomFitted: Boolean,
    onUpdate: (VideoPictureSettings) -> Unit,
    onToggleAutoEnhance: (Boolean) -> Unit,
    onToggleFillScreen: () -> Unit
) {
    val srcW = snapshot.videoWidth
    val srcH = snapshot.videoHeight
    val resolutionBadge = remember(srcW, srcH, settings.upscale1080p, snapshot.glVideoEnhanceActive) {
        if (srcW > 0 && srcH > 0) {
            val (outW, outH) = VideoEnhanceMath.computeOutputDimensions(srcW, srcH, settings.upscale1080p)
            if (settings.upscale1080p && outH > srcH) {
                "${srcW}x${srcH} -> ${outW}x${outH} EASU Super-Res"
            } else if (snapshot.glVideoEnhanceActive) {
                "${srcW}x${srcH} Luma-RCAS Remaster"
            } else {
                "${srcW}x${srcH} Native"
            }
        } else if (settings.upscale1080p) {
            "1080p GPU Upscale Armed"
        } else {
            "Native Source"
        }
    }

    Column(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "HD Video Remaster",
                    style = MaterialTheme.typography.titleMedium,
                    color = MxTextPrimary
                )
                Text(
                    text = resolutionBadge,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = if (settings.isEnhanced) MxCyan else MxTextSecondary
                )
            }
            OutlinedButton(
                onClick = { onUpdate(VideoPictureSettings()) },
                modifier = Modifier.testTag("hd_reset_btn")
            ) {
                Text("Reset")
            }
        }

        if (snapshot.glFallbackTriggered) {
            Surface(
                color = MxAmber.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Device GPU rejected real-time shader pipeline for this stream. Playback switched to safe native mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MxAmberLight,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Preset cards / chips
        Text(
            text = "Remaster Presets",
            style = MaterialTheme.typography.labelMedium,
            color = MxTextSecondary
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                VideoEnhancePreset.OFF,
                VideoEnhancePreset.OLD_MOVIE_HD,
                VideoEnhancePreset.CINEMA_REMASTER,
                VideoEnhancePreset.VIVID_RESTORE
            ).forEach { preset ->
                val selected = settings.enhancePreset == preset
                FilterChip(
                    selected = selected,
                    onClick = {
                        onUpdate(
                            VideoPictureSettings.fromPreset(
                                preset = preset,
                                currentProfile = settings.profile,
                                splitCompare = if (preset == VideoEnhancePreset.OFF) false else settings.splitCompare
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (preset == VideoEnhancePreset.OFF) Icons.Default.Palette else Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("hd_preset_${preset.name.lowercase()}")
                )
            }
        }
        Text(
            text = settings.enhancePreset.tagline,
            style = MaterialTheme.typography.labelSmall,
            color = MxTextMuted
        )

        // Quick action toggles
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = settings.upscale1080p,
                onClick = {
                    val nextUpscale = !settings.upscale1080p
                    onUpdate(
                        settings.copy(
                            upscale1080p = nextUpscale,
                            enhancePreset = if (settings.enhancePreset == VideoEnhancePreset.OFF && nextUpscale) {
                                VideoEnhancePreset.CUSTOM
                            } else {
                                settings.enhancePreset
                            }
                        )
                    )
                },
                leadingIcon = {
                    Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("1080p Upscale") },
                modifier = Modifier.testTag("hd_upscale_toggle")
            )
            FilterChip(
                selected = settings.splitCompare,
                onClick = {
                    val base = if (!settings.isEnhanced) {
                        VideoPictureSettings.fromPreset(VideoEnhancePreset.OLD_MOVIE_HD, settings.profile, splitCompare = true)
                    } else {
                        settings.copy(splitCompare = !settings.splitCompare)
                    }
                    onUpdate(base)
                },
                leadingIcon = {
                    Icon(Icons.Default.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text("Before / After") },
                modifier = Modifier.testTag("hd_split_compare_toggle")
            )
            FilterChip(
                selected = autoEnhanceLowRes,
                onClick = { onToggleAutoEnhance(!autoEnhanceLowRes) },
                label = { Text("Auto-HD (<600p)") },
                modifier = Modifier.testTag("hd_auto_lowres_toggle")
            )
            FilterChip(
                selected = isZoomFitted,
                onClick = onToggleFillScreen,
                leadingIcon = {
                    Icon(Icons.Default.FitScreen, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                label = { Text(if (isZoomFitted) "Bars Cropped" else "Fill Screen") },
                modifier = Modifier.testTag("hd_fill_screen_toggle")
            )
        }

        // Fine-tune Sliders (live GPU shader uniforms - zero rebuffer)
        EnhanceSliderRow(
            label = "Edge Clarity (Luma RCAS)",
            valueText = "${(settings.sharpness * 100).roundToInt()}%",
            value = settings.sharpness,
            range = 0f..1f,
            testTag = "hd_sharpness_slider",
            onValueChange = {
                onUpdate(settings.copy(sharpness = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "De-Block & Grain Clean",
            valueText = "${(settings.denoise * 100).roundToInt()}%",
            value = settings.denoise,
            range = 0f..1f,
            testTag = "hd_denoise_slider",
            onValueChange = {
                onUpdate(settings.copy(denoise = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "Shadow Dehaze",
            valueText = "${(settings.blackCrush * 100).roundToInt()}%",
            value = settings.blackCrush,
            range = 0f..1f,
            testTag = "hd_black_crush_slider",
            onValueChange = {
                onUpdate(settings.copy(blackCrush = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "Color Vibrance",
            valueText = "${(settings.vibrance * 100).roundToInt()}%",
            value = settings.vibrance,
            range = 0f..1f,
            testTag = "hd_vibrance_slider",
            onValueChange = {
                onUpdate(settings.copy(vibrance = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "Filmic Contrast",
            valueText = "${(settings.contrast * 100).roundToInt()}%",
            value = settings.contrast,
            range = 0.7f..1.45f,
            testTag = "hd_contrast_slider",
            onValueChange = {
                onUpdate(settings.copy(contrast = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "Saturation",
            valueText = "${(settings.saturation * 100).roundToInt()}%",
            value = settings.saturation,
            range = 0.5f..1.5f,
            testTag = "hd_saturation_slider",
            onValueChange = {
                onUpdate(settings.copy(saturation = it, enhancePreset = VideoEnhancePreset.CUSTOM))
            }
        )
        EnhanceSliderRow(
            label = "Master Brightness",
            valueText = "${(settings.brightness * 100).roundToInt()}%",
            value = settings.brightness,
            range = 0.6f..1.35f,
            testTag = "hd_brightness_slider",
            onValueChange = {
                onUpdate(settings.copy(brightness = it))
            }
        )

        Text(
            text = "Color Profile",
            style = MaterialTheme.typography.labelMedium,
            color = MxTextSecondary
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VideoColorProfile.entries.forEach { profile ->
                FilterChip(
                    selected = settings.profile == profile,
                    onClick = { onUpdate(settings.copy(profile = profile)) },
                    label = { Text(profile.label) }
                )
            }
        }
    }
}

@Composable
private fun EnhanceSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MxTextSecondary)
            Text(
                valueText,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFamily,
                color = MxCyan
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
internal fun SleepTimerSheet(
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

internal fun buildColorMatrixFilter(settings: VideoPictureSettings): ColorFilter? {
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
