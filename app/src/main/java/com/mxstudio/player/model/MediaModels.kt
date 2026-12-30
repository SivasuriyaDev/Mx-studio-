package com.mxstudio.player.model

import kotlinx.serialization.Serializable

enum class ActiveTab {
    FOLDERS, MUSIC, LIVE_TV, MOVIES, VAULT, SETTINGS
}

@Serializable
enum class MediaKind {
    VIDEO, AUDIO
}

@Serializable
enum class DecoderMode(val label: String) {
    HW_PLUS("HW+"),
    HW("HW"),
    SW("SW")
}

@Serializable
enum class AspectMode(val label: String) {
    FIT("FIT"),
    CROP("ZOOM FIT"),
    FILL("STRETCH"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3")
}

enum class LockMode {
    NONE, STANDARD, KIDS
}

@Serializable
enum class SortField(val label: String) {
    DATE("Recent"),
    TITLE("Name"),
    DURATION("Length"),
    SIZE("Size")
}

@Serializable
enum class RepeatMode {
    OFF, ALL, ONE
}

@Serializable
enum class AppLanguage(val code: String, val nativeLabel: String, val englishLabel: String) {
    EN("en", "English", "English"),
    TA("ta", "தமிழ்", "Tamil"),
    HI("hi", "हिन्दी", "Hindi"),
    ES("es", "Español", "Spanish"),
    JA("ja", "日本語", "Japanese")
}

@Serializable
enum class BufferProfile(val label: String) {
    SMOOTH("Smooth Cinema (Zero-Lag)"),
    FAST("Instant Start (Low Latency)")
}

@Serializable
enum class VideoColorProfile(val label: String) {
    STANDARD("Standard"),
    CINEMA("Cinema"),
    VIVID("Vivid"),
    NIGHT("Night"),
    NOIR("Noir")
}

@Serializable
enum class VideoEnhancePreset(val label: String, val tagline: String) {
    OFF("Original", "Untouched source frame"),
    OLD_MOVIE_HD("Old Movie HD", "EASU 1080p pixel synthesis · Deblock · Halo-free detail"),
    CINEMA_REMASTER("Cinema HD", "Natural filmic super-resolution & true skin tones"),
    VIVID_RESTORE("Vivid 4K Pop", "Crisp 1080p detail & vibrant landscape pop"),
    CUSTOM("Custom", "Manually tuned super-resolution parameters")
}

@Serializable
data class VideoPictureSettings(
    val profile: VideoColorProfile = VideoColorProfile.STANDARD,
    val brightness: Float = 1.0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val enhancePreset: VideoEnhancePreset = VideoEnhancePreset.OFF,
    val upscale1080p: Boolean = false,
    val sharpness: Float = 0.0f,
    val denoise: Float = 0.0f,
    val blackCrush: Float = 0.0f,
    val vibrance: Float = 0.0f,
    val splitCompare: Boolean = false
) {
    val isEnhanced: Boolean
        get() = enhancePreset != VideoEnhancePreset.OFF ||
            upscale1080p ||
            sharpness > 0.01f ||
            denoise > 0.01f ||
            blackCrush > 0.01f ||
            vibrance > 0.01f ||
            kotlin.math.abs(contrast - 1.0f) > 0.02f ||
            kotlin.math.abs(saturation - 1.0f) > 0.02f ||
            kotlin.math.abs(brightness - 1.0f) > 0.02f ||
            profile != VideoColorProfile.STANDARD

    val needsGlPipeline: Boolean
        get() = enhancePreset != VideoEnhancePreset.OFF ||
            upscale1080p ||
            sharpness > 0.01f ||
            denoise > 0.01f ||
            blackCrush > 0.01f ||
            vibrance > 0.01f ||
            kotlin.math.abs(contrast - 1.0f) > 0.02f ||
            kotlin.math.abs(saturation - 1.0f) > 0.02f

    companion object {
        fun fromPreset(
            preset: VideoEnhancePreset,
            currentProfile: VideoColorProfile = VideoColorProfile.STANDARD,
            splitCompare: Boolean = false
        ): VideoPictureSettings = when (preset) {
            VideoEnhancePreset.OFF -> VideoPictureSettings(
                profile = currentProfile,
                splitCompare = false
            )
            VideoEnhancePreset.OLD_MOVIE_HD -> VideoPictureSettings(
                profile = currentProfile,
                brightness = 1.01f,
                contrast = 1.08f,
                saturation = 1.05f,
                enhancePreset = VideoEnhancePreset.OLD_MOVIE_HD,
                upscale1080p = true,
                sharpness = 0.56f,
                denoise = 0.55f,
                blackCrush = 0.22f,
                vibrance = 0.28f,
                splitCompare = splitCompare
            )
            VideoEnhancePreset.CINEMA_REMASTER -> VideoPictureSettings(
                profile = currentProfile,
                brightness = 1.0f,
                contrast = 1.06f,
                saturation = 1.03f,
                enhancePreset = VideoEnhancePreset.CINEMA_REMASTER,
                upscale1080p = true,
                sharpness = 0.42f,
                denoise = 0.35f,
                blackCrush = 0.16f,
                vibrance = 0.18f,
                splitCompare = splitCompare
            )
            VideoEnhancePreset.VIVID_RESTORE -> VideoPictureSettings(
                profile = currentProfile,
                brightness = 1.02f,
                contrast = 1.13f,
                saturation = 1.14f,
                enhancePreset = VideoEnhancePreset.VIVID_RESTORE,
                upscale1080p = true,
                sharpness = 0.72f,
                denoise = 0.50f,
                blackCrush = 0.30f,
                vibrance = 0.42f,
                splitCompare = splitCompare
            )
            VideoEnhancePreset.CUSTOM -> VideoPictureSettings(
                profile = currentProfile,
                brightness = 1.01f,
                contrast = 1.08f,
                saturation = 1.05f,
                enhancePreset = VideoEnhancePreset.CUSTOM,
                upscale1080p = true,
                sharpness = 0.52f,
                denoise = 0.45f,
                blackCrush = 0.20f,
                vibrance = 0.25f,
                splitCompare = splitCompare
            )
        }
    }
}

@Serializable
data class SubtitleCue(
    val id: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

@Serializable
data class SubtitleTrack(
    val lang: String,
    val label: String,
    val cues: List<SubtitleCue>
)

@Serializable
data class MediaBookmark(
    val id: String,
    val timeSec: Double,
    val label: String,
    val createdAt: String
)

@Serializable
data class MediaPlaylist(
    val id: String,
    val name: String,
    val itemIds: List<String> = emptyList(),
    val createdAt: String = ""
)

@Serializable
data class PlayerSettings(
    val language: AppLanguage = AppLanguage.EN,
    val defaultDecoder: DecoderMode = DecoderMode.HW_PLUS,
    val bufferProfile: BufferProfile = BufferProfile.SMOOTH,
    val seekStepSec: Int = 10,
    val autoScanStorage: Boolean = true,
    val resumePlayback: Boolean = true,
    val subtitlesEnabled: Boolean = true,
    val preferredAudioLanguage: String = "Tamil",
    val lastBrightness: Float = -1f,
    val autoEnhanceLowRes: Boolean = true,
    val videoPictureSettings: VideoPictureSettings = VideoPictureSettings()
)

@Serializable
data class MediaItem(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val filename: String,
    val folder: String,
    val kind: MediaKind,
    val durationSec: Int = 0,
    val resumeSec: Double = 0.0,
    val forceResumeSec: Double? = null,
    val lastPlayedAt: Long? = null,
    val sizeBytes: Long = 0L,
    val resolution: String = "",
    val codec: String = "",
    val dateAdded: String = "",
    val thumbnailUrl: String? = null,
    val drawableResName: String? = null,
    val sourceUrl: String? = null,
    val isLocalImport: Boolean = false,
    val isNew: Boolean = false,
    val isPrivate: Boolean = false,
    val isFavorite: Boolean = false,
    val isLiveStream: Boolean = false,
    val streamReferer: String? = null,
    val streamUserAgent: String? = null,
    val streamCookie: String? = null,
    val streamOrigin: String? = null,
    val clearKeyKid: String? = null,
    val clearKeyKey: String? = null,
    val bookmarks: List<MediaBookmark> = emptyList(),
    val audioTracks: List<String> = emptyList(),
    val defaultSubtitles: List<SubtitleCue> = emptyList(),
    val subtitleTracks: List<SubtitleTrack> = emptyList()
)

data class FolderGroup(
    val name: String,
    val itemCount: Int,
    val videoCount: Int,
    val audioCount: Int,
    val totalSizeBytes: Long,
    val totalDurationSec: Int,
    val previewThumbnailUrl: String? = null,
    val previewDrawableResName: String? = null,
    val items: List<MediaItem>
)

@Serializable
data class PlayerLaunchRequest(
    val item: MediaItem,
    val activeAudioTrackIndex: Int = 0,
    val movieMeta: MovieCatalogItem? = null,
    val candidateStreams: List<MovieStreamOption> = emptyList(),
    val activeCandidateIndex: Int = 0
)
