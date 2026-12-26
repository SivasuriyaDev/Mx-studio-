package com.mxstudio.player.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mxstudio.player.model.LiveTvChannel
import com.mxstudio.player.model.LiveTvPresets
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.MxPillSearchBar
import com.mxstudio.player.ui.components.MxStudioHeader
import com.mxstudio.player.ui.components.studioTopGlow
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.MxAmber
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

private val TV_CATEGORIES = listOf("All", "Favorites", "Recent", "Entertainment", "Movies", "Music", "News", "Kids", "Sports", "Devotional")
private val TV_QUALITIES = listOf("All", "4K", "1080p", "720p")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveTvScreen(
    uiState: MxUiState,
    onPlayChannel: (LiveTvChannel) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onRefresh: (Boolean, String?) -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("All") }
    var selectedQuality by rememberSaveable { mutableStateOf("All") }
    var tamilOnly by rememberSaveable { mutableStateOf(true) }
    var showSourceSheet by remember { mutableStateOf(false) }

    BackHandler(
        enabled = searchQuery.isNotBlank() ||
            selectedCategory != "All" ||
            selectedQuality != "All" ||
            !tamilOnly
    ) {
        when {
            searchQuery.isNotBlank() -> searchQuery = ""
            selectedQuality != "All" -> selectedQuality = "All"
            selectedCategory != "All" -> selectedCategory = "All"
            !tamilOnly -> tamilOnly = true
        }
    }

    val favSet = remember(uiState.persisted.liveTvFavoriteIds) {
        uiState.persisted.liveTvFavoriteIds.toSet()
    }

    val filteredChannels = remember(
        uiState.liveTvChannels,
        uiState.persisted.liveTvRecentChannels,
        favSet,
        searchQuery,
        selectedCategory,
        selectedQuality,
        tamilOnly
    ) {
        val base = when (selectedCategory) {
            "Recent" -> uiState.persisted.liveTvRecentChannels
            "Favorites" -> uiState.liveTvChannels.filter { it.id in favSet }
            else -> uiState.liveTvChannels
        }
        val langFiltered = if (tamilOnly && selectedCategory !in listOf("Recent", "Favorites")) {
            val tamilMatches = base.filter { ch ->
                ch.language.contains("tamil", true) ||
                    ch.group.contains("tamil", true) ||
                    ch.name.contains("tamil", true) ||
                    ch.name.contains("sun ", true) ||
                    ch.name.contains("vijay", true) ||
                    ch.name.contains("ktv", true) ||
                    ch.name.contains("jaya", true)
            }
            tamilMatches.ifEmpty { base }
        } else base

        val q = searchQuery.trim().lowercase()
        langFiltered.filter { ch ->
            val matchCat = selectedCategory in listOf("All", "Recent", "Favorites") ||
                ch.group.contains(selectedCategory, true) ||
                ch.name.contains(selectedCategory, true)
            val matchQual = selectedQuality == "All" ||
                (ch.quality?.contains(selectedQuality, true) == true)
            val matchQuery = q.isEmpty() ||
                ch.name.lowercase().contains(q) ||
                ch.group.lowercase().contains(q) ||
                ch.sourceLabel.orEmpty().lowercase().contains(q)
            matchCat && matchQual && matchQuery
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .studioTopGlow(MxCyan, strength = 0.14f)
    ) {
        item(key = "livetv_header") {
            Column(modifier = Modifier.fillMaxWidth()) {
                MxStudioHeader(
                    title = "Live TV",
                    eyebrow = "LIVE BROADCAST  ·  HLS / DASH",
                    subtitlePrefix = "${filteredChannels.size} channels",
                    subtitleHighlight = if (tamilOnly) "Tamil Live" else "All Global",
                    accentColor = MxCyan,
                    trailing = {
                        IconButton(
                            onClick = { showSourceSheet = true },
                            modifier = Modifier.testTag("livetv_sources_button")
                        ) {
                            Surface(
                                color = MxSurface2,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.35f)),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.SettingsInputAntenna,
                                        contentDescription = "Playlist sources",
                                        tint = MxCyan,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onRefresh(true, null) },
                            modifier = Modifier.testTag("livetv_refresh_button")
                        ) {
                            Surface(
                                color = MxSurface2,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.35f)),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = "Refresh channels",
                                        tint = MxAmber,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                )

                if (uiState.liveTvLoading) {
                    LinearProgressIndicator(
                        color = MxCyan,
                        trackColor = MxSurface2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

                MxPillSearchBar(
                    query = searchQuery,
                    placeholder = "Search TV channel, news, sports, cinema...",
                    onQueryChange = { searchQuery = it },
                    testTag = "livetv_search_input",
                    accentColor = MxCyan
                )

                Spacer(Modifier.height(8.dp))

                // Language + Quality Filter Row
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = tamilOnly,
                            onClick = { tamilOnly = true },
                            label = { Text("Tamil") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                selectedLabelColor = MxAmber
                            )
                        )
                    }
                    item {
                        FilterChip(
                            selected = !tamilOnly,
                            onClick = { tamilOnly = false },
                            label = { Text("All India & Global") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxCyan.copy(alpha = 0.2f),
                                selectedLabelColor = MxCyan
                            )
                        )
                    }
                    items(TV_QUALITIES) { q ->
                        FilterChip(
                            selected = selectedQuality == q,
                            onClick = { selectedQuality = q },
                            label = { Text(if (q == "All") "Any HD" else q) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxEmerald.copy(alpha = 0.18f),
                                selectedLabelColor = MxEmerald
                            )
                        )
                    }
                }

                // Category Tabs
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(TV_CATEGORIES) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxAmber.copy(alpha = 0.22f),
                                selectedLabelColor = MxAmber
                            )
                        )
                    }
                }
            }
        }

        if (filteredChannels.isEmpty()) {
            item(key = "livetv_empty") {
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
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MxCyan.copy(alpha = 0.14f))
                        ) {
                            Icon(Icons.Filled.LiveTv, contentDescription = null, tint = MxCyan, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("No live channels found", color = MxTextPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("Try switching language, quality, or search query.", color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            items(filteredChannels, key = { it.id }) { ch ->
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    LiveTvChannelRow(
                        channel = ch,
                        isFavorite = ch.id in favSet,
                        onPlay = { onPlayChannel(ch) },
                        onToggleFavorite = { onToggleFavorite(ch.id) }
                    )
                }
            }
        }
    }

    if (showSourceSheet) {
        var customUrl by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            containerColor = MxSurface1
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text("IPTV Playlist Sources", color = MxTextPrimary, style = MaterialTheme.typography.titleMedium)
                LiveTvPresets.ALL.forEach { preset ->
                    val active = uiState.persisted.liveTvPlaylistUrl == preset.url
                    Surface(
                        color = if (active) MxAmber.copy(alpha = 0.16f) else MxSurface2,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (active) MxAmber else MxBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSourceSheet = false
                                onRefresh(true, preset.url)
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(preset.label, color = if (active) MxAmber else MxTextPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(preset.description, color = MxTextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("Custom M3U / JSON / GitHub URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (customUrl.isNotBlank()) {
                            showSourceSheet = false
                            onRefresh(true, customUrl.trim())
                        }
                    },
                    enabled = customUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = MxCyan, contentColor = MxCanvas),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Load Custom Playlist")
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun LiveTvChannelRow(
    channel: LiveTvChannel,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .testTag("livetv_channel_${channel.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (!channel.logoUrl.isNullOrBlank()) Color(0xFFF3F6FB) else MxSurface2)
                    .border(1.dp, MxBorderStrong, RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (!channel.logoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = channel.logoUrl,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp)
                    )
                } else {
                    Icon(Icons.Filled.LiveTv, contentDescription = channel.name, tint = MxCyan, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    color = MxTextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MxRose.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, MxRose.copy(alpha = 0.4f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(MxRose)
                            )
                            Text(
                                text = channel.quality ?: "LIVE",
                                color = MxTextPrimary,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Text(
                        text = listOfNotNull(channel.group, channel.sourceLabel).joinToString(" · "),
                        color = MxTextMuted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (isFavorite) "Remove favorite" else "Add favorite",
                    tint = if (isFavorite) MxAmber else MxTextMuted
                )
            }
            IconButton(onClick = onPlay) {
                Surface(
                    color = MxCyan.copy(alpha = 0.14f),
                    shape = CircleShape,
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Watch ${channel.name}", tint = MxCyan, modifier = Modifier.size(19.dp))
                    }
                }
            }
        }
    }
}
