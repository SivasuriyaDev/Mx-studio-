package com.mxstudio.player.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.mxstudio.player.model.MediaPlaylist
import com.mxstudio.player.model.SortField
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.FileEditDialog
import com.mxstudio.player.ui.components.FloatingResumeOrb
import com.mxstudio.player.ui.components.HeroContinueWatchingCard
import com.mxstudio.player.ui.components.MediaInfoDialog
import com.mxstudio.player.ui.components.MediaThumbnail
import com.mxstudio.player.ui.components.MxCountFilterChip
import com.mxstudio.player.ui.components.MxPillSearchBar
import com.mxstudio.player.ui.components.MxSortLayoutDspBar
import com.mxstudio.player.ui.components.MxStudioHeader
import com.mxstudio.player.ui.components.ResumeControlDeck
import com.mxstudio.player.ui.components.UpNextQueueCard
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

private enum class LibraryFilterMode(val label: String) {
    ALL("All"),
    ALL_VIDEOS("Videos"),
    IN_PROGRESS("In Progress"),
    UNWATCHED("Unwatched"),
    PLAYLISTS("Playlists")
}

@OptIn(ExperimentalFoundationApi::class)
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
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf(LibraryFilterMode.ALL) }
    var sortField by remember { mutableStateOf(SortField.DATE) }
    var sortAsc by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var infoItem by remember { mutableStateOf<MediaItem?>(null) }
    var editItem by remember { mutableStateOf<MediaItem?>(null) }
    var renameFolderTarget by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var moveTargetIds by remember { mutableStateOf<Set<String>?>(null) }
    var playlistAssignIds by remember { mutableStateOf<Set<String>?>(null) }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onConnectSafTree(uri)
    }
    val docPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onImportPickedUris(uris)
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) onImportPickedUris(uris)
    }

    val selectedFolder = uiState.selectedFolderName
    val selectedPlaylist = uiState.persisted.playlists.firstOrNull { it.id == uiState.selectedPlaylistId }

    BackHandler(
        enabled = selectedIds.isNotEmpty() ||
            selectedFolder != null ||
            selectedPlaylist != null ||
            searchQuery.isNotBlank() ||
            filterMode != LibraryFilterMode.ALL
    ) {
        when {
            selectedIds.isNotEmpty() -> selectedIds = emptySet()
            selectedFolder != null -> onOpenFolder(null)
            selectedPlaylist != null -> onSelectPlaylist(null)
            searchQuery.isNotBlank() -> searchQuery = ""
            filterMode != LibraryFilterMode.ALL -> filterMode = LibraryFilterMode.ALL
        }
    }

    val publicItems = remember(uiState.persisted.libraryItems) {
        uiState.persisted.libraryItems.filter { !it.isPrivate }
    }
    val folders = remember(publicItems) {
        LibraryStateUtils.groupMediaByFolder(publicItems)
    }
    val continueWatching = remember(uiState.persisted.libraryItems) {
        LibraryStateUtils.getContinueWatching(uiState.persisted.libraryItems, 8)
    }

    val videoCount = remember(publicItems) {
        publicItems.count { it.kind == MediaKind.VIDEO }
    }
    val inProgressItems = remember(publicItems, continueWatching) {
        (continueWatching + publicItems.filter { it.resumeSec > 1.0 })
            .distinctBy { it.id }
    }
    val unwatchedItems = remember(publicItems) {
        publicItems.filter { it.resumeSec <= 1.0 }
    }

    val folderGroups = remember(folders, searchQuery, sortField, sortAsc) {
        val q = searchQuery.trim().lowercase()
        val filtered = if (q.isEmpty()) folders else folders.filter { fg ->
            fg.name.lowercase().contains(q) || fg.items.any { it.title.lowercase().contains(q) }
        }
        when (sortField) {
            SortField.TITLE -> if (sortAsc) filtered.sortedBy { it.name.lowercase() } else filtered.sortedByDescending { it.name.lowercase() }
            SortField.SIZE -> if (sortAsc) filtered.sortedBy { it.totalSizeBytes } else filtered.sortedByDescending { it.totalSizeBytes }
            SortField.DURATION -> if (sortAsc) filtered.sortedBy { it.totalDurationSec } else filtered.sortedByDescending { it.totalDurationSec }
            SortField.DATE -> filtered
        }
    }

    val activeDetailItems = remember(selectedFolder, selectedPlaylist, publicItems, inProgressItems, unwatchedItems, searchQuery, sortField, sortAsc, filterMode) {
        val base = when {
            selectedFolder != null -> publicItems.filter { it.folder == selectedFolder }
            selectedPlaylist != null -> {
                val map = publicItems.associateBy { it.id }
                selectedPlaylist.itemIds.mapNotNull { map[it] }
            }
            filterMode == LibraryFilterMode.ALL_VIDEOS -> publicItems.filter { it.kind == MediaKind.VIDEO }
            filterMode == LibraryFilterMode.IN_PROGRESS -> inProgressItems
            filterMode == LibraryFilterMode.UNWATCHED -> unwatchedItems
            else -> emptyList()
        }
        val q = searchQuery.trim().lowercase()
        val searched = if (q.isEmpty()) base else base.filter {
            it.title.lowercase().contains(q) || it.filename.lowercase().contains(q) || it.codec.lowercase().contains(q)
        }
        LibraryStateUtils.sortMediaItems(searched, sortField, sortAsc)
    }

    val lastVideoItem = remember(uiState.persisted.libraryItems, uiState.persisted.lastVideoId) {
        LibraryStateUtils.selectLastResumeItem(
            uiState.persisted.libraryItems,
            uiState.persisted.lastVideoId,
            MediaKind.VIDEO,
            fallbackToFirst = true
        )
    }
    val lastAudioItem = remember(uiState.persisted.libraryItems, uiState.persisted.lastAudioId) {
        LibraryStateUtils.selectLastResumeItem(
            uiState.persisted.libraryItems,
            uiState.persisted.lastAudioId,
            MediaKind.AUDIO,
            fallbackToFirst = true
        )
    }
    val heroItem = remember(continueWatching, lastVideoItem, publicItems) {
        continueWatching.firstOrNull()
            ?: lastVideoItem
            ?: publicItems.firstOrNull()
    }
    val upNextItems = remember(heroItem, continueWatching, publicItems) {
        val heroId = heroItem?.id
        (continueWatching.filter { it.id != heroId } +
            publicItems.filter { it.id != heroId && it.kind == MediaKind.VIDEO })
            .distinctBy { it.id }
            .take(3)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // OTT Studio Header
            if (selectedFolder != null || selectedPlaylist != null) {
                MxStudioHeader(
                    title = selectedFolder ?: selectedPlaylist?.name.orEmpty(),
                    subtitlePrefix = "${activeDetailItems.size} item(s)",
                    subtitleHighlight = if (selectedFolder != null) "Folder" else "Playlist",
                    onBack = {
                        selectedIds = emptySet()
                        if (selectedFolder != null) onOpenFolder(null) else onSelectPlaylist(null)
                    }
                )
            } else {
                MxStudioHeader(
                    title = "Auto-Detected Folders",
                    subtitlePrefix = "${uiState.folders.size} folders",
                    subtitleHighlight = "Device Storage"
                )
            }

            // Batch Multi-Select Toolbar
            if (selectedIds.isNotEmpty()) {
                Surface(
                    color = MxSurface2,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${selectedIds.size} selected",
                            color = MxAmber,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { selectedIds = activeDetailItems.map { it.id }.toSet() }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all", tint = MxTextPrimary)
                        }
                        IconButton(onClick = { moveTargetIds = selectedIds }) {
                            Icon(Icons.Filled.DriveFileMove, contentDescription = "Move to folder", tint = MxCyan)
                        }
                        IconButton(onClick = {
                            onSetPrivate(selectedIds, true)
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Filled.Lock, contentDescription = "Move to vault", tint = MxAmber)
                        }
                        IconButton(onClick = {
                            onDeleteItems(selectedIds)
                            selectedIds = emptySet()
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete selected", tint = MxRose)
                        }
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear selection", tint = MxTextMuted)
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Full-Pill Search Bar
            MxPillSearchBar(
                query = searchQuery,
                placeholder = "Search folders, videos, audio codecs...",
                onQueryChange = { searchQuery = it },
                testTag = "folders_search_input"
            )

            Spacer(Modifier.height(10.dp))

            // Sort + Segmented Grid/List + DSP Row
            MxSortLayoutDspBar(
                sortLabel = if (sortField == SortField.DATE) "Recent" else sortField.label,
                isGridView = isGridView,
                onSortClick = { sortMenuOpen = true },
                onSelectGrid = { isGridView = it },
                onOpenDsp = onOpenAudioStudio,
                sortMenuContent = {
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                        containerColor = MxSurface2
                    ) {
                        SortField.entries.forEach { field ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "${if (field == SortField.DATE) "Recent" else field.label} ${if (sortField == field) (if (sortAsc) "↑" else "↓") else ""}",
                                        color = if (sortField == field) MxAmberLight else MxTextPrimary
                                    )
                                },
                                onClick = {
                                    if (sortField == field) sortAsc = !sortAsc else {
                                        sortField = field
                                        sortAsc = false
                                    }
                                    sortMenuOpen = false
                                }
                            )
                        }
                    }
                }
            )

            Spacer(Modifier.height(10.dp))

            // Count Filter Chips Row
            if (selectedFolder == null && selectedPlaylist == null) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        MxCountFilterChip(
                            label = "All",
                            count = uiState.publicItems.size,
                            selected = filterMode == LibraryFilterMode.ALL,
                            onClick = { filterMode = LibraryFilterMode.ALL },
                            testTag = "filter_chip_all"
                        )
                    }
                    item {
                        MxCountFilterChip(
                            label = "Videos",
                            count = videoCount,
                            selected = filterMode == LibraryFilterMode.ALL_VIDEOS,
                            onClick = { filterMode = LibraryFilterMode.ALL_VIDEOS },
                            testTag = "filter_chip_videos"
                        )
                    }
                    item {
                        MxCountFilterChip(
                            label = "In Progress",
                            count = inProgressItems.size,
                            selected = filterMode == LibraryFilterMode.IN_PROGRESS,
                            onClick = { filterMode = LibraryFilterMode.IN_PROGRESS },
                            testTag = "filter_chip_in_progress"
                        )
                    }
                    item {
                        MxCountFilterChip(
                            label = "Unwatched",
                            count = unwatchedItems.size,
                            selected = filterMode == LibraryFilterMode.UNWATCHED,
                            onClick = { filterMode = LibraryFilterMode.UNWATCHED },
                            testTag = "filter_chip_unwatched"
                        )
                    }
                    item {
                        MxCountFilterChip(
                            label = "Playlists",
                            count = uiState.persisted.playlists.size,
                            selected = filterMode == LibraryFilterMode.PLAYLISTS,
                            onClick = { filterMode = LibraryFilterMode.PLAYLISTS },
                            testTag = "filter_chip_playlists"
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            if (uiState.scanningStorage) {
                LinearProgressIndicator(
                    color = MxCyan,
                    trackColor = MxSurface2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
                uiState.scanStatusText?.let {
                    Text(
                        text = it,
                        color = MxCyan,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                }
            }

            // Main Body
            when {
                selectedFolder != null || selectedPlaylist != null ||
                    filterMode == LibraryFilterMode.ALL_VIDEOS ||
                    filterMode == LibraryFilterMode.IN_PROGRESS ||
                    filterMode == LibraryFilterMode.UNWATCHED -> {
                    if (activeDetailItems.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("No media items match this view", color = MxTextMuted)
                        }
                    } else if (isGridView) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(164.dp),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(activeDetailItems, key = { it.id }) { item ->
                                MediaGridCard(
                                    item = item,
                                    selected = item.id in selectedIds,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            onPlayItem(item, activeDetailItems.map { it.id })
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                    },
                                    onMoreClick = { infoItem = item }
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(activeDetailItems, key = { it.id }) { item ->
                                MediaListRow(
                                    item = item,
                                    selected = item.id in selectedIds,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            onPlayItem(item, activeDetailItems.map { it.id })
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                    },
                                    onQueueNext = { onAddToQueueNext(item) },
                                    onToggleFavorite = { onToggleFavorite(item.id) },
                                    onShowInfo = { infoItem = item },
                                    onEdit = { editItem = item },
                                    onMoveToPlaylist = { playlistAssignIds = setOf(item.id) },
                                    onMoveToVault = { onSetPrivate(setOf(item.id), true) },
                                    onDelete = { onDeleteItems(setOf(item.id)) }
                                )
                            }
                        }
                    }
                }

                filterMode == LibraryFilterMode.PLAYLISTS -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item {
                            Button(
                                onClick = { showCreatePlaylistDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = MxAmberLight, contentColor = MxCanvas),
                                modifier = Modifier.fillMaxWidth().testTag("create_playlist_btn")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Create New Playlist", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (uiState.persisted.playlists.isEmpty()) {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("No playlists yet. Create one or add items from any folder.", color = MxTextMuted)
                                }
                            }
                        } else {
                            items(uiState.persisted.playlists, key = { it.id }) { pl ->
                                PlaylistRowCard(
                                    playlist = pl,
                                    onOpen = { onSelectPlaylist(pl.id) },
                                    onDelete = { onDeletePlaylist(pl.id) }
                                )
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // Hero Continue Watching Card
                        if (heroItem != null && searchQuery.isBlank()) {
                            item(key = "hero_continue_watching") {
                                HeroContinueWatchingCard(
                                    item = heroItem,
                                    onPlay = { onPlayItem(heroItem, null) },
                                    onInfo = { infoItem = heroItem }
                                )
                            }
                        }

                        // Up Next Queued Card
                        if (upNextItems.isNotEmpty() && searchQuery.isBlank()) {
                            item(key = "up_next_queue") {
                                UpNextQueueCard(
                                    items = upNextItems,
                                    onPlayItem = { onPlayItem(it, null) }
                                )
                            }
                        }

                        // Resume Play Control Switch & Distinct App-Icon Styled Medallions
                        if (searchQuery.isBlank()) {
                            item(key = "resume_control_deck") {
                                ResumeControlDeck(
                                    resumeEnabled = uiState.persisted.settings.resumePlayback,
                                    lastVideoItem = lastVideoItem,
                                    lastAudioItem = lastAudioItem,
                                    onToggleResumeEnabled = onToggleResumePlayback,
                                    onResumeVideo = onResumeVideo,
                                    onResumeAudio = onResumeAudio
                                )
                            }
                        }

                        // Quick Import / Storage Bar
                        item(key = "storage_bar") {
                            if (!uiState.hasMediaPermission && uiState.persisted.connectedTreeUri == null) {
                                Surface(
                                    color = MxSurface1,
                                    shape = RoundedCornerShape(18.dp),
                                    border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.25f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(14.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(strings.storageBannerTitle, color = MxTextPrimary, style = MaterialTheme.typography.titleSmall)
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                "Allow media access to auto-scan all videos and music into folders.",
                                                color = MxTextSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Button(
                                            onClick = onRequestMediaPermission,
                                            colors = ButtonDefaults.buttonColors(containerColor = MxCyan, contentColor = MxCanvas),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier.testTag("allow_scan_media_button")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Allow & Scan", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            } else {
                                Surface(
                                    color = MxSurface1,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, MxBorderStrong),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(Icons.Filled.Folder, contentDescription = null, tint = MxEmerald, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            if (uiState.hasMediaPermission) "Auto-Scan Active" else "Device Storage Connected",
                                            color = MxTextPrimary,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(
                                            onClick = onRescanSafTree,
                                            modifier = Modifier.testTag("rescan_media_button")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = MxCyan, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Re-Scan", color = MxCyan)
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Quick Source Chips
                        item(key = "quick_sources") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    Surface(
                                        color = MxSurface1,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, MxBorderStrong),
                                        modifier = Modifier
                                            .clickable { docPickerLauncher.launch(arrayOf("video/*", "audio/*")) }
                                            .testTag("pick_media_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MxTextPrimary, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(strings.openFileBtn, color = MxTextPrimary, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                item {
                                    Surface(
                                        color = MxSurface1,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, MxBorderStrong),
                                        modifier = Modifier
                                            .clickable {
                                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                            }
                                            .testTag("photo_picker_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = MxEmerald, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Gallery", color = MxEmerald, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                item {
                                    Surface(
                                        color = MxSurface1,
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .clickable(onClick = onOpenStreamDialog)
                                            .testTag("stream_url_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Icon(Icons.Filled.Link, contentDescription = null, tint = MxAmberLight, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(strings.streamUrlBtn, color = MxAmberLight, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }

                        // Folder section header
                        item(key = "folders_header") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "FOLDERS",
                                    color = MxTextSecondary,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    letterSpacing = 1.4.sp
                                )
                                Text(
                                    text = "${folderGroups.size} detected",
                                    color = MxTextMuted,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        if (isGridView) {
                            val pairs = folderGroups.chunked(2)
                            items(pairs, key = { row -> row.joinToString("-") { it.name } }) { rowItems ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    rowItems.forEach { fg ->
                                        FolderGridTile(
                                            group = fg,
                                            onClick = { onOpenFolder(fg.name) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowItems.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            items(folderGroups, key = { it.name }) { fg ->
                                FolderCardRow(
                                    group = fg,
                                    onClick = { onOpenFolder(fg.name) },
                                    onRename = { renameFolderTarget = fg.name },
                                    onDelete = { onDeleteFolder(fg.name) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating bottom-right Golden-Amber Video Resume Orb
        if (selectedFolder == null && selectedPlaylist == null) {
            val vidProgress = if (lastVideoItem != null && lastVideoItem.durationSec > 0) {
                (lastVideoItem.resumeSec / lastVideoItem.durationSec.toDouble()).toFloat().coerceIn(0.08f, 1f)
            } else 0.35f
            FloatingResumeOrb(
                progress = vidProgress,
                primaryBright = Color(0xFFFFD54F),
                primaryMid = MxAmber,
                primaryDark = Color(0xFFB45309),
                badgeIcon = Icons.Filled.Movie,
                contentDescription = "Resume last video",
                testTag = "floating_resume_video_orb",
                onClick = onResumeVideo,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 12.dp)
            )
        }
    }

    // Dialogs
    infoItem?.let { item ->
        MediaInfoDialog(item = item, onDismiss = { infoItem = null })
    }
    editItem?.let { item ->
        FileEditDialog(
            item = item,
            existingFolders = uiState.folders.map { it.name },
            onDismiss = { editItem = null },
            onSave = { updated ->
                onUpdateItem(updated)
                editItem = null
            }
        )
    }
    renameFolderTarget?.let { oldName ->
        var nextName by remember(oldName) { mutableStateOf(oldName) }
        AlertDialog(
            onDismissRequest = { renameFolderTarget = null },
            containerColor = MxSurface1,
            title = { Text("Rename Folder", color = MxTextPrimary) },
            text = {
                OutlinedTextField(
                    value = nextName,
                    onValueChange = { nextName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameFolder(oldName, nextName)
                        renameFolderTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
                ) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameFolderTarget = null }) { Text("Cancel", color = MxTextSecondary) }
            }
        )
    }
    if (showCreatePlaylistDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            containerColor = MxSurface1,
            title = { Text("Create Playlist", color = MxTextPrimary) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreatePlaylist(name, emptyList())
                            showCreatePlaylistDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) { Text("Cancel", color = MxTextSecondary) }
            }
        )
    }
    moveTargetIds?.let { ids ->
        var destFolder by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { moveTargetIds = null },
            containerColor = MxSurface1,
            title = { Text("Move ${ids.size} Item(s) to Folder", color = MxTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = destFolder,
                        onValueChange = { destFolder = it },
                        label = { Text("Target Folder Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    uiState.folders.take(4).forEach { fg ->
                        Surface(
                            color = MxSurface2,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable { destFolder = fg.name }
                        ) {
                            Text(fg.name, color = MxCyan, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (destFolder.isNotBlank()) {
                            onMoveItemsToFolder(ids, destFolder)
                            selectedIds = emptySet()
                            moveTargetIds = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
                ) { Text("Move") }
            },
            dismissButton = {
                TextButton(onClick = { moveTargetIds = null }) { Text("Cancel", color = MxTextSecondary) }
            }
        )
    }
    playlistAssignIds?.let { ids ->
        AlertDialog(
            onDismissRequest = { playlistAssignIds = null },
            containerColor = MxSurface1,
            title = { Text("Add to Playlist", color = MxTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (uiState.persisted.playlists.isEmpty()) {
                        Text("No playlists created yet.", color = MxTextMuted)
                    } else {
                        uiState.persisted.playlists.forEach { pl ->
                            Surface(
                                color = MxSurface2,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    onAddToPlaylist(pl.id, ids)
                                    playlistAssignIds = null
                                }
                            ) {
                                Text(pl.name, color = MxTextPrimary, modifier = Modifier.padding(12.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    playlistAssignIds = null
                    showCreatePlaylistDialog = true
                }) { Text("+ New Playlist", color = MxAmber) }
            },
            dismissButton = {
                TextButton(onClick = { playlistAssignIds = null }) { Text("Close", color = MxTextSecondary) }
            }
        )
    }
}

@Composable
private fun ContinueWatchingCard(item: MediaItem, onClick: () -> Unit) {
    val pct = LibraryStateUtils.computeResumePercent(item.resumeSec, item.durationSec)
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = Modifier
            .width(196.dp)
            .clickable(onClick = onClick)
            .testTag("continue_watching_${item.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            ) {
                MediaThumbnail(
                    drawableResName = item.drawableResName,
                    imageUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    isAudio = item.kind == MediaKind.AUDIO,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MxAmber)
                }
                LinearProgressIndicator(
                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                    color = MxAmber,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = item.title,
                    color = MxTextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${SubtitleParser.formatDuration(item.resumeSec.toInt())} / ${SubtitleParser.formatDuration(item.durationSec)}",
                    color = MxTextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun FolderCardRow(
    group: FolderGroup,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clickable(onClick = onClick)
            .testTag("folder_card_${group.name}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(14.dp))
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
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(0xD8080A0F))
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
                Spacer(Modifier.height(4.dp))
                val breakdown = buildList {
                    if (group.videoCount > 0) add("${group.videoCount} video${if (group.videoCount == 1) "" else "s"}")
                    if (group.audioCount > 0) add("${group.audioCount} audio")
                    add(SubtitleParser.formatFileSize(group.totalSizeBytes))
                }.joinToString("  ·  ")
                Text(
                    text = breakdown,
                    color = MxTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Folder options", tint = MxTextSecondary)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MxSurface2
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename Folder", color = MxTextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, tint = MxCyan) },
                        onClick = { menuOpen = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete Folder", color = MxRose) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MxRose) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderGridTile(
    group: FolderGroup,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("folder_grid_${group.name}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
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
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xD8080A0F))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = null,
                        tint = MxAmberLight,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = group.name,
                    color = MxTextPrimary,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${group.items.size} items · ${SubtitleParser.formatFileSize(group.totalSizeBytes)}",
                    color = MxTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaListRow(
    item: MediaItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onQueueNext: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShowInfo: () -> Unit,
    onEdit: () -> Unit,
    onMoveToPlaylist: () -> Unit,
    onMoveToVault: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val pct = LibraryStateUtils.computeResumePercent(item.resumeSec, item.durationSec)

    Surface(
        color = if (selected) MxAmber.copy(alpha = 0.14f) else MxSurface1,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (selected) MxAmber else MxBorder),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("media_row_${item.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 88.dp, height = 56.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                MediaThumbnail(
                    drawableResName = item.drawableResName,
                    imageUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    isAudio = item.kind == MediaKind.AUDIO,
                    modifier = Modifier.fillMaxSize()
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MxAmber.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = MxCanvas)
                    }
                }
                if (pct > 0) {
                    LinearProgressIndicator(
                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                        color = MxAmber,
                        trackColor = Color.Black.copy(alpha = 0.4f),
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
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOfNotNull(
                        item.codec.takeIf { it.isNotBlank() },
                        item.resolution.takeIf { it.isNotBlank() },
                        SubtitleParser.formatDuration(item.durationSec).takeIf { item.durationSec > 0 }
                    ).joinToString(" · "),
                    color = MxTextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (item.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (item.isFavorite) MxRose else MxTextMuted
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Media options", tint = MxTextSecondary)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MxSurface2
                ) {
                    DropdownMenuItem(
                        text = { Text("Add to Up Next", color = MxTextPrimary) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MxCyan) },
                        onClick = { menuOpen = false; onQueueNext() }
                    )
                    DropdownMenuItem(
                        text = { Text("Add to Playlist", color = MxTextPrimary) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = MxAmber) },
                        onClick = { menuOpen = false; onMoveToPlaylist() }
                    )
                    DropdownMenuItem(
                        text = { Text("Edit Info", color = MxTextPrimary) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, tint = MxTextPrimary) },
                        onClick = { menuOpen = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text("Media Details", color = MxTextPrimary) },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridCard(
    item: MediaItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    Surface(
        color = if (selected) MxAmber.copy(alpha = 0.14f) else MxSurface1,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (selected) MxAmber else MxBorder),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            ) {
                MediaThumbnail(
                    drawableResName = item.drawableResName,
                    imageUrl = item.thumbnailUrl,
                    contentDescription = item.title,
                    isAudio = item.kind == MediaKind.AUDIO,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Icon(Icons.Filled.Info, contentDescription = "Info", tint = Color.White)
                }
            }
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = item.title,
                    color = MxTextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.codec} · ${SubtitleParser.formatDuration(item.durationSec)}",
                    color = MxTextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun PlaylistRowCard(
    playlist: MediaPlaylist,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MxAmber)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(playlist.name, color = MxTextPrimary, style = MaterialTheme.typography.titleSmall)
                Text("${playlist.itemIds.size} item(s)", color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = MxRose)
            }
        }
    }
}
