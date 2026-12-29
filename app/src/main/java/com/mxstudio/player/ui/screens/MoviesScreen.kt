package com.mxstudio.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.mxstudio.player.model.MovieCatalogItem
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.MovieArtworkImage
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
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxSlateDark
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.OutfitFontFamily
import kotlinx.coroutines.delay

private data class DiscoverQuickFilter(
    val id: String,
    val label: String,
    val category: String = "all",
    val decade: String = "all",
    val genre: String = "all",
    val minRating: Double = 0.0,
    val sort: String = "newest"
)

private val DISCOVER_QUICK_FILTERS = listOf(
    DiscoverQuickFilter("all", "All OTT"),
    DiscoverQuickFilter("daily", "Daily New", category = "daily"),
    DiscoverQuickFilter("tamil_movie", "Tamil Movies", category = "tamil_movie"),
    DiscoverQuickFilter("tamil_series", "Tamil Series", category = "tamil_series"),
    DiscoverQuickFilter("dubbed_movie", "Dubbed", category = "dubbed_movie"),
    DiscoverQuickFilter("action", "Action", genre = "Action"),
    DiscoverQuickFilter("thriller", "Thriller", genre = "Thriller"),
    DiscoverQuickFilter("comedy", "Comedy", genre = "Comedy"),
    DiscoverQuickFilter("romance", "Romance", genre = "Romance"),
    DiscoverQuickFilter("horror", "Horror", genre = "Horror"),
    DiscoverQuickFilter("scifi", "Sci-Fi", genre = "Sci-Fi"),
    DiscoverQuickFilter("top_rated", "Top 8+ ★", minRating = 8.0, sort = "rating"),
    DiscoverQuickFilter("retro", "Retro 80s–90s", decade = "1990s", sort = "rating")
)

private val DB_CATEGORIES = listOf(
    "all" to "All",
    "tamil_movie" to "Tamil Movies",
    "tamil_series" to "Tamil Series",
    "dubbed_movie" to "Dubbed",
    "dubbed_series" to "Dubbed Series",
    "daily" to "Daily"
)
private val DB_DECADES = listOf("all" to "All Years", "2020s" to "2020s", "2010s" to "2010s", "2000s" to "2000s", "1990s" to "1990s", "1980s" to "1980s")
private val DB_GENRES = listOf("all" to "All Genres", "Action" to "Action", "Thriller" to "Thriller", "Drama" to "Drama", "Comedy" to "Comedy", "Romance" to "Romance", "Crime" to "Crime", "Horror" to "Horror", "Sci-Fi" to "Sci-Fi", "Fantasy" to "Fantasy")
private val DB_RATINGS = listOf(0.0 to "Any ★", 7.0 to "7.0+ ★", 8.0 to "8.0+ ★")
private val DB_SORTS = listOf("newest" to "Newest", "rating" to "Top Rated", "title" to "A–Z", "oldest" to "Classic")

@Composable
fun MoviesScreen(
    uiState: MxUiState,
    onOpenMovie: (MovieCatalogItem) -> Unit,
    onSearchMovies: (String) -> Unit,
    onSyncDaily: () -> Unit,
    onQueryDatabase: (category: String, decade: String, genre: String, minRating: Double, sort: String, query: String, page: Int) -> Unit
) {
    var explorerMode by rememberSaveable { mutableStateOf(false) }
    var activeDiscoverFilterId by rememberSaveable { mutableStateOf("all") }

    var dbCategory by rememberSaveable { mutableStateOf("all") }
    var dbDecade by rememberSaveable { mutableStateOf("all") }
    var dbGenre by rememberSaveable { mutableStateOf("all") }
    var dbMinRating by rememberSaveable { mutableDoubleStateOf(0.0) }
    var dbSort by rememberSaveable { mutableStateOf("newest") }
    var dbPage by rememberSaveable { mutableIntStateOf(1) }
    var dbFiltersExpanded by rememberSaveable { mutableStateOf(false) }

    val activeQuickFilter = remember(activeDiscoverFilterId) {
        DISCOVER_QUICK_FILTERS.firstOrNull { it.id == activeDiscoverFilterId } ?: DISCOVER_QUICK_FILTERS.first()
    }
    val isDiscoverFiltered = !explorerMode && activeDiscoverFilterId != "all"
    val activeDbFilterCount = remember(dbCategory, dbDecade, dbGenre, dbMinRating, dbSort) {
        var c = 0
        if (dbCategory != "all") c++
        if (dbDecade != "all") c++
        if (dbGenre != "all") c++
        if (dbMinRating > 0.0) c++
        if (dbSort != "newest") c++
        c
    }

    BackHandler(
        enabled = dbFiltersExpanded ||
            uiState.movieSearchQuery.isNotBlank() ||
            isDiscoverFiltered ||
            explorerMode
    ) {
        when {
            dbFiltersExpanded -> dbFiltersExpanded = false
            uiState.movieSearchQuery.isNotBlank() -> {
                onSearchMovies("")
                if (explorerMode || isDiscoverFiltered) {
                    dbPage = 1
                    onQueryDatabase(
                        if (isDiscoverFiltered) activeQuickFilter.category else dbCategory,
                        if (isDiscoverFiltered) activeQuickFilter.decade else dbDecade,
                        if (isDiscoverFiltered) activeQuickFilter.genre else dbGenre,
                        if (isDiscoverFiltered) activeQuickFilter.minRating else dbMinRating,
                        if (isDiscoverFiltered && dbSort == "newest" && activeQuickFilter.sort != "newest") activeQuickFilter.sort else dbSort,
                        "",
                        1
                    )
                }
            }
            (explorerMode || isDiscoverFiltered) && dbPage > 1 -> dbPage = 1
            isDiscoverFiltered -> {
                activeDiscoverFilterId = "all"
                dbSort = "newest"
                dbPage = 1
            }
            explorerMode && activeDbFilterCount > 0 -> {
                dbCategory = "all"
                dbDecade = "all"
                dbGenre = "all"
                dbMinRating = 0.0
                dbSort = "newest"
                dbPage = 1
            }
            explorerMode -> {
                explorerMode = false
                dbPage = 1
            }
        }
    }

    LaunchedEffect(explorerMode, dbCategory, dbDecade, dbGenre, dbMinRating, dbSort, dbPage) {
        if (explorerMode) {
            onQueryDatabase(dbCategory, dbDecade, dbGenre, dbMinRating, dbSort, uiState.movieSearchQuery, dbPage)
        }
    }

    LaunchedEffect(isDiscoverFiltered, activeDiscoverFilterId, dbSort, dbPage) {
        if (isDiscoverFiltered) {
            onQueryDatabase(
                activeQuickFilter.category,
                activeQuickFilter.decade,
                activeQuickFilter.genre,
                activeQuickFilter.minRating,
                if (dbSort == "newest" && activeQuickFilter.sort != "newest") activeQuickFilter.sort else dbSort,
                uiState.movieSearchQuery,
                dbPage
            )
        }
    }

    val continueMovies = remember(uiState.persisted.movieProgressMap) {
        uiState.persisted.movieProgressMap.values
            .sortedByDescending { it.updatedAt }
            .take(10)
            .map { rec ->
                MovieCatalogItem(
                    id = rec.movieId,
                    name = rec.title,
                    posterUrl = rec.posterUrl,
                    releaseYear = rec.releaseYear,
                    isSeries = rec.isSeries,
                    resumeSec = rec.resumeSec,
                    durationSec = rec.durationSec,
                    progressPercent = rec.progressPercent
                )
            }
    }

    fun jumpToCategory(
        cat: String = "all",
        dec: String = "all",
        gen: String = "all",
        minR: Double = 0.0,
        sort: String = "newest"
    ) {
        dbCategory = cat
        dbDecade = dec
        dbGenre = gen
        dbMinRating = minR
        dbSort = sort
        dbPage = 1
        explorerMode = true
    }

    @Composable
    fun MoviesHeaderBlock() {
        Column(modifier = Modifier.fillMaxWidth()) {
            val stats = uiState.moviesHome?.stats
            val subPrefix = if (stats != null && stats.total > 0) {
                "${stats.total} Titles · ${stats.tamilMovies} Tamil"
            } else {
                "Loading cinema catalog..."
            }
            val subHighlight = if (stats != null && stats.total > 0) {
                "${stats.tamilSeries + stats.dubbedSeries} Series"
            } else null
            MxStudioHeader(
                title = "Movies & Series",
                eyebrow = "MX STUDIO  ·  CINEMA OTT",
                subtitlePrefix = subPrefix,
                subtitleHighlight = subHighlight,
                accentColor = MxAmberLight,
                trailing = {
                    IconButton(
                        onClick = onSyncDaily,
                        enabled = !uiState.moviesSyncing,
                        modifier = Modifier.testTag("movies_sync_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MxSurface2)
                                .border(1.dp, MxAmber.copy(alpha = 0.35f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (uiState.moviesSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MxAmber)
                            } else {
                                Icon(Icons.Filled.Sync, contentDescription = "Sync daily releases", tint = MxAmberLight, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            )

            // Mode Switcher & Collapsible Filters Toggle
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)
            ) {
                item {
                    FilterChip(
                        selected = !explorerMode,
                        onClick = {
                            explorerMode = false
                            dbPage = 1
                        },
                        label = {
                            Text(
                                "Discover OTT",
                                fontWeight = if (!explorerMode) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MxAmber.copy(alpha = 0.22f),
                            selectedLabelColor = MxAmberLight
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = !explorerMode,
                            borderColor = MxBorder,
                            selectedBorderColor = MxAmber.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier.testTag("movies_discover_tab")
                    )
                }
                item {
                    FilterChip(
                        selected = explorerMode,
                        onClick = {
                            explorerMode = true
                            dbPage = 1
                        },
                        label = {
                            Text(
                                "Database",
                                fontWeight = if (explorerMode) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MxCyan.copy(alpha = 0.2f),
                            selectedLabelColor = MxCyan
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = explorerMode,
                            borderColor = MxBorder,
                            selectedBorderColor = MxCyan.copy(alpha = 0.65f)
                        ),
                        modifier = Modifier.testTag("movies_explorer_tab")
                    )
                }
                if (explorerMode) {
                    item {
                        FilterChip(
                            selected = dbFiltersExpanded || activeDbFilterCount > 0,
                            onClick = { dbFiltersExpanded = !dbFiltersExpanded },
                            leadingIcon = {
                                Icon(Icons.Filled.FilterList, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = {
                                Text(
                                    if (activeDbFilterCount > 0) "Filters ($activeDbFilterCount)" else "Filters",
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                selectedLabelColor = MxAmberLight,
                                selectedLeadingIconColor = MxAmberLight
                            ),
                            modifier = Modifier.testTag("db_filters_toggle_btn")
                        )
                    }
                    if (activeDbFilterCount > 0) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    dbCategory = "all"
                                    dbDecade = "all"
                                    dbGenre = "all"
                                    dbMinRating = 0.0
                                    dbSort = "newest"
                                    dbPage = 1
                                },
                                label = { Text("Reset") },
                                modifier = Modifier.testTag("db_filters_reset_btn")
                            )
                        }
                    }
                }
            }

            // Compact Search Field (scrolls cleanly with page)
            val effectiveDiscoverSort = if (isDiscoverFiltered && dbSort == "newest" && activeQuickFilter.sort != "newest") {
                activeQuickFilter.sort
            } else dbSort
            OutlinedTextField(
                value = uiState.movieSearchQuery,
                onValueChange = {
                    onSearchMovies(it)
                    if (explorerMode || isDiscoverFiltered) {
                        dbPage = 1
                        onQueryDatabase(
                            if (isDiscoverFiltered) activeQuickFilter.category else dbCategory,
                            if (isDiscoverFiltered) activeQuickFilter.decade else dbDecade,
                            if (isDiscoverFiltered) activeQuickFilter.genre else dbGenre,
                            if (isDiscoverFiltered) activeQuickFilter.minRating else dbMinRating,
                            effectiveDiscoverSort,
                            it,
                            1
                        )
                    }
                },
                placeholder = { Text("Search movies, series, IMDb titles...", color = MxTextMuted) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MxAmber) },
                trailingIcon = {
                    if (uiState.movieSearchQuery.isNotEmpty()) {
                        IconButton(onClick = {
                            onSearchMovies("")
                            if (explorerMode || isDiscoverFiltered) {
                                dbPage = 1
                                onQueryDatabase(
                                    if (isDiscoverFiltered) activeQuickFilter.category else dbCategory,
                                    if (isDiscoverFiltered) activeQuickFilter.decade else dbDecade,
                                    if (isDiscoverFiltered) activeQuickFilter.genre else dbGenre,
                                    if (isDiscoverFiltered) activeQuickFilter.minRating else dbMinRating,
                                    effectiveDiscoverSort,
                                    "",
                                    1
                                )
                            }
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = MxTextMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MxSurface1,
                    unfocusedContainerColor = MxSurface1,
                    focusedBorderColor = MxAmber.copy(alpha = 0.7f),
                    unfocusedBorderColor = MxBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("movies_search_input")
            )

            // Quick Category Strip in Discover mode
            if (!explorerMode && uiState.movieSearchQuery.trim().length < 2) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(DISCOVER_QUICK_FILTERS, key = { it.id }) { qf ->
                        val selected = activeDiscoverFilterId == qf.id
                        FilterChip(
                            selected = selected,
                            onClick = {
                                activeDiscoverFilterId = qf.id
                                dbPage = 1
                                dbSort = qf.sort
                            },
                            label = {
                                Text(
                                    qf.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxAmber.copy(alpha = 0.22f),
                                selectedLabelColor = MxAmberLight
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = MxBorder,
                                selectedBorderColor = MxAmber.copy(alpha = 0.6f)
                            ),
                            modifier = Modifier.testTag("discover_cat_${qf.id}")
                        )
                    }
                }
            }

            // Collapsible Database Filters (scrolls with movies even when expanded!)
            if (explorerMode && dbFiltersExpanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(bottom = 4.dp)
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(DB_CATEGORIES) { (wire, label) ->
                            FilterChip(
                                selected = dbCategory == wire,
                                onClick = { dbCategory = wire; dbPage = 1 },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = MxAmberLight
                                )
                            )
                        }
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(DB_GENRES) { (wire, label) ->
                            FilterChip(
                                selected = dbGenre == wire,
                                onClick = { dbGenre = wire; dbPage = 1 },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxCyan.copy(alpha = 0.18f),
                                    selectedLabelColor = MxCyan
                                )
                            )
                        }
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(DB_DECADES) { (wire, label) ->
                            FilterChip(
                                selected = dbDecade == wire,
                                onClick = { dbDecade = wire; dbPage = 1 },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxSurface2,
                                    selectedLabelColor = MxTextPrimary
                                )
                            )
                        }
                        items(DB_RATINGS) { (ratingVal, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(dbMinRating - ratingVal) < 0.1,
                                onClick = { dbMinRating = ratingVal; dbPage = 1 },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                    selectedLabelColor = MxAmberLight
                                )
                            )
                        }
                        items(DB_SORTS) { (wire, label) ->
                            FilterChip(
                                selected = dbSort == wire,
                                onClick = { dbSort = wire; dbPage = 1 },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MxEmerald.copy(alpha = 0.18f),
                                    selectedLabelColor = MxEmerald
                                )
                            )
                        }
                    }
                }
            }

            if (isDiscoverFiltered) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(DB_SORTS) { (wire, label) ->
                        FilterChip(
                            selected = dbSort == wire,
                            onClick = { dbSort = wire; dbPage = 1 },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxEmerald.copy(alpha = 0.18f),
                                selectedLabelColor = MxEmerald
                            )
                        )
                    }
                }
            }

            if (uiState.moviesLoading || uiState.movieSearching || uiState.dbQueryLoading) {
                LinearProgressIndicator(
                    color = MxAmber,
                    trackColor = MxSurface2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .studioTopGlow(Color(0xFFFB7185), strength = 0.12f)
    ) {
        when {
            !explorerMode && uiState.movieSearchQuery.trim().length >= 2 -> {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "search_header") {
                        MoviesHeaderBlock()
                    }
                    if (uiState.movieSearchResults.isEmpty() && !uiState.movieSearching) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "search_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp, horizontal = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("No movies matched \"${uiState.movieSearchQuery}\"", color = MxTextMuted)
                            }
                        }
                    } else {
                        items(uiState.movieSearchResults, key = { it.id }) { movie ->
                            MoviePosterCard(
                                movie = movie,
                                onClick = { onOpenMovie(movie) },
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                }
            }

            isDiscoverFiltered || explorerMode -> {
                val dbRes = uiState.dbQueryResult
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "db_header") {
                        MoviesHeaderBlock()
                    }
                    if (dbRes != null) {
                        if (dbRes.items.isEmpty() && !uiState.dbQueryLoading) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "db_empty") {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp, horizontal = 16.dp)
                                ) {
                                    Text(
                                        if (explorerMode) "No matching titles found" else "No titles found in ${activeQuickFilter.label}",
                                        color = MxTextMuted
                                    )
                                    if (explorerMode) {
                                        OutlinedButton(onClick = {
                                            dbCategory = "all"
                                            dbDecade = "all"
                                            dbGenre = "all"
                                            dbMinRating = 0.0
                                            dbSort = "newest"
                                            dbPage = 1
                                        }) {
                                            Text("Reset Filters")
                                        }
                                    }
                                }
                            }
                        } else {
                            items(dbRes.items, key = { it.id }) { movie ->
                                MoviePosterCard(
                                    movie = movie,
                                    onClick = { onOpenMovie(movie) },
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                            item(span = { GridItemSpan(maxLineSpan) }, key = "db_pagination") {
                                PaginationFooter(
                                    page = dbRes.page,
                                    totalPages = maxOf(1, dbRes.totalPages),
                                    totalItems = dbRes.total,
                                    hasMore = dbRes.hasMore,
                                    onPrev = { if (dbPage > 1) dbPage-- },
                                    onNext = { if (dbRes.hasMore) dbPage++ }
                                )
                            }
                        }
                    }
                }
            }

            else -> {
                val home = uiState.moviesHome
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "home_header") {
                        MoviesHeaderBlock()
                    }

                    // Swipeable Hero Spotlight Carousel
                    val banners = home?.heroBanners.orEmpty().take(6)
                    if (banners.isNotEmpty()) {
                        item(key = "hero_carousel") {
                            HeroSpotlightCarousel(
                                banners = banners,
                                onOpenMovie = onOpenMovie
                            )
                        }
                    }

                    // Continue Watching Movies
                    if (continueMovies.isNotEmpty()) {
                        item(key = "continue_movies") {
                            MovieSectionRow(
                                title = "Continue Watching",
                                subtitle = "Pick up right where you paused",
                                badgeText = "${continueMovies.size}",
                                movies = continueMovies,
                                onOpenMovie = onOpenMovie,
                                onSeeAll = null
                            )
                        }
                    }

                    // Dynamic Category Sections with See-All Explorer shortcuts
                    if (home != null) {
                        items(home.sections, key = { it.id }) { sec ->
                            if (sec.movies.isNotEmpty()) {
                                val seeAllAction: (() -> Unit)? = when (sec.id) {
                                    "db_daily" -> ({ jumpToCategory(cat = "daily") })
                                    "db_tamil" -> ({ jumpToCategory(cat = "tamil_movie") })
                                    "db_series" -> ({ jumpToCategory(cat = "tamil_series") })
                                    "db_dubbed" -> ({ jumpToCategory(cat = "dubbed_movie") })
                                    "db_dubbed_series" -> ({ jumpToCategory(cat = "dubbed_series") })
                                    "db_action" -> ({ jumpToCategory(gen = "Action") })
                                    "db_thriller" -> ({ jumpToCategory(gen = "Thriller") })
                                    "db_romance_comedy" -> ({ jumpToCategory(gen = "Romance") })
                                    "db_top_rated" -> ({ jumpToCategory(minR = 7.5, sort = "rating") })
                                    "db_retro" -> ({ jumpToCategory(dec = "1990s", sort = "rating") })
                                    else -> null
                                }
                                MovieSectionRow(
                                    title = sec.title,
                                    subtitle = sec.subtitle,
                                    badgeText = sec.sourceTag,
                                    movies = sec.movies,
                                    onOpenMovie = onOpenMovie,
                                    onSeeAll = seeAllAction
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
private fun HeroSpotlightCarousel(
    banners: List<MovieCatalogItem>,
    onOpenMovie: (MovieCatalogItem) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { banners.size })

    LaunchedEffect(banners.size) {
        if (banners.size > 1) {
            while (true) {
                delay(5200L)
                if (!pagerState.isScrollInProgress) {
                    val next = (pagerState.currentPage + 1) % banners.size
                    pagerState.animateScrollToPage(next)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { pageIdx ->
            val movie = banners[pageIdx]
            HeroBannerCard(
                movie = movie,
                onClick = { onOpenMovie(movie) },
                modifier = if (pageIdx == 0) Modifier.testTag("movies_hero_banner") else Modifier
            )
        }

        if (banners.size > 1) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                repeat(banners.size) { idx ->
                    val active = idx == pagerState.currentPage
                    val dotW by animateDpAsState(
                        targetValue = if (active) 22.dp else 6.dp,
                        animationSpec = spring(stiffness = 450f),
                        label = "hero_dot_w"
                    )
                    val dotColor by animateColorAsState(
                        targetValue = if (active) MxAmberLight else MxBorderStrong,
                        label = "hero_dot_c"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(5.dp)
                            .width(dotW)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    movie: MovieCatalogItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.28f)),
        color = MxSurface1,
        modifier = modifier
            .fillMaxWidth()
            .height(224.dp)
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            MovieArtworkImage(
                primaryUrl = movie.backgroundUrl ?: movie.posterUrl,
                fallbackUrl = movie.posterUrl,
                imdbId = movie.imdbId ?: movie.id.takeIf { it.startsWith("tt") },
                title = movie.name,
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                isBackdrop = true,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.14f),
                                Color.Black.copy(alpha = 0.56f),
                                Color(0xF0090B0E)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(color = MxAmber, shape = CircleShape) {
                        Text(
                            text = movie.qualityBadge ?: "FEATURED",
                            color = MxSlateDark,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                    movie.imdbRating?.let { r ->
                        Surface(
                            color = Color.Black.copy(alpha = 0.6f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "★ $r",
                                color = MxAmberLight,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    movie.releaseYear?.let { y ->
                        Text(y, color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                    }
                    movie.audioBadge?.let { aud ->
                        Text(aud, color = MxCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = movie.name,
                    color = Color.White,
                    fontFamily = OutfitFontFamily,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                movie.genres.take(3).takeIf { it.isNotEmpty() }?.let { gs ->
                    Text(
                        text = gs.joinToString(" · "),
                        color = MxTextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxSlateDark),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Explore & Stream", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun MovieSectionRow(
    title: String,
    subtitle: String?,
    badgeText: String?,
    movies: List<MovieCatalogItem>,
    onOpenMovie: (MovieCatalogItem) -> Unit,
    onSeeAll: (() -> Unit)?
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 4.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        color = MxTextPrimary,
                        fontFamily = OutfitFontFamily,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!badgeText.isNullOrBlank()) {
                        Surface(
                            color = MxAmber.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = badgeText,
                                color = MxAmberLight,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                subtitle?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = MxTextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onSeeAll != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onSeeAll)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text("See All", color = MxAmber, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "See all in $title",
                        tint = MxAmber,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(movies, key = { it.id }) { m ->
                MoviePosterCard(
                    movie = m,
                    onClick = { onOpenMovie(m) },
                    modifier = Modifier.width(108.dp)
                )
            }
        }
    }
}

@Composable
private fun MoviePosterCard(
    movie: MovieCatalogItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("movie_card_${movie.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(14.dp))
                .background(MxSurface2)
                .border(1.dp, MxBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
        ) {
            MovieArtworkImage(
                primaryUrl = movie.posterUrl,
                fallbackUrl = movie.backgroundUrl,
                imdbId = movie.imdbId ?: movie.id.takeIf { it.startsWith("tt") },
                title = movie.name,
                contentDescription = movie.name,
                contentScale = ContentScale.Crop,
                isBackdrop = false,
                modifier = Modifier.fillMaxSize()
            )

            // Bottom subtle vignette for legibility
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))
                        )
                    )
            )

            // Series / Dubbed tag pill on top-left
            val cornerBadge = when {
                movie.isSeries -> "SERIES" to MxCyan
                movie.isDubbed -> "DUB" to MxEmerald
                (movie.releaseYear?.toIntOrNull() ?: 0) >= 2025 -> "NEW" to MxAmber
                else -> null
            }
            cornerBadge?.let { (label, tint) ->
                Surface(
                    color = Color.Black.copy(alpha = 0.76f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                ) {
                    Text(
                        text = label,
                        color = tint,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            movie.imdbRating?.takeIf { it.isNotBlank() }?.let { r ->
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Filled.Star, contentDescription = null, tint = MxAmber, modifier = Modifier.size(11.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(r, color = Color.White, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (movie.progressPercent > 0) {
                LinearProgressIndicator(
                    progress = { (movie.progressPercent / 100f).coerceIn(0f, 1f) },
                    color = MxAmber,
                    trackColor = Color.Black.copy(alpha = 0.45f),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = movie.name,
            color = MxTextPrimary,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = listOfNotNull(movie.releaseYear, movie.audioBadge ?: if (movie.hasTamilAudio) "Tamil" else null).joinToString(" · "),
            color = MxTextMuted,
            fontSize = 10.sp,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PaginationFooter(
    page: Int,
    totalPages: Int,
    totalItems: Int,
    hasMore: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            OutlinedButton(
                onClick = onPrev,
                enabled = page > 1,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Prev", fontWeight = FontWeight.SemiBold)
            }
            Surface(
                color = MxSurface2,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    text = "Page $page / $totalPages  ·  $totalItems",
                    color = MxAmberLight,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            OutlinedButton(
                onClick = onNext,
                enabled = hasMore,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Next", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
