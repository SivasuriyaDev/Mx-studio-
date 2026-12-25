package com.mxstudio.player.player

import android.content.Context
import android.util.Log
import com.mxstudio.player.network.ConnectivityRepository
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
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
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

/**
 * In-app sequential BitTorrent streaming engine backed by libtorrent4j + loopback HTTP Range server.
 * Streams video pieces directly into ExoPlayer without requiring any external torrent app.
 */
class TorrentStreamEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val cacheRoot = File(appContext.cacheDir, "torrent_stream")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
    private var activeTorrentInfo: TorrentInfo? = null

    @Volatile
    private var activeFileIndex: Int = -1

    @Volatile
    private var activeFilePath: File? = null

    @Volatile
    private var activeFileSize: Long = 0L

    @Volatile
    private var activeFileOffset: Long = 0L

    @Volatile
    private var activePieceLength: Int = 0

    @Volatile
    private var activeFirstPiece: Int = 0

    @Volatile
    private var activeLastPiece: Int = 0

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var localStreamUrl: String? = null

    private var monitorJob: Job? = null
    private var startJob: Job? = null
    private val metadataReady = AtomicBoolean(false)
    private val readyEmitted = AtomicBoolean(false)
    private val sessionToken = AtomicLong(0L)

    companion object {
        private const val TAG = "TorrentStreamEngine"
        private const val INITIAL_BUFFER_MIN_BYTES = 2L * 1024L * 1024L // 2 MB
        private const val INITIAL_BUFFER_MAX_WAIT_BYTES = 8L * 1024L * 1024L // 8 MB
        private const val STREAM_CHUNK_BYTES = 64 * 1024
        private const val PIECE_WAIT_TIMEOUT_MS = 28_000L

        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "flv", "wmv")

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

        fun buildMagnetWithTrackers(magnetOrHash: String, title: String): String {
            val clean = magnetOrHash.trim()
            val base = if (clean.startsWith("magnet:", ignoreCase = true)) {
                clean
            } else {
                val encTitle = runCatching { URLEncoder.encode(title, "UTF-8") }.getOrDefault(title)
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

        fun extractInfoHashFromMagnet(magnet: String): String? {
            val match = Regex("xt=urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})", RegexOption.IGNORE_CASE)
                .find(magnet)
            return match?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        }
    }

    fun startMagnetOrTorrent(
        magnetOrHash: String?,
        torrentUrl: String?,
        referer: String?,
        title: String,
        preferredFileIdx: Int? = null
    ): StateFlow<TorrentStreamState> {
        stopInternal(resetToIdle = false)
        val token = sessionToken.incrementAndGet()
        val fallbackMagnet = magnetOrHash?.takeIf { it.isNotBlank() }
            ?.let { buildMagnetWithTrackers(it, title) }

        _state.value = TorrentStreamState(
            phase = TorrentPhase.FETCHING_METADATA,
            title = title,
            progressPercent = 0,
            magnetFallbackUri = fallbackMagnet,
            isActive = true
        )

        startJob = scope.launch {
            try {
                cleanCacheDirectory()
                cacheRoot.mkdirs()

                val mgr = ensureSessionStarted()
                if (sessionToken.get() != token) return@launch

                // Prefer direct .torrent download when provided (instant metadata), otherwise magnet
                var torrentInfo: TorrentInfo? = null
                if (!torrentUrl.isNullOrBlank()) {
                    val bytes = downloadTorrentBytes(torrentUrl, referer)
                    if (bytes != null && bytes.isNotEmpty()) {
                        torrentInfo = runCatching { TorrentInfo.bdecode(bytes) }.getOrNull()
                    }
                }
                if (sessionToken.get() != token) return@launch

                val saveDir = File(cacheRoot, "active_$token").apply { mkdirs() }

                val listener = object : AlertListener {
                    override fun types(): IntArray = intArrayOf(
                        AlertType.ADD_TORRENT.swig(),
                        AlertType.METADATA_RECEIVED.swig(),
                        AlertType.TORRENT_ERROR.swig()
                    )

                    override fun alert(alert: Alert<*>) {
                        if (sessionToken.get() != token) return
                        when (alert.type()) {
                            AlertType.ADD_TORRENT -> {
                                val addAlert = alert as? AddTorrentAlert ?: return
                                val handle = addAlert.handle()
                                if (handle != null && handle.isValid) {
                                    activeHandle = handle
                                }
                            }
                            AlertType.METADATA_RECEIVED -> {
                                val metaAlert = alert as? MetadataReceivedAlert ?: return
                                val handle = metaAlert.handle()
                                if (handle != null && handle.isValid) {
                                    activeHandle = handle
                                    val ti = runCatching { handle.torrentFile() }.getOrNull()
                                    if (ti != null && metadataReady.compareAndSet(false, true)) {
                                        configureSequentialVideoDownload(handle, ti, saveDir, preferredFileIdx, token)
                                    }
                                }
                            }
                            AlertType.TORRENT_ERROR -> {
                                val err = (alert as? TorrentErrorAlert)?.error()?.getMessage()
                                if (!err.isNullOrBlank() && !readyEmitted.get()) {
                                    Log.w(TAG, "Torrent error: $err")
                                }
                            }
                            else -> Unit
                        }
                    }
                }
                alertListener = listener
                mgr.addListener(listener)

                if (torrentInfo != null) {
                    val infoHash = torrentInfo.infoHash()
                    val handle = mgr.find(infoHash)?.takeIf { it.isValid }
                    if (handle != null) {
                        activeHandle = handle
                    } else {
                        mgr.download(torrentInfo, saveDir)
                        delay(200L)
                        activeHandle = mgr.find(infoHash)
                    }
                    val th = activeHandle
                    val safeMagnet = fallbackMagnet ?: th?.takeIf { it.isValid }?.let { h ->
                        runCatching { h.makeMagnetUri() }.getOrNull()
                    }
                    _state.update { it.copy(magnetFallbackUri = safeMagnet) }
                    if (th != null && th.isValid && metadataReady.compareAndSet(false, true)) {
                        configureSequentialVideoDownload(th, torrentInfo, saveDir, preferredFileIdx, token)
                    }
                } else if (!fallbackMagnet.isNullOrBlank()) {
                    mgr.download(fallbackMagnet, saveDir, TorrentFlags.SEQUENTIAL_DOWNLOAD)
                } else {
                    emitError("No valid magnet link or .torrent file found for this stream.")
                    return@launch
                }

                startMonitoringLoop(token, saveDir, preferredFileIdx)
            } catch (t: Throwable) {
                if (sessionToken.get() == token) {
                    Log.e(TAG, "Failed to start torrent engine", t)
                    emitError("In-app torrent engine could not start: ${t.message ?: "unexpected error"}")
                }
            }
        }
        return state
    }

    fun stopAndCleanup() {
        stopInternal(resetToIdle = true)
    }

    fun release() {
        stopInternal(resetToIdle = true)
        runCatching {
            alertListener?.let { session?.removeListener(it) }
            session?.stop()
        }
        alertListener = null
        session = null
    }

    private fun stopInternal(resetToIdle: Boolean) {
        sessionToken.incrementAndGet()
        startJob?.cancel()
        startJob = null
        monitorJob?.cancel()
        monitorJob = null
        metadataReady.set(false)
        readyEmitted.set(false)

        runCatching { serverSocket?.close() }
        serverSocket = null
        localStreamUrl = null

        val mgr = session
        val listener = alertListener
        alertListener = null
        if (mgr != null && listener != null) {
            runCatching { mgr.removeListener(listener) }
        }

        val handle = activeHandle
        activeHandle = null
        activeTorrentInfo = null
        activeFileIndex = -1
        activeFilePath = null
        activeFileSize = 0L
        activeFileOffset = 0L
        activePieceLength = 0
        activeFirstPiece = 0
        activeLastPiece = 0

        if (mgr != null && handle != null) {
            runCatching {
                if (handle.isValid) {
                    mgr.remove(handle, SessionHandle.DELETE_FILES)
                }
            }
        }

        scope.launch { cleanCacheDirectory() }

        if (resetToIdle) {
            _state.value = TorrentStreamState()
        }
    }

    private fun ensureSessionStarted(): SessionManager {
        val existing = session
        if (existing != null && existing.isRunning) return existing
        val mgr = SessionManager()
        mgr.start()
        session = mgr
        return mgr
    }

    private fun downloadTorrentBytes(url: String, referer: String?): ByteArray? {
        return runCatching {
            val sanitized = ConnectivityRepository.sanitizeUrl(url)
            val reqBuilder = Request.Builder()
                .url(sanitized)
                .header("User-Agent", ConnectivityRepository.DESKTOP_BROWSER_UA)
                .header("Accept", "application/x-bittorrent,application/octet-stream,*/*")
            if (!referer.isNullOrBlank()) {
                reqBuilder.header("Referer", referer)
            }
            ConnectivityRepository.client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                // Validate it looks like bencoded dictionary ('d' prefix) and reasonable size (< 10 MB)
                if (bytes.size in 16..10_000_000 && bytes[0] == 'd'.code.toByte()) bytes else null
            }
        }.getOrNull()
    }

    private fun configureSequentialVideoDownload(
        handle: TorrentHandle,
        ti: TorrentInfo,
        saveDir: File,
        preferredFileIdx: Int?,
        token: Long
    ) {
        if (sessionToken.get() != token) return
        val fs = ti.files()
        val numFiles = fs.numFiles()
        if (numFiles <= 0) {
            emitError("This torrent contains no files.")
            return
        }

        val chosenIdx = selectVideoFileIndex(ti, preferredFileIdx)
        val relPath = fs.filePath(chosenIdx)
        val fileSize = fs.fileSize(chosenIdx)
        val fileOffset = fs.fileOffset(chosenIdx)
        val fileName = fs.fileName(chosenIdx).ifBlank { File(relPath).name }

        // Path traversal guard: ensure target file remains strictly under saveDir
        val targetFile = File(saveDir, relPath)
        val canonicalSave = saveDir.canonicalPath + File.separator
        if (!targetFile.canonicalPath.startsWith(canonicalSave)) {
            emitError("Unsafe file path detected in torrent metadata.")
            return
        }

        // Ignore non-selected files, prioritize chosen video
        val priorities = Array(numFiles) { idx ->
            if (idx == chosenIdx) Priority.DEFAULT else Priority.IGNORE
        }
        runCatching { handle.prioritizeFiles(priorities) }
        runCatching { handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD) }

        val pieceLength = ti.pieceLength()
        val totalPieces = ti.numPieces()
        val firstPiece = (fileOffset / pieceLength).toInt().coerceIn(0, (totalPieces - 1).coerceAtLeast(0))
        val lastPiece = (((fileOffset + fileSize - 1L).coerceAtLeast(fileOffset)) / pieceLength)
            .toInt()
            .coerceIn(firstPiece, (totalPieces - 1).coerceAtLeast(firstPiece))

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

        activeTorrentInfo = ti
        activeFileIndex = chosenIdx
        activeFilePath = targetFile
        activeFileSize = fileSize
        activeFileOffset = fileOffset
        activePieceLength = pieceLength
        activeFirstPiece = firstPiece
        activeLastPiece = lastPiece

        val url = startLoopbackServer(fileName, token)
        localStreamUrl = url

        _state.update {
            it.copy(
                phase = TorrentPhase.CONNECTING_PEERS,
                fileName = fileName,
                fileSizeBytes = fileSize,
                localStreamUrl = url
            )
        }
    }

    private fun selectVideoFileIndex(ti: TorrentInfo, preferredIdx: Int?): Int {
        val fs = ti.files()
        val count = fs.numFiles()
        if (preferredIdx != null && preferredIdx in 0 until count) {
            return preferredIdx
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

    private fun startMonitoringLoop(token: Long, saveDir: File, preferredFileIdx: Int?) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            while (isActive && sessionToken.get() == token) {
                val handle: TorrentHandle? = activeHandle?.takeIf { it.isValid }

                if (handle != null && handle.isValid) {
                    val status = runCatching { handle.status() }.getOrNull()
                    if (status != null) {
                        if (!metadataReady.get() && status.hasMetadata()) {
                            val ti = runCatching { handle.torrentFile() }.getOrNull()
                            if (ti != null && metadataReady.compareAndSet(false, true)) {
                                configureSequentialVideoDownload(handle, ti, saveDir, preferredFileIdx, token)
                            }
                        }

                        val speedBps = status.downloadPayloadRate().toLong().coerceAtLeast(0L)
                        val seeders = status.numSeeds().coerceAtLeast(0)
                        val peers = status.numPeers().coerceAtLeast(0)
                        val fileIdx = activeFileIndex
                        val fileSize = activeFileSize
                        val fileProgBytes = if (fileIdx >= 0) {
                            runCatching { handle.fileProgress().getOrNull(fileIdx) ?: 0L }.getOrDefault(0L)
                        } else 0L

                        if (metadataReady.get() && fileSize > 0L) {
                            val targetBuffer = minOf(
                                INITIAL_BUFFER_MAX_WAIT_BYTES,
                                maxOf(INITIAL_BUFFER_MIN_BYTES, fileSize / 80L)
                            )
                            val bufferPct = ((fileProgBytes.toDouble() / targetBuffer.toDouble()) * 100.0)
                                .toInt()
                                .coerceIn(0, 100)
                            val overallPct = ((fileProgBytes.toDouble() / fileSize.toDouble()) * 100.0)
                                .toInt()
                                .coerceIn(0, 100)

                            val haveHeadPiece = runCatching { handle.havePiece(activeFirstPiece) }.getOrDefault(false)
                            val streamUrl = localStreamUrl
                            val readyNow = !streamUrl.isNullOrBlank() &&
                                activeFilePath?.exists() == true &&
                                haveHeadPiece &&
                                (fileProgBytes >= targetBuffer || fileProgBytes >= fileSize)

                            if (readyNow && readyEmitted.compareAndSet(false, true)) {
                                _state.update {
                                    it.copy(
                                        phase = TorrentPhase.READY,
                                        progressPercent = 100,
                                        downloadSpeedBps = speedBps,
                                        seeders = seeders,
                                        peers = peers,
                                        bufferedBytes = fileProgBytes,
                                        localStreamUrl = streamUrl,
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
        }
    }

    private fun startLoopbackServer(fileName: String, token: Long): String {
        runCatching { serverSocket?.close() }
        val ss = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        val port = ss.localPort
        val safeExt = fileName.substringAfterLast('.', "mp4")
            .lowercase(Locale.US)
            .takeIf { it in VIDEO_EXTENSIONS } ?: "mp4"

        serverExecutor.execute {
            while (!ss.isClosed && sessionToken.get() == token) {
                val client = try {
                    ss.accept()
                } catch (_: Throwable) {
                    break
                }
                serverExecutor.execute { handleHttpClient(client, safeExt, token) }
            }
        }
        return "http://127.0.0.1:$port/video.$safeExt"
    }

    private fun handleHttpClient(socket: Socket, ext: String, token: Long) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 30_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
                if (method != "GET" && method != "HEAD") {
                    writeSimpleResponse(s, "405 Method Not Allowed", "Method Not Allowed")
                    return
                }

                var rangeHeader: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line.substringAfter(':').trim()
                    }
                }

                val file = activeFilePath
                val totalLength = activeFileSize
                if (file == null || totalLength <= 0L) {
                    writeSimpleResponse(s, "404 Not Found", "Stream unavailable")
                    return
                }

                val mimeType = when (ext) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    "avi" -> "video/x-msvideo"
                    "mov" -> "video/quicktime"
                    "ts" -> "video/mp2t"
                    else -> "video/mp4"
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
                    append("Content-Type: ").append(mimeType).append("\r\n")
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

                streamFileRange(file, startByte, endByte, out, token)
            }
        }
    }

    private fun streamFileRange(
        file: File,
        startByte: Long,
        endByte: Long,
        out: BufferedOutputStream,
        token: Long
    ) {
        var remaining = (endByte - startByte) + 1L
        var offset = startByte
        val buf = ByteArray(STREAM_CHUNK_BYTES)
        var raf: RandomAccessFile? = null
        try {
            while (remaining > 0L && sessionToken.get() == token) {
                val pieceIdx = byteOffsetToPiece(offset)
                if (!waitForPiece(pieceIdx, token)) {
                    break
                }
                if (raf == null) {
                    if (!file.exists()) {
                        Thread.sleep(150L)
                        continue
                    }
                    raf = RandomAccessFile(file, "r")
                }
                raf.seek(offset)
                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                val read = raf.read(buf, 0, toRead)
                if (read <= 0) {
                    Thread.sleep(100L)
                    continue
                }
                out.write(buf, 0, read)
                offset += read
                remaining -= read
            }
            out.flush()
        } finally {
            runCatching { raf?.close() }
        }
    }

    private fun byteOffsetToPiece(fileRelativeByte: Long): Int {
        val pLen = activePieceLength
        if (pLen <= 0) return activeFirstPiece
        return ((activeFileOffset + fileRelativeByte) / pLen).toInt()
            .coerceIn(activeFirstPiece, activeLastPiece)
    }

    private fun waitForPiece(pieceIdx: Int, token: Long): Boolean {
        val handle = activeHandle ?: return false
        if (!handle.isValid) return false
        if (runCatching { handle.havePiece(pieceIdx) }.getOrDefault(false)) {
            prefetchAheadPieces(handle, pieceIdx)
            return true
        }
        // Boost requested piece + next 4 pieces immediately for smooth seek/streaming
        for (i in 0..4) {
            val p = (pieceIdx + i).coerceAtMost(activeLastPiece)
            runCatching {
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, i * 120)
            }
        }
        val deadline = System.currentTimeMillis() + PIECE_WAIT_TIMEOUT_MS
        while (sessionToken.get() == token && System.currentTimeMillis() < deadline) {
            if (!handle.isValid) return false
            if (runCatching { handle.havePiece(pieceIdx) }.getOrDefault(false)) {
                prefetchAheadPieces(handle, pieceIdx)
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

    private fun prefetchAheadPieces(handle: TorrentHandle, currentPiece: Int) {
        for (i in 1..6) {
            val p = (currentPiece + i).coerceAtMost(activeLastPiece)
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

    private fun cleanCacheDirectory() {
        runCatching {
            if (cacheRoot.exists()) {
                cacheRoot.deleteRecursively()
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
