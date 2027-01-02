package com.mxstudio.player.ui

import android.app.Application
import android.app.DownloadManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.mxstudio.player.data.DownloadPhase
import com.mxstudio.player.data.DownloadTaskState
import com.mxstudio.player.data.LibraryPersistence
import com.mxstudio.player.data.LibraryStateUtils
import com.mxstudio.player.data.MediaDownloadManager
import com.mxstudio.player.data.MovieProgressRecord
import com.mxstudio.player.data.PersistedAppState
import com.mxstudio.player.data.SafMediaScanner
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.data.VaultLockoutState
import com.mxstudio.player.data.VaultSecurity
import com.mxstudio.player.model.ActiveTab
import com.mxstudio.player.model.AppLanguage
import com.mxstudio.player.model.ConnectionDiagnosticResult
import com.mxstudio.player.model.ConnectivityLogEntry
import com.mxstudio.player.model.ConnectivitySettings
import com.mxstudio.player.model.DecoderMode
import com.mxstudio.player.model.DnsProtocol
import com.mxstudio.player.model.DnsProviderHealth
import com.mxstudio.player.model.DspEngineState
import com.mxstudio.player.model.FolderGroup
import com.mxstudio.player.model.LiveTvChannel
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.MediaPlaylist
import com.mxstudio.player.model.MirrorStatusItem
import com.mxstudio.player.model.MovieCatalogItem
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.model.PlayerLaunchRequest
import com.mxstudio.player.model.PlayerSettings
import com.mxstudio.player.model.RepeatMode
import com.mxstudio.player.model.ScraperConfigPayload
import com.mxstudio.player.model.SeriesEpisodeOption
import com.mxstudio.player.model.SeriesSeasonInfo
import com.mxstudio.player.model.SortField
import com.mxstudio.player.model.SubtitleTrack
import com.mxstudio.player.model.TestSignalType
import com.mxstudio.player.model.TranslationStrings
import com.mxstudio.player.model.Translations
import com.mxstudio.player.model.VideoPictureSettings
import com.mxstudio.player.model.WebsiteHealthRecord
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.network.DatabaseQueryResult
import com.mxstudio.player.network.LiveTvRepository
import com.mxstudio.player.network.MoviesHomeResult
import com.mxstudio.player.network.MoviesRepository
import com.mxstudio.player.network.StreamExtractor
import com.mxstudio.player.network.YouTubeStreamResult
import com.mxstudio.player.player.MxPlayerController
import com.mxstudio.player.player.PlayerPlaybackSnapshot
import com.mxstudio.player.player.TorrentPhase
import com.mxstudio.player.player.TorrentStreamEngine
import com.mxstudio.player.player.TorrentStreamState
import com.mxstudio.player.service.MediaPlaybackService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

data class MxUiState(
    val activeTab: ActiveTab = ActiveTab.FOLDERS,
    val persisted: PersistedAppState = PersistedAppState(),
    val selectedFolderName: String? = null,
    val selectedPlaylistId: String? = null,
    val activePlayerRequest: PlayerLaunchRequest? = null,
    val isMiniPlayer: Boolean = false,
    val backgroundPlayEnabled: Boolean = false,
    val showAudioStudio: Boolean = false,
    val activeTestSignal: TestSignalType? = null,
    val showStreamUrlDialog: Boolean = false,
    val scanningStorage: Boolean = false,
    val scanStatusText: String? = null,
    // Vault
    val vaultUnlocked: Boolean = false,
    val vaultLockout: VaultLockoutState = VaultLockoutState(),
    val isDefaultVaultPin: Boolean = true,
    val vaultRemainingAttempts: Int = 5,
    val vaultError: String? = null,
    // Live TV
    val liveTvChannels: List<LiveTvChannel> = emptyList(),
    val liveTvLoading: Boolean = false,
    val liveTvLastUpdatedAt: Long = 0L,
    // Movies OTT
    val moviesHome: MoviesHomeResult? = null,
    val moviesLoading: Boolean = false,
    val moviesSyncing: Boolean = false,
    val selectedMovie: MovieCatalogItem? = null,
    val movieDetailStack: List<MovieCatalogItem> = emptyList(),
    val movieTrailers: List<MovieTrailerItem> = emptyList(),
    val movieSeasons: List<Int> = emptyList(),
    val movieSeasonDetails: List<SeriesSeasonInfo> = emptyList(),
    val movieEpisodes: List<SeriesEpisodeOption> = emptyList(),
    val movieStreams: List<MovieStreamOption> = emptyList(),
    val movieFranchiseItems: List<MovieCatalogItem> = emptyList(),
    val movieRelatedByGenre: List<MovieCatalogItem> = emptyList(),
    val movieRelatedGenres: List<String> = emptyList(),
    val movieDetailLoading: Boolean = false,
    val resolvingStreamId: String? = null,
    val selectedEpisodeId: String? = null,
    val episodeStreamsLoading: Boolean = false,
    val activeFallbackTrailer: MovieTrailerItem? = null,
    val inlineTrailer: MovieTrailerItem? = null,
    val inlineTrailerStream: YouTubeStreamResult? = null,
    val inlineTrailerLoading: Boolean = false,
    val inlineTrailerUseEmbedFallback: Boolean = false,
    val downloadingStreamId: String? = null,
    val queuedDownloadIds: Set<String> = emptySet(),
    val activeDownloads: Map<String, DownloadTaskState> = emptyMap(),
    val dbQueryResult: DatabaseQueryResult? = null,
    val dbQueryLoading: Boolean = false,
    val movieSearchQuery: String = "",
    val movieSearchResults: List<MovieCatalogItem> = emptyList(),
    val movieSearching: Boolean = false,
    // Connectivity & Mirrors & Scraper
    val connectivitySettings: ConnectivitySettings = ConnectivitySettings(),
    val dnsHealthList: List<DnsProviderHealth> = emptyList(),
    val diagnosticResult: ConnectionDiagnosticResult? = null,
    val diagnosticRunning: Boolean = false,
    val healthRecords: List<WebsiteHealthRecord> = emptyList(),
    val connectivityLogs: List<ConnectivityLogEntry> = emptyList(),
    val mirrorsStatus: List<MirrorStatusItem> = emptyList(),
    val mirrorsRefreshing: Boolean = false,
    val scraperConfig: ScraperConfigPayload = ScraperConfigPayload(),
    // Feedback & External Intents
    val hasMediaPermission: Boolean = false,
    val showStoragePermissionPrompt: Boolean = false,
    val torrentState: TorrentStreamState = TorrentStreamState(),
    val pendingExternalUri: String? = null,
    val toastMessage: String? = null
) {
    val strings: TranslationStrings get() = Translations.get(persisted.settings.language)
    val publicItems: List<MediaItem> get() = persisted.libraryItems.filter { !it.isPrivate }
    val privateItems: List<MediaItem> get() = persisted.libraryItems.filter { it.isPrivate }
    val folders: List<FolderGroup> get() = LibraryStateUtils.groupMediaByFolder(publicItems)
    val continueWatching: List<MediaItem> get() = LibraryStateUtils.getContinueWatching(persisted.libraryItems, 8)
    val queueItems: List<MediaItem>
        get() {
            val map = persisted.libraryItems.associateBy { it.id }
            return persisted.queueIds.mapNotNull { map[it] }
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val persistence = LibraryPersistence(appContext)
    val playerController = MxPlayerController.getInstance(appContext)

    private var storedPinHash: String = ""
    private var progressTickJob: Job? = null
    private var trailerPrefetchDeferred: Deferred<YouTubeStreamResult?>? = null
    private var movieDetailJob: Job? = null
    private var movieDetailRelatedJob: Job? = null
    private var prefetchedTrailerYtId: String? = null
    private var prefetchedTrailerStream: YouTubeStreamResult? = null
    private var lastLaunchedTrailer: MovieTrailerItem? = null
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    private val torrentEngine = TorrentStreamEngine.getInstance(appContext)
    private val downloadManager = MediaDownloadManager.getInstance(appContext)
    private val downloadResolveJobs = ConcurrentHashMap<String, Job>()
    private var torrentObserverJob: Job? = null
    private var lastTorrentLaunch: TorrentLaunchRequest? = null
    private var saveStateJob: Job? = null
    private var storageScanJob: Job? = null
    private var dbQueryJob: Job? = null
    private var movieSearchJob: Job? = null
    private var autoDailySyncTriggered = false
    private val failedPlayerCandidateIds = LinkedHashSet<String>()
    private val promptPrefs by lazy { appContext.getSharedPreferences("mx_ui_prompts_v1", Context.MODE_PRIVATE) }

    private data class TorrentLaunchRequest(
        val movie: MovieCatalogItem?,
        val stream: MovieStreamOption,
        val allCandidates: List<MovieStreamOption>,
        val episodeCode: String?,
        val displayTitleOverride: String?
    )

    private val _uiState = MutableStateFlow(MxUiState())
    val uiState: StateFlow<MxUiState> = _uiState.asStateFlow()
    val playbackSnapshot: StateFlow<PlayerPlaybackSnapshot> = playerController.snapshot

    init {
        ConnectivityRepository.init(appContext)
        MoviesRepository.ensureInitialized(appContext)

        val loaded = persistence.loadState()
        val (pinHash, isDefPin) = VaultSecurity.loadOrInitPinHash(appContext)
        storedPinHash = pinHash
        val lockout = VaultSecurity.readLockoutState(appContext)

        val hasMediaPerm = SafMediaScanner.hasMediaPermission(appContext)
        val promptDismissed = promptPrefs.getBoolean("storage_prompt_dismissed", false)
        val shouldPromptStorage = !hasMediaPerm && loaded.connectedTreeUri.isNullOrBlank() && !promptDismissed

        _uiState.value = MxUiState(
            persisted = loaded,
            isDefaultVaultPin = isDefPin,
            vaultLockout = lockout,
            connectivitySettings = ConnectivityRepository.getSettings(),
            healthRecords = ConnectivityRepository.getHealthRecordsSnapshot(),
            connectivityLogs = ConnectivityRepository.getLogs(),
            mirrorsStatus = MoviesRepository.getMirrorsStatus(appContext),
            scraperConfig = MoviesRepository.getScraperConfig(appContext),
            hasMediaPermission = hasMediaPerm,
            showStoragePermissionPrompt = shouldPromptStorage
        )

        bindPlayerNotificationCallbacks()
        playerController.syncNotificationState(
            isFavorite = false,
            shuffleEnabled = loaded.shuffleEnabled,
            repeatMode = loaded.repeatMode
        )
        playerController.applyDsp(loaded.dspState, playerController.readEffectiveVolumePercent())
        ensureMediaSessionConnected()
        startProgressTicker()
        // Auto-detect all accessible videos & songs (persisted folders, MediaStore, and app storage) silently on launch
        scanAllAccessibleMedia(
            extraTreeUri = loaded.connectedTreeUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            silent = true
        )
        loadLiveTv(forceRefresh = false)
        loadMoviesHome(forceRefresh = false)
        viewModelScope.launch {
            downloadManager.downloads.collect { map ->
                val completed = map.values.filter { it.phase == DownloadPhase.COMPLETED }.map { it.streamId }.toSet()
                val resolving = map.values.firstOrNull { it.phase == DownloadPhase.RESOLVING }?.streamId
                _uiState.update { st ->
                    st.copy(
                        activeDownloads = map,
                        downloadingStreamId = resolving,
                        queuedDownloadIds = st.queuedDownloadIds + completed
                    )
                }
            }
        }
    }

    private fun bindPlayerNotificationCallbacks() {
        playerController.onSkipNextRequested = { skipAdjacentInQueue(true) }
        playerController.onSkipPreviousRequested = { skipAdjacentInQueue(false) }
        playerController.onToggleFavoriteRequested = {
            _uiState.value.activePlayerRequest?.item?.id?.let { id ->
                toggleFavorite(id)
            }
        }
        playerController.onToggleShuffleRequested = { toggleShuffle() }
        playerController.onCycleRepeatRequested = { cycleRepeatMode() }
        playerController.onClosePlaybackRequested = { closePlayerCompletely() }
        playerController.onDecoderFallbackRequested = { fallbackDecoder ->
            updatePersisted { st ->
                st.copy(settings = st.settings.copy(defaultDecoder = fallbackDecoder))
            }
            showToast("Auto-switched to ${fallbackDecoder.label} decoder")
        }
    }

    private fun ensureMediaSessionConnected() {
        if (mediaControllerFuture != null) return
        runCatching {
            val token = SessionToken(appContext, ComponentName(appContext, MediaPlaybackService::class.java))
            mediaControllerFuture = MediaController.Builder(appContext, token).buildAsync()
        }
    }

    private fun startProgressTicker() {
        progressTickJob?.cancel()
        progressTickJob = viewModelScope.launch {
            var lastSavedItemId: String? = null
            var lastSavedPosSec = -1.0
            while (true) {
                delay(1500L)
                val req = _uiState.value.activePlayerRequest ?: continue
                playerController.syncSnapshot()
                val snap = playerController.snapshot.value
                if (!snap.isPlaying && snap.positionMs <= 1500L) continue
                if (snap.positionMs > 1500L && !req.item.isLiveStream) {
                    val posSec = snap.positionMs / 1000.0
                    // Skip state mutation unless position changed meaningfully (>= 4s or track switched)
                    if (req.item.id == lastSavedItemId && kotlin.math.abs(posSec - lastSavedPosSec) < 4.0) {
                        continue
                    }
                    lastSavedItemId = req.item.id
                    lastSavedPosSec = posSec
                    val durSec = (snap.durationMs / 1000.0).toInt().takeIf { it > 0 } ?: req.item.durationSec
                    val clamped = LibraryStateUtils.clampResumePosition(posSec, durSec)
                    if (req.item.id.startsWith("movie-")) {
                        val movieId = req.movieMeta?.id ?: req.item.id.removePrefix("movie-").substringBefore("-ep-")
                        val meta = req.movieMeta
                        val pct = LibraryStateUtils.computeResumePercent(clamped, durSec)
                        updatePersisted(saveNow = true) { st ->
                            val nextProgress = st.movieProgressMap.toMutableMap()
                            nextProgress[movieId] = MovieProgressRecord(
                                movieId = movieId,
                                title = meta?.name ?: req.item.title,
                                posterUrl = meta?.posterUrl ?: req.item.thumbnailUrl,
                                releaseYear = meta?.releaseYear,
                                isSeries = meta?.isSeries ?: false,
                                resumeSec = clamped,
                                durationSec = durSec,
                                progressPercent = pct,
                                updatedAt = System.currentTimeMillis()
                            )
                            st.copy(movieProgressMap = nextProgress)
                        }
                    } else if (!req.item.id.startsWith("trailer-") && !req.item.id.startsWith("stream-")) {
                        updatePersisted(saveNow = true) { st ->
                            st.copy(
                                lastVideoId = if (req.item.kind == MediaKind.VIDEO) req.item.id else st.lastVideoId,
                                lastAudioId = if (req.item.kind == MediaKind.AUDIO) req.item.id else st.lastAudioId,
                                libraryItems = st.libraryItems.map { m ->
                                    if (m.id == req.item.id) {
                                        m.copy(
                                            resumeSec = clamped,
                                            durationSec = maxOf(m.durationSec, durSec),
                                            lastPlayedAt = System.currentTimeMillis()
                                        )
                                    } else m
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun scheduleSaveState(snapshot: PersistedAppState) {
        saveStateJob?.cancel()
        saveStateJob = viewModelScope.launch(Dispatchers.IO) {
            delay(350L)
            persistence.saveState(snapshot)
        }
    }

    private fun updatePersisted(saveNow: Boolean = true, transform: (PersistedAppState) -> PersistedAppState) {
        var latest: PersistedAppState? = null
        _uiState.update { cur ->
            val next = transform(cur.persisted)
            latest = next
            cur.copy(persisted = next)
        }
        if (saveNow) {
            latest?.let { scheduleSaveState(it) }
        }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun clearPendingExternalUri() {
        _uiState.update { it.copy(pendingExternalUri = null) }
    }

    fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    fun selectTab(tab: ActiveTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                selectedFolderName = if (tab != ActiveTab.FOLDERS) null else it.selectedFolderName,
                vaultUnlocked = if (tab != ActiveTab.VAULT && it.vaultUnlocked) false else it.vaultUnlocked
            )
        }
    }

    fun openFolder(folderName: String?) {
        _uiState.update { it.copy(selectedFolderName = folderName, selectedPlaylistId = null) }
    }

    fun selectPlaylist(playlistId: String?) {
        _uiState.update { it.copy(selectedPlaylistId = playlistId, selectedFolderName = null) }
    }

    fun setShowStreamUrlDialog(show: Boolean) {
        _uiState.update { it.copy(showStreamUrlDialog = show) }
    }

    fun toggleBackgroundPlay(enabled: Boolean) {
        _uiState.update { it.copy(backgroundPlayEnabled = enabled) }
    }

    fun onAppBackgrounded() {
        persistence.saveState(_uiState.value.persisted)
        if (_uiState.value.vaultUnlocked) {
            _uiState.update { it.copy(vaultUnlocked = false) }
        }
        val req = _uiState.value.activePlayerRequest
        if (req != null && (req.item.kind == MediaKind.VIDEO || !_uiState.value.backgroundPlayEnabled)) {
            playerController.setPlayWhenReady(false)
        }
    }

    // ==================== PLAYBACK & QUEUE ====================

    fun playMediaItem(
        item: MediaItem,
        queueIdsOverride: List<String>? = null,
        movieMeta: MovieCatalogItem? = null,
        candidateStreams: List<MovieStreamOption> = emptyList(),
        candidateIndex: Int = 0
    ) {
        val srcUrl = item.sourceUrl?.trim().orEmpty()
        if (!srcUrl.startsWith("http://127.0.0.1:", ignoreCase = true) &&
            !srcUrl.startsWith("http://localhost:", ignoreCase = true) &&
            _uiState.value.torrentState.isActive
        ) {
            cancelTorrentStream()
        }
        val st = _uiState.value.persisted
        val latest = st.libraryItems.firstOrNull { it.id == item.id } ?: item
        val startSec = when {
            latest.forceResumeSec != null -> latest.forceResumeSec
            st.settings.resumePlayback && latest.resumeSec > 0.5 -> latest.resumeSec
            else -> 0.0
        }

        val nextQueue = when {
            queueIdsOverride != null -> queueIdsOverride
            !latest.isLiveStream && !latest.id.startsWith("movie-") && !latest.id.startsWith("trailer-") -> {
                if (latest.id in st.queueIds) st.queueIds
                else {
                    val siblingIds = st.libraryItems
                        .filter { it.folder == latest.folder && it.isPrivate == latest.isPrivate }
                        .map { it.id }
                    if (siblingIds.isNotEmpty()) siblingIds else listOf(latest.id)
                }
            }
            else -> st.queueIds
        }

        if (!latest.isPrivate && !latest.isLiveStream && !latest.id.startsWith("movie-") && !latest.id.startsWith("trailer-")) {
            updatePersisted { cur ->
                cur.copy(
                    queueIds = nextQueue,
                    lastPlayedId = latest.id,
                    lastVideoId = if (latest.kind == MediaKind.VIDEO) latest.id else cur.lastVideoId,
                    lastAudioId = if (latest.kind == MediaKind.AUDIO) latest.id else cur.lastAudioId,
                    libraryItems = cur.libraryItems.map {
                        if (it.id == latest.id) it.copy(lastPlayedAt = System.currentTimeMillis(), isNew = false) else it
                    }
                )
            }
        }

        val req = PlayerLaunchRequest(
            item = latest.copy(forceResumeSec = null),
            movieMeta = movieMeta,
            candidateStreams = candidateStreams,
            activeCandidateIndex = candidateIndex
        )
        _uiState.update {
            it.copy(
                activePlayerRequest = req,
                isMiniPlayer = false
            )
        }

        ensureMediaSessionConnected()
        bindPlayerNotificationCallbacks()
        playerController.syncNotificationState(
            isFavorite = req.item.isFavorite,
            shuffleEnabled = st.shuffleEnabled,
            repeatMode = st.repeatMode
        )
        playerController.updateVideoPictureSettings(st.settings.videoPictureSettings, allowReconfigure = false)
        playerController.loadMedia(
            item = req.item,
            decoder = st.settings.defaultDecoder,
            bufferProfile = st.settings.bufferProfile,
            resumeSec = startSec,
            onEnded = { handlePlaybackEnded() }
        )
        playerController.applyDsp(st.dspState, playerController.readEffectiveVolumePercent())
    }

    private fun handlePlaybackEnded() {
        val req = _uiState.value.activePlayerRequest ?: return
        val st = _uiState.value.persisted
        if (req.item.isLiveStream || req.item.id.startsWith("movie-") || req.item.id.startsWith("trailer-")) {
            return
        }
        val nextId = LibraryStateUtils.resolveAdjacentQueueItemId(
            queueIds = st.queueIds,
            currentId = req.item.id,
            forward = true,
            repeatMode = st.repeatMode,
            shuffleEnabled = st.shuffleEnabled,
            isAutoAdvance = true
        ) ?: return
        val nextItem = st.libraryItems.firstOrNull { it.id == nextId } ?: return
        playMediaItem(nextItem.copy(forceResumeSec = 0.0))
    }

    fun skipAdjacentInQueue(forward: Boolean) {
        val req = _uiState.value.activePlayerRequest ?: return
        val st = _uiState.value.persisted
        val nextId = LibraryStateUtils.resolveAdjacentQueueItemId(
            queueIds = st.queueIds,
            currentId = req.item.id,
            forward = forward,
            repeatMode = st.repeatMode,
            shuffleEnabled = st.shuffleEnabled,
            isAutoAdvance = false
        ) ?: return
        val nextItem = st.libraryItems.firstOrNull { it.id == nextId } ?: return
        playMediaItem(nextItem.copy(forceResumeSec = 0.0))
    }

    fun addToQueueNext(item: MediaItem) {
        updatePersisted { st ->
            val currentId = _uiState.value.activePlayerRequest?.item?.id
            val mutable = st.queueIds.toMutableList()
            mutable.remove(item.id)
            val idx = if (currentId != null) mutable.indexOf(currentId) else -1
            if (idx >= 0) mutable.add(idx + 1, item.id) else mutable.add(item.id)
            st.copy(queueIds = mutable)
        }
        showToast("Added \"${item.title}\" to Up Next queue")
    }

    fun removeFromQueue(itemId: String) {
        updatePersisted { st -> st.copy(queueIds = st.queueIds.filterNot { it == itemId }) }
    }

    fun toggleShuffle() {
        updatePersisted { st -> st.copy(shuffleEnabled = !st.shuffleEnabled) }
        playerController.syncNotificationState(shuffleEnabled = _uiState.value.persisted.shuffleEnabled)
    }

    fun cycleRepeatMode() {
        updatePersisted { st ->
            val next = when (st.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            st.copy(repeatMode = next)
        }
        playerController.syncNotificationState(repeatMode = _uiState.value.persisted.repeatMode)
    }

    fun cycleDecoderMode() {
        updatePersisted { st ->
            val next = when (st.settings.defaultDecoder) {
                DecoderMode.HW_PLUS -> DecoderMode.HW
                DecoderMode.HW -> DecoderMode.SW
                DecoderMode.SW -> DecoderMode.HW_PLUS
            }
            st.copy(settings = st.settings.copy(defaultDecoder = next))
        }
        val req = _uiState.value.activePlayerRequest ?: return
        val snap = playerController.snapshot.value
        val curSettings = _uiState.value.persisted.settings
        playerController.loadMedia(
            item = req.item,
            decoder = curSettings.defaultDecoder,
            bufferProfile = curSettings.bufferProfile,
            resumeSec = snap.positionMs / 1000.0,
            onEnded = { handlePlaybackEnded() }
        )
        showToast("Decoder switched to ${curSettings.defaultDecoder.label}")
    }

    fun minimizePlayer() {
        persistence.saveState(_uiState.value.persisted)
        _uiState.update { it.copy(isMiniPlayer = true) }
    }

    fun expandMiniPlayer() {
        _uiState.update { it.copy(isMiniPlayer = false) }
    }

    fun closePlayerCompletely() {
        persistence.saveState(_uiState.value.persisted)
        playerController.stopPlayback()
        cancelTorrentStream()
        failedPlayerCandidateIds.clear()
        _uiState.update { it.copy(activePlayerRequest = null, isMiniPlayer = false) }
    }

    fun setResumePlaybackEnabled(enabled: Boolean) {
        updatePersisted { st ->
            st.copy(settings = st.settings.copy(resumePlayback = enabled))
        }
        showToast(if (enabled) "Resume Play enabled" else "Resume Play disabled")
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        updatePersisted { st ->
            st.copy(settings = st.settings.copy(subtitlesEnabled = enabled))
        }
        playerController.setSubtitlesEnabled(enabled)
        showToast(if (enabled) "Subtitles ON" else "Subtitles OFF")
    }

    fun resumeLastVideo() {
        val st = _uiState.value.persisted
        if (!st.settings.resumePlayback) {
            updatePersisted { it.copy(settings = it.settings.copy(resumePlayback = true)) }
        }
        val item = LibraryStateUtils.selectLastResumeItem(st.libraryItems, st.lastVideoId, MediaKind.VIDEO, fallbackToFirst = true)
        if (item != null) {
            val resumeTarget = item.resumeSec.takeIf { it > 0.5 }
            playMediaItem(item.copy(forceResumeSec = resumeTarget))
        } else {
            showToast("No video files in library yet")
        }
    }

    fun resumeLastAudio() {
        val st = _uiState.value.persisted
        if (!st.settings.resumePlayback) {
            updatePersisted { it.copy(settings = it.settings.copy(resumePlayback = true)) }
        }
        val item = LibraryStateUtils.selectLastResumeItem(st.libraryItems, st.lastAudioId, MediaKind.AUDIO, fallbackToFirst = true)
        if (item != null) {
            val resumeTarget = item.resumeSec.takeIf { it > 0.5 }
            playMediaItem(item.copy(forceResumeSec = resumeTarget))
        } else {
            showToast("No audio tracks in library yet")
        }
    }

    fun openStreamUrl(url: String, customTitle: String? = null) {
        val trimmed = url.trim()
        val isRawInfoHash = Regex("^([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})$").matches(trimmed)
        val isTorrentLink = isRawInfoHash || isTorrentUrl(trimmed)
        if (trimmed.startsWith("file://", ignoreCase = true) &&
            MxPlayerController.isDisallowedPrivateFileUri(appContext, Uri.parse(trimmed))
        ) {
            showToast("Blocked access to restricted internal file path")
            return
        }
        if (!isTorrentLink && !ConnectivityRepository.isPublicHttpUrl(trimmed) && !trimmed.startsWith("content://") && !trimmed.startsWith("file://")) {
            showToast("Enter a valid http(s)://, magnet:, or .torrent URL")
            return
        }
        if (isTorrentLink) {
            showToast("Torrent and magnet links are disabled")
            return
        }
        _uiState.update { it.copy(showStreamUrlDialog = false) }
        viewModelScope.launch {
            val isWebOrYt = trimmed.contains("youtube.com", true) || trimmed.contains("youtu.be", true)
            val ytResult = if (isWebOrYt) StreamExtractor.extractWebOrYouTubeStream(trimmed) else null
            val resolvedUrl: String
            val resolvedTitle: String
            val resolvedUa: String?
            val resolvedReferer: String?
            if (isWebOrYt) {
                resolvedUrl = ytResult?.url ?: trimmed
                resolvedTitle = customTitle?.takeIf { it.isNotBlank() } ?: ytResult?.title ?: "Network Stream"
                resolvedUa = ytResult?.userAgent
                resolvedReferer = ytResult?.referer
            } else {
                val extracted = if (trimmed.startsWith("http")) StreamExtractor.resolveDirectLink(trimmed) else null
                resolvedUrl = extracted?.finalUrl ?: trimmed
                resolvedTitle = customTitle?.takeIf { it.isNotBlank() }
                    ?: extracted?.filename
                    ?: trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "Network Stream" }
                resolvedUa = extracted?.userAgent
                resolvedReferer = extracted?.referer
                val resolvedCookie = extracted?.cookie
                val isAudio = Regex("\\.(mp3|flac|wav|m4a|aac|ogg|opus)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(resolvedUrl)
                val streamItem = MediaItem(
                    id = "stream-${Integer.toHexString(resolvedUrl.hashCode())}",
                    title = resolvedTitle,
                    filename = resolvedTitle,
                    folder = "Network Streams",
                    kind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
                    sourceUrl = resolvedUrl,
                    isLiveStream = resolvedUrl.contains(".m3u8", true),
                    streamUserAgent = resolvedUa,
                    streamReferer = resolvedReferer,
                    streamCookie = resolvedCookie
                )
                updatePersisted { st ->
                    st.copy(savedStreamUrls = (listOf(trimmed) + st.savedStreamUrls).distinct().take(12))
                }
                playMediaItem(streamItem)
                return@launch
            }
            val isAudio = Regex("\\.(mp3|flac|wav|m4a|aac|ogg|opus)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(resolvedUrl)
            val streamItem = MediaItem(
                id = "stream-${Integer.toHexString(resolvedUrl.hashCode())}",
                title = resolvedTitle,
                filename = resolvedTitle,
                folder = "Network Streams",
                kind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
                sourceUrl = resolvedUrl,
                isLiveStream = resolvedUrl.contains(".m3u8", true),
                streamUserAgent = resolvedUa,
                streamReferer = resolvedReferer
            )
            updatePersisted { st ->
                st.copy(savedStreamUrls = (listOf(trimmed) + st.savedStreamUrls).distinct().take(12))
            }
            playMediaItem(streamItem)
        }
    }

    fun handleExternalContentUri(uri: Uri) {
        if (MxPlayerController.isDisallowedPrivateFileUri(appContext, uri)) {
            showToast("Blocked access to restricted internal file path")
            return
        }
        viewModelScope.launch {
            val imported = SafMediaScanner.importPickedUris(appContext, listOf(uri))
            val first = imported.firstOrNull() ?: return@launch
            playMediaItem(first)
        }
    }

    // ==================== BOOKMARKS & SUBTITLES ====================

    fun addBookmarkAtCurrentPosition(timeSec: Double, label: String) {
        val req = _uiState.value.activePlayerRequest ?: return
        val nextItems = LibraryStateUtils.addBookmark(_uiState.value.persisted.libraryItems, req.item.id, timeSec, label)
        updatePersisted { it.copy(libraryItems = nextItems) }
        val updatedItem = nextItems.firstOrNull { it.id == req.item.id }
            ?: req.item.let {
                val bm = com.mxstudio.player.model.MediaBookmark(
                    id = "bm-${System.currentTimeMillis()}",
                    timeSec = timeSec,
                    label = label.ifBlank { "Bookmark" },
                    createdAt = Date().toString()
                )
                it.copy(bookmarks = (it.bookmarks + bm).sortedBy { b -> b.timeSec })
            }
        _uiState.update { it.copy(activePlayerRequest = req.copy(item = updatedItem)) }
    }

    fun deleteBookmark(bookmarkId: String) {
        val req = _uiState.value.activePlayerRequest ?: return
        val nextItems = _uiState.value.persisted.libraryItems.map { m ->
            if (m.id == req.item.id) m.copy(bookmarks = m.bookmarks.filterNot { it.id == bookmarkId }) else m
        }
        updatePersisted { it.copy(libraryItems = nextItems) }
        _uiState.update {
            it.copy(activePlayerRequest = req.copy(item = req.item.copy(bookmarks = req.item.bookmarks.filterNot { b -> b.id == bookmarkId })))
        }
    }

    fun importSubtitleFromUri(uri: Uri) {
        val req = _uiState.value.activePlayerRequest ?: return
        viewModelScope.launch {
            val rawText = withContext(Dispatchers.IO) { SafMediaScanner.readTextFromUri(appContext, uri) }
            if (rawText.isNullOrBlank()) {
                showToast("Could not read subtitle file")
                return@launch
            }
            val cues = SubtitleParser.parseSubtitles(rawText)
            if (cues.isEmpty()) {
                showToast("No valid subtitle cues found in file")
                return@launch
            }
            val track = SubtitleTrack(
                lang = "ext",
                label = "Imported (${cues.size} lines)",
                cues = cues
            )
            addSubtitleTrackToCurrent(track)
            showToast("Loaded ${cues.size} subtitle cues")
        }
    }

    fun addSubtitleTrackToCurrent(track: SubtitleTrack) {
        val req = _uiState.value.activePlayerRequest ?: return
        val updatedItem = req.item.copy(subtitleTracks = req.item.subtitleTracks + track)
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.id == updatedItem.id) updatedItem else it })
        }
        _uiState.update { it.copy(activePlayerRequest = req.copy(item = updatedItem)) }
    }

    // ==================== LIBRARY, SAF & FOLDERS ====================

    fun dismissStoragePermissionPrompt() {
        promptPrefs.edit().putBoolean("storage_prompt_dismissed", true).apply()
        _uiState.update { it.copy(showStoragePermissionPrompt = false) }
    }

    fun onMediaPermissionGranted(silent: Boolean = false) {
        promptPrefs.edit().putBoolean("storage_prompt_dismissed", true).apply()
        _uiState.update { it.copy(hasMediaPermission = true, showStoragePermissionPrompt = false) }
        val extraTree = _uiState.value.persisted.connectedTreeUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        scanAllAccessibleMedia(extraTreeUri = extraTree, silent = silent)
    }

    fun syncMediaPermissionState() {
        val granted = SafMediaScanner.hasMediaPermission(appContext)
        val wasGranted = _uiState.value.hasMediaPermission
        if (granted && !wasGranted) {
            onMediaPermissionGranted(silent = false)
        } else if (granted != wasGranted) {
            _uiState.update { it.copy(hasMediaPermission = granted) }
        }
    }

    fun connectAndScanSafFolder(treeUri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        promptPrefs.edit().putBoolean("storage_prompt_dismissed", true).apply()
        _uiState.update { it.copy(showStoragePermissionPrompt = false) }
        updatePersisted { it.copy(connectedTreeUri = treeUri.toString()) }
        scanAllAccessibleMedia(extraTreeUri = treeUri, silent = false)
    }

    fun rescanConnectedFolder() {
        val raw = _uiState.value.persisted.connectedTreeUri
        scanAllAccessibleMedia(
            extraTreeUri = raw?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) },
            silent = false
        )
    }

    private fun scanAllAccessibleMedia(extraTreeUri: Uri? = null, silent: Boolean = false) {
        if (silent && storageScanJob?.isActive == true) return
        storageScanJob?.cancel()
        storageScanJob = viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(scanningStorage = true, scanStatusText = "Auto-detecting videos & songs...") }
            }
            try {
                val scanned = SafMediaScanner.scanAllAccessibleMedia(appContext, extraTreeUri)
                if (scanned.isNotEmpty()) {
                    val before = _uiState.value.persisted.libraryItems.size
                    mergeImportedItems(scanned)
                    val addedCount = (_uiState.value.persisted.libraryItems.size - before).coerceAtLeast(0)
                    if (!silent) {
                        showToast("Detected ${scanned.size} video & audio file(s)")
                    } else if (addedCount > 0) {
                        showToast("Auto-detected $addedCount new media file(s)")
                    }
                } else if (!silent) {
                    showToast("No videos or songs found yet — connect your media folder")
                }
            } finally {
                if (!silent) {
                    _uiState.update { it.copy(scanningStorage = false, scanStatusText = null) }
                }
            }
        }
    }

    fun importPickedMediaUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            for (u in uris) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            _uiState.update { it.copy(scanningStorage = true, scanStatusText = "Importing selected media...") }
            val imported = SafMediaScanner.importPickedUris(appContext, uris)
            if (imported.isNotEmpty()) {
                mergeImportedItems(imported)
                showToast("Imported ${imported.size} file(s)")
            }
            _uiState.update { it.copy(scanningStorage = false, scanStatusText = null) }
        }
    }

    private fun mergeImportedItems(incoming: List<MediaItem>) {
        updatePersisted { st ->
            val existingById = st.libraryItems.associateBy { it.id }
            val existingUrls = st.libraryItems.mapNotNull { it.sourceUrl }.toSet()
            val toAdd = mutableListOf<MediaItem>()
            for (m in incoming) {
                if (m.id !in existingById && (m.sourceUrl == null || m.sourceUrl !in existingUrls)) {
                    toAdd.add(m.copy(isNew = true))
                }
            }
            st.copy(libraryItems = toAdd + st.libraryItems)
        }
    }

    fun updateMediaItem(updated: MediaItem) {
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.id == updated.id) updated else it })
        }
        showToast("Saved changes for \"${updated.title}\"")
    }

    fun toggleFavorite(itemId: String) {
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.id == itemId) it.copy(isFavorite = !it.isFavorite) else it })
        }
        var updatedFav: Boolean? = null
        _uiState.update { state ->
            val req = state.activePlayerRequest
            if (req != null && req.item.id == itemId) {
                val nextFav = !req.item.isFavorite
                updatedFav = nextFav
                state.copy(activePlayerRequest = req.copy(item = req.item.copy(isFavorite = nextFav)))
            } else {
                state
            }
        }
        if (updatedFav != null) {
            playerController.syncNotificationState(isFavorite = updatedFav)
        }
    }

    fun setItemsPrivate(itemIds: Set<String>, isPrivate: Boolean) {
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.id in itemIds) it.copy(isPrivate = isPrivate) else it })
        }
        showToast(if (isPrivate) "Moved ${itemIds.size} item(s) to Private Vault" else "Restored ${itemIds.size} item(s) to Library")
    }

    fun moveItemsToFolder(itemIds: Set<String>, targetFolder: String) {
        val clean = targetFolder.trim()
        if (clean.isEmpty()) return
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.id in itemIds) it.copy(folder = clean) else it })
        }
        showToast("Moved ${itemIds.size} item(s) to \"$clean\"")
    }

    fun deleteMediaItems(itemIds: Set<String>) {
        updatePersisted { st ->
            val hiddenDemo = (st.hiddenDemoIds + itemIds.filter { it.startsWith("vid-") || it.startsWith("aud-") }).distinct()
            st.copy(
                libraryItems = st.libraryItems.filterNot { it.id in itemIds },
                hiddenDemoIds = hiddenDemo,
                queueIds = st.queueIds.filterNot { it in itemIds }
            )
        }
        showToast("Removed ${itemIds.size} item(s)")
    }

    fun renameFolder(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == oldName) return
        updatePersisted { st ->
            st.copy(libraryItems = st.libraryItems.map { if (it.folder == oldName && !it.isPrivate) it.copy(folder = clean) else it })
        }
        if (_uiState.value.selectedFolderName == oldName) {
            _uiState.update { it.copy(selectedFolderName = clean) }
        }
        showToast("Renamed folder to \"$clean\"")
    }

    fun deleteFolder(folderName: String) {
        val ids = _uiState.value.publicItems.filter { it.folder == folderName }.map { it.id }.toSet()
        deleteMediaItems(ids)
        if (_uiState.value.selectedFolderName == folderName) {
            _uiState.update { it.copy(selectedFolderName = null) }
        }
    }

    // ==================== PLAYLISTS & MUSIC FILTERS ====================

    fun createPlaylist(name: String, initialItemIds: List<String> = emptyList()) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val pl = MediaPlaylist(
            id = "pl-${System.currentTimeMillis()}-${Random.nextInt(100, 999)}",
            name = clean,
            itemIds = initialItemIds,
            createdAt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        )
        updatePersisted { st -> st.copy(playlists = st.playlists + pl) }
        showToast("Created playlist \"$clean\"")
    }

    fun addItemsToPlaylist(playlistId: String, itemIds: Set<String>) {
        updatePersisted { st ->
            st.copy(playlists = st.playlists.map { pl ->
                if (pl.id == playlistId) pl.copy(itemIds = (pl.itemIds + itemIds).distinct()) else pl
            })
        }
        showToast("Added to playlist")
    }

    fun deletePlaylist(playlistId: String) {
        updatePersisted { st -> st.copy(playlists = st.playlists.filterNot { it.id == playlistId }) }
        if (_uiState.value.selectedPlaylistId == playlistId) {
            _uiState.update { it.copy(selectedPlaylistId = null) }
        }
    }

    fun toggleHideShortAudio() {
        updatePersisted { it.copy(hideShortAudio = !it.hideShortAudio) }
    }

    fun toggleHiddenAudioItem(itemId: String) {
        updatePersisted { st ->
            val next = if (itemId in st.hiddenAudioIds) st.hiddenAudioIds - itemId else st.hiddenAudioIds + itemId
            st.copy(hiddenAudioIds = next)
        }
    }

    fun toggleHiddenAudioFolder(folderName: String) {
        updatePersisted { st ->
            val next = if (folderName in st.hiddenAudioFolders) st.hiddenAudioFolders - folderName else st.hiddenAudioFolders + folderName
            st.copy(hiddenAudioFolders = next)
        }
    }

    // ==================== AUDIO DSP STUDIO ====================

    fun setShowAudioStudio(show: Boolean) {
        _uiState.update { it.copy(showAudioStudio = show) }
    }

    fun updateDspState(next: DspEngineState) {
        updatePersisted { it.copy(dspState = next) }
        playerController.applyDsp(next, playerController.readEffectiveVolumePercent())
    }

    fun toggleTestSignal(type: TestSignalType) {
        val current = _uiState.value.activeTestSignal
        if (current == type) {
            playerController.dspEngine.stopTestSignal()
            _uiState.update { it.copy(activeTestSignal = null) }
        } else {
            playerController.dspEngine.startTestSignal(type) {
                _uiState.update { it.copy(activeTestSignal = null) }
            }
            _uiState.update { it.copy(activeTestSignal = type) }
        }
    }

    // ==================== PRIVATE VAULT ====================

    fun submitVaultPin(pin: String) {
        val now = System.currentTimeMillis()
        val lockout = VaultSecurity.readLockoutState(appContext, now)
        if (lockout.lockedUntilMs > now) {
            val sec = ((lockout.lockedUntilMs - now) / 1000L).coerceAtLeast(1L)
            _uiState.update {
                it.copy(vaultLockout = lockout, vaultError = "Vault locked for ${sec}s due to failed attempts")
            }
            return
        }
        if (VaultSecurity.verifyPin(pin, storedPinHash)) {
            VaultSecurity.clearLockout(appContext)
            _uiState.update {
                it.copy(
                    vaultUnlocked = true,
                    vaultError = null,
                    vaultRemainingAttempts = 5,
                    vaultLockout = VaultLockoutState()
                )
            }
        } else {
            val (nextLockout, remaining, lockedNow) = VaultSecurity.recordFailedAttempt(appContext, now)
            val err = if (lockedNow) {
                val sec = ((nextLockout.lockedUntilMs - now) / 1000L).coerceAtLeast(1L)
                "Too many attempts. Vault locked for ${sec}s."
            } else {
                "Incorrect PIN ($remaining attempts left)"
            }
            _uiState.update {
                it.copy(
                    vaultLockout = nextLockout,
                    vaultRemainingAttempts = remaining,
                    vaultError = err
                )
            }
        }
    }

    fun lockVaultNow() {
        _uiState.update { it.copy(vaultUnlocked = false, vaultError = null) }
    }

    fun changeVaultPin(currentPin: String, newPin: String): Boolean {
        if (!VaultSecurity.verifyPin(currentPin, storedPinHash)) {
            showToast("Current PIN does not match")
            return false
        }
        if (!VaultSecurity.isValidPin(newPin)) {
            showToast("New PIN must be 4 digits")
            return false
        }
        val (hash, isDef) = VaultSecurity.saveNewPin(appContext, newPin)
        storedPinHash = hash
        _uiState.update { it.copy(isDefaultVaultPin = isDef) }
        showToast("Vault PIN updated")
        return true
    }

    fun resetVaultPinToDefault() {
        val (hash, isDef) = VaultSecurity.saveNewPin(appContext, VaultSecurity.DEFAULT_VAULT_PIN)
        storedPinHash = hash
        _uiState.update {
            it.copy(
                isDefaultVaultPin = isDef,
                vaultLockout = VaultLockoutState(),
                vaultRemainingAttempts = 5,
                vaultError = null
            )
        }
        showToast("Vault PIN reset to 1234")
    }

    // ==================== LIVE TV ====================

    fun loadLiveTv(forceRefresh: Boolean, customPlaylistUrl: String? = null) {
        val targetUrl = customPlaylistUrl ?: _uiState.value.persisted.liveTvPlaylistUrl
        if (customPlaylistUrl != null) {
            updatePersisted { it.copy(liveTvPlaylistUrl = customPlaylistUrl) }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(liveTvLoading = true) }
            val (channels, fetchedAt) = LiveTvRepository.getChannels(appContext, targetUrl, forceRefresh)
            _uiState.update {
                it.copy(
                    liveTvChannels = channels,
                    liveTvLoading = false,
                    liveTvLastUpdatedAt = fetchedAt
                )
            }
            if (forceRefresh) {
                showToast("Loaded ${channels.size} Live TV channels")
            }
        }
    }

    fun toggleLiveTvFavorite(channelId: String) {
        updatePersisted { st ->
            val next = if (channelId in st.liveTvFavoriteIds) {
                st.liveTvFavoriteIds - channelId
            } else {
                st.liveTvFavoriteIds + channelId
            }
            st.copy(liveTvFavoriteIds = next)
        }
    }

    fun playLiveTvChannel(ch: LiveTvChannel) {
        updatePersisted { st ->
            val recents = (listOf(ch) + st.liveTvRecentChannels.filterNot { it.id == ch.id }).take(15)
            st.copy(liveTvRecentChannels = recents)
        }
        val media = MediaItem(
            id = ch.id,
            title = ch.name,
            artist = ch.group,
            album = ch.sourceLabel ?: ch.language,
            filename = ch.name,
            folder = "Live TV",
            kind = MediaKind.VIDEO,
            resolution = ch.quality ?: "HD",
            codec = ch.format.uppercase(Locale.US),
            thumbnailUrl = ch.logoUrl,
            sourceUrl = ch.streamUrl,
            isLiveStream = true,
            streamReferer = ch.referer,
            streamUserAgent = ch.userAgent,
            streamCookie = ch.cookie,
            streamOrigin = ch.origin,
            clearKeyKid = ch.clearKey?.kid,
            clearKeyKey = ch.clearKey?.key
        )
        playMediaItem(media)
    }

    // ==================== MOVIES OTT & CATALOG ====================

    fun loadMoviesHome(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(moviesLoading = true) }
            val result = MoviesRepository.getHome(appContext, forceRefresh)
            _uiState.update { it.copy(moviesHome = result, moviesLoading = false) }
            if (!forceRefresh && !autoDailySyncTriggered && MoviesRepository.isDailySyncStale()) {
                autoDailySyncTriggered = true
                _uiState.update { it.copy(moviesSyncing = true) }
                runCatching {
                    MoviesRepository.syncDaily(appContext)
                    val updated = MoviesRepository.getHome(appContext, forceRefresh = false)
                    _uiState.update { it.copy(moviesHome = updated, moviesSyncing = false) }
                }.onFailure {
                    _uiState.update { it.copy(moviesSyncing = false) }
                }
            }
        }
    }

    fun syncMoviesDaily() {
        if (_uiState.value.moviesSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(moviesSyncing = true) }
            val added = runCatching { MoviesRepository.syncDaily(appContext) }.getOrDefault(0)
            val refreshed = MoviesRepository.getHome(appContext, forceRefresh = false)
            _uiState.update { it.copy(moviesHome = refreshed, moviesSyncing = false) }
            showToast(if (added > 0) "Synced $added new Tamil releases" else "Movie database is up to date")
        }
    }

    fun queryMovieDatabase(
        category: String = "all",
        decade: String = "all",
        genre: String = "all",
        minRating: Double = 0.0,
        sort: String = "newest",
        query: String = "",
        page: Int = 1
    ) {
        dbQueryJob?.cancel()
        dbQueryJob = viewModelScope.launch {
            _uiState.update { it.copy(dbQueryLoading = true) }
            val res = MoviesRepository.queryDatabase(
                context = appContext,
                category = category,
                decade = decade,
                genre = genre,
                minRating = minRating,
                sort = sort,
                query = query,
                page = page,
                limit = 30
            )
            _uiState.update { it.copy(dbQueryResult = res, dbQueryLoading = false) }
        }
    }

    fun searchMovies(query: String) {
        _uiState.update { it.copy(movieSearchQuery = query) }
        movieSearchJob?.cancel()
        val clean = query.trim()
        if (clean.length < 2) {
            _uiState.update { it.copy(movieSearchResults = emptyList(), movieSearching = false) }
            return
        }
        movieSearchJob = viewModelScope.launch {
            _uiState.update { it.copy(movieSearching = true) }
            delay(180)
            val res = MoviesRepository.search(appContext, clean)
            if (_uiState.value.movieSearchQuery.trim() == clean) {
                _uiState.update { it.copy(movieSearchResults = res, movieSearching = false) }
            }
        }
    }

    fun openMovieDetail(movie: MovieCatalogItem) {
        loadMovieDetailInternal(movie, pushCurrentToStack = true)
    }

    private fun loadMovieDetailInternal(movie: MovieCatalogItem, pushCurrentToStack: Boolean) {
        movieDetailJob?.cancel()
        movieDetailJob = null
        movieDetailRelatedJob?.cancel()
        movieDetailRelatedJob = null
        trailerPrefetchDeferred?.cancel()
        trailerPrefetchDeferred = null
        prefetchedTrailerYtId = null
        prefetchedTrailerStream = null
        _uiState.update { state ->
            val updatedStack = if (pushCurrentToStack) {
                val cur = state.selectedMovie
                if (cur != null && cur.id != movie.id) {
                    (state.movieDetailStack.filterNot { it.id == cur.id } + cur).takeLast(20)
                } else {
                    state.movieDetailStack
                }
            } else {
                state.movieDetailStack
            }
            state.copy(
                selectedMovie = movie,
                movieDetailStack = updatedStack,
                movieTrailers = emptyList(),
                movieSeasons = emptyList(),
                movieSeasonDetails = emptyList(),
                movieEpisodes = emptyList(),
                movieStreams = emptyList(),
                movieFranchiseItems = emptyList(),
                movieRelatedByGenre = emptyList(),
                movieRelatedGenres = emptyList(),
                selectedEpisodeId = null,
                episodeStreamsLoading = false,
                inlineTrailer = null,
                inlineTrailerStream = null,
                inlineTrailerLoading = false,
                inlineTrailerUseEmbedFallback = false,
                movieDetailLoading = true
            )
        }
        movieDetailRelatedJob = viewModelScope.launch {
            val related = MoviesRepository.getRelatedMovies(appContext, movie)
            _uiState.update { state ->
                if (state.selectedMovie?.id == movie.id) {
                    state.copy(
                        movieFranchiseItems = related.franchise,
                        movieRelatedByGenre = related.byGenre,
                        movieRelatedGenres = related.matchedGenres
                    )
                } else state
            }
        }
        movieDetailJob = viewModelScope.launch {
            val trailersDeferred = launch {
                val trailers = MoviesRepository.getTrailers(movie.name, movie.releaseYear, movie.isSeries)
                _uiState.update { state ->
                    if (state.selectedMovie?.id == movie.id) state.copy(movieTrailers = trailers) else state
                }
                // Silently pre-extract top trailer stream in background and share the Deferred on tap
                trailers.firstOrNull()?.let { topTrailer ->
                    trailerPrefetchDeferred?.cancel()
                    prefetchedTrailerYtId = topTrailer.ytId
                    val deferred = viewModelScope.async {
                        val pre = StreamExtractor.extractYouTubeTrailerStreamDetailed(topTrailer.ytId)
                        if (pre != null && _uiState.value.selectedMovie?.id == movie.id) {
                            prefetchedTrailerStream = pre
                        }
                        pre
                    }
                    trailerPrefetchDeferred = deferred
                }
            }
            val rawStreams = if (movie.isSeries) {
                val epResult = MoviesRepository.getSeriesEpisodes(movie, appContext)
                val cleanEpStreams = epResult.allStreams.filter { !isTorrentStream(it) }
                var cleanEpisodes = epResult.episodes.map { ep ->
                    val filteredEpStreams = ep.streams.filter { !isTorrentStream(it) }
                    val alignedEpStreams = MoviesRepository.alignStreamsForEpisode(
                        filteredEpStreams,
                        season = ep.season,
                        episode = ep.episode
                    )
                    val top = alignedEpStreams.firstOrNull()
                    ep.copy(
                        stream = top ?: ep.stream,
                        streams = alignedEpStreams,
                        linkCount = alignedEpStreams.size,
                        qualityLabel = top?.qualityLabel ?: ep.qualityLabel,
                        audioLabel = top?.audioLabel ?: ep.audioLabel,
                        sizeLabel = top?.sizeLabel ?: ep.sizeLabel,
                        hasDirectStream = alignedEpStreams.isNotEmpty(),
                        hasTorrent = false
                    )
                }

                // If no episode has links yet, actively fetch Episode 1's links and merge strictly into Episode 1
                val firstEp = cleanEpisodes.firstOrNull()
                if (firstEp != null && cleanEpisodes.none { it.linkCount > 0 }) {
                    val fetchedFirst = MoviesRepository.getStreams(appContext, movie, firstEp.season, firstEp.episode)
                        .filter { !isTorrentStream(it) }
                    val alignedFirst = MoviesRepository.alignStreamsForEpisode(
                        fetchedFirst,
                        season = firstEp.season,
                        episode = firstEp.episode
                    )
                    if (alignedFirst.isNotEmpty()) {
                        val top = alignedFirst.first()
                        cleanEpisodes = cleanEpisodes.map { cur ->
                            if (cur.id == firstEp.id) {
                                cur.copy(
                                    stream = top,
                                    streams = alignedFirst,
                                    linkCount = alignedFirst.size,
                                    qualityLabel = top.qualityLabel,
                                    audioLabel = top.audioLabel,
                                    sizeLabel = top.sizeLabel ?: cur.sizeLabel,
                                    hasDirectStream = true,
                                    hasTorrent = false
                                )
                            } else cur
                        }
                    }
                }

                val cleanSeasonDetails = epResult.seasonInfos.map { info ->
                    val epsInSeason = cleanEpisodes.filter { it.season == info.season }
                    info.copy(readyLinksCount = epsInSeason.count { it.linkCount > 0 })
                }
                val initialSelectedEp = cleanEpisodes.firstOrNull { it.linkCount > 0 } ?: cleanEpisodes.firstOrNull()
                val initialStreams = initialSelectedEp?.streams?.ifEmpty { null }
                    ?: cleanEpisodes.flatMap { it.streams }.ifEmpty { cleanEpStreams }

                _uiState.update { state ->
                    if (state.selectedMovie?.id == movie.id) {
                        state.copy(
                            movieSeasons = epResult.seasonNumbers,
                            movieSeasonDetails = cleanSeasonDetails,
                            movieEpisodes = cleanEpisodes,
                            selectedEpisodeId = initialSelectedEp?.id,
                            movieStreams = initialStreams
                        )
                    } else state
                }
                initialStreams
            } else {
                MoviesRepository.getStreams(appContext, movie, 0, 0)
                    .filter { !isTorrentStream(it) }
            }
            trailersDeferred.join()
            _uiState.update { state ->
                if (state.selectedMovie?.id == movie.id) {
                    val activeEpStreams = if (movie.isSeries && state.selectedEpisodeId != null) {
                        state.movieEpisodes.firstOrNull { it.id == state.selectedEpisodeId }?.streams
                            ?.takeIf { it.isNotEmpty() } ?: rawStreams
                    } else rawStreams
                    state.copy(movieStreams = activeEpStreams, movieDetailLoading = false)
                } else state
            }
        }
    }

    fun closeMovieDetail() {
        val stack = _uiState.value.movieDetailStack
        val previous = stack.lastOrNull()
        if (previous != null) {
            _uiState.update { it.copy(movieDetailStack = stack.dropLast(1)) }
            loadMovieDetailInternal(previous, pushCurrentToStack = false)
        } else {
            clearMovieDetail()
        }
    }

    fun clearMovieDetail() {
        movieDetailJob?.cancel()
        movieDetailJob = null
        movieDetailRelatedJob?.cancel()
        movieDetailRelatedJob = null
        trailerPrefetchDeferred?.cancel()
        trailerPrefetchDeferred = null
        prefetchedTrailerYtId = null
        prefetchedTrailerStream = null
        _uiState.update {
            it.copy(
                selectedMovie = null,
                movieDetailStack = emptyList(),
                movieTrailers = emptyList(),
                movieSeasons = emptyList(),
                movieSeasonDetails = emptyList(),
                movieEpisodes = emptyList(),
                movieStreams = emptyList(),
                movieFranchiseItems = emptyList(),
                movieRelatedByGenre = emptyList(),
                movieRelatedGenres = emptyList(),
                selectedEpisodeId = null,
                episodeStreamsLoading = false,
                movieDetailLoading = false,
                inlineTrailer = null,
                inlineTrailerStream = null,
                inlineTrailerLoading = false,
                inlineTrailerUseEmbedFallback = false
            )
        }
    }

    fun playMovieTrailer(trailer: MovieTrailerItem) {
        viewModelScope.launch {
            playerController.setPlayWhenReady(false)
            lastLaunchedTrailer = trailer
            val cached = prefetchedTrailerStream?.takeIf { prefetchedTrailerYtId == trailer.ytId }
            if (cached != null) {
                _uiState.update {
                    it.copy(
                        inlineTrailer = trailer,
                        inlineTrailerStream = cached,
                        inlineTrailerLoading = false,
                        inlineTrailerUseEmbedFallback = false
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    inlineTrailer = trailer,
                    inlineTrailerStream = null,
                    inlineTrailerLoading = true,
                    inlineTrailerUseEmbedFallback = false
                )
            }
            // Reuse in-flight prefetch if user taps Play before background extraction finishes
            val inFlight = trailerPrefetchDeferred?.takeIf {
                prefetchedTrailerYtId == trailer.ytId && it.isActive
            }
            val extracted = withTimeoutOrNull(6_000L) {
                if (inFlight != null) inFlight.await()
                else StreamExtractor.extractYouTubeTrailerStreamDetailed(trailer.ytId)
            }
            val stillSameTrailer = _uiState.value.inlineTrailer?.id == trailer.id
            if (!stillSameTrailer) return@launch
            if (extracted != null) {
                prefetchedTrailerYtId = trailer.ytId
                prefetchedTrailerStream = extracted
                _uiState.update {
                    it.copy(
                        inlineTrailerStream = extracted,
                        inlineTrailerLoading = false,
                        inlineTrailerUseEmbedFallback = false
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        inlineTrailerStream = null,
                        inlineTrailerLoading = false,
                        inlineTrailerUseEmbedFallback = true
                    )
                }
            }
        }
    }

    fun fallbackInlineTrailerToEmbed() {
        _uiState.update {
            if (it.inlineTrailer == null) it
            else it.copy(
                inlineTrailerStream = null,
                inlineTrailerLoading = false,
                inlineTrailerUseEmbedFallback = true
            )
        }
    }

    fun closeInlineTrailer() {
        _uiState.update {
            it.copy(
                inlineTrailer = null,
                inlineTrailerStream = null,
                inlineTrailerLoading = false,
                inlineTrailerUseEmbedFallback = false
            )
        }
    }

    fun fallbackToEmbeddedTrailerByItemId(itemId: String) {
        val ytId = itemId.removePrefix("trailer-").trim()
        val trailer = lastLaunchedTrailer?.takeIf { it.ytId == ytId }
            ?: _uiState.value.movieTrailers.firstOrNull { it.ytId == ytId }
            ?: MovieTrailerItem(
                id = "yt-$ytId",
                ytId = ytId,
                title = "Official Trailer",
                thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                embedUrl = "https://www.youtube.com/embed/$ytId",
                watchUrl = "https://www.youtube.com/watch?v=$ytId"
            )
        closePlayerCompletely()
        _uiState.update { it.copy(activeFallbackTrailer = trailer) }
    }

    fun closeFallbackTrailer() {
        _uiState.update { it.copy(activeFallbackTrailer = null) }
    }

    fun loadAndPlayEpisode(movie: MovieCatalogItem, ep: SeriesEpisodeOption, autoPlay: Boolean = true) {
        viewModelScope.launch {
            val epHasRealLink = !ep.stream.isTorrentFile && (
                (!ep.stream.directUrl.isNullOrBlank() && !isTorrentUrl(ep.stream.directUrl)) ||
                    (!ep.stream.pendingResolveUrl.isNullOrBlank() && !isTorrentUrl(ep.stream.pendingResolveUrl))
                )

            val rawCachedEpStreams = ep.streams.filter { !isTorrentStream(it) }.ifEmpty {
                if (epHasRealLink) listOf(ep.stream) else emptyList()
            }
            val alignedCached = MoviesRepository.alignStreamsForEpisode(
                rawCachedEpStreams,
                season = ep.season,
                episode = ep.episode
            )
            val hasExactSingleEpCached = alignedCached.any { st ->
                st.season == ep.season && st.episode == ep.episode &&
                    (st.episodeEnd == null || st.episodeEnd == ep.episode)
            }

            _uiState.update { st ->
                st.copy(
                    selectedEpisodeId = ep.id,
                    episodeStreamsLoading = !hasExactSingleEpCached || !autoPlay,
                    movieStreams = alignedCached
                )
            }

            // If user tapped Play and we already have an exact single-episode link, launch immediately
            val merged = if (autoPlay && hasExactSingleEpCached) {
                alignedCached
            } else {
                val fetched = MoviesRepository.getStreams(appContext, movie, ep.season, ep.episode)
                    .filter { !isTorrentStream(it) }
                MoviesRepository.alignStreamsForEpisode(
                    alignedCached + fetched,
                    season = ep.season,
                    episode = ep.episode
                )
            }

            _uiState.update { st ->
                val updatedEps = if (merged.isNotEmpty()) {
                    st.movieEpisodes.map { cur ->
                        if (cur.id == ep.id) {
                            val top = merged.first()
                            cur.copy(
                                stream = top,
                                streams = merged,
                                linkCount = merged.size,
                                qualityLabel = top.qualityLabel,
                                audioLabel = top.audioLabel,
                                sizeLabel = top.sizeLabel ?: cur.sizeLabel,
                                hasDirectStream = merged.isNotEmpty(),
                                hasTorrent = false
                            )
                        } else cur
                    }
                } else st.movieEpisodes
                val updatedSeasonDetails = st.movieSeasonDetails.map { info ->
                    val epsInSeason = updatedEps.filter { it.season == info.season }
                    info.copy(readyLinksCount = epsInSeason.count { it.linkCount > 0 })
                }
                st.copy(
                    movieEpisodes = updatedEps,
                    movieSeasonDetails = updatedSeasonDetails,
                    movieStreams = merged,
                    episodeStreamsLoading = false
                )
            }

            if (autoPlay) {
                val playable = merged.firstOrNull {
                    !it.isTorrentFile && !it.directUrl.isNullOrBlank() && !isTorrentUrl(it.directUrl)
                } ?: merged.firstOrNull {
                    !it.isTorrentFile && !it.pendingResolveUrl.isNullOrBlank() && !isTorrentUrl(it.pendingResolveUrl)
                }
                if (playable != null) {
                    val sPad = ep.season.toString().padStart(2, '0')
                    val ePad = ep.episode.toString().padStart(2, '0')
                    val epSuffix = ep.episodeTitle?.takeIf { t -> t.isNotBlank() && !t.startsWith("Episode ", true) }
                        ?.let { " · $it" }.orEmpty()
                    playMovieStream(
                        movie = movie,
                        stream = playable,
                        allCandidates = merged,
                        episodeCode = "S${sPad}E${ePad}",
                        displayTitleOverride = "${movie.name} · S${sPad}E${ePad}$epSuffix"
                    )
                } else {
                    showToast("No direct stream found for ${ep.label}. Try another mirror or refresh mirrors in Settings.")
                }
            } else if (merged.isEmpty()) {
                showToast("No links found yet for S${ep.season.toString().padStart(2, '0')}E${ep.episode.toString().padStart(2, '0')}")
            }
        }
    }

    fun cancelMovieDownload(streamId: String) {
        downloadResolveJobs.remove(streamId)?.cancel()
        downloadManager.cancelDownload(streamId)
        showToast("Download cancelled")
    }

    fun downloadMovieStream(movie: MovieCatalogItem, stream: MovieStreamOption) {
        val current = _uiState.value.activeDownloads[stream.id]
        if (current != null && (current.phase == DownloadPhase.RESOLVING || current.phase == DownloadPhase.DOWNLOADING)) {
            cancelMovieDownload(stream.id)
            return
        }
        if (isTorrentStream(stream)) {
            showToast("Torrent links are disabled")
            return
        }
        downloadResolveJobs.remove(stream.id)?.cancel()
        val job = viewModelScope.launch {
            try {
                val baseTitle = "${movie.name} · ${stream.qualityLabel}"
                downloadManager.markResolving(stream.id, baseTitle)
                var finalUrl = stream.directUrl
            var cookie: String? = null
            var referer = stream.referer
            var origin: String? = null
            var userAgent = stream.userAgent
            var resolvedFilename = stream.filename

            if (finalUrl.isNullOrBlank() || stream.needsResolve) {
                val toResolve = stream.pendingResolveUrl ?: stream.directUrl ?: stream.fallbackOpenUrl
                if (!toResolve.isNullOrBlank()) {
                    if (isTorrentUrl(toResolve)) {
                        downloadManager.markFailed(stream.id, baseTitle, "Torrent links are disabled")
                        showToast("Torrent links are disabled")
                        return@launch
                    }
                    val res = StreamExtractor.resolveDirectLink(toResolve, stream.referer)
                    if (res.ok && !res.finalUrl.isNullOrBlank()) {
                        finalUrl = res.finalUrl
                        cookie = res.cookie
                        referer = res.referer ?: referer
                        origin = res.origin ?: origin
                        userAgent = res.userAgent ?: userAgent
                        resolvedFilename = res.filename ?: resolvedFilename
                    } else if (res.blockedByCaptcha) {
                        downloadManager.markFailed(stream.id, baseTitle, "Host requires CAPTCHA verification")
                        showToast("Source requires CAPTCHA; try another direct link")
                        return@launch
                    }
                }
            } else if (ConnectivityRepository.isPublicHttpUrl(finalUrl) && !isTorrentUrl(finalUrl)) {
                // Pre-flight check pre-populated URLs (handles redirects, 403/401, HTML wrappers, and JSON endpoints)
                val verified = withContext(Dispatchers.IO) {
                    runCatching {
                        val reqHeaders = LinkedHashMap<String, String>()
                        reqHeaders["Range"] = "bytes=0-511"
                        referer?.takeIf { it.isNotBlank() }?.let { ref ->
                            reqHeaders["Referer"] = ref
                            ConnectivityRepository.deriveOrigin(ref)?.let { reqHeaders["Origin"] = it }
                        }
                        ConnectivityRepository.getMergedCookieHeader(finalUrl, referer)?.let {
                            reqHeaders["Cookie"] = it
                        }
                        ConnectivityRepository.executeManualRequest("GET", finalUrl!!, reqHeaders, timeoutMs = 4500).use { resp ->
                            val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                            val bodyPrefix = if ("text/" in ct || "json" in ct || "html" in ct) {
                                resp.body?.string()?.take(2048).orEmpty()
                            } else ""
                            Triple(resp.code, ct, bodyPrefix to resp.header("Location"))
                        }
                    }.getOrNull()
                }
                if (verified != null) {
                    val (code, ct, pair) = verified
                    val (prefix, loc) = pair
                    val isManifest = prefix.trimStart().startsWith("#EXTM3U", ignoreCase = true)
                    val needsReResolve = code == 401 || code == 403 || code in 300..399 ||
                        (!isManifest && ("text/html" in ct || "application/json" in ct || "text/plain" in ct))
                    if (needsReResolve) {
                        val target = if (code in 300..399 && !loc.isNullOrBlank()) {
                            runCatching { java.net.URI.create(finalUrl).resolve(loc).toString() }.getOrDefault(finalUrl!!)
                        } else finalUrl!!
                        val res = StreamExtractor.resolveDirectLink(target, referer ?: finalUrl)
                        if (res.ok && !res.finalUrl.isNullOrBlank()) {
                            finalUrl = res.finalUrl
                            cookie = res.cookie
                            referer = res.referer ?: referer
                            origin = res.origin ?: origin
                            userAgent = res.userAgent ?: userAgent
                            resolvedFilename = res.filename ?: resolvedFilename
                        } else if (res.blockedByCaptcha) {
                            downloadManager.markFailed(stream.id, baseTitle, "Host requires CAPTCHA verification")
                            showToast("Source requires CAPTCHA; try another direct link")
                            return@launch
                        } else if (code == 401 || code == 403 || "text/html" in ct || "application/json" in ct) {
                            finalUrl = null
                        }
                    }
                }
            }

            val url = finalUrl
            if (url.isNullOrBlank() || !ConnectivityRepository.isPublicHttpUrl(url)) {
                val msg = "Direct download link unavailable on this mirror — try another server"
                downloadManager.markFailed(stream.id, baseTitle, msg)
                showToast(msg)
                return@launch
            }
            val lowUrl = url.lowercase(Locale.US)
            if (".mpd" in lowUrl) {
                val msg = "DASH stream cannot be downloaded directly — try another mirror"
                downloadManager.markFailed(stream.id, baseTitle, msg)
                showToast(msg)
                return@launch
            }

            val fallbackExt = if (".m3u8" in lowUrl || "/hls/" in lowUrl) {
                "ts"
            } else {
                Regex("\\.(mp4|mkv|webm|mov|m4v|avi|ts)(?:[?#]|$)", RegexOption.IGNORE_CASE)
                    .find(lowUrl)?.groupValues?.getOrNull(1)?.lowercase(Locale.US) ?: "mp4"
            }
            val safeName = MediaDownloadManager.sanitizeFileName(
                rawName = resolvedFilename ?: "${movie.name}_${stream.qualityLabel}",
                fallbackExt = fallbackExt
            )

            val resolvedOrigin = origin
                ?: ConnectivityRepository.deriveOrigin(referer)
                ?: if (".m3u8" in lowUrl || "/hls/" in lowUrl ||
                    stream.sourceAddon.contains("NetMirror", ignoreCase = true)
                ) {
                    ConnectivityRepository.deriveOrigin(url)
                } else null

            if (!currentCoroutineContext().isActive || downloadManager.isCancelled(stream.id)) {
                return@launch
            }
            showToast("Downloading $safeName to Downloads/MXStudio")
            downloadManager.startDownload(
                streamId = stream.id,
                title = "${movie.name} (${stream.qualityLabel})",
                rawUrl = url,
                suggestedFileName = safeName,
                qualityLabel = stream.qualityLabel,
                audioLabel = stream.audioLabel,
                referer = referer,
                origin = resolvedOrigin,
                cookie = cookie,
                userAgent = userAgent,
                thumbnailUrl = movie.posterUrl ?: movie.backgroundUrl,
                onCompleted = { mediaItem, savedName ->
                    updatePersisted(saveNow = true) { st ->
                        val nextLib = if (st.libraryItems.any { it.id == mediaItem.id || it.sourceUrl == mediaItem.sourceUrl }) {
                            st.libraryItems
                        } else {
                            listOf(mediaItem) + st.libraryItems
                        }
                        st.copy(libraryItems = nextLib)
                    }
                    showToast("Downloaded $savedName · Available in Videos → Downloads")
                },
                onFailed = { errMsg ->
                    if (!downloadManager.isCancelled(stream.id)) {
                        showToast("Download failed: $errMsg")
                    }
                }
            )
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                val thisJob = currentCoroutineContext()[Job]
                if (thisJob != null) {
                    downloadResolveJobs.remove(stream.id, thisJob)
                }
            }
        }
        downloadResolveJobs[stream.id] = job
    }

    private fun isTorrentUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val low = url.lowercase(Locale.US)
        return low.startsWith("magnet:") ||
            ".torrent" in low ||
            "attachment.php" in low ||
            "applications/core/interface/file" in low
    }

    private fun isTorrentStream(stream: MovieStreamOption): Boolean {
        if (stream.isTorrentFile) return true
        val hasDirectHttp = !stream.directUrl.isNullOrBlank() && !isTorrentUrl(stream.directUrl)
        val hasDirectHost = !stream.pendingResolveUrl.isNullOrBlank() && !isTorrentUrl(stream.pendingResolveUrl)
        if (hasDirectHttp || hasDirectHost) return false
        return !stream.infoHash.isNullOrBlank() ||
            !stream.magnetUri.isNullOrBlank() ||
            isTorrentUrl(stream.pendingResolveUrl) ||
            isTorrentUrl(stream.directUrl)
    }

    fun cancelTorrentStream() {
        torrentObserverJob?.cancel()
        torrentObserverJob = null
        torrentEngine.stopAndCleanup()
        _uiState.update { it.copy(torrentState = TorrentStreamState()) }
    }

    fun openActiveTorrentExternally() {
        val magnet = _uiState.value.torrentState.magnetFallbackUri
        closePlayerCompletely()
        if (!magnet.isNullOrBlank()) {
            _uiState.update { it.copy(pendingExternalUri = magnet) }
        } else {
            showToast("No external magnet URI available for this stream")
        }
    }

    fun retryActiveTorrent() {
        val last = lastTorrentLaunch ?: return
        startInAppTorrentStream(
            movie = last.movie,
            stream = last.stream,
            allCandidates = last.allCandidates,
            episodeCode = last.episodeCode,
            displayTitleOverride = last.displayTitleOverride
        )
    }

    private fun startInAppTorrentStream(
        movie: MovieCatalogItem?,
        stream: MovieStreamOption,
        allCandidates: List<MovieStreamOption>,
        episodeCode: String?,
        displayTitleOverride: String?
    ) {
        lastTorrentLaunch = TorrentLaunchRequest(
            movie = movie,
            stream = stream,
            allCandidates = allCandidates,
            episodeCode = episodeCode,
            displayTitleOverride = displayTitleOverride
        )
        closeInlineTrailer()
        playerController.resetSnapshotForPendingStream()
        torrentObserverJob?.cancel()

        val selectedEp = if (episodeCode == null && _uiState.value.selectedEpisodeId != null) {
            _uiState.value.movieEpisodes.firstOrNull { it.id == _uiState.value.selectedEpisodeId }
        } else null
        val resolvedEpCode = episodeCode ?: selectedEp?.let { ep ->
            "S${ep.season.toString().padStart(2, '0')}E${ep.episode.toString().padStart(2, '0')}"
        }
        val title = displayTitleOverride
            ?: selectedEp?.let { "${movie?.name ?: stream.title} · $resolvedEpCode" }
            ?: movie?.name
            ?: stream.title

        val magnetOrHash = stream.magnetUri?.trim()?.takeIf { it.isNotBlank() }
            ?: stream.infoHash?.trim()?.takeIf { it.isNotBlank() }
            ?: stream.pendingResolveUrl?.trim()?.takeIf { it.startsWith("magnet:", true) }
            ?: stream.directUrl?.trim()?.takeIf { it.startsWith("magnet:", true) }
        val torrentHttpUrl = stream.pendingResolveUrl?.trim()?.takeIf {
            it.startsWith("http", true) && isTorrentUrl(it)
        } ?: stream.directUrl?.trim()?.takeIf {
            it.startsWith("http", true) && isTorrentUrl(it)
        }

        val savedProg = if (movie != null && resolvedEpCode == null) {
            _uiState.value.persisted.movieProgressMap[movie.id]
        } else null
        val idx = allCandidates.indexOfFirst { it.id == stream.id }.coerceAtLeast(0)
        val mediaId = when {
            movie != null && resolvedEpCode != null -> "movie-${movie.id}-ep-$resolvedEpCode"
            movie != null -> "movie-${movie.id}"
            else -> "torrent-${Integer.toHexString(title.hashCode())}"
        }
        val pendingItem = MediaItem(
            id = mediaId,
            title = title,
            artist = stream.providerName,
            album = "${stream.qualityLabel} · ${stream.audioLabel} · In-App Torrent",
            filename = stream.filename ?: "$title.mkv",
            folder = movie?.catalogSource ?: "Torrent Streams",
            kind = MediaKind.VIDEO,
            resumeSec = savedProg?.resumeSec ?: 0.0,
            resolution = stream.qualityLabel,
            codec = stream.audioLabel,
            thumbnailUrl = movie?.posterUrl ?: movie?.backgroundUrl,
            sourceUrl = null
        )

        // Immediately enter the integrated video player while torrent metadata/pieces load
        _uiState.update {
            it.copy(
                activePlayerRequest = PlayerLaunchRequest(
                    item = pendingItem,
                    movieMeta = movie,
                    candidateStreams = allCandidates,
                    activeCandidateIndex = idx
                ),
                isMiniPlayer = false,
                torrentState = TorrentStreamState(
                    phase = TorrentPhase.FETCHING_METADATA,
                    title = title,
                    progressPercent = 0,
                    magnetFallbackUri = magnetOrHash?.let { TorrentStreamEngine.normalizeMagnetOrHash(it, title) },
                    isActive = true
                )
            )
        }

        val stateFlow = runCatching {
            torrentEngine.startMagnetOrTorrent(
                magnetOrHash = magnetOrHash,
                torrentUrl = torrentHttpUrl,
                referer = stream.referer,
                title = title,
                preferredFileIdx = stream.fileIdx,
                preferredEpisodeCode = resolvedEpCode
            )
        }.getOrElse { err ->
            _uiState.update {
                it.copy(
                    torrentState = TorrentStreamState(
                        phase = TorrentPhase.ERROR,
                        title = title,
                        errorMessage = "Could not start torrent stream: ${err.message ?: "error"}",
                        isActive = true
                    )
                )
            }
            return
        }

        var launchedPlayback = false
        torrentObserverJob = viewModelScope.launch {
            runCatching {
                stateFlow.collect { tState ->
                    _uiState.update { it.copy(torrentState = tState) }
                    if (!launchedPlayback && tState.phase == TorrentPhase.READY && !tState.localStreamUrl.isNullOrBlank()) {
                        launchedPlayback = true
                        val readyItem = pendingItem.copy(
                            filename = tState.fileName.ifBlank { pendingItem.filename },
                            sourceUrl = tState.localStreamUrl
                        )
                        playMediaItem(
                            item = readyItem,
                            movieMeta = movie,
                            candidateStreams = allCandidates,
                            candidateIndex = idx
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        torrentState = it.torrentState.copy(
                            phase = TorrentPhase.ERROR,
                            errorMessage = err.message ?: "Torrent stream interrupted",
                            isActive = true
                        )
                    )
                }
            }
        }
    }

    private data class VerifiedPlayableStream(
        val url: String,
        val referer: String?,
        val origin: String?,
        val cookie: String?,
        val userAgent: String?,
        val filename: String?,
        val blockedByCaptcha: Boolean = false
    )

    private suspend fun probeAndRepairPlayableUrl(
        initialUrl: String,
        initialReferer: String?,
        initialOrigin: String?,
        initialCookie: String?,
        initialUserAgent: String?,
        initialFilename: String?,
        allowInterstitialResolve: Boolean = true
    ): VerifiedPlayableStream? = withContext(Dispatchers.IO) {
        var curUrl = ConnectivityRepository.sanitizeUrl(initialUrl)
        var curReferer = initialReferer?.takeIf { it.isNotBlank() }
        var curOrigin = initialOrigin?.takeIf { it.isNotBlank() }
        var curCookie = initialCookie?.takeIf { it.isNotBlank() }
        var curUa = initialUserAgent?.takeIf { it.isNotBlank() }
        var curFilename = initialFilename?.takeIf { it.isNotBlank() }

        fun isCorsStreamingUrl(u: String): Boolean {
            val low = u.lowercase(Locale.US)
            return ".m3u8" in low || ".mpd" in low || "/hls/" in low || "master.txt" in low ||
                "netmirror" in low || "netfree" in low
        }

        suspend fun runProbe(
            targetUrl: String,
            ref: String?,
            orig: String?,
            ua: String?
        ): Pair<Int, Triple<String, String, Long>>? {
            var active = targetUrl
            var activeRef = ref
            for (attempt in 0 until 4) {
                val res = runCatching {
                    val reqHeaders = LinkedHashMap<String, String>()
                    reqHeaders["Range"] = "bytes=0-1023"
                    if (!ua.isNullOrBlank()) reqHeaders["User-Agent"] = ua
                    activeRef?.takeIf { it.isNotBlank() }?.let { r ->
                        reqHeaders["Referer"] = r
                        if (isCorsStreamingUrl(active)) {
                            (orig ?: ConnectivityRepository.deriveOrigin(r))?.let { reqHeaders["Origin"] = it }
                        }
                    }
                    ConnectivityRepository.getMergedCookieHeader(active, activeRef)?.let {
                        reqHeaders["Cookie"] = it
                    }
                    ConnectivityRepository.executeManualRequest("GET", active, reqHeaders, timeoutMs = 4000).use { resp ->
                        val code = resp.code
                        if (code in 300..399) {
                            val loc = resp.header("Location")?.trim()
                            return@use code to Triple("redirect:$loc", "", -1L)
                        }
                        val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                        val cl = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                        val bodyPrefix = runCatching { resp.peekBody(512).string() }.getOrDefault("")
                        code to Triple(ct, bodyPrefix, cl)
                    }
                }.getOrNull() ?: return null

                val (code, triple) = res
                val (ct, bodyPrefix, cl) = triple
                if (code in 300..399 && ct.startsWith("redirect:")) {
                    val rawLoc = ct.removePrefix("redirect:").trim()
                    val nextLoc = rawLoc.takeIf { it.isNotEmpty() }?.let {
                        runCatching { java.net.URI.create(active).resolve(it.replace(" ", "%20")).toString() }.getOrNull()
                    }
                    if (nextLoc != null && ConnectivityRepository.isPublicHttpUrl(nextLoc)) {
                        activeRef = active
                        active = ConnectivityRepository.sanitizeUrl(nextLoc)
                        curUrl = active
                        continue
                    }
                    return null
                }
                return code to Triple(ct, bodyPrefix, cl)
            }
            return null
        }

        val firstProbe = runProbe(curUrl, curReferer, curOrigin, curUa)
        if (firstProbe != null) {
            val (code, triple) = firstProbe
            val (ct, prefix, cl) = triple
            val trimmedPrefix = prefix.trimStart()
            val lowPrefix = trimmedPrefix.lowercase(Locale.US)
            val isManifest = lowPrefix.startsWith("#extm3u")
            val isHtmlOrTextError = !isManifest && (
                "text/html" in ct || "xhtml" in ct || "application/json" in ct || "text/plain" in ct ||
                    lowPrefix.startsWith("<!doctype") || lowPrefix.startsWith("<html") ||
                    lowPrefix.startsWith("<head") || lowPrefix.startsWith("<script") ||
                    lowPrefix.startsWith("{\"error") || lowPrefix == "file not found"
                )
            val isTinyDeadStub = cl in 0L..511L && !isManifest

            if ((code == 200 || code == 206) && !isHtmlOrTextError && !isTinyDeadStub) {
                return@withContext VerifiedPlayableStream(
                    url = curUrl,
                    referer = curReferer,
                    origin = if (isCorsStreamingUrl(curUrl)) curOrigin else null,
                    cookie = curCookie,
                    userAgent = curUa,
                    filename = curFilename
                )
            }

            if (isHtmlOrTextError && allowInterstitialResolve) {
                val res = StreamExtractor.resolveDirectLink(curUrl, curReferer ?: curUrl)
                if (res.ok && !res.finalUrl.isNullOrBlank()) {
                    return@withContext probeAndRepairPlayableUrl(
                        initialUrl = res.finalUrl,
                        initialReferer = res.referer ?: curReferer,
                        initialOrigin = res.origin,
                        initialCookie = res.cookie ?: curCookie,
                        initialUserAgent = res.userAgent ?: curUa,
                        initialFilename = res.filename ?: curFilename,
                        allowInterstitialResolve = false
                    )
                }
                if (res.blockedByCaptcha) {
                    return@withContext VerifiedPlayableStream(
                        url = curUrl,
                        referer = curReferer,
                        origin = curOrigin,
                        cookie = curCookie,
                        userAgent = curUa,
                        filename = curFilename,
                        blockedByCaptcha = true
                    )
                }
                return@withContext null
            }

            // Try clean headers (no Origin, no cross-site Referer) when CDN blocks hotlink headers (400/401/403/416)
            if (code in setOf(400, 401, 403, 416) || isTinyDeadStub) {
                val cleanAttempts = listOf(
                    null to ConnectivityRepository.DESKTOP_BROWSER_UA,
                    ConnectivityRepository.deriveOrigin(curUrl)?.let { "$it/" } to ConnectivityRepository.BROWSER_UA
                )
                for ((altRef, altUa) in cleanAttempts) {
                    val altProbe = runProbe(curUrl, altRef, null, altUa) ?: continue
                    val (aCode, aTriple) = altProbe
                    val (aCt, aPrefix, aCl) = aTriple
                    val aLow = aPrefix.trimStart().lowercase(Locale.US)
                    val aManifest = aLow.startsWith("#extm3u")
                    val aHtml = !aManifest && (
                        "text/html" in aCt || "xhtml" in aCt || "application/json" in aCt ||
                            aLow.startsWith("<!doctype") || aLow.startsWith("<html") || aLow.startsWith("<script")
                        )
                    if ((aCode == 200 || aCode == 206) && !aHtml && !(aCl in 0L..511L && !aManifest)) {
                        return@withContext VerifiedPlayableStream(
                            url = curUrl,
                            referer = altRef,
                            origin = if (isCorsStreamingUrl(curUrl)) ConnectivityRepository.deriveOrigin(altRef ?: curUrl) else null,
                            cookie = curCookie,
                            userAgent = altUa,
                            filename = curFilename
                        )
                    }
                }
                if (allowInterstitialResolve && (code == 403 || code == 401)) {
                    val res = StreamExtractor.resolveDirectLink(curUrl, curReferer ?: curUrl)
                    if (res.ok && !res.finalUrl.isNullOrBlank()) {
                        return@withContext probeAndRepairPlayableUrl(
                            initialUrl = res.finalUrl,
                            initialReferer = res.referer ?: curReferer,
                            initialOrigin = res.origin,
                            initialCookie = res.cookie ?: curCookie,
                            initialUserAgent = res.userAgent ?: curUa,
                            initialFilename = res.filename ?: curFilename,
                            allowInterstitialResolve = false
                        )
                    }
                }
            }

            if (code >= 400 || isTinyDeadStub) {
                return@withContext null
            }
        }

        // Probe timed out / failed to respond
        null
    }

    private suspend fun resolveAndVerifyCandidate(stream: MovieStreamOption): VerifiedPlayableStream? {
        var finalUrl = stream.directUrl
        var cookie: String? = null
        var referer = stream.referer
        var origin: String? = null
        var userAgent = stream.userAgent
        var resolvedFilename = stream.filename

        if (finalUrl.isNullOrBlank() || stream.needsResolve) {
            val toResolve = stream.pendingResolveUrl ?: stream.directUrl ?: stream.fallbackOpenUrl
            if (toResolve.isNullOrBlank() || isTorrentUrl(toResolve)) return null
            val res = StreamExtractor.resolveDirectLink(toResolve, stream.referer)
            if (res.ok && !res.finalUrl.isNullOrBlank()) {
                finalUrl = res.finalUrl
                cookie = res.cookie
                referer = res.referer ?: referer
                origin = res.origin
                userAgent = res.userAgent ?: userAgent
                resolvedFilename = res.filename ?: resolvedFilename
            } else if (res.blockedByCaptcha) {
                return VerifiedPlayableStream(
                    url = toResolve,
                    referer = referer,
                    origin = origin,
                    cookie = cookie,
                    userAgent = userAgent,
                    filename = resolvedFilename,
                    blockedByCaptcha = true
                )
            } else {
                return null
            }
        }

        val candidateUrl = finalUrl ?: return null
        if (!ConnectivityRepository.isPublicHttpUrl(candidateUrl) || isTorrentUrl(candidateUrl)) return null
        return probeAndRepairPlayableUrl(
            initialUrl = candidateUrl,
            initialReferer = referer,
            initialOrigin = origin,
            initialCookie = cookie,
            initialUserAgent = userAgent,
            initialFilename = resolvedFilename,
            allowInterstitialResolve = true
        )
    }

    private fun isSub720pCandidate(stream: MovieStreamOption): Boolean {
        if (MoviesRepository.isSub720pQualityLabel(stream.qualityLabel)) return true
        val meta = "${stream.title} ${stream.attachmentTag.orEmpty()} ${stream.filename.orEmpty()}"
        return MoviesRepository.hasSub720pMarker(meta)
    }

    private fun playbackPriorityScore(stream: MovieStreamOption): Int {
        val q = stream.qualityLabel.uppercase(Locale.US).trim()
        val qualityPts = when {
            q in setOf("1080P", "FHD", "FULL HD", "FULLHD", "1920X1080") -> 4000
            q in setOf("4K", "2160P", "UHD") -> 3200
            q in setOf("720P", "1280X720") -> 2500
            isSub720pCandidate(stream) -> 200
            q == "HD" -> 1600
            else -> 1400
        }
        val directPts = if (!stream.directUrl.isNullOrBlank() && !stream.needsResolve) 300 else 0
        val providerLow = "${stream.providerName} ${stream.pendingResolveUrl.orEmpty()} ${stream.directUrl.orEmpty()}".lowercase(Locale.US)
        val fastHostPts = if ("streamcash" in providerLow || "onestream" in providerLow ||
            "fastbytes" in providerLow || "pixeldrain" in providerLow || "gofile" in providerLow ||
            "download.isaidub" in providerLow
        ) 120 else 0
        val audioPts = if ("tamil" in stream.audioLabel.lowercase(Locale.US)) 50 else 0
        return qualityPts + directPts + fastHostPts + audioPts
    }

    fun playMovieStream(
        movie: MovieCatalogItem,
        stream: MovieStreamOption,
        allCandidates: List<MovieStreamOption>,
        episodeCode: String? = null,
        displayTitleOverride: String? = null,
        resetFailures: Boolean = true
    ) {
        if (isTorrentStream(stream)) {
            showToast("Torrent links are disabled — use direct streams")
            return
        }
        cancelTorrentStream()
        if (resetFailures) {
            failedPlayerCandidateIds.clear()
        }
        viewModelScope.launch {
            closeInlineTrailer()
            _uiState.update { it.copy(resolvingStreamId = stream.id) }

            val orderedToTry = buildList {
                add(stream)
                val remaining = allCandidates.filter { cand ->
                    cand.id != stream.id && cand.id !in failedPlayerCandidateIds && !isTorrentStream(cand)
                }
                val hdOnly = remaining.filter { !isSub720pCandidate(it) }
                val fallbackPool = if (hdOnly.isNotEmpty() || !isSub720pCandidate(stream)) hdOnly else remaining
                for (cand in fallbackPool.sortedByDescending { playbackPriorityScore(it) }) {
                    add(cand)
                    if (size >= 12) break
                }
            }

            var winningStream: MovieStreamOption? = null
            var winningVerified: VerifiedPlayableStream? = null
            var sawCaptcha = false

            for (cand in orderedToTry) {
                if (cand.id != stream.id) {
                    _uiState.update { it.copy(resolvingStreamId = cand.id) }
                }
                val verified = resolveAndVerifyCandidate(cand)
                if (verified != null && !verified.blockedByCaptcha) {
                    winningStream = cand
                    winningVerified = verified
                    break
                } else {
                    failedPlayerCandidateIds.add(cand.id)
                    if (verified?.blockedByCaptcha == true) sawCaptcha = true
                }
            }

            _uiState.update { it.copy(resolvingStreamId = null) }
            val activeStream = winningStream
            val verified = winningVerified
            if (activeStream == null || verified == null) {
                showToast(
                    if (sawCaptcha) "Source requires CAPTCHA verification; try another stream"
                    else "Stream link unavailable on tried mirrors; try another server"
                )
                return@launch
            }
            if (activeStream.id != stream.id) {
                showToast("Primary link unavailable — playing ${activeStream.providerName}")
            }

            val finalUrl = verified.url
            val referer = verified.referer
            val userAgent = verified.userAgent
            val resolvedFilename = verified.filename
            if (isTorrentUrl(finalUrl)) {
                startInAppTorrentStream(
                    movie,
                    activeStream.copy(directUrl = null, pendingResolveUrl = finalUrl, isTorrentFile = true),
                    allCandidates,
                    episodeCode,
                    displayTitleOverride
                )
                return@launch
            }

            val mergedCookie = listOfNotNull(
                verified.cookie?.takeIf { it.isNotBlank() },
                ConnectivityRepository.getMergedCookieHeader(finalUrl, referer)
            ).flatMap { it.split(';') }
                .map { it.trim() }
                .filter { '=' in it }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
                .takeIf { it.isNotEmpty() }
                ?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

            val finalLow = finalUrl.lowercase(Locale.US)
            val needsCorsOrigin = ".m3u8" in finalLow || ".mpd" in finalLow ||
                "/hls/" in finalLow || "master.txt" in finalLow ||
                activeStream.sourceAddon.contains("NetMirror", ignoreCase = true)
            val resolvedOrigin = if (needsCorsOrigin) {
                verified.origin
                    ?: ConnectivityRepository.deriveOrigin(referer)
                    ?: ConnectivityRepository.deriveOrigin(finalUrl)
            } else null

            cancelTorrentStream()
            val selectedEp = if (episodeCode == null && _uiState.value.selectedEpisodeId != null) {
                _uiState.value.movieEpisodes.firstOrNull { it.id == _uiState.value.selectedEpisodeId }
            } else null
            val resolvedEpCode = episodeCode ?: selectedEp?.let { ep ->
                "S${ep.season.toString().padStart(2, '0')}E${ep.episode.toString().padStart(2, '0')}"
            }
            val savedProg = if (resolvedEpCode == null) _uiState.value.persisted.movieProgressMap[movie.id] else null
            val idx = allCandidates.indexOfFirst { it.id == activeStream.id }.coerceAtLeast(0)
            val mediaId = if (resolvedEpCode != null) "movie-${movie.id}-ep-$resolvedEpCode" else "movie-${movie.id}"
            val resolvedTitle = displayTitleOverride
                ?: selectedEp?.let { "${movie.name} · $resolvedEpCode" }
                ?: movie.name
            val item = MediaItem(
                id = mediaId,
                title = resolvedTitle,
                artist = activeStream.providerName,
                album = "${activeStream.qualityLabel} · ${activeStream.audioLabel}",
                filename = resolvedFilename ?: "$resolvedTitle.mkv",
                folder = movie.catalogSource,
                kind = MediaKind.VIDEO,
                resumeSec = savedProg?.resumeSec ?: 0.0,
                resolution = activeStream.qualityLabel,
                codec = activeStream.audioLabel,
                thumbnailUrl = movie.posterUrl ?: movie.backgroundUrl,
                sourceUrl = finalUrl,
                streamReferer = referer,
                streamOrigin = resolvedOrigin,
                streamUserAgent = userAgent ?: ConnectivityRepository.DESKTOP_BROWSER_UA,
                streamCookie = mergedCookie
            )
            playMediaItem(
                item = item,
                movieMeta = movie,
                candidateStreams = allCandidates,
                candidateIndex = idx
            )
        }
    }

    fun switchMovieCandidateStream(index: Int) {
        val req = _uiState.value.activePlayerRequest ?: return
        val movie = req.movieMeta ?: return
        val target = req.candidateStreams.getOrNull(index) ?: return
        val epCode = req.item.id.substringAfter("-ep-", "").takeIf { it.isNotBlank() }
        val titleOverride = if (epCode != null) req.item.title else null
        failedPlayerCandidateIds.remove(target.id)
        playMovieStream(
            movie,
            target,
            req.candidateStreams,
            episodeCode = epCode,
            displayTitleOverride = titleOverride,
            resetFailures = false
        )
    }

    fun tryNextCandidateOnPlaybackError() {
        val req = _uiState.value.activePlayerRequest ?: return
        val movie = req.movieMeta ?: return
        val cur = req.candidateStreams.getOrNull(req.activeCandidateIndex)
        if (cur != null) failedPlayerCandidateIds.add(cur.id)
        if (failedPlayerCandidateIds.size >= 10) return
        val remaining = req.candidateStreams.filter { cand ->
            cand.id !in failedPlayerCandidateIds && !isTorrentStream(cand)
        }
        val hdPool = remaining.filter { !isSub720pCandidate(it) }
        val pool = if (hdPool.isNotEmpty()) hdPool else remaining
        val next = pool.maxByOrNull { playbackPriorityScore(it) } ?: return
        val epCode = req.item.id.substringAfter("-ep-", "").takeIf { it.isNotBlank() }
        val titleOverride = if (epCode != null) req.item.title else null
        playMovieStream(
            movie = movie,
            stream = next,
            allCandidates = req.candidateStreams,
            episodeCode = epCode,
            displayTitleOverride = titleOverride,
            resetFailures = false
        )
    }

    // ==================== SETTINGS, CONNECTIVITY & MIRRORS ====================

    fun updateSettings(transform: (PlayerSettings) -> PlayerSettings) {
        updatePersisted { st -> st.copy(settings = transform(st.settings)) }
    }

    fun updateSavedBrightness(value: Float) {
        val clamped = value.coerceIn(0.02f, 1.0f)
        updatePersisted { st ->
            st.copy(settings = st.settings.copy(lastBrightness = clamped))
        }
    }

    fun updateVideoPictureSettings(next: VideoPictureSettings) {
        updatePersisted { st ->
            st.copy(settings = st.settings.copy(videoPictureSettings = next))
        }
        playerController.updateVideoPictureSettings(next, allowReconfigure = true)
    }

    fun setAutoEnhanceLowRes(enabled: Boolean) {
        updateSettings { it.copy(autoEnhanceLowRes = enabled) }
    }

    fun setAppLanguage(lang: AppLanguage) {
        updateSettings { it.copy(language = lang) }
    }

    fun updateConnectivitySettings(next: ConnectivitySettings) {
        val saved = ConnectivityRepository.updateSettings(next)
        _uiState.update {
            it.copy(
                connectivitySettings = saved,
                connectivityLogs = ConnectivityRepository.getLogs()
            )
        }
    }

    fun runDnsProbe() {
        viewModelScope.launch {
            val proto = _uiState.value.connectivitySettings.dnsProtocol
            val results = ConnectivityRepository.checkAllDnsProviders(proto)
            _uiState.update {
                it.copy(
                    dnsHealthList = results,
                    connectivityLogs = ConnectivityRepository.getLogs()
                )
            }
        }
    }

    fun runUrlDiagnostic(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(diagnosticRunning = true) }
            val res = ConnectivityRepository.diagnoseUrl(url)
            _uiState.update {
                it.copy(
                    diagnosticResult = res,
                    diagnosticRunning = false,
                    connectivityLogs = ConnectivityRepository.getLogs()
                )
            }
        }
    }

    fun runHealthSweep() {
        viewModelScope.launch {
            val recs = ConnectivityRepository.runHealthSweep()
            _uiState.update {
                it.copy(
                    healthRecords = recs,
                    connectivityLogs = ConnectivityRepository.getLogs()
                )
            }
            showToast("Completed health check across ${recs.size} endpoints")
        }
    }

    fun clearConnectivityLogs() {
        ConnectivityRepository.clearLogs()
        _uiState.update { it.copy(connectivityLogs = emptyList()) }
    }

    fun refreshMirrors(onlySource: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(mirrorsRefreshing = true) }
            val list = MoviesRepository.refreshAllMirrors(appContext, onlySource)
            _uiState.update { it.copy(mirrorsStatus = list, mirrorsRefreshing = false) }
            showToast("Verified active movie mirrors")
        }
    }

    fun configureMirror(source: String, origin: String?, clear: Boolean) {
        val list = MoviesRepository.configureMirror(appContext, source, origin, clear)
        _uiState.update { it.copy(mirrorsStatus = list) }
        showToast(if (clear) "Reset mirror for $source" else "Saved mirror for $source")
    }

    fun saveScraperConfig(config: ScraperConfigPayload) {
        val saved = MoviesRepository.saveScraperConfig(appContext, config)
        _uiState.update { it.copy(scraperConfig = saved) }
        showToast("Saved scraper configuration")
    }

    override fun onCleared() {
        super.onCleared()
        progressTickJob?.cancel()
        torrentObserverJob?.cancel()
        saveStateJob?.cancel()
        persistence.saveState(_uiState.value.persisted)
        playerController.onSkipNextRequested = null
        playerController.onSkipPreviousRequested = null
        playerController.onToggleFavoriteRequested = null
        playerController.onToggleShuffleRequested = null
        playerController.onCycleRepeatRequested = null
        playerController.onClosePlaybackRequested = null
        mediaControllerFuture?.let { MediaController.releaseFuture(it) }
        mediaControllerFuture = null
        runCatching { appContext.stopService(Intent(appContext, MediaPlaybackService::class.java)) }
        torrentEngine.release()
        playerController.release()
    }
}
