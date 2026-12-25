package com.mxstudio.player.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.model.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object SafMediaScanner {

    private val VIDEO_EXTS = setOf(
        "mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "m4v", "ts", "m2ts",
        "mts", "vob", "mpg", "mpeg", "3gp", "3g2", "divx", "rmvb", "asf", "ogv", "f4v"
    )

    private val AUDIO_EXTS = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma", "alac", "aiff",
        "aif", "ac3", "eac3", "dts", "dtshd", "truehd", "mlp", "ape", "wv", "mka",
        "dsf", "dff", "amr", "awb", "caf", "mp2"
    )

    private val SUBTITLE_EXTS = setOf("srt", "vtt", "ass", "ssa", "sub")

    private val SKIP_DIRS = setOf("android", "thumbnails", ".thumbnails", "cache", "lost.dir")

    suspend fun scanAllAccessibleMedia(
        context: Context,
        extraTreeUri: Uri? = null
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val byId = LinkedHashMap<String, MediaItem>()

        // 1. Scan all persisted SAF folders (supports multiple connected folders automatically)
        val persistedUris = buildSet {
            extraTreeUri?.let { add(it) }
            runCatching {
                context.contentResolver.persistedUriPermissions
                    .filter { it.isReadPermission }
                    .forEach { add(it.uri) }
            }
        }
        for (treeUri in persistedUris) {
            if (treeUri.toString().contains("/tree/")) {
                runCatching { scanFolderTree(context, treeUri) }.getOrNull().orEmpty().forEach { item ->
                    byId.putIfAbsent(item.id, item)
                }
            }
        }

        // 2. Auto-detect any app-accessible MediaStore videos & audio (zero prohibited permissions)
        runCatching { scanAccessibleMediaStore(context) }.getOrNull().orEmpty().forEach { item ->
            byId.putIfAbsent(item.id, item)
        }

        // 3. Auto-detect media saved inside app-owned Movies / Music / Downloads directories
        runCatching { scanAppOwnedDirectories(context) }.getOrNull().orEmpty().forEach { item ->
            byId.putIfAbsent(item.id, item)
        }

        byId.values.toList()
    }

    fun hasMediaPermission(context: Context): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_MEDIA_VIDEO
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.READ_MEDIA_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    private fun extractFolderFromRelativePath(relativePath: String?, fallback: String): String {
        val clean = relativePath?.trim()?.trim('/')?.takeIf { it.isNotBlank() } ?: return fallback
        return clean.substringAfterLast('/').takeIf { it.isNotBlank() } ?: fallback
    }

    private fun scanAccessibleMediaStore(context: Context): List<MediaItem> {
        val out = mutableListOf<MediaItem>()
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun queryCollection(collection: Uri, kind: MediaKind, maxItems: Int) {
            val cols = mutableListOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.TITLE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.DURATION
            )
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                cols.add(MediaStore.MediaColumns.RELATIVE_PATH)
                cols.add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            }
            if (kind == MediaKind.VIDEO) {
                cols.add(MediaStore.Video.Media.WIDTH)
                cols.add(MediaStore.Video.Media.HEIGHT)
            } else {
                cols.add(MediaStore.Audio.Media.ARTIST)
                cols.add(MediaStore.Audio.Media.ALBUM)
            }
            runCatching {
                context.contentResolver.query(
                    collection,
                    cols.toTypedArray(),
                    null,
                    null,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                    val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    val titleCol = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                    val relCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else -1
                    val bucketCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                    } else -1
                    val widthCol = if (kind == MediaKind.VIDEO) cursor.getColumnIndex(MediaStore.Video.Media.WIDTH) else -1
                    val heightCol = if (kind == MediaKind.VIDEO) cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT) else -1
                    val artistCol = if (kind == MediaKind.AUDIO) cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST) else -1
                    val albumCol = if (kind == MediaKind.AUDIO) cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM) else -1

                    var count = 0
                    while (cursor.moveToNext() && count < maxItems) {
                        val rowId = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val contentUri = android.content.ContentUris.withAppendedId(collection, rowId)
                        val filename = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                            ?.takeIf { it.isNotBlank() } ?: "media_$rowId"
                        if (filename.startsWith(".")) continue
                        val rawTitle = (if (titleCol >= 0) cursor.getString(titleCol) else null)
                            ?.takeIf { it.isNotBlank() } ?: filename.substringBeforeLast('.')
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val modSec = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        val durMs = if (durCol >= 0) cursor.getLong(durCol) else 0L
                        val defaultFolder = if (kind == MediaKind.AUDIO) "Device Music" else "Device Videos"
                        val bucketName = (if (bucketCol >= 0) cursor.getString(bucketCol) else null)
                            ?.takeIf { it.isNotBlank() }
                        val relPath = if (relCol >= 0) cursor.getString(relCol) else null
                        val folderName = bucketName ?: extractFolderFromRelativePath(relPath, defaultFolder)

                        val extUp = filename.substringAfterLast('.', if (kind == MediaKind.AUDIO) "AUDIO" else "VIDEO")
                            .uppercase(Locale.US)
                        val w = if (widthCol >= 0) cursor.getInt(widthCol) else 0
                        val h = if (heightCol >= 0) cursor.getInt(heightCol) else 0
                        val artist = (if (artistCol >= 0) cursor.getString(artistCol) else null)
                            ?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }
                        val album = (if (albumCol >= 0) cursor.getString(albumCol) else null)
                            ?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", true) }

                        val resolutionLabel = when {
                            kind == MediaKind.VIDEO && w > 0 && h > 0 -> "${w}x${h}"
                            kind == MediaKind.AUDIO -> "$extUp Audio"
                            else -> "Local $extUp"
                        }

                        out.add(
                            MediaItem(
                                id = "ms_${kind.name.lowercase(Locale.US)}_$rowId",
                                title = rawTitle,
                                artist = artist,
                                album = album,
                                filename = filename,
                                folder = folderName,
                                kind = kind,
                                durationSec = (durMs / 1000.0).roundToInt().coerceAtLeast(0),
                                sizeBytes = size,
                                resolution = resolutionLabel,
                                codec = extUp,
                                dateAdded = df.format(Date(if (modSec > 0L) modSec * 1000L else System.currentTimeMillis())),
                                sourceUrl = contentUri.toString(),
                                isLocalImport = true,
                                audioTracks = listOf(if (kind == MediaKind.AUDIO) "Stereo ($extUp)" else "Default ($extUp)")
                            )
                        )
                        count++
                    }
                }
            }
        }

        queryCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaKind.VIDEO, maxItems = 1500)
        queryCollection(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaKind.AUDIO, maxItems = 2000)
        return out
    }

    private fun scanAppOwnedDirectories(context: Context): List<MediaItem> {
        val dirs = listOfNotNull(
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            context.getExternalFilesDir(Environment.DIRECTORY_PODCASTS),
            File(context.filesDir, "downloads")
        )
        val out = mutableListOf<MediaItem>()
        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun walk(dir: File, depth: Int) {
            if (depth > 5 || out.size >= 300 || !dir.isDirectory) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) {
                    walk(f, depth + 1)
                } else if (f.isFile) {
                    val ext = f.extension.lowercase(Locale.US)
                    val kind = when {
                        ext in AUDIO_EXTS -> MediaKind.AUDIO
                        ext in VIDEO_EXTS -> MediaKind.VIDEO
                        else -> continue
                    }
                    val uri = Uri.fromFile(f)
                    out.add(
                        buildMediaItem(
                            context = context,
                            uri = uri,
                            filename = f.name,
                            folder = f.parentFile?.name ?: "Downloads",
                            kind = kind,
                            sizeBytes = f.length(),
                            dateAdded = df.format(Date(f.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis())),
                            sidecarSubtitles = emptyList()
                        )
                    )
                }
            }
        }

        dirs.forEach { walk(it, 0) }
        return out
    }

    suspend fun scanFolderTree(context: Context, treeUri: Uri): List<MediaItem> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val found = mutableListOf<MediaItem>()
        val rootName = root.name?.takeIf { it.isNotBlank() } ?: "Device Storage"
        scanDirectoryRecursive(context, root, rootName, 0, found)
        found
    }

    private fun scanDirectoryRecursive(
        context: Context,
        dir: DocumentFile,
        folderLabel: String,
        depth: Int,
        out: MutableList<MediaItem>
    ) {
        if (depth > 8 || out.size >= 1500) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        val subtitleFiles = mutableListOf<Pair<String, Uri>>()
        val mediaDocs = mutableListOf<DocumentFile>()

        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (name.lowercase(Locale.US) in SKIP_DIRS) continue
                scanDirectoryRecursive(context, child, name, depth + 1, out)
            } else if (child.isFile) {
                val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                if (ext in SUBTITLE_EXTS) {
                    subtitleFiles.add(name to child.uri)
                } else if (ext in VIDEO_EXTS || ext in AUDIO_EXTS) {
                    mediaDocs.add(child)
                }
            }
        }

        for (doc in mediaDocs) {
            val item = extractMediaItemFromDocument(context, doc, folderLabel, subtitleFiles)
            if (item != null) out.add(item)
        }
    }

    suspend fun importPickedUris(context: Context, uris: List<Uri>): List<MediaItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<MediaItem>()
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (uri in uris) {
            val doc = DocumentFile.fromSingleUri(context, uri)
            val filename = doc?.name ?: queryDisplayName(context, uri) ?: "media_${uri.hashCode()}"
            val size = doc?.length() ?: querySize(context, uri)
            val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
            val isAudio = ext in AUDIO_EXTS || mime.startsWith("audio/")
            val kind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO

            val item = buildMediaItem(
                context = context,
                uri = uri,
                filename = filename,
                folder = if (isAudio) "Imported Audio" else "Imported Videos",
                kind = kind,
                sizeBytes = size,
                dateAdded = dateFmt.format(Date()),
                sidecarSubtitles = emptyList()
            )
            results.add(item)
        }
        results
    }

    private fun extractMediaItemFromDocument(
        context: Context,
        doc: DocumentFile,
        folderLabel: String,
        folderSubtitles: List<Pair<String, Uri>>
    ): MediaItem? {
        val filename = doc.name ?: return null
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)
        val kind = when {
            ext in AUDIO_EXTS -> MediaKind.AUDIO
            ext in VIDEO_EXTS -> MediaKind.VIDEO
            else -> return null
        }

        val matchedSubs = if (kind == MediaKind.VIDEO) {
            loadMatchingSubtitles(context, filename, folderSubtitles)
        } else {
            emptyList()
        }

        val df = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val lastMod = doc.lastModified().takeIf { it > 0 } ?: System.currentTimeMillis()
        return buildMediaItem(
            context = context,
            uri = doc.uri,
            filename = filename,
            folder = folderLabel,
            kind = kind,
            sizeBytes = doc.length(),
            dateAdded = df.format(Date(lastMod)),
            sidecarSubtitles = matchedSubs
        )
    }

    private fun buildMediaItem(
        context: Context,
        uri: Uri,
        filename: String,
        folder: String,
        kind: MediaKind,
        sizeBytes: Long,
        dateAdded: String,
        sidecarSubtitles: List<SubtitleTrack>
    ): MediaItem {
        val extUp = filename.substringAfterLast('.', "").uppercase(Locale.US).ifBlank {
            if (kind == MediaKind.AUDIO) "AUDIO" else "VIDEO"
        }
        var title = filename.substringBeforeLast('.').ifBlank { filename }
        var artist: String? = null
        var album: String? = null
        var durationSec = 0
        var resolution = if (kind == MediaKind.AUDIO) "$extUp Audio" else "Local $extUp"

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val rawTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
            if (!rawTitle.isNullOrBlank()) title = rawTitle
            val rawArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
            if (!rawArtist.isNullOrBlank() && !rawArtist.equals("<unknown>", true)) artist = rawArtist
            val rawAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
            if (!rawAlbum.isNullOrBlank()) album = rawAlbum
            val durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (durMs > 0) durationSec = (durMs / 1000.0).roundToInt()

            if (kind == MediaKind.VIDEO) {
                val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (w > 0 && h > 0) resolution = "${w}x${h}"
            } else {
                val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                if (bitrate > 0) {
                    resolution = "${bitrate / 1000} kbps $extUp"
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { mmr.release() }
        }

        val uriStr = uri.toString()
        val id = "saf_${Integer.toHexString(uriStr.hashCode())}"
        return MediaItem(
            id = id,
            title = title,
            artist = artist,
            album = album,
            filename = filename,
            folder = folder,
            kind = kind,
            durationSec = durationSec,
            sizeBytes = sizeBytes,
            resolution = resolution,
            codec = extUp,
            dateAdded = dateAdded,
            sourceUrl = uriStr,
            isLocalImport = true,
            audioTracks = listOf(if (kind == MediaKind.AUDIO) "Stereo ($extUp)" else "Default ($extUp)"),
            subtitleTracks = sidecarSubtitles
        )
    }

    private fun loadMatchingSubtitles(
        context: Context,
        videoFilename: String,
        candidates: List<Pair<String, Uri>>
    ): List<SubtitleTrack> {
        val base = videoFilename.substringBeforeLast('.').trim().lowercase(Locale.US)
        if (base.isEmpty()) return emptyList()
        val tracks = mutableListOf<SubtitleTrack>()
        for ((subName, subUri) in candidates) {
            val subNoExt = subName.substringBeforeLast('.').trim()
            val subLower = subNoExt.lowercase(Locale.US)
            if (subLower == base ||
                subLower.startsWith("$base.") ||
                subLower.startsWith("${base}_") ||
                subLower.startsWith("$base-") ||
                subLower.startsWith("$base ")
            ) {
                val suffix = subNoExt.drop(base.length).trimStart('.', '_', '-', ' ')
                val extUp = subName.substringAfterLast('.', "SUB").uppercase(Locale.US)
                val label = if (suffix.isNotEmpty()) "$suffix ($extUp)" else "Bundled ($extUp)"
                val lang = if (suffix.isNotEmpty()) suffix.take(8).lowercase(Locale.US) else "sub"
                val content = readTextFromUri(context, subUri)
                if (!content.isNullOrBlank()) {
                    val cues = SubtitleParser.parseSubtitles(content)
                    if (cues.isNotEmpty()) {
                        tracks.add(SubtitleTrack(lang = lang, label = label, cues = cues))
                    }
                }
            }
        }
        return tracks
    }

    private const val MAX_SUBTITLE_BYTES = 4 * 1024 * 1024

    fun readTextFromUri(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_SUBTITLE_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun querySize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
}
