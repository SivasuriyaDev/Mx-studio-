package com.mxstudio.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mxstudio.player.R
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.ActiveTab
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.TranslationStrings
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxSurfaceGlass
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

@Composable
fun MovieArtworkImage(
    primaryUrl: String?,
    fallbackUrl: String? = null,
    imdbId: String? = null,
    title: String,
    contentDescription: String? = title,
    contentScale: ContentScale = ContentScale.Crop,
    isBackdrop: Boolean = false,
    modifier: Modifier = Modifier
) {
    val candidates = remember(primaryUrl, fallbackUrl, imdbId, isBackdrop) {
        buildList {
            fun addIfValid(raw: String?) {
                val clean = raw?.trim().orEmpty()
                if (clean.startsWith("http") && clean !in this) {
                    add(clean)
                }
            }
            addIfValid(primaryUrl)
            addIfValid(fallbackUrl)
            val cleanImdb = imdbId?.trim().orEmpty()
            if (cleanImdb.startsWith("tt")) {
                if (isBackdrop) {
                    addIfValid("https://images.metahub.space/background/medium/$cleanImdb/img")
                }
                addIfValid("https://images.metahub.space/poster/medium/$cleanImdb/img")
                addIfValid("https://images.metahub.space/poster/small/$cleanImdb/img")
            }
        }
    }

    var attemptIndex by remember(candidates) { mutableStateOf(0) }
    val activeUrl = candidates.getOrNull(attemptIndex)

    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(MxSurface2, Color(0xFF1A2234), MxSurface1)
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        if (activeUrl != null) {
            AsyncImage(
                model = activeUrl,
                contentDescription = contentDescription,
                contentScale = contentScale,
                onError = {
                    attemptIndex = attemptIndex + 1
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Movie,
                    contentDescription = contentDescription,
                    tint = MxAmber.copy(alpha = 0.8f),
                    modifier = Modifier.size(if (isBackdrop) 42.dp else 30.dp)
                )
                if (!isBackdrop && title.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = title.trim().take(24),
                        color = MxTextMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun MediaThumbnail(
    drawableResName: String?,
    imageUrl: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    isAudio: Boolean = false
) {
    val resId = remember(drawableResName) {
        when (drawableResName) {
            "img_alpine_frame" -> R.drawable.img_alpine_frame
            "img_tokyo_rain" -> R.drawable.img_tokyo_rain
            "img_dune_horizon" -> R.drawable.img_dune_horizon
            "img_audio_console" -> R.drawable.img_audio_console
            else -> 0
        }
    }
    var imageFailed by remember(imageUrl) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    listOf(MxSurface2, Color(0xFF1A2030))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            resId != 0 -> {
                Image(
                    painter = painterResource(id = resId),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            !imageUrl.isNullOrBlank() && !imageFailed -> {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    onError = { imageFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Icon(
                    imageVector = if (isAudio) Icons.Filled.MusicNote else Icons.Filled.Movie,
                    contentDescription = contentDescription,
                    tint = if (isAudio) MxCyan else MxAmber,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

private data class NavTabMeta(
    val tab: ActiveTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String,
    val colorBright: Color,
    val colorMid: Color,
    val colorDeep: Color
)

private fun buildNavMeta(strings: TranslationStrings): List<NavTabMeta> = listOf(
    NavTabMeta(
        tab = ActiveTab.FOLDERS,
        label = strings.navFolders,
        selectedIcon = Icons.Filled.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        tag = "nav_folders",
        colorBright = Color(0xFFFFE082),
        colorMid = Color(0xFFF59E0B),
        colorDeep = Color(0xFF92400E)
    ),
    NavTabMeta(
        tab = ActiveTab.MUSIC,
        label = strings.navMusic,
        selectedIcon = Icons.Filled.MusicNote,
        unselectedIcon = Icons.Outlined.MusicNote,
        tag = "nav_music",
        colorBright = Color(0xFF6EE7B7),
        colorMid = Color(0xFF10B981),
        colorDeep = Color(0xFF065F46)
    ),
    NavTabMeta(
        tab = ActiveTab.LIVE_TV,
        label = strings.navLiveTv,
        selectedIcon = Icons.Filled.Tv,
        unselectedIcon = Icons.Outlined.Tv,
        tag = "nav_live_tv",
        colorBright = Color(0xFF67E8F9),
        colorMid = Color(0xFF06B6D4),
        colorDeep = Color(0xFF155E75)
    ),
    NavTabMeta(
        tab = ActiveTab.MOVIES,
        label = strings.navMovies,
        selectedIcon = Icons.Filled.Movie,
        unselectedIcon = Icons.Outlined.Movie,
        tag = "nav_movies",
        colorBright = Color(0xFFFDA4AF),
        colorMid = Color(0xFFF43F5E),
        colorDeep = Color(0xFF9F1239)
    ),
    NavTabMeta(
        tab = ActiveTab.VAULT,
        label = strings.navVault,
        selectedIcon = Icons.Filled.Lock,
        unselectedIcon = Icons.Outlined.Lock,
        tag = "nav_vault",
        colorBright = Color(0xFFC4B5FD),
        colorMid = Color(0xFF8B5CF6),
        colorDeep = Color(0xFF4C1D95)
    ),
    NavTabMeta(
        tab = ActiveTab.SETTINGS,
        label = strings.navSettings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        tag = "nav_settings",
        colorBright = Color(0xFF93C5FD),
        colorMid = Color(0xFF3B82F6),
        colorDeep = Color(0xFF1E3A8A)
    )
)

@Composable
private fun NavModernIcon(
    nav: NavTabMeta,
    selected: Boolean,
    tint: Color,
    sizeDp: Int = 20
) {
    Icon(
        imageVector = if (selected) nav.selectedIcon else nav.unselectedIcon,
        contentDescription = nav.label,
        tint = tint,
        modifier = Modifier.size(sizeDp.dp)
    )
}

@Composable
fun MxBottomBar(
    activeTab: ActiveTab,
    strings: TranslationStrings,
    onSelect: (ActiveTab) -> Unit
) {
    val items = remember(strings) { buildNavMeta(strings) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Surface(
            color = MxSurfaceGlass,
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f))
                )
            ),
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                items.forEach { nav ->
                    val selected = activeTab == nav.tab
                    val accent = when (nav.tab) {
                        ActiveTab.FOLDERS -> MxAmberLight
                        ActiveTab.MUSIC -> Color(0xFF10E594)
                        ActiveTab.LIVE_TV -> MxCyan
                        ActiveTab.MOVIES -> Color(0xFFFB7185)
                        ActiveTab.VAULT -> Color(0xFFA78BFA)
                        ActiveTab.SETTINGS -> Color(0xFF60A5FA)
                    }
                    val pillBg by animateColorAsState(
                        targetValue = if (selected) accent.copy(alpha = 0.18f) else Color.Transparent,
                        animationSpec = spring(stiffness = 500f),
                        label = "nav_pill_bg"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = if (selected) accent else MxTextSecondary,
                        animationSpec = spring(stiffness = 500f),
                        label = "nav_icon_tint"
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (selected) Color.White else MxTextMuted,
                        animationSpec = spring(stiffness = 500f),
                        label = "nav_text_color"
                    )
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(pillBg)
                            .border(
                                width = if (selected) 1.dp else 0.dp,
                                color = if (selected) accent.copy(alpha = 0.38f) else Color.Transparent,
                                shape = RoundedCornerShape(20.dp)
                            )
                            .clickable { onSelect(nav.tab) }
                            .padding(horizontal = 2.dp, vertical = 6.dp)
                            .testTag(nav.tag)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            NavModernIcon(nav = nav, selected = selected, tint = iconTint, sizeDp = 21)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = nav.label,
                            color = textColor,
                            fontSize = 10.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MxNavigationRail(
    activeTab: ActiveTab,
    strings: TranslationStrings,
    onSelect: (ActiveTab) -> Unit
) {
    val items = remember(strings) { buildNavMeta(strings) }
    NavigationRail(
        containerColor = MxSurface1,
        contentColor = MxTextPrimary
    ) {
        Spacer(Modifier.height(14.dp))
        items.forEach { nav ->
            val selected = activeTab == nav.tab
            val accent = when (nav.tab) {
                ActiveTab.FOLDERS -> MxAmberLight
                ActiveTab.MUSIC -> Color(0xFF10E594)
                ActiveTab.LIVE_TV -> MxCyan
                ActiveTab.MOVIES -> Color(0xFFFB7185)
                ActiveTab.VAULT -> Color(0xFFA78BFA)
                ActiveTab.SETTINGS -> Color(0xFF60A5FA)
            }
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(nav.tab) },
                modifier = Modifier.testTag(nav.tag),
                icon = { NavModernIcon(nav = nav, selected = selected, tint = if (selected) accent else MxTextSecondary, sizeDp = 22) },
                label = {
                    Text(
                        text = nav.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = accent,
                    selectedTextColor = Color.White,
                    indicatorColor = accent.copy(alpha = 0.18f),
                    unselectedIconColor = MxTextSecondary,
                    unselectedTextColor = MxTextMuted
                )
            )
        }
    }
}

@Composable
fun MiniPlayerBar(
    item: MediaItem,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onClose: () -> Unit
) {
    val progress = remember(positionMs, durationMs) {
        if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    }
    val accent = if (item.kind == MediaKind.AUDIO) Color(0xFF10E594) else MxAmberLight
    Surface(
        color = MxSurfaceGlass,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clickable(onClick = onExpand)
            .testTag("mini_player_bar")
    ) {
        Column {
            LinearProgressIndicator(
                progress = { progress },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                MediaThumbnail(
                    drawableResName = item.drawableResName,
                    imageUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    isAudio = item.kind == MediaKind.AUDIO,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = MxTextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.artist ?: item.folder,
                        color = MxTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_play_pause")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = MxTextPrimary
                    )
                }
                if (!item.isLiveStream) {
                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.testTag("mini_player_next")
                    ) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next track", tint = MxTextSecondary)
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("mini_player_close")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close player", tint = MxTextMuted)
                }
            }
        }
    }
}

@Composable
fun StreamUrlDialog(
    recentUrls: List<String>,
    onDismiss: () -> Unit,
    onPlayStream: (String, String?) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MxSurface1,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Open Network Stream", color = MxTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Paste a direct MP4/MKV/M3U8/MPD link, magnet: URI, .torrent URL, or YouTube URL.",
                    color = MxTextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Stream / Magnet / .torrent URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("stream_url_input")
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Optional Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (recentUrls.isNotEmpty()) {
                    Text("Recent Streams", color = MxTextMuted, style = MaterialTheme.typography.labelSmall)
                    recentUrls.take(3).forEach { prev ->
                        Surface(
                            color = MxSurface2,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { url = prev }
                        ) {
                            Text(
                                text = prev,
                                color = MxCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (url.isNotBlank()) onPlayStream(url, title.takeIf { it.isNotBlank() }) },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas),
                modifier = Modifier.testTag("stream_url_play_btn")
            ) {
                Text("Play Stream")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = MxTextSecondary) }
        }
    )
}

@Composable
fun MediaInfoDialog(
    item: MediaItem,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MxSurface1,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Media Details", color = MxTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow("Title", item.title)
                InfoRow("Filename", item.filename)
                InfoRow("Folder", item.folder)
                InfoRow("Type", item.kind.name)
                InfoRow("Codec", item.codec.ifBlank { "Auto" })
                InfoRow("Resolution", item.resolution.ifBlank { "Unknown" })
                InfoRow("Duration", SubtitleParser.formatDuration(item.durationSec))
                InfoRow("Size", SubtitleParser.formatFileSize(item.sizeBytes))
                if (!item.artist.isNullOrBlank()) InfoRow("Artist", item.artist)
                if (!item.album.isNullOrBlank()) InfoRow("Album", item.album)
                InfoRow("Subtitles", "${item.defaultSubtitles.size + item.subtitleTracks.size} track(s)")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = MxAmber) }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = MxTextPrimary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FileEditDialog(
    item: MediaItem,
    existingFolders: List<String>,
    onDismiss: () -> Unit,
    onSave: (MediaItem) -> Unit
) {
    var title by remember { mutableStateOf(item.title) }
    var folder by remember { mutableStateOf(item.folder) }
    var artist by remember { mutableStateOf(item.artist.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MxSurface1,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Edit Media Info", color = MxTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("Folder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (item.kind == MediaKind.AUDIO) {
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("Artist") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (existingFolders.isNotEmpty()) {
                    Text("Quick Folder:", color = MxTextMuted, style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        existingFolders.take(3).forEach { f ->
                            Surface(
                                color = MxSurface2,
                                shape = CircleShape,
                                modifier = Modifier.clickable { folder = f }
                            ) {
                                Text(
                                    text = f,
                                    color = MxAmber,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        item.copy(
                            title = title.trim().ifBlank { item.title },
                            folder = folder.trim().ifBlank { item.folder },
                            artist = artist.trim().takeIf { it.isNotBlank() }
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = MxTextSecondary) }
        }
    )
}
