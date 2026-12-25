package com.mxstudio.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mxstudio.player.model.MovieCatalogItem
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.model.SeriesEpisodeOption
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.InlineTrailerPlayer
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

@Composable
fun MovieDetailScreen(
    movie: MovieCatalogItem,
    uiState: MxUiState,
    onBack: () -> Unit,
    onPlayStream: (MovieStreamOption, List<MovieStreamOption>) -> Unit,
    onDownloadStream: (MovieStreamOption) -> Unit,
    onPlayTrailer: (MovieTrailerItem) -> Unit,
    onCloseTrailer: () -> Unit,
    onFallbackTrailerEmbed: () -> Unit,
    onSelectEpisode: (SeriesEpisodeOption) -> Unit
) {
    BackHandler { onBack() }

    var qualityFilter by remember { mutableStateOf("All") }
    var tamilOnlyFilter by remember { mutableStateOf(false) }
    var selectedSeason by remember(uiState.movieSeasons) {
        mutableIntStateOf(uiState.movieSeasons.firstOrNull() ?: 1)
    }

    val filteredStreams = remember(uiState.movieStreams, qualityFilter, tamilOnlyFilter) {
        uiState.movieStreams.filter { st ->
            val qOk = qualityFilter == "All" || st.qualityLabel.contains(qualityFilter, true)
            val lOk = !tamilOnlyFilter || st.isTamilOrDual || st.isPureTamil
            qOk && lOk
        }
    }

    val seasonEpisodes = remember(uiState.movieEpisodes, selectedSeason) {
        uiState.movieEpisodes.filter { it.season == selectedSeason }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
    ) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Top Hero: Inline Small Trailer Player OR Backdrop + Poster
            item {
                val activeTrailer = uiState.inlineTrailer
                if (activeTrailer != null) {
                    Column {
                        InlineTrailerPlayer(
                            trailer = activeTrailer,
                            streamResult = uiState.inlineTrailerStream,
                            loading = uiState.inlineTrailerLoading,
                            useEmbedFallback = uiState.inlineTrailerUseEmbedFallback,
                            onBack = onBack,
                            onClose = onCloseTrailer,
                            onFallbackEmbed = onFallbackTrailerEmbed,
                            posterUrl = movie.backgroundUrl ?: movie.posterUrl
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MxSurface1)
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = movie.name,
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(
                                        movie.releaseYear,
                                        movie.runtime,
                                        movie.imdbRating?.let { "★ $it" }
                                    ).joinToString(" · "),
                                    color = MxTextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                    ) {
                        val bg = movie.backgroundUrl ?: movie.posterUrl
                        if (!bg.isNullOrBlank()) {
                            AsyncImage(
                                model = bg,
                                contentDescription = movie.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.4f),
                                            MxCanvas.copy(alpha = 0.72f),
                                            MxCanvas
                                        )
                                    )
                                )
                        )
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .testTag("movie_detail_back")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        uiState.movieTrailers.firstOrNull()?.let { firstTrailer ->
                            Surface(
                                color = Color.Black.copy(alpha = 0.68f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.8f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .clickable { onPlayTrailer(firstTrailer) }
                                    .testTag("movie_hero_play_trailer")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = MxAmber, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play Trailer", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(104.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MxSurface2)
                            ) {
                                if (!movie.posterUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = movie.posterUrl,
                                        contentDescription = movie.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Filled.Movie, contentDescription = null, tint = MxAmber, modifier = Modifier.align(Alignment.Center))
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = movie.name,
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    movie.imdbRating?.let { r ->
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Filled.Star, contentDescription = null, tint = MxAmber, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(r, color = MxAmber, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    movie.releaseYear?.let { Text(it, color = MxTextSecondary, style = MaterialTheme.typography.bodySmall) }
                                    movie.runtime?.let { Text(it, color = MxTextSecondary, style = MaterialTheme.typography.bodySmall) }
                                }
                                Spacer(Modifier.height(6.dp))
                                if (movie.genres.isNotEmpty()) {
                                    Text(
                                        text = movie.genres.joinToString(" · "),
                                        color = MxCyan,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Watch Now + Download CTA + Overview
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    fun isTorrentHref(u: String?): Boolean {
                        if (u.isNullOrBlank()) return false
                        val low = u.lowercase()
                        return low.startsWith("magnet:") || ".torrent" in low ||
                            "attachment.php" in low || "applications/core/interface/file" in low
                    }
                    fun isDirectInstantStream(s: com.mxstudio.player.model.MovieStreamOption): Boolean =
                        !s.isTorrentFile && !s.directUrl.isNullOrBlank() && !isTorrentHref(s.directUrl)
                    fun isDirectHostStream(s: com.mxstudio.player.model.MovieStreamOption): Boolean =
                        !s.isTorrentFile && !s.pendingResolveUrl.isNullOrBlank() && !isTorrentHref(s.pendingResolveUrl)

                    val primaryStream = filteredStreams.firstOrNull { isDirectInstantStream(it) }
                        ?: filteredStreams.firstOrNull { isDirectHostStream(it) }
                        ?: uiState.movieStreams.firstOrNull { isDirectInstantStream(it) }
                        ?: uiState.movieStreams.firstOrNull { isDirectHostStream(it) }
                        ?: filteredStreams.firstOrNull()
                        ?: uiState.movieStreams.firstOrNull()
                    val primaryIsDirect = primaryStream != null &&
                        (isDirectInstantStream(primaryStream) || isDirectHostStream(primaryStream))
                    val primaryCanDownload = primaryIsDirect
                    val isPrimaryDownloading = primaryStream != null && uiState.downloadingStreamId == primaryStream.id
                    val isPrimaryQueued = primaryStream != null && primaryStream.id in uiState.queuedDownloadIds

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (primaryStream != null) {
                                    onPlayStream(primaryStream, uiState.movieStreams)
                                }
                            },
                            enabled = primaryStream != null && uiState.resolvingStreamId == null,
                            colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas),
                            modifier = Modifier.weight(1f).testTag("movie_watch_now_btn")
                        ) {
                            if (uiState.resolvingStreamId != null) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MxCanvas)
                                Spacer(Modifier.width(8.dp))
                                Text("Extracting Direct Stream...")
                            } else {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (primaryStream != null) {
                                        val prefix = if (primaryIsDirect) "Watch Direct" else "Stream Torrent"
                                        "$prefix (${primaryStream.qualityLabel} · ${primaryStream.audioLabel})"
                                    } else if (uiState.movieDetailLoading) {
                                        "Scanning Mirrors & Streams..."
                                    } else {
                                        "No Streams Found"
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (primaryCanDownload && primaryStream != null) {
                            FilledTonalIconButton(
                                onClick = { onDownloadStream(primaryStream) },
                                enabled = uiState.downloadingStreamId == null,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MxSurface2,
                                    contentColor = if (isPrimaryQueued) MxEmerald else MxCyan
                                ),
                                modifier = Modifier.testTag("movie_primary_download_btn")
                            ) {
                                if (isPrimaryDownloading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MxCyan)
                                } else {
                                    Icon(
                                        imageVector = if (isPrimaryQueued) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                        contentDescription = if (isPrimaryQueued) "Download queued" else "Download movie"
                                    )
                                }
                            }
                        }
                    }
                    movie.description?.takeIf { it.isNotBlank() }?.let { desc ->
                        Spacer(Modifier.height(10.dp))
                        Text(desc, color = MxTextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (uiState.movieDetailLoading) {
                item {
                    LinearProgressIndicator(
                        color = MxCyan,
                        trackColor = MxSurface2,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                }
            }

            // Trailers (Tamil Filter with English-Only Fallback)
            if (uiState.movieTrailers.isNotEmpty()) {
                item {
                    val hasTamilTrailer = uiState.movieTrailers.any { it.language.equals("Tamil", true) }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = uiState.strings.watchTrailer,
                                color = MxTextPrimary,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Surface(
                                color = if (hasTamilTrailer) MxEmerald.copy(alpha = 0.16f) else MxCyan.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (hasTamilTrailer) MxEmerald.copy(alpha = 0.55f) else MxCyan.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier.testTag("trailer_language_filter_badge")
                            ) {
                                Text(
                                    text = if (hasTamilTrailer) "Tamil Trailer Only" else "English Fallback",
                                    color = if (hasTamilTrailer) MxEmerald else MxCyan,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(uiState.movieTrailers, key = { it.id }) { tr ->
                                val isActiveInline = uiState.inlineTrailer?.id == tr.id
                                Surface(
                                    color = MxSurface1,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (isActiveInline) MxCyan else MxBorder),
                                    modifier = Modifier
                                        .width(210.dp)
                                        .clickable { onPlayTrailer(tr) }
                                        .testTag("movie_trailer_${tr.id}")
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(112.dp)
                                        ) {
                                            AsyncImage(
                                                model = tr.thumbnailUrl,
                                                contentDescription = tr.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MxAmber)
                                            }
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.72f),
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                            ) {
                                                Text(
                                                    text = if (tr.language.equals("Tamil", true)) "TAMIL" else "ENG FALLBACK",
                                                    color = if (tr.language.equals("Tamil", true)) MxEmerald else MxCyan,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = tr.title,
                                            color = MxTextPrimary,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Web Series Seasons & Episodes
            if (movie.isSeries && uiState.movieSeasons.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text("Episodes", color = MxTextPrimary, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(uiState.movieSeasons) { s ->
                                FilterChip(
                                    selected = selectedSeason == s,
                                    onClick = { selectedSeason = s },
                                    label = { Text("Season $s") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MxCyan.copy(alpha = 0.2f),
                                        selectedLabelColor = MxCyan
                                    )
                                )
                            }
                        }
                    }
                }
                items(seasonEpisodes, key = { it.id }) { ep ->
                    val isSelectedEp = uiState.selectedEpisodeId == ep.id
                    val isEpLoading = isSelectedEp && uiState.episodeStreamsLoading
                    val hasDirectLink = !ep.stream.directUrl.isNullOrBlank() ||
                        !ep.stream.pendingResolveUrl.isNullOrBlank() ||
                        !ep.stream.fallbackOpenUrl.isNullOrBlank()
                    Surface(
                        color = if (isSelectedEp) MxCyan.copy(alpha = 0.12f) else MxSurface1,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isSelectedEp) MxCyan else MxBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clickable(enabled = !uiState.episodeStreamsLoading && uiState.resolvingStreamId == null) {
                                onSelectEpisode(ep)
                            }
                            .testTag("series_episode_${ep.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                text = "E${ep.episode}",
                                color = MxCyan,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.width(42.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ep.episodeTitle ?: ep.label,
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(
                                        ep.qualityLabel,
                                        ep.audioLabel,
                                        ep.sizeLabel,
                                        if (hasDirectLink) "Direct Match" else "Tap to Find Links"
                                    ).joinToString(" · "),
                                    color = if (hasDirectLink) MxEmerald else MxTextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            if (isEpLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MxCyan
                                )
                            } else {
                                Icon(Icons.Filled.PlayArrow, contentDescription = "Find & Play Episode", tint = MxAmber)
                            }
                        }
                    }
                }
            }

            // Stream Links Filter + List
            item {
                val activeEp = remember(uiState.movieEpisodes, uiState.selectedEpisodeId) {
                    uiState.movieEpisodes.firstOrNull { it.id == uiState.selectedEpisodeId }
                }
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Available Stream Servers (${filteredStreams.size})",
                            color = MxTextPrimary,
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (activeEp != null) {
                            val sPad = activeEp.season.toString().padStart(2, '0')
                            val ePad = activeEp.episode.toString().padStart(2, '0')
                            Surface(
                                color = MxCyan.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "S${sPad}E${ePad}",
                                    color = MxCyan,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("All", "1080p", "720p")) { q ->
                            FilterChip(
                                selected = qualityFilter == q,
                                onClick = { qualityFilter = q },
                                label = { Text(q) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = MxAmber
                                )
                            )
                        }
                        item {
                            FilterChip(
                                selected = tamilOnlyFilter,
                                onClick = { tamilOnlyFilter = !tamilOnlyFilter },
                                label = { Text("Tamil Only") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxEmerald.copy(alpha = 0.2f),
                                    selectedLabelColor = MxEmerald
                                )
                            )
                        }
                    }
                }
            }

            items(filteredStreams, key = { it.id }) { stream ->
                val isResolving = uiState.resolvingStreamId == stream.id
                val isDownloading = uiState.downloadingStreamId == stream.id
                val isDownloadQueued = stream.id in uiState.queuedDownloadIds
                val directLow = stream.directUrl?.lowercase().orEmpty()
                val pendingLow = stream.pendingResolveUrl?.lowercase().orEmpty()
                val isDirectInstant = !stream.isTorrentFile && directLow.isNotBlank() &&
                    !directLow.startsWith("magnet:") && ".torrent" !in directLow &&
                    "attachment.php" !in directLow && "applications/core/interface/file" !in directLow
                val isDirectHost = !stream.isTorrentFile && !isDirectInstant && pendingLow.isNotBlank() &&
                    !pendingLow.startsWith("magnet:") && ".torrent" !in pendingLow &&
                    "attachment.php" !in pendingLow && "applications/core/interface/file" !in pendingLow
                val isTorrentOnly = !isDirectInstant && !isDirectHost
                val badgeText = when {
                    isDirectInstant -> "Direct Stream"
                    isDirectHost -> "Direct Host"
                    else -> "In-App Torrent"
                }
                val badgeColor = when {
                    isDirectInstant -> MxEmerald
                    isDirectHost -> MxCyan
                    else -> MxAmber
                }
                Surface(
                    color = MxSurface1,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, if (isResolving || isDownloading) MxAmber else MxBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clickable(enabled = uiState.resolvingStreamId == null) {
                            onPlayStream(stream, uiState.movieStreams)
                        }
                        .testTag("movie_stream_${stream.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                    ) {
                        Icon(
                            Icons.Filled.HighQuality,
                            contentDescription = null,
                            tint = badgeColor
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stream.displayTitle,
                                color = MxTextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = listOfNotNull(
                                    stream.providerName,
                                    stream.audioLabel,
                                    stream.sizeLabel,
                                    badgeText
                                ).joinToString(" · "),
                                color = badgeColor,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isTorrentOnly) {
                            IconButton(
                                onClick = { onDownloadStream(stream) },
                                enabled = uiState.downloadingStreamId == null,
                                modifier = Modifier.testTag("movie_download_${stream.id}")
                            ) {
                                if (isDownloading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MxCyan
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isDownloadQueued) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                        contentDescription = if (isDownloadQueued) "Queued in Downloads" else "Download direct link",
                                        tint = if (isDownloadQueued) MxEmerald else MxAmber
                                    )
                                }
                            }
                        }
                        if (isResolving) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(48.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MxCyan)
                            }
                        } else {
                            IconButton(
                                onClick = { onPlayStream(stream, uiState.movieStreams) },
                                enabled = uiState.resolvingStreamId == null
                            ) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = if (isTorrentOnly) "Stream Torrent" else "Stream",
                                    tint = badgeColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
