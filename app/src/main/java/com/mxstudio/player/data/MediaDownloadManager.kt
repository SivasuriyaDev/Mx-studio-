package com.mxstudio.player.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.mxstudio.player.R
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.network.ConnectivityRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class DownloadPhase {
    RESOLVING,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTaskState(
    val streamId: String,
    val title: String,
    val fileName: String = "",
    val phase: DownloadPhase = DownloadPhase.RESOLVING,
    val progressPercent: Int = 0,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBps: Long = 0L,
    val errorMessage: String? = null,
    val savedUri: String? = null
)

/**
 * Reliable in-app video downloader backed by ConnectivityRepository.streamClient.
 * Reuses custom DoH DNS, shared cookies, Referer/Origin/User-Agent headers, and supports
 * both direct binary downloads (MP4/MKV/WEBM/TS) and finite VOD HLS (.m3u8) streams.
 * Saves to public Downloads/MXStudio via MediaStore (API 29+) with app-owned fallback.
 */
class MediaDownloadManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()
    private val notifIds = ConcurrentHashMap<String, Int>()
    private var nextNotifId = 4100

    private val _downloads = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadTaskState>> = _downloads.asStateFlow()

    companion object {
        private const val TAG = "MediaDownloadManager"
        private const val CHANNEL_ID = "mx_downloads"
        private const val BUFFER_SIZE = 64 * 1024
        private const val NOTIF_THROTTLE_MS = 600L

        @Volatile
        private var instance: MediaDownloadManager? = null

        fun getInstance(context: Context): MediaDownloadManager =
            instance ?: synchronized(this) {
                instance ?: MediaDownloadManager(context).also { instance = it }
            }

        fun sanitizeFileName(rawName: String, fallbackExt: String = "mp4"): String {
            val cleaned = rawName
                .replace("..", "_")
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .replace(Regex("\\s+"), "_")
                .trim('.', '_', ' ')
                .take(120)
                .ifBlank { "MXStudio_Video" }
            val hasExt = Regex("\\.(mp4|mkv|webm|mov|m4v|avi|ts)$", RegexOption.IGNORE_CASE).containsMatchIn(cleaned)
            return if (hasExt) cleaned else "$cleaned.$fallbackExt"
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
            return String.format(Locale.US, "%.2f GB", mb / 1024.0)
        }
    }

    init {
        ensureNotificationChannel()
    }

    fun markResolving(streamId: String, title: String) {
        cancelledIds.remove(streamId)
        updateTask(
            streamId,
            DownloadTaskState(
                streamId = streamId,
                title = title,
                phase = DownloadPhase.RESOLVING,
                progressPercent = 0
            )
        )
    }

    fun markFailed(streamId: String, title: String, message: String) {
        if (streamId in cancelledIds) return
        updateTask(
            streamId,
            DownloadTaskState(
                streamId = streamId,
                title = title,
                phase = DownloadPhase.FAILED,
                errorMessage = message
            )
        )
    }

    fun isCancelled(streamId: String): Boolean = streamId in cancelledIds

    fun isActivelyDownloading(streamId: String): Boolean = activeJobs[streamId]?.isActive == true

    fun cancelDownload(streamId: String) {
        cancelledIds.add(streamId)
        activeCalls.remove(streamId)?.cancel()
        activeJobs.remove(streamId)?.cancel()
        _downloads.update { current ->
            val prev = current[streamId] ?: return@update current
            current + (streamId to prev.copy(phase = DownloadPhase.CANCELLED, speedBps = 0L, errorMessage = null))
        }
        dismissNotification(streamId)
    }

    private fun checkCancelled(streamId: String, active: Boolean) {
        if (streamId in cancelledIds || !active) {
            throw CancellationException("Download cancelled")
        }
    }

    fun startDownload(
        streamId: String,
        title: String,
        rawUrl: String,
        suggestedFileName: String,
        qualityLabel: String,
        audioLabel: String,
        referer: String?,
        origin: String?,
        cookie: String?,
        userAgent: String?,
        thumbnailUrl: String?,
        onCompleted: (MediaItem, String) -> Unit,
        onFailed: (String) -> Unit
    ) {
        activeCalls.remove(streamId)?.cancel()
        activeJobs.remove(streamId)?.cancel()
        cancelledIds.remove(streamId)
        val job = scope.launch {
            var target: DownloadTarget? = null
            val notifId = notifIds.getOrPut(streamId) { nextNotifId++ }
            try {
                checkCancelled(streamId, currentCoroutineContext().isActive)
                val safeUrl = ConnectivityRepository.sanitizeUrl(rawUrl)
                if (!ConnectivityRepository.isPublicHttpUrl(safeUrl)) {
                    throw IOException("Invalid or blocked download URL")
                }

                val headers = buildHeaders(safeUrl, referer, origin, cookie, userAgent)
                val probeReq = Request.Builder().url(safeUrl).apply {
                    headers.forEach { (k, v) -> header(k, v) }
                }.get().build()

                val isHlsUrl = isHlsUrl(safeUrl)
                updateTask(
                    streamId,
                    DownloadTaskState(
                        streamId = streamId,
                        title = title,
                        fileName = suggestedFileName,
                        phase = DownloadPhase.DOWNLOADING,
                        progressPercent = 0
                    )
                )
                postProgressNotification(notifId, title, "Starting download...", 0, true)

                if (isHlsUrl) {
                    val m3u8Text = fetchTextWithHeaders(streamId, safeUrl, headers)
                    if (m3u8Text.trimStart().startsWith("#EXTM3U", ignoreCase = true)) {
                        val hlsResult = downloadHlsVod(
                            streamId = streamId,
                            title = title,
                            playlistUrl = safeUrl,
                            playlistText = m3u8Text,
                            baseName = suggestedFileName,
                            headers = headers,
                            notifId = notifId,
                            targetProvider = { fileName, mime ->
                                createDownloadTarget(fileName, mime).also { target = it }
                            }
                        )
                        checkCancelled(streamId, currentCoroutineContext().isActive)
                        val saved = target ?: throw IOException("Could not create destination file")
                        val finalizedUri = finalizeTarget(saved)
                        completeTask(
                            streamId = streamId,
                            title = title,
                            fileName = saved.displayName,
                            bytes = hlsResult,
                            uriString = finalizedUri,
                            qualityLabel = qualityLabel,
                            audioLabel = audioLabel,
                            thumbnailUrl = thumbnailUrl,
                            notifId = notifId,
                            onCompleted = onCompleted
                        )
                        return@launch
                    }
                }

                val call = ConnectivityRepository.streamClient.newCall(probeReq)
                activeCalls[streamId] = call
                try {
                    checkCancelled(streamId, currentCoroutineContext().isActive)
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("Server returned HTTP ${resp.code}")
                        }
                        val finalReqUrl = resp.request.url.toString()
                        val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                        val disp = resp.header("Content-Disposition").orEmpty()
                        val body = resp.body ?: throw IOException("Empty server response")

                    // Handle redirected or mislabeled HLS playlists cleanly
                    if ("mpegurl" in ct || isHlsUrl(finalReqUrl)) {
                        val m3u8Text = body.string()
                        if (!m3u8Text.trimStart().startsWith("#EXTM3U", ignoreCase = true)) {
                            throw IOException("Stream playlist is unavailable or expired")
                        }
                        val hlsResult = downloadHlsVod(
                            streamId = streamId,
                            title = title,
                            playlistUrl = finalReqUrl,
                            playlistText = m3u8Text,
                            baseName = suggestedFileName,
                            headers = headers,
                            notifId = notifId,
                            targetProvider = { fileName, mime ->
                                createDownloadTarget(fileName, mime).also { target = it }
                            }
                        )
                        val saved = target ?: throw IOException("Could not create destination file")
                        val finalizedUri = finalizeTarget(saved)
                        completeTask(
                            streamId = streamId,
                            title = title,
                            fileName = saved.displayName,
                            bytes = hlsResult,
                            uriString = finalizedUri,
                            qualityLabel = qualityLabel,
                            audioLabel = audioLabel,
                            thumbnailUrl = thumbnailUrl,
                            notifId = notifId,
                            onCompleted = onCompleted
                        )
                        return@launch
                    }

                    if ("text/html" in ct || "application/json" in ct || "application/xhtml" in ct ||
                        ("text/" in ct && "attachment" !in disp.lowercase(Locale.US))
                    ) {
                        throw IOException("Host returned a web page instead of a video file — try another server")
                    }

                    val ext = resolveVideoExtension(finalReqUrl, disp, ct, suggestedFileName)
                    val finalFileName = sanitizeFileName(
                        rawName = extractDispositionFileName(disp) ?: suggestedFileName,
                        fallbackExt = ext
                    )
                    val mime = mimeForExtension(finalFileName.substringAfterLast('.', ext))
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: -1L
                    val dest = createDownloadTarget(finalFileName, mime).also { target = it }

                    var downloaded = 0L
                    var lastReportAt = 0L
                    var lastBytes = 0L
                    var speedBps = 0L
                    val startAt = System.currentTimeMillis()
                    val buf = ByteArray(BUFFER_SIZE)

                    dest.outputStream.use { out ->
                        body.byteStream().use { input ->
                            while (true) {
                                checkCancelled(streamId, currentCoroutineContext().isActive)
                                val read = input.read(buf)
                                if (read == -1) break
                                checkCancelled(streamId, currentCoroutineContext().isActive)
                                out.write(buf, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastReportAt >= 350L) {
                                    val dtMs = (now - lastReportAt).coerceAtLeast(1L)
                                    val instantBps = if (lastReportAt > 0L) {
                                        ((downloaded - lastBytes) * 1000L) / dtMs
                                    } else {
                                        (downloaded * 1000L) / (now - startAt).coerceAtLeast(1L)
                                    }
                                    speedBps = if (speedBps == 0L) instantBps else ((speedBps * 2 + instantBps) / 3)
                                    val pct = if (totalBytes > 0L) {
                                        ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                    } else 0
                                    updateTask(
                                        streamId,
                                        DownloadTaskState(
                                            streamId = streamId,
                                            title = title,
                                            fileName = dest.displayName,
                                            phase = DownloadPhase.DOWNLOADING,
                                            progressPercent = pct,
                                            bytesDownloaded = downloaded,
                                            totalBytes = totalBytes,
                                            speedBps = speedBps
                                        )
                                    )
                                    if (now - lastReportAt >= NOTIF_THROTTLE_MS || lastReportAt == 0L) {
                                        val sub = buildString {
                                            append(formatBytes(downloaded))
                                            if (totalBytes > 0L) append(" / ").append(formatBytes(totalBytes))
                                            if (speedBps > 0L) append(" · ").append(formatBytes(speedBps)).append("/s")
                                        }
                                        postProgressNotification(notifId, finalFileName, sub, pct, totalBytes <= 0L)
                                    }
                                    lastReportAt = now
                                    lastBytes = downloaded
                                }
                            }
                            out.flush()
                        }
                    }

                    if (downloaded < 4096L) {
                        throw IOException("Downloaded file was empty or blocked by server")
                    }

                    checkCancelled(streamId, currentCoroutineContext().isActive)
                    val finalizedUri = finalizeTarget(dest)
                    completeTask(
                        streamId = streamId,
                        title = title,
                        fileName = dest.displayName,
                        bytes = downloaded,
                        uriString = finalizedUri,
                        qualityLabel = qualityLabel,
                        audioLabel = audioLabel,
                        thumbnailUrl = thumbnailUrl,
                        notifId = notifId,
                        onCompleted = onCompleted
                    )
                    }
                } finally {
                    activeCalls.remove(streamId, call)
                }
            } catch (ce: CancellationException) {
                target?.let { cleanupTarget(it) }
                dismissNotification(streamId)
                throw ce
            } catch (t: Throwable) {
                target?.let { cleanupTarget(it) }
                if (streamId in cancelledIds || !currentCoroutineContext().isActive) {
                    dismissNotification(streamId)
                    throw CancellationException("Download cancelled", t)
                }
                Log.w(TAG, "Download failed for $title", t)
                val msg = t.message?.takeIf { it.isNotBlank() } ?: "Download failed"
                updateTask(
                    streamId,
                    DownloadTaskState(
                        streamId = streamId,
                        title = title,
                        fileName = suggestedFileName,
                        phase = DownloadPhase.FAILED,
                        errorMessage = msg
                    )
                )
                postResultNotification(notifId, title, "Download failed: $msg", isError = true)
                onFailed(msg)
            } finally {
                val thisJob = currentCoroutineContext()[Job]
                if (thisJob != null) {
                    activeJobs.remove(streamId, thisJob)
                }
                activeCalls.remove(streamId)
            }
        }
        activeJobs[streamId] = job
    }

    private fun completeTask(
        streamId: String,
        title: String,
        fileName: String,
        bytes: Long,
        uriString: String,
        qualityLabel: String,
        audioLabel: String,
        thumbnailUrl: String?,
        notifId: Int,
        onCompleted: (MediaItem, String) -> Unit
    ) {
        updateTask(
            streamId,
            DownloadTaskState(
                streamId = streamId,
                title = title,
                fileName = fileName,
                phase = DownloadPhase.COMPLETED,
                progressPercent = 100,
                bytesDownloaded = bytes,
                totalBytes = bytes,
                speedBps = 0L,
                savedUri = uriString
            )
        )
        postResultNotification(notifId, fileName, "Saved to Downloads (${formatBytes(bytes)})", isError = false)
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val ext = fileName.substringAfterLast('.', "mp4").uppercase(Locale.US)
        val mediaItem = MediaItem(
            id = "dl_${Integer.toHexString((fileName + bytes).hashCode())}",
            title = title.ifBlank { fileName.substringBeforeLast('.') },
            artist = "Downloaded",
            album = "$qualityLabel · $audioLabel",
            filename = fileName,
            folder = "Downloads",
            kind = MediaKind.VIDEO,
            sizeBytes = bytes,
            resolution = qualityLabel,
            codec = ext,
            dateAdded = df.format(Date()),
            thumbnailUrl = thumbnailUrl,
            sourceUrl = uriString,
            isLocalImport = true,
            isNew = true
        )
        onCompleted(mediaItem, fileName)
    }

    private suspend fun downloadHlsVod(
        streamId: String,
        title: String,
        playlistUrl: String,
        playlistText: String,
        baseName: String,
        headers: Map<String, String>,
        notifId: Int,
        targetProvider: (String, String) -> DownloadTarget
    ): Long {
        var activeUrl = playlistUrl
        var activeText = playlistText

        // Resolve master playlist to highest quality playable variant
        if ("#EXT-X-STREAM-INF" in activeText) {
            val variantUrl = pickBestHlsVariant(activeUrl, activeText)
                ?: throw IOException("No downloadable video variant found in HLS playlist")
            activeUrl = variantUrl
            activeText = fetchTextWithHeaders(streamId, activeUrl, headers)
            if (!activeText.trimStart().startsWith("#EXTM3U", ignoreCase = true)) {
                throw IOException("Variant playlist unavailable")
            }
        }

        val lines = activeText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val isVod = lines.any { it.startsWith("#EXT-X-ENDLIST", ignoreCase = true) } ||
            lines.any { it.equals("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) }
        val segments = mutableListOf<HlsSegment>()
        var initMapUrl: String? = null
        var currentKeyUri: String? = null
        var currentKeyIv: ByteArray? = null
        var mediaSeq = 0L
        var isAesEncrypted = false

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", true) -> {
                    mediaSeq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-MAP:", true) -> {
                    val uri = extractAttr(line, "URI")
                    if (!uri.isNullOrBlank()) {
                        initMapUrl = resolveRelative(activeUrl, uri)
                    }
                }
                line.startsWith("#EXT-X-KEY:", true) -> {
                    val method = extractAttr(line, "METHOD")?.uppercase(Locale.US) ?: "NONE"
                    when (method) {
                        "NONE" -> {
                            currentKeyUri = null
                            currentKeyIv = null
                            isAesEncrypted = false
                        }
                        "AES-128" -> {
                            val uri = extractAttr(line, "URI")
                            currentKeyUri = uri?.let { resolveRelative(activeUrl, it) }
                            currentKeyIv = extractAttr(line, "IV")?.let { parseHexIv(it) }
                            isAesEncrypted = currentKeyUri != null
                        }
                        else -> throw IOException("Encrypted HLS stream ($method) cannot be downloaded directly")
                    }
                }
                !line.startsWith("#") -> {
                    val segUrl = resolveRelative(activeUrl, line) ?: continue
                    if (ConnectivityRepository.isPublicHttpUrl(segUrl)) {
                        segments.add(
                            HlsSegment(
                                url = segUrl,
                                sequence = mediaSeq + segments.size,
                                keyUri = if (isAesEncrypted) currentKeyUri else null,
                                explicitIv = if (isAesEncrypted) currentKeyIv else null
                            )
                        )
                    }
                }
            }
        }

        if (segments.isEmpty()) {
            throw IOException("No video segments found in stream playlist")
        }
        if (!isVod && segments.size <= 6) {
            throw IOException("Live stream cannot be downloaded")
        }

        val ext = if (initMapUrl != null) "mp4" else "ts"
        val cleanBase = baseName.substringBeforeLast('.')
        val fileName = sanitizeFileName("$cleanBase.$ext", ext)
        val dest = targetProvider(fileName, mimeForExtension(ext))
        val keyCache = HashMap<String, ByteArray>()

        var totalWritten = 0L
        var lastReportAt = 0L
        var lastBytes = 0L
        var speedBps = 0L
        val startAt = System.currentTimeMillis()

        dest.outputStream.use { out ->
            if (initMapUrl != null && ConnectivityRepository.isPublicHttpUrl(initMapUrl)) {
                val initBytes = fetchBytesWithRetry(streamId, initMapUrl, headers)
                out.write(initBytes)
                totalWritten += initBytes.size
            }

            segments.forEachIndexed { idx, seg ->
                checkCancelled(streamId, currentCoroutineContext().isActive)
                val rawBytes = fetchBytesWithRetry(streamId, seg.url, headers)
                val finalBytes = if (!seg.keyUri.isNullOrBlank()) {
                    val key = keyCache.getOrPut(seg.keyUri) {
                        fetchBytesWithRetry(streamId, seg.keyUri, headers)
                    }
                    val iv = seg.explicitIv ?: sequenceToIv(seg.sequence)
                    decryptAes128(rawBytes, key, iv)
                } else {
                    rawBytes
                }
                checkCancelled(streamId, currentCoroutineContext().isActive)
                out.write(finalBytes)
                totalWritten += finalBytes.size

                val now = System.currentTimeMillis()
                if (now - lastReportAt >= 350L || idx == segments.lastIndex) {
                    val dtMs = (now - lastReportAt).coerceAtLeast(1L)
                    val instantBps = if (lastReportAt > 0L) {
                        ((totalWritten - lastBytes) * 1000L) / dtMs
                    } else {
                        (totalWritten * 1000L) / (now - startAt).coerceAtLeast(1L)
                    }
                    speedBps = if (speedBps == 0L) instantBps else ((speedBps * 2 + instantBps) / 3)
                    val pct = (((idx + 1) * 100L) / segments.size).toInt().coerceIn(0, 99)
                    updateTask(
                        streamId,
                        DownloadTaskState(
                            streamId = streamId,
                            title = title,
                            fileName = dest.displayName,
                            phase = DownloadPhase.DOWNLOADING,
                            progressPercent = pct,
                            bytesDownloaded = totalWritten,
                            totalBytes = -1L,
                            speedBps = speedBps
                        )
                    )
                    if (now - lastReportAt >= NOTIF_THROTTLE_MS || idx == segments.lastIndex) {
                        val sub = "${idx + 1}/${segments.size} · ${formatBytes(totalWritten)}" +
                            if (speedBps > 0L) " · ${formatBytes(speedBps)}/s" else ""
                        postProgressNotification(notifId, dest.displayName, sub, pct, false)
                    }
                    lastReportAt = now
                    lastBytes = totalWritten
                }
            }
            out.flush()
        }

        if (totalWritten < 4096L) {
            throw IOException("Downloaded stream contained no playable video data")
        }
        return totalWritten
    }

    private data class HlsSegment(
        val url: String,
        val sequence: Long,
        val keyUri: String?,
        val explicitIv: ByteArray?
    )

    private fun pickBestHlsVariant(baseUrl: String, masterText: String): String? {
        val lines = masterText.lines().map { it.trim() }
        var bestBandwidth = -1L
        var bestUrl: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                val bw = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val nextLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                val abs = nextLine?.let { resolveRelative(baseUrl, it) }
                if (abs != null && ConnectivityRepository.isPublicHttpUrl(abs) && bw >= bestBandwidth) {
                    bestBandwidth = bw
                    bestUrl = abs
                }
            }
            i++
        }
        return bestUrl
    }

    private suspend fun fetchTextWithHeaders(streamId: String, url: String, headers: Map<String, String>): String {
        checkCancelled(streamId, currentCoroutineContext().isActive)
        val req = Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.get().build()
        val call = ConnectivityRepository.streamClient.newCall(req)
        activeCalls[streamId] = call
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} loading playlist")
                resp.body?.string().orEmpty()
            }
        } finally {
            activeCalls.remove(streamId, call)
        }
    }

    private suspend fun fetchBytesWithRetry(
        streamId: String,
        url: String,
        headers: Map<String, String>,
        retries: Int = 2
    ): ByteArray {
        var lastErr: Exception? = null
        for (attempt in 0..retries) {
            checkCancelled(streamId, currentCoroutineContext().isActive)
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.get().build()
            val call = ConnectivityRepository.streamClient.newCall(req)
            activeCalls[streamId] = call
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} downloading segment")
                    return resp.body?.bytes() ?: throw IOException("Empty segment response")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (streamId in cancelledIds || !currentCoroutineContext().isActive) {
                    throw CancellationException("Download cancelled", e)
                }
                lastErr = e
            } finally {
                activeCalls.remove(streamId, call)
            }
        }
        throw lastErr ?: IOException("Failed to fetch stream segment")
    }

    private fun decryptAes128(data: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
        if (keyBytes.size != 16) return data
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(data)
    }

    private fun sequenceToIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) {
            iv[i] = (v and 0xFFL).toByte()
            v = v ushr 8
        }
        return iv
    }

    private fun parseHexIv(raw: String): ByteArray? {
        val hex = raw.trim().removePrefix("0x").removePrefix("0X").padStart(32, '0')
        if (hex.length != 32 || !Regex("^[0-9a-fA-F]{32}$").matches(hex)) return null
        return ByteArray(16) { idx -> hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
    }

    private fun extractAttr(line: String, name: String): String? {
        val quoted = Regex("""$name="([^"]+)"""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.getOrNull(1)
        if (quoted != null) return quoted
        return Regex("""$name=([^,\s]+)""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.getOrNull(1)
    }

    private fun resolveRelative(baseUrl: String, ref: String): String? = runCatching {
        URI.create(baseUrl).resolve(ConnectivityRepository.sanitizeUrl(ref)).toString()
    }.getOrNull()

    private fun isHlsUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return ".m3u8" in low || "/hls/" in low || "master.txt" in low
    }

    private fun buildHeaders(
        url: String,
        referer: String?,
        origin: String?,
        cookie: String?,
        userAgent: String?
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        val cleanUa = ConnectivityRepository.sanitizeHeaderValue(userAgent)
        headers["User-Agent"] = cleanUa.ifBlank { ConnectivityRepository.DESKTOP_BROWSER_UA }
        headers["Accept"] = "*/*"
        val cleanRef = ConnectivityRepository.sanitizeHeaderValue(referer)
        if (cleanRef.isNotEmpty()) headers["Referer"] = cleanRef
        val resolvedOrigin = origin?.takeIf { it.isNotBlank() }
            ?: ConnectivityRepository.deriveOrigin(cleanRef.takeIf { it.isNotEmpty() })
        val cleanOrigin = ConnectivityRepository.sanitizeHeaderValue(resolvedOrigin)
        if (cleanOrigin.isNotEmpty()) headers["Origin"] = cleanOrigin

        val mergedCookie = listOfNotNull(
            cookie?.takeIf { it.isNotBlank() },
            ConnectivityRepository.getMergedCookieHeader(url, referer)
        ).flatMap { it.split(';') }
            .map { it.trim() }
            .filter { '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
            .takeIf { it.isNotEmpty() }
            ?.entries?.joinToString("; ") { "${it.key}=${it.value}" }
        val cleanCookie = ConnectivityRepository.sanitizeHeaderValue(mergedCookie)
        if (cleanCookie.isNotEmpty()) headers["Cookie"] = cleanCookie
        return headers
    }

    private data class DownloadTarget(
        val displayName: String,
        val outputStream: OutputStream,
        val mediaStoreUri: Uri? = null,
        val file: File? = null
    )

    private fun createDownloadTarget(fileName: String, mimeType: String): DownloadTarget {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MXStudio")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = runCatching {
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (uri != null) {
                val os = runCatching { resolver.openOutputStream(uri) }.getOrNull()
                if (os != null) {
                    return DownloadTarget(displayName = fileName, outputStream = os, mediaStoreUri = uri)
                }
                runCatching { resolver.delete(uri, null, null) }
            }
        }

        // Fallback to app-owned Downloads directory (always writable, zero permissions, auto-scanned by SafMediaScanner)
        val baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        val targetDir = File(baseDir, "MXStudio").apply { mkdirs() }
        val file = uniqueFile(targetDir, fileName)
        return DownloadTarget(
            displayName = file.name,
            outputStream = FileOutputStream(file),
            file = file
        )
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "mp4")
        var idx = 1
        while (candidate.exists() && idx < 200) {
            candidate = File(dir, "${stem}_$idx.$ext")
            idx++
        }
        return candidate
    }

    private fun finalizeTarget(target: DownloadTarget): String {
        val uri = target.mediaStoreUri
        if (uri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                appContext.contentResolver.update(uri, values, null, null)
            }
            return uri.toString()
        }
        return Uri.fromFile(target.file!!).toString()
    }

    private fun cleanupTarget(target: DownloadTarget) {
        runCatching { target.outputStream.close() }
        val uri = target.mediaStoreUri
        if (uri != null) {
            runCatching { appContext.contentResolver.delete(uri, null, null) }
        }
        target.file?.let { f ->
            runCatching { if (f.exists()) f.delete() }
        }
    }

    private fun resolveVideoExtension(url: String, disp: String, ct: String, fallbackName: String): String {
        val dispExt = Regex("\\.(mp4|mkv|webm|mov|m4v|avi|ts)(?:[\"';\\s]|$)", RegexOption.IGNORE_CASE)
            .find(disp)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        if (dispExt != null) return dispExt
        val urlExt = Regex("\\.(mp4|mkv|webm|mov|m4v|avi|ts)(?:[?#]|$)", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        if (urlExt != null) return urlExt
        val fbExt = Regex("\\.(mp4|mkv|webm|mov|m4v|avi|ts)$", RegexOption.IGNORE_CASE)
            .find(fallbackName)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        if (fbExt != null) return fbExt
        return when {
            "matroska" in ct || "mkv" in ct -> "mkv"
            "webm" in ct -> "webm"
            "quicktime" in ct -> "mov"
            "mp2t" in ct -> "ts"
            "x-msvideo" in ct -> "avi"
            else -> "mp4"
        }
    }

    private fun extractDispositionFileName(disp: String): String? {
        if (disp.isBlank()) return null
        val utf8 = Regex("""filename\*\s*=\s*UTF-8''([^;\r\n]+)""", RegexOption.IGNORE_CASE)
            .find(disp)?.groupValues?.getOrNull(1)
        if (!utf8.isNullOrBlank()) {
            return runCatching { java.net.URLDecoder.decode(utf8.trim(), "UTF-8") }.getOrNull()
        }
        return Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
            .find(disp)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun mimeForExtension(ext: String): String = when (ext.lowercase(Locale.US)) {
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "avi" -> "video/x-msvideo"
        "ts" -> "video/mp2t"
        else -> "video/mp4"
    }

    private fun updateTask(streamId: String, state: DownloadTaskState) {
        _downloads.update { it + (streamId to state) }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Video Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for offline movie and episode downloads"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun postProgressNotification(
        notifId: Int,
        title: String,
        subtitle: String,
        progress: Int,
        indeterminate: Boolean
    ) {
        if (!canPostNotifications()) return
        runCatching {
            val n = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mx_notif)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress.coerceIn(0, 100), indeterminate)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            NotificationManagerCompat.from(appContext).notify(notifId, n)
        }
    }

    private fun postResultNotification(notifId: Int, title: String, subtitle: String, isError: Boolean) {
        if (!canPostNotifications()) return
        runCatching {
            val n = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mx_notif)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setAutoCancel(true)
                .setOngoing(false)
                .setProgress(0, 0, false)
                .setPriority(if (isError) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW)
                .build()
            NotificationManagerCompat.from(appContext).notify(notifId, n)
        }
    }

    private fun dismissNotification(streamId: String) {
        val id = notifIds[streamId] ?: return
        runCatching { NotificationManagerCompat.from(appContext).cancel(id) }
    }
}
