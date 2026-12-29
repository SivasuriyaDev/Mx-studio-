package com.mxstudio.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mxstudio.player.model.ActiveTab
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.player.MxPlayerController
import com.mxstudio.player.player.TorrentPhase
import com.mxstudio.player.ui.MainViewModel
import com.mxstudio.player.ui.components.MiniPlayerBar
import com.mxstudio.player.ui.components.MxBottomBar
import com.mxstudio.player.ui.components.MxNavigationRail
import com.mxstudio.player.ui.components.StreamUrlDialog
import com.mxstudio.player.ui.components.TorrentBufferingDialog
import com.mxstudio.player.ui.components.YouTubeTrailerDialog
import com.mxstudio.player.ui.player.AudioStudioSheet
import com.mxstudio.player.ui.player.PlayerScreen
import com.mxstudio.player.ui.screens.FoldersScreen
import com.mxstudio.player.ui.screens.LiveTvScreen
import com.mxstudio.player.ui.screens.MovieDetailScreen
import com.mxstudio.player.ui.screens.MoviesScreen
import com.mxstudio.player.ui.screens.MusicScreen
import com.mxstudio.player.ui.screens.SettingsScreen
import com.mxstudio.player.ui.screens.VaultScreen
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxStudioTheme
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import kotlinx.serialization.Serializable

@Serializable private object FoldersRoute
@Serializable private object MusicRoute
@Serializable private object LiveTvRoute
@Serializable private object MoviesRoute
@Serializable private object VaultRoute
@Serializable private object SettingsRoute

private fun routeForTab(tab: ActiveTab): Any = when (tab) {
    ActiveTab.FOLDERS -> FoldersRoute
    ActiveTab.MUSIC -> MusicRoute
    ActiveTab.LIVE_TV -> LiveTvRoute
    ActiveTab.MOVIES -> MoviesRoute
    ActiveTab.VAULT -> VaultRoute
    ActiveTab.SETTINGS -> SettingsRoute
}

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            val widthSizeClass = calculateWindowSizeClass(this).widthSizeClass
            MxStudioTheme {
                MxStudioRoot(
                    viewModel = viewModel,
                    isExpandedWidth = widthSizeClass == WindowWidthSizeClass.Expanded,
                    onRequestPip = { tryEnterPip() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                if (!MxPlayerController.isDisallowedPrivateFileUri(this, uri)) {
                    viewModel.handleExternalContentUri(uri)
                }
            }
        }
    }

    private fun tryEnterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }
}

@Composable
private fun MxStudioRoot(
    viewModel: MainViewModel,
    isExpandedWidth: Boolean,
    onRequestPip: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snapshot by viewModel.playbackSnapshot.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = navBackStackEntry?.destination
    val currentTab = remember(currentDest) {
        when {
            currentDest?.hasRoute<FoldersRoute>() == true -> ActiveTab.FOLDERS
            currentDest?.hasRoute<MusicRoute>() == true -> ActiveTab.MUSIC
            currentDest?.hasRoute<LiveTvRoute>() == true -> ActiveTab.LIVE_TV
            currentDest?.hasRoute<MoviesRoute>() == true -> ActiveTab.MOVIES
            currentDest?.hasRoute<VaultRoute>() == true -> ActiveTab.VAULT
            currentDest?.hasRoute<SettingsRoute>() == true -> ActiveTab.SETTINGS
            else -> ActiveTab.FOLDERS
        }
    }

    LaunchedEffect(currentTab) {
        if (uiState.activeTab != currentTab) {
            viewModel.selectTab(currentTab)
        }
    }

    val navigateToTab: (ActiveTab) -> Unit = { tab ->
        if (uiState.selectedMovie != null) viewModel.clearMovieDetail()
        if (tab == currentTab) {
            when (tab) {
                ActiveTab.FOLDERS -> {
                    viewModel.openFolder(null)
                    viewModel.selectPlaylist(null)
                }
                ActiveTab.MOVIES -> viewModel.searchMovies("")
                else -> Unit
            }
        } else {
            navController.navigate(routeForTab(tab)) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val hostContext = LocalContext.current
    val isSensitiveScreen = currentTab == ActiveTab.VAULT || uiState.activePlayerRequest?.item?.isPrivate == true

    DisposableEffect(isSensitiveScreen, hostContext) {
        val window = (hostContext as? ComponentActivity)?.window
        if (isSensitiveScreen) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (isSensitiveScreen) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    DisposableEffect(lifecycleOwner, hostContext) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val changingConfig = (hostContext as? ComponentActivity)?.isChangingConfigurations == true
                    if (!changingConfig) {
                        viewModel.onAppBackgrounded()
                    }
                }
                Lifecycle.Event.ON_RESUME -> viewModel.syncMediaPermissionState()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.toastMessage) {
        val msg = uiState.toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    var askedNotifPermission by remember { mutableStateOf(false) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            viewModel.onMediaPermissionGranted(silent = false)
        } else {
            viewModel.dismissStoragePermissionPrompt()
        }
    }
    val requestMediaPermissions: () -> Unit = {
        mediaPermissionLauncher.launch(requiredMediaPermissions())
    }
    val startupSafTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            viewModel.connectAndScanSafFolder(uri)
        }
    }

    LaunchedEffect(uiState.activePlayerRequest?.item?.id) {
        if (uiState.activePlayerRequest != null &&
            !askedNotifPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            askedNotifPermission = true
            val granted = ContextCompat.checkSelfPermission(
                hostContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(uiState.pendingExternalUri) {
        val extUri = uiState.pendingExternalUri
        if (!extUri.isNullOrBlank()) {
            viewModel.clearPendingExternalUri()
            val allowedExternal = extUri.startsWith("magnet:", ignoreCase = true) ||
                ConnectivityRepository.isPublicHttpUrl(extUri)
            if (!allowedExternal) {
                viewModel.showToast("Blocked unsupported external link")
                return@LaunchedEffect
            }
            runCatching {
                val extIntent = Intent(Intent.ACTION_VIEW, Uri.parse(extUri)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                hostContext.startActivity(extIntent)
            }.onFailure {
                viewModel.showToast("No torrent/magnet player installed — choose a Direct HTTP server instead")
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MxCanvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isExpandedWidth) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        val activeReq = uiState.activePlayerRequest
                        if (activeReq != null && uiState.isMiniPlayer) {
                            MiniPlayerBar(
                                item = activeReq.item,
                                isPlaying = snapshot.isPlaying,
                                positionMs = snapshot.positionMs,
                                durationMs = snapshot.durationMs,
                                onExpand = { viewModel.expandMiniPlayer() },
                                onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                                onSkipNext = { viewModel.skipAdjacentInQueue(true) },
                                onClose = { viewModel.closePlayerCompletely() }
                            )
                        }
                        MxBottomBar(
                            activeTab = currentTab,
                            strings = uiState.strings,
                            onSelect = navigateToTab
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpandedWidth) {
                    MxNavigationRail(
                        activeTab = currentTab,
                        strings = uiState.strings,
                        onSelect = navigateToTab
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = FoldersRoute,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable<FoldersRoute> {
                                FoldersScreen(
                                    uiState = uiState,
                                    onConnectSafTree = viewModel::connectAndScanSafFolder,
                                    onRescanSafTree = viewModel::rescanConnectedFolder,
                                    onRequestMediaPermission = requestMediaPermissions,
                                    onImportPickedUris = viewModel::importPickedMediaUris,
                                    onOpenStreamDialog = { viewModel.setShowStreamUrlDialog(true) },
                                    onOpenFolder = viewModel::openFolder,
                                    onSelectPlaylist = viewModel::selectPlaylist,
                                    onPlayItem = { item, queueOverride ->
                                        viewModel.playMediaItem(item, queueOverride)
                                    },
                                    onAddToQueueNext = viewModel::addToQueueNext,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onUpdateItem = viewModel::updateMediaItem,
                                    onSetPrivate = viewModel::setItemsPrivate,
                                    onMoveItemsToFolder = viewModel::moveItemsToFolder,
                                    onDeleteItems = viewModel::deleteMediaItems,
                                    onRenameFolder = viewModel::renameFolder,
                                    onDeleteFolder = viewModel::deleteFolder,
                                    onCreatePlaylist = viewModel::createPlaylist,
                                    onAddToPlaylist = viewModel::addItemsToPlaylist,
                                    onDeletePlaylist = viewModel::deletePlaylist,
                                    onToggleResumePlayback = viewModel::setResumePlaybackEnabled,
                                    onResumeVideo = viewModel::resumeLastVideo,
                                    onResumeAudio = viewModel::resumeLastAudio,
                                    onOpenAudioStudio = { viewModel.setShowAudioStudio(true) }
                                )
                            }

                            composable<MusicRoute> {
                                MusicScreen(
                                    uiState = uiState,
                                    onPlayTrack = { track, queueIds -> viewModel.playMediaItem(track, queueIds) },
                                    onResumeLastSong = viewModel::resumeLastAudio,
                                    onAddToQueueNext = viewModel::addToQueueNext,
                                    onImportAudioUris = viewModel::importPickedMediaUris,
                                    onToggleHideShortAudio = viewModel::toggleHideShortAudio,
                                    onToggleHideTrack = viewModel::toggleHiddenAudioItem,
                                    onToggleHideFolder = viewModel::toggleHiddenAudioFolder,
                                    onOpenAudioStudio = { viewModel.setShowAudioStudio(true) }
                                )
                            }

                            composable<LiveTvRoute> {
                                LiveTvScreen(
                                    uiState = uiState,
                                    onPlayChannel = viewModel::playLiveTvChannel,
                                    onToggleFavorite = viewModel::toggleLiveTvFavorite,
                                    onRefresh = viewModel::loadLiveTv
                                )
                            }

                            composable<MoviesRoute> {
                                val moviesStateHolder = rememberSaveableStateHolder()
                                val selMovie = uiState.selectedMovie
                                if (selMovie != null) {
                                    MovieDetailScreen(
                                        movie = selMovie,
                                        uiState = uiState,
                                        onBack = viewModel::closeMovieDetail,
                                        onPlayStream = { stream, all -> viewModel.playMovieStream(selMovie, stream, all) },
                                        onDownloadStream = { stream -> viewModel.downloadMovieStream(selMovie, stream) },
                                        onPlayTrailer = viewModel::playMovieTrailer,
                                        onCloseTrailer = viewModel::closeInlineTrailer,
                                        onFallbackTrailerEmbed = viewModel::fallbackInlineTrailerToEmbed,
                                        onSelectEpisode = { ep -> viewModel.loadAndPlayEpisode(selMovie, ep, autoPlay = true) },
                                        onFindEpisodeLinks = { ep -> viewModel.loadAndPlayEpisode(selMovie, ep, autoPlay = false) },
                                        onCancelDownload = viewModel::cancelMovieDownload,
                                        onOpenMovie = viewModel::openMovieDetail
                                    )
                                } else {
                                    moviesStateHolder.SaveableStateProvider(key = "movies_browse") {
                                        MoviesScreen(
                                            uiState = uiState,
                                            onOpenMovie = viewModel::openMovieDetail,
                                            onSearchMovies = viewModel::searchMovies,
                                            onSyncDaily = viewModel::syncMoviesDaily,
                                            onQueryDatabase = { cat, dec, gen, rating, sort, q, page ->
                                                viewModel.queryMovieDatabase(cat, dec, gen, rating, sort, q, page)
                                            }
                                        )
                                    }
                                }
                            }

                            composable<VaultRoute> {
                                VaultScreen(
                                    uiState = uiState,
                                    onSubmitPin = viewModel::submitVaultPin,
                                    onLockVault = viewModel::lockVaultNow,
                                    onChangePin = viewModel::changeVaultPin,
                                    onResetPin = viewModel::resetVaultPinToDefault,
                                    onPlayItem = { item -> viewModel.playMediaItem(item) },
                                    onMoveToVault = { ids -> viewModel.setItemsPrivate(ids, true) },
                                    onRestoreFromVault = { ids -> viewModel.setItemsPrivate(ids, false) },
                                    onDeleteItems = viewModel::deleteMediaItems
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
                                    uiState = uiState,
                                    onSetLanguage = viewModel::setAppLanguage,
                                    onUpdateSettings = viewModel::updateSettings,
                                    onConnectSafTree = viewModel::connectAndScanSafFolder,
                                    onRescanSafTree = viewModel::rescanConnectedFolder,
                                    onRequestMediaPermission = requestMediaPermissions,
                                    onOpenAudioStudio = { viewModel.setShowAudioStudio(true) },
                                    onUpdateConnectivity = viewModel::updateConnectivitySettings,
                                    onRunDnsProbe = viewModel::runDnsProbe,
                                    onRunDiagnostic = viewModel::runUrlDiagnostic,
                                    onRunHealthSweep = viewModel::runHealthSweep,
                                    onClearLogs = viewModel::clearConnectivityLogs,
                                    onRefreshMirrors = viewModel::refreshMirrors,
                                    onConfigureMirror = viewModel::configureMirror,
                                    onSaveScraperConfig = viewModel::saveScraperConfig
                                )
                            }
                        }
                    }

                    if (isExpandedWidth) {
                        val activeReq = uiState.activePlayerRequest
                        if (activeReq != null && uiState.isMiniPlayer) {
                            MiniPlayerBar(
                                item = activeReq.item,
                                isPlaying = snapshot.isPlaying,
                                positionMs = snapshot.positionMs,
                                durationMs = snapshot.durationMs,
                                onExpand = { viewModel.expandMiniPlayer() },
                                onTogglePlayPause = { viewModel.playerController.togglePlayPause() },
                                onSkipNext = { viewModel.skipAdjacentInQueue(true) },
                                onClose = { viewModel.closePlayerCompletely() }
                            )
                        }
                    }
                }
            }
        }

        // Full-Screen Player Overlay
        val activeReq = uiState.activePlayerRequest
        if (activeReq != null && !uiState.isMiniPlayer) {
            val dsp = uiState.persisted.dspState
            val dspActive = !dsp.masterBypass && (dsp.eqEnabled || dsp.bassEnabled || dsp.spatialEnabled || dsp.tubeEnabled || dsp.reverbEnabled)
            PlayerScreen(
                request = activeReq,
                controller = viewModel.playerController,
                snapshot = snapshot,
                queueItems = uiState.queueItems,
                playlists = uiState.persisted.playlists,
                isDspActive = dspActive,
                isDolbyAtmosActive = !dsp.masterBypass && dsp.spatialEnabled,
                shuffleEnabled = uiState.persisted.shuffleEnabled,
                repeatMode = uiState.persisted.repeatMode,
                decoderMode = uiState.persisted.settings.defaultDecoder,
                seekStepSec = uiState.persisted.settings.seekStepSec,
                backgroundPlayEnabled = uiState.backgroundPlayEnabled,
                initialBrightness = uiState.persisted.settings.lastBrightness,
                onSaveBrightness = viewModel::updateSavedBrightness,
                onFallbackYouTubeTrailer = viewModel::fallbackToEmbeddedTrailerByItemId,
                onMinimizeToMiniPlayer = viewModel::minimizePlayer,
                onCloseCompletely = viewModel::closePlayerCompletely,
                onToggleBackgroundPlay = viewModel::toggleBackgroundPlay,
                onCycleDecoder = viewModel::cycleDecoderMode,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeatMode,
                onSkipNext = { viewModel.skipAdjacentInQueue(true) },
                onSkipPrev = { viewModel.skipAdjacentInQueue(false) },
                onSelectQueueItem = { item -> viewModel.playMediaItem(item) },
                onRemoveFromQueue = viewModel::removeFromQueue,
                onSwitchMovieSource = viewModel::switchMovieCandidateStream,
                onTryNextWorkingSource = viewModel::tryNextCandidateOnPlaybackError,
                onAddBookmark = viewModel::addBookmarkAtCurrentPosition,
                onDeleteBookmark = viewModel::deleteBookmark,
                onImportSubtitleTrack = viewModel::addSubtitleTrackToCurrent,
                onToggleFavorite = viewModel::toggleFavorite,
                onAddToPlaylist = { playlistId, itemId -> viewModel.addItemsToPlaylist(playlistId, setOf(itemId)) },
                onCreatePlaylist = { name, itemId -> viewModel.createPlaylist(name, listOf(itemId)) },
                onOpenAudioStudio = { viewModel.setShowAudioStudio(true) },
                onRequestPip = onRequestPip,
                torrentState = uiState.torrentState,
                onOpenTorrentExternally = viewModel::openActiveTorrentExternally,
                onRetryTorrent = viewModel::retryActiveTorrent,
                subtitlesEnabled = uiState.persisted.settings.subtitlesEnabled,
                onToggleSubtitles = viewModel::setSubtitlesEnabled,
                initialPictureSettings = uiState.persisted.settings.videoPictureSettings,
                autoEnhanceLowRes = uiState.persisted.settings.autoEnhanceLowRes,
                onUpdatePictureSettings = viewModel::updateVideoPictureSettings,
                onToggleAutoEnhanceLowRes = viewModel::setAutoEnhanceLowRes
            )
        }

        // Full-Screen Audio DSP Studio Overlay
        if (uiState.showAudioStudio) {
            AudioStudioSheet(
                state = uiState.persisted.dspState,
                isPlaying = snapshot.isPlaying,
                activeTestSignal = uiState.activeTestSignal,
                onUpdateState = viewModel::updateDspState,
                onToggleTestSignal = viewModel::toggleTestSignal,
                onClose = { viewModel.setShowAudioStudio(false) }
            )
        }

        // Network Stream URL Dialog
        if (uiState.showStreamUrlDialog) {
            StreamUrlDialog(
                recentUrls = uiState.persisted.savedStreamUrls,
                onDismiss = { viewModel.setShowStreamUrlDialog(false) },
                onPlayStream = viewModel::openStreamUrl
            )
        }

        // In-App Embedded YouTube Trailer Fallback Stage
        val ytFallback = uiState.activeFallbackTrailer
        if (ytFallback != null) {
            YouTubeTrailerDialog(
                trailer = ytFallback,
                onClose = viewModel::closeFallbackTrailer
            )
        }

        // Fallback Torrent Buffer Dialog (only when full-screen PlayerScreen is not active)
        val tState = uiState.torrentState
        if ((uiState.activePlayerRequest == null || uiState.isMiniPlayer) &&
            tState.isActive &&
            tState.phase != TorrentPhase.READY &&
            tState.phase != TorrentPhase.IDLE
        ) {
            TorrentBufferingDialog(
                state = tState,
                onCancel = viewModel::cancelTorrentStream,
                onOpenExternal = viewModel::openActiveTorrentExternally
            )
        }

        // First-launch Media Permission Auto-Scan Prompt
        if (uiState.showStoragePermissionPrompt && uiState.activePlayerRequest == null) {
            AlertDialog(
                onDismissRequest = viewModel::dismissStoragePermissionPrompt,
                containerColor = MxSurface1,
                title = { Text("Auto-Scan Videos & Music", color = MxTextPrimary) },
                text = {
                    Text(
                        text = "Allow media permission so MX Studio can automatically scan all videos and audio files on your device and organize them into folders. You can also pick a specific folder instead.",
                        color = MxTextSecondary
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.dismissStoragePermissionPrompt()
                            requestMediaPermissions()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MxAmberLight,
                            contentColor = MxCanvas
                        )
                    ) { Text("Allow Media Access") }
                },
                dismissButton = {
                    Row {
                        TextButton(
                            onClick = {
                                viewModel.dismissStoragePermissionPrompt()
                                val rootHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    Uri.parse("content://com.android.externalstorage.documents/document/primary%3A")
                                } else {
                                    null
                                }
                                startupSafTreeLauncher.launch(rootHint)
                            }
                        ) {
                            Text("Choose Folder", color = MxTextPrimary)
                        }
                        TextButton(onClick = viewModel::dismissStoragePermissionPrompt) {
                            Text("Not Now", color = MxTextSecondary)
                        }
                    }
                }
            )
        }
    }
}

private fun requiredMediaPermissions(): Array<String> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        )
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}
