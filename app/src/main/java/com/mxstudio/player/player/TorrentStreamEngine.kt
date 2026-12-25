package com.mxstudio.player.player

import android.content.Context
import android.util.Log
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.network.WebViewStreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.swig.settings_pack
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class TorrentPhase {
    IDLE,
    FETCHING_METADATA,
    CONNECTING_PEERS,
    BUFFERING,
    READY,
    ERROR
}

data class TorrentStreamState(
    val phase: TorrentPhase = TorrentPhase.IDLE,
    val title: String = "",
    val progressPercent: Int = 0,
    val downloadSpeedBps: Long = 0L,
    val seeders: Int = 0,
    val peers: Int = 0,
    val fileName: String = "",
    val fileSizeBytes: Long = 0L,
    val bufferedBytes: Long = 0L,
    val localStreamUrl: String? = null,
    val magnetFallbackUri: String? = null,
    val errorMessage: String? = null,
    val isActive: Boolean = false
)

private data class ActiveStreamDescriptor(
    val token: Long,
    val file: File,
    val fileIndex: Int,
    val fileSize: Long,
    val fileOffset: Long,
    val pieceLength: Int,
    val firstPiece: Int,
    val lastPiece: Int,
    val ext: String,
    val mimeType: String,
    val port: Int,
    val authToken: String,
    val streamUrl: String
)

private sealed class ResolvedTorrentPayload {
    data class TorrentBytes(val bytes: ByteArray) : ResolvedTorrentPayload()
    data class MagnetLink(val magnetUri: String) : ResolvedTorrentPayload()
}

/**
 * In-app sequential BitTorrent streaming engine backed by libtorrent4j + loopback HTTP Range server.
 * Streams video pieces directly into ExoPlayer without requiring any external torrent app.
 */
class TorrentStreamEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val cacheRoot = File(appContext.cacheDir, "torrent_stream")
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled coroutine failure in torrent engine", throwable)
        if (_state.value.isActive && _state.value.phase != TorrentPhase.ERROR) {
            emitError("Torrent engine error: ${throwable.message ?: "unexpected failure"}")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val engineMutex = Mutex()
    private val serverExecutor = Executors.newCachedThreadPool()

    private val _state = MutableStateFlow(TorrentStreamState())
    val state: StateFlow<TorrentStreamState> = _state.asStateFlow()

    @Volatile
    private var session: SessionManager? = null

    @Volatile
    private var alertListener: AlertListener? = null

    @Volatile
    private var activeHandle: TorrentHandle? = null

    @Volatile
    private var activeDescriptor: ActiveStreamDescriptor? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    private var monitorJob: Job? = null
    private var startJob: Job? = null
    private var stopJob: Job? = null
    private val metadataReady = AtomicBoolean(false)
    private val readyEmitted = AtomicBoolean(false)
    private val sessionToken = AtomicLong(0L)
    private val secureRandom = SecureRandom()

    companion object {
        private const val TAG = "TorrentStreamEngine"
        private const val INITIAL_BUFFER_MIN_BYTES = 2L * 1024L * 1024L // 2 MB
        private const val INITIAL_BUFFER_MAX_WAIT_BYTES = 8L * 1024L * 1024L // 8 MB
        private const val STREAM_CHUNK_BYTES = 64 * 1024
        private const val PIECE_WAIT_TIMEOUT_MS = 28_000L

        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "flv", "wmv")
        private val HEX_HASH_RE = Regex("^[A-Fa-f0-9]{40}$")
        private val BASE32_HASH_RE = Regex("^[A-Za-z2-7]{32}$")
        private val MAGNET_BTIH_RE = Regex("xt=urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})", RegexOption.IGNORE_CASE)
        private val MAGNET_IN_TEXT_RE = Regex("""magnet:\?[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)

        private val PUBLIC_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://tracker.cyberia.is:6969/announce",
            "udp://tracker.moeking.me:6969/announce",
            "udp://explodie.org:6969/announce",
            "http://tracker.openbittorrent.com:80/announce"
        )

        @Volatile
        private var instance: TorrentStreamEngine? = null

        fun getInstance(context: Context): TorrentStreamEngine =
            instance ?: synchronized(this) {
                instance ?: TorrentStreamEngine(context).also { instance = it }
            }

        fun extractInfoHashFromMagnet(magnet: String): String? {
            val match = MAGNET_BTIH_RE.find(magnet.trim())
            return match?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        }

        fun normalizeMagnetOrHash(rawInput: String?, title: String): String? {
            val raw = rawInput?.trim()?.filter { it >= ' ' } ?: return null
            if (raw.isEmpty()) return null
            val base = when {
                raw.startsWith("magnet:", ignoreCase = true) -> {
                    val hash = extractInfoHashFromMagnet(raw)
                    if (hash == null && !raw.contains("urn:btmh:", ignoreCase = true)) {
                        return null
                    }
                    raw.replace(" ", "%20")
                }
                HEX_HASH_RE.matches(raw) || BASE32_HASH_RE.matches(raw) -> {
                    val encTitle = runCatching { URLEncoder.encode(title.ifBlank { "Stream" }, "UTF-8") }.getOrDefault("Stream")
                    "magnet:?xt=urn:btih:${raw.lowercase(Locale.US)}&dn=$encTitle"
                }
                else -> return null
            }
            return buildMagnetWithTrackers(base, title)
        }

        fun buildMagnetWithTrackers(magnetOrHash: String, title: String): String {
            val clean = magnetOrHash.trim().replace(" ", "%20")
            val base = if (clean.startsWith("magnet:", ignoreCase = true)) {
                clean
            } else {
                val encTitle = runCatching { URLEncoder.encode(title.ifBlank { "Stream" }, "UTF-8") }.getOrDefault("Stream")
                "magnet:?xt=urn:btih:$clean&dn=$encTitle"
            }
            val sb = StringBuilder(base)
            val low = base.lowercase(Locale.US)
            for (tr in PUBLIC_TRACKERS) {
                val encoded = runCatching { URLEncoder.encode(tr, "UTF-8") }.getOrDefault(tr)
                if (!low.contains(encoded.lowercase(Locale.US)) && !low.contains(tr.lowercase(Locale.US))) {
                    sb.append("&tr=").append(encoded)
                }
            }
            return sb.toString()
        }
    }

    fun startMagnetOrTorrent(
        magnetOrHash: String?,
        torrentUrl: String?,
        referer: String?,
        title: String,
        preferredFileIdx: Int? = null,
        preferredEpisodeCode: String? = null
    ): StateFlow<TorrentStreamState> {
        val token = sessionToken.incrementAndGet()
        startJob?.cancel()
        monitorJob?.cancel()
        stopJob?.cancel()
        metadataReady.set(false)
        readyEmitted.set(false)

        val safeTitle = title.ifBlank { "In-App Torrent Stream" }
        val normalizedMagnet = normalizeMagnetOrHash(magnetOrHash, safeTitle)

        _state.value = TorrentStreamState(
            phase = TorrentPhase.FETCHING_METADATA,
            title = safeTitle,
            progressPercent = 0,
            magnetFallbackUri = normalizedMagnet,
            isActive = true
        )

        startJob = scope.launch {
            try {
                val readyToStart = engineMutex.withLock {
                    if (sessionToken.get() != token) return@withLock false
                    val saveDirName = "active_$token"
                    teardownActiveTorrentLocked(clearDiskCache = true, preserveDirName = saveDirName)
                    cacheRoot.mkdirs()

                    // Resolve optional .torrent URL (including HTTP->magnet redirects & CF HTML magnet fallbacks)
                    var resolvedBytes: ByteArray? = null
                    var resolvedMagnet: String? = normalizedMagnet
                    if (!torrentUrl.isNullOrBlank()) {
                        when (val payload = resolveTorrentUrl(torrentUrl, referer, safeTitle)) {
                            is ResolvedTorrentPayload.TorrentBytes -> resolvedBytes = payload.bytes
                            is ResolvedTorrentPayload.MagnetLink -> {
                                if (resolvedMagnet.isNullOrBlank()) {
                                    resolvedMagnet = payload.magnetUri
                                }
                            }
                            null -> Unit
                        }
                    }

                    if (sessionToken.get() != token) return@withLock false

                    if (!resolvedMagnet.isNullOrBlank()) {
                        _state.update { it.copy(magnetFallbackUri = resolvedMagnet) }
                    }

                    val mgr = ensureSessionStarted()
                    if (sessionToken.get() != token) return@withLock false

                    var torrentInfo: TorrentInfo? = null
                    if (resolvedBytes != null && resolvedBytes.isNotEmpty()) {
                        torrentInfo = runCatching { TorrentInfo.bdecode(resolvedBytes) }
                            .getOrNull()
                            ?.takeIf { runCatching { it.isValid && it.numFiles() > 0 && it.pieceLength() > 0 && it.totalSize() > 0L }.getOrDefault(false) }
                    }

                    val saveDir = File(cacheRoot, "active_$token").apply { mkdirs() }
                    attachAlertListener(mgr, saveDir, preferredFileIdx, preferredEpisodeCode, token)

                    when {
                        torrentInfo != null -> {
                            val hashes = runCatching { torrentInfo.infoHashes() }.getOrNull()
                            val sha1 = runCatching { hashes?.best ?: torrentInfo.infoHash() }.getOrNull()
                            val existingHandle = sha1?.let { h ->
                                runCatching { mgr.find(h)?.takeIf { it.isValid } }.getOrNull()
                            }
                            if (existingHandle != null) {
                                activeHandle = existingHandle
                            } else {
                                mgr.download(torrentInfo, saveDir)
                                delay(180L)
                                if (sessionToken.get() != token) return@withLock false
                                if (activeHandle == null && sha1 != null) {
                                    activeHandle = runCatching { mgr.find(sha1)?.takeIf { it.isValid } }.getOrNull()
                                }
                            }

                            val th = activeHandle
                            val safeMagnet = resolvedMagnet ?: th?.takeIf { runCatching { it.isValid }.getOrDefault(false) }?.let { h ->
                                runCatching { h.makeMagnetUri() }.getOrNull()?.takeIf { it.isNotBlank() }
                            }
                            if (!safeMagnet.isNullOrBlank()) {
                                _state.update { it.copy(magnetFallbackUri = safeMagnet) }
                            }
                            if (th != null && runCatching { th.isValid }.getOrDefault(false) && metadataReady.compareAndSet(false, true)) {
                                configureSequentialVideoDownload(th, torrentInfo, saveDir, preferredFileIdx, preferredEpisodeCode, token)
                            }
                        }
                        !resolvedMagnet.isNullOrBlank() -> {
                            mgr.download(resolvedMagnet, saveDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                        }
                        else -> {
                            emitError("No valid magnet link or downloadable .torrent file found for this stream.")
                            return@withLock false
                        }
                    }

                    if (sessionToken.get() == token) {
                        startMonitoringLoop(token, saveDir, preferredFileIdx, preferredEpisodeCode)
                    }
                    true
                }
                if (!readyToStart && sessionToken.get() == token && _state.value.phase != TorrentPhase.ERROR) {
                    // Already emitted error or cancelled
                    Unit
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (sessionToken.get() == token) {
                    Log.e(TAG, "Failed to start torrent engine", t)
                    val friendly = when {
                        t is UnsatisfiedLinkError || t is NoClassDefFoundError || t is ExceptionInInitializerError ->
                            "In-app torrent library is not supported on this device CPU ABI. Use Direct Stream or open Externally."
                        t is IllegalArgumentException ->
                            "Invalid torrent or magnet link format."
                        else ->
                            "In-app torrent engine could not start: ${t.message ?: "unexpected error"}"
                    }
                    emitError(friendly)
                }
            }
        }
        return state
    }

    fun stopAndCleanup() {
        stopInternal(resetToIdle = true)
    }

    fun release() {
        sessionToken.incrementAndGet()
        startJob?.cancel()
        startJob = null
        monitorJob?.cancel()
        monitorJob = null
        stopJob?.cancel()
        stopJob = scope.launch {
            engineMutex.withLock {
                teardownActiveTorrentLocked(clearDiskCache = true)
                runCatching { session?.stop() }
                session = null
            }
        }
        _state.value = TorrentStreamState()
    }

    private fun stopInternal(resetToIdle: Boolean) {
        sessionToken.incrementAndGet()
        startJob?.cancel()
        startJob = null
        monitorJob?.cancel()
        monitorJob = null
        metadataReady.set(false)
        readyEmitted.set(false)

        if (resetToIdle) {
            _state.value = TorrentStreamState()
        }

        // Perform socket closure, JNI handle removal, and cache cleanup safely off the Main thread
        stopJob?.cancel()
        stopJob = scope.launch {
            engineMutex.withLock {
                teardownActiveTorrentLocked(clearDiskCache = true)
            }
        }
    }

    private fun teardownActiveTorrentLocked(
        clearDiskCache: Boolean,
        preserveDirName: String? = null
    ) {
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeDescriptor = null

        val mgr = session
        val listener = alertListener
        alertListener = null
        if (mgr != null && listener != null) {
            runCatching { mgr.removeListener(listener) }
        }

        val handle = activeHandle
        activeHandle = null
        if (mgr != null && handle != null) {
            runCatching {
                if (handle.isValid) {
                    mgr.remove(handle, SessionHandle.DELETE_FILES)
                }
            }
        }

        if (clearDiskCache) {
            cleanCacheDirectory(preserveDirName = preserveDirName)
        }
    }

    private fun attachAlertListener(
        mgr: SessionManager,
        saveDir: File,
        preferredFileIdx: Int?,
        preferredEpisodeCode: String?,
        token: Long
    ) {
        val addSwig = AlertType.ADD_TORRENT.swig()
        val metaSwig = AlertType.METADATA_RECEIVED.swig()
        val errSwig = AlertType.TORRENT_ERROR.swig()

        val listener = object : AlertListener {
            override fun types(): IntArray = intArrayOf(addSwig, metaSwig, errSwig)

            override fun alert(alert: Alert<*>) {
                try {
                    if (sessionToken.get() != token) return
                    when (alert.type()) {
                        AlertType.ADD_TORRENT -> {
                            val addAlert = alert as? AddTorrentAlert ?: return
                            val addErr = runCatching { addAlert.error() }.getOrNull()
                            if (addErr != null && runCatching { addErr.isError }.getOrDefault(false)) {
                                val msg = runCatching { addErr.getMessage() }.getOrNull()
                                    ?.takeIf { it.isNotBlank() } ?: "Could not add torrent to session"
                                Log.w(TAG, "ADD_TORRENT failed: $msg")
                                if (!readyEmitted.get()) {
                                    emitError("Failed to start torrent: $msg")
                                }
                                return
                            }
                            val handle = runCatching { addAlert.handle() }.getOrNull()
                            if (handle != null && runCatching { handle.isValid }.getOrDefault(false)) {
                                activeHandle = handle
                            }
                        }
                        AlertType.METADATA_RECEIVED -> {
                            val metaAlert = alert as? MetadataReceivedAlert ?: return
                            val handle = runCatching { metaAlert.handle() }.getOrNull()
                            if (handle != null && runCatching { handle.isValid }.getOrDefault(false)) {
                                activeHandle = handle
                                val ti = runCatching { handle.torrentFile() }.getOrNull()
                                if (ti != null &&
                                    runCatching { ti.isValid && ti.numFiles() > 0 && ti.pieceLength() > 0 }.getOrDefault(false) &&
                                    metadataReady.compareAndSet(false, true)
                                ) {
                                    configureSequentialVideoDownload(handle, ti, saveDir, preferredFileIdx, preferredEpisodeCode, token)
                                }
                            }
                        }
                        AlertType.TORRENT_ERROR -> {
                            val err = runCatching { (alert as? TorrentErrorAlert)?.error()?.getMessage() }.getOrNull()
                            if (!err.isNullOrBlank() && !readyEmitted.get()) {
                                Log.w(TAG, "Torrent error alert: $err")
                            }
                        }
                        else -> Unit
                    }
                } catch (t: Throwable) {
                    // Never allow an exception to escape onto SessionManager-alertsLoop!
                    Log.e(TAG, "Swallowed exception in AlertListener.alert", t)
                }
            }
        }
        alertListener = listener
        mgr.addListener(listener)
    }

    private fun ensureSessionStarted(): SessionManager {
        val existing = session
        if (existing != null && runCatching { existing.isRunning }.getOrDefault(false)) {
            return existing
        }
        val mgr = SessionManager()
        val configuredParams = runCatching {
            val sp = SettingsPack.defaultSettings().apply {
                listenInterfaces("0.0.0.0:0")
                setEnableDht(true)
                setEnableLsd(false)
                setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
                setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
                setBoolean(settings_pack.bool_types.validate_https_trackers.swigValue(), false)
                connectionsLimit(120)
                activeDownloads(4)
                activeLimit(8)
                alertQueueSize(2000)
            }
            SessionParams(sp).apply {
                // Avoid mmap disk I/O native SIGBUS crashes on Android FUSE/tmpfs cache partitions
                setPosixDiskIO()
            }
        }.getOrNull()

        if (configuredParams != null) {
            runCatching { mgr.start(configuredParams) }.onFailure {
                Log.w(TAG, "Configured SessionParams start failed, retrying default start", it)
                mgr.start()
            }
        } else {
            mgr.start()
        }
        session = mgr
        return mgr
    }

    private suspend fun resolveTorrentUrl(
        rawUrl: String,
        referer: String?,
        title: String
    ): ResolvedTorrentPayload? {
        var currentUrl = ConnectivityRepository.sanitizeUrl(rawUrl)
        if (!ConnectivityRepository.isPublicHttpUrl(currentUrl)) return null
        var currentReferer = referer?.takeIf { ConnectivityRepository.isPublicHttpUrl(it) }
            ?.let { ConnectivityRepository.sanitizeUrl(it) }
        var extraCookie: String? = null
        var extraUserAgent: String? = null
        var triedCfBypass = false

        for (hop in 0 until 6) {
            if (!ConnectivityRepository.isPublicHttpUrl(currentUrl)) break
            val headers = LinkedHashMap<String, String>()
            headers["Accept"] = "application/x-bittorrent,application/octet-stream,text/html,*/*"
            val cleanRef = ConnectivityRepository.sanitizeHeaderValue(currentReferer)
            if (cleanRef.isNotEmpty()) {
                headers["Referer"] = cleanRef
                ConnectivityRepository.deriveOrigin(cleanRef)?.let { headers["Origin"] = it }
            }
            val mergedCookie = extraCookie
                ?.takeIf { it.isNotBlank() }
                ?: ConnectivityRepository.getMergedCookieHeader(currentUrl, currentReferer)
            if (!mergedCookie.isNullOrBlank()) {
                headers["Cookie"] = mergedCookie
            }
            if (!extraUserAgent.isNullOrBlank()) {
                headers["User-Agent"] = extraUserAgent
            }

            val stepOutcome = runCatching {
                ConnectivityRepository.executeManualRequest(
                    method = "GET",
                    url = currentUrl,
                    headers = headers,
                    timeoutMs = 10_000
                ).use { resp ->
                    resp.headers.values("Set-Cookie").forEach { sc ->
                        val pair = sc.substringBefore(';').trim()
                        if ('=' in pair) {
                            ConnectivityRepository.seedCookieHeader(currentUrl, pair)
                        }
                    }
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location")?.trim().orEmpty()
                        if (loc.startsWith("magnet:", ignoreCase = true)) {
                            val norm = normalizeMagnetOrHash(loc, title)
                            if (norm != null) return@use ResolvedTorrentPayload.MagnetLink(norm) to null
                        }
                        val next = resolveRelativeHttpUrl(currentUrl, loc)
                        return@use null to next
                    }

                    if (resp.isSuccessful) {
                        val bytes = resp.body?.bytes()
                        if (bytes != null && bytes.size in 16..10_000_000) {
                            if (bytes[0] == 'd'.code.toByte()) {
                                val validBencode = runCatching {
                                    val ti = TorrentInfo.bdecode(bytes)
                                    ti.isValid && ti.numFiles() > 0 && ti.totalSize() > 0L
                                }.getOrDefault(false)
                                if (validBencode) {
                                    return@use ResolvedTorrentPayload.TorrentBytes(bytes) to null
                                }
                            }
                            val textSample = bytes.copyOfRange(0, minOf(bytes.size, 64_000))
                                .toString(Charsets.UTF_8)
                            val magMatch = MAGNET_IN_TEXT_RE.find(textSample)
                            if (magMatch != null) {
                                val norm = normalizeMagnetOrHash(magMatch.value, title)
                                if (norm != null) return@use ResolvedTorrentPayload.MagnetLink(norm) to null
                            }
                        }
                        return@use null to null
                    }

                    if (code == 403 || code == 429 || code == 503) {
                        return@use null to "CF_CHALLENGE"
                    }
                    null to null
                }
            }.getOrNull() ?: break

            val resolved = stepOutcome.first
            if (resolved != null) return resolved

            val next = stepOutcome.second ?: break
            if (next == "CF_CHALLENGE") {
                if (triedCfBypass) break
                triedCfBypass = true
                // Clear CF on the topic page / mirror origin first so attachment downloads inherit cf_clearance
                val cfTarget = currentReferer ?: currentUrl
                val page = WebViewStreamResolver.fetchRenderedHtml(
                    context = appContext,
                    url = cfTarget,
                    referer = ConnectivityRepository.deriveOrigin(cfTarget)?.let { "$it/" },
                    timeoutMs = 10_000L
                )
                val html = page?.html.orEmpty()
                val magMatch = MAGNET_IN_TEXT_RE.find(html)
                if (magMatch != null) {
                    val norm = normalizeMagnetOrHash(magMatch.value, title)
                    if (norm != null) return ResolvedTorrentPayload.MagnetLink(norm)
                }
                if (page != null) {
                    page.cookie?.let {
                        extraCookie = it
                        ConnectivityRepository.seedCookieHeader(currentUrl, it)
                        ConnectivityRepository.seedCookieHeader(cfTarget, it)
                    }
                    extraUserAgent = page.userAgent
                    continue
                }
                break
            }

            if (!ConnectivityRepository.isPublicHttpUrl(next)) break
            currentReferer = currentUrl
            currentUrl = next
        }
        return null
    }

    private fun resolveRelativeHttpUrl(baseUrl: String, location: String): String? {
        if (location.isBlank()) return null
        return runCatching {
            URI.create(baseUrl).resolve(ConnectivityRepository.sanitizeUrl(location)).toString()
        }.getOrNull()
    }

    private fun configureSequentialVideoDownload(
        handle: TorrentHandle,
        ti: TorrentInfo,
        saveDir: File,
        preferredFileIdx: Int?,
        preferredEpisodeCode: String?,
        token: Long
    ) {
        try {
            if (sessionToken.get() != token) return
            if (!runCatching { handle.isValid && ti.isValid }.getOrDefault(false)) return

            val fs = ti.files()
            val numFiles = fs.numFiles()
            if (numFiles <= 0) {
                emitError("This torrent contains no files.")
                return
            }

            val chosenIdx = selectVideoFileIndex(ti, preferredFileIdx, preferredEpisodeCode).coerceIn(0, numFiles - 1)
            val relPath = fs.filePath(chosenIdx)
            val fileSize = fs.fileSize(chosenIdx)
            val fileOffset = fs.fileOffset(chosenIdx).coerceAtLeast(0L)
            val fileName = fs.fileName(chosenIdx).ifBlank { File(relPath).name }.ifBlank { "video.mkv" }

            if (fileSize <= 0L) {
                emitError("Selected torrent file is empty or unavailable.")
                return
            }

            // Path traversal guard: ensure target file remains strictly under saveDir
            val targetFile = File(saveDir, relPath)
            val canonicalSave = runCatching { saveDir.canonicalPath + File.separator }.getOrNull()
            val canonicalTarget = runCatching { targetFile.canonicalPath }.getOrNull()
            if (canonicalSave == null || canonicalTarget == null || !canonicalTarget.startsWith(canonicalSave)) {
                emitError("Unsafe file path detected in torrent metadata.")
                return
            }

            val pieceLength = ti.pieceLength()
            val totalPieces = ti.numPieces()
            if (pieceLength <= 0 || totalPieces <= 0) {
                emitError("Invalid piece geometry in torrent metadata.")
                return
            }

            // Ignore non-selected files, prioritize chosen video
            val priorities = Array(numFiles) { idx ->
                if (idx == chosenIdx) Priority.DEFAULT else Priority.IGNORE
            }
            runCatching { handle.prioritizeFiles(priorities) }
            runCatching { handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }

            val firstPiece = (fileOffset / pieceLength.toLong()).toInt().coerceIn(0, totalPieces - 1)
            val lastPiece = (((fileOffset + fileSize - 1L).coerceAtLeast(fileOffset)) / pieceLength.toLong())
                .toInt()
                .coerceIn(firstPiece, totalPieces - 1)

            // Prioritize opening pieces + container tail pieces (MP4 moov / MKV cues)
            val headCount = minOf(8, lastPiece - firstPiece + 1)
            for (i in 0 until headCount) {
                val p = firstPiece + i
                runCatching {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, i * 150)
                }
            }
            val tailCount = minOf(3, lastPiece - firstPiece + 1)
            for (i in 0 until tailCount) {
                val p = lastPiece - i
                runCatching {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, 500 + i * 200)
                }
            }

            val safeExt = fileName.substringAfterLast('.', "mp4")
                .lowercase(Locale.US)
                .takeIf { it in VIDEO_EXTENSIONS } ?: "mp4"
            val mimeType = when (safeExt) {
                "mkv" -> "video/x-matroska"
                "webm" -> "video/webm"
                "avi" -> "video/x-msvideo"
                "mov" -> "video/quicktime"
                "ts" -> "video/mp2t"
                else -> "video/mp4"
            }

            val descriptor = startLoopbackServer(
                token = token,
                file = targetFile,
                fileIndex = chosenIdx,
                fileSize = fileSize,
                fileOffset = fileOffset,
                pieceLength = pieceLength,
                firstPiece = firstPiece,
                lastPiece = lastPiece,
                ext = safeExt,
                mimeType = mimeType
            )
            if (descriptor == null) {
                emitError("Could not start local streaming loopback server.")
                return
            }
            activeDescriptor = descriptor

            _state.update {
                it.copy(
                    phase = TorrentPhase.CONNECTING_PEERS,
                    fileName = fileName,
                    fileSizeBytes = fileSize,
                    localStreamUrl = descriptor.streamUrl
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error configuring sequential torrent download", t)
            if (sessionToken.get() == token) {
                emitError("Could not initialize torrent stream: ${t.message ?: "metadata error"}")
            }
        }
    }

    private fun selectVideoFileIndex(
        ti: TorrentInfo,
        preferredIdx: Int?,
        preferredEpisodeCode: String? = null
    ): Int {
        val fs = ti.files()
        val count = fs.numFiles()
        if (preferredIdx != null && preferredIdx in 0 until count) {
            return preferredIdx
        }

        // If playing a specific web-series episode (e.g. "S01E05"), pick the matching episode file inside season-pack torrents
        val epPair = preferredEpisodeCode?.let { code ->
            Regex("S(\\d{1,2})E(\\d{1,3})", RegexOption.IGNORE_CASE).find(code)?.let { m ->
                val s = m.groupValues[1].toIntOrNull()
                val e = m.groupValues[2].toIntOrNull()
                if (s != null && e != null) s to e else null
            }
        }
        if (epPair != null) {
            val (targetS, targetE) = epPair
            val sPad = targetS.toString().padStart(2, '0')
            val ePad = targetE.toString().padStart(2, '0')
            val exactRe = Regex("""\bS0?$targetS\s*[-._ ]*E(?:P)?0?$targetE\b|\b${targetS}x0?$targetE\b|\bSeason\s*0?$targetS.*?\b(?:Episode|Ep)\s*0?$targetE\b""", RegexOption.IGNORE_CASE)
            val epOnlyRe = Regex("""\b(?:Episode|Ep|E)\s*[-._ ]*0?$targetE\b""", RegexOption.IGNORE_CASE)
            var matchedIdx = -1
            var matchedScore = -1
            var matchedSize = -1L
            for (i in 0 until count) {
                val size = fs.fileSize(i)
                val rel = fs.filePath(i).lowercase(Locale.US)
                val name = fs.fileName(i).lowercase(Locale.US)
                val ext = name.substringAfterLast('.', "")
                if (ext !in VIDEO_EXTENSIONS || name.contains("sample")) continue
                val score = when {
                    exactRe.containsMatchIn(rel) || "s${sPad}e${ePad}" in rel -> 3
                    epOnlyRe.containsMatchIn(name) -> 2
                    else -> 0
                }
                if (score > matchedScore || (score > 0 && score == matchedScore && size > matchedSize)) {
                    matchedScore = score
                    matchedSize = size
                    matchedIdx = i
                }
            }
            if (matchedIdx >= 0 && matchedScore > 0) {
                return matchedIdx
            }
        }

        var bestVideoIdx = -1
        var bestVideoSize = -1L
        var largestIdx = 0
        var largestSize = -1L
        for (i in 0 until count) {
            val size = fs.fileSize(i)
            val name = fs.fileName(i).lowercase(Locale.US)
            val ext = name.substringAfterLast('.', "")
            if (size > largestSize) {
                largestSize = size
                largestIdx = i
            }
            if (ext in VIDEO_EXTENSIONS && !name.contains("sample") && size > bestVideoSize) {
                bestVideoSize = size
                bestVideoIdx = i
            }
        }
        return if (bestVideoIdx >= 0) bestVideoIdx else largestIdx
    }

    private fun startMonitoringLoop(
        token: Long,
        saveDir: File,
        preferredFileIdx: Int?,
        preferredEpisodeCode: String?
    ) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                while (isActive && sessionToken.get() == token) {
                    val handle: TorrentHandle? = activeHandle?.takeIf { runCatching { it.isValid }.getOrDefault(false) }

                    if (handle != null) {
                        val status = runCatching { handle.status() }.getOrNull()
                        if (status != null) {
                            if (!metadataReady.get() && runCatching { status.hasMetadata() }.getOrDefault(false)) {
                                val ti = runCatching { handle.torrentFile() }.getOrNull()
                                if (ti != null &&
                                    runCatching { ti.isValid && ti.numFiles() > 0 && ti.pieceLength() > 0 }.getOrDefault(false) &&
                                    metadataReady.compareAndSet(false, true)
                                ) {
                                    configureSequentialVideoDownload(handle, ti, saveDir, preferredFileIdx, preferredEpisodeCode, token)
                                }
                            }

                            val speedBps = runCatching { status.downloadPayloadRate().toLong().coerceAtLeast(0L) }.getOrDefault(0L)
                            val seeders = runCatching { status.numSeeds().coerceAtLeast(0) }.getOrDefault(0)
                            val peers = runCatching { status.numPeers().coerceAtLeast(0) }.getOrDefault(0)
                            val desc = activeDescriptor?.takeIf { it.token == token }

                            if (metadataReady.get() && desc != null && desc.fileSize > 0L) {
                                val fileProgBytes = runCatching {
                                    handle.fileProgress().getOrNull(desc.fileIndex) ?: 0L
                                }.getOrDefault(0L).coerceAtLeast(0L)

                                val targetBuffer = minOf(
                                    INITIAL_BUFFER_MAX_WAIT_BYTES,
                                    maxOf(INITIAL_BUFFER_MIN_BYTES, desc.fileSize / 80L)
                                )
                                val bufferPct = ((fileProgBytes.toDouble() / targetBuffer.toDouble()) * 100.0)
                                    .toInt()
                                    .coerceIn(0, 100)
                                val overallPct = ((fileProgBytes.toDouble() / desc.fileSize.toDouble()) * 100.0)
                                    .toInt()
                                    .coerceIn(0, 100)

                                val haveHeadPiece = runCatching { handle.havePiece(desc.firstPiece) }.getOrDefault(false)
                                val readyNow = desc.file.exists() &&
                                    haveHeadPiece &&
                                    (fileProgBytes >= targetBuffer || fileProgBytes >= desc.fileSize)

                                if (readyNow && readyEmitted.compareAndSet(false, true)) {
                                    _state.update {
                                        it.copy(
                                            phase = TorrentPhase.READY,
                                            progressPercent = 100,
                                            downloadSpeedBps = speedBps,
                                            seeders = seeders,
                                            peers = peers,
                                            bufferedBytes = fileProgBytes,
                                            localStreamUrl = desc.streamUrl,
                                            isActive = true
                                        )
                                    }
                                } else if (readyEmitted.get()) {
                                    _state.update {
                                        it.copy(
                                            progressPercent = overallPct,
                                            downloadSpeedBps = speedBps,
                                            seeders = seeders,
                                            peers = peers,
                                            bufferedBytes = fileProgBytes
                                        )
                                    }
                                } else {
                                    val nextPhase = if (fileProgBytes > 0L || speedBps > 0L) {
                                        TorrentPhase.BUFFERING
                                    } else {
                                        TorrentPhase.CONNECTING_PEERS
                                    }
                                    _state.update {
                                        it.copy(
                                            phase = nextPhase,
                                            progressPercent = bufferPct,
                                            downloadSpeedBps = speedBps,
                                            seeders = seeders,
                                            peers = peers,
                                            bufferedBytes = fileProgBytes
                                        )
                                    }
                                }
                            } else {
                                _state.update {
                                    it.copy(
                                        phase = TorrentPhase.FETCHING_METADATA,
                                        downloadSpeedBps = speedBps,
                                        seeders = seeders,
                                        peers = peers
                                    )
                                }
                            }
                        }
                    }

                    // Friendly timeout if metadata never arrives after 75s
                    if (!metadataReady.get() && System.currentTimeMillis() - startedAt > 75_000L) {
                        emitError("Timed out fetching torrent metadata. No active seeders found — try a Direct link or another mirror.")
                        return@launch
                    }
                    delay(500L)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Torrent monitor loop failed", t)
                if (sessionToken.get() == token) {
                    emitError("Torrent stream interrupted: ${t.message ?: "unexpected error"}")
                }
            }
        }
    }

    private fun generateAuthToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun startLoopbackServer(
        token: Long,
        file: File,
        fileIndex: Int,
        fileSize: Long,
        fileOffset: Long,
        pieceLength: Int,
        firstPiece: Int,
        lastPiece: Int,
        ext: String,
        mimeType: String
    ): ActiveStreamDescriptor? {
        return runCatching {
            runCatching { serverSocket?.close() }
            val ss = ServerSocket(0, 12, InetAddress.getByName("127.0.0.1"))
            serverSocket = ss
            val port = ss.localPort
            val authToken = generateAuthToken()
            val streamUrl = "http://127.0.0.1:$port/$authToken/video.$ext"
            val desc = ActiveStreamDescriptor(
                token = token,
                file = file,
                fileIndex = fileIndex,
                fileSize = fileSize,
                fileOffset = fileOffset,
                pieceLength = pieceLength,
                firstPiece = firstPiece,
                lastPiece = lastPiece,
                ext = ext,
                mimeType = mimeType,
                port = port,
                authToken = authToken,
                streamUrl = streamUrl
            )

            serverExecutor.execute {
                while (!ss.isClosed && sessionToken.get() == token) {
                    val client = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    serverExecutor.execute { handleHttpClient(client, desc) }
                }
            }
            desc
        }.getOrNull()
    }

    private fun handleHttpClient(socket: Socket, desc: ActiveStreamDescriptor) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return
                if (requestLine.length > 1024) {
                    writeSimpleResponse(s, "414 URI Too Long", "Request line too long")
                    return
                }
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
                val requestPath = parts.getOrNull(1)?.substringBefore('?') ?: ""
                if (method != "GET" && method != "HEAD") {
                    writeSimpleResponse(s, "405 Method Not Allowed", "Method Not Allowed")
                    return
                }

                val expectedPath = "/${desc.authToken}/video.${desc.ext}"
                val pathOk = MessageDigest.isEqual(
                    requestPath.toByteArray(Charsets.UTF_8),
                    expectedPath.toByteArray(Charsets.UTF_8)
                )
                if (!pathOk) {
                    writeSimpleResponse(s, "403 Forbidden", "Forbidden")
                    return
                }

                var rangeHeader: String? = null
                var hostHeader: String? = null
                var originHeader: String? = null
                var headerCount = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    headerCount++
                    if (headerCount > 40 || line.length > 4096) {
                        writeSimpleResponse(s, "400 Bad Request", "Invalid headers")
                        return
                    }
                    when {
                        line.startsWith("Range:", ignoreCase = true) -> rangeHeader = line.substringAfter(':').trim()
                        line.startsWith("Host:", ignoreCase = true) -> hostHeader = line.substringAfter(':').trim().lowercase(Locale.US)
                        line.startsWith("Origin:", ignoreCase = true) -> originHeader = line.substringAfter(':').trim()
                    }
                }

                // Block browser/WebView cross-origin probes and DNS rebinding attacks
                if (!originHeader.isNullOrEmpty()) {
                    writeSimpleResponse(s, "403 Forbidden", "Cross-origin access denied")
                    return
                }
                if (hostHeader != null && hostHeader != "127.0.0.1:${desc.port}" && hostHeader != "localhost:${desc.port}") {
                    writeSimpleResponse(s, "403 Forbidden", "Invalid host header")
                    return
                }

                val file = desc.file
                val totalLength = desc.fileSize
                if (totalLength <= 0L) {
                    writeSimpleResponse(s, "404 Not Found", "Stream unavailable")
                    return
                }
                val rootCanon = cacheRoot.canonicalPath + File.separator
                val fileCanon = file.canonicalPath
                if (!fileCanon.startsWith(rootCanon)) {
                    writeSimpleResponse(s, "403 Forbidden", "Invalid stream path")
                    return
                }

                var startByte = 0L
                var endByte = totalLength - 1L
                var isPartial = false

                if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
                    val spec = rangeHeader.substring(6).substringBefore(',').trim()
                    val dashIdx = spec.indexOf('-')
                    if (dashIdx >= 0) {
                        val sStr = spec.substring(0, dashIdx).trim()
                        val eStr = spec.substring(dashIdx + 1).trim()
                        if (sStr.isEmpty() && eStr.isNotEmpty()) {
                            val suffix = eStr.toLongOrNull() ?: 0L
                            startByte = (totalLength - suffix).coerceAtLeast(0L)
                            endByte = totalLength - 1L
                        } else {
                            startByte = sStr.toLongOrNull() ?: 0L
                            endByte = if (eStr.isNotEmpty()) eStr.toLongOrNull() ?: (totalLength - 1L) else totalLength - 1L
                        }
                        if (startByte < 0L || startByte >= totalLength || endByte < startByte) {
                            val out = BufferedOutputStream(s.getOutputStream())
                            val resp = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                                "Content-Range: bytes */$totalLength\r\n" +
                                "Connection: close\r\n\r\n"
                            out.write(resp.toByteArray(Charsets.US_ASCII))
                            out.flush()
                            return
                        }
                        endByte = endByte.coerceAtMost(totalLength - 1L)
                        isPartial = true
                    }
                }

                val contentLength = (endByte - startByte) + 1L
                val out = BufferedOutputStream(s.getOutputStream(), STREAM_CHUNK_BYTES)
                val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                val header = buildString {
                    append(statusLine).append("\r\n")
                    append("Content-Type: ").append(desc.mimeType).append("\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    append("Content-Length: ").append(contentLength).append("\r\n")
                    if (isPartial) {
                        append("Content-Range: bytes ").append(startByte).append('-').append(endByte)
                            .append('/').append(totalLength).append("\r\n")
                    }
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.US_ASCII))
                out.flush()

                if (method == "HEAD") return

                streamFileRange(desc, startByte, endByte, out)
            }
        }
    }

    private fun streamFileRange(
        desc: ActiveStreamDescriptor,
        startByte: Long,
        endByte: Long,
        out: BufferedOutputStream
    ) {
        var remaining = (endByte - startByte) + 1L
        var offset = startByte
        val buf = ByteArray(STREAM_CHUNK_BYTES)
        var raf: RandomAccessFile? = null
        var zeroReads = 0
        try {
            while (remaining > 0L && sessionToken.get() == desc.token) {
                val pieceIdx = byteOffsetToPiece(desc, offset)
                if (!waitForPiece(desc, pieceIdx)) {
                    break
                }
                if (raf == null) {
                    if (!desc.file.exists()) {
                        if (++zeroReads > 250) break
                        Thread.sleep(150L)
                        continue
                    }
                    raf = RandomAccessFile(desc.file, "r")
                }
                raf.seek(offset)
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = raf.read(buf, 0, toRead)
                if (read <= 0) {
                    if (++zeroReads > 250) break
                    Thread.sleep(100L)
                    continue
                }
                zeroReads = 0
                out.write(buf, 0, read)
                offset += read
                remaining -= read
            }
            out.flush()
        } finally {
            runCatching { raf?.close() }
        }
    }

    private fun byteOffsetToPiece(desc: ActiveStreamDescriptor, fileRelativeByte: Long): Int {
        val pLen = desc.pieceLength
        if (pLen <= 0) return desc.firstPiece
        return ((desc.fileOffset + fileRelativeByte) / pLen.toLong()).toInt()
            .coerceIn(desc.firstPiece, desc.lastPiece)
    }

    private fun waitForPiece(desc: ActiveStreamDescriptor, pieceIdx: Int): Boolean {
        val handle = activeHandle ?: return false
        if (!runCatching { handle.isValid }.getOrDefault(false)) return false
        if (runCatching { handle.havePiece(pieceIdx) }.getOrDefault(false)) {
            prefetchAheadPieces(handle, desc, pieceIdx)
            return true
        }
        // Boost requested piece + next 4 pieces immediately for smooth seek/streaming
        for (i in 0..4) {
            val p = (pieceIdx + i).coerceAtMost(desc.lastPiece)
            runCatching {
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, i * 120)
            }
        }
        val deadline = System.currentTimeMillis() + PIECE_WAIT_TIMEOUT_MS
        while (sessionToken.get() == desc.token && System.currentTimeMillis() < deadline) {
            if (!runCatching { handle.isValid }.getOrDefault(false)) return false
            if (runCatching { handle.havePiece(pieceIdx) }.getOrDefault(false)) {
                prefetchAheadPieces(handle, desc, pieceIdx)
                return true
            }
            try {
                Thread.sleep(160L)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    private fun prefetchAheadPieces(
        handle: TorrentHandle,
        desc: ActiveStreamDescriptor,
        currentPiece: Int
    ) {
        for (i in 1..6) {
            val p = (currentPiece + i).coerceAtMost(desc.lastPiece)
            runCatching {
                if (!handle.havePiece(p)) {
                    handle.piecePriority(p, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(p, i * 250)
                }
            }
        }
    }

    private fun writeSimpleResponse(socket: Socket, status: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val out = BufferedOutputStream(socket.getOutputStream())
        val resp = "HTTP/1.1 $status\r\nContent-Type: text/plain\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(resp.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun cleanCacheDirectory(preserveDirName: String? = null) {
        runCatching {
            if (!cacheRoot.exists()) return@runCatching
            if (preserveDirName.isNullOrBlank()) {
                cacheRoot.deleteRecursively()
            } else {
                cacheRoot.listFiles()?.forEach { child ->
                    if (child.name != preserveDirName) {
                        child.deleteRecursively()
                    }
                }
            }
        }
    }

    private fun emitError(message: String) {
        _state.update {
            it.copy(
                phase = TorrentPhase.ERROR,
                errorMessage = message,
                isActive = true
            )
        }
    }
}
