package com.mxstudio.player.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.mxstudio.player.ui.components.FloatingResumeOrb
import com.mxstudio.player.ui.components.MediaThumbnail
import com.mxstudio.player.ui.components.MxCountFilterChip
import com.mxstudio.player.ui.components.MxPillSearchBar
import com.mxstudio.player.ui.components.MxSortLayoutDspBar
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
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

private val MusicMintNeon = Color(0xFF10E594)

private enum class MusicFilterMode {
    ALL_FOLDERS,
    FAVORITES,
    TRACKS,
    PLAYLIST
}

@Composable
fun MusicScreen(
    uiState: MxUiState,
    onPlayTrack: (MediaItem, List<String>) -> Unit,
    onResumeLastSong: () -> Unit,
    onAddToQueueNext: (MediaItem) -> Unit,
    onImportAudioUris: (List<Uri>) -> Unit,
    onToggleHideShortAudio: () -> Unit,
    onToggleHideTrack: (String) -> Unit,
    onToggleHideFolder: (String) -> Unit,
    onOpenAudioStudio: () -> Unit
) {
    var filterMode by rememberSaveable { mutableStateOf(MusicFilterMode.ALL_FOLDERS) }
    var selectedPlaylistId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var sortField by rememberSaveable { mutableStateOf(SortField.DATE) }
    var sortAsc by rememberSaveable { mutableStateOf(false) }
    var isGridView by rememberSaveable { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var showHiddenDrawer by rememberSaveable { mutableStateOf(false) }
    var selectedMusicFolder by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(
        enabled = selectedMusicFolder != null ||
            showHiddenDrawer ||
            searchQuery.isNotBlank() ||
            selectedPlaylistId != null ||
            filterMode != MusicFilterMode.ALL_FOLDERS
    ) {
        when {
            selectedMusicFolder != null -> selectedMusicFolder = null
            showHiddenDrawer -> showHiddenDrawer = false
            searchQuery.isNotBlank() -> searchQuery = ""
            selectedPlaylistId != null -> {
                selectedPlaylistId = null
                filterMode = MusicFilterMode.ALL_FOLDERS
            }
            filterMode != MusicFilterMode.ALL_FOLDERS -> filterMode = MusicFilterMode.ALL_FOLDERS
        }
    }

    val (filteredTracks, hiddenCount) = remember(
        uiState.persisted.libraryItems,
        uiState.persisted.hiddenAudioIds,
        uiState.persisted.hiddenAudioFolders,
        uiState.persisted.hideShortAudio,
        showHiddenDrawer
    ) {
        LibraryStateUtils.filterMusicItems(
            items = uiState.persisted.libraryItems,
            hiddenAudioIds = uiState.persisted.hiddenAudioIds.toSet(),
            hiddenAudioFolders = uiState.persisted.hiddenAudioFolders.toSet(),
            hideShortAudio = uiState.persisted.hideShortAudio,
            showHiddenOnly = showHiddenDrawer
        )
    }

    val favTracks = remember(filteredTracks) {
        filteredTracks.filter { it.isFavorite }
    }

    val audioFolders = remember(filteredTracks, searchQuery, sortField, sortAsc) {
        val grouped = LibraryStateUtils.groupMediaByFolder(filteredTracks)
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) grouped else grouped.filter { fg ->
            fg.name.lowercase().contains(q) || fg.items.any { it.title.lowercase().contains(q) }
        }
        when (sortField) {
            SortField.TITLE -> if (sortAsc) matched.sortedBy { it.name.lowercase() } else matched.sortedByDescending { it.name.lowercase() }
            SortField.SIZE -> if (sortAsc) matched.sortedBy { it.totalSizeBytes } else matched.sortedByDescending { it.totalSizeBytes }
            SortField.DURATION -> if (sortAsc) matched.sortedBy { it.totalDurationSec } else matched.sortedByDescending { it.totalDurationSec }
            SortField.DATE -> matched
        }
    }

    val visibleTracks = remember(
        filteredTracks,
        favTracks,
        uiState.persisted.playlists,
        selectedMusicFolder,
        selectedPlaylistId,
        filterMode,
        searchQuery,
        sortField,
        sortAsc
    ) {
        val base = when {
            selectedMusicFolder != null -> filteredTracks.filter { it.folder == selectedMusicFolder }
            filterMode == MusicFilterMode.FAVORITES -> favTracks
            filterMode == MusicFilterMode.PLAYLIST && selectedPlaylistId != null -> {
                val pl = uiState.persisted.playlists.firstOrNull { it.id == selectedPlaylistId }
                val idSet = pl?.itemIds?.toSet().orEmpty()
                filteredTracks.filter { it.id in idSet }
            }
            else -> filteredTracks
        }
        val q = searchQuery.trim().lowercase()
        val searched = if (q.isEmpty()) base else base.filter {
            it.title.lowercase().contains(q) ||
                it.artist.orEmpty().lowercase().contains(q) ||
                it.codec.lowercase().contains(q)
        }
        LibraryStateUtils.sortMediaItems(searched, sortField, sortAsc)
    }

    val lastAudioItem = remember(uiState.persisted.libraryItems, uiState.persisted.lastAudioId) {
        LibraryStateUtils.selectLastResumeItem(
            uiState.persisted.libraryItems,
            uiState.persisted.lastAudioId,
            MediaKind.AUDIO,
            fallbackToFirst = true
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .studioTopGlow(MusicMintNeon, strength = 0.14f)
    ) {
        val showFolderCards = !showHiddenDrawer &&
            selectedMusicFolder == null &&
            filterMode == MusicFilterMode.ALL_FOLDERS
        val queueIds = remember(visibleTracks) { visibleTracks.map { it.id } }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "music_header_block") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // OTT Studio Header
                    if (selectedMusicFolder != null) {
                        MxStudioHeader(
                            title = selectedMusicFolder.orEmpty(),
                            eyebrow = "MX STUDIO  ·  MUSIC FOLDER",
                            subtitlePrefix = "${visibleTracks.size} tracks",
                            subtitleHighlight = "Hi-Fi Audio",
                            accentColor = MusicMintNeon,
                            onBack = { selectedMusicFolder = null }
                        )
                    } else {
                        MxStudioHeader(
                            title = "Music",
                            eyebrow = "MX STUDIO  ·  AUDIO LIBRARY",
                            subtitlePrefix = "${audioFolders.size} folders  ·  ${filteredTracks.size} tracks",
                            subtitleHighlight = "Device Storage",
                            accentColor = MusicMintNeon
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Pill Search Bar
                    MxPillSearchBar(
                        query = searchQuery,
                        placeholder = "Search music folders, songs, codecs...",
                        onQueryChange = { searchQuery = it },
                        testTag = "music_search_input",
                        accentColor = MusicMintNeon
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
                                                color = if (sortField == field) MusicMintNeon else MxTextPrimary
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

                    // Filter Chips Row (All, Favorites, Playlists, Tracks)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            MxCountFilterChip(
                                label = "All",
                                count = filteredTracks.size,
                                selected = !showHiddenDrawer && filterMode == MusicFilterMode.ALL_FOLDERS && selectedMusicFolder == null,
                                onClick = {
                                    showHiddenDrawer = false
                                    selectedMusicFolder = null
                                    selectedPlaylistId = null
                                    filterMode = MusicFilterMode.ALL_FOLDERS
                                },
                                testTag = "music_chip_all"
                            )
                        }
                        item {
                            MxCountFilterChip(
                                label = "Favorites",
                                count = favTracks.size,
                                selected = !showHiddenDrawer && filterMode == MusicFilterMode.FAVORITES,
                                onClick = {
                                    showHiddenDrawer = false
                                    selectedMusicFolder = null
                                    selectedPlaylistId = null
                                    filterMode = MusicFilterMode.FAVORITES
                                },
                                leadingIcon = Icons.Filled.Star,
                                leadingIconTint = MxAmberLight,
                                testTag = "music_chip_favorites"
                            )
                        }
                        items(uiState.persisted.playlists, key = { it.id }) { pl ->
                            MxCountFilterChip(
                                label = pl.name,
                                count = null,
                                selected = !showHiddenDrawer && filterMode == MusicFilterMode.PLAYLIST && selectedPlaylistId == pl.id,
                                onClick = {
                                    showHiddenDrawer = false
                                    selectedMusicFolder = null
                                    selectedPlaylistId = pl.id
                                    filterMode = MusicFilterMode.PLAYLIST
                                },
                                leadingIcon = Icons.AutoMirrored.Filled.QueueMusic,
                                leadingIconTint = MxTextPrimary,
                                testTag = "music_chip_pl_${pl.id}"
                            )
                        }
                        item {
                            MxCountFilterChip(
                                label = "Tracks",
                                count = filteredTracks.size,
                                selected = !showHiddenDrawer && filterMode == MusicFilterMode.TRACKS,
                                onClick = {
                                    showHiddenDrawer = false
                                    selectedMusicFolder = null
                                    selectedPlaylistId = null
                                    filterMode = MusicFilterMode.TRACKS
                                },
                                testTag = "music_chip_tracks"
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Rounded Utility Bar: Hide <30s & Voice Notes + Hidden (N)
                    Surface(
                        color = MxSurface1,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, MxBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(8.dp)
                        ) {
                            val hideActive = uiState.persisted.hideShortAudio
                            Surface(
                                color = if (hideActive) Color(0xFF06261E) else MxSurface2,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (hideActive) MusicMintNeon.copy(alpha = 0.55f) else MxBorderStrong
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clickable(onClick = onToggleHideShortAudio)
                                    .testTag("hide_short_audio_pill")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VisibilityOff,
                                        contentDescription = null,
                                        tint = if (hideActive) Color(0xFF6EE7B7) else MxTextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Hide <30s & Voice Notes",
                                        color = if (hideActive) Color(0xFF6EE7B7) else MxTextSecondary,
                                        fontFamily = ManropeFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                color = if (showHiddenDrawer) MxAmber.copy(alpha = 0.16f) else MxSurface2,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (showHiddenDrawer) MxAmberLight.copy(alpha = 0.55f) else MxBorderStrong
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { showHiddenDrawer = !showHiddenDrawer }
                                    .testTag("hidden_audio_pill")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (showHiddenDrawer) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = null,
                                        tint = if (showHiddenDrawer) MxAmberLight else MxTextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Hidden ($hiddenCount)",
                                        color = if (showHiddenDrawer) MxAmberLight else MxTextPrimary,
                                        fontFamily = ManropeFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showFolderCards) {
                if (audioFolders.isEmpty()) {
                    item(key = "music_folders_empty") {
                        Surface(
                            color = MxSurface1,
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MxBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(MusicMintNeon.copy(alpha = 0.14f))
                                ) {
                                    Icon(Icons.Filled.Album, contentDescription = null, tint = MusicMintNeon, modifier = Modifier.size(26.dp))
                                }
                                Spacer(Modifier.height(12.dp))
                                Text("No music folders found", color = MxTextPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text("Try clearing search or un-hiding short audio clips.", color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else if (isGridView) {
                    val pairs = audioFolders.chunked(2)
                    items(pairs, key = { row -> row.joinToString("-") { it.name } }) { rowItems ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        ) {
                            rowItems.forEach { fg ->
                                MusicFolderGridTile(
                                    group = fg,
                                    onClick = { selectedMusicFolder = fg.name },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    items(audioFolders, key = { it.name }) { fg ->
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            MusicFolderCard(
                                group = fg,
                                onClick = { selectedMusicFolder = fg.name },
                                onHideFolder = { onToggleHideFolder(fg.name) }
                            )
                        }
                    }
                }
            } else if (visibleTracks.isEmpty()) {
                item(key = "music_tracks_empty") {
                    Surface(
                        color = MxSurface1,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MxBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(MusicMintNeon.copy(alpha = 0.14f))
                            ) {
                                Icon(
                                    imageVector = if (showHiddenDrawer) Icons.Filled.VisibilityOff else Icons.Filled.Album,
                                    contentDescription = null,
                                    tint = MusicMintNeon,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                if (showHiddenDrawer) "No hidden audio clips" else "No audio tracks match",
                                color = MxTextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (showHiddenDrawer) "Hidden tracks and voice notes will appear here." else "Adjust your search or switch filter chips.",
                                color = MxTextMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            } else {
                items(visibleTracks, key = { it.id }) { track ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        AudioTrackRow(
                            track = track,
                            isHiddenView = showHiddenDrawer,
                            onPlay = { onPlayTrack(track, queueIds) },
                            onQueueNext = { onAddToQueueNext(track) },
                            onToggleHide = { onToggleHideTrack(track.id) }
                        )
                    }
                }
            }
        }

        // Floating bottom-right Emerald-Cyan Music Resume Orb
        val audProgress = if (lastAudioItem != null && lastAudioItem.durationSec > 0) {
            (lastAudioItem.resumeSec / lastAudioItem.durationSec.toDouble()).toFloat().coerceIn(0.08f, 1f)
        } else 0.42f
        FloatingResumeOrb(
            progress = audProgress,
            primaryBright = Color(0xFF6EE7B7),
            primaryMid = MusicMintNeon,
            primaryDark = Color(0xFF047857),
            badgeIcon = Icons.Filled.Album,
            contentDescription = "Resume last song",
            testTag = "floating_resume_music_orb",
            onClick = onResumeLastSong,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 12.dp)
        )
    }
}

@Composable
private fun MusicFolderCard(
    group: FolderGroup,
    onClick: () -> Unit,
    onHideFolder: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("music_folder_${group.name}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                MediaThumbnail(
                    drawableResName = group.previewDrawableResName,
                    imageUrl = group.previewThumbnailUrl,
                    contentDescription = group.name,
                    isAudio = true,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(5.dp)
                        .size(21.dp)
                        .clip(CircleShape)
                        .background(Color(0xD8040B09))
                        .border(1.dp, MusicMintNeon.copy(alpha = 0.7f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Album,
                        contentDescription = null,
                        tint = MusicMintNeon,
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
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                val meta = listOfNotNull(
                    "${group.audioCount} tracks",
                    SubtitleParser.formatFileSize(group.totalSizeBytes),
                    SubtitleParser.formatDuration(group.totalDurationSec).takeIf { group.totalDurationSec > 0 }
                ).joinToString("  ·  ")
                Text(
                    text = meta,
                    color = MxTextSecondary,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Folder options", tint = MxTextMuted)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MxSurface2
                ) {
                    DropdownMenuItem(
                        text = { Text("Hide Folder from Music", color = MxAmberLight) },
                        leadingIcon = { Icon(Icons.Filled.VisibilityOff, contentDescription = null, tint = MxAmberLight) },
                        onClick = { menuOpen = false; onHideFolder() }
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicFolderGridTile(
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
            .testTag("music_folder_grid_${group.name}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            ) {
                MediaThumbnail(
                    drawableResName = group.previewDrawableResName,
                    imageUrl = group.previewThumbnailUrl,
                    contentDescription = group.name,
                    isAudio = true,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color(0xD8040B09))
                        .border(1.dp, MusicMintNeon.copy(alpha = 0.7f), CircleShape)
                ) {
                    Icon(Icons.Filled.Album, contentDescription = null, tint = MusicMintNeon, modifier = Modifier.size(14.dp))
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
                Text(
                    text = "${group.audioCount} tracks · ${SubtitleParser.formatFileSize(group.totalSizeBytes)}",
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

@Composable
private fun AudioTrackRow(
    track: MediaItem,
    isHiddenView: Boolean,
    onPlay: () -> Unit,
    onQueueNext: () -> Unit,
    onToggleHide: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .testTag("music_track_${track.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            MediaThumbnail(
                drawableResName = track.drawableResName,
                imageUrl = track.thumbnailUrl,
                contentDescription = track.title,
                isAudio = true,
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = MxTextPrimary,
                    fontFamily = ManropeFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(
                        track.artist?.takeIf { it.isNotBlank() },
                        track.codec.takeIf { it.isNotBlank() },
                        SubtitleParser.formatDuration(track.durationSec)
                    ).joinToString(" · "),
                    color = MxTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                color = MusicMintNeon.copy(alpha = 0.14f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = track.codec.ifBlank { "AUDIO" },
                    color = MusicMintNeon,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Track options", tint = MxTextSecondary)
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
                        text = { Text(if (isHiddenView) "Unhide Track" else "Hide from Music", color = MxAmber) },
                        leadingIcon = {
                            Icon(
                                imageVector = if (isHiddenView) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                contentDescription = null,
                                tint = MxAmber
                            )
                        },
                        onClick = { menuOpen = false; onToggleHide() }
                    )
                }
            }
        }
    }
}
