package com.mxstudio.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mxstudio.player.data.DownloadPhase
import com.mxstudio.player.data.MediaDownloadManager
import com.mxstudio.player.model.MovieCatalogItem
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.model.SeriesEpisodeOption
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.InlineTrailerPlayer
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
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
import com.mxstudio.player.ui.theme.OutfitFontFamily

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
    onSelectEpisode: (SeriesEpisodeOption) -> Unit,
    onFindEpisodeLinks: (SeriesEpisodeOption) -> Unit = onSelectEpisode,
    onCancelDownload: (String) -> Unit = {},
    onOpenMovie: (MovieCatalogItem) -> Unit = {}
) {
    BackHandler {
        if (uiState.inlineTrailer != null) {
            onCloseTrailer()
        } else {
            onBack()
        }
    }

    val listState = rememberLazyListState()
    var qualityFilter by remember { mutableStateOf("All") }
    var tamilOnlyFilter by remember { mutableStateOf(false) }
    var selectedSeason by remember(movie.id) {
        mutableIntStateOf(uiState.movieSeasons.firstOrNull() ?: 1)
    }
    LaunchedEffect(movie.id) {
        qualityFilter = "All"
        tamilOnlyFilter = false
        listState.scrollToItem(0)
    }
    LaunchedEffect(uiState.movieSeasons) {
        if (uiState.movieSeasons.isNotEmpty() && selectedSeason !in uiState.movieSeasons) {
            selectedSeason = uiState.movieSeasons.first()
        }
    }

    val seasonEpisodes = remember(uiState.movieEpisodes, selectedSeason) {
        uiState.movieEpisodes.filter { it.season == selectedSeason }
    }

    val filteredStreams = remember(
        uiState.movieStreams,
        seasonEpisodes,
        qualityFilter,
        tamilOnlyFilter,
        movie.isSeries,
        selectedSeason,
        uiState.selectedEpisodeId
    ) {
        val selectedEp = uiState.movieEpisodes.firstOrNull { it.id == uiState.selectedEpisodeId }
        val baseList = when {
            movie.isSeries && selectedEp != null && selectedEp.season == selectedSeason -> {
                if (selectedEp.streams.isNotEmpty()) {
                    selectedEp.streams
                } else {
                    uiState.movieStreams.filter { st ->
                        st.season == selectedEp.season && (
                            st.episode == null ||
                                (st.episode == selectedEp.episode && (st.episodeEnd == null || st.episodeEnd == selectedEp.episode)) ||
                                (st.episodeEnd != null && selectedEp.episode in st.episode..st.episodeEnd)
                            )
                    }
                }
            }
            movie.isSeries -> {
                val fromSeasonEps = seasonEpisodes.flatMap { it.streams }
                val seen = HashSet<String>()
                fromSeasonEps.filter { s ->
                    seen.add("${s.directUrl}|${s.pendingResolveUrl}|${s.infoHash}|${s.magnetUri}|${s.title}")
                }.ifEmpty { uiState.movieStreams }
            }
            else -> uiState.movieStreams
        }
        baseList.filter { st ->
            val dLow = st.directUrl?.lowercase().orEmpty()
            val pLow = st.pendingResolveUrl?.lowercase().orEmpty()
            val isDirectOk = !st.isTorrentFile && (
                (dLow.isNotBlank() && !dLow.startsWith("magnet:") && ".torrent" !in dLow &&
                    "attachment.php" !in dLow && "applications/core/interface/file" !in dLow) ||
                    (pLow.isNotBlank() && !pLow.startsWith("magnet:") && ".torrent" !in pLow &&
                        "attachment.php" !in pLow && "applications/core/interface/file" !in pLow)
                )
            val qOk = qualityFilter == "All" || st.qualityLabel.contains(qualityFilter, true)
            val lOk = !tamilOnlyFilter || st.isTamilOrDual || st.isPureTamil
            val sOk = if (movie.isSeries && (uiState.selectedEpisodeId == null || selectedEp?.season != selectedSeason) &&
                st.season != null && uiState.movieSeasons.size > 1
            ) {
                st.season == selectedSeason
            } else true
            isDirectOk && qOk && lOk && sOk
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 44.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Top Hero: Smooth Inline Trailer Stage OR Backdrop + Poster Artwork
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
                                    fontFamily = OutfitFontFamily,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(
                                        movie.releaseYear,
                                        movie.runtime,
                                        movie.imdbRating?.let { "★ $it" },
                                        activeTrailer.language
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
                            .height(332.dp)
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
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.52f),
                                            MxCanvas.copy(alpha = 0.45f),
                                            MxCanvas.copy(alpha = 0.88f),
                                            MxCanvas
                                        )
                                    )
                                )
                        )

                        // Safe Status Bar Overlay Controls
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .align(Alignment.TopCenter)
                        ) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("movie_detail_back")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.62f))
                                        .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                                }
                            }

                            uiState.movieTrailers.firstOrNull()?.let { firstTrailer ->
                                Surface(
                                    onClick = { onPlayTrailer(firstTrailer) },
                                    color = Color.Black.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.82f)),
                                    modifier = Modifier.testTag("movie_hero_play_trailer")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    ) {
                                        Icon(Icons.Filled.PlayCircle, contentDescription = null, tint = MxAmber, modifier = Modifier.size(19.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play Trailer", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Hero Poster + Title + Rich Metadata
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(108.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MxSurface2)
                                    .border(1.dp, MxAmber.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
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
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = if (movie.isSeries) MxCyan.copy(alpha = 0.2f) else MxAmber.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, (if (movie.isSeries) MxCyan else MxAmber).copy(alpha = 0.55f))
                                    ) {
                                        Text(
                                            text = if (movie.isSeries) "SERIES" else (movie.audioBadge ?: "TAMIL"),
                                            color = if (movie.isSeries) MxCyan else MxAmberLight,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    movie.imdbRating?.let { r ->
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.55f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Filled.Star, contentDescription = null, tint = MxAmber, modifier = Modifier.size(12.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Text(r, color = MxAmberLight, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = movie.name,
                                    color = Color.White,
                                    fontFamily = OutfitFontFamily,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    movie.releaseYear?.let { Text(it, color = MxTextSecondary, style = MaterialTheme.typography.bodySmall) }
                                    movie.runtime?.let { Text("· $it", color = MxTextSecondary, style = MaterialTheme.typography.bodySmall) }
                                }
                                if (movie.genres.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        movie.genres.take(4).forEach { g ->
                                            Surface(
                                                color = MxSurface2,
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, MxBorder)
                                            ) {
                                                Text(
                                                    text = g,
                                                    color = MxCyan,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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

            // Watch Now + Download CTA + Overview
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    fun isTorrentHref(u: String?): Boolean {
                        if (u.isNullOrBlank()) return false
                        val low = u.lowercase()
                        return low.startsWith("magnet:") || ".torrent" in low ||
                            "attachment.php" in low || "applications/core/interface/file" in low
                    }
                    fun isDirectInstantStream(s: MovieStreamOption): Boolean =
                        !s.isTorrentFile && !s.directUrl.isNullOrBlank() && !isTorrentHref(s.directUrl)
                    fun isDirectHostStream(s: MovieStreamOption): Boolean =
                        !s.isTorrentFile && !s.pendingResolveUrl.isNullOrBlank() && !isTorrentHref(s.pendingResolveUrl)

                    val primaryStream = filteredStreams.firstOrNull { isDirectInstantStream(it) }
                        ?: filteredStreams.firstOrNull { isDirectHostStream(it) }
                        ?: uiState.movieStreams.firstOrNull { isDirectInstantStream(it) }
                        ?: uiState.movieStreams.firstOrNull { isDirectHostStream(it) }
                    val primaryIsDirect = primaryStream != null &&
                        (isDirectInstantStream(primaryStream) || isDirectHostStream(primaryStream))
                    val primaryDlState = primaryStream?.let { uiState.activeDownloads[it.id] }
                    val isPrimaryDownloading = primaryDlState != null &&
                        (primaryDlState.phase == DownloadPhase.RESOLVING || primaryDlState.phase == DownloadPhase.DOWNLOADING)
                    val isPrimaryQueued = primaryStream != null &&
                        (primaryDlState?.phase == DownloadPhase.COMPLETED || primaryStream.id in uiState.queuedDownloadIds)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                if (primaryStream != null) {
                                    onPlayStream(primaryStream, uiState.movieStreams)
                                }
                            },
                            enabled = primaryStream != null && uiState.resolvingStreamId == null,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxSlateDark),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("movie_watch_now_btn")
                        ) {
                            if (uiState.resolvingStreamId != null) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MxSlateDark)
                                Spacer(Modifier.width(8.dp))
                                Text("Extracting Direct Stream...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (primaryStream != null) {
                                        "Watch Direct (${primaryStream.qualityLabel} · ${primaryStream.audioLabel})"
                                    } else if (uiState.movieDetailLoading) {
                                        "Scanning Direct Streams..."
                                    } else {
                                        "No Direct Streams Found"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (primaryIsDirect && primaryStream != null) {
                            FilledTonalIconButton(
                                onClick = {
                                    if (isPrimaryDownloading) {
                                        onCancelDownload(primaryStream.id)
                                    } else {
                                        onDownloadStream(primaryStream)
                                    }
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MxSurface2,
                                    contentColor = when {
                                        isPrimaryQueued -> MxEmerald
                                        primaryDlState?.phase == DownloadPhase.FAILED -> MxRose
                                        else -> MxCyan
                                    }
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("movie_primary_download_btn")
                            ) {
                                if (isPrimaryDownloading && primaryDlState != null) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (primaryDlState.phase == DownloadPhase.DOWNLOADING && primaryDlState.progressPercent > 0) {
                                            CircularProgressIndicator(
                                                progress = { (primaryDlState.progressPercent / 100f).coerceIn(0f, 1f) },
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MxCyan,
                                                trackColor = MxBorder
                                            )
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Cancel download",
                                                tint = MxTextPrimary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MxCyan
                                            )
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Cancel download",
                                                tint = MxTextPrimary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Icon(
                                        imageVector = if (isPrimaryQueued) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                        contentDescription = if (isPrimaryQueued) "Downloaded" else "Download movie"
                                    )
                                }
                            }
                        }
                    }

                    movie.description?.takeIf { it.isNotBlank() }?.let { desc ->
                        var synopsisExpanded by remember(movie.id) { mutableStateOf(false) }
                        Surface(
                            color = MxSurface1,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MxBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { synopsisExpanded = !synopsisExpanded }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = desc,
                                    color = MxTextSecondary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (desc.length > 140) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (synopsisExpanded) "Show less" else "Read more",
                                        color = MxAmberLight,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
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

            // Trailers Carousel
            if (uiState.movieTrailers.isNotEmpty()) {
                item {
                    val hasTamilTrailer = uiState.movieTrailers.any { it.language.equals("Tamil", true) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = uiState.strings.watchTrailer,
                                color = MxTextPrimary,
                                fontFamily = OutfitFontFamily,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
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
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.5.dp, if (isActiveInline) MxCyan else MxBorder),
                                    modifier = Modifier
                                        .width(220.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onPlayTrailer(tr) }
                                        .testTag("movie_trailer_${tr.id}")
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                        ) {
                                            AsyncImage(
                                                model = tr.thumbnailUrl,
                                                contentDescription = tr.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(Color.Black.copy(alpha = 0.22f))
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.Center)
                                                    .size(42.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .border(1.5.dp, if (isActiveInline) MxCyan else MxAmber, CircleShape),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = null,
                                                    tint = if (isActiveInline) MxCyan else MxAmber
                                                )
                                            }
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.76f),
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                            ) {
                                                Text(
                                                    text = if (isActiveInline) "PLAYING" else if (tr.language.equals("Tamil", true)) "TAMIL" else "ENG FALLBACK",
                                                    color = if (isActiveInline) MxAmber else if (tr.language.equals("Tamil", true)) MxEmerald else MxCyan,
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
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(10.dp)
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
                    val activeSeasonInfo = remember(uiState.movieSeasonDetails, selectedSeason, seasonEpisodes) {
                        uiState.movieSeasonDetails.firstOrNull { it.season == selectedSeason }
                    }
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Seasons & Episodes",
                                color = MxTextPrimary,
                                fontFamily = OutfitFontFamily,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val readyEps = activeSeasonInfo?.readyLinksCount ?: seasonEpisodes.count { it.linkCount > 0 }
                            val totalEps = activeSeasonInfo?.episodeCount ?: seasonEpisodes.size
                            Surface(
                                color = if (readyEps > 0) MxEmerald.copy(alpha = 0.14f) else MxSurface2,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, if (readyEps > 0) MxEmerald.copy(alpha = 0.45f) else MxBorder)
                            ) {
                                Text(
                                    text = if (readyEps > 0) "$readyEps/$totalEps Links Ready" else "$totalEps Episodes",
                                    color = if (readyEps > 0) MxEmerald else MxTextSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(uiState.movieSeasons) { s ->
                                val info = uiState.movieSeasonDetails.firstOrNull { it.season == s }
                                val baseLabel = info?.label ?: if (s <= 0) "Specials" else "Season $s"
                                val epCount = info?.episodeCount ?: uiState.movieEpisodes.count { it.season == s }
                                val suffix = buildString {
                                    if (epCount > 0) append(" · $epCount Ep${if (epCount > 1) "s" else ""}")
                                    if (info?.hasSeasonPack == true) append(" · Pack")
                                }
                                FilterChip(
                                    selected = selectedSeason == s,
                                    onClick = { selectedSeason = s },
                                    label = {
                                        Text(
                                            text = "$baseLabel$suffix",
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    },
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
                    val hasDirectLink = ep.hasDirectStream ||
                        !ep.stream.directUrl.isNullOrBlank() ||
                        !ep.stream.pendingResolveUrl.isNullOrBlank() ||
                        !ep.stream.fallbackOpenUrl.isNullOrBlank()
                    val epCode = "E${ep.episode.toString().padStart(2, '0')}"
                    Surface(
                        color = if (isSelectedEp) MxCyan.copy(alpha = 0.14f) else MxSurface1,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (isSelectedEp) MxCyan else MxBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = !uiState.episodeStreamsLoading && uiState.resolvingStreamId == null) {
                                onFindEpisodeLinks(ep)
                            }
                            .testTag("series_episode_${ep.id}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp)
                        ) {
                            Surface(
                                color = MxCyan.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = epCode,
                                    color = MxCyan,
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = ep.episodeTitle ?: ep.label,
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val attachSummary = when {
                                    ep.linkCount > 0 -> buildString {
                                        append("${ep.linkCount} Attachment${if (ep.linkCount > 1) "s" else ""}")
                                        if (ep.hasDirectStream && ep.hasTorrent) append(" (Direct + Torrent)")
                                        else if (ep.hasDirectStream) append(" (Direct)")
                                        else if (ep.hasTorrent) append(" (Torrent)")
                                    }
                                    hasDirectLink -> "Direct Match"
                                    else -> "Tap to Find Links"
                                }
                                Text(
                                    text = listOfNotNull(
                                        ep.qualityLabel,
                                        ep.audioLabel,
                                        ep.sizeLabel,
                                        attachSummary
                                    ).joinToString(" · "),
                                    color = if (ep.linkCount > 0 || hasDirectLink) MxEmerald else MxTextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            if (isEpLoading) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MxCyan
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = { onSelectEpisode(ep) },
                                    enabled = !uiState.episodeStreamsLoading && uiState.resolvingStreamId == null,
                                    modifier = Modifier.testTag("series_episode_play_${ep.id}")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play Episode", tint = MxAmber)
                                }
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
                            fontFamily = OutfitFontFamily,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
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
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf("All", "4K", "1080p", "720p")) { q ->
                            FilterChip(
                                selected = qualityFilter == q,
                                onClick = { qualityFilter = q },
                                label = { Text(q) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = MxAmberLight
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
                val dlState = uiState.activeDownloads[stream.id]
                val isDownloading = dlState != null &&
                    (dlState.phase == DownloadPhase.RESOLVING || dlState.phase == DownloadPhase.DOWNLOADING)
                val isDownloadCompleted = dlState?.phase == DownloadPhase.COMPLETED || stream.id in uiState.queuedDownloadIds
                val isDownloadFailed = dlState?.phase == DownloadPhase.FAILED
                val directLow = stream.directUrl?.lowercase().orEmpty()
                val pendingLow = stream.pendingResolveUrl?.lowercase().orEmpty()
                val isDirectInstant = !stream.isTorrentFile && directLow.isNotBlank() &&
                    !directLow.startsWith("magnet:") && ".torrent" !in directLow &&
                    "attachment.php" !in directLow && "applications/core/interface/file" !in directLow
                val isDirectHost = !stream.isTorrentFile && !isDirectInstant && pendingLow.isNotBlank() &&
                    !pendingLow.startsWith("magnet:") && ".torrent" !in pendingLow &&
                    "attachment.php" !in pendingLow && "applications/core/interface/file" !in pendingLow
                val isTorrentOnly = !isDirectInstant && !isDirectHost
                val badgeText = stream.attachmentTag ?: when {
                    isDirectInstant -> "Direct Stream"
                    isDirectHost -> "Direct Host"
                    else -> "Stream"
                }
                val epTag = remember(stream.season, stream.episode, stream.episodeEnd) {
                    val s = stream.season
                    val e1 = stream.episode
                    val e2 = stream.episodeEnd
                    when {
                        s != null && e1 != null && e2 != null && e2 > e1 ->
                            "S${s.toString().padStart(2, '0')} E${e1.toString().padStart(2, '0')}-${e2.toString().padStart(2, '0')}"
                        s != null && e1 != null ->
                            "S${s.toString().padStart(2, '0')}E${e1.toString().padStart(2, '0')}"
                        s != null -> "S${s.toString().padStart(2, '0')} Pack"
                        else -> null
                    }
                }
                val badgeColor = when {
                    isDirectInstant -> MxEmerald
                    isDirectHost -> MxCyan
                    else -> MxAmber
                }
                Surface(
                    color = MxSurface1,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            isResolving || isDownloading -> MxCyan
                            isDownloadFailed -> MxRose.copy(alpha = 0.6f)
                            else -> MxBorder
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = uiState.resolvingStreamId == null) {
                            onPlayStream(stream, uiState.movieStreams)
                        }
                        .testTag("movie_stream_${stream.id}")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = if (isDownloading || isDownloadFailed) 6.dp else 10.dp, end = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(badgeColor.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.HighQuality,
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stream.displayTitle,
                                    color = MxTextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = listOfNotNull(
                                        epTag,
                                        stream.providerName,
                                        stream.audioLabel,
                                        stream.sizeLabel,
                                        badgeText,
                                        if (stream.seeders > 0) "S:${stream.seeders}" else null
                                    ).joinToString(" · "),
                                    color = badgeColor,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!isTorrentOnly) {
                                IconButton(
                                    onClick = {
                                        if (isDownloading) onCancelDownload(stream.id)
                                        else onDownloadStream(stream)
                                    },
                                    modifier = Modifier.testTag("movie_download_${stream.id}")
                                ) {
                                    if (isDownloading && dlState != null) {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (dlState.phase == DownloadPhase.DOWNLOADING && dlState.progressPercent > 0) {
                                                CircularProgressIndicator(
                                                    progress = { (dlState.progressPercent / 100f).coerceIn(0f, 1f) },
                                                    modifier = Modifier.size(26.dp),
                                                    strokeWidth = 2.5.dp,
                                                    color = MxCyan,
                                                    trackColor = MxBorder
                                                )
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Cancel download",
                                                    tint = MxTextPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            } else {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(26.dp),
                                                    strokeWidth = 2.5.dp,
                                                    color = MxCyan
                                                )
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Cancel download",
                                                    tint = MxTextPrimary,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (isDownloadCompleted) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                            contentDescription = when {
                                                isDownloadCompleted -> "Downloaded to Downloads"
                                                isDownloadFailed -> "Retry download"
                                                else -> "Download video"
                                            },
                                            tint = when {
                                                isDownloadCompleted -> MxEmerald
                                                isDownloadFailed -> MxRose
                                                else -> MxAmber
                                            }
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

                        if (isDownloading && dlState != null) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                            ) {
                                if (dlState.phase == DownloadPhase.DOWNLOADING && dlState.progressPercent > 0) {
                                    LinearProgressIndicator(
                                        progress = { (dlState.progressPercent / 100f).coerceIn(0f, 1f) },
                                        color = MxCyan,
                                        trackColor = MxSurface2,
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = MxCyan,
                                        trackColor = MxSurface2,
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp))
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (dlState.phase == DownloadPhase.RESOLVING) {
                                            "Resolving direct link..."
                                        } else {
                                            buildString {
                                                append("Downloading ")
                                                if (dlState.progressPercent > 0) append("${dlState.progressPercent}% · ")
                                                append(MediaDownloadManager.formatBytes(dlState.bytesDownloaded))
                                                if (dlState.totalBytes > 0L) append(" / ${MediaDownloadManager.formatBytes(dlState.totalBytes)}")
                                            }
                                        },
                                        color = MxTextSecondary,
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    if (dlState.speedBps > 0L) {
                                        Text(
                                            text = "${MediaDownloadManager.formatBytes(dlState.speedBps)}/s",
                                            color = MxCyan,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    } else {
                                        Text(
                                            text = "Tap × to cancel",
                                            color = MxTextMuted,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        } else if (isDownloadFailed && dlState != null) {
                            Text(
                                text = "Download failed: ${dlState.errorMessage ?: "Tap download icon to retry"}",
                                color = MxRose,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                            )
                        }
                    }
                }
            }

            if (uiState.movieFranchiseItems.isNotEmpty()) {
                item(key = "franchise_section") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Parts & Collection",
                                    color = MxTextPrimary,
                                    fontFamily = OutfitFontFamily,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Sequels, prequels & other parts",
                                    color = MxTextMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Surface(
                                color = MxAmber.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = "${uiState.movieFranchiseItems.size} ${if (uiState.movieFranchiseItems.size == 1) "Part" else "Parts"}",
                                    color = MxAmberLight,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(uiState.movieFranchiseItems, key = { "fr_${it.id}" }) { item ->
                                RelatedMovieCard(
                                    item = item,
                                    highlightLabel = "Part",
                                    onClick = { onOpenMovie(item) }
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.movieRelatedByGenre.isNotEmpty()) {
                item(key = "related_genre_section") {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "More Like This",
                                    color = MxTextPrimary,
                                    fontFamily = OutfitFontFamily,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${uiState.movieRelatedByGenre.size} titles",
                                    color = MxTextMuted,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (uiState.movieRelatedGenres.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.horizontalScroll(rememberScrollState())
                                ) {
                                    uiState.movieRelatedGenres.forEach { genre ->
                                        Surface(
                                            color = MxCyan.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(999.dp),
                                            border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.35f))
                                        ) {
                                            Text(
                                                text = genre,
                                                color = MxCyan,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(uiState.movieRelatedByGenre, key = { "rg_${it.id}" }) { item ->
                                RelatedMovieCard(
                                    item = item,
                                    highlightLabel = null,
                                    onClick = { onOpenMovie(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RelatedMovieCard(
    item: MovieCatalogItem,
    highlightLabel: String?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(108.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("related_movie_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(MxSurface2)
                .border(
                    width = 1.dp,
                    color = if (highlightLabel != null) MxAmber.copy(alpha = 0.45f) else MxBorder,
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = item.posterUrl,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Movie,
                    contentDescription = item.name,
                    tint = MxTextMuted,
                    modifier = Modifier
                        .size(28.dp)
                        .align(Alignment.Center)
                )
            }
            if (highlightLabel != null) {
                Surface(
                    color = MxAmber,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = highlightLabel.uppercase(),
                        color = MxSlateDark,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            } else if (!item.imdbRating.isNullOrBlank() && item.imdbRating != "0" && item.imdbRating != "0.0") {
                Surface(
                    color = MxCanvas.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MxAmber,
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = item.imdbRating,
                            color = MxTextPrimary,
                            fontSize = 9.sp,
                            fontFamily = JetBrainsMonoFamily
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.name,
            color = MxTextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 14.sp
        )
        val subText = listOfNotNull(
            item.releaseYear?.takeIf { it.isNotBlank() },
            item.genres.firstOrNull()?.takeIf { highlightLabel == null }
                ?: if (item.isSeries) "Series" else null
        ).joinToString(" · ")
        if (subText.isNotEmpty()) {
            Text(
                text = subText,
                color = MxTextMuted,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
