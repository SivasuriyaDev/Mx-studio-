package com.mxstudio.player.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mxstudio.player.data.LibraryStateUtils
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.FolderGroup
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.SortField
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.MediaInfoDialog
import com.mxstudio.player.ui.components.MediaThumbnail
import com.mxstudio.player.ui.components.MxStudioHeader
import com.mxstudio.player.ui.components.studioTopGlow
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

@Composable
fun FoldersScreen(
    uiState: MxUiState,
    onConnectSafTree: (Uri) -> Unit,
    onRescanSafTree: () -> Unit,
    onImportPickedUris: (List<Uri>) -> Unit,
    onOpenStreamDialog: () -> Unit,
    onOpenFolder: (String?) -> Unit,
    onSelectPlaylist: (String?) -> Unit,
    onPlayItem: (MediaItem, List<String>?) -> Unit,
    onAddToQueueNext: (MediaItem) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onUpdateItem: (MediaItem) -> Unit,
    onSetPrivate: (Set<String>, Boolean) -> Unit,
    onMoveItemsToFolder: (Set<String>, String) -> Unit,
    onDeleteItems: (Set<String>) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onAddToPlaylist: (String, Set<String>) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onToggleResumePlayback: (Boolean) -> Unit,
    onResumeVideo: () -> Unit,
    onResumeAudio: () -> Unit,
    onOpenAudioStudio: () -> Unit = {},
    onRequestMediaPermission: () -> Unit = {}
) {
    val strings = uiState.strings
    var infoItem by remember { mutableStateOf<MediaItem?>(null) }

    val selectedFolder = uiState.selectedFolderName
    BackHandler(enabled = selectedFolder != null) {
        onOpenFolder(null)
    }

    val videoItems = remember(uiState.persisted.libraryItems) {
        uiState.persisted.libraryItems.filter { !it.isPrivate && it.kind == MediaKind.VIDEO }
    }
    val folderGroups = remember(videoItems) {
        LibraryStateUtils.groupMediaByFolder(videoItems)
            .sortedBy { it.name.lowercase() }
    }
    val folderFiles = remember(selectedFolder, videoItems) {
        if (selectedFolder == null) {
            emptyList()
        } else {
            LibraryStateUtils.sortMediaItems(
                videoItems.filter { it.folder == selectedFolder },
                SortField.DATE,
                ascending = false
            )
        }
    }

    val totalVideoBytes = remember(folderGroups) {
        folderGroups.sumOf { it.totalSizeBytes }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .studioTopGlow(MxAmberLight, strength = 0.13f)
    ) {
        if (selectedFolder != null) {
            val folderBytes = remember(folderFiles) { folderFiles.sumOf { it.sizeBytes } }
            MxStudioHeader(
                title = selectedFolder,
                eyebrow = "MX STUDIO  ·  VIDEO FOLDER",
                subtitlePrefix = "${folderFiles.size} video${if (folderFiles.size == 1) "" else "s"}",
                subtitleHighlight = SubtitleParser.formatFileSize(folderBytes).takeIf { folderBytes > 0L } ?: "Local",
                accentColor = MxAmberLight,
                onBack = { onOpenFolder(null) }
            )
        } else {
            MxStudioHeader(
                title = "Videos",
                eyebrow = "MX STUDIO  ·  LOCAL LIBRARY",
                subtitlePrefix = "${folderGroups.size} folder${if (folderGroups.size == 1) "" else "s"}  ·  ${videoItems.size} video${if (videoItems.size == 1) "" else "s"}",
                subtitleHighlight = SubtitleParser.formatFileSize(totalVideoBytes).takeIf { totalVideoBytes > 0L },
                accentColor = MxAmberLight
            )
        }

        if (uiState.scanningStorage) {
            LinearProgressIndicator(
                color = MxCyan,
                trackColor = MxSurface2,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (selectedFolder != null) {
            if (folderFiles.isEmpty()) {
                EmptyFoldersPlaceholder(
                    title = "No videos in this folder",
                    subtitle = "Only video files are shown here."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(folderFiles, key = { it.id }) { item ->
                        CleanMediaFileRow(
                            item = item,
                            onClick = { onPlayItem(item, folderFiles.map { it.id }) },
                            onShowInfo = { infoItem = item },
                            onMoveToVault = { onSetPrivate(setOf(item.id), true) },
                            onDelete = { onDeleteItems(setOf(item.id)) }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (!uiState.hasMediaPermission && uiState.persisted.connectedTreeUri == null) {
                    item(key = "media_permission_prompt") {
                        Surface(
                            color = MxSurface1,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(
                                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                                            listOf(MxCyan.copy(alpha = 0.12f), Color.Transparent)
                                        )
                                    )
                                    .padding(14.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MxCyan.copy(alpha = 0.16f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = null,
                                        tint = MxCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.storageBannerTitle,
                                        color = MxTextPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "Allow access to show your video folders.",
                                        color = MxTextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Button(
                                    onClick = onRequestMediaPermission,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MxCyan,
                                        contentColor = MxCanvas
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier.testTag("allow_scan_media_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Allow", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (folderGroups.isEmpty()) {
                    item(key = "folders_empty") {
                        EmptyFoldersPlaceholder(
                            title = "No video folders found",
                            subtitle = "Folders containing video files will appear here automatically."
                        )
                    }
                } else {
                    items(folderGroups, key = { it.name }) { group ->
                        CleanFolderRow(
                            group = group,
                            onClick = { onOpenFolder(group.name) }
                        )
                    }
                }
            }
        }
    }

    infoItem?.let { item ->
        MediaInfoDialog(item = item, onDismiss = { infoItem = null })
    }
}

@Composable
private fun CleanFolderRow(
    group: FolderGroup,
    onClick: () -> Unit
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("folder_card_${group.name}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 70.dp, height = 54.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .border(1.dp, MxBorderStrong, RoundedCornerShape(13.dp))
            ) {
                MediaThumbnail(
                    drawableResName = group.previewDrawableResName,
                    imageUrl = group.previewThumbnailUrl,
                    contentDescription = group.name,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xE0080A10))
                        .border(1.dp, MxAmber.copy(alpha = 0.65f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = null,
                        tint = MxAmberLight,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    color = MxTextPrimary,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MxAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${group.videoCount} video${if (group.videoCount == 1) "" else "s"}",
                            color = MxAmberLight,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = SubtitleParser.formatFileSize(group.totalSizeBytes),
                        color = MxTextMuted,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                color = MxSurface2,
                shape = CircleShape,
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MxTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CleanMediaFileRow(
    item: MediaItem,
    onClick: () -> Unit,
    onShowInfo: () -> Unit,
    onMoveToVault: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val pct = LibraryStateUtils.computeResumePercent(item.resumeSec, item.durationSec)

    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("media_row_${item.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 104.dp, height = 60.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .border(1.dp, MxBorder, RoundedCornerShape(11.dp))
            ) {
                MediaThumbnail(
                    drawableResName = item.drawableResName,
                    imageUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    isAudio = item.kind == MediaKind.AUDIO,
                    modifier = Modifier.fillMaxSize()
                )
                if (item.durationSec > 0) {
                    Surface(
                        color = Color(0xCC06080D),
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 5.dp, bottom = if (pct > 0) 6.dp else 5.dp)
                    ) {
                        Text(
                            text = SubtitleParser.formatDuration(item.durationSec),
                            color = Color.White,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.sp,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
                if (pct > 0) {
                    LinearProgressIndicator(
                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                        color = MxAmberLight,
                        trackColor = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    color = MxTextPrimary,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.resolution.isNotBlank()) {
                        Surface(
                            color = MxCyan.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(5.dp)
                        ) {
                            Text(
                                text = item.resolution,
                                color = MxCyan,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = listOfNotNull(
                            item.codec.takeIf { it.isNotBlank() }?.uppercase(),
                            SubtitleParser.formatFileSize(item.sizeBytes).takeIf { item.sizeBytes > 0L }
                        ).joinToString(" · "),
                        color = MxTextMuted,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "File options",
                        tint = MxTextSecondary
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MxSurface2
                ) {
                    DropdownMenuItem(
                        text = { Text("Details", color = MxTextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null, tint = MxTextPrimary) },
                        onClick = { menuOpen = false; onShowInfo() }
                    )
                    DropdownMenuItem(
                        text = { Text("Move to Vault", color = MxAmber) },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null, tint = MxAmber) },
                        onClick = { menuOpen = false; onMoveToVault() }
                    )
                    DropdownMenuItem(
                        text = { Text("Remove", color = MxRose) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MxRose) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyFoldersPlaceholder(
    title: String,
    subtitle: String
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MxAmber.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderOpen,
                    contentDescription = null,
                    tint = MxAmberLight,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = title,
                color = MxTextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MxTextMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
