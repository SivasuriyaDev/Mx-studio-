package com.mxstudio.player.network

import android.content.Context
import com.mxstudio.player.model.DatabaseStats
import com.mxstudio.player.model.MirrorStatusItem
import com.mxstudio.player.model.MovieCatalogItem
import com.mxstudio.player.model.MovieCategorySection
import com.mxstudio.player.model.MovieStreamOption
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.model.ScraperConfigPayload
import com.mxstudio.player.model.SeriesEpisodeOption
import com.mxstudio.player.model.SeriesEpisodesResult
import com.mxstudio.player.model.SeriesSeasonInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

data class MoviesHomeResult(
    val sections: List<MovieCategorySection>,
    val heroBanners: List<MovieCatalogItem>,
    val stats: DatabaseStats,
    val activeSourceSummary: String
)

data class DatabaseQueryResult(
    val items: List<MovieCatalogItem>,
    val total: Int,
    val page: Int,
    val totalPages: Int,
    val hasMore: Boolean,
    val stats: DatabaseStats
)

object MoviesRepository {

    private const val DYNAMIC_UPDATES_CACHE = "movies_dynamic_updates_v2.json"
    private const val HOME_CACHE = "movies_home_v2.json"
    private const val MIRRORS_CACHE = "active_mirrors.json"
    private const val SCRAPER_CONFIG_CACHE = "scraper_config.json"

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val BROKEN_IMG_RE = Pattern.compile("\\[redacted\\]|placeholder|no[-_]?poster|default[-_]?poster", Pattern.CASE_INSENSITIVE)
    private val YEAR_RE = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b")
    private val QUALITY_RE = Pattern.compile(
        "(?<![0-9])(2160p|1080p|720p|480p|360p)(?![0-9])|(?<![a-z0-9])(4k|uhd|full[\\s._-]*hd|fhd|1920x1080|1280x720)(?![a-z0-9])",
        Pattern.CASE_INSENSITIVE
    )
    private val YT_VIDEO_ID_RE = Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"")
    private val YT_RENDERER_RE = Pattern.compile(
        "\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\".*?\"title\":\\{\"runs\":\\[\\{\"text\":\"([^\"]{2,140})\"",
        Pattern.DOTALL
    )
    private val SIZE_RE = Pattern.compile("([\\d.]+\\s*(?:GB|MB|GiB|MiB))", Pattern.CASE_INSENSITIVE)
    private val SXXEXX_RE = Pattern.compile(
        "(?<![A-Za-z0-9])S(\\d{1,2})\\s*[-._ :/|]*E(?:P|PI|PISODE)?\\s*[-._ :(]*(\\d{1,3})\\)?(?:\\s*(?:-|to|&|–)\\s*(?:E(?:P|PI|PISODE)?\\s*)?\\(?(\\d{1,3})\\)?)?",
        Pattern.CASE_INSENSITIVE
    )
    private val SEASON_EP_WORDS_RE = Pattern.compile(
        "(?<![A-Za-z0-9])Season\\s*[-._ ]*(\\d{1,2})\\s*[-._ :/|]*(?:Episodes?|Eps?|Epi|E)\\s*[-._ :(]*(\\d{1,3})\\)?(?:\\s*(?:-|to|&|–)\\s*(?:Episodes?|Eps?|Epi|E)?\\s*\\(?(\\d{1,3})\\)?)?",
        Pattern.CASE_INSENSITIVE
    )
    private val X_FORMAT_RE = Pattern.compile(
        "(?<![A-Za-z0-9])(\\d{1,2})x(\\d{1,3})(?:\\s*(?:-|to|–)\\s*(?:\\d{1,2}x)?(\\d{1,3}))?(?![A-Za-z0-9])",
        Pattern.CASE_INSENSITIVE
    )
    private val EP_ONLY_RE = Pattern.compile(
        "(?<![A-Za-z0-9])(?:Episodes?|Eps?|Epi|Ep)\\s*[-._ :(]*(\\d{1,3})\\)?(?:\\s*(?:-|to|&|–)\\s*(?:Episodes?|Eps?|Epi|Ep|E)?\\s*\\(?(\\d{1,3})\\)?)?|(?<![A-Za-z0-9])E(\\d{2,3})(?:\\s*(?:-|to|–)\\s*E?(\\d{2,3}))?(?![A-Za-z0-9])",
        Pattern.CASE_INSENSITIVE
    )
    private val SEASON_ONLY_RE = Pattern.compile(
        "(?<![A-Za-z0-9])Season\\s*[-._ ]*(\\d{1,2})(?![A-Za-z0-9])|(?<![A-Za-z0-9])S(\\d{1,2})(?!\\d|\\s*[-._ ]*E)",
        Pattern.CASE_INSENSITIVE
    )
    private val TOTAL_EPISODES_HINT_RE = Pattern.compile(
        "(?<![A-Za-z0-9])(?:total\\s*|all\\s*|contains\\s*)?(\\d{1,3})\\s*(?:episodes?|eps)\\b",
        Pattern.CASE_INSENSITIVE
    )
    private val SERIES_MARKER_RE = Pattern.compile(
        "(?<![A-Za-z0-9])(?:s\\d{1,3}(?:\\s*e(?:p)?\\s*\\d+)?|season[\\s._-]*0?\\d{1,2}|ep(?:i|isode)?[\\s._-]*\\(?\\d+|all\\s*episodes?|complete\\s*series|web[\\s._-]*series|mini[\\s._-]*series)(?![A-Za-z0-9])",
        Pattern.CASE_INSENSITIVE
    )

    private val MAGNET_HASH_RE = Pattern.compile("urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})", Pattern.CASE_INSENSITIVE)

    private const val MIRROR_SEED_VERSION = 3

    private val TAMILMV_TLDS = listOf(
        "nl", "de", "tf", "re", "wf", "kiwi", "tube", "hair", "pm", "fi", "io",
        "yt", "fans", "pizza", "vet", "cz", "wtf", "org", "ink", "cfd",
        "lol", "bz", "gs", "tax", "lat", "pics", "win", "cloud", "vip", "party", "rsvp"
    )
    private val TAMILBLASTERS_TLDS = listOf(
        "store", "shop", "pro", "gripe", "fun", "dad", "makeup", "skin", "boats", "autos",
        "love", "art", "bond", "cam", "lol", "cfd", "lat", "vip", "party", "rsvp",
        "wiki", "icu", "xyz", "one", "life", "live", "buzz", "casa", "sbs", "quest",
        "cyou", "de", "uk", "io", "ws", "re", "wf", "tf"
    )
    private val NETMIRROR_CANDIDATES = listOf(
        "https://net20.cc", "https://net22.cc", "https://net50.cc", "https://net51.cc",
        "https://netfree2.cc", "https://netfree.cc", "https://netmirror.app",
        "https://netmirror.gg", "https://netmirror.film", "https://netmirror.movie",
        "https://netmirror.live", "https://netmirror.tv", "https://netmirror.cc",
        "https://netmirror.me", "https://netmirror.one", "https://netmirror.org"
    )
    private val MOVIESDA_CANDIDATES = listOf(
        "https://moviesda38.com", "https://moviesda39.com", "https://moviesda40.com",
        "https://moviesda41.com", "https://moviesda37.com", "https://moviesda15.com",
        "https://moviesda14.com", "https://moviesda13.com", "https://moviesda12.com",
        "https://moviesda11.com", "https://moviesda10.com", "https://moviesda.mobi",
        "https://moviesdaweb.com", "https://moviesda.in"
    )
    private val ISAIDUB_CANDIDATES = listOf(
        "https://isaidubmovies.com", "https://isaidub9.net", "https://isaidub.net",
        "https://isaidub.com", "https://isaidub7.com", "https://isaidub8.com", "https://isaidub10.com"
    )
    private val KUTTYMOVIES_CANDIDATES = listOf(
        "https://www.kuttymovies.love", "https://www.kuttymovies.com", "https://kuttymovies.cam",
        "https://www.kuttymovies.net", "https://kuttymovies.mobi", "https://kuttymovies.in",
        "https://kuttymovies.org"
    )

    private val DEFAULT_MIRRORS = linkedMapOf(
        "tamilmv" to "https://www.1tamilmv.nl",
        "tamilblasters" to "https://www.tamilblasters.store",
        "netmirror" to "https://net20.cc",
        "moviesda" to "https://moviesda38.com",
        "isaidub" to "https://isaidubmovies.com",
        "kuttymovies" to "https://www.kuttymovies.love"
    )

    private val MIRROR_LABELS = mapOf(
        "tamilmv" to ("1TamilMV" to "Primary Tamil / Multi-Audio Forum"),
        "tamilblasters" to ("1TamilBlasters" to "Tamil & Dubbed Forum Mirror"),
        "netmirror" to ("NetMirror" to "OTT Direct Mirror"),
        "moviesda" to ("Moviesda" to "Tamil Movies & Web Series Index"),
        "isaidub" to ("isaiDub" to "Dubbed Movies & Dubbed Series Index"),
        "kuttymovies" to ("KuttyMovies" to "Fallback 1080p & Yearly Collections")
    )

    /**
     * Scanned & verified section route maps for each primary site:
     * - 1TamilMV (https://www.1tamilmv.de)
     * - Moviesda (https://moviesda38.com) -> Primary for Tamil Web Series & Tamil Movies
     * - isaiDub (https://isaidubmovies.com) -> Primary for Tamil Dubbed Web Series & Dubbed Movies
     * - KuttyMovies (https://www.kuttymovies.love) -> Fallback 1080p & Yearly Collections (1964–2026)
     */
    private object SiteRouteMap {
        // 1TamilMV (IPS4 forums on www.1tamilmv.de)
        const val TAMILMV_TAMIL_ROOT = "/index.php?/forums/forum/9-tamil-language/"
        const val TAMILMV_TAMIL_PREDVD = "/index.php?/forums/forum/10-predvd-dvdscr-cam-tc/"
        const val TAMILMV_TAMIL_WEB_HD = "/index.php?/forums/forum/11-web-hd-itunes-hd-bluray/"
        const val TAMILMV_TAMIL_HD_RIPS = "/index.php?/forums/forum/12-hd-rips-dvd-rips-br-rips/"
        const val TAMILMV_TAMIL_HDTV = "/index.php?/forums/forum/14-hdtv-sdtv-hdtv-rips/"
        const val TAMILMV_HOLLYWOOD_MULTI = "/index.php?/forums/forum/17-hollywood-movies-in-multi-audios/"
        const val TAMILMV_WEB_SERIES = "/index.php?/forums/forum/19-web-series-tv-shows/"
        const val TAMILMV_WATCH_ONLINE = "/index.php?/forums/forum/102-watch-tamil-movies-online/"
        const val TAMILMV_TELUGU_DUBBED = "/index.php?/forums/forum/31-telugu-dubbed-movies/"
        const val TAMILMV_TELUGU_WEB_SERIES = "/index.php?/forums/forum/33-web-series-tv-shows/"
        const val TAMILMV_MALAYALAM_DUBBED = "/index.php?/forums/forum/42-malayalam-dubbed-subtitled-movies/"
        const val TAMILMV_HINDI_DUBBED = "/index.php?/forums/forum/64-hindi-dubbed-movies/"
        const val TAMILMV_HINDI_WEB_SERIES = "/index.php?/forums/forum/66-web-series-tv-shows/"

        // Moviesda (moviesda38.com)
        const val MOVIESDA_TAMIL_WEB_SERIES = "/tamil-web-series-download/"
        const val MOVIESDA_LATEST_UPDATES = "/tamil-latest-updates/"
        const val MOVIESDA_DAILY_MOVIES = "/tamilrockers-movies/"
        const val MOVIESDA_2026_ALT = "/moviesda-tamil-movies-2026/"
        const val MOVIESDA_COLLECTIONS = "/tamil-movies-collection/"
        const val MOVIESDA_SINGLE_PARTS = "/moviesda-tamil-collections/"
        const val MOVIESDA_HD_MOBILE = "/tamil-hd-movies/"
        const val MOVIESDA_DUBBED = "/tamil-dubbed-movies/"
        const val MOVIESDA_ATOZ_HUB = "/tamil-atoz-movies/"
        fun moviesdaYearPath(year: String): String = "/tamil-$year-movies/"
        fun moviesdaLetterPath(letter: Char): String = "/tamil-movies/${letter.lowercaseChar()}/"

        // isaiDub (isaidubmovies.com)
        const val ISAIDUB_DUBBED_SERIES = "/tamil-dubbed-web-series/"
        const val ISAIDUB_RECENT_UPDATES = "/recent-updates/"
        const val ISAIDUB_YEARLY_HUB = "/tamil-yearly-dubbed-movies/"
        const val ISAIDUB_ATOZ_HUB = "/tamil-atoz-dubbed-movies/"
        const val ISAIDUB_COLLECTIONS = "/movie/tamil-dubbed-movies-collections/"
        const val ISAIDUB_GENRES = "/tamil-genres-dubbed-movies/"
        const val ISAIDUB_HD_DUBBED = "/movie/tamil-dubbed-movies-download/"
        const val ISAIDUB_ALL_DUBBED = "/tamil-dubbed-hollywood-movies/"
        const val ISAIDUB_ENGLISH = "/movie/hollywood-movies-in-english/"
        fun isaidubYearPath(year: String): String = "/tamil-$year-dubbed-movies/"
        fun isaidubLetterPath(letter: Char): String = "/tamil-atoz-dubbed-movies/${letter.lowercaseChar()}" // no trailing slash

        // KuttyMovies (www.kuttymovies.love)
        const val KUTTY_YEARLY_TAMIL = "/tamil-yearly-collections-movies.html"
        const val KUTTY_YEARLY_DUBBED = "/tamil-dubbed-yearly-collections.html"
        const val KUTTY_YEARLY_ENGLISH = "/english-yearly-collections-movies.html"
        const val KUTTY_NEW_TAMIL = "/tamil_new_movies"
        const val KUTTY_NEW_DUBBED = "/tamil_dubbed_new_movies"
        const val KUTTY_NEW_ENGLISH = "/english_new_movies"
        const val KUTTY_TAMIL_ATOZ = "/tamil-AtoZ-movies"
        const val KUTTY_DUBBED_ATOZ = "/tamil-dubbed-AtoZ-movies"
        fun kuttyLetterPath(letter: Char, isDubbed: Boolean): String =
            if (isDubbed) "/tamil-dubbed-movies-starting-with/${letter.uppercaseChar()}"
            else "/tamil-movies-starting-with/${letter.uppercaseChar()}"

        fun kuttyTamilYearPaths(year: String): List<String> = when (year) {
            "2026" -> listOf("/kuttymovies/tamil_2026_movies.html")
            "2025" -> listOf("/kuttymovies/tamil_2025_movies.html", "/2025-tamil-movies.html")
            "2024" -> listOf("/kuttymovies/download_tamil_2024_movies.html", "/2024-tamil-movies.html")
            "2023" -> listOf("/kuttymovies/tamil_2023-movies.html", "/2023-tamil-movies.html")
            "2022" -> listOf("/kuttymovies/tamil_2022_movies_download.html", "/2022-tamil-movies.html")
            "2021" -> listOf("/2021-tamil-movies.html")
            "2020" -> listOf("/kuttymovies/tamil_2020_movies-download.html", "/2020-tamil-movies.html")
            "2019" -> listOf("/kuttymovies/tamil_movies_2019-download.html", "/2019-tamil-movies.html")
            else -> if (year.toIntOrNull() in 1964..2026) listOf("/$year-tamil-movies.html") else emptyList()
        }

        fun kuttyDubbedYearPaths(year: String): List<String> = when (year) {
            "2026" -> listOf(KUTTY_NEW_DUBBED)
            "2025" -> listOf("/kuttymovies/tamil_2025_dubbed_movies.html", "/2025-tamil-dubbed-movies.html")
            "2024" -> listOf("/kuttymovies_2024_dubbed_movies_download.html", "/2024-tamil-dubbed-movies.html")
            "2023" -> listOf("/kuttymovies/51611.html", "/2023-tamil-dubbed-movies.html")
            "2022" -> listOf("/kuttymovies/tamil-2022_dubbed_movies.html", "/2022-tamil-dubbed-movies.html")
            "2021" -> listOf("/kuttymovies/tamil_2021-dubbed_movies.html", "/2021-tamil-dubbed-movies.html")
            "2020" -> listOf("/kuttymovies/tamil_2020_dubbed_movies.html", "/2020-tamil-dubbed-movies.html")
            "2019" -> listOf("/kuttymovies/tamil_2019_dubbed_movies_download.html", "/2019-tamil-dubbed-movies.html")
            else -> if (year.toIntOrNull() in 1964..2026) listOf("/$year-tamil-dubbed-movies.html") else emptyList()
        }
    }

    private val IGNORED_TOPIC_HOSTS = listOf(
        "1tamilmv.", "tamilmv.", "1tamilblasters.", "tamilblasters.",
        "imdb.com", "youtube.com", "youtu.be", "facebook.com", "twitter.com", "x.com",
        "instagram.com", "whatsapp.com", "wa.me", "reddit.com", "pinterest.", "discord.",
        "imgur.com", "imgbb.com", "ibb.co", "postimg.cc", "postimages.org", "pixelbb.",
        "pixhost.", "imgbox.", "fastpic.", "radikal.", "imagebam.", "imx.to",
        "turboimagehost.", "picstate.", "acidimg.", "flickr.com", "tinypic.", "giphy.com",
        "gravatar.com", "wp.com", "prnt.sc", "gyazo.com", "t.me", "telegram.",
        "wikipedia.org", "themoviedb.org", "letterboxd.com", "rottentomatoes.com",
        "justwatch.com", "bookmyshow.com", "subscene.", "opensubtitles."
    )

    private val UNSTREAMABLE_OR_DEAD_HOSTS = listOf(
        "zippyshare.", "openload.", "oload.", "verystream.", "streamango.", "rapidvideo.",
        "fembed.", "femax20.", "vanfem.", "embedsito.", "uptobox.", "uptostream.",
        "anonfiles.", "bayfiles.", "letsupload.", "nitroflare.", "rapidgator.", "katfile.",
        "turbobit.", "ddownload.", "alfafile.", "tezfiles.", "keep2share.", "k2s.cc",
        "1fichier.", "filefactory.", "uploaded.net", "ul.to", "depositfiles.", "sendspace.",
        "mega.nz", "mega.co.nz", "terabox", "1024terabox", "teraboxapp", "diskwala.",
        "mdisk.", "pdisk.", "racaty.", "clicknupload.", "drop.download"
    )

    private val KNOWN_DIRECT_HOSTS = listOf(
        "drive.google.com", "drive.usercontent.google.com", "docs.google.com",
        "pixeldrain.com", "pixeldrain.dev", "pixeldrain.net", "gofile.io",
        "buzzheavier.com", "bzzhr.co", "fuckingfast.co",
        "archive.org", "mediafire.com", "dropbox.com", "workers.dev", "r2.dev",
        "googleusercontent.com", "b-cdn.net", "bunnycdn", "ranoz.gg", "akirabox.com",
        "vikingfile.com", "vik1ngfile.com", "qiwi.gg", "send.now", "datanodes.to", "1cloudfile.com"
    )

    private val KNOWN_WRAPPER_HOSTS = listOf(
        "gdflix", "gdtot", "driveleech", "driveseed", "hubcloud", "filepress", "appdrive",
        "kolop", "sharer.pw", "filebee", "vcloud", "gdlink", "ouo.io", "ouo.press", "gplinks",
        "vik1ngfile", "vikingfile", "uploady", "uploadev", "hexupload",
        "streamwish", "wishonly", "hlswish", "embedwish", "swishsrv",
        "flaswish", "obeywish", "awish", "dwish",
        "filelions", "fviplions", "alions", "dlions", "mlions", "peytonepre", "ryderjet",
        "vidhide", "vidhidepro", "vidhidevip", "dhtpre", "movearnpre",
        "lulustream", "luluvdo", "streamhg", "hglink", "haxloppd", "cavernopen", "cybervynx",
        "uqload", "vidoza", "streamsb", "filesdl", "usersdrive", "megaup",
        "streamtape", "tapewithadblock", "shavetape",
        "dood", "ds2play", "d000d", "do0od", "vidmoly", "filemoon", "moonmov", "kerapoxy",
        "mixdrop", "voe.sx", "send.cm", "upstream.to", "upns.pro", "upns.live",
        "rpmvid", "p2pplay", "seekstreaming", "mp4upload",
        "cyberloom", "stackmint", "downloadshr",
        "kuttyload", "downloadkutty", "moviespage", "kollyview", "kollydown",
        "dubpage", "dubmv", "fastbytes", "onestream", "streamcash", "luplaylu",
        "swissupload", "apexfinancemortgageinsurancewealthcapital", "dubshare", "download.isaidub",
        "filecrypt", "droplink", "tnlink", "rocklinks", "shrinkme", "modijiurl", "krakenfiles"
    )
    private val VIDEO_EXTRACT_RE = Pattern.compile(
        "(https?://[^\"'\\s<>\\\\]+\\.(?:mp4|mkv|m3u8|webm|mov|m4v|ts|mpd)(?:\\?[^\"'\\s<>\\\\]*)?)",
        Pattern.CASE_INSENSITIVE
    )

    internal fun isNonDirectWrapperUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val low = url.lowercase(Locale.US)
        val path = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(url)).rawPath.orEmpty().lowercase(Locale.US) }.getOrDefault(low)
        return "swissupload" in low ||
            "apexfinancemortgageinsurancewealthcapital" in low ||
            "kuttyload" in low ||
            "downloadkutty" in low ||
            "kollyview" in low ||
            "kollydown" in low ||
            "dubpage" in low ||
            "dubmv" in low ||
            "dubshare" in low ||
            "fastbytes" in low ||
            "download.isaidub" in low ||
            ("streamcash" in low && ".m3u8" !in path && ".mp4" !in path && "/videos/" !in path) ||
            "luplaylu" in low ||
            "/files/" in path ||
            "/download/" in path ||
            "/download-now/" in path ||
            "/dload/" in path ||
            "download.php" in path ||
            "open.php" in path ||
            "dlshr.php" in path ||
            "dl.php" in path
    }

    internal fun isTrueDirectVideoUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return VIDEO_EXTRACT_RE.matcher(url).find() && !isNonDirectWrapperUrl(url)
    }

    internal fun isSub720pQualityLabel(q: String): Boolean = when (q.uppercase(Locale.US).trim()) {
        "480P", "360P", "240P", "SD", "LOW" -> true
        else -> false
    }

    internal fun hasSub720pMarker(text: String): Boolean {
        val low = text.lowercase(Locale.US)
        if ("1080p" in low || "720p" in low || "2160p" in low || "4k" in low || "full hd" in low || "fhd" in low) return false
        return Regex("(?<![0-9])(480p|360p|240p|640x360|320x240|low\\s*quality)(?![0-9])").containsMatchIn(low)
    }

    @Volatile
    private var initialized = false
    private val dbLock = Any()
    private val recordsById = LinkedHashMap<String, JSONObject>()
    private val familyTitleYearIndex = HashMap<String, String>()
    private val linkIndexByKey = HashMap<String, JSONObject>()
    private val activeMirrors = LinkedHashMap(DEFAULT_MIRRORS)
    private val configuredMirrors = LinkedHashSet<String>()
    private val mirrorVerifiedAt = HashMap<String, Long>()
    private val mirrorVia = HashMap<String, String>()
    private val resolvedOriginCache = ConcurrentHashMap<String, Pair<String, Long>>()
    private const val ORIGIN_CACHE_TTL_MS = 10L * 60L * 1000L

    private data class MirrorHealth(
        val successCount: Int = 0,
        val failCount: Int = 0,
        val consecutiveFails: Int = 0,
        val avgLatencyMs: Long = 1500L,
        val cooldownUntilMs: Long = 0L
    )

    private val mirrorHealthMap = ConcurrentHashMap<String, MirrorHealth>()
    private val htmlCacheLock = Any()
    private const val HTML_CACHE_MAX_ENTRIES = 140
    private const val HTML_CACHE_TTL_MS = 120_000L
    private const val MISS_CACHE_TTL_MS = 90_000L
    private val htmlMicroCache = object : LinkedHashMap<String, Pair<Long, String>>(150, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?): Boolean =
            size > HTML_CACHE_MAX_ENTRIES
    }
    private val missCache = ConcurrentHashMap<String, Long>()
    private const val DISCOVERED_TOPIC_TTL_MS = 20L * 60L * 1000L
    private val discoveredTopicCache = ConcurrentHashMap<String, Pair<Long, List<Pair<String, String>>>>()

    private fun getDiscoveredTopicPages(sourceKey: String, normTitle: String, year: String?): List<Pair<String, String>> {
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val key = "$sourceKey::$normTitle::$cleanYr"
        val entry = discoveredTopicCache[key] ?: return emptyList()
        if (System.currentTimeMillis() - entry.first > DISCOVERED_TOPIC_TTL_MS) {
            discoveredTopicCache.remove(key)
            return emptyList()
        }
        return entry.second
    }

    private fun putDiscoveredTopicPages(sourceKey: String, normTitle: String, year: String?, pages: List<Pair<String, String>>) {
        if (pages.isEmpty() || normTitle.isEmpty()) return
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val key = "$sourceKey::$normTitle::$cleanYr"
        if (discoveredTopicCache.size > 200) {
            val now = System.currentTimeMillis()
            discoveredTopicCache.entries.removeIf { now - it.value.first > DISCOVERED_TOPIC_TTL_MS }
        }
        discoveredTopicCache[key] = System.currentTimeMillis() to pages.take(6)
    }

    private fun searchSiteViaDuckDuckGo(
        sourceKey: String,
        targetTitle: String,
        year: String?,
        domainHints: List<String>
    ): List<Pair<String, String>> {
        val clean = cleanSearchTitle(targetTitle)
        if (clean.isEmpty() || domainHints.isEmpty()) return emptyList()
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val siteClause = domainHints.take(2).joinToString(" OR ") { "site:$it" }
        val q = if (domainHints.size > 1) "($siteClause) \"$clean\" $cleanYr".trim() else "$siteClause $clean $cleanYr".trim()
        val ddgUrl = "https://html.duckduckgo.com/html/?q=${encodeUrl(q)}"
        val raw = runCatching {
            ConnectivityRepository.getText(
                ddgUrl,
                mapOf("Referer" to "https://html.duckduckgo.com/"),
                timeoutMs = 3600
            )
        }.getOrNull() ?: return emptyList()
        if (raw.length < 300 || "anomaly" in raw.lowercase(Locale.US)) return emptyList()
        val doc = runCatching { Jsoup.parse(raw, ddgUrl) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        val seen = HashSet<String>()
        for (a in doc.select("a.result__a[href], .result__title a[href]")) {
            var href = a.absUrl("href").ifBlank { a.attr("href") }.trim()
            if ("uddg=" in href) {
                val rawUddg = href.substringAfter("uddg=").substringBefore('&')
                href = runCatching { java.net.URLDecoder.decode(rawUddg, "UTF-8") }.getOrDefault(href)
            }
            if (!ConnectivityRepository.isPublicHttpUrl(href)) continue
            val host = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(href)).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            val domainFamily = sourceKey.lowercase(Locale.US)
            if (domainHints.none { d -> d.lowercase(Locale.US).removePrefix("www.") in host } && domainFamily !in host) continue
            val text = a.text().replace(Regex("\\s+"), " ").trim()
            val urlSlugText = sanitizeUrlPathForTag(href)
            val sc = maxOf(
                scoreSearchTitleMatch(text, clean, year),
                scoreSearchTitleMatch(urlSlugText, clean, year)
            )
            if (sc < 4) continue
            val rewritten = rewriteUrlToActiveMirror(sourceKey, href)
            if (seen.add(rewritten)) {
                out.add(text.ifBlank { clean } to rewritten)
                if (out.size >= 4) break
            }
        }
        return out
    }

    private fun recordMirrorOutcome(origin: String, success: Boolean, latencyMs: Long) {
        val key = origin.trimEnd('/').lowercase(Locale.US)
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        val prev = mirrorHealthMap[key] ?: MirrorHealth()
        mirrorHealthMap[key] = if (success) {
            val blendedLatency = if (prev.successCount == 0) latencyMs.coerceIn(50L, 10_000L)
            else ((prev.avgLatencyMs * 3L) + latencyMs.coerceIn(50L, 10_000L)) / 4L
            prev.copy(
                successCount = prev.successCount + 1,
                consecutiveFails = 0,
                avgLatencyMs = blendedLatency,
                cooldownUntilMs = 0L
            )
        } else {
            val fails = prev.consecutiveFails + 1
            val cooldown = when {
                fails >= 4 -> now + 240_000L
                fails >= 2 -> now + 90_000L
                else -> 0L
            }
            prev.copy(
                failCount = prev.failCount + 1,
                consecutiveFails = fails,
                cooldownUntilMs = maxOf(prev.cooldownUntilMs, cooldown)
            )
        }
    }

    private fun isMirrorInCooldown(origin: String): Boolean {
        val key = origin.trimEnd('/').lowercase(Locale.US)
        val h = mirrorHealthMap[key] ?: return false
        return System.currentTimeMillis() < h.cooldownUntilMs
    }

    private fun mirrorHealthScore(origin: String): Double {
        val key = origin.trimEnd('/').lowercase(Locale.US)
        val h = mirrorHealthMap[key] ?: return 0.0
        val now = System.currentTimeMillis()
        if (now < h.cooldownUntilMs) return -1000.0
        val reliability = if (h.successCount + h.failCount > 0) {
            h.successCount.toDouble() / (h.successCount + h.failCount).toDouble()
        } else 0.5
        val latencyBonus = (5000.0 - h.avgLatencyMs.coerceIn(0L, 5000L)) / 500.0
        return (reliability * 100.0) + latencyBonus - (h.consecutiveFails * 18.0)
    }

    private fun getCachedHtml(url: String): String? {
        val now = System.currentTimeMillis()
        return synchronized(htmlCacheLock) {
            val entry = htmlMicroCache[url] ?: return@synchronized null
            if (now - entry.first <= HTML_CACHE_TTL_MS) entry.second else {
                htmlMicroCache.remove(url)
                null
            }
        }
    }

    private fun putCachedHtml(url: String, html: String) {
        if (html.length > 400_000 || !isDomainWorkingHtml(html)) return
        synchronized(htmlCacheLock) {
            htmlMicroCache[url] = System.currentTimeMillis() to html
        }
    }

    private fun isUrlInMissCache(url: String): Boolean {
        val until = missCache[url] ?: return false
        if (System.currentTimeMillis() < until) return true
        missCache.remove(url)
        return false
    }

    private fun markUrlMiss(url: String) {
        if (missCache.size > 200) {
            val now = System.currentTimeMillis()
            missCache.entries.removeIf { now >= it.value }
        }
        missCache[url] = System.currentTimeMillis() + MISS_CACHE_TTL_MS
    }

    @Volatile
    private var lastDailySyncAt = 0L

    private fun currentCalendarYear(): Int =
        Calendar.getInstance().get(Calendar.YEAR).coerceAtLeast(2025)

    fun isDailySyncStale(): Boolean =
        lastDailySyncAt <= 0L || (System.currentTimeMillis() - lastDailySyncAt) > 6L * 60L * 60L * 1000L

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(dbLock) {
            if (initialized) return
            loadCatalogRecords(context)
            loadMirrors(context)
            loadLinkIndex(context)
            initialized = true
        }
    }

    private fun readAssetSeed(context: Context, name: String): String? =
        runCatching { context.assets.open("seed/$name").bufferedReader().use { it.readText() } }.getOrNull()

    private fun readCache(context: Context, name: String): String? {
        val file = File(File(context.filesDir, "mx_cache"), name)
        return if (file.exists()) runCatching { file.readText() }.getOrNull() else null
    }

    private fun writeCache(context: Context, name: String, content: String) {
        runCatching {
            val dir = File(context.filesDir, "mx_cache").apply { if (!exists()) mkdirs() }
            File(dir, name).writeText(content)
        }
    }

    private fun loadCatalogRecords(context: Context) {
        readAssetSeed(context, "tamilMasterCatalog.json")?.let { raw ->
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { upsertRecordLocked(it) }
                }
            }
        }
        readAssetSeed(context, "tamil-master-db-updates.json")?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                lastDailySyncAt = maxOf(lastDailySyncAt, obj.optLong("lastDailySyncAt", 0L))
                val recs = obj.optJSONArray("records") ?: return@runCatching
                for (i in 0 until recs.length()) {
                    recs.optJSONObject(i)?.let { upsertRecordLocked(it) }
                }
            }
        }
        readCache(context, DYNAMIC_UPDATES_CACHE)?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                lastDailySyncAt = maxOf(lastDailySyncAt, obj.optLong("lastDailySyncAt", 0L))
                val recs = obj.optJSONArray("records") ?: return@runCatching
                for (i in 0 until recs.length()) {
                    recs.optJSONObject(i)?.let { upsertRecordLocked(it) }
                }
            }
        }
    }

    private fun loadMirrors(context: Context) {
        activeMirrors.clear()
        activeMirrors.putAll(DEFAULT_MIRRORS)
        val cachedRaw = readCache(context, MIRRORS_CACHE)
        val raw = cachedRaw ?: readAssetSeed(context, "active-mirrors.json") ?: return
        var needsUpgradePersist = false
        runCatching {
            val obj = JSONObject(raw)
            val seedVer = obj.optInt("seedVersion", if (cachedRaw == null) MIRROR_SEED_VERSION else 1)
            val mirrors = obj.optJSONObject("mirrors") ?: obj
            for (key in DEFAULT_MIRRORS.keys) {
                val entry = mirrors.opt(key)
                var origin = ""
                var via = "seed"
                var verified = 0L
                if (entry is JSONObject) {
                    origin = entry.optString("origin", "")
                    via = entry.optString("via", "probe")
                    verified = entry.optLong("verifiedAt", 0L)
                } else if (entry is String) {
                    origin = entry
                    via = "manual"
                }
                val isManual = via.equals("manual", true)
                if (!isManual && seedVer < MIRROR_SEED_VERSION) {
                    // Upgrade stale non-manual cached mirrors to refreshed defaults
                    activeMirrors[key] = DEFAULT_MIRRORS[key].orEmpty()
                    mirrorVia[key] = "seed"
                    mirrorVerifiedAt.remove(key)
                    needsUpgradePersist = true
                } else if (origin.startsWith("https://")) {
                    activeMirrors[key] = origin.trimEnd('/')
                    mirrorVia[key] = via
                    if (verified > 0) mirrorVerifiedAt[key] = verified
                    if (isManual) configuredMirrors.add(key)
                }
            }
        }
        if (needsUpgradePersist) persistMirrors(context)
    }

    private fun loadLinkIndex(context: Context) {
        linkIndexByKey.clear()
        val raw = readAssetSeed(context, "movie-link-index.json") ?: return
        runCatching {
            val obj = JSONObject(raw)
            val entries = obj.opt("entries")
            if (entries is JSONArray) {
                for (i in 0 until entries.length()) {
                    entries.optJSONObject(i)?.let { indexLinkEntryLocked(it) }
                }
            } else if (entries is JSONObject) {
                val names = entries.names() ?: return@runCatching
                for (i in 0 until names.length()) {
                    val k = names.optString(i, "")
                    entries.optJSONObject(k)?.let { e ->
                        linkIndexByKey[k.lowercase(Locale.US)] = e
                        indexLinkEntryLocked(e)
                    }
                }
            }
        }
    }

    private fun indexLinkEntryLocked(e: JSONObject) {
        val mid = e.optString("movieId", "").trim()
        val iid = e.optString("imdbId", "").trim()
        val ttl = normalizeTitle(e.optString("title", ""))
        if (mid.isNotEmpty()) linkIndexByKey["id:${mid.lowercase(Locale.US)}"] = e
        if (iid.isNotEmpty()) linkIndexByKey["id:${iid.lowercase(Locale.US)}"] = e
        if (ttl.length >= 2) {
            val yr = e.optString("year", "").trim()
            if (yr.isNotEmpty()) linkIndexByKey["ty:$ttl::$yr"] = e
            linkIndexByKey.putIfAbsent("t:$ttl", e)
        }
    }

    private fun shouldUpgradeImageUrl(existing: String, incoming: String): Boolean {
        val incSan = sanitizeImgUrl(incoming)
        if (incSan.isEmpty()) return false
        val exSan = sanitizeImgUrl(existing)
        if (exSan.isEmpty()) return true
        val exLow = exSan.lowercase(Locale.US)
        val incLow = incSan.lowercase(Locale.US)
        if (exLow == incLow) return false
        val exWeak = isWeakPosterUrl(exSan) || isStaleMirrorUrl(existing)
        val incStrong = !isWeakPosterUrl(incSan)
        if (exWeak && incStrong) return true
        // Upgrade MediaFusion poster URLs to reliable Metahub / IMDb / TMDb URLs when available
        if ("mediafusion.elfhosted.com" in exLow && "mediafusion.elfhosted.com" !in incLow) return true
        return false
    }

    private fun upsertRecordLocked(raw: JSONObject): Boolean {
        val id = raw.optString("i", "").trim()
        val name = raw.optString("n", "").trim()
        val year = raw.optInt("y", currentCalendarYear())
        val cat = raw.optString("c", "tm").trim()
        if (id.isEmpty() || name.isEmpty()) return false
        val family = if (cat == "ts" || cat == "ds") "series" else "movie"
        val normKey = "$family::${normalizeTitle(name)}::$year"
        val targetId = if (recordsById.containsKey(id)) id else familyTitleYearIndex[normKey] ?: id
        val existing = recordsById[targetId]
        if (existing == null) {
            val clean = JSONObject(raw.toString())
            recordsById[targetId] = clean
            familyTitleYearIndex[normKey] = targetId
            return true
        }
        val incPoster = raw.optString("p", "")
        if (shouldUpgradeImageUrl(existing.optString("p", ""), incPoster)) {
            existing.put("p", sanitizeImgUrl(incPoster))
        }
        val incBg = raw.optString("b", "")
        if (shouldUpgradeImageUrl(existing.optString("b", ""), incBg)) {
            existing.put("b", sanitizeImgUrl(incBg))
        }
        val exTopic = existing.optString("topicUrl", "")
        val incTopic = raw.optString("topicUrl", "")
        if ((exTopic.isEmpty() || isStaleMirrorUrl(exTopic)) && incTopic.isNotEmpty()) {
            existing.put("topicUrl", rewriteAnySourceUrlToActiveMirror(incTopic))
        }
        if (existing.optString("d", "").isBlank() && raw.optString("d", "").isNotBlank()) {
            existing.put("d", raw.optString("d"))
        }
        if (existing.optString("r", "").isBlank() && raw.optString("r", "").isNotBlank()) {
            existing.put("r", raw.optString("r"))
        }
        if (existing.optString("rt", "").isBlank() && raw.optString("rt", "").isNotBlank()) {
            existing.put("rt", raw.optString("rt"))
        }
        if ((existing.optJSONArray("g")?.length() ?: 0) == 0 && (raw.optJSONArray("g")?.length() ?: 0) > 0) {
            existing.put("g", raw.optJSONArray("g"))
        }
        if (raw.optBoolean("daily", false)) {
            existing.put("daily", true)
            val incAdded = raw.optLong("addedAt", 0L)
            if (incAdded > existing.optLong("addedAt", 0L)) existing.put("addedAt", incAdded)
        }
        return false
    }

    private fun toCatalogItem(rec: JSONObject): MovieCatalogItem {
        val id = rec.optString("i")
        val name = rec.optString("n")
        val year = rec.optInt("y", currentCalendarYear())
        val cat = rec.optString("c", "tm")
        val isImdb = id.startsWith("tt")
        val isSeries = cat == "ts" || cat == "ds"
        val isDubbed = cat == "dm" || cat == "ds"
        var p = sanitizeImgUrl(rec.optString("p", ""))
        if ((p.isEmpty() || "mediafusion.elfhosted.com" in p.lowercase(Locale.US)) && isImdb) {
            p = "https://images.metahub.space/poster/medium/$id/img"
        }
        var b = sanitizeImgUrl(rec.optString("b", ""))
        if ((b.isEmpty() || "mediafusion.elfhosted.com" in b.lowercase(Locale.US)) && isImdb) {
            b = "https://images.metahub.space/background/medium/$id/img"
        }
        if (b.isEmpty()) b = p
        val topicUrl = rec.optString("topicUrl", "")
            .trim()
            .takeIf { it.isNotBlank() }
            ?.let { rewriteAnySourceUrlToActiveMirror(it) }

        val (label, audioBadge, contentCat) = when (cat) {
            "ts" -> Triple("Tamil Series", "TAMIL", "tamil_series")
            "dm" -> Triple("Tamil Dubbed", "TAMIL DUB", "dubbed_movie")
            "ds" -> Triple("Dubbed Series", "TAMIL DUB", "dubbed_series")
            else -> Triple("Tamil Movies", "TAMIL", "tamil_movie")
        }
        val genres = mutableListOf<String>()
        rec.optJSONArray("g")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i, "").takeIf { it.isNotBlank() }?.let { genres.add(it) }
            }
        }
        return MovieCatalogItem(
            id = id,
            imdbId = id.takeIf { isImdb },
            imdbUrl = if (isImdb) "https://www.imdb.com/title/$id/" else null,
            topicUrl = topicUrl,
            name = name,
            posterUrl = p.takeIf { it.isNotBlank() },
            backgroundUrl = b.takeIf { it.isNotBlank() },
            releaseYear = year.toString(),
            description = rec.optString("d", "").ifBlank { "$name ($year) · $label" },
            imdbRating = rec.optString("r", "").takeIf { it.isNotBlank() },
            genres = genres,
            runtime = rec.optString("rt", "").takeIf { it.isNotBlank() },
            catalogSource = label,
            qualityBadge = when {
                year >= 2025 -> "$year NEW"
                year >= 2020 -> "HD"
                else -> "CLASSIC"
            },
            audioBadge = audioBadge,
            isMultiAudio = isDubbed,
            hasTamilAudio = true,
            isSeries = isSeries,
            isDubbed = isDubbed,
            isDailyRelease = rec.optBoolean("daily", false) || year >= 2025,
            contentCategory = contentCat,
            addedAt = rec.optLong("addedAt", 0L)
        )
    }

    fun getDatabaseStats(): DatabaseStats {
        var tm = 0; var ts = 0; var dm = 0; var ds = 0; var daily = 0
        synchronized(dbLock) {
            for (rec in recordsById.values) {
                when (rec.optString("c", "tm")) {
                    "ts" -> ts++
                    "dm" -> dm++
                    "ds" -> ds++
                    else -> tm++
                }
                if (rec.optBoolean("daily", false) || rec.optInt("y", 2020) >= 2025) daily++
            }
            return DatabaseStats(
                total = recordsById.size,
                tamilMovies = tm,
                tamilSeries = ts,
                dubbedMovies = dm,
                dubbedSeries = ds,
                dailyReleases = daily,
                lastDailySyncAt = if (lastDailySyncAt > 0) lastDailySyncAt else System.currentTimeMillis()
            )
        }
    }

    suspend fun getHome(context: Context, forceRefresh: Boolean = false): MoviesHomeResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        if (forceRefresh) {
            syncDaily(context)
        }
        buildHomeResult()
    }

    private fun buildHomeResult(): MoviesHomeResult {
        val allRecs = synchronized(dbLock) { recordsById.values.toList() }
            .sortedWith(
                compareByDescending<JSONObject> { it.optInt("y", 2000) }
                    .thenByDescending { it.optLong("addedAt", 0L) }
                    .thenByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
            )

        val daily = mutableListOf<MovieCatalogItem>()
        val strongBanners = mutableListOf<MovieCatalogItem>()
        val fallbackBanners = mutableListOf<MovieCatalogItem>()
        val tm = mutableListOf<MovieCatalogItem>()
        val ts = mutableListOf<MovieCatalogItem>()
        val dm = mutableListOf<MovieCatalogItem>()
        val ds = mutableListOf<MovieCatalogItem>()
        val marvel = mutableListOf<MovieCatalogItem>()

        for (r in allRecs) {
            val c = r.optString("c", "tm")
            val y = r.optInt("y", 2020)
            val item = toCatalogItem(r)
            if ((r.optBoolean("daily", false) || y >= 2025) && daily.size < 40) {
                daily.add(item)
                val heroImg = item.backgroundUrl ?: item.posterUrl
                if (!heroImg.isNullOrBlank()) {
                    if (!isWeakPosterUrl(heroImg) && strongBanners.size < 10) {
                        strongBanners.add(item)
                    } else if (fallbackBanners.size < 10) {
                        fallbackBanners.add(item)
                    }
                }
            }
            if (c == "tm" && tm.size < 36) tm.add(item)
            if (c == "ts" && ts.size < 30) ts.add(item)
            if (c == "dm" && dm.size < 36) dm.add(item)
            if (c == "ds" && ds.size < 30) ds.add(item)
            val tl = item.name.lowercase(Locale.US)
            if (("avengers" in tl || "spider-man" in tl || "iron man" in tl || "deadpool" in tl ||
                    "captain" in tl || "thor" in tl || "marvel" in tl) && marvel.size < 24
            ) {
                marvel.add(item)
            }
        }
        val banners = (strongBanners + fallbackBanners)
            .distinctBy { it.id }
            .take(10)

        val topRated = allRecs
            .sortedByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
            .filter { (it.optString("r", "0").toDoubleOrNull() ?: 0.0) >= 7.5 }
            .take(30)
            .map { toCatalogItem(it) }

        fun hasAnyGenre(rec: JSONObject, vararg targets: String): Boolean {
            val arr = rec.optJSONArray("g") ?: return false
            for (i in 0 until arr.length()) {
                val g = arr.optString(i, "").lowercase(Locale.US)
                if (targets.any { t -> g.contains(t) }) return true
            }
            return false
        }

        val actionPicks = allRecs.asSequence()
            .filter { hasAnyGenre(it, "action", "adventure") }
            .take(30)
            .map { toCatalogItem(it) }
            .toList()

        val thrillerPicks = allRecs.asSequence()
            .filter { hasAnyGenre(it, "thriller", "crime", "mystery") }
            .take(30)
            .map { toCatalogItem(it) }
            .toList()

        val romanceComedyPicks = allRecs.asSequence()
            .filter { hasAnyGenre(it, "romance", "comedy") }
            .take(30)
            .map { toCatalogItem(it) }
            .toList()

        val retroClassics = allRecs.asSequence()
            .filter { it.optInt("y", 2020) in 1980..2009 }
            .sortedByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
            .take(30)
            .map { toCatalogItem(it) }
            .toList()

        val sections = mutableListOf<MovieCategorySection>()
        if (daily.isNotEmpty()) sections.add(MovieCategorySection("db_daily", "Daily Releases & 2025–2026 New Arrivals", "Latest Tamil & Dubbed releases", "Daily Sync", daily))
        if (tm.isNotEmpty()) sections.add(MovieCategorySection("db_tamil", "Tamil Movies (1980–2026)", "Verified Tamil cinema collection", "Master DB", tm))
        if (ts.isNotEmpty()) sections.add(MovieCategorySection("db_series", "Tamil Web Series", "Top Tamil streaming originals", "Tamil Series", ts))
        if (dm.isNotEmpty()) sections.add(MovieCategorySection("db_dubbed", "Tamil Dubbed Hollywood & Pan-India", "Dual-audio & Tamil dubbed cinema", "Tamil Dubbed", dm))
        if (ds.isNotEmpty()) sections.add(MovieCategorySection("db_dubbed_series", "Tamil Dubbed Web Series", "Global series dubbed in Tamil", "Dubbed Series", ds))
        if (actionPicks.isNotEmpty()) sections.add(MovieCategorySection("db_action", "Action & High-Octane Picks", "Explosive stunts, mass entertainers & adventure", "Action", actionPicks))
        if (thrillerPicks.isNotEmpty()) sections.add(MovieCategorySection("db_thriller", "Crime, Mystery & Thrillers", "Edge-of-seat suspense & investigation hits", "Thriller", thrillerPicks))
        if (romanceComedyPicks.isNotEmpty()) sections.add(MovieCategorySection("db_romance_comedy", "Romance & Feel-Good Comedy", "Heartfelt dramas & laugh-out-loud favorites", "Feel Good", romanceComedyPicks))
        if (marvel.isNotEmpty()) sections.add(MovieCategorySection("db_marvel", "Marvel & Superhero Universe (Tamil Dub)", "MCU & Spider-Verse in Tamil", "Marvel Hub", marvel))
        if (topRated.isNotEmpty()) sections.add(MovieCategorySection("db_top_rated", "IMDb Top Rated Picks", "Highest-rated titles (1980–2026)", "IMDb Top", topRated))
        if (retroClassics.isNotEmpty()) sections.add(MovieCategorySection("db_retro", "Golden Retro Classics (1980–2009)", "Timeless evergreen hits & cult gems", "Classics", retroClassics))

        return MoviesHomeResult(
            sections = sections,
            heroBanners = banners.ifEmpty { tm.take(8) },
            stats = getDatabaseStats(),
            activeSourceSummary = "Master DB (${allRecs.size} Titles · 1980–2026)"
        )
    }

    suspend fun syncDaily(context: Context): Int = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        var newlyAdded = 0
        coroutineScope {
            val mfTask = async {
                runCatching {
                    val mfRaw = ConnectivityRepository.getText(
                        "https://mediafusion.elfhosted.com/catalog/movie/mediafusion_search_movies.json?extra=genre=Tamil",
                        timeoutMs = 8000
                    )
                    val metas = JSONObject(mfRaw).optJSONArray("metas")
                    if (metas != null) {
                        synchronized(dbLock) {
                            for (i in 0 until minOf(80, metas.length())) {
                                val m = metas.optJSONObject(i) ?: continue
                                val id = m.optString("id")
                                val name = m.optString("name")
                                val yr = parseYear(m.optString("releaseInfo", currentCalendarYear().toString()))
                                if (id.startsWith("tt") && name.isNotBlank()) {
                                    val rec = JSONObject().apply {
                                        put("i", id); put("n", name); put("y", yr); put("c", "tm")
                                        put("p", m.optString("poster", "")); put("b", m.optString("background", ""))
                                        put("d", m.optString("description", "")); put("r", m.optString("imdbRating", ""))
                                        put("daily", yr >= 2025); put("addedAt", System.currentTimeMillis())
                                    }
                                    if (upsertRecordLocked(rec)) newlyAdded++
                                }
                            }
                        }
                    }
                }
            }
            val siteTask = async {
                val liveItems = scrapeLiveWebsiteCatalog(context, query = null)
                if (liveItems.isNotEmpty()) {
                    synchronized(dbLock) {
                        for (item in liveItems) {
                            val rec = JSONObject().apply {
                                put("i", item.id)
                                put("n", item.name)
                                put("y", item.releaseYear?.toIntOrNull() ?: currentCalendarYear())
                                put("c", if (item.isSeries) (if (item.isDubbed) "ds" else "ts") else (if (item.isDubbed) "dm" else "tm"))
                                item.posterUrl?.let { put("p", it) }
                                item.backgroundUrl?.let { put("b", it) }
                                item.description?.let { put("d", it) }
                                item.topicUrl?.let { put("topicUrl", it) }
                                put("daily", true)
                                put("addedAt", System.currentTimeMillis())
                            }
                            if (upsertRecordLocked(rec)) newlyAdded++
                        }
                    }
                }
            }
            mfTask.await()
            siteTask.await()
        }
        runCatching { enrichMissingArtwork(maxItems = 14) }
        lastDailySyncAt = System.currentTimeMillis()
        persistDynamicRecords(context)
        newlyAdded
    }

    suspend fun queryDatabase(
        context: Context,
        category: String = "all",
        decade: String = "all",
        genre: String = "all",
        minRating: Double = 0.0,
        sort: String = "year_desc",
        query: String = "",
        page: Int = 1,
        limit: Int = 40
    ): DatabaseQueryResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val all = synchronized(dbLock) { recordsById.values.toList() }
        val qLow = query.trim().lowercase(Locale.US)
        val gLow = genre.trim().lowercase(Locale.US)

        val filtered = all.filter { r ->
            val c = r.optString("c", "tm")
            val y = r.optInt("y", 2020)
            val catOk = when (category) {
                "tamil_movie" -> c == "tm"
                "tamil_series" -> c == "ts"
                "dubbed_movie" -> c == "dm"
                "dubbed_series" -> c == "ds"
                "daily" -> r.optBoolean("daily", false) || y >= 2025
                else -> true
            }
            val decOk = when (decade) {
                "2020s" -> y >= 2020
                "2010s" -> y in 2010..2019
                "2000s" -> y in 2000..2009
                "1990s" -> y in 1990..1999
                "1980s" -> y in 1980..1989
                else -> true
            }
            val ratingOk = minRating <= 0.0 || (r.optString("r", "0").toDoubleOrNull() ?: 0.0) >= minRating
            val genreOk = gLow.isEmpty() || gLow == "all" || run {
                val arr = r.optJSONArray("g") ?: return@run false
                (0 until arr.length()).any { arr.optString(it, "").lowercase(Locale.US).contains(gLow) }
            }
            val qOk = qLow.isEmpty() || "${r.optString("n")} ${r.optString("d")} $y ${r.optString("i")}".lowercase(Locale.US).contains(qLow)
            catOk && decOk && ratingOk && genreOk && qOk
        }.let { list ->
            when (sort.lowercase(Locale.US)) {
                "year_asc", "oldest" -> list.sortedBy { it.optInt("y", 2000) }
                "rating" -> list.sortedByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
                "az", "title" -> list.sortedBy { it.optString("n", "").lowercase(Locale.US) }
                else -> list.sortedWith(
                    compareByDescending<JSONObject> { it.optInt("y", 2000) }
                        .thenByDescending { it.optLong("addedAt", 0L) }
                        .thenByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
                )
            }
        }

        val total = filtered.size
        val totalPages = maxOf(1, (total + limit - 1) / limit)
        val safePage = page.coerceIn(1, totalPages)
        val start = (safePage - 1) * limit
        val end = minOf(total, start + limit)
        val items = if (start < end) filtered.subList(start, end).map { toCatalogItem(it) } else emptyList()

        DatabaseQueryResult(
            items = items,
            total = total,
            page = safePage,
            totalPages = totalPages,
            hasMore = safePage < totalPages,
            stats = getDatabaseStats()
        )
    }

    private data class FranchiseInfo(
        val coreNorm: String,
        val hasSubtitleSplit: Boolean,
        val partOrder: Int
    )

    private val FRANCHISE_STOP_WORDS = setOf(
        "the", "movie", "film", "tamil", "hindi", "telugu", "malayalam", "kannada",
        "english", "dubbed", "part", "chapter", "season", "series", "love", "life",
        "man", "king", "hero", "story", "night", "day", "time", "red", "black", "blue"
    )

    private fun parsePartNumberToken(raw: String): Int = when (raw.lowercase(Locale.US).trim()) {
        "1", "i", "one" -> 1
        "2", "ii", "two" -> 2
        "3", "iii", "three" -> 3
        "4", "iv", "four" -> 4
        "5", "v", "five" -> 5
        "6", "vi", "six" -> 6
        "7", "vii", "seven" -> 7
        "8", "viii", "eight" -> 8
        "9", "ix", "nine" -> 9
        else -> raw.toIntOrNull()?.coerceIn(1, 20) ?: 1
    }

    private fun extractFranchiseInfo(rawTitle: String): FranchiseInfo {
        var cleaned = rawTitle
            .replace(Regex("\\([^)]*\\)|\\[[^\\]]*]"), " ")
            .replace(Regex("(?<=\\b[A-Za-z])\\.(?=[A-Za-z]\\b)"), "") // K.G.F -> KGF
            .replace(Regex("(?i)\\b(?:tamil|hindi|telugu|malayalam|kannada|english|dubbed|full\\s*movie|hq|hdrip|web-?dl|4k|1080p|720p)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        var partOrder = 1
        val explicitPartMatch = Regex(
            "(?i)\\b(?:part|pt|chapter|chap|vol|volume|book)\\s*[-.:]?\\s*(\\d{1,2}|viii|vii|vi|iv|iii|ii|i|one|two|three|four|five|six)\\b"
        ).find(cleaned)
        if (explicitPartMatch != null) {
            partOrder = parsePartNumberToken(explicitPartMatch.groupValues[1])
        } else {
            val endNumMatch = Regex("(?i)(?:^|\\s|:|-)((?:[2-9]|1[0-9]|viii|vii|vi|iv|iii|ii))\\s*(?:$|[:\\-–|])").find(cleaned)
            if (endNumMatch != null) {
                partOrder = parsePartNumberToken(endNumMatch.groupValues[1])
            }
        }

        val splitMatch = Regex("[:|–]|\\s-\\s").find(cleaned)
        val beforeSub = if (splitMatch != null) cleaned.substring(0, splitMatch.range.first).trim() else cleaned
        val useBeforeSub = splitMatch != null && normalizeTitle(beforeSub).length >= 3

        fun stripSequelSuffix(s: String): String = s
            .replace(
                Regex("(?i)\\s*(?:[:\\-–|]\\s*)?(?:part|pt|chapter|chap|vol|volume|book)\\s*[-.:]?\\s*(?:\\d{1,2}|viii|vii|vi|iv|iii|ii|i|one|two|three|four|five|six)\\b.*$"),
                ""
            )
            .replace(
                Regex("(?i)\\s+(?:the\\s+(?:beginning|conclusion|rise|rule|return|returns|revenge|final|last|awakening|origins?|legacy|rebirth|sequel|prequel|untold)|returns|reloaded|revolution|revolutions|begins|forever|reborn|resurrection|unleashed|endgame)\\b.*$"),
                ""
            )
            .replace(Regex("(?i)\\s+(?:[1-9]|1[0-9]|viii|vii|vi|iv|iii|ii|one|two|three|four|five|six)\\s*$"), "")
            .trim()

        val coreCandidate = stripSequelSuffix(if (useBeforeSub) beforeSub else cleaned)
        val coreNorm = normalizeTitle(coreCandidate)
        return FranchiseInfo(
            coreNorm = coreNorm,
            hasSubtitleSplit = useBeforeSub,
            partOrder = partOrder
        )
    }

    suspend fun getRelatedMovies(
        context: Context,
        movie: MovieCatalogItem,
        maxFranchise: Int = 12,
        maxGenre: Int = 15
    ): com.mxstudio.player.model.RelatedMoviesResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val allRecs = synchronized(dbLock) { recordsById.values.toList() }
        val selfNorm = normalizeTitle(movie.name)
        val selfYear = movie.releaseYear?.trim().orEmpty()
        val selfRecord = synchronized(dbLock) {
            recordsById[movie.id] ?: familyTitleYearIndex["$selfNorm::$selfYear"]?.let { recordsById[it] }
        }

        val selfGenres = LinkedHashSet<String>()
        movie.genres.forEach { g -> g.trim().takeIf { it.isNotEmpty() }?.let { selfGenres.add(it) } }
        selfRecord?.optJSONArray("g")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { selfGenres.add(it) }
            }
        }
        val selfGenresLow = selfGenres.map { it.lowercase(Locale.US) }.toSet()
        val selfCat = selfRecord?.optString("c", "")?.takeIf { it.isNotBlank() } ?: when {
            movie.isSeries && movie.isDubbed -> "ds"
            movie.isSeries -> "ts"
            movie.isDubbed -> "dm"
            else -> "tm"
        }
        val selfDescWords = (movie.description ?: selfRecord?.optString("d", "")).orEmpty()
            .lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 5 && it !in setOf("tamil", "movie", "about", "their", "where", "which", "after", "before", "while", "story", "young", "family", "world", "lives", "finds") }
            .toSet()

        val selfFranchise = extractFranchiseInfo(movie.name)
        val franchiseMatches = mutableListOf<Pair<Int, MovieCatalogItem>>()
        val genreScored = mutableListOf<Pair<Double, MovieCatalogItem>>()
        val seenNormYear = HashSet<String>().apply { add("$selfNorm::$selfYear") }

        val validFranchiseCore = selfFranchise.coreNorm.length >= 3 && selfFranchise.coreNorm !in FRANCHISE_STOP_WORDS

        for (rec in allRecs) {
            val id = rec.optString("i", "")
            val name = rec.optString("n", "").trim()
            if (id.isEmpty() || name.isEmpty() || id == movie.id) continue
            val candNorm = normalizeTitle(name)
            val candYr = rec.optInt("y", 0).let { if (it > 0) it.toString() else "" }
            val nyKey = "$candNorm::$candYr"
            if (candNorm == selfNorm && (selfYear.isEmpty() || candYr == selfYear)) continue

            val candFranchise = extractFranchiseInfo(name)
            val isFranchiseHit = validFranchiseCore &&
                candFranchise.coreNorm == selfFranchise.coreNorm &&
                (candNorm != selfNorm || candYr != selfYear)

            if (isFranchiseHit) {
                if (seenNormYear.add(nyKey)) {
                    franchiseMatches.add(candFranchise.partOrder to toCatalogItem(rec))
                }
                continue
            }

            if (nyKey in seenNormYear) continue

            val candCat = rec.optString("c", "tm")
            val candGenresArr = rec.optJSONArray("g")
            val candGenres = mutableListOf<String>()
            if (candGenresArr != null) {
                for (i in 0 until candGenresArr.length()) {
                    candGenresArr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { candGenres.add(it) }
                }
            }
            val sharedGenreCount = if (selfGenresLow.isEmpty()) 0 else candGenres.count { it.lowercase(Locale.US) in selfGenresLow }

            val candSameType = (candCat.endsWith("s") == movie.isSeries)
            val candSameBucket = (candCat == selfCat)

            var score = 0.0
            if (sharedGenreCount > 0) {
                score += sharedGenreCount * 12.0
                if (candSameType) score += 6.0
                if (candSameBucket) score += 4.0
            } else if (selfGenresLow.isEmpty() && candSameBucket) {
                score += 6.0
            } else {
                continue
            }

            if (selfDescWords.isNotEmpty()) {
                val candDescLow = rec.optString("d", "").lowercase(Locale.US)
                val sharedWords = selfDescWords.count { it in candDescLow }
                score += sharedWords.coerceAtMost(4) * 1.8
            }

            val rating = rec.optString("r", "0").toDoubleOrNull() ?: 0.0
            score += rating.coerceIn(0.0, 10.0) * 0.7
            val yearInt = rec.optInt("y", 2000)
            score += (yearInt - 1990).coerceAtLeast(0) * 0.08
            if (!rec.optString("p", "").isNullOrBlank()) score += 1.5

            genreScored.add(score to toCatalogItem(rec))
        }

        val sortedFranchise = franchiseMatches
            .sortedWith(
                compareBy<Pair<Int, MovieCatalogItem>> { it.first }
                    .thenBy { it.second.releaseYear?.toIntOrNull() ?: 9999 }
            )
            .map { it.second }
            .take(maxFranchise)

        val genreSeen = HashSet<String>(seenNormYear)
        val sortedByGenre = genreScored
            .sortedByDescending { it.first }
            .map { it.second }
            .filter { item -> genreSeen.add("${normalizeTitle(item.name)}::${item.releaseYear.orEmpty()}") }
            .take(maxGenre)

        com.mxstudio.player.model.RelatedMoviesResult(
            franchise = sortedFranchise,
            byGenre = sortedByGenre,
            matchedGenres = selfGenres.take(3)
        )
    }

    suspend fun search(context: Context, query: String): List<MovieCatalogItem> = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val rawQ = query.trim()
        val qLow = rawQ.lowercase(Locale.US)
        if (qLow.isEmpty()) return@withContext emptyList()
        val normQ = normalizeTitle(rawQ)
        val matches = synchronized(dbLock) {
            recordsById.values.filter {
                val n = it.optString("n", "")
                n.lowercase(Locale.US).contains(qLow) ||
                    (normQ.length >= 2 && normalizeTitle(n).contains(normQ)) ||
                    it.optString("i", "").equals(qLow, true)
            }
        }.sortedWith(
            compareByDescending<JSONObject> {
                val n = it.optString("n", "").lowercase(Locale.US)
                n == qLow || n.startsWith(qLow)
            }.thenByDescending { it.optInt("y", 2000) }
        )

        val out = matches.take(80).map { toCatalogItem(it) }.toMutableList()
        val seenIds = out.map { it.id }.toHashSet()
        val seenNormYear = out.map { "${normalizeTitle(it.name)}::${it.releaseYear.orEmpty()}" }.toHashSet()

        if (qLow.length >= 2) {
            coroutineScope {
                val imdbTask = async {
                    if (out.size < 12) queryImdbSuggestions(rawQ) else emptyList()
                }
                val liveWebTask = async {
                    scrapeLiveWebsiteCatalog(context, rawQ)
                }
                val liveItems = liveWebTask.await()
                val imdbItems = imdbTask.await()

                // Attach matched IMDb posters to posterless live-scraped movies before upserting
                val enrichedLive = if (imdbItems.isNotEmpty()) {
                    liveItems.map { siteMovie ->
                        if (!siteMovie.posterUrl.isNullOrBlank()) siteMovie
                        else {
                            val matchedImdb = imdbItems.firstOrNull { im ->
                                !im.posterUrl.isNullOrBlank() &&
                                    scoreSearchTitleMatch(im.name, siteMovie.name, siteMovie.releaseYear) >= 5
                            }
                            if (matchedImdb != null) {
                                siteMovie.copy(
                                    imdbId = siteMovie.imdbId ?: matchedImdb.imdbId,
                                    posterUrl = matchedImdb.posterUrl,
                                    backgroundUrl = siteMovie.backgroundUrl ?: matchedImdb.backgroundUrl ?: matchedImdb.posterUrl
                                )
                            } else siteMovie
                        }
                    }
                } else liveItems

                // Merge live website catalog hits FIRST so newly released/site-only movies are guaranteed to appear with live topicUrl
                if (enrichedLive.isNotEmpty()) {
                    synchronized(dbLock) {
                        for (siteMovie in enrichedLive) {
                            val key = "${normalizeTitle(siteMovie.name)}::${siteMovie.releaseYear.orEmpty()}"
                            val rec = JSONObject().apply {
                                put("i", siteMovie.id)
                                put("n", siteMovie.name)
                                put("y", siteMovie.releaseYear?.toIntOrNull() ?: currentCalendarYear())
                                put("c", if (siteMovie.isSeries) (if (siteMovie.isDubbed) "ds" else "ts") else (if (siteMovie.isDubbed) "dm" else "tm"))
                                siteMovie.posterUrl?.let { put("p", it) }
                                siteMovie.backgroundUrl?.let { put("b", it) }
                                siteMovie.description?.let { put("d", it) }
                                siteMovie.topicUrl?.let { put("topicUrl", it) }
                                put("daily", true)
                                put("addedAt", System.currentTimeMillis())
                            }
                            upsertRecordLocked(rec)
                            val existingIdx = out.indexOfFirst {
                                normalizeTitle(it.name) == normalizeTitle(siteMovie.name) &&
                                    (it.releaseYear == siteMovie.releaseYear || siteMovie.releaseYear == null)
                            }
                            if (existingIdx >= 0) {
                                val cur = out[existingIdx]
                                out[existingIdx] = cur.copy(
                                    topicUrl = cur.topicUrl ?: siteMovie.topicUrl,
                                    posterUrl = if (!cur.posterUrl.isNullOrBlank() && !isWeakPosterUrl(cur.posterUrl)) cur.posterUrl else (siteMovie.posterUrl ?: cur.posterUrl),
                                    backgroundUrl = if (!cur.backgroundUrl.isNullOrBlank() && !isWeakPosterUrl(cur.backgroundUrl)) cur.backgroundUrl else (siteMovie.backgroundUrl ?: cur.backgroundUrl)
                                )
                            } else if (seenIds.add(siteMovie.id) && seenNormYear.add(key)) {
                                out.add(0, siteMovie)
                            }
                        }
                    }
                    persistDynamicRecords(context)
                }

                imdbItems.forEach { extra ->
                    val key = "${normalizeTitle(extra.name)}::${extra.releaseYear.orEmpty()}"
                    if (seenIds.add(extra.id) && seenNormYear.add(key)) out.add(extra)
                }
            }
        }
        out
    }

    private fun classifyTrailerLanguage(rawTitle: String, queryWasTamil: Boolean, cleanMovieTitle: String): String? {
        val low = rawTitle.lowercase(Locale.US)
        val junkMarkers = listOf(
            "#shorts", "#short", "shorts", "reaction", "review", "roast", "troll",
            "explained", "fan made", "fan-made", "concept trailer", "full movie",
            "jukebox", "video song", "lyrical", "audio launch", "interview",
            "whatsapp status", "bgm", "press meet", "deleted scene"
        )
        if (junkMarkers.any { it in low }) return null

        val hasTamil = "tamil" in low || "தமிழ்" in low || "kollywood" in low
        val otherRegional = listOf(
            "hindi", "telugu", "malayalam", "kannada", "bengali",
            "marathi", "bhojpuri", "punjabi", "gujarati", "odia", "urdu"
        )
        if (!hasTamil && otherRegional.any { it in low }) return null
        if (hasTamil) return "Tamil"

        // If returned from a dedicated Tamil query and not explicitly tagged English/foreign, verify title similarity
        val normTitle = normalizeTitle(rawTitle)
        val normMovie = normalizeTitle(cleanMovieTitle)
        val sharesMovie = normMovie.length < 3 || normTitle.contains(normMovie.take(minOf(6, normMovie.length)))
        if (!sharesMovie && "trailer" !in low && "teaser" !in low && "glimpse" !in low) return null

        if ("english" in low || ("official trailer" in low && !queryWasTamil)) return "English"
        return if (queryWasTamil) "Tamil" else "English"
    }

    private fun scoreTrailerTitle(rawTitle: String): Int {
        val low = rawTitle.lowercase(Locale.US)
        var s = 0
        if ("official trailer" in low) s += 30
        else if ("trailer" in low) s += 20
        else if ("teaser" in low || "glimpse" in low) s += 10
        if ("tamil" in low || "தமிழ்" in low) s += 25
        if ("4k" in low || "uhd" in low || "1080p" in low) s += 4
        if ("dubbed" in low) s += 2
        return s
    }

    private fun queryYouTubeOrPipedTrailers(
        query: String,
        queryWasTamil: Boolean,
        cleanTitle: String,
        seenIds: LinkedHashSet<String>
    ): List<MovieTrailerItem> {
        val found = mutableListOf<MovieTrailerItem>()
        runCatching {
            val req = JSONObject().apply {
                put("query", query)
                put("context", JSONObject().put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20241126.01.00")
                    put("hl", "en")
                    put("gl", "IN")
                }))
            }
            val resp = ConnectivityRepository.postJson(
                "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
                req.toString(),
                mapOf("User-Agent" to ConnectivityRepository.DESKTOP_BROWSER_UA),
                6500
            )
            val rm = YT_RENDERER_RE.matcher(resp)
            while (rm.find() && found.size < 8) {
                val ytId = rm.group(1) ?: continue
                val vTitle = rm.group(2)?.replace("\\\"", "\"")?.trim().orEmpty()
                if (!seenIds.add(ytId)) continue
                val lang = classifyTrailerLanguage(vTitle, queryWasTamil, cleanTitle) ?: continue
                found.add(
                    MovieTrailerItem(
                        id = "yt_$ytId",
                        ytId = ytId,
                        title = vTitle.ifBlank { "$cleanTitle — Official $lang Trailer" },
                        thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                        language = lang,
                        embedUrl = "https://www.youtube.com/embed/$ytId",
                        watchUrl = "https://www.youtube.com/watch?v=$ytId"
                    )
                )
            }
            if (found.isEmpty() && queryWasTamil) {
                val m = YT_VIDEO_ID_RE.matcher(resp)
                while (m.find() && found.size < 3) {
                    val ytId = m.group(1) ?: continue
                    if (!seenIds.add(ytId)) continue
                    found.add(
                        MovieTrailerItem(
                            id = "yt_$ytId",
                            ytId = ytId,
                            title = "$cleanTitle — Official Tamil Trailer",
                            thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                            language = "Tamil",
                            embedUrl = "https://www.youtube.com/embed/$ytId",
                            watchUrl = "https://www.youtube.com/watch?v=$ytId"
                        )
                    )
                }
            }
        }
        if (found.isEmpty()) {
            val pipedHosts = listOf("https://pipedapi.kavin.rocks", "https://api.piped.private.coffee")
            for (host in pipedHosts) {
                runCatching {
                    val qEnc = encodeUrl(query)
                    val raw = ConnectivityRepository.getText("$host/search?q=$qEnc&filter=videos", timeoutMs = 5000)
                    val items = JSONObject(raw).optJSONArray("items") ?: return@runCatching
                    for (i in 0 until minOf(6, items.length())) {
                        val row = items.optJSONObject(i) ?: continue
                        val ytId = row.optString("url", "").substringAfter("v=").take(11)
                        val vTitle = row.optString("title", "$cleanTitle — Trailer")
                        if (ytId.length != 11 || !seenIds.add(ytId)) continue
                        val lang = classifyTrailerLanguage(vTitle, queryWasTamil, cleanTitle) ?: continue
                        found.add(
                            MovieTrailerItem(
                                id = "yt_$ytId",
                                ytId = ytId,
                                title = vTitle,
                                thumbnailUrl = row.optString("thumbnail", "https://i.ytimg.com/vi/$ytId/hqdefault.jpg"),
                                language = lang,
                                embedUrl = "https://www.youtube.com/embed/$ytId",
                                watchUrl = "https://www.youtube.com/watch?v=$ytId"
                            )
                        )
                    }
                }
                if (found.isNotEmpty()) break
            }
        }
        return found
    }

    suspend fun getTrailers(title: String, year: String?, isSeries: Boolean): List<MovieTrailerItem> = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?i)\\b(1080p|720p|480p|2160p|4k|uhd|web-?dl|webrip|hdrip|bluray|hevc|x264|x265|tamil\\s*dubbed|dual\\s*audio)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { title.trim() }
        if (clean.isEmpty()) return@withContext emptyList()

        val seen = LinkedHashSet<String>()
        val tamilPool = mutableListOf<MovieTrailerItem>()
        val yrPart = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val seriesWord = if (isSeries) "series " else ""

        // Step 1: Strictly search & collect Tamil trailers first
        val tamilQueries = listOf(
            "$clean $yrPart official tamil ${seriesWord}trailer".replace(Regex("\\s+"), " ").trim(),
            "$clean tamil trailer"
        )
        for (tq in tamilQueries) {
            val hits = queryYouTubeOrPipedTrailers(tq, queryWasTamil = true, cleanTitle = clean, seenIds = seen)
            tamilPool.addAll(hits.filter { it.language == "Tamil" })
            if (tamilPool.size >= 3) break
        }
        if (tamilPool.isNotEmpty()) {
            return@withContext tamilPool
                .sortedByDescending { scoreTrailerTitle(it.title) }
                .take(4)
        }

        // Step 2: ONLY if zero Tamil trailers exist, fall back to English trailer
        val englishPool = mutableListOf<MovieTrailerItem>()
        val engQueries = listOf(
            "$clean $yrPart official english ${seriesWord}trailer".replace(Regex("\\s+"), " ").trim(),
            "$clean official trailer"
        )
        for (eq in engQueries) {
            val hits = queryYouTubeOrPipedTrailers(eq, queryWasTamil = false, cleanTitle = clean, seenIds = seen)
            englishPool.addAll(hits.filter { it.language == "English" })
            if (englishPool.isNotEmpty()) break
        }
        englishPool
            .sortedByDescending { scoreTrailerTitle(it.title) }
            .take(4)
    }

    private fun queryTvMazeEpisodes(
        title: String,
        releaseYear: String?
    ): Map<Pair<Int, Int>, Pair<String, String>> {
        val out = LinkedHashMap<Pair<Int, Int>, Pair<String, String>>()
        val variants = buildSearchQueryVariants(title).take(2)
        val clean = variants.firstOrNull()?.takeIf { it.length >= 2 } ?: return out
        runCatching {
            var matchedShowId = 0
            var bestScore = -1
            for (v in variants) {
                val rawSearch = ConnectivityRepository.getText(
                    "https://api.tvmaze.com/search/shows?q=${encodeUrl(v)}",
                    timeoutMs = 5500
                )
                if (!rawSearch.trimStart().startsWith("[")) continue
                val arr = JSONArray(rawSearch)
                for (i in 0 until minOf(8, arr.length())) {
                    val show = arr.optJSONObject(i)?.optJSONObject("show") ?: continue
                    val id = show.optInt("id", 0)
                    val sName = show.optString("name", "").trim()
                    if (id <= 0 || sName.isEmpty()) continue
                    val premieredYear = show.optString("premiered", "").take(4)
                    val sc = scoreSearchTitleMatch(sName, clean, releaseYear ?: premieredYear.takeIf { it.length == 4 })
                    if (sc > bestScore) {
                        bestScore = sc
                        matchedShowId = id
                    }
                }
                if (bestScore >= 6) break
            }
            if (matchedShowId <= 0 || bestScore < 5) return out
            val epRaw = ConnectivityRepository.getText(
                "https://api.tvmaze.com/shows/$matchedShowId/episodes",
                timeoutMs = 6000
            )
            if (!epRaw.trimStart().startsWith("[")) return out
            val epArr = JSONArray(epRaw)
            for (i in 0 until epArr.length()) {
                val ep = epArr.optJSONObject(i) ?: continue
                val sNum = ep.optInt("season", 1)
                val eNum = ep.optInt("number", 0)
                if (sNum !in 1..40 || eNum !in 1..250) continue
                val epTitle = ep.optString("name", "").trim().ifBlank { "Episode $eNum" }
                val label = "S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')} · $epTitle"
                out[sNum to eNum] = epTitle to label
            }
        }
        return out
    }

    private fun extractTotalEpisodesHint(text: String): Int? {
        val m = TOTAL_EPISODES_HINT_RE.matcher(text)
        var best = 0
        while (m.find()) {
            val n = m.group(1)?.toIntOrNull() ?: continue
            if (n in 2..120 && n > best) best = n
        }
        return best.takeIf { it > 0 }
    }

    suspend fun getSeriesEpisodes(
        movie: MovieCatalogItem,
        context: Context? = null
    ): SeriesEpisodesResult = withContext(Dispatchers.IO) {
        context?.let { ensureInitialized(it) }
        val cleanTitle = cleanSearchTitle(movie.name)
        var imdbId = movie.imdbId ?: movie.id.takeIf { it.startsWith("tt") }.orEmpty()
        var topicUrl = movie.topicUrl.orEmpty()
        var tbTopicUrl = ""
        val indexedEntry = findInLinkIndex(movie.id, imdbId, movie.name, movie.releaseYear)
        indexedEntry?.let { indexed ->
            if (imdbId.isBlank()) {
                imdbId = indexed.optString("i", "").takeIf { it.startsWith("tt") }.orEmpty()
            }
            indexed.optJSONObject("sourceTopics")?.let { st ->
                st.optString("tamilmv", "").takeIf { it.isNotBlank() }?.let { topicUrl = it }
                tbTopicUrl = st.optString("tamilblasters", "")
            }
            if (topicUrl.isEmpty()) topicUrl = indexed.optString("topicUrl", "")
        }
        if (imdbId.isBlank() && cleanTitle.length >= 2) {
            // Try fast IMDb suggestion lookup so live-scraped series also get official episode titles & season structure
            val variants = buildSearchQueryVariants(movie.name).take(2)
            for (v in variants) {
                val hits = queryImdbSuggestions(v)
                val matched = hits.firstOrNull { cand ->
                    cand.isSeries && scoreSearchTitleMatch(cand.name, cleanTitle, movie.releaseYear) >= 5
                } ?: hits.firstOrNull { cand ->
                    scoreSearchTitleMatch(cand.name, cleanTitle, movie.releaseYear) >= 8
                }
                if (matched != null && matched.id.startsWith("tt")) {
                    imdbId = matched.id
                    break
                }
            }
        }

        val seasons = LinkedHashSet<Int>()
        val episodeMetaMap = LinkedHashMap<Pair<Int, Int>, Pair<String, String>>() // (season, ep) -> (epTitle, label)

        // PHASE 1: Discover Total Episodes & Season Structure FIRST (Cinemeta + TVmaze fallback)
        if (imdbId.startsWith("tt")) {
            runCatching {
                val raw = ConnectivityRepository.getText(
                    "https://v3-cinemeta.strem.io/meta/series/${encodeUrl(imdbId)}.json",
                    timeoutMs = 7000
                )
                val videos = JSONObject(raw).optJSONObject("meta")?.optJSONArray("videos") ?: return@runCatching
                for (i in 0 until videos.length()) {
                    val v = videos.optJSONObject(i) ?: continue
                    val sNum = v.optInt("season", 1)
                    val eNum = v.optInt("episode", i + 1)
                    if (sNum !in 1..40 || eNum !in 1..250) continue
                    seasons.add(sNum)
                    val epTitle = v.optString("title", "").ifBlank { "Episode $eNum" }
                    val label = "S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')} · $epTitle"
                    episodeMetaMap[sNum to eNum] = epTitle to label
                }
            }
        }
        if (episodeMetaMap.isEmpty() && cleanTitle.length >= 2) {
            val tvMaze = queryTvMazeEpisodes(movie.name, movie.releaseYear)
            for ((key, pair) in tvMaze) {
                seasons.add(key.first)
                episodeMetaMap[key] = pair
            }
        }

        // PHASE 2: Find All Available Scraper Links Across Master Index + Live Websites
        val scrapedCandidates = mutableListOf<MovieStreamOption>()
        indexedEntry?.optJSONArray("streams")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val direct = s.optString("directUrl", "").trim()
                val pending = s.optString("pendingResolveUrl", "").trim()
                if (direct.isBlank() && pending.isBlank()) continue
                val rawTitle = s.optString("title", "${movie.name} Direct")
                val fname = s.optString("filename", "").takeIf { it.isNotBlank() }
                val q = s.optString("qualityLabel", extractQuality(rawTitle))
                val urlHint = sanitizeUrlPathForTag(direct.ifBlank { pending })
                val parsed = parseEpisodeTag("$rawTitle ${fname.orEmpty()} $urlHint")
                scrapedCandidates.add(
                    MovieStreamOption(
                        id = s.optString("id", "idx_ep_$i"),
                        title = rawTitle,
                        displayTitle = s.optString("displayTitle", "$q · Tamil"),
                        sourceAddon = s.optString("sourceAddon", "Master Index"),
                        providerName = s.optString("providerName", "Master Index"),
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        audioLabel = s.optString("audioLabel", "Tamil"),
                        sizeLabel = s.optString("sizeLabel", "").takeIf { it.isNotBlank() },
                        directUrl = direct.takeIf { it.startsWith("http") },
                        pendingResolveUrl = pending.takeIf { it.isNotBlank() },
                        needsResolve = direct.isBlank() && pending.isNotBlank(),
                        referer = s.optString("referer", "").takeIf { it.isNotBlank() },
                        filename = fname,
                        season = parsed?.season,
                        episode = parsed?.episodeStart?.takeIf { it > 0 },
                        episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                        attachmentTag = attachmentBadgeLabel(
                            isTorrentFile = false,
                            isGoogleDrive = "drive.google" in direct || "drive.google" in pending,
                            provider = s.optString("providerName", "Master Index"),
                            url = direct.ifBlank { pending }
                        )
                    )
                )
            }
        }

        val scraperCfg = context?.let { getScraperConfig(it) }
        coroutineScope {
            fun launchSeriesBounded(timeoutMs: Long = 16_000L, block: suspend () -> List<MovieStreamOption>) =
                async { withTimeoutOrNull(timeoutMs) { runCatching { block() }.getOrDefault(emptyList()) }.orEmpty() }

            val tasks = mutableListOf<kotlinx.coroutines.Deferred<List<MovieStreamOption>>>()
            if (topicUrl.isNotBlank()) {
                tasks += launchSeriesBounded(14_000L) {
                    val direct = scrapeDirectWebsiteTopic(topicUrl, movie.name, 0, 0, context)
                    if (direct.isNotEmpty() || !topicUrl.contains("tamilmv", true)) direct
                    else search1TamilMv(movie.name, movie.releaseYear, 0, 0, context, isSeries = true, isDubbed = movie.isDubbed)
                }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += launchSeriesBounded(12_000L) { scrapeDirectWebsiteTopic(tbTopicUrl, movie.name, 0, 0, context) }
            }
            if (!topicUrl.contains("tamilmv", true)) {
                tasks += launchSeriesBounded(14_000L) { search1TamilMv(movie.name, movie.releaseYear, 0, 0, context, isSeries = true, isDubbed = movie.isDubbed) }
            }
            if (!topicUrl.contains("tamilblasters", true) && tbTopicUrl.isBlank()) {
                tasks += launchSeriesBounded(13_000L) { search1TamilBlasters(movie.name, movie.releaseYear, 0, 0, context, isSeries = true) }
            }
            // Smart routing: Tamil Web Series -> Moviesda first; Dubbed Series -> isaiDub first
            tasks += launchSeriesBounded(16_000L) {
                searchMoviesdaOrIsaiDub(
                    title = movie.name,
                    season = 0,
                    episode = 0,
                    context = context,
                    isSeries = true,
                    isDubbed = movie.isDubbed,
                    year = movie.releaseYear
                )
            }
            tasks += launchSeriesBounded(11_000L) { searchNetMirror(movie.name, movie.releaseYear, 0, 0, context, isSeries = true) }
            if (scraperCfg != null && scraperCfg.sources.isNotEmpty()) {
                tasks += launchSeriesBounded(10_000L) { scrapeCustomConfigSources(scraperCfg, movie, 0, 0) }
            }
            scrapedCandidates.addAll(tasks.awaitAll().flatten())
        }

        // KuttyMovies fallback pass for series when primary sources yield no direct/host links
        val hasPrimaryDirectSeries = scrapedCandidates.any { !isTorrentOption(it) && (!it.directUrl.isNullOrBlank() || !it.pendingResolveUrl.isNullOrBlank()) }
        if (!hasPrimaryDirectSeries) {
            scrapedCandidates.addAll(
                runCatching {
                    searchKuttyMoviesForTitle(
                        title = movie.name,
                        year = movie.releaseYear,
                        season = 0,
                        episode = 0,
                        context = context,
                        isSeries = true,
                        isDubbed = movie.isDubbed,
                        allowDeepFallback = true
                    )
                }.getOrDefault(emptyList())
            )
        }

        val dedupedScraped = deduplicateAndSortStreams(scrapedCandidates)

        // PHASE 3: Complete Total Episode Range Discovery + Strict Line-by-Line Per-Episode Link Alignment
        val discoveredMaxEpPerSeason = LinkedHashMap<Int, Int>()
        val exactEpisodeBuckets = LinkedHashMap<Pair<Int, Int>, MutableList<MovieStreamOption>>()
        val rangeEpisodeBuckets = LinkedHashMap<Pair<Int, Int>, MutableList<MovieStreamOption>>()
        val seasonPackBuckets = LinkedHashMap<Int, MutableList<MovieStreamOption>>()

        // Record any season/total-episode hints already present on the catalog title or topic URL
        val titleParsed = parseEpisodeTag("${movie.name} ${sanitizeUrlPathForTag(topicUrl)}")
        if (titleParsed != null && titleParsed.season in 1..40) {
            seasons.add(titleParsed.season)
            val prev = discoveredMaxEpPerSeason[titleParsed.season] ?: 0
            discoveredMaxEpPerSeason[titleParsed.season] = maxOf(prev, titleParsed.episodeEnd.coerceAtMost(120))
        }
        extractTotalEpisodesHint(movie.name)?.let { hintCount ->
            val targetS = titleParsed?.season ?: extractTopicSeasonHint("${movie.name} $topicUrl") ?: 1
            seasons.add(targetS)
            discoveredMaxEpPerSeason[targetS] = maxOf(discoveredMaxEpPerSeason[targetS] ?: 0, hintCount)
        }

        for (st in dedupedScraped) {
            val urlHint = listOfNotNull(
                sanitizeUrlPathForTag(st.directUrl),
                sanitizeUrlPathForTag(st.pendingResolveUrl)
            ).joinToString(" ")
            val combinedText = "${st.title} ${st.filename.orEmpty()} $urlHint".trim()
            val parsed = parseEpisodeTag(combinedText, defaultSeason = st.season ?: 1)
            val sNum = (st.season ?: parsed?.season)?.takeIf { it in 1..40 }
            val epStart = (st.episode ?: parsed?.episodeStart ?: 0).takeIf { it in 1..250 } ?: 0
            val epEnd = (st.episodeEnd ?: parsed?.episodeEnd ?: epStart).coerceAtLeast(epStart)

            // Preserve normalized episode metadata onto the stream item so downstream sorting/filtering is exact
            val normalizedStream = if (sNum != null && (st.season != sNum || st.episode != epStart.takeIf { it > 0 } || (epStart > 0 && st.episodeEnd != epEnd))) {
                st.copy(
                    season = sNum,
                    episode = epStart.takeIf { it > 0 },
                    episodeEnd = if (epStart > 0 && epEnd > epStart) epEnd else null
                )
            } else st

            if (sNum != null && epStart > 0) {
                seasons.add(sNum)
                val maxEpHere = epEnd.coerceAtMost(120)
                discoveredMaxEpPerSeason[sNum] = maxOf(discoveredMaxEpPerSeason[sNum] ?: 0, maxEpHere)

                if (epEnd == epStart) {
                    // Exact single-episode link (strictly belongs ONLY to sNum, epStart)
                    exactEpisodeBuckets.getOrPut(sNum to epStart) { mutableListOf() }.add(normalizedStream)
                } else if ((epEnd - epStart) <= 12) {
                    // Small multi-episode range (covers epStart..epEnd)
                    for (eNum in epStart..epEnd) {
                        rangeEpisodeBuckets.getOrPut(sNum to eNum) { mutableListOf() }.add(normalizedStream)
                    }
                } else {
                    // Broad range (e.g. EP 01-68) belongs in Season Pack tier so single-episode links stay on top
                    seasonPackBuckets.getOrPut(sNum) { mutableListOf() }.add(normalizedStream)
                }
            } else if (sNum != null) {
                seasons.add(sNum)
                extractTotalEpisodesHint(combinedText)?.let { hintN ->
                    discoveredMaxEpPerSeason[sNum] = maxOf(discoveredMaxEpPerSeason[sNum] ?: 0, hintN)
                }
                seasonPackBuckets.getOrPut(sNum) { mutableListOf() }.add(normalizedStream)
            } else {
                val sm = SEASON_ONLY_RE.matcher(combinedText)
                if (sm.find()) {
                    val foundS = (sm.group(1) ?: sm.group(2))?.toIntOrNull()?.takeIf { it in 1..40 }
                    if (foundS != null) {
                        seasons.add(foundS)
                        extractTotalEpisodesHint(combinedText)?.let { hintN ->
                            discoveredMaxEpPerSeason[foundS] = maxOf(discoveredMaxEpPerSeason[foundS] ?: 0, hintN)
                        }
                        seasonPackBuckets.getOrPut(foundS) { mutableListOf() }.add(
                            normalizedStream.copy(season = foundS, episode = null, episodeEnd = null)
                        )
                    }
                }
            }
        }

        // Build contiguous 1..totalEpisodes slots for every season BEFORE merging links line-by-line
        val allEpKeys = LinkedHashSet<Pair<Int, Int>>()
        if (seasons.isEmpty() && episodeMetaMap.isEmpty()) {
            seasons.add(1)
        }
        for (sNum in seasons.sorted()) {
            val metaMax = episodeMetaMap.keys.filter { it.first == sNum }.maxOfOrNull { it.second } ?: 0
            val scrapedMax = discoveredMaxEpPerSeason[sNum] ?: 0
            var totalForSeason = maxOf(metaMax, scrapedMax).coerceAtMost(120)
            if (totalForSeason <= 0) {
                totalForSeason = 8
            }
            for (eNum in 1..totalForSeason) {
                allEpKeys.add(sNum to eNum)
            }
            // Include any official metadata episode keys beyond 120 if present
            episodeMetaMap.keys.filter { it.first == sNum }.forEach { allEpKeys.add(it) }
        }

        val episodeOptions = allEpKeys.sortedWith(compareBy({ it.first }, { it.second })).map { (sNum, eNum) ->
            seasons.add(sNum)
            val sPad = sNum.toString().padStart(2, '0')
            val ePad = eNum.toString().padStart(2, '0')
            val sCode = "S${sPad}E${ePad}"
            val metaPair = episodeMetaMap[sNum to eNum]
            val epTitle = metaPair?.first ?: "Episode $eNum"
            val label = metaPair?.second ?: "$sCode · Episode $eNum"

            val exactList = exactEpisodeBuckets[sNum to eNum].orEmpty()
            val rangeList = rangeEpisodeBuckets[sNum to eNum].orEmpty()
            val packList = seasonPackBuckets[sNum].orEmpty()
            // Strict per-episode alignment & merge: exact SxxExx first, tight range second, verified season pack fallback last
            val combinedStreams = deduplicateAndSortStreams(
                exactList + rangeList + packList,
                targetSeason = sNum,
                targetEpisode = eNum
            )
            val realStreams = combinedStreams.filter {
                !it.directUrl.isNullOrBlank() ||
                    !it.pendingResolveUrl.isNullOrBlank() ||
                    !it.infoHash.isNullOrBlank() ||
                    !it.magnetUri.isNullOrBlank() ||
                    !it.fallbackOpenUrl.isNullOrBlank()
            }
            val topStream = realStreams.firstOrNull() ?: MovieStreamOption(
                id = "ep_${movie.id}_${sNum}_$eNum",
                title = "${movie.name} $sCode",
                displayTitle = "$sCode · Tap to find links",
                sourceAddon = "Series Index",
                providerName = "Series Index",
                qualityLabel = "HD",
                qualityRank = 200,
                audioLabel = if (movie.hasTamilAudio) "Tamil / Multi" else "Original",
                season = sNum,
                episode = eNum
            )
            val hasDirect = realStreams.any { !isTorrentOption(it) }
            val hasTor = realStreams.any { isTorrentOption(it) }

            SeriesEpisodeOption(
                id = "${movie.id}:$sNum:$eNum",
                season = sNum,
                episode = eNum,
                label = label,
                episodeTitle = epTitle,
                sizeLabel = topStream.sizeLabel,
                qualityLabel = topStream.qualityLabel,
                audioLabel = topStream.audioLabel,
                stream = topStream,
                streams = realStreams,
                linkCount = realStreams.size,
                hasDirectStream = hasDirect,
                hasTorrent = hasTor,
                seasonLabel = formatSeasonLabel(sNum)
            )
        }

        val sortedSeasons = seasons.toList().sorted()
        val seasonInfos = sortedSeasons.map { sNum ->
            val epsInSeason = episodeOptions.filter { it.season == sNum }
            val readyCount = epsInSeason.count { it.linkCount > 0 }
            val hasPack = seasonPackBuckets[sNum]?.isNotEmpty() == true ||
                epsInSeason.any { ep -> ep.streams.any { (it.episodeEnd ?: 0) > (it.episode ?: 0) } }
            SeriesSeasonInfo(
                season = sNum,
                label = formatSeasonLabel(sNum),
                episodeCount = epsInSeason.size,
                readyLinksCount = readyCount,
                hasSeasonPack = hasPack
            )
        }

        SeriesEpisodesResult(
            seasonNumbers = sortedSeasons,
            seasonInfos = seasonInfos,
            episodes = episodeOptions,
            allStreams = dedupedScraped
        )
    }

    suspend fun getStreams(
        context: Context,
        movie: MovieCatalogItem,
        season: Int = 0,
        episode: Int = 0
    ): List<MovieStreamOption> = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val streams = mutableListOf<MovieStreamOption>()
        val imdbId = movie.imdbId ?: movie.id.takeIf { it.startsWith("tt") }.orEmpty()
        val isSeriesRequest = movie.isSeries || season > 0
        var topicUrl = movie.topicUrl.orEmpty()
        var tbTopicUrl = ""

        findInLinkIndex(movie.id, imdbId, movie.name, movie.releaseYear)?.let { indexed ->
            indexed.optJSONObject("sourceTopics")?.let { st ->
                st.optString("tamilmv", "").takeIf { it.isNotBlank() }?.let { topicUrl = it }
                tbTopicUrl = st.optString("tamilblasters", "")
            }
            if (topicUrl.isEmpty()) topicUrl = indexed.optString("topicUrl", "")
            indexed.optJSONArray("streams")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val direct = s.optString("directUrl", "").trim()
                    val pending = s.optString("pendingResolveUrl", "").trim()
                    val title = s.optString("title", "${movie.name} Direct")
                    if (season > 0 && episode > 0 && episodeMatchScore(title, season, episode) < 0) continue
                    val q = s.optString("qualityLabel", extractQuality(title))
                    val fname = s.optString("filename", "").takeIf { it.isNotBlank() }
                    val parsed = parseEpisodeTag("$title ${fname.orEmpty()}")
                    streams.add(
                        MovieStreamOption(
                            id = s.optString("id", "idx_$i"),
                            title = title,
                            displayTitle = s.optString("displayTitle", "$q · Tamil"),
                            sourceAddon = s.optString("sourceAddon", "Master Index"),
                            providerName = s.optString("providerName", "Master Index"),
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            audioLabel = s.optString("audioLabel", "Tamil"),
                            sizeLabel = s.optString("sizeLabel", "").takeIf { it.isNotBlank() },
                            directUrl = direct.takeIf { it.startsWith("http") },
                            pendingResolveUrl = pending.takeIf { it.isNotBlank() },
                            needsResolve = direct.isBlank() && pending.isNotBlank(),
                            referer = s.optString("referer", "").takeIf { it.isNotBlank() },
                            infoHash = s.optString("infoHash", "").takeIf { it.isNotBlank() },
                            filename = fname,
                            season = parsed?.season,
                            episode = parsed?.episodeStart?.takeIf { it > 0 },
                            episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 }
                        )
                    )
                }
            }
        }

        val scraperCfg = getScraperConfig(context)
        val liveChunks = coroutineScope {
            fun launchBounded(timeoutMs: Long, block: suspend () -> List<MovieStreamOption>) =
                async { withTimeoutOrNull(timeoutMs) { runCatching { block() }.getOrDefault(emptyList()) }.orEmpty() }

            val tasks = mutableListOf<kotlinx.coroutines.Deferred<List<MovieStreamOption>>>()
            if (imdbId.isNotEmpty()) {
                val stremioId = if (isSeriesRequest && season > 0 && episode > 0) "$imdbId:$season:$episode" else imdbId
                val stremioType = if (isSeriesRequest) "series" else "movie"
                tasks += launchBounded(6_500L) { queryStremioAddon("MediaFusion", "https://mediafusion.elfhosted.com/stream/$stremioType/${encodeUrl(stremioId)}.json") }
                tasks += launchBounded(6_500L) { queryStremioAddon("Torrentio", "https://torrentio.strem.fun/stream/$stremioType/${encodeUrl(stremioId)}.json") }
            }
            if (topicUrl.isNotBlank()) {
                tasks += launchBounded(12_000L) {
                    val direct = scrapeDirectWebsiteTopic(topicUrl, movie.name, season, episode, context)
                    if (direct.isNotEmpty() || !topicUrl.contains("tamilmv", true)) direct
                    else search1TamilMv(movie.name, movie.releaseYear, season, episode, context, isSeries = isSeriesRequest, isDubbed = movie.isDubbed)
                }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += launchBounded(10_500L) { scrapeDirectWebsiteTopic(tbTopicUrl, movie.name, season, episode, context) }
            }
            if (!topicUrl.contains("tamilmv", true)) {
                tasks += launchBounded(12_000L) { search1TamilMv(movie.name, movie.releaseYear, season, episode, context, isSeries = isSeriesRequest, isDubbed = movie.isDubbed) }
            }
            if (!topicUrl.contains("tamilblasters", true) && tbTopicUrl.isBlank()) {
                tasks += launchBounded(11_500L) { search1TamilBlasters(movie.name, movie.releaseYear, season, episode, context, isSeries = isSeriesRequest) }
            }
            // Smart source routing: run Moviesda & isaiDub in parallel and extract all multi-server links
            tasks += launchBounded(18_000L) {
                searchMoviesdaOrIsaiDub(
                    title = movie.name,
                    season = season,
                    episode = episode,
                    context = context,
                    isSeries = isSeriesRequest,
                    isDubbed = movie.isDubbed,
                    year = movie.releaseYear
                )
            }
            // Fast KuttyMovies direct lookup runs in parallel for 1080p HD & all multi-server mirrors
            tasks += launchBounded(14_000L) {
                searchKuttyMoviesForTitle(
                    title = movie.name,
                    year = movie.releaseYear,
                    season = season,
                    episode = episode,
                    context = context,
                    isSeries = isSeriesRequest,
                    isDubbed = movie.isDubbed,
                    allowDeepFallback = false
                )
            }
            tasks += launchBounded(9_500L) { searchNetMirror(movie.name, movie.releaseYear, season, episode, context, isSeries = isSeriesRequest) }
            if (scraperCfg.sources.isNotEmpty()) {
                tasks += launchBounded(9_000L) { scrapeCustomConfigSources(scraperCfg, movie, season, episode) }
            }
            tasks.awaitAll().flatten()
        }
        streams.addAll(liveChunks)

        // Guaranteed KuttyMovies deep fallback (Yearly Collections + A-Z Letter Index + Pagination + Search Discovery) when primary sources return no playable non-torrent links
        val hasDirectPlayable = streams.any { !isTorrentOption(it) && (!it.directUrl.isNullOrBlank() || !it.pendingResolveUrl.isNullOrBlank()) }
        if (!hasDirectPlayable) {
            val fallbackKutty = withTimeoutOrNull(12_000L) {
                runCatching {
                    searchKuttyMoviesForTitle(
                        title = movie.name,
                        year = movie.releaseYear,
                        season = season,
                        episode = episode,
                        context = context,
                        isSeries = isSeriesRequest,
                        isDubbed = movie.isDubbed,
                        allowDeepFallback = true
                    )
                }.getOrDefault(emptyList())
            }.orEmpty()
            streams.addAll(fallbackKutty)
        }

        deduplicateAndSortStreams(streams, targetSeason = season, targetEpisode = episode)
    }

    private fun formatSeasonLabel(season: Int): String = when {
        season <= 0 -> "Specials"
        else -> "Season $season"
    }

    private fun isTorrentOption(st: MovieStreamOption): Boolean =
        st.isTorrentFile ||
            !st.infoHash.isNullOrBlank() ||
            !st.magnetUri.isNullOrBlank() ||
            isTorrentUrl(st.pendingResolveUrl) ||
            isTorrentUrl(st.directUrl)

    private fun attachmentBadgeLabel(
        isTorrentFile: Boolean,
        isGoogleDrive: Boolean,
        provider: String,
        url: String?
    ): String {
        val low = url.orEmpty().lowercase(Locale.US)
        return when {
            low.startsWith("magnet:") -> "Magnet Link"
            isTorrentFile || ".torrent" in low || "attachment.php" in low -> ".torrent Attachment"
            isGoogleDrive -> "GDrive Link"
            "netmirror" in provider.lowercase(Locale.US) && (".m3u8" in low || "/hls/" in low) -> "NetMirror HLS"
            ".m3u8" in low -> "HLS Stream"
            else -> "Direct Link"
        }
    }

    private fun canonicalizeDedupUrl(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val trimmed = raw.trim()
        return runCatching {
            val u = URI.create(trimmed.replace(" ", "%20"))
            val scheme = u.scheme?.lowercase(Locale.US).orEmpty()
            val host = u.host?.lowercase(Locale.US).orEmpty().removePrefix("www.")
            val path = (u.rawPath ?: "").trimEnd('/')
            val filteredQuery = u.rawQuery
                ?.split('&')
                ?.filter { pair ->
                    val k = pair.substringBefore('=').lowercase(Locale.US)
                    k.isNotEmpty() && !k.startsWith("utm_") && k !in setOf("fbclid", "gclid", "ref")
                }
                ?.sorted()
                ?.joinToString("&")
                .orEmpty()
            if (scheme.isNotEmpty() && host.isNotEmpty()) {
                "$scheme://$host$path${if (filteredQuery.isNotEmpty()) "?$filteredQuery" else ""}"
            } else trimmed.lowercase(Locale.US).trimEnd('/')
        }.getOrDefault(trimmed.lowercase(Locale.US).trimEnd('/'))
    }

    private fun sanitizeUrlPathForTag(url: String?): String {
        if (url.isNullOrBlank()) return ""
        return runCatching {
            val path = URI.create(ConnectivityRepository.sanitizeUrl(url)).rawPath.orEmpty()
            path.replace('/', ' ').replace("%20", " ")
        }.getOrDefault("")
    }

    fun alignStreamsForEpisode(
        streams: List<MovieStreamOption>,
        season: Int,
        episode: Int
    ): List<MovieStreamOption> = deduplicateAndSortStreams(streams, targetSeason = season, targetEpisode = episode)

    private fun alignEpisodeScore(
        st: MovieStreamOption,
        targetSeason: Int,
        targetEpisode: Int
    ): Int {
        if (targetSeason <= 0 || targetEpisode <= 0) return 0
        val urlHint = listOfNotNull(
            sanitizeUrlPathForTag(st.directUrl),
            sanitizeUrlPathForTag(st.pendingResolveUrl)
        ).joinToString(" ")
        val text = "${st.title} ${st.filename.orEmpty()} $urlHint".trim()

        if (st.season != null) {
            if (st.season != targetSeason) return -5
            val ep1 = st.episode
            val ep2 = st.episodeEnd
            return when {
                ep1 != null && ep1 == targetEpisode && (ep2 == null || ep2 == targetEpisode) -> 10
                ep1 != null && ep2 != null && targetEpisode in ep1..ep2 ->
                    if ((ep2 - ep1) <= 4) 5 else 2
                ep1 == null -> {
                    // Explicit season-level stream (e.g. Season Pack)
                    val fromText = episodeMatchScore(text, targetSeason, targetEpisode, defaultSeason = st.season)
                    if (fromText < 0) fromText else maxOf(2, fromText)
                }
                else -> -4
            }
        }

        val parsed = parseEpisodeTag(text)
        if (parsed != null) {
            if (parsed.season != targetSeason && parsed.hasExplicitSeason) return -5
            return when {
                parsed.episodeStart == parsed.episodeEnd ->
                    if (parsed.episodeStart == targetEpisode) (if (parsed.hasExplicitSeason) 10 else 8) else -4
                targetEpisode in parsed.episodeStart..parsed.episodeEnd ->
                    if ((parsed.episodeEnd - parsed.episodeStart) <= 4) 5 else 2
                else -> -4
            }
        }

        val sm = SEASON_ONLY_RE.matcher(text)
        if (sm.find()) {
            val foundSeason = (sm.group(1) ?: sm.group(2))?.toIntOrNull()
            if (foundSeason != null && foundSeason != targetSeason) return -4
            return 2 // Season Pack fallback for targetSeason
        }

        // Strict exclusion: untagged streams (no season/episode marker) must not pollute individual episode rows
        return -1
    }

    private fun deduplicateAndSortStreams(
        streams: List<MovieStreamOption>,
        targetSeason: Int = 0,
        targetEpisode: Int = 0
    ): List<MovieStreamOption> {
        val seen = HashSet<String>()
        val episodeFiltered = streams.filter { st ->
            if (targetSeason > 0 && targetEpisode > 0) {
                alignEpisodeScore(st, targetSeason, targetEpisode) > 0
            } else true
        }
        // Enforce 1080p primary target and 720p-only fallback: drop explicit <720p (480p/360p/240p) streams whenever any >=720p or HD stream exists
        val nonTorrentStreams = episodeFiltered.filter { !isTorrentOption(it) }
        val hasHdOrBetter = nonTorrentStreams.any { !isSub720pQualityLabel(it.qualityLabel) }
        val qualityFiltered = if (hasHdOrBetter) {
            episodeFiltered.filter { st -> isTorrentOption(st) || !isSub720pQualityLabel(st.qualityLabel) }
        } else {
            episodeFiltered
        }

        return qualityFiltered
            .sortedWith(
                compareByDescending<MovieStreamOption> { st ->
                    if (targetSeason > 0 && targetEpisode > 0) {
                        alignEpisodeScore(st, targetSeason, targetEpisode)
                    } else 0
                }
                    .thenByDescending { if (streamPriorityTier(it) >= 3) 1 else 0 }
                    .thenByDescending { it.qualityRank }
                    .thenByDescending { streamPriorityTier(it) }
                    .thenByDescending { it.isTamilOrDual }
                    .thenByDescending { it.seeders }
            )
            .filter { st ->
                val canonDirect = canonicalizeDedupUrl(st.directUrl)
                val canonPending = canonicalizeDedupUrl(st.pendingResolveUrl)
                val dedupKey = when {
                    canonDirect.isNotEmpty() -> "d:$canonDirect"
                    canonPending.isNotEmpty() -> "p:$canonPending"
                    !st.infoHash.isNullOrBlank() -> "h:${st.infoHash.lowercase(Locale.US)}"
                    !st.magnetUri.isNullOrBlank() -> "m:${st.magnetUri.take(80).lowercase(Locale.US)}"
                    else -> "t:${st.title.lowercase(Locale.US)}|${st.qualityLabel}"
                }
                seen.add(dedupKey)
            }
    }

    private fun isTorrentUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val low = url.lowercase(Locale.US)
        return low.startsWith("magnet:") ||
            ".torrent" in low ||
            "attachment.php" in low ||
            "applications/core/interface/file" in low
    }

    private fun streamPriorityTier(st: MovieStreamOption): Int = when {
        !st.isTorrentFile && !st.directUrl.isNullOrBlank() && !isTorrentUrl(st.directUrl) -> 4
        !st.isTorrentFile && !st.pendingResolveUrl.isNullOrBlank() && !isTorrentUrl(st.pendingResolveUrl) -> 3
        st.isTorrentFile || !st.infoHash.isNullOrBlank() || !st.magnetUri.isNullOrBlank() || isTorrentUrl(st.pendingResolveUrl) -> 1
        else -> 0
    }

    private fun candidateOriginsFor(source: String): List<String> {
        val list = mutableListOf<String>()
        activeMirrors[source]?.takeIf { it.startsWith("http") }?.let { list.add(it.trimEnd('/')) }
        when (source) {
            "tamilmv" -> {
                TAMILMV_TLDS.forEach { list.add("https://www.1tamilmv.$it") }
                TAMILMV_TLDS.take(12).forEach { list.add("https://1tamilmv.$it") }
            }
            "tamilblasters" -> {
                list.add("https://www.tamilblasters.store")
                list.add("https://www.1tamilblasters.shop")
                list.add("https://www.1tamilblasters.pro")
                TAMILBLASTERS_TLDS.forEach { list.add("https://www.1tamilblasters.$it") }
                TAMILBLASTERS_TLDS.take(10).forEach { list.add("https://www.tamilblasters.$it") }
            }
            "netmirror" -> list.addAll(NETMIRROR_CANDIDATES)
            "moviesda" -> list.addAll(MOVIESDA_CANDIDATES)
            "isaidub" -> list.addAll(ISAIDUB_CANDIDATES)
            "kuttymovies" -> list.addAll(KUTTYMOVIES_CANDIDATES)
            else -> DEFAULT_MIRRORS[source]?.let { list.add(it) }
        }
        return list.distinct()
    }

    private fun isCloudflareChallengeHtml(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        val low = html.lowercase(Locale.US)
        return ("just a moment" in low ||
            "cf-browser-verification" in low ||
            "checking your browser" in low ||
            "attention required!" in low ||
            "enable javascript and cookies to continue" in low) && html.length < 55_000
    }

    private fun isDomainWorkingHtml(html: String?): Boolean {
        if (html.isNullOrBlank() || html.length < 350) return false
        val low = html.lowercase(Locale.US)
        if ("domain for sale" in low || "buy this domain" in low || "sedoparking" in low ||
            "this domain is parked" in low || "godaddy.com/forsale" in low || "hugedomains.com" in low ||
            "choto.click" in low || "tartoto" in low || "slot gacor" in low || "judionline" in low ||
            "<title>loading...</title>" in low || "<title>page not working" in low ||
            "<title>downloads unavailable" in low ||
            (html.length < 950 && ("window.location" in low || "location.replace" in low)) ||
            (("error 1016" in low || "error 1020" in low || "origin dns error" in low) && html.length < 15_000)
        ) return false
        return !isCloudflareChallengeHtml(html)
    }

    private fun extractMovedMirrorOrigin(source: String, html: String): String? {
        val pattern = when (source) {
            "tamilmv" -> Pattern.compile("https?://(?:www\\.)?1tamilmv\\.[a-z0-9]{2,10}", Pattern.CASE_INSENSITIVE)
            "tamilblasters" -> Pattern.compile("https?://(?:www\\.)?(?:1)?tamilblasters\\.[a-z0-9]{2,10}", Pattern.CASE_INSENSITIVE)
            "netmirror" -> Pattern.compile("https?://(?:www\\.)?(?:netmirror|netfree2?|net20|net22|net50|net51)\\.[a-z0-9]{2,10}", Pattern.CASE_INSENSITIVE)
            else -> return null
        }
        val m = pattern.matcher(html)
        while (m.find()) {
            val found = m.group(0)?.trimEnd('/') ?: continue
            if (ConnectivityRepository.isPublicHttpUrl(found)) return found
        }
        return null
    }

    private fun recordWorkingMirror(source: String, origin: String, via: String, context: Context? = null): String {
        val clean = origin.trimEnd('/')
        resolvedOriginCache[source] = clean to System.currentTimeMillis()
        if (activeMirrors[source] != clean) {
            activeMirrors[source] = clean
            mirrorVerifiedAt[source] = System.currentTimeMillis()
            mirrorVia[source] = via
            context?.let { persistMirrors(it) }
        } else {
            mirrorVerifiedAt[source] = System.currentTimeMillis()
        }
        return clean
    }

    private suspend fun resolveWorkingMirrorOrigin(
        source: String,
        context: Context? = null,
        forceRefresh: Boolean = false
    ): String? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            resolvedOriginCache[source]?.let { (cached, ts) ->
                if (now - ts < ORIGIN_CACHE_TTL_MS && cached.startsWith("http")) return cached
            }
        }
        val candidates = candidateOriginsFor(source)
        if (candidates.isEmpty()) return null

        val firstOrigin = candidates.first()
        val firstHtml = fetchHtmlSmart("$firstOrigin/", "$firstOrigin/", 5200, allowWebView = true)
        if (isDomainWorkingHtml(firstHtml)) {
            if ("domain moved" in firstHtml!!.lowercase(Locale.US) || "new domain" in firstHtml.lowercase(Locale.US)) {
                val moved = extractMovedMirrorOrigin(source, firstHtml)
                if (moved != null && moved != firstOrigin) {
                    val movedHtml = fetchHtmlSmart("$moved/", "$moved/", 5200, allowWebView = true)
                    if (isDomainWorkingHtml(movedHtml)) {
                        return recordWorkingMirror(source, moved, "moved-link", context)
                    }
                }
            }
            return recordWorkingMirror(source, firstOrigin, "probe", context)
        }

        val cfCandidates = mutableListOf<String>()
        for (batch in candidates.drop(1).chunked(6)) {
            val batchResults = coroutineScope {
                batch.map { origin ->
                    async {
                        var html: String? = null
                        var maybeCf = false
                        try {
                            html = ConnectivityRepository.getText(
                                "$origin/",
                                mapOf("Referer" to "$origin/"),
                                3200
                            )
                        } catch (e: java.io.IOException) {
                            val m = e.message.orEmpty()
                            maybeCf = m.startsWith("HTTP 403") || m.startsWith("HTTP 429") || m.startsWith("HTTP 503")
                        } catch (_: Throwable) {
                        }
                        if (isCloudflareChallengeHtml(html)) maybeCf = true
                        Triple(origin, html, maybeCf)
                    }
                }.awaitAll()
            }
            val winner = batchResults.firstOrNull { isDomainWorkingHtml(it.second) }
            if (winner != null) {
                return recordWorkingMirror(source, winner.first, "auto-failover", context)
            }
            batchResults.filter { it.third }.forEach { cfCandidates.add(it.first) }
        }

        val wvTargets = cfCandidates.take(2)
        for (origin in wvTargets) {
            if (WebViewStreamResolver.isInCooldown()) break
            val html = fetchHtmlSmart("$origin/", "$origin/", 8500, allowWebView = true)
            if (isDomainWorkingHtml(html)) {
                return recordWorkingMirror(source, origin, "webview-cf", context)
            }
        }
        return null
    }

    private suspend fun fetchHtmlSmart(
        url: String,
        referer: String? = null,
        timeoutMs: Int = 6500,
        userAgent: String? = null,
        allowWebView: Boolean = true
    ): String? {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return null
        getCachedHtml(url)?.let { return it }
        if (isUrlInMissCache(url)) return null

        val origin = extractOrigin(url).orEmpty()
        val hdrs = LinkedHashMap<String, String>()
        if (!referer.isNullOrBlank()) {
            hdrs["Referer"] = referer
            ConnectivityRepository.deriveOrigin(referer)?.let { hdrs["Origin"] = it }
        }
        if (!userAgent.isNullOrBlank()) hdrs["User-Agent"] = userAgent
        ConnectivityRepository.getMergedCookieHeader(url, referer)?.let { hdrs["Cookie"] = it }

        var direct: String? = null
        var httpChallengeCode = false
        var isHardNotFound = false
        val startedAt = System.currentTimeMillis()
        try {
            direct = ConnectivityRepository.getText(url, hdrs, timeoutMs)
        } catch (e: java.io.IOException) {
            val msg = e.message.orEmpty()
            httpChallengeCode = msg.startsWith("HTTP 403") || msg.startsWith("HTTP 429") || msg.startsWith("HTTP 503")
            isHardNotFound = msg.startsWith("HTTP 404") || msg.startsWith("HTTP 410")
        } catch (_: Throwable) {
        }
        val elapsedMs = System.currentTimeMillis() - startedAt

        if (isDomainWorkingHtml(direct)) {
            if (origin.isNotEmpty()) recordMirrorOutcome(origin, success = true, latencyMs = elapsedMs)
            putCachedHtml(url, direct!!)
            return direct
        }
        if (isHardNotFound) {
            markUrlMiss(url)
            return null
        }

        val shouldUseWebView = allowWebView && (
            httpChallengeCode ||
                (direct != null && (direct.length < 350 || isCloudflareChallengeHtml(direct)))
            )
        if (shouldUseWebView) {
            val appCtx = ConnectivityRepository.getAppContextOrNull()
            if (appCtx != null) {
                val wv = WebViewStreamResolver.fetchRenderedHtml(
                    context = appCtx,
                    url = url,
                    referer = referer,
                    timeoutMs = timeoutMs.coerceIn(7500, 12500).toLong()
                )
                val wvHtml = wv?.html
                if (isDomainWorkingHtml(wvHtml)) {
                    if (origin.isNotEmpty()) recordMirrorOutcome(origin, success = true, latencyMs = System.currentTimeMillis() - startedAt)
                    putCachedHtml(url, wvHtml!!)
                    return wvHtml
                }
            }
        }
        val fallback = direct?.takeIf { it.length >= 350 && !isCloudflareChallengeHtml(it) }
        if (fallback == null) {
            if (origin.isNotEmpty() && !httpChallengeCode) recordMirrorOutcome(origin, success = false, latencyMs = elapsedMs)
            if (direct == null) markUrlMiss(url)
        } else {
            putCachedHtml(url, fallback)
        }
        return fallback
    }

    private suspend fun fetchWithMirrorFailover(
        source: String,
        pathSuffix: String,
        context: Context? = null,
        timeoutMs: Int = 5500,
        allowWebViewOnBackup: Boolean = true
    ): Pair<String, String>? {
        val rawCandidates = candidateOriginsFor(source).toMutableList()
        if (rawCandidates.isEmpty()) return null
        val suffix = if (pathSuffix.startsWith("/")) pathSuffix else "/$pathSuffix"

        val cachedOrigin = resolvedOriginCache[source]?.takeIf { (_, ts) ->
            System.currentTimeMillis() - ts < ORIGIN_CACHE_TTL_MS
        }?.first

        // Rank mirrors dynamically using live health score & latency, keeping recently verified mirror on top
        val candidates = rawCandidates
            .sortedByDescending { origin ->
                var s = mirrorHealthScore(origin)
                if (origin == cachedOrigin) s += 500.0
                s
            }
            .toMutableList()

        // 1. Try top healthy / cached origin first (with WebView CF fallback enabled)
        val firstOrigin = candidates.first()
        val firstHtml = fetchHtmlSmart(
            url = "$firstOrigin$suffix",
            referer = "$firstOrigin/",
            timeoutMs = timeoutMs,
            allowWebView = true
        )
        if (isDomainWorkingHtml(firstHtml)) {
            return recordWorkingMirror(source, firstOrigin, "probe", context) to firstHtml!!
        }

        // 2. Resolve working root origin first if current origin failed, then fetch target suffix on it
        val resolvedRoot = resolveWorkingMirrorOrigin(source, context, forceRefresh = true)
        if (resolvedRoot != null && resolvedRoot != firstOrigin) {
            val rootSuffixHtml = fetchHtmlSmart(
                url = "$resolvedRoot$suffix",
                referer = "$resolvedRoot/",
                timeoutMs = timeoutMs,
                allowWebView = allowWebViewOnBackup
            )
            if (isDomainWorkingHtml(rootSuffixHtml)) {
                return recordWorkingMirror(source, resolvedRoot, "auto-failover", context) to rootSuffixHtml!!
            }
        }

        // 3. Direct parallel suffix probe across healthy backup candidates (skip cooled-down dead origins)
        val cfCandidates = mutableListOf<String>()
        val probeTimeout = minOf(timeoutMs, 3800)
        val healthyBackups = candidates.drop(1).filter { !isMirrorInCooldown(it) }.ifEmpty { candidates.drop(1) }
        for (batch in healthyBackups.take(12).chunked(4)) {
            val batchResults = coroutineScope {
                batch.map { origin ->
                    async {
                        val targetUrl = "$origin$suffix"
                        val t0 = System.currentTimeMillis()
                        var html: String? = null
                        var maybeCf = false
                        var hard404 = false
                        try {
                            html = ConnectivityRepository.getText(
                                targetUrl,
                                mapOf("Referer" to "$origin/"),
                                probeTimeout
                            )
                        } catch (e: java.io.IOException) {
                            val m = e.message.orEmpty()
                            maybeCf = m.startsWith("HTTP 403") || m.startsWith("HTTP 429") || m.startsWith("HTTP 503")
                            hard404 = m.startsWith("HTTP 404") || m.startsWith("HTTP 410")
                        } catch (_: Throwable) {
                        }
                        val dt = System.currentTimeMillis() - t0
                        if (isDomainWorkingHtml(html)) {
                            recordMirrorOutcome(origin, success = true, latencyMs = dt)
                            putCachedHtml(targetUrl, html!!)
                        } else if (!maybeCf && !hard404) {
                            recordMirrorOutcome(origin, success = false, latencyMs = dt)
                        }
                        if (isCloudflareChallengeHtml(html)) maybeCf = true
                        Triple(origin, html, maybeCf)
                    }
                }.awaitAll()
            }
            val winner = batchResults.firstOrNull { isDomainWorkingHtml(it.second) }
            if (winner != null) {
                return recordWorkingMirror(source, winner.first, "auto-failover", context) to winner.second!!
            }
            batchResults.filter { it.third }.forEach { cfCandidates.add(it.first) }
        }

        // 4. Fallback: try WebView CF challenge bypass on live Cloudflare-gated mirrors
        if (allowWebViewOnBackup && cfCandidates.isNotEmpty() && !WebViewStreamResolver.isInCooldown()) {
            val wvTargets = cfCandidates.take(1)
            for (origin in wvTargets) {
                val html = fetchHtmlSmart(
                    url = "$origin$suffix",
                    referer = "$origin/",
                    timeoutMs = maxOf(timeoutMs, 8000),
                    allowWebView = true
                )
                if (isDomainWorkingHtml(html)) {
                    return recordWorkingMirror(source, origin, "webview-cf", context) to html!!
                }
            }
        }
        return null
    }

    private fun cleanSearchTitle(title: String): String =
        title.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?<=\\b[A-Za-z])\\.(?=[A-Za-z]\\b)"), "")
            .replace(Regex("(?i)\\b(tamil|dubbed|hd|hq|1080p|720p|480p|360p|2160p|4k|uhd|web-?dl|webrip|hdrip|bluray|dvdrip|predvd|camrip|esub|hdtv|hevc|x264|x265|ddp?5\\.1|aac|full\\s*movie|watch\\s*online|movie\\s*download)\\b"), " ")
            .replace(Regex("['’]"), "")
            .replace(Regex("[._|:/-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title.trim() }

    private fun buildSearchQueryVariants(rawTitle: String): List<String> {
        val out = LinkedHashSet<String>()
        val fullClean = cleanSearchTitle(rawTitle)
        if (fullClean.isNotEmpty()) out.add(fullClean)

        val noArticle = fullClean.replace(Regex("(?i)^(?:the|a|an)\\s+"), "").trim()
        if (noArticle.length >= 2 && !noArticle.equals(fullClean, true)) out.add(noArticle)

        val splitIdx = Regex("[:|–]|\\s-\\s").find(rawTitle)?.range?.first
        if (splitIdx != null && splitIdx > 2) {
            val core = cleanSearchTitle(rawTitle.substring(0, splitIdx))
            if (core.length >= 2) out.add(core)
        }
        val strippedPart = fullClean
            .replace(Regex("(?i)\\s+(?:part|pt|chapter|chap|vol|volume)\\s*[-.:]?\\s*(?:\\d+|i{1,3}|iv|v)\\b.*$"), "")
            .trim()
        if (strippedPart.length >= 3) out.add(strippedPart)

        val sigWords = fullClean.split(Regex("\\s+"))
            .filter { it.length >= 2 && it.lowercase(Locale.US) !in setOf("the", "of", "and", "in", "on", "to", "a", "an") }
        if (sigWords.size >= 3) {
            val twoWords = "${sigWords[0]} ${sigWords[1]}"
            if (twoWords.length >= 5) out.add(twoWords)
        }
        return out.toList().ifEmpty { listOf(rawTitle.trim()) }
    }

    private fun normalizeRomanAndSymbols(s: String): String =
        s.lowercase(Locale.US)
            .replace("&", " and ")
            .replace(Regex("['’]"), "")
            .replace(Regex("\\b(part|chapter|chap|vol|volume|season)\\s+i\\b"), "$1 1")
            .replace(Regex("\\bii\\b"), "2")
            .replace(Regex("\\biii\\b"), "3")
            .replace(Regex("\\biv\\b"), "4")
            .replace(Regex("\\bvi\\b"), "6")
            .replace(Regex("\\bvii\\b"), "7")
            .replace(Regex("\\bviii\\b"), "8")

    private fun phoneticNormalize(raw: String): String {
        val base = normalizeRomanAndSymbols(raw).replace(Regex("[^a-z0-9]"), "")
        if (base.isEmpty()) return ""
        val mapped = base
            .replace("ph", "f")
            .replace("zh", "l")
            .replace("sh", "s")
            .replace("th", "t")
            .replace("dh", "d")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("ch", "c")
            .replace("aa", "a")
            .replace("ee", "i")
            .replace("ii", "i")
            .replace("oo", "u")
            .replace("uu", "u")
            .replace("ae", "e")
            .replace("ai", "e")
            .replace("au", "o")
            .replace("ou", "o")
            .replace("w", "v")
            .replace("q", "k")
            .replace("z", "s")
            .replace("y", "i")
        return mapped.replace(Regex("([a-z])\\1+"), "$1")
    }

    private fun bigramDice(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val aBi = ArrayList<String>(a.length - 1)
        for (i in 0 until a.length - 1) aBi.add(a.substring(i, i + 2))
        val bBi = ArrayList<String>(b.length - 1)
        for (i in 0 until b.length - 1) bBi.add(b.substring(i, i + 2))
        val bRemaining = bBi.toMutableList()
        var intersection = 0
        for (bg in aBi) {
            val idx = bRemaining.indexOf(bg)
            if (idx >= 0) {
                intersection++
                bRemaining.removeAt(idx)
            }
        }
        return (2.0 * intersection) / (aBi.size + bBi.size).toDouble()
    }

    private fun scoreSearchTitleMatch(candidateText: String, targetTitle: String, year: String?): Int {
        val normCand = normalizeTitle(candidateText)
        val normTarget = normalizeTitle(targetTitle)
        if (normTarget.isEmpty() || normCand.isEmpty()) return -1
        val lowCand = normalizeRomanAndSymbols(candidateText).replace(Regex("[._-]+"), " ")
        val candTokens = lowCand.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }
        val hasYearBonus = cleanYr != null && cleanYr in candidateText

        // Guard short 1..3 char titles ("3", "I", "96", "24", "Leo") using strict word tokens so "24" doesn't match "240p"
        if (normTarget.length == 1) {
            val tok = normTarget
            return if (tok in candTokens && hasYearBonus) 7 else -1
        }
        if (normTarget.length <= 3) {
            val exactTok = normTarget in candTokens || phoneticNormalize(normTarget) in candTokens.map { phoneticNormalize(it) }
            if (!exactTok) return -1
            return if (hasYearBonus) 11 else 7
        }

        val phonCand = phoneticNormalize(candidateText)
        val phonTarget = phoneticNormalize(targetTitle)
        var score = 0
        if (normCand.contains(normTarget)) {
            score += 10
        } else if (phonTarget.length >= 4 && phonCand.contains(phonTarget)) {
            score += 8
        } else {
            val stopSet = setOf("the", "a", "an", "of", "in", "on", "to", "and")
            val rawWords = normalizeRomanAndSymbols(targetTitle)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 || (it.length == 1 && it[0].isDigit()) }
            val words = rawWords.filter { it !in stopSet }.ifEmpty { rawWords }
            if (words.isEmpty()) return -1
            val candPhons = candTokens.map { phoneticNormalize(it) }.filter { it.isNotEmpty() }
            val hits = words.count { w ->
                val pw = phoneticNormalize(w)
                w in candTokens ||
                    (w.length >= 3 && w in normCand) ||
                    (pw.length >= 3 && pw in phonCand) ||
                    (pw.length >= 4 && candPhons.any { cp -> cp.length >= 4 && bigramDice(pw, cp) >= 0.76 })
            }
            if (hits == words.size) score += 7
            else if (words.size >= 2 && hits * 10 >= words.size * 6) score += 5
            else if (words.size == 1 && hits == 1) score += 6
            else return -1
        }
        if (hasYearBonus) score += 3
        return score
    }

    private fun queryStremioAddon(addonName: String, url: String): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        runCatching {
            val raw = ConnectivityRepository.getText(url, timeoutMs = 6500)
            val arr = JSONObject(raw).optJSONArray("streams") ?: return out
            for (i in 0 until arr.length()) {
                val st = arr.optJSONObject(i) ?: continue
                val title = st.optString("title", st.optString("description", ""))
                val name = st.optString("name", addonName)
                val direct = st.optString("url", "")
                val hash = st.optString("infoHash", "")
                if (direct.isEmpty() && hash.isEmpty()) continue
                val q = extractQuality("$title $name")
                val isTa = isTamilStream("$title $name")
                val isPlayableDirect = direct.contains(".mp4") || direct.contains(".m3u8")
                out.add(
                    MovieStreamOption(
                        id = "${addonName.lowercase(Locale.US)}_${i}_${Math.abs((title + direct + hash).hashCode())}",
                        title = title.ifBlank { name },
                        displayTitle = "$q · ${if (isTa) "Tamil / Multi" else "Original"}",
                        sourceAddon = addonName,
                        providerName = addonName,
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        audioLabel = if (isTa) "Tamil" else "Original",
                        isTamilOrDual = isTa,
                        isPureTamil = isTa,
                        isMultiAudio = "dual" in title.lowercase(Locale.US) || "multi" in title.lowercase(Locale.US),
                        directUrl = if (isPlayableDirect) direct else null,
                        pendingResolveUrl = if (!isPlayableDirect && direct.isNotEmpty()) direct else null,
                        needsResolve = !isPlayableDirect && direct.isNotEmpty(),
                        infoHash = hash.takeIf { it.isNotEmpty() },
                        fileIdx = if (st.has("fileIdx")) st.optInt("fileIdx") else null
                    )
                )
            }
        }
        return out
    }

    private fun extractTopicSeasonHint(topicTitle: String): Int? {
        if (topicTitle.isBlank()) return null
        val foundSeasons = LinkedHashSet<Int>()
        val sm = SEASON_ONLY_RE.matcher(topicTitle)
        while (sm.find()) {
            (sm.group(1) ?: sm.group(2))?.toIntOrNull()?.takeIf { it in 1..40 }?.let { foundSeasons.add(it) }
        }
        val sxe = SXXEXX_RE.matcher(topicTitle)
        while (sxe.find()) {
            sxe.group(1)?.toIntOrNull()?.takeIf { it in 1..40 }?.let { foundSeasons.add(it) }
        }
        val sw = SEASON_EP_WORDS_RE.matcher(topicTitle)
        while (sw.find()) {
            sw.group(1)?.toIntOrNull()?.takeIf { it in 1..40 }?.let { foundSeasons.add(it) }
        }
        return if (foundSeasons.size == 1) foundSeasons.first() else null
    }

    private fun extractLocalSegmentText(el: org.jsoup.nodes.Element): String {
        val anchorText = el.text().replace(Regex("\\s+"), " ").trim()
        val attrTitle = el.attr("title").ifBlank { el.attr("download") }.replace(Regex("\\s+"), " ").trim()

        val parts = ArrayList<String>()
        var prev = el.previousSibling()
        var steps = 0
        while (prev != null && steps < 6) {
            when (prev) {
                is org.jsoup.nodes.TextNode -> {
                    val t = prev.text().trim()
                    if (t.isNotEmpty()) parts.add(0, t)
                }
                is org.jsoup.nodes.Element -> {
                    val tag = prev.tagName().lowercase(Locale.US)
                    if (tag == "br" || tag == "p" || tag == "div" || tag == "li" || tag == "tr" || tag.startsWith("h")) break
                    val t = prev.text().trim()
                    if (t.isNotEmpty()) parts.add(0, t)
                }
            }
            prev = prev.previousSibling()
            steps++
        }
        val prefix = parts.joinToString(" ").replace(Regex("\\s+"), " ").trim().takeLast(140)

        val nextParts = ArrayList<String>()
        var next = el.nextSibling()
        steps = 0
        while (next != null && steps < 4) {
            when (next) {
                is org.jsoup.nodes.TextNode -> {
                    val t = next.text().trim()
                    if (t.isNotEmpty()) nextParts.add(t)
                }
                is org.jsoup.nodes.Element -> {
                    val tag = next.tagName().lowercase(Locale.US)
                    if (tag == "br" || tag == "p" || tag == "div" || tag == "li" || tag == "tr" || tag.startsWith("h")) break
                    val t = next.text().trim()
                    if (t.isNotEmpty()) nextParts.add(t)
                }
            }
            next = next.nextSibling()
            steps++
        }
        val suffix = nextParts.joinToString(" ").replace(Regex("\\s+"), " ").trim().take(120)

        val attachBoxText = el.closest("li, tr, .ipsAttachLink_block, .ipsType_richText > div")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim()?.take(180).orEmpty()

        val localCombined = listOf(prefix, anchorText, attrTitle, suffix)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val lowAnchor = anchorText.lowercase(Locale.US)
        val genericAnchor = anchorText.length < 6 ||
            lowAnchor in setOf("download", "click here", "here", "link", "mirror", "watch", "play", "server", "magnet", "torrent")
        return when {
            localCombined.length >= 10 -> localCombined
            genericAnchor && attachBoxText.isNotBlank() -> "$attachBoxText $anchorText".trim()
            else -> anchorText.ifBlank { attachBoxText }
        }
    }

    private suspend fun scrapeForumTopicLinks(
        rawTopicUrl: String,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val srcKey = if ("tamilblasters" in rawTopicUrl.lowercase(Locale.US)) "tamilblasters" else "tamilmv"
        val effectiveUrl = rewriteUrlToActiveMirror(srcKey, rawTopicUrl)
        var usedUrl = effectiveUrl
        var html = fetchHtmlSmart(effectiveUrl, extractOrigin(effectiveUrl)?.let { "$it/" }, 7000, allowWebView = true).orEmpty()

        // Failover to backup TLDs if the cached mirror topic failed
        if (!isDomainWorkingHtml(html)) {
            val uri = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(rawTopicUrl)) }.getOrNull()
            val suffix = if (uri != null) "${uri.rawPath ?: "/"}${uri.rawQuery?.let { "?$it" }.orEmpty()}" else null
            if (!suffix.isNullOrBlank()) {
                val backup = fetchWithMirrorFailover(srcKey, suffix, context, timeoutMs = 5500, allowWebViewOnBackup = true)
                if (backup != null) {
                    usedUrl = "${backup.first}$suffix"
                    html = backup.second
                }
            }
        }
        if (html.length < 300) return out

        val directOut = mutableListOf<MovieStreamOption>()
        val torrentOut = mutableListOf<MovieStreamOption>()
        runCatching {
            val doc = Jsoup.parse(html, usedUrl)
            val topicHeading = doc.selectFirst("h1.ipsType_pageTitle, h1.entry-title, h1, title")
                ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val topicSeasonHint = extractTopicSeasonHint("$topicHeading $usedUrl")
            val defaultSeason = topicSeasonHint ?: 1
            // Isolate post body cleanly so WordPress related posts, tags, categories, and comments don't leak into links
            val scope = doc.select("article .cPost_contentWrap, div[data-role=commentContent], div.ipsSpoiler_contents, .ipsType_richText")
                .ifEmpty { doc.select(".entry-content, .post-content, .td-post-content, .single-content, .post_content") }
                .ifEmpty { doc.select("article") }
                .ifEmpty { doc.select("body") }
            scope.select(
                ".sharedaddy, .jp-relatedposts, .yarpp-related, .related-posts, .related_posts, " +
                    ".post-tags, .tags-links, .cat-links, .entry-meta, .entry-footer, " +
                    ".post-navigation, .nav-links, #comments, .comments-area, nav, aside, footer, " +
                    ".author-box, .ipsPageHeader, .ipsBreadcrumb"
            ).remove()

            val provider = if ("tamilblasters" in usedUrl) "1TamilBlasters" else "1TamilMV"
            val seen = LinkedHashSet<String>()
            val seenHashes = LinkedHashSet<String>()

            fun isForumRedirectEndpoint(lowUrl: String): Boolean =
                "/go/" in lowUrl || "/link/" in lowUrl || "/redirect/" in lowUrl ||
                    "?url=" in lowUrl || "?link=" in lowUrl || "?go=" in lowUrl ||
                    "dl.php" in lowUrl || "getlink" in lowUrl

            fun isNonVideoNoiseText(lowSignal: String): Boolean =
                "trailer" in lowSignal || "teaser" in lowSignal || "sample" in lowSignal ||
                    "how to download" in lowSignal || "join telegram" in lowSignal ||
                    "report broken" in lowSignal || "dmca" in lowSignal || "subtitle" in lowSignal

            // 1. Scan all anchors, IPS attachments, magnet links, and embedded iframes/video sources
            for (el in scope.select("a[href], a.ipsAttachLink[href], [data-href], [data-url], [data-link], a[data-scrambled-url], iframe[src], iframe[data-src], video source[src], video[src]")) {
                var rawHref = (
                    if (el.hasAttr("data-scrambled-url")) {
                        val b64 = el.attr("data-scrambled-url").trim()
                        runCatching {
                            var padded = b64.replace('-', '+').replace('_', '/')
                            while (padded.length % 4 != 0) padded += "="
                            String(java.util.Base64.getDecoder().decode(padded), java.nio.charset.StandardCharsets.UTF_8).trim()
                        }.getOrDefault("")
                    } else ""
                    ).ifBlank {
                        el.absUrl("href")
                            .ifBlank { el.attr("href") }
                            .ifBlank { el.absUrl("data-href") }
                            .ifBlank { el.absUrl("data-url") }
                            .ifBlank { el.absUrl("data-link") }
                            .ifBlank { el.absUrl("src") }
                            .ifBlank { el.absUrl("data-src") }
                    }.trim()
                if (rawHref.isEmpty()) continue
                val contextText = extractLocalSegmentText(el)
                val combinedCtx = "$contextText ${sanitizeUrlPathForTag(rawHref)}".trim()
                val parsedTag = parseEpisodeTag(combinedCtx, defaultSeason = defaultSeason)
                val itemSeason = parsedTag?.season
                    ?: SEASON_ONLY_RE.matcher(combinedCtx).let { sm ->
                        if (sm.find()) (sm.group(1) ?: sm.group(2))?.toIntOrNull() else null
                    }
                    ?: topicSeasonHint
                val itemEpStart = parsedTag?.episodeStart?.takeIf { it > 0 }
                val itemEpEnd = parsedTag?.episodeEnd?.takeIf { it > 0 }

                if (rawHref.startsWith("magnet:", ignoreCase = true)) {
                    val hm = MAGNET_HASH_RE.matcher(rawHref)
                    if (hm.find()) {
                        val hash = hm.group(1)?.lowercase(Locale.US).orEmpty()
                        if (hash.isNotEmpty() && seenHashes.add(hash)) {
                            if (season > 0 && episode > 0 && episodeMatchScore(combinedCtx, season, episode, defaultSeason) < 0) continue
                            val q = extractQuality("$contextText $rawHref")
                            val sz = SIZE_RE.matcher(contextText).let { if (it.find()) it.group(1)?.uppercase(Locale.US) else null }
                            val epLabel = when {
                                itemSeason != null && itemEpStart != null && (itemEpEnd ?: itemEpStart) > itemEpStart ->
                                    "S${itemSeason.toString().padStart(2, '0')} E${itemEpStart.toString().padStart(2, '0')}-${itemEpEnd.toString().padStart(2, '0')} Pack"
                                itemSeason != null && itemEpStart != null ->
                                    "S${itemSeason.toString().padStart(2, '0')}E${itemEpStart.toString().padStart(2, '0')}"
                                itemSeason != null -> "S${itemSeason.toString().padStart(2, '0')} Pack"
                                else -> null
                            }
                            torrentOut.add(
                                MovieStreamOption(
                                    id = "${provider.lowercase(Locale.US)}_mag_${hash.take(10)}",
                                    title = contextText.ifBlank { "$provider · $q Magnet" },
                                    displayTitle = listOfNotNull(epLabel, q, "Magnet Link").joinToString(" · "),
                                    sourceAddon = "$provider Magnet",
                                    providerName = "$provider · Magnet",
                                    qualityLabel = q,
                                    qualityRank = qualityRank(q),
                                    sizeLabel = sz,
                                    infoHash = hash,
                                    magnetUri = rawHref,
                                    isTorrentFile = true,
                                    referer = usedUrl,
                                    season = itemSeason,
                                    episode = itemEpStart,
                                    episodeEnd = itemEpEnd,
                                    attachmentTag = "Magnet Link"
                                )
                            )
                        }
                    }
                    continue
                }

                if (!ConnectivityRepository.isPublicHttpUrl(rawHref)) continue
                if (!isTorrentUrl(rawHref.lowercase(Locale.US))) {
                    StreamExtractor.unwrapRedirectUrlParams(rawHref)?.let { unwrapped ->
                        if (ConnectivityRepository.isPublicHttpUrl(unwrapped)) rawHref = unwrapped
                    }
                }
                val lower = rawHref.lowercase(Locale.US)
                val host = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(rawHref)).host?.lowercase(Locale.US) }.getOrNull() ?: continue
                val isAttachmentTorrent = isTorrentUrl(lower)
                if (!isAttachmentTorrent) {
                    val isForumHost = "tamilmv." in host || "tamilblasters." in host
                    if (isForumHost && !isForumRedirectEndpoint(lower)) continue
                    if (!isForumHost && IGNORED_TOPIC_HOSTS.any { it in host }) continue
                    if (UNSTREAMABLE_OR_DEAD_HOSTS.any { it in host }) continue
                }
                if (Regex(".*\\.(jpg|jpeg|png|gif|webp|svg|ico|css|js|srt|vtt|ass|sub|zip|rar|7z|exe|apk|pdf|txt|nfo)(?:[?#]|$).*").matches(lower)) continue
                if (isNonVideoNoiseText("$contextText $lower".lowercase(Locale.US))) continue
                if (!seen.add(rawHref)) continue

                val isGDrive = "drive.google.com" in host || "drive.usercontent.google.com" in host
                val isDirectHost = isGDrive || KNOWN_DIRECT_HOSTS.any { it in host }
                val isWrapper = KNOWN_WRAPPER_HOSTS.any { it in host } || isNonDirectWrapperUrl(rawHref)
                val signal = "$contextText $lower".lowercase(Locale.US)
                val clsLow = el.className().lowercase(Locale.US)
                val isIframeEmbed = el.tagName().equals("iframe", true) || el.tagName().equals("video", true) || el.tagName().equals("source", true)
                val mentionsDirect = isAttachmentTorrent || isIframeEmbed ||
                    "player" in clsLow || "download" in clsLow || "player" in signal ||
                    "drive" in signal || "direct" in signal || "download" in signal ||
                    "watch" in signal || "online" in signal || "stream" in signal ||
                    "ep" in signal || "s0" in signal || "1080p" in signal || "720p" in signal ||
                    "480p" in signal || "4k" in signal || "hdrip" in signal || "web-dl" in signal ||
                    SIZE_RE.matcher(contextText).find()
                if (!isDirectHost && !isWrapper && !mentionsDirect && !isTrueDirectVideoUrl(rawHref)) continue

                if (season > 0 && episode > 0 && episodeMatchScore(combinedCtx, season, episode, defaultSeason) < 0) continue

                val q = extractQuality("$contextText $lower")
                val sz = SIZE_RE.matcher(contextText).let { if (it.find()) it.group(1)?.uppercase(Locale.US) else null }
                val epLabel = when {
                    itemSeason != null && itemEpStart != null && (itemEpEnd ?: itemEpStart) > itemEpStart ->
                        "S${itemSeason.toString().padStart(2, '0')} E${itemEpStart.toString().padStart(2, '0')}-${itemEpEnd.toString().padStart(2, '0')} Pack"
                    itemSeason != null && itemEpStart != null ->
                        "S${itemSeason.toString().padStart(2, '0')}E${itemEpStart.toString().padStart(2, '0')}"
                    itemSeason != null -> "S${itemSeason.toString().padStart(2, '0')} Pack"
                    else -> null
                }

                if (isAttachmentTorrent) {
                    torrentOut.add(
                        MovieStreamOption(
                            id = "${provider.lowercase(Locale.US)}_tor_${Math.abs(rawHref.hashCode())}",
                            title = contextText.ifBlank { "$provider · $q Torrent" },
                            displayTitle = listOfNotNull(epLabel, q, ".torrent Attachment").joinToString(" · "),
                            sourceAddon = "$provider Torrent",
                            providerName = "$provider · Torrent",
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            sizeLabel = sz,
                            pendingResolveUrl = rawHref,
                            needsResolve = false,
                            isTorrentFile = true,
                            referer = usedUrl,
                            season = itemSeason,
                            episode = itemEpStart,
                            episodeEnd = itemEpEnd,
                            attachmentTag = ".torrent Attachment"
                        )
                    )
                } else {
                    val directVideo = if (isTrueDirectVideoUrl(rawHref)) rawHref else null
                    val badge = if (directVideo == null && isWrapper) inferHostDisplayName(rawHref, contextText)
                    else attachmentBadgeLabel(false, isGDrive, provider, rawHref)
                    directOut.add(
                        MovieStreamOption(
                            id = "${provider.lowercase(Locale.US)}_${Math.abs(rawHref.hashCode())}",
                            title = contextText.ifBlank { "$provider · $q Direct" },
                            displayTitle = listOfNotNull(epLabel, q, badge).joinToString(" · "),
                            sourceAddon = "$provider Direct",
                            providerName = if (isGDrive) "$provider · Google Drive" else "$provider · Direct",
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            sizeLabel = sz,
                            directUrl = directVideo,
                            pendingResolveUrl = if (directVideo == null) rawHref else null,
                            needsResolve = directVideo == null,
                            isGoogleDrive = isGDrive,
                            isMultiHopAdLink = isWrapper,
                            referer = usedUrl,
                            season = itemSeason,
                            episode = itemEpStart,
                            episodeEnd = itemEpEnd,
                            attachmentTag = badge
                        )
                    )
                }
            }

            // 2. Scan plaintext unlinked URLs for direct hosts / video links inside TamilMV/TB posts
            val rawText = scope.text()
            val plainUrlRe = Pattern.compile("https?://[^\\s<>\"'\\)]+", Pattern.CASE_INSENSITIVE)
            val pm = plainUrlRe.matcher(rawText)
            var extraPlainCount = 0
            while (pm.find() && extraPlainCount < 16) {
                var cand = pm.group(0)?.trimEnd('.', ',', ';', ']') ?: continue
                if (!ConnectivityRepository.isPublicHttpUrl(cand)) continue
                StreamExtractor.unwrapRedirectUrlParams(cand)?.let { unwrapped ->
                    if (ConnectivityRepository.isPublicHttpUrl(unwrapped)) cand = unwrapped
                }
                val lowC = cand.lowercase(Locale.US)
                if (isTorrentUrl(lowC)) continue
                val cHost = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(cand)).host?.lowercase(Locale.US) }.getOrNull() ?: continue
                if (IGNORED_TOPIC_HOSTS.any { it in cHost } || UNSTREAMABLE_OR_DEAD_HOSTS.any { it in cHost }) continue
                val isUsefulDirect = VIDEO_EXTRACT_RE.matcher(cand).find() ||
                    "drive.google.com" in cHost ||
                    KNOWN_DIRECT_HOSTS.any { it in cHost } ||
                    KNOWN_WRAPPER_HOSTS.any { it in cHost }
                if (!isUsefulDirect || !seen.add(cand)) continue
                extraPlainCount++
                val isDirect = isTrueDirectVideoUrl(cand)
                val isGDrive = "drive.google.com" in cHost || "drive.usercontent.google.com" in cHost
                val q = extractQuality(cand)
                val badge = if (!isDirect && (KNOWN_WRAPPER_HOSTS.any { it in cHost } || isNonDirectWrapperUrl(cand))) {
                    inferHostDisplayName(cand, cand)
                } else {
                    attachmentBadgeLabel(false, isGDrive, provider, cand)
                }
                directOut.add(
                    MovieStreamOption(
                        id = "${provider.lowercase(Locale.US)}_txt_${Math.abs(cand.hashCode())}",
                        title = "$provider · $q Direct",
                        displayTitle = listOfNotNull(topicSeasonHint?.let { "S${it.toString().padStart(2, '0')}" }, q, badge).joinToString(" · "),
                        sourceAddon = "$provider Direct",
                        providerName = if (isGDrive) "$provider · Google Drive" else "$provider · Direct",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = if (isDirect) cand else null,
                        pendingResolveUrl = if (!isDirect) cand else null,
                        needsResolve = !isDirect,
                        isGoogleDrive = isGDrive,
                        isMultiHopAdLink = KNOWN_WRAPPER_HOSTS.any { it in cHost } || isNonDirectWrapperUrl(cand),
                        referer = usedUrl,
                        season = topicSeasonHint,
                        attachmentTag = badge
                    )
                )
            }

            // 3. Catch plaintext magnet hashes embedded outside <a> tags
            val rawMag = MAGNET_HASH_RE.matcher(rawText)
            while (rawMag.find() && seenHashes.size < 12) {
                val hash = rawMag.group(1)?.lowercase(Locale.US).orEmpty()
                if (hash.isNotEmpty() && seenHashes.add(hash)) {
                    torrentOut.add(
                        MovieStreamOption(
                            id = "${provider.lowercase(Locale.US)}_mag_${hash.take(10)}",
                            title = topicHeading.ifBlank { "$provider · Magnet" },
                            displayTitle = listOfNotNull(topicSeasonHint?.let { "S${it.toString().padStart(2, '0')} Pack" }, "HD", "Magnet Link").joinToString(" · "),
                            sourceAddon = "$provider Magnet",
                            providerName = "$provider · Magnet",
                            qualityLabel = "HD",
                            qualityRank = 180,
                            infoHash = hash,
                            isTorrentFile = true,
                            referer = usedUrl,
                            season = topicSeasonHint,
                            attachmentTag = "Magnet Link"
                        )
                    )
                }
            }
        }

        // 4. Fast parallel liveness & playability pre-check on direct/wrapper HTTP links (prioritizing 1080p first, then 720p):
        val verifiedDirectOut = mutableListOf<MovieStreamOption>()
        val verifiedAliveScore = HashMap<String, Int>()
        if (directOut.isNotEmpty()) {
            val hasHdCandidates = directOut.any { !isSub720pQualityLabel(it.qualityLabel) }
            val filteredDirect = if (hasHdCandidates) directOut.filter { !isSub720pQualityLabel(it.qualityLabel) } else directOut
            val sortedCandidates = filteredDirect.sortedByDescending { st ->
                val hostBoost = when {
                    !st.directUrl.isNullOrBlank() -> 150
                    "streamcash" in st.pendingResolveUrl.orEmpty().lowercase(Locale.US) -> 120
                    KNOWN_DIRECT_HOSTS.any { h -> st.pendingResolveUrl.orEmpty().lowercase(Locale.US).contains(h) } -> 100
                    else -> 40
                }
                st.qualityRank * 10 + hostBoost
            }
            val toProbe = sortedCandidates.take(14)
            val rest = sortedCandidates.drop(14)
            val precheckMap = withTimeoutOrNull(4_400L) {
                coroutineScope {
                    toProbe.map { st ->
                        async {
                            val target = st.directUrl ?: st.pendingResolveUrl.orEmpty()
                            val res = runCatching { StreamExtractor.fastPrecheckLink(target, st.referer) }.getOrNull()
                            st.id to res
                        }
                    }.awaitAll().toMap()
                }
            }.orEmpty()

            for (st in toProbe) {
                val res = precheckMap[st.id]
                if (res?.isDead == true) {
                    // Drop confirmed dead/deleted/404/503-unavailable links so they are never shown
                    continue
                }
                val promotedMedia = res?.directMediaUrl?.takeIf { ConnectivityRepository.isPublicHttpUrl(it) && !isNonDirectWrapperUrl(it) }
                if (promotedMedia != null) {
                    val mLow = promotedMedia.lowercase(Locale.US)
                    val newBadge = if (".m3u8" in mLow || "/hls/" in mLow) "Verified HLS" else "Verified Direct"
                    verifiedAliveScore[st.id] = 300
                    verifiedDirectOut.add(
                        st.copy(
                            directUrl = promotedMedia,
                            pendingResolveUrl = null,
                            needsResolve = false,
                            referer = res.referer ?: st.referer,
                            filename = res.filename ?: st.filename,
                            sizeLabel = st.sizeLabel ?: res.sizeLabel,
                            attachmentTag = newBadge,
                            displayTitle = st.displayTitle.replace(st.attachmentTag ?: "Direct Link", newBadge)
                        )
                    )
                } else {
                    if (res?.isVerifiedAlive == true) {
                        verifiedAliveScore[st.id] = 150
                    }
                    verifiedDirectOut.add(st)
                }
            }
            verifiedDirectOut.addAll(rest)
        }

        // Return 1080p FIRST, then 720p/HD fallback, prioritizing verified/direct within each quality tier
        return verifiedDirectOut.sortedByDescending {
            it.qualityRank * 1000 + streamPriorityTier(it) * 100 + (verifiedAliveScore[it.id] ?: 0)
        } + torrentOut.sortedByDescending { it.qualityRank }
    }

    private suspend fun search1TamilMv(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null,
        isSeries: Boolean = false,
        isDubbed: Boolean = false
    ): List<MovieStreamOption> {
        val variants = buildSearchQueryVariants(title).take(3)
        val clean = variants.first()
        val normTarget = normalizeTitle(clean)
        if (normTarget.isEmpty()) return emptyList()

        val seriesMode = isSeries || season > 0
        val cachedTopics = getDiscoveredTopicPages("tamilmv", normTarget, year)
        if (cachedTopics.isNotEmpty()) {
            val cachedOut = mutableListOf<MovieStreamOption>()
            for ((_, tUrl) in cachedTopics.take(if (seriesMode && season == 0) 6 else 4)) {
                cachedOut.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
                if (cachedOut.size >= (if (seriesMode && season == 0) 120 else 24)) break
            }
            if (cachedOut.isNotEmpty()) return cachedOut
        }

        val origin = resolveWorkingMirrorOrigin("tamilmv", context)
            ?: fetchWithMirrorFailover("tamilmv", SiteRouteMap.TAMILMV_TAMIL_ROOT, context, timeoutMs = 5200, allowWebViewOnBackup = true)?.first
            ?: return emptyList()

        val enc = encodeUrl(clean)
        val primarySearchPath = "/index.php?/search/&q=$enc&quick=1&type=forums_topic&search_in=titles&sortby=newest"
        val primarySections = if (seriesMode) {
            listOfNotNull(
                SiteRouteMap.TAMILMV_WEB_SERIES,
                SiteRouteMap.TAMILMV_TELUGU_WEB_SERIES,
                SiteRouteMap.TAMILMV_HINDI_WEB_SERIES,
                if (isDubbed) SiteRouteMap.TAMILMV_HOLLYWOOD_MULTI else SiteRouteMap.TAMILMV_TAMIL_ROOT
            )
        } else {
            listOfNotNull(
                if (isDubbed) SiteRouteMap.TAMILMV_HOLLYWOOD_MULTI else SiteRouteMap.TAMILMV_TAMIL_WEB_HD,
                SiteRouteMap.TAMILMV_TAMIL_HD_RIPS,
                SiteRouteMap.TAMILMV_TAMIL_PREDVD,
                SiteRouteMap.TAMILMV_WATCH_ONLINE,
                SiteRouteMap.TAMILMV_TAMIL_ROOT,
                if (!isDubbed) SiteRouteMap.TAMILMV_HOLLYWOOD_MULTI else null
            )
        }
        val secondarySections = if (seriesMode) {
            listOf("${SiteRouteMap.TAMILMV_WEB_SERIES}page/2/", "/")
        } else {
            listOfNotNull(
                SiteRouteMap.TAMILMV_TELUGU_DUBBED,
                SiteRouteMap.TAMILMV_MALAYALAM_DUBBED,
                SiteRouteMap.TAMILMV_HINDI_DUBBED,
                "${SiteRouteMap.TAMILMV_TAMIL_WEB_HD}page/2/",
                "${SiteRouteMap.TAMILMV_TAMIL_HD_RIPS}page/2/",
                "${SiteRouteMap.TAMILMV_HOLLYWOOD_MULTI}page/2/",
                "/"
            )
        }

        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()
        var hitFloodControl = false

        fun parseForumListHtml(pageUrl: String, html: String) {
            val lowHtml = html.lowercase(Locale.US)
            if ("please wait" in lowHtml && "before attempting another search" in lowHtml) {
                hitFloodControl = true
                return
            }
            val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return
            val anchors = doc.select("li.ipsDataItem h4 a[href], h2 a[href], h3 a[href], a[href*=/topic/], a[href]")
            for (a in anchors) {
                val href = a.absUrl("href").trim()
                val text = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
                if (text.isEmpty() || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                if ("forums/topic/" !in lowHref && "index.php?/topic/" !in lowHref) continue
                if (!seenUrls.add(href)) continue
                var sc = maxOf(
                    scoreSearchTitleMatch(text, clean, year),
                    variants.maxOfOrNull { scoreSearchTitleMatch(text, it, year) } ?: -1,
                    scoreSearchTitleMatch(sanitizeUrlPathForTag(href), clean, year)
                )
                if (sc >= 4) {
                    if (seriesMode && SERIES_MARKER_RE.matcher(text).find()) sc += 2
                    if (season > 0) {
                        val hint = extractTopicSeasonHint(text)
                        if (hint == season) sc += 4
                        else if (hint != null && hint != season) sc -= 3
                    }
                    topicCandidates.add(sc to href)
                }
            }
        }

        // Phase 1: Run ONLY 1 IPS4 title search + primary forum sections concurrently so we never self-trigger IPS4 flood control
        coroutineScope {
            val batch = (listOf(primarySearchPath) + primarySections).take(6)
            val htmls = batch.map { path ->
                async {
                    val u = "$origin$path"
                    u to fetchHtmlSmart(u, "$origin/", timeoutMs = 5200, allowWebView = true)
                }
            }.awaitAll()
            for ((u, h) in htmls) {
                if (!h.isNullOrBlank()) parseForumListHtml(u, h)
            }
        }

        // Phase 2: If still empty, browse regional/page-2 forums + DuckDuckGo site:1tamilmv + fallback query variant (only if not flood-limited)
        if (topicCandidates.isEmpty()) {
            val altVariant = variants.drop(1).firstOrNull()
            val phase2Paths = secondarySections.toMutableList()
            if (!hitFloodControl && altVariant != null) {
                phase2Paths.add(0, "/index.php?/search/&q=${encodeUrl(altVariant)}&quick=1&type=forums_topic&search_in=titles")
            }
            coroutineScope {
                val ddgTask = async { searchSiteViaDuckDuckGo("tamilmv", clean, year, listOf("1tamilmv.de", "1tamilmv")) }
                for (chunk in phase2Paths.chunked(4)) {
                    if (topicCandidates.size >= 4) break
                    val resList = chunk.map { path ->
                        async {
                            val u = "$origin$path"
                            u to fetchHtmlSmart(u, "$origin/", timeoutMs = 4500, allowWebView = false)
                        }
                    }.awaitAll()
                    for ((u, h) in resList) {
                        if (!h.isNullOrBlank()) parseForumListHtml(u, h)
                    }
                }
                if (topicCandidates.isEmpty()) {
                    for ((_, u) in ddgTask.await()) {
                        val lowU = u.lowercase(Locale.US)
                        if (("forums/topic/" in lowU || "index.php?/topic/" in lowU) && seenUrls.add(u)) {
                            topicCandidates.add(6 to u)
                        }
                    }
                } else {
                    ddgTask.cancel()
                }
            }
        }

        val sortedPairs = topicCandidates.sortedByDescending { it.first }
        if (sortedPairs.isEmpty()) return emptyList()
        putDiscoveredTopicPages("tamilmv", normTarget, year, sortedPairs.map { clean to it.second })
        val topTopics = sortedPairs.take(if (seriesMode && season == 0) 6 else 4).map { it.second }
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= (if (seriesMode && season == 0) 120 else 24)) break
        }
        return out
    }

    private suspend fun search1TamilBlasters(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null,
        isSeries: Boolean = false
    ): List<MovieStreamOption> {
        val variants = buildSearchQueryVariants(title).take(3)
        val clean = variants.first()
        val normTarget = normalizeTitle(clean)
        if (normTarget.isEmpty()) return emptyList()
        val seriesMode = isSeries || season > 0

        val cachedTopics = getDiscoveredTopicPages("tamilblasters", normTarget, year)
        if (cachedTopics.isNotEmpty()) {
            val cachedOut = mutableListOf<MovieStreamOption>()
            for ((_, tUrl) in cachedTopics.take(if (seriesMode && season == 0) 4 else 3)) {
                cachedOut.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
                if (cachedOut.size >= (if (seriesMode && season == 0) 30 else 15)) break
            }
            if (cachedOut.isNotEmpty()) return cachedOut
        }

        val origin = resolveWorkingMirrorOrigin("tamilblasters", context)
            ?: fetchWithMirrorFailover("tamilblasters", "/", context, timeoutMs = 5200, allowWebViewOnBackup = true)?.first
            ?: return emptyList()
        val originHost = runCatching { URI.create(origin).host?.lowercase(Locale.US) }.getOrNull().orEmpty()

        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()

        fun considerCandidate(text: String, rawHref: String) {
            val href = rawHref.substringBefore('#').trim()
            if (text.isEmpty() || !ConnectivityRepository.isPublicHttpUrl(href)) return
            val lowHref = href.lowercase(Locale.US)
            val candHost = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(href)).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            if ("tamilblasters" !in candHost && (originHost.isEmpty() || candHost != originHost)) return
            if (lowHref.trimEnd('/') == origin.trimEnd('/').lowercase(Locale.US)) return
            if ("/category/" in lowHref || "/tag/" in lowHref || "/page/" in lowHref || "?s=" in lowHref ||
                "/author/" in lowHref || "/wp-content/" in lowHref || "/wp-admin/" in lowHref ||
                "/wp-login" in lowHref || "/feed" in lowHref || "/privacy" in lowHref ||
                "/dmca" in lowHref || "/contact" in lowHref || "/terms" in lowHref ||
                "/forums/forum/" in lowHref
            ) return
            if (!seenUrls.add(href)) return
            var sc = maxOf(
                scoreSearchTitleMatch(text, clean, year),
                variants.maxOfOrNull { scoreSearchTitleMatch(text, it, year) } ?: -1,
                scoreSearchTitleMatch(sanitizeUrlPathForTag(href), clean, year)
            )
            if (sc >= 4) {
                if (seriesMode && SERIES_MARKER_RE.matcher(text).find()) sc += 2
                if (season > 0) {
                    val hint = extractTopicSeasonHint(text)
                    if (hint == season) sc += 4
                    else if (hint != null && hint != season) sc -= 3
                }
                topicCandidates.add(sc to href)
            }
        }

        val candidatePaths = LinkedHashSet<String>().apply {
            variants.take(2).forEach { v -> add("/?s=${encodeUrl(v)}") }
            add("/index.php?/search/&q=${encodeUrl(clean)}&quick=1&type=forums_topic&search_in=titles&sortby=newest")
            if (seriesMode) {
                add("/category/tamil-web-series/")
                add("/category/web-series/")
            } else {
                add("/category/tamil-movies/")
                add("/category/tamil-dubbed-movies/")
            }
            add("/")
        }.toList()

        coroutineScope {
            val wpRestTask = async {
                runCatching {
                    val raw = ConnectivityRepository.getText(
                        "$origin/wp-json/wp/v2/posts?search=${encodeUrl(clean)}&per_page=10",
                        mapOf("Referer" to "$origin/"),
                        timeoutMs = 4200
                    ).trim()
                    if (raw.startsWith("[")) JSONArray(raw) else null
                }.getOrNull()
            }
            val htmlTasks = candidatePaths.take(6).map { path ->
                async { fetchHtmlSmart("$origin$path", "$origin/", 5000, allowWebView = true) }
            }.awaitAll()

            wpRestTask.await()?.let { arr ->
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val link = row.optString("link", "").trim()
                    val rawT = row.optJSONObject("title")?.optString("rendered", "").orEmpty()
                    val titleTxt = Jsoup.parse(rawT).text().trim()
                    considerCandidate(titleTxt, link)
                }
            }
            for (html in htmlTasks) {
                if (html.isNullOrBlank()) continue
                val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: continue
                val primaryAnchors = doc.select(
                    "h2 a[href], h3 a[href], .entry-title a[href], .post-title a[href], li.ipsDataItem h4 a[href], a[href*=/topic/]"
                )
                val anchors = primaryAnchors.ifEmpty { doc.select("article a[href]") }
                for (a in anchors) {
                    considerCandidate(
                        a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim(),
                        a.absUrl("href").trim()
                    )
                }
            }
        }

        if (topicCandidates.isEmpty()) {
            val ddgHints = listOfNotNull(
                originHost.takeIf { it.isNotEmpty() },
                "tamilblasters.store",
                "1tamilblasters"
            ).distinct()
            for ((t, u) in searchSiteViaDuckDuckGo("tamilblasters", clean, year, ddgHints)) {
                considerCandidate(t, u)
            }
        }

        val sortedPairs = topicCandidates.sortedByDescending { it.first }
        if (sortedPairs.isEmpty()) return emptyList()
        putDiscoveredTopicPages("tamilblasters", normTarget, year, sortedPairs.map { clean to it.second })
        val topTopics = sortedPairs.take(if (seriesMode && season == 0) 4 else 3).map { it.second }
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= (if (seriesMode && season == 0) 30 else 15)) break
        }
        return out
    }

    private fun resolveMaybeRelativeUrl(origin: String, raw: String): String? {
        val clean = raw.trim().replace("\\/", "/").replace(" ", "%20")
        if (clean.isEmpty()) return null
        val abs = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.startsWith("//") -> "https:$clean"
            else -> runCatching { URI.create(origin.trimEnd('/') + "/").resolve(clean).toString() }.getOrNull() ?: return null
        }
        return abs.takeIf { ConnectivityRepository.isPublicHttpUrl(it) }?.let { ConnectivityRepository.sanitizeUrl(it) }
    }

    private fun isDirectHlsOrVideoUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        return VIDEO_EXTRACT_RE.matcher(url).find() || "/hls/" in low || "master.txt" in low
    }

    private fun parseDigitsFromField(raw: String): Int? =
        Regex("\\d{1,3}").find(raw.trim())?.value?.toIntOrNull()

    private fun extractNetMirrorPostEpisodes(
        postObj: JSONObject,
        origin: String,
        ts: Long,
        cleanTitle: String,
        targetSeason: Int,
        targetEpisode: Int,
        out: MutableList<MovieStreamOption>,
        seenUrls: HashSet<String>
    ): List<Pair<Int, String>> {
        val seasonsList = mutableListOf<Pair<Int, String>>()
        postObj.optJSONArray("season")?.let { sArr ->
            for (i in 0 until sArr.length()) {
                val row = sArr.optJSONObject(i) ?: continue
                val sid = row.optString("id", "").trim()
                val sNum = parseDigitsFromField(row.optString("s", "")) ?: (i + 1)
                if (sid.isNotEmpty()) seasonsList.add(sNum to sid)
            }
        }
        postObj.optJSONArray("episodes")?.let { epArr ->
            for (i in 0 until epArr.length()) {
                val epRow = epArr.optJSONObject(i) ?: continue
                val epId = epRow.optString("id", "").trim()
                if (epId.isEmpty()) continue
                val sNum = parseDigitsFromField(epRow.optString("s", "")) ?: (if (targetSeason > 0) targetSeason else 1)
                val eNum = parseDigitsFromField(epRow.optString("ep", "")) ?: (i + 1)
                if (targetSeason > 0 && targetEpisode > 0 && (sNum != targetSeason || eNum != targetEpisode)) {
                    continue
                }
                val epTitle = epRow.optString("t", "").trim()
                val sPad = sNum.toString().padStart(2, '0')
                val ePad = eNum.toString().padStart(2, '0')
                val epCode = "S${sPad}E${ePad}"
                val playlistUrl = "$origin/playlist.php?id=${encodeUrl(epId)}&t=$ts"
                if (seenUrls.add(playlistUrl)) {
                    val label = if (epTitle.isNotBlank()) "$cleanTitle $epCode · $epTitle" else "$cleanTitle $epCode"
                    out.add(
                        MovieStreamOption(
                            id = "nm_ep_${epId}_${sNum}_$eNum",
                            title = "$label · NetMirror",
                            displayTitle = "$epCode · HD · NetMirror OTT",
                            sourceAddon = "NetMirror",
                            providerName = "NetMirror",
                            qualityLabel = "1080p",
                            qualityRank = 300,
                            pendingResolveUrl = playlistUrl,
                            needsResolve = true,
                            referer = "$origin/",
                            userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                            season = sNum,
                            episode = eNum,
                            attachmentTag = "NetMirror OTT"
                        )
                    )
                }
            }
        }
        return seasonsList
    }

    private fun extractNetMirrorStreamsFromJson(
        node: Any?,
        origin: String,
        referer: String,
        cleanTitle: String,
        season: Int,
        episode: Int,
        out: MutableList<MovieStreamOption>,
        seenUrls: HashSet<String>
    ) {
        when (node) {
            is JSONObject -> {
                val itemTitle = node.optString("title", node.optString("t", "")).trim()
                val sStr = node.optString("s", "").trim()
                val epNumStr = node.optString("ep", "").trim()
                val epSNum = parseDigitsFromField(sStr)
                val epENum = parseDigitsFromField(epNumStr)
                val epCheckText = listOfNotNull(
                    epSNum?.let { "S${it.toString().padStart(2, '0')}" },
                    epENum?.let { "E${it.toString().padStart(2, '0')}" },
                    itemTitle.takeIf { it.isNotBlank() }
                ).joinToString(" ").trim()
                if (season > 0 && episode > 0 && epCheckText.isNotEmpty() && episodeMatchScore(epCheckText, season, episode) < 0) {
                    return
                }
                val parsed = parseEpisodeTag(epCheckText)
                for (key in listOf("hls", "hlsUrl", "file", "streamUrl", "src", "url", "playlist")) {
                    val raw = node.optString(key, "").trim()
                    if (raw.isEmpty()) continue
                    val abs = resolveMaybeRelativeUrl(origin, raw) ?: continue
                    val low = abs.lowercase(Locale.US)
                    val looksLikePlaylistOrMedia = isDirectHlsOrVideoUrl(abs) || "playlist.php" in low || "post.php" in low
                    if (!looksLikePlaylistOrMedia || !seenUrls.add(abs)) continue
                    val isDirect = isDirectHlsOrVideoUrl(abs)
                    val label = node.optString("label", itemTitle).ifBlank { cleanTitle }
                    val q = extractQuality("$label $abs")
                    val badge = if (isDirect) "NetMirror HLS" else "NetMirror OTT"
                    out.add(
                        MovieStreamOption(
                            id = "netmirror_${Math.abs(abs.hashCode())}",
                            title = if (label == cleanTitle) "$cleanTitle · NetMirror" else "$label · NetMirror",
                            displayTitle = listOfNotNull(
                                parsed?.let { "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}" },
                                q,
                                badge
                            ).joinToString(" · "),
                            sourceAddon = "NetMirror",
                            providerName = "NetMirror",
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            directUrl = if (isDirect) abs else null,
                            pendingResolveUrl = if (!isDirect) abs else null,
                            needsResolve = !isDirect,
                            referer = referer,
                            userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                            season = epSNum ?: parsed?.season,
                            episode = epENum ?: parsed?.episodeStart,
                            episodeEnd = epENum ?: parsed?.episodeEnd,
                            attachmentTag = badge
                        )
                    )
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = node.opt(k)
                    if (v is JSONObject || v is JSONArray) {
                        extractNetMirrorStreamsFromJson(v, origin, referer, cleanTitle, season, episode, out, seenUrls)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    extractNetMirrorStreamsFromJson(node.opt(i), origin, referer, cleanTitle, season, episode, out, seenUrls)
                }
            }
        }
    }

    private suspend fun searchNetMirror(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null,
        isSeries: Boolean = false
    ): List<MovieStreamOption> {
        val clean = cleanSearchTitle(title)
        if (clean.length < 2) return emptyList()
        val enc = encodeUrl(clean)

        val origin = resolveWorkingMirrorOrigin("netmirror", context)
            ?: fetchWithMirrorFailover("netmirror", "/", context, timeoutMs = 5000, allowWebViewOnBackup = true)?.first
            ?: return emptyList()

        val out = mutableListOf<MovieStreamOption>()
        val seenUrls = HashSet<String>()
        val jsonHeaders = LinkedHashMap<String, String>().apply {
            put("Referer", "$origin/")
            put("Origin", origin)
            put("X-Requested-With", "XMLHttpRequest")
            ConnectivityRepository.getMergedCookieHeader(origin)?.let { put("Cookie", it) }
        }

        // 1. Try NetMirror OTT JSON search endpoints in parallel with multi-variant query fallback
        val ts = System.currentTimeMillis() / 1000L
        val matchedIds = mutableListOf<Pair<Int, String>>()
        val seenIds = HashSet<String>()
        for (variant in buildSearchQueryVariants(title).take(2)) {
            val encV = encodeUrl(variant)
            val apiSearchPaths = listOf(
                "/search.php?s=$encV&t=$ts",
                "/mobile/search.php?s=$encV&t=$ts",
                "/tv/search.php?s=$encV&t=$ts"
            )
            val responses = coroutineScope {
                apiSearchPaths.map { apiPath ->
                    async {
                        runCatching {
                            ConnectivityRepository.getText("$origin$apiPath", jsonHeaders, timeoutMs = 4500)
                        }.getOrNull()?.trim().orEmpty()
                    }
                }.awaitAll()
            }
            for (raw in responses) {
                if (!raw.startsWith("{")) continue
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val arr = obj.optJSONArray("searchResult")
                    ?: obj.optJSONArray("results")
                    ?: obj.optJSONArray("items")
                    ?: continue
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val id = row.optString("id", "").trim()
                    val t = row.optString("t", row.optString("title", "")).trim()
                    if (id.isEmpty() || t.isEmpty() || !seenIds.add(id)) continue
                    val sc = scoreSearchTitleMatch(t, clean, year)
                    if (sc >= 3) matchedIds.add(sc to id)
                }
            }
            if (matchedIds.isNotEmpty()) break
        }

        val seriesMode = isSeries || season > 0
        for ((_, itemId) in matchedIds.sortedByDescending { it.first }.take(2)) {
            val postUrl = "$origin/post.php?id=${encodeUrl(itemId)}&t=$ts"
            val playlistUrl = "$origin/playlist.php?id=${encodeUrl(itemId)}&t=$ts"

            val postBody = runCatching {
                ConnectivityRepository.getText(postUrl, jsonHeaders, timeoutMs = 5000)
            }.getOrNull()?.trim().orEmpty()
            if (postBody.startsWith("{")) {
                val postObj = runCatching { JSONObject(postBody) }.getOrNull()
                if (postObj != null) {
                    val seasonEntries = extractNetMirrorPostEpisodes(postObj, origin, ts, clean, season, episode, out, seenUrls)
                    // Also fetch additional seasons for web series via /episodes.php
                    val targetSeasonIds = when {
                        season > 0 -> seasonEntries.filter { it.first == season }.map { it.second }
                        seriesMode -> seasonEntries.drop(1).take(3).map { it.second }
                        else -> emptyList()
                    }
                    for (sid in targetSeasonIds) {
                        val epApiUrl = "$origin/episodes.php?s=${encodeUrl(sid)}&series=${encodeUrl(itemId)}&t=$ts&page=1"
                        val epBody = runCatching {
                            ConnectivityRepository.getText(epApiUrl, jsonHeaders, timeoutMs = 4500)
                        }.getOrNull()?.trim().orEmpty()
                        if (epBody.startsWith("{")) {
                            runCatching { JSONObject(epBody) }.getOrNull()?.let { epObj ->
                                extractNetMirrorPostEpisodes(epObj, origin, ts, clean, season, episode, out, seenUrls)
                            }
                        }
                    }
                    extractNetMirrorStreamsFromJson(postObj, origin, "$origin/", clean, season, episode, out, seenUrls)
                }
            }

            if (!seriesMode || out.isEmpty()) {
                val plBody = runCatching {
                    ConnectivityRepository.getText(playlistUrl, jsonHeaders, timeoutMs = 5000)
                }.getOrNull()?.trim().orEmpty()
                if (plBody.startsWith("{") || plBody.startsWith("[")) {
                    val parsed: Any? = if (plBody.startsWith("{")) runCatching { JSONObject(plBody) }.getOrNull()
                    else runCatching { JSONArray(plBody) }.getOrNull()
                    extractNetMirrorStreamsFromJson(parsed, origin, "$origin/", clean, season, episode, out, seenUrls)
                }
            }
            if (out.isEmpty()) {
                // Allow Play -> StreamExtractor/WebView to resolve playlist/post page directly with cookies
                out.add(
                    MovieStreamOption(
                        id = "netmirror_api_${itemId}",
                        title = "$clean · NetMirror OTT",
                        displayTitle = "HD · NetMirror",
                        sourceAddon = "NetMirror",
                        providerName = "NetMirror",
                        qualityLabel = "HD",
                        qualityRank = 180,
                        pendingResolveUrl = playlistUrl,
                        needsResolve = true,
                        referer = "$origin/",
                        userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                        attachmentTag = "NetMirror OTT"
                    )
                )
            }
        }
        if (out.isNotEmpty()) return out.take(if (seriesMode && season == 0) 40 else 12)

        // 2. HTML search + detail page scraping fallback
        var searchPair: Pair<String, String>? = null
        for (path in listOf("/?s=$enc", "/search.php?q=$enc", "/")) {
            val h = fetchHtmlSmart("$origin$path", "$origin/", 5200, allowWebView = true)
            if (isDomainWorkingHtml(h)) {
                searchPair = "$origin$path" to h!!
                break
            }
        }
        val (searchPageUrl, html) = searchPair ?: return out
        val doc = runCatching { Jsoup.parse(html, searchPageUrl) }.getOrNull() ?: return out
        val detailPages = mutableListOf<Pair<Int, String>>()
        val seenPages = HashSet<String>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").trim()
            val text = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
            if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
            if (!seenPages.add(href)) continue
            val sc = scoreSearchTitleMatch(text, clean, year)
            if (sc >= 4) detailPages.add(sc to href)
        }

        val hlsPathRe = Pattern.compile("((?:https?://|//|/hls/)[^\"'\\s<>\\\\]+(?:/hls/[^\"'\\s<>\\\\]*|\\.m3u8|master\\.txt)(?:\\?[^\"'\\s<>\\\\]*)?)", Pattern.CASE_INSENSITIVE)
        for ((_, pageUrl) in detailPages.sortedByDescending { it.first }.take(2)) {
            val pageHtml = fetchHtmlSmart(pageUrl, origin, 5500, allowWebView = true) ?: continue
            val pageDoc = runCatching { Jsoup.parse(pageHtml, pageUrl) }.getOrNull() ?: continue
            val unescaped = pageHtml.replace("\\/", "/")

            val vm = VIDEO_EXTRACT_RE.matcher(unescaped)
            while (vm.find() && out.size < 6) {
                val media = vm.group(1)?.let { resolveMaybeRelativeUrl(pageUrl, it) } ?: continue
                if (!seenUrls.add(media)) continue
                val q = extractQuality("$media $clean")
                out.add(
                    MovieStreamOption(
                        id = "netmirror_${Math.abs(media.hashCode())}",
                        title = "$clean · NetMirror",
                        displayTitle = "$q · NetMirror Direct",
                        sourceAddon = "NetMirror",
                        providerName = "NetMirror",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = media,
                        referer = pageUrl,
                        userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                        attachmentTag = "NetMirror HLS"
                    )
                )
            }

            val hm = hlsPathRe.matcher(unescaped)
            while (hm.find() && out.size < 8) {
                val cand = hm.group(1)?.let { resolveMaybeRelativeUrl(pageUrl, it) } ?: continue
                if (!seenUrls.add(cand)) continue
                val q = extractQuality("$cand $clean")
                out.add(
                    MovieStreamOption(
                        id = "netmirror_${Math.abs(cand.hashCode())}",
                        title = "$clean · NetMirror HLS",
                        displayTitle = "$q · NetMirror Direct",
                        sourceAddon = "NetMirror",
                        providerName = "NetMirror",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = cand,
                        referer = pageUrl,
                        userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                        attachmentTag = "NetMirror HLS"
                    )
                )
            }

            for (a in pageDoc.select("a[href], iframe[src], video source[src], video[src], [data-src], [data-file]")) {
                val rawAttr = a.absUrl("href")
                    .ifBlank { a.absUrl("src") }
                    .ifBlank { a.attr("data-src") }
                    .ifBlank { a.attr("data-file") }
                    .trim()
                val cand = resolveMaybeRelativeUrl(pageUrl, rawAttr) ?: continue
                if (!seenUrls.add(cand)) continue
                val low = cand.lowercase(Locale.US)
                val label = a.text().replace(Regex("\\s+"), " ").trim()
                if (season > 0 && episode > 0 && label.isNotBlank() && episodeMatchScore(label, season, episode) < 0) continue
                val isMedia = isDirectHlsOrVideoUrl(cand) ||
                    KNOWN_DIRECT_HOSTS.any { it in low } || KNOWN_WRAPPER_HOSTS.any { it in low } ||
                    "watch" in low || "stream" in low || "play" in low || "download" in low ||
                    "playlist.php" in low || "embed" in low
                if (!isMedia) continue
                val q = extractQuality("$label $cand")
                val isDirect = isDirectHlsOrVideoUrl(cand)
                val parsed = parseEpisodeTag("$label $cand")
                out.add(
                    MovieStreamOption(
                        id = "netmirror_${Math.abs(cand.hashCode())}",
                        title = label.ifBlank { "$clean · NetMirror" },
                        displayTitle = "$q · NetMirror",
                        sourceAddon = "NetMirror",
                        providerName = "NetMirror",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = if (isDirect) cand else null,
                        pendingResolveUrl = if (!isDirect) cand else null,
                        needsResolve = !isDirect,
                        referer = pageUrl,
                        userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                        season = parsed?.season,
                        episode = parsed?.episodeStart?.takeIf { it > 0 },
                        episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                        attachmentTag = if (isDirect) "NetMirror HLS" else "NetMirror OTT"
                    )
                )
                if (out.size >= 12) break
            }
        }
        return out
    }

    private fun kuttyFolderPriority(label: String, href: String): Int {
        val text = "$label $href".lowercase(Locale.US)
        var score = 0
        if ("1080p" in text || "1920x1080" in text || "full hd" in text || "fullhd" in text || Regex("(?<![a-z0-9])fhd(?![a-z0-9])").containsMatchIn(text)) score += 30
        if ("720p" in text || "1280x720" in text) score += 16
        if ("2160p" in text || Regex("(?<![a-z0-9])(4k|uhd)(?![a-z0-9])").containsMatchIn(text)) score += 12
        if ("original" in text || "hdrip" in text || "web-dl" in text || "webdl" in text || "bluray" in text) score += 6
        if ("single part" in text || "server" in text || "download" in text || "/movies/" in text) score += 3
        if ("480p" in text || "360p" in text || "240p" in text || "640x360" in text || "dvdscr" in text || "hq cam" in text) score -= 30
        return score
    }

    private fun resolveQualityWithContext(ownText: String, parentContext: String): String {
        val ownQ = extractQuality(ownText)
        return if (ownQ != "HD") ownQ else extractQuality(parentContext)
    }

    private fun isNavOrChromeHref(lowHref: String, lowLabel: String): Boolean {
        if (lowLabel in setOf(
                "home", "contact", "contact us", "disclaimer", "dmca", "dmca policy",
                "telegram update page", "telegram channel", "facebook fan page", "request a movie",
                "privacy", "privacy policy", "terms", "about", "about us", "login", "register",
                "join telegram", "click here", "read more", "view all", "more movies", "next", "previous"
            )
        ) return true
        if ("/movies.php" in lowHref || "/home.html" in lowHref || "/contact" in lowHref ||
            "/dmca" in lowHref || "/privacy" in lowHref || "/page/movie-request" in lowHref ||
            ("/download/page/" !in lowHref && "/download-page/" !in lowHref && Regex(".*/page/\\d+/?$").matches(lowHref)) ||
            "google.com/search" in lowHref ||
            "t.me/" in lowHref || "telegram." in lowHref || "whatsapp." in lowHref ||
            Regex(".*/tamil-movies/[a-z]/?$").matches(lowHref) ||
            Regex(".*/tamil-atoz-dubbed-movies/[a-z]/?$").matches(lowHref) ||
            Regex(".*/tamil-(?:dubbed-)?movies-starting-with/[a-z]/?$", RegexOption.IGNORE_CASE).matches(lowHref)
        ) return true
        return false
    }

    private fun isAdOrJunkServerLink(lowHref: String, lowLabel: String): Boolean {
        if (isNavOrChromeHref(lowHref, lowLabel)) return true
        if ("trailer" in lowLabel || "sample" in lowLabel || "screenshot" in lowLabel) return true
        val junkDomains = listOf(
            "1xbet", "melbet", "betway", "bet365", "mostbet", "parimatch", "casino", "rummy",
            "teenpatti", "popads", "propeller", "doubleclick", "googlesyndication", "adsterra",
            "adclick", "facebook.com", "twitter.com", "x.com/", "instagram.com", "youtube.com",
            "youtu.be", "play.google.com", "whatsapp.com", "wa.me", "t.me/", "telegram.",
            "acscdn.com", "quge5.com", "googletagmanager.com", "cloudflareinsights.com"
        )
        if (junkDomains.any { it in lowHref }) return true
        if (lowHref.endsWith(".apk") || lowHref.endsWith(".exe") || lowHref.endsWith(".zip") ||
            lowHref.endsWith(".png") || lowHref.endsWith(".jpg") || lowHref.endsWith(".jpeg") ||
            lowHref.endsWith(".webp") || lowHref.endsWith(".gif") || lowHref.endsWith(".css") || lowHref.endsWith(".js")
        ) return true
        return false
    }

    internal fun isSiteNavigationOrDirectoryPage(lowHref: String): Boolean {
        val path = runCatching { URI.create(lowHref).rawPath.orEmpty().lowercase(Locale.US) }.getOrDefault(lowHref)
        if (path == "" || path == "/") return true
        return "/category/" in path || "/tag/" in path || "/yearly" in path || "-yearly-collections" in path ||
            "/tamil-atoz" in path || "starting-with" in path || "/tamil-latest-updates" in path ||
            "/recent-updates" in path || "/tamilrockers-movies" in path || "/tamil-movies-collection" in path ||
            "/moviesda-tamil-collections" in path || "/tamil-hd-movies" in path ||
            "/tamil-genres-dubbed-movies" in path || "/tamil-dubbed-hollywood-movies" in path ||
            "/movie/tamil-dubbed-movies-collections" in path || "/movie/hollywood-movies-in-english" in path ||
            "/report/" in path ||
            path in setOf(
                "/tamil_new_movies", "/tamil_dubbed_new_movies", "/english_new_movies",
                "/tamil-web-series-download/", "/tamil-dubbed-web-series/", "/tamil-dubbed-movies/"
            ) ||
            Regex("^/(?:19|20)\\d{2}-(?:tamil|english)-(?:dubbed-)?movies\\.html$").matches(path) ||
            Regex("^/kuttymovies/(?:download_)?tamil_\\d{4}.*movies.*\\.html$").matches(path) ||
            Regex("^/tamil-\\d{4}-(?:dubbed-)?movies/?$").matches(path) ||
            Regex("^/tamil-(?:dubbed-)?movies/[a-z]/?$").matches(path)
    }

    private val SITE_SERVER_GATEWAY_HOSTS = listOf(
        "moviespage", "kollyview", "kollydown",
        "dubpage", "dubmv", "kuttyload", "downloadkutty",
        "fastbytes", "onestream", "downloadshr", "download.isaidub"
    )

    private val TERMINAL_VIDEO_HOSTS = listOf(
        "drive.google.com", "drive.usercontent.google.com", "docs.google.com",
        "pixeldrain.", "gofile.io", "buzzheavier.com", "bzzhr.co", "archive.org",
        "mediafire.com", "dropbox.com", "workers.dev", "r2.dev", "r2.cloudflarestorage.com", "googleusercontent.com",
        "b-cdn.net", "bunnycdn", "ranoz.gg", "akirabox.com", "vikingfile.", "vik1ngfile.",
        "qiwi.gg", "send.now", "datanodes.to", "1cloudfile.com",
        "streamcash", "luplaylu",
        "streamwish", "wishonly", "hlswish", "embedwish", "swishsrv", "flaswish", "obeywish", "awish", "dwish",
        "filelions", "fviplions", "alions", "dlions", "mlions", "peytonepre", "ryderjet",
        "vidhide", "dhtpre", "movearnpre", "lulustream", "luluvdo", "streamhg", "hglink",
        "haxloppd", "cavernopen", "cybervynx", "uqload", "vidoza", "streamsb", "filesdl",
        "usersdrive", "megaup", "streamtape", "tapewithadblock", "shavetape",
        "dood", "ds2play", "d000d", "do0od", "vidmoly", "filemoon", "moonmov", "kerapoxy",
        "mixdrop", "voe.sx", "send.cm", "upstream.to", "upns.pro", "upns.live",
        "rpmvid", "p2pplay", "seekstreaming", "mp4upload", "krakenfiles",
        "gdflix", "gdtot", "driveleech", "driveseed", "hubcloud", "filepress", "appdrive"
    )

    private data class RawDownloadPageCandidate(
        val url: String,
        val label: String,
        val parentContext: String,
        val referer: String,
        val provider: String,
        val sourceKey: String
    )

    internal fun isMultiServerGatewayUrl(url: String, label: String, cssClass: String): Boolean {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return false
        val lowHref = url.lowercase(Locale.US)
        val lowLabel = label.lowercase(Locale.US)
        val cls = cssClass.lowercase(Locale.US)
        if (isTrueDirectVideoUrl(url) || isTorrentUrl(url)) return false
        if (isAdOrJunkServerLink(lowHref, lowLabel) || isSiteNavigationOrDirectoryPage(lowHref)) return false
        if (TERMINAL_VIDEO_HOSTS.any { it in lowHref }) return false

        val isGatewayPath = "/movies/download/" in lowHref ||
            "/download/" in lowHref ||
            "/download-page/" in lowHref ||
            "/download-server" in lowHref ||
            "/open/file/" in lowHref ||
            "/stream/page/" in lowHref ||
            "/stream/video/" in lowHref ||
            "/server/" in lowHref ||
            "dwnlink" in cls ||
            SITE_SERVER_GATEWAY_HOSTS.any { it in lowHref }

        if (isGatewayPath) return true

        val isSameSite = "kuttymovies" in lowHref || "moviesda" in lowHref || "isaidub" in lowHref
        return isSameSite && (
            "download server" in lowLabel ||
                Regex("\\bserver\\s*\\d+\\b").containsMatchIn(lowLabel) ||
                ("single part" in lowLabel && "/movies/" !in lowHref && !lowHref.endsWith(".html"))
            )
    }

    internal fun inferHostDisplayName(href: String, rawLabel: String): String {
        val low = href.lowercase(Locale.US)
        val hostLabel = when {
            isTrueDirectVideoUrl(href) -> "Direct MP4"
            "streamcash" in low -> "StreamCash"
            "luplaylu" in low -> "LuPlayLu"
            "swissupload" in low || "apexfinancemortgageinsurancewealthcapital" in low || "/files/" in low -> "Swissupload"
            "pixeldrain" in low -> "Pixeldrain"
            "drive.google" in low || "googleusercontent" in low -> "GDrive"
            "gofile" in low -> "GoFile"
            "streamwish" in low || "wish" in low -> "StreamWish"
            "filelions" in low || "fviplions" in low || "lions" in low -> "FileLions"
            "vidhide" in low || "dhtpre" in low -> "VidHide"
            "lulustream" in low || "luluvdo" in low -> "LuluStream"
            "streamtape" in low || "shavetape" in low -> "StreamTape"
            "dood" in low || "d000d" in low || "ds2play" in low -> "DoodStream"
            "filemoon" in low || "moonmov" in low -> "FileMoon"
            "mixdrop" in low -> "MixDrop"
            "voe.sx" in low -> "Voe"
            "fastbytes" in low -> "FastBytes"
            "onestream" in low -> "OneStream"
            "kuttyload" in low || "downloadkutty" in low -> "KuttyLoad"
            "moviespage" in low || "kollyview" in low || "kollydown" in low -> "KollyMirror"
            "dubpage" in low || "dubmv" in low || "download.isaidub" in low -> "DubMirror"
            "downloadshr" in low -> "FastMirror"
            "hubcloud" in low -> "HubCloud"
            "gdflix" in low -> "GDFlix"
            "workers.dev" in low || "r2.dev" in low || "r2.cloudflarestorage.com" in low || "b-cdn.net" in low -> "Fast CDN"
            else -> ""
        }
        val cleanLabel = rawLabel.replace(Regex("\\s+"), " ").trim()
        val serverMatch = Regex("(?i)\\b(server\\s*\\d+|fast\\s*server\\s*\\d*|mirror\\s*\\d*|watch\\s*online|player\\s*[–-]?\\s*\\d*)\\b").find(cleanLabel)
        val serverTag = serverMatch?.value?.replace(Regex("\\s+"), " ")?.trim()
        return when {
            serverTag != null && hostLabel.isNotEmpty() && !serverTag.contains(hostLabel, true) -> "$serverTag ($hostLabel)"
            serverTag != null -> serverTag
            hostLabel.isNotEmpty() -> hostLabel
            cleanLabel.isNotBlank() && cleanLabel.length <= 36 -> cleanLabel
            else -> "Mirror Server"
        }
    }

    private fun extractOnclickOrDataUrl(el: org.jsoup.nodes.Element, baseUrl: String): String? {
        val direct = el.absUrl("href")
            .ifBlank { el.absUrl("src") }
            .ifBlank { el.absUrl("data-href") }
            .ifBlank { el.absUrl("data-url") }
            .ifBlank { el.absUrl("data-link") }
            .ifBlank { el.attr("data-href") }
            .ifBlank { el.attr("data-url") }
            .ifBlank { el.attr("data-link") }
            .trim()
        if (direct.isNotBlank()) return resolveMaybeRelativeUrl(baseUrl, direct)
        val onclick = el.attr("onclick").trim()
        if (onclick.isNotBlank()) {
            val m = Pattern.compile("""(?:window\.open|location\.href\s*=|window\.location\s*=)\s*\(?\s*['"]([^'"]+)['"]""").matcher(onclick)
            if (m.find()) {
                return resolveMaybeRelativeUrl(baseUrl, m.group(1) ?: return null)
            }
        }
        return null
    }

    private suspend fun expandSiteDownloadPageServers(
        candidates: List<RawDownloadPageCandidate>,
        season: Int,
        episode: Int,
        isSeries: Boolean,
        out: MutableList<MovieStreamOption>,
        seenUrls: MutableSet<String>,
        visitedGateways: MutableSet<String>
    ) {
        if (candidates.isEmpty()) return
        val lock = Any()
        var globalServerCounter = 0

        fun isTerminalMediaScriptEndpoint(lowHref: String): Boolean =
            "download.php" in lowHref ||
                "open.php" in lowHref ||
                "dlshr.php" in lowHref ||
                "r2.cloudflarestorage.com" in lowHref ||
                "dubshare." in lowHref ||
                "kuttyload." in lowHref

        fun appendServerOption(
            href: String,
            rawLabel: String,
            cand: RawDownloadPageCandidate,
            referer: String,
            isDirectVideo: Boolean
        ) {
            if (!ConnectivityRepository.isPublicHttpUrl(href)) return
            val lowHref = href.lowercase(Locale.US)
            val lowLabel = rawLabel.lowercase(Locale.US)
            if (isTorrentUrl(href) || isAdOrJunkServerLink(lowHref, lowLabel) || isSiteNavigationOrDirectoryPage(lowHref)) return

            val checkCtx = "$rawLabel ${cand.label} ${sanitizeUrlPathForTag(href)} ${cand.parentContext}"
            val localSeason = extractTopicSeasonHint("${cand.parentContext} ${cand.url}") ?: 1
            if (season > 0 && episode > 0 && episodeMatchScore(checkCtx, season, episode, defaultSeason = localSeason) < 0) return

            val resolvedDirect = isDirectVideo && !isNonDirectWrapperUrl(href)
            val q = resolveQualityWithContext("$rawLabel $href", "${cand.label} ${cand.parentContext}")
            if (isSub720pQualityLabel(q) && hasSub720pMarker("${cand.label} ${cand.parentContext} $rawLabel $href")) {
                // Skip explicit <720p low-resolution mirrors when targeting 1080p/720p
                return
            }

            val serverIdx: Int
            synchronized(lock) {
                if (!seenUrls.add(href)) return
                globalServerCounter++
                serverIdx = globalServerCounter
            }

            val qBadge = if (q == "1080p") "1080p Full HD" else q
            val serverLabel = inferHostDisplayName(href, rawLabel).let { lbl ->
                if ("server" in lbl.lowercase(Locale.US) || "direct mp4" in lbl.lowercase(Locale.US) || resolvedDirect) lbl
                else "Server $serverIdx ($lbl)"
            }
            val parsed = parseEpisodeTag("$rawLabel ${sanitizeUrlPathForTag(href)} ${cand.parentContext}", defaultSeason = localSeason)
            val epBadge = parsed?.let {
                if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} E${it.episodeStart.toString().padStart(2, '0')}-${it.episodeEnd.toString().padStart(2, '0')}"
                else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
            }
            val sizeMatch = SIZE_RE.matcher("${cand.label} $rawLabel").let { if (it.find()) it.group(1) else null }

            synchronized(lock) {
                out.add(
                    MovieStreamOption(
                        id = "${cand.sourceKey}_srv${serverIdx}_${Math.abs(href.hashCode())}",
                        title = "${cand.parentContext.take(40)} · $serverLabel · ${cand.provider}".trim(' ', '·'),
                        displayTitle = listOfNotNull(epBadge, qBadge, serverLabel, cand.provider).joinToString(" · "),
                        sourceAddon = cand.provider,
                        providerName = cand.provider,
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        sizeLabel = sizeMatch,
                        directUrl = if (resolvedDirect) href else null,
                        pendingResolveUrl = if (!resolvedDirect) href else null,
                        needsResolve = !resolvedDirect,
                        referer = referer,
                        userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                        isTamilOrDual = true,
                        season = parsed?.season ?: localSeason.takeIf { isSeries },
                        episode = parsed?.episodeStart?.takeIf { it > 0 },
                        episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                        attachmentTag = if (resolvedDirect) "Direct MP4 · S$serverIdx" else serverLabel
                    )
                )
            }
        }

        suspend fun processGatewayHop(
            batchCandidates: List<RawDownloadPageCandidate>,
            hop: Int
        ) {
            val maxGatewayHops = 4
            val nextHopCandidates = java.util.Collections.synchronizedList(mutableListOf<RawDownloadPageCandidate>())
            val orderedBatch = batchCandidates
                .distinctBy { it.url }
                .sortedByDescending { kuttyFolderPriority("${it.label} ${it.parentContext}", it.url) }
                .take(18)
            for (chunk in orderedBatch.chunked(5)) {
                coroutineScope {
                    chunk.map { cand ->
                        async {
                            val shouldVisit = synchronized(lock) { visitedGateways.add("srv:${cand.url}") }
                            if (!shouldVisit) return@async
                            val html = fetchHtmlSmart(cand.url, cand.referer, 4800, allowWebView = true)
                            if (html.isNullOrBlank()) {
                                // Preserve the unexpanded gateway page itself as a last-resort pending link
                                appendServerOption(cand.url, cand.label.ifBlank { "Server 1" }, cand, cand.referer, isDirectVideo = false)
                                return@async
                            }

                            val doc = runCatching { Jsoup.parse(html, cand.url) }.getOrNull()
                            val unescaped = html.replace("\\/", "/")
                            val vm = VIDEO_EXTRACT_RE.matcher(unescaped)
                            var foundOnPage = 0
                            while (vm.find() && foundOnPage < 8) {
                                val media = vm.group(1)?.let { resolveMaybeRelativeUrl(cand.url, it) } ?: continue
                                val lowMedia = media.lowercase(Locale.US)
                                if ((".mp4" in lowMedia || ".mkv" in lowMedia || ".m3u8" in lowMedia || ".webm" in lowMedia) &&
                                    !isNonDirectWrapperUrl(media)
                                ) {
                                    appendServerOption(media, "Direct MP4 Server", cand, cand.url, isDirectVideo = true)
                                    foundOnPage++
                                }
                            }

                            if (doc != null) {
                                val serverEls = doc.select("video source[src], video[src], iframe[src], a[href], button[onclick], button[data-href], [data-url], [data-link]")
                                for (el in serverEls) {
                                    val href = extractOnclickOrDataUrl(el, cand.url)?.trim() ?: continue
                                    if (!ConnectivityRepository.isPublicHttpUrl(href) || href == cand.url) continue
                                    val lowHref = href.lowercase(Locale.US)
                                    val txt = el.text().ifBlank { el.attr("title") }.replace(Regex("\\s+"), " ").trim()
                                    val lowTxt = txt.lowercase(Locale.US)
                                    val cls = el.className().lowercase(Locale.US)
                                    if (isAdOrJunkServerLink(lowHref, lowTxt) || isSiteNavigationOrDirectoryPage(lowHref)) continue

                                    val isMedia = isTrueDirectVideoUrl(href)
                                    if (isMedia) {
                                        appendServerOption(href, txt.ifBlank { "Direct MP4" }, cand, cand.url, isDirectVideo = true)
                                        foundOnPage++
                                        continue
                                    }

                                    val isVideoTagSrc = el.tagName().equals("source", true) || el.tagName().equals("video", true)
                                    if (isVideoTagSrc || isTerminalMediaScriptEndpoint(lowHref)) {
                                        appendServerOption(href, txt.ifBlank { cand.label.ifBlank { "Server 1" } }, cand, cand.url, isDirectVideo = false)
                                        foundOnPage++
                                        continue
                                    }

                                    val isIframeEmbed = el.tagName().equals("iframe", true)
                                    val isNestedGateway = hop < maxGatewayHops && isMultiServerGatewayUrl(href, txt, cls) &&
                                        synchronized(lock) { "srv:$href" !in visitedGateways }
                                    if (isNestedGateway) {
                                        nextHopCandidates.add(
                                            cand.copy(
                                                url = href,
                                                label = txt.ifBlank { cand.label },
                                                referer = cand.url
                                            )
                                        )
                                        continue
                                    }

                                    val looksLikeServerLink = isIframeEmbed ||
                                        TERMINAL_VIDEO_HOSTS.any { it in lowHref } ||
                                        SITE_SERVER_GATEWAY_HOSTS.any { it in lowHref } ||
                                        "dwnlink" in cls || "download" in cls || "server" in cls ||
                                        "server" in lowTxt || "mirror" in lowTxt || "watch" in lowTxt ||
                                        "download" in lowTxt || "fast" in lowTxt || "link" in lowTxt ||
                                        "direct" in lowTxt || "1080p" in lowTxt || "720p" in lowTxt ||
                                        "/download/" in lowHref || "/get/" in lowHref || "/file/" in lowHref ||
                                        "/embed" in lowHref || "/stream" in lowHref || "token=" in lowHref

                                    if (looksLikeServerLink) {
                                        appendServerOption(href, txt.ifBlank { cand.label }, cand, cand.url, isDirectVideo = false)
                                        foundOnPage++
                                    }
                                }
                            }

                            if (foundOnPage == 0 && (hop >= maxGatewayHops || nextHopCandidates.none { it.referer == cand.url })) {
                                // Preserve gateway URL so StreamExtractor/WebView can resolve countdown/POST wrappers at playback
                                appendServerOption(cand.url, cand.label.ifBlank { "Server 1" }, cand, cand.referer, isDirectVideo = false)
                            }
                        }
                    }.awaitAll()
                }
            }
            if (hop < maxGatewayHops && nextHopCandidates.isNotEmpty()) {
                processGatewayHop(nextHopCandidates.toList(), hop + 1)
            }
        }

        processGatewayHop(candidates, hop = 1)
    }

    private suspend fun searchKuttyMoviesForTitle(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null,
        isSeries: Boolean = false,
        isDubbed: Boolean = false,
        allowDeepFallback: Boolean = false
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val clean = cleanSearchTitle(title)
        val normTarget = normalizeTitle(clean)
        if (normTarget.isEmpty()) return out
        val variants = buildSearchQueryVariants(title).ifEmpty { listOf(clean) }
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val alphaChars = LinkedHashSet<Char>().apply {
            variants.forEach { v -> v.firstOrNull { it.isLetter() }?.uppercaseChar()?.let { add(it) } }
        }
        val slugTokens = LinkedHashSet<String>()
        val slugPaths = LinkedHashSet<String>()
        val primaryIndexPaths = LinkedHashSet<String>()
        val deepIndexPaths = LinkedHashSet<String>()

        for (variant in variants.take(2)) {
            val uSlug = variant.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val hSlug = uSlug.replace('_', '-')
            if (uSlug.isNotEmpty()) {
                slugTokens.add(uSlug)
                slugTokens.add(hSlug)
                if (uSlug.length >= 2 || uSlug.all { it.isDigit() }) {
                    if (cleanYr.isNotEmpty()) {
                        slugPaths.add("/kuttymovies/${uSlug}_$cleanYr.html")
                        slugPaths.add("/kuttymovies/${hSlug}-$cleanYr.html")
                        slugPaths.add("/kuttymovies/${uSlug}_$cleanYr-1.html")
                    }
                    slugPaths.add("/kuttymovies/$uSlug.html")
                    slugPaths.add("/kuttymovies/${uSlug}_tamil_movie.html")
                    slugPaths.add("/kuttymovies/$hSlug.html")
                }
            }
        }

        primaryIndexPaths.add(if (isDubbed) SiteRouteMap.KUTTY_NEW_DUBBED else SiteRouteMap.KUTTY_NEW_TAMIL)
        primaryIndexPaths.add(if (isDubbed) SiteRouteMap.KUTTY_NEW_TAMIL else SiteRouteMap.KUTTY_NEW_DUBBED)
        if (cleanYr.isNotEmpty()) {
            val primaryYears = if (isDubbed) SiteRouteMap.kuttyDubbedYearPaths(cleanYr) else SiteRouteMap.kuttyTamilYearPaths(cleanYr)
            val altYears = if (isDubbed) SiteRouteMap.kuttyTamilYearPaths(cleanYr) else SiteRouteMap.kuttyDubbedYearPaths(cleanYr)
            primaryYears.forEach { primaryIndexPaths.add(it) }
            altYears.take(1).forEach { primaryIndexPaths.add(it) }
            if (isDubbed) deepIndexPaths.add("/${cleanYr}-english-movies.html")
            altYears.drop(1).forEach { deepIndexPaths.add(it) }
        } else {
            val curYr = currentCalendarYear().toString()
            primaryIndexPaths.add("/kuttymovies/tamil_${curYr}_movies.html")
            primaryIndexPaths.add("/kuttymovies/tamil_2025_movies.html")
        }

        for (ch in alphaChars) {
            deepIndexPaths.add(SiteRouteMap.kuttyLetterPath(ch, isDubbed))
            deepIndexPaths.add(SiteRouteMap.kuttyLetterPath(ch, !isDubbed))
        }
        if (isDubbed) deepIndexPaths.add(SiteRouteMap.KUTTY_NEW_ENGLISH)
        deepIndexPaths.add(if (isDubbed) SiteRouteMap.KUTTY_YEARLY_DUBBED else SiteRouteMap.KUTTY_YEARLY_TAMIL)
        deepIndexPaths.add(if (isDubbed) SiteRouteMap.KUTTY_YEARLY_TAMIL else SiteRouteMap.KUTTY_YEARLY_DUBBED)
        deepIndexPaths.add("/")

        val seenUrls = HashSet<String>()
        val seenGatewayUrls = HashSet<String>()
        val visitedPages = HashSet<String>()
        val discoveredPages = LinkedHashMap<String, String>()
        val discoveredPaginations = LinkedHashSet<String>()
        val gatewayCandidates = mutableListOf<RawDownloadPageCandidate>()

        fun scoreKuttyTitle(text: String, href: String): Int {
            val urlHint = sanitizeUrlPathForTag(href)
            return maxOf(
                scoreSearchTitleMatch(text, clean, year),
                scoreSearchTitleMatch(urlHint, clean, year),
                variants.maxOfOrNull { v ->
                    maxOf(
                        scoreSearchTitleMatch(text, v, year),
                        scoreSearchTitleMatch(urlHint, v, year)
                    )
                } ?: 0
            )
        }

        fun addKuttyDirectOrCollectGateway(
            href: String,
            label: String,
            parentLabel: String,
            referer: String,
            cssClass: String
        ) {
            if (!ConnectivityRepository.isPublicHttpUrl(href)) return
            val lowLabel = label.lowercase(Locale.US)
            val lowHref = href.lowercase(Locale.US)
            if (isAdOrJunkServerLink(lowHref, lowLabel)) return
            if (season > 0 && episode > 0 && episodeMatchScore("$label $parentLabel", season, episode) < 0) return

            if (isMultiServerGatewayUrl(href, label, cssClass)) {
                if (seenGatewayUrls.add(href)) {
                    gatewayCandidates.add(
                        RawDownloadPageCandidate(
                            url = href,
                            label = label,
                            parentContext = parentLabel,
                            referer = referer,
                            provider = "KuttyMovies",
                            sourceKey = "kutty"
                        )
                    )
                }
                return
            }

            if (!seenUrls.add(href)) return
            val q = resolveQualityWithContext("$label $href", parentLabel)
            val isDirect = isTrueDirectVideoUrl(href)
            val qBadge = if (q == "1080p") "1080p Full HD" else q
            val srvName = inferHostDisplayName(href, label)
            out.add(
                MovieStreamOption(
                    id = "kutty_${Math.abs(href.hashCode())}",
                    title = (label.ifBlank { clean }) + " · KuttyMovies",
                    displayTitle = "$qBadge · $srvName · KuttyMovies",
                    sourceAddon = "KuttyMovies",
                    providerName = "KuttyMovies",
                    qualityLabel = q,
                    qualityRank = qualityRank(q),
                    directUrl = if (isDirect) href else null,
                    pendingResolveUrl = if (!isDirect) href else null,
                    needsResolve = !isDirect,
                    referer = referer,
                    attachmentTag = if (isDirect) "Direct Link" else srvName
                )
            )
        }

        fun isKuttyDownloadLink(a: org.jsoup.nodes.Element, href: String, label: String): Boolean {
            val lowHref = href.lowercase(Locale.US)
            val lowLabel = label.lowercase(Locale.US)
            val cls = a.className().lowercase(Locale.US)
            if (isAdOrJunkServerLink(lowHref, lowLabel) || isSiteNavigationOrDirectoryPage(lowHref)) return false
            val isPlainMovieListing = "kuttymovies" in lowHref &&
                "/download/" !in lowHref && "/movies/download/" !in lowHref &&
                !lowHref.endsWith(".mp4") && !lowHref.endsWith(".mkv") &&
                !lowHref.endsWith(".m3u8") && "dwnlink" !in cls
            return "/movies/download/" in lowHref ||
                "/download/" in lowHref ||
                "/download-page/" in lowHref ||
                "dwnlink" in cls ||
                VIDEO_EXTRACT_RE.matcher(href).find() ||
                TERMINAL_VIDEO_HOSTS.any { it in lowHref } ||
                SITE_SERVER_GATEWAY_HOSTS.any { it in lowHref } ||
                (!isPlainMovieListing && "download" in lowLabel && ("1080p" in lowLabel || "720p" in lowLabel || "mp4" in lowLabel || "server" in lowLabel || "single part" in lowLabel))
        }

        fun isKuttyFolderLink(href: String, label: String, pageTitleMatchOk: Boolean): Boolean {
            val lowHref = href.lowercase(Locale.US)
            val lowLabel = label.lowercase(Locale.US)
            if (isAdOrJunkServerLink(lowHref, lowLabel) || isSiteNavigationOrDirectoryPage(lowHref)) return false
            if ("?s=" in lowHref || "/search" in lowHref || "/login" in lowHref || "/register" in lowHref) return false
            val isNumericKuttyFolder = Regex(".*/kuttymovies/\\d+(?:\\.html)?$").matches(lowHref)
            val hasQualityFolderSignal = isNumericKuttyFolder ||
                "1080p" in lowLabel || "1080p" in lowHref ||
                "full hd" in lowLabel || "fhd" in lowLabel || "720p" in lowLabel || "720p" in lowHref ||
                "original" in lowLabel || "hdrip" in lowLabel || "single part" in lowLabel ||
                "/movies/" in lowHref || (isSeries && ("season" in lowLabel || "epi" in lowLabel))
            val sc = scoreKuttyTitle(label, href)
            return (hasQualityFolderSignal && (pageTitleMatchOk || sc >= 4)) || sc >= 4
        }

        suspend fun exploreKuttySubPages(topSubPages: List<Triple<Int, String, String>>, parentPageUrl: String) {
            for ((_, subParentLabel, subUrl) in topSubPages) {
                if (!visitedPages.add(subUrl)) continue
                val subHtml = fetchHtmlSmart(subUrl, parentPageUrl, 4500, allowWebView = true) ?: continue
                val subDoc = runCatching { Jsoup.parse(subHtml, subUrl) }.getOrNull() ?: continue
                val subContext = "$subParentLabel ${subDoc.title()}"
                val deepFolders = mutableListOf<Triple<Int, String, String>>()
                val seenLocal = HashSet<String>()

                for (subA in subDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                    val subHref = subA.absUrl("href").trim()
                    val subLabel = subA.text().replace(Regex("\\s+"), " ").trim()
                    if (!ConnectivityRepository.isPublicHttpUrl(subHref)) continue
                    if (isKuttyDownloadLink(subA, subHref, subLabel)) {
                        addKuttyDirectOrCollectGateway(subHref, subLabel, subContext, subUrl, subA.className())
                    } else if (subHref != subUrl && subHref !in visitedPages && seenLocal.add(subHref) &&
                        isKuttyFolderLink(subHref, subLabel, pageTitleMatchOk = true)
                    ) {
                        val dPriority = kuttyFolderPriority(subLabel, subHref)
                        if (dPriority >= 1 || Regex(".*/kuttymovies/\\d+(?:\\.html)?$").matches(subHref.lowercase(Locale.US))) {
                            deepFolders.add(Triple(dPriority, subLabel.ifBlank { subParentLabel }, subHref))
                        }
                    }
                }

                // Target 1080p first, fallback only to 720p (skip <720p folders when 1080p/720p/HD exists)
                val deepHdFiltered = deepFolders.filter { !hasSub720pMarker("${it.second} ${it.third}") }.ifEmpty { deepFolders }
                if (deepHdFiltered.isNotEmpty() && gatewayCandidates.size < 12) {
                    for ((_, deepParentLabel, deepUrl) in deepHdFiltered.sortedByDescending { it.first }.take(5)) {
                        if (!visitedPages.add(deepUrl)) continue
                        val deepHtml = fetchHtmlSmart(deepUrl, subUrl, 4200, allowWebView = true) ?: continue
                        val deepDoc = runCatching { Jsoup.parse(deepHtml, deepUrl) }.getOrNull() ?: continue
                        val deepContext = "$deepParentLabel $subParentLabel ${deepDoc.title()}"
                        val leafFolders = mutableListOf<Triple<Int, String, String>>()
                        for (da in deepDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                            val dHref = da.absUrl("href").trim()
                            val dLabel = da.text().replace(Regex("\\s+"), " ").trim()
                            if (!ConnectivityRepository.isPublicHttpUrl(dHref)) continue
                            if (isKuttyDownloadLink(da, dHref, dLabel)) {
                                addKuttyDirectOrCollectGateway(dHref, dLabel, deepContext, deepUrl, da.className())
                            } else if (dHref != deepUrl && dHref !in visitedPages && seenLocal.add(dHref) &&
                                Regex(".*/kuttymovies/\\d+(?:\\.html)?$").matches(dHref.lowercase(Locale.US))
                            ) {
                                leafFolders.add(Triple(kuttyFolderPriority(dLabel, dHref), dLabel.ifBlank { deepParentLabel }, dHref))
                            }
                        }
                        val leafHdFiltered = leafFolders.filter { !hasSub720pMarker("${it.second} ${it.third}") }.ifEmpty { leafFolders }
                        if (leafHdFiltered.isNotEmpty() && gatewayCandidates.size < 14) {
                            for ((_, leafLabel, leafUrl) in leafHdFiltered.sortedByDescending { it.first }.take(4)) {
                                if (!visitedPages.add(leafUrl)) continue
                                val leafHtml = fetchHtmlSmart(leafUrl, deepUrl, 4000, allowWebView = true) ?: continue
                                val leafDoc = runCatching { Jsoup.parse(leafHtml, leafUrl) }.getOrNull() ?: continue
                                val leafContext = "$leafLabel $deepContext"
                                for (la in leafDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                                    val lHref = la.absUrl("href").trim()
                                    val lLabel = la.text().replace(Regex("\\s+"), " ").trim()
                                    if (ConnectivityRepository.isPublicHttpUrl(lHref) && isKuttyDownloadLink(la, lHref, lLabel)) {
                                        addKuttyDirectOrCollectGateway(lHref, lLabel, leafContext, leafUrl, la.className())
                                    }
                                }
                            }
                        }
                    }
                }

                if (gatewayCandidates.size >= 12 && out.size >= 8) break
            }
        }

        suspend fun processKuttyHtmlPage(pageUrl: String, html: String, isSlugGuess: Boolean) {
            if (!visitedPages.add(pageUrl)) return
            val doc = runCatching { Jsoup.parse(html, pageUrl) }.getOrNull() ?: return
            val pageContextTitle = doc.title().ifBlank { doc.selectFirst("h1, h2, .fname")?.text().orEmpty() }.ifBlank { clean }
            val headingText = doc.select("h1, h2, div.fname, title").text()
            val isSoft404 = "not found" in headingText.lowercase(Locale.US) || "404" in pageContextTitle.lowercase(Locale.US)
            if (isSlugGuess && isSoft404) return

            val pageTitleMatches = !isSoft404 && (
                scoreKuttyTitle(pageContextTitle, pageUrl) >= 4 ||
                    (isSlugGuess && scoreKuttyTitle(headingText, pageUrl) >= 3)
                )
            if (pageTitleMatches && isSlugGuess) {
                discoveredPages[pageUrl] = pageContextTitle
            }

            val subPagesScored = mutableListOf<Triple<Int, String, String>>()
            val seenSubUrls = HashSet<String>()

            for (a in doc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                val href = a.absUrl("href").trim()
                val label = a.text().replace(Regex("\\s+"), " ").trim()
                if (!ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                val lowLabel = label.lowercase(Locale.US)
                if ("trailer" in lowLabel || "sample" in lowLabel) continue

                if (!pageTitleMatches && ("?page=" in lowHref || "&page=" in lowHref || "/page/" in lowHref ||
                        lowLabel in setOf("2", "3", "4", "next", "next >", "next >>", ">")
                        )
                ) {
                    val pNum = Regex("(?:[?&]page=|/page/)(\\d+)").find(lowHref)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (pNum != null && pNum in 2..4 && href !in visitedPages) {
                        discoveredPaginations.add(href)
                    }
                    continue
                }
                if (isAdOrJunkServerLink(lowHref, lowLabel)) continue

                if (pageTitleMatches && isKuttyDownloadLink(a, href, label)) {
                    addKuttyDirectOrCollectGateway(href, label, "$label $pageContextTitle", pageUrl, a.className())
                } else if (!pageTitleMatches && isKuttyDownloadLink(a, href, label) && scoreKuttyTitle(label, href) >= 4) {
                    addKuttyDirectOrCollectGateway(href, label, "$label $pageContextTitle", pageUrl, a.className())
                } else if (href != pageUrl && href !in visitedPages && seenSubUrls.add(href)) {
                    val titleScore = scoreKuttyTitle(label, href)
                    if (isKuttyFolderLink(href, label, pageTitleMatches) || titleScore >= 4) {
                        if (titleScore >= 4) discoveredPages[href] = label.ifBlank { pageContextTitle }
                        val priority = kuttyFolderPriority(label, href) + (titleScore * 2)
                        subPagesScored.add(Triple(priority, label.ifBlank { pageContextTitle }, href))
                    }
                }
            }

            if (subPagesScored.isNotEmpty() && gatewayCandidates.size < 10) {
                exploreKuttySubPages(subPagesScored.sortedByDescending { it.first }.take(6), pageUrl)
            }
        }

        // Fast-path: reuse cached discovered KuttyMovies pages if available
        val cachedPages = getDiscoveredTopicPages("kuttymovies", normTarget, year)
        if (cachedPages.isNotEmpty()) {
            val cachedFetched = coroutineScope {
                cachedPages.take(4).map { (_, u) ->
                    val targetUrl = rewriteUrlToActiveMirror("kuttymovies", u)
                    async { targetUrl to fetchHtmlSmart(targetUrl, activeMirrors["kuttymovies"].orEmpty(), 4200, allowWebView = true) }
                }.awaitAll()
            }
            for ((u, h) in cachedFetched) {
                if (!h.isNullOrBlank()) processKuttyHtmlPage(u, h, isSlugGuess = true)
            }
        }

        suspend fun runBatchPaths(paths: List<String>, batchSize: Int = 5) {
            for (batch in paths.chunked(batchSize)) {
                if (gatewayCandidates.size >= 8 || out.size >= 8) break
                val fetched = coroutineScope {
                    batch.map { path ->
                        async {
                            val res = fetchWithMirrorFailover("kuttymovies", path, context, timeoutMs = 4200, allowWebViewOnBackup = true)
                            path to res
                        }
                    }.awaitAll()
                }
                for ((path, res) in fetched) {
                    if (gatewayCandidates.size >= 8 || out.size >= 8) break
                    val (origin, html) = res ?: continue
                    val pageUrl = "$origin$path"
                    val isSlug = slugTokens.any { it.length >= 2 && (path.contains("_$it") || path.contains("/$it") || path.contains("-$it")) }
                    processKuttyHtmlPage(pageUrl, html, isSlugGuess = isSlug)
                }
            }
        }

        if (gatewayCandidates.isEmpty() && out.isEmpty()) {
            runBatchPaths((slugPaths + primaryIndexPaths).toList(), batchSize = 5)
        }

        if ((gatewayCandidates.isEmpty() && out.isEmpty()) || (allowDeepFallback && gatewayCandidates.size < 2)) {
            val extraPaginatedPaths = discoveredPaginations
                .mapNotNull { u ->
                    runCatching {
                        val uri = URI.create(u)
                        val p = uri.rawPath.orEmpty()
                        val q = uri.rawQuery?.let { "?$it" }.orEmpty()
                        (p + q).takeIf { it.startsWith("/") }
                    }.getOrNull()
                }
                .take(5)
            val phase2 = (deepIndexPaths + extraPaginatedPaths).filter { it !in slugPaths && it !in primaryIndexPaths }
            runBatchPaths(phase2, batchSize = 5)
        }

        if (gatewayCandidates.isEmpty() && out.isEmpty() && allowDeepFallback) {
            val ddgHits = searchSiteViaDuckDuckGo(
                sourceKey = "kuttymovies",
                targetTitle = clean,
                year = year,
                domainHints = listOf("kuttymovies.love", "kuttymovies")
            )
            if (ddgHits.isNotEmpty()) {
                val ddgFetched = coroutineScope {
                    ddgHits.take(4).map { (label, u) ->
                        async { Triple(label, u, fetchHtmlSmart(u, activeMirrors["kuttymovies"].orEmpty(), 4200, allowWebView = true)) }
                    }.awaitAll()
                }
                for ((label, u, h) in ddgFetched) {
                    if (gatewayCandidates.size >= 8) break
                    if (!h.isNullOrBlank()) {
                        discoveredPages[u] = label
                        processKuttyHtmlPage(u, h, isSlugGuess = true)
                    }
                }
            }
        }

        // Expand ALL KuttyMovies /download/ & /movies/download/ & kuttyload server pages in parallel to get Server 1, Server 2, Server 3, etc.
        if (gatewayCandidates.isNotEmpty()) {
            expandSiteDownloadPageServers(
                candidates = gatewayCandidates,
                season = season,
                episode = episode,
                isSeries = isSeries,
                out = out,
                seenUrls = seenUrls,
                visitedGateways = visitedPages
            )
        }

        if (discoveredPages.isNotEmpty() && out.isNotEmpty()) {
            putDiscoveredTopicPages(
                "kuttymovies",
                normTarget,
                year,
                discoveredPages.entries.map { (u, lbl) -> lbl to u }
            )
        }

        return out
            .sortedWith(
                compareByDescending<MovieStreamOption> { it.qualityRank }
                    .thenByDescending { !it.directUrl.isNullOrBlank() }
            )
            .take(if (isSeries && season == 0) 140 else 48)
    }

    private suspend fun scrapeSiteSourceByRoutes(
        sourceKey: String,
        variants: List<String>,
        clean: String,
        normTarget: String,
        year: String?,
        season: Int,
        episode: Int,
        context: Context?,
        isSeries: Boolean,
        isDubbed: Boolean
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val provider = if (sourceKey == "isaidub") "isaiDub" else "Moviesda"
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        val candidatePages = mutableListOf<Pair<String, String>>()
        val seenHrefs = HashSet<String>()
        val visitedTraversal = HashSet<String>()
        val gatewayCandidates = mutableListOf<RawDownloadPageCandidate>()
        val seenGatewayUrls = HashSet<String>()
        var activeBase = activeMirrors[sourceKey].orEmpty()

        val cachedPages = getDiscoveredTopicPages(sourceKey, normTarget, year)
        if (cachedPages.isNotEmpty()) {
            candidatePages.addAll(cachedPages.map { (t, u) -> t to rewriteUrlToActiveMirror(sourceKey, u) })
        }

        val slugPaths = LinkedHashSet<String>()
        val indexPaths = LinkedHashSet<String>()
        val paginationPaths = LinkedHashSet<String>()
        val curYrStr = currentCalendarYear().toString()

        val alphaChars = LinkedHashSet<Char>().apply {
            variants.forEach { v -> v.firstOrNull { it.isLetter() }?.let { add(it) } }
        }

        for (variant in variants) {
            val hSlug = variant.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')
            val encQ = encodeUrl(if (season > 0) "$variant season $season" else variant)
            if (sourceKey == "moviesda") {
                if (hSlug.length >= 2) {
                    if (isSeries) {
                        if (cleanYr.isNotEmpty()) {
                            slugPaths.add("/$hSlug-$cleanYr-tamil-web-series/")
                            slugPaths.add("/$hSlug-$cleanYr-web-series/")
                        }
                        slugPaths.add("/$hSlug-tamil-web-series/")
                        slugPaths.add("/$hSlug-tamil-web-series-download/")
                        slugPaths.add("/$hSlug-web-series/")
                        slugPaths.add("/$hSlug-season-01-web-series/")
                    } else {
                        if (cleanYr.isNotEmpty()) {
                            slugPaths.add("/$hSlug-$cleanYr-tamil-movie/")
                            slugPaths.add("/$hSlug-$cleanYr-movie/")
                            slugPaths.add("/$hSlug-$cleanYr-tamil-dubbed-movie/")
                        }
                        slugPaths.add("/$hSlug-tamil-movie/")
                        slugPaths.add("/$hSlug-movie/")
                        slugPaths.add("/$hSlug-1080p-hd-movie-1/")
                        slugPaths.add("/$hSlug-original-movie/")
                    }
                }
                indexPaths.add("/brave-search.php?q=$encQ")
                if (isSeries) {
                    indexPaths.add(SiteRouteMap.MOVIESDA_TAMIL_WEB_SERIES)
                    paginationPaths.add("${SiteRouteMap.MOVIESDA_TAMIL_WEB_SERIES}?get-page=2")
                    paginationPaths.add("${SiteRouteMap.MOVIESDA_TAMIL_WEB_SERIES}?get-page=3")
                    indexPaths.add(SiteRouteMap.MOVIESDA_LATEST_UPDATES)
                } else {
                    if (cleanYr.isNotEmpty()) {
                        val yp = SiteRouteMap.moviesdaYearPath(cleanYr)
                        indexPaths.add(yp)
                        paginationPaths.add("${yp}?get-page=2")
                        paginationPaths.add("${yp}?get-page=3")
                    }
                    indexPaths.add(SiteRouteMap.MOVIESDA_LATEST_UPDATES)
                    indexPaths.add(SiteRouteMap.moviesdaYearPath(curYrStr))
                    indexPaths.add(SiteRouteMap.MOVIESDA_COLLECTIONS)
                    indexPaths.add(SiteRouteMap.MOVIESDA_DUBBED)
                }
                for (ch in alphaChars) {
                    val lp = SiteRouteMap.moviesdaLetterPath(ch)
                    indexPaths.add(lp)
                    paginationPaths.add("${lp}?get-page=2")
                    paginationPaths.add("${lp}?get-page=3")
                    paginationPaths.add("${lp}?get-page=4")
                }
                indexPaths.add("/")
            } else {
                if (hSlug.length >= 2) {
                    if (isSeries) {
                        if (cleanYr.isNotEmpty()) {
                            slugPaths.add("/movie/$hSlug-$cleanYr-tamil-dubbed-web-series/")
                            slugPaths.add("/movie/$hSlug-$cleanYr-web-series/")
                        }
                        slugPaths.add("/movie/$hSlug-tamil-dubbed-web-series/")
                        slugPaths.add("/movie/$hSlug-tamil-dubbed-web-series-download/")
                        slugPaths.add("/movie/$hSlug-web-series/")
                        if (season > 0) slugPaths.add("/movie/$hSlug-movie-season-${season.toString().padStart(2, '0')}/")
                    } else {
                        if (cleanYr.isNotEmpty()) {
                            slugPaths.add("/movie/$hSlug-$cleanYr-tamil-dubbed-movie/")
                            slugPaths.add("/movie/$hSlug-$cleanYr-movie/")
                        }
                        slugPaths.add("/movie/$hSlug-tamil-dubbed-movie/")
                        slugPaths.add("/movie/$hSlug-movie-original/")
                        slugPaths.add("/movie/$hSlug-movie-1080p-hd/")
                        slugPaths.add("/movie/$hSlug/")
                        slugPaths.add("/$hSlug-tamil-dubbed-movie/")
                    }
                }
                if (isSeries) {
                    indexPaths.add(SiteRouteMap.ISAIDUB_DUBBED_SERIES)
                    paginationPaths.add("${SiteRouteMap.ISAIDUB_DUBBED_SERIES}?get-page=2")
                    paginationPaths.add("${SiteRouteMap.ISAIDUB_DUBBED_SERIES}?get-page=3")
                    paginationPaths.add("${SiteRouteMap.ISAIDUB_DUBBED_SERIES}?get-page=4")
                    indexPaths.add(SiteRouteMap.ISAIDUB_RECENT_UPDATES)
                } else {
                    indexPaths.add(SiteRouteMap.ISAIDUB_RECENT_UPDATES)
                    if (cleanYr.isNotEmpty()) {
                        val yp = SiteRouteMap.isaidubYearPath(cleanYr)
                        indexPaths.add(yp)
                        paginationPaths.add("${yp}?get-page=2")
                        paginationPaths.add("${yp}?get-page=3")
                    }
                    indexPaths.add(SiteRouteMap.isaidubYearPath(curYrStr))
                    indexPaths.add(SiteRouteMap.ISAIDUB_COLLECTIONS)
                    indexPaths.add(SiteRouteMap.ISAIDUB_ENGLISH)
                }
                for (ch in alphaChars) {
                    val lp = SiteRouteMap.isaidubLetterPath(ch)
                    indexPaths.add(lp)
                    paginationPaths.add("${lp}?get-page=2")
                    paginationPaths.add("${lp}?get-page=3")
                    paginationPaths.add("${lp}?get-page=4")
                }
                indexPaths.add("/")
            }
        }

        fun scoreAnchorCandidate(text: String, href: String): Int {
            val urlHint = sanitizeUrlPathForTag(href)
            return maxOf(
                scoreSearchTitleMatch(text, clean, year),
                scoreSearchTitleMatch(urlHint, clean, year),
                variants.maxOfOrNull { v ->
                    maxOf(
                        scoreSearchTitleMatch(text, v, year),
                        scoreSearchTitleMatch(urlHint, v, year)
                    )
                } ?: -1
            )
        }

        fun parseCandidatePageHtml(cPath: String, origin: String, html: String, allowDirectSlugCheck: Boolean) {
            if (activeBase.isBlank()) activeBase = origin
            val pageFullUrl = "$origin$cPath"
            val doc = runCatching { Jsoup.parse(html, pageFullUrl) }.getOrNull() ?: return
            if (allowDirectSlugCheck) {
                val h1Text = doc.selectFirst("h1, h2, .entry-title")?.text().orEmpty()
                val pageTitle = doc.title().ifBlank { h1Text }.ifBlank { clean }
                val combinedHeading = "$pageTitle $h1Text".trim()
                val lowHead = combinedHeading.lowercase(Locale.US)
                val looksLike404 = "404" in lowHead || "not found" in lowHead || "page not found" in lowHead
                val titleScore = maxOf(
                    scoreSearchTitleMatch(combinedHeading, clean, year),
                    variants.maxOfOrNull { scoreSearchTitleMatch(combinedHeading, it, year) } ?: -1
                )
                val hasMediaLinks = doc.select("div.f a[href], a.dwnLink[href], a[href*='/download/'], a[href*='/movie/']").isNotEmpty()
                if (!looksLike404 && titleScore >= 4 && hasMediaLinks && seenHrefs.add(pageFullUrl)) {
                    candidatePages.add(combinedHeading to pageFullUrl)
                    return
                }
            }

            for (pgA in doc.select("a[href*='get-page='], .pagination a[href], a.next[href]")) {
                val pHref = pgA.absUrl("href").trim()
                val pUri = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(pHref)) }.getOrNull() ?: continue
                val relPath = "${pUri.rawPath ?: "/"}${pUri.rawQuery?.let { "?$it" }.orEmpty()}"
                if (relPath.startsWith("/") && paginationPaths.size < 14) paginationPaths.add(relPath)
            }

            for (a in doc.select("div.f a[href], a[href]")) {
                val text = a.text().replace(Regex("\\s+"), " ").trim()
                val href = a.absUrl("href").trim()
                if (text.isEmpty() || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                val lowTxt = text.lowercase(Locale.US)
                if (isAdOrJunkServerLink(lowHref, lowTxt) || isSiteNavigationOrDirectoryPage(lowHref)) continue
                val matchScore = scoreAnchorCandidate(text, href)
                if (matchScore >= 4 && seenHrefs.add(href)) {
                    candidatePages.add(text to href)
                }
            }
        }

        suspend fun probeBatch(pathsBatch: List<String>, allowDirectSlugCheck: Boolean, timeout: Int = 4200) {
            for (chunk in pathsBatch.chunked(5)) {
                if (candidatePages.size >= 4) break
                val results = coroutineScope {
                    chunk.map { cPath ->
                        async {
                            val res = fetchWithMirrorFailover(sourceKey, cPath, context, timeoutMs = timeout, allowWebViewOnBackup = false)
                            if (res != null) Triple(cPath, res.first, res.second) else null
                        }
                    }.awaitAll().filterNotNull()
                }
                for ((cPath, origin, html) in results) {
                    parseCandidatePageHtml(cPath, origin, html, allowDirectSlugCheck)
                }
            }
        }

        if (candidatePages.isEmpty() && slugPaths.isNotEmpty()) {
            probeBatch(slugPaths.take(6), allowDirectSlugCheck = true, timeout = 3800)
        }

        if (candidatePages.isEmpty()) {
            probeBatch(indexPaths.toList(), allowDirectSlugCheck = false, timeout = 4400)
        }

        if (candidatePages.isEmpty()) {
            val ddgDomains = if (sourceKey == "moviesda") listOf("moviesda38.com", "moviesda") else listOf("isaidubmovies.com", "isaidub")
            coroutineScope {
                val ddgTask = async { searchSiteViaDuckDuckGo(sourceKey, clean, year, ddgDomains) }
                probeBatch(paginationPaths.take(8), allowDirectSlugCheck = false, timeout = 4000)
                if (candidatePages.isEmpty()) {
                    for ((t, u) in ddgTask.await()) {
                        if (seenHrefs.add(u)) candidatePages.add(t to u)
                    }
                } else {
                    ddgTask.cancel()
                }
            }
        }

        if (candidatePages.isEmpty()) return emptyList()
        putDiscoveredTopicPages(sourceKey, normTarget, year, candidatePages)

        val base = activeBase.ifBlank { activeMirrors[sourceKey].orEmpty() }
        val prioritizedPages = candidatePages
            .sortedByDescending { (pTitle, pHref) ->
                var score = kuttyFolderPriority(pTitle, pHref) + (scoreSearchTitleMatch(pTitle, clean, year) * 3)
                if (isSeries && ("web-series" in pHref.lowercase(Locale.US) || "season" in pHref.lowercase(Locale.US))) score += 8
                score
            }
            .take(5)

        fun isLeafDownloadUrl(lowHref: String, lowTxt: String, cls: String): Boolean =
            VIDEO_EXTRACT_RE.matcher(lowHref).find() ||
                "/download/" in lowHref ||
                "/download-page/" in lowHref ||
                "dwnlink" in cls ||
                TERMINAL_VIDEO_HOSTS.any { it in lowHref } ||
                SITE_SERVER_GATEWAY_HOSTS.any { it in lowHref } ||
                ("download server" in lowTxt)

        fun isTraversableFolder(a: org.jsoup.nodes.Element, lowHref: String, lowTxt: String): Boolean {
            if (isAdOrJunkServerLink(lowHref, lowTxt) || isSiteNavigationOrDirectoryPage(lowHref)) return false
            if ("?get-page=" in lowHref) return false
            val inFolderDiv = a.parent()?.hasClass("f") == true || a.closest("div.f, div.line, li, td") != null
            return inFolderDiv || "season" in lowTxt || "season-" in lowHref ||
                "episode" in lowTxt || "epi" in lowTxt || "part" in lowTxt ||
                "1080p" in lowTxt || "1080p" in lowHref || "720p" in lowTxt || "720p" in lowHref ||
                "480p" in lowTxt || "original" in lowTxt || "original" in lowHref ||
                "hd" in lowTxt || "fhd" in lowTxt || "server" in lowTxt ||
                "/movie/" in lowHref || "web-series" in lowHref || "download" in lowHref
        }

        fun collectOrRecordOption(href: String, txt: String, contextTitle: String, referer: String, cssClass: String) {
            if (isMultiServerGatewayUrl(href, txt, cssClass)) {
                if (seenGatewayUrls.add(href)) {
                    gatewayCandidates.add(
                        RawDownloadPageCandidate(
                            url = href,
                            label = txt,
                            parentContext = contextTitle,
                            referer = referer,
                            provider = provider,
                            sourceKey = sourceKey
                        )
                    )
                }
                return
            }

            if (!seenHrefs.add("res:$href") || !seenHrefs.add(href)) return
            val q = resolveQualityWithContext("$txt $href", contextTitle)
            if (isSub720pQualityLabel(q) && hasSub720pMarker("$txt $href $contextTitle")) return
            val isDirect = isTrueDirectVideoUrl(href)
            val ctxSeasonHint = extractTopicSeasonHint("$contextTitle $href") ?: 1
            val parsed = parseEpisodeTag("$txt ${sanitizeUrlPathForTag(href)} $contextTitle", defaultSeason = ctxSeasonHint)
            val epBadge = parsed?.let {
                "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
            }
            val qBadge = if (q == "1080p") "1080p Full HD" else q
            val srvName = inferHostDisplayName(href, txt)
            out.add(
                MovieStreamOption(
                    id = "${sourceKey}_${Math.abs(href.hashCode())}",
                    title = "$txt · $provider",
                    displayTitle = listOfNotNull(epBadge, qBadge, srvName, provider).joinToString(" · "),
                    sourceAddon = provider,
                    providerName = provider,
                    qualityLabel = q,
                    qualityRank = qualityRank(q),
                    directUrl = if (isDirect) href else null,
                    pendingResolveUrl = if (!isDirect) href else null,
                    needsResolve = !isDirect,
                    referer = referer,
                    isTamilOrDual = true,
                    season = parsed?.season ?: ctxSeasonHint.takeIf { isSeries },
                    episode = parsed?.episodeStart?.takeIf { it > 0 },
                    episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                    attachmentTag = if (isDirect) "Direct Link" else srvName
                )
            )
        }

        // Traverse up to 4 hops: Series/Movie -> Season/Quality (1080p, 720p, Original) -> /download/...
        suspend fun traverseNode(url: String, referer: String, contextTitle: String, depth: Int) {
            val maxDepth = if (isSeries) 4 else 3
            if (depth > maxDepth || !visitedTraversal.add(url)) return
            val html = fetchHtmlSmart(url, referer, 4600, allowWebView = true) ?: return
            val doc = runCatching { Jsoup.parse(html, url) }.getOrNull() ?: return
            val nextFolders = mutableListOf<Triple<Int, String, String>>()
            val localSeasonHint = extractTopicSeasonHint("$contextTitle $url") ?: 1

            for (el in doc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                val eTxt = el.text().replace(Regex("\\s+"), " ").trim()
                val eHref = el.absUrl("href").trim()
                if (eTxt.length < 2 || !ConnectivityRepository.isPublicHttpUrl(eHref)) continue
                val lowTxt = eTxt.lowercase(Locale.US)
                val lowHref = eHref.lowercase(Locale.US)
                if (isAdOrJunkServerLink(lowHref, lowTxt) || isSiteNavigationOrDirectoryPage(lowHref)) continue

                if (season > 0 && episode > 0) {
                    val epScore = episodeMatchScore("$eTxt ${sanitizeUrlPathForTag(eHref)}", season, episode, defaultSeason = localSeasonHint)
                    if (epScore < 0) continue
                } else if (season > 0) {
                    val sHint = extractTopicSeasonHint("$eTxt $eHref")
                    if (sHint != null && sHint != season) continue
                }

                val cls = el.className().lowercase(Locale.US)
                if (isLeafDownloadUrl(lowHref, lowTxt, cls)) {
                    collectOrRecordOption(eHref, eTxt, "$contextTitle $eTxt", url, cls)
                } else if (depth < maxDepth && eHref != url && eHref !in visitedTraversal && isTraversableFolder(el, lowHref, lowTxt)) {
                    var prio = kuttyFolderPriority(eTxt, eHref)
                    if (season > 0 && "season-${season.toString().padStart(2, '0')}" in lowHref) prio += 12
                    if ("download" in lowHref) prio += 8
                    nextFolders.add(Triple(prio, eTxt, eHref))
                }
            }

            val maxGatewaysNeeded = if (isSeries && season == 0) 60 else 10
            if (nextFolders.isNotEmpty() && gatewayCandidates.size < maxGatewaysNeeded) {
                val filteredFolders = if (!isSeries || season > 0) {
                    nextFolders.filter { !hasSub720pMarker("${it.second} ${it.third}") }.ifEmpty { nextFolders }
                } else nextFolders
                val orderedFolders = if (isSeries && season == 0) {
                    filteredFolders.sortedWith(
                        compareBy<Triple<Int, String, String>> { (_, fTitle, fUrl) ->
                            val epTag = parseEpisodeTag("$fTitle ${sanitizeUrlPathForTag(fUrl)}", defaultSeason = localSeasonHint)
                            epTag?.season ?: 99
                        }.thenBy { (_, fTitle, fUrl) ->
                            val epTag = parseEpisodeTag("$fTitle ${sanitizeUrlPathForTag(fUrl)}", defaultSeason = localSeasonHint)
                            epTag?.episodeStart ?: Int.MAX_VALUE
                        }.thenByDescending { it.first }
                    )
                } else {
                    filteredFolders.sortedByDescending { it.first }
                }
                val limit = if (isSeries && season == 0 && depth <= 3) 30 else 6
                for ((_, fTitle, fUrl) in orderedFolders.take(limit)) {
                    traverseNode(fUrl, url, "$contextTitle $fTitle", depth + 1)
                    if (gatewayCandidates.size >= maxGatewaysNeeded) break
                }
            }
        }

        for ((pageTitle, pageHref) in prioritizedPages) {
            traverseNode(pageHref, "$base/", pageTitle, depth = 1)
            if (!isSeries && gatewayCandidates.size >= 10) break
        }

        // Expand ALL collected /download/, /download-page/, moviespage, dubpage, dubmv links in parallel to retrieve Server 1, Server 2, Server 3, etc.
        if (gatewayCandidates.isNotEmpty()) {
            val expandSeen = HashSet<String>(seenHrefs)
            expandSiteDownloadPageServers(
                candidates = gatewayCandidates,
                season = season,
                episode = episode,
                isSeries = isSeries,
                out = out,
                seenUrls = expandSeen,
                visitedGateways = visitedTraversal
            )
        }

        if (out.isEmpty()) {
            for ((text, href) in prioritizedPages) {
                if (season > 0 && episode > 0 && episodeMatchScore(text, season, episode) < 0) continue
                val q = extractQuality("$text $href")
                val parsedFallback = parseEpisodeTag("$text ${sanitizeUrlPathForTag(href)}")
                out.add(
                    MovieStreamOption(
                        id = "${sourceKey}_${Math.abs(href.hashCode())}",
                        title = "$text · Direct MP4",
                        displayTitle = "$q · $provider",
                        sourceAddon = provider,
                        providerName = provider,
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        pendingResolveUrl = href,
                        needsResolve = true,
                        referer = "$base/",
                        isTamilOrDual = true,
                        season = parsedFallback?.season,
                        episode = parsedFallback?.episodeStart?.takeIf { it > 0 },
                        episodeEnd = parsedFallback?.episodeEnd?.takeIf { it > 0 }
                    )
                )
                if (out.size >= 4) break
            }
        }
        return out.sortedWith(
            compareByDescending<MovieStreamOption> { it.qualityRank }
                .thenByDescending { !it.directUrl.isNullOrBlank() }
        ).take(if (isSeries && season == 0) 150 else 48)
    }

    private suspend fun searchMoviesdaOrIsaiDub(
        title: String,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null,
        isSeries: Boolean = false,
        isDubbed: Boolean = false,
        year: String? = null
    ): List<MovieStreamOption> = coroutineScope {
        val variants = buildSearchQueryVariants(title).take(3)
        val clean = variants.first()
        val normTarget = normalizeTitle(clean)
        if (normTarget.isEmpty()) return@coroutineScope emptyList()

        // Search BOTH Moviesda and isaiDub in parallel so every available quality & server mirror from both sites is returned
        val primaryKey = if (isDubbed) "isaidub" else "moviesda"
        val secondaryKey = if (isDubbed) "moviesda" else "isaidub"

        val primaryTask = async {
            runCatching {
                scrapeSiteSourceByRoutes(
                    sourceKey = primaryKey,
                    variants = variants,
                    clean = clean,
                    normTarget = normTarget,
                    year = year,
                    season = season,
                    episode = episode,
                    context = context,
                    isSeries = isSeries,
                    isDubbed = isDubbed
                )
            }.getOrDefault(emptyList())
        }
        val secondaryTask = async {
            runCatching {
                scrapeSiteSourceByRoutes(
                    sourceKey = secondaryKey,
                    variants = variants,
                    clean = clean,
                    normTarget = normTarget,
                    year = year,
                    season = season,
                    episode = episode,
                    context = context,
                    isSeries = isSeries,
                    isDubbed = isDubbed
                )
            }.getOrDefault(emptyList())
        }
        (primaryTask.await() + secondaryTask.await())
    }

    private suspend fun scrapeDirectWebsiteTopic(
        rawUrl: String,
        title: String,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val low = rawUrl.lowercase(Locale.US)
        if ("tamilmv" in low || "tamilblasters" in low) {
            return scrapeForumTopicLinks(rawUrl, season, episode, context)
        }
        val sourceKey = when {
            "moviesda" in low -> "moviesda"
            "isaidub" in low -> "isaidub"
            "kuttymovies" in low -> "kuttymovies"
            "netmirror" in low || "netfree" in low || "net20." in low || "net22." in low || "net50." in low || "net51." in low -> "netmirror"
            else -> ""
        }
        val shortKey = when (sourceKey) {
            "kuttymovies" -> "kutty"
            "" -> "topic"
            else -> sourceKey
        }
        val provider = MIRROR_LABELS[sourceKey]?.first ?: "Direct Mirror"
        val effectiveUrl = if (sourceKey.isNotEmpty()) rewriteUrlToActiveMirror(sourceKey, rawUrl) else rawUrl
        val html = fetchHtmlSmart(effectiveUrl, extractOrigin(effectiveUrl)?.let { "$it/" }, 6500, allowWebView = true)
            ?: return emptyList()
        val doc = runCatching { Jsoup.parse(html, effectiveUrl) }.getOrNull() ?: return emptyList()

        val out = mutableListOf<MovieStreamOption>()
        val seen = HashSet<String>()
        val subPages = mutableListOf<Pair<String, String>>()
        val gatewayCandidates = mutableListOf<RawDownloadPageCandidate>()
        val seenGatewayUrls = HashSet<String>()
        val topicHeading = doc.selectFirst("h1, h2, .entry-title, title")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        val topicSeasonHint = extractTopicSeasonHint("$title $topicHeading $effectiveUrl")
        val defaultSeason = topicSeasonHint ?: 1

        val unescapedHtml = html.replace("\\/", "/")
        val vm = VIDEO_EXTRACT_RE.matcher(unescapedHtml)
        while (vm.find() && out.size < 8) {
            val media = vm.group(1)?.let { resolveMaybeRelativeUrl(effectiveUrl, it) } ?: continue
            if (isNonDirectWrapperUrl(media) || !seen.add(media)) continue
            val q = extractQuality("$media $title")
            if (isSub720pQualityLabel(q) && hasSub720pMarker("$media $title")) continue
            val parsed = parseEpisodeTag("$title ${sanitizeUrlPathForTag(media)}", defaultSeason = defaultSeason)
            out.add(
                MovieStreamOption(
                    id = "topic_${Math.abs(media.hashCode())}",
                    title = "$title · $provider",
                    displayTitle = "$q · Direct MP4 · $provider",
                    sourceAddon = provider,
                    providerName = provider,
                    qualityLabel = q,
                    qualityRank = qualityRank(q),
                    directUrl = media,
                    referer = effectiveUrl,
                    userAgent = ConnectivityRepository.DESKTOP_BROWSER_UA,
                    isTamilOrDual = true,
                    season = parsed?.season ?: topicSeasonHint,
                    episode = parsed?.episodeStart?.takeIf { it > 0 },
                    episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 }
                )
            )
        }

        for (a in doc.select("div.f a[href], a.dwnLink[href], a[href], iframe[src]")) {
            val href = (a.absUrl("href").ifBlank { a.absUrl("src") }).trim()
            val txt = a.text().replace(Regex("\\s+"), " ").trim()
            if (!ConnectivityRepository.isPublicHttpUrl(href)) continue
            val lowHref = href.lowercase(Locale.US)
            val lowTxt = txt.lowercase(Locale.US)
            if (isAdOrJunkServerLink(lowHref, lowTxt) || isSiteNavigationOrDirectoryPage(lowHref)) continue
            val checkText = "$txt ${sanitizeUrlPathForTag(href)}".trim()
            if (season > 0 && episode > 0 && checkText.isNotBlank() &&
                episodeMatchScore(checkText, season, episode, defaultSeason = defaultSeason) < 0
            ) continue

            val cls = a.className().lowercase(Locale.US)
            if (isMultiServerGatewayUrl(href, txt, cls)) {
                if (seenGatewayUrls.add(href)) {
                    gatewayCandidates.add(
                        RawDownloadPageCandidate(
                            url = href,
                            label = txt,
                            parentContext = "$topicHeading $title",
                            referer = effectiveUrl,
                            provider = provider,
                            sourceKey = shortKey
                        )
                    )
                }
                continue
            }

            if (!seen.add(href)) continue
            val isMediaOrHost = VIDEO_EXTRACT_RE.matcher(href).find() ||
                TERMINAL_VIDEO_HOSTS.any { it in lowHref } ||
                "1080p" in lowTxt || "720p" in lowTxt || "mp4" in lowTxt || "single part" in lowTxt

            if (isMediaOrHost && "/movies/" !in lowHref && !lowHref.endsWith(".html")) {
                val q = extractQuality("$txt $title $lowHref")
                if (isSub720pQualityLabel(q) && hasSub720pMarker("$txt $lowHref")) continue
                val isDirect = isTrueDirectVideoUrl(href)
                val parsed = parseEpisodeTag("$txt ${sanitizeUrlPathForTag(href)} $topicHeading", defaultSeason = defaultSeason)
                val epLabel = parsed?.let {
                    if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} E${it.episodeStart.toString().padStart(2, '0')}-${it.episodeEnd.toString().padStart(2, '0')}"
                    else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
                }
                val srvName = inferHostDisplayName(href, txt)
                out.add(
                    MovieStreamOption(
                        id = "topic_${Math.abs(href.hashCode())}",
                        title = txt.ifBlank { "$title · $provider" },
                        displayTitle = listOfNotNull(epLabel, q, srvName, provider).joinToString(" · "),
                        sourceAddon = provider,
                        providerName = provider,
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = if (isDirect) href else null,
                        pendingResolveUrl = if (!isDirect) href else null,
                        needsResolve = !isDirect,
                        referer = effectiveUrl,
                        isTamilOrDual = true,
                        season = parsed?.season ?: topicSeasonHint,
                        episode = parsed?.episodeStart?.takeIf { it > 0 },
                        episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                        attachmentTag = if (isDirect) "Direct Link" else srvName
                    )
                )
            } else if (
                (a.parent()?.hasClass("f") == true || "server" in lowTxt || "download" in lowTxt ||
                    "episode" in lowTxt || "epi" in lowTxt || "season" in lowTxt ||
                    "1080p" in lowTxt || "full hd" in lowTxt || "fhd" in lowTxt || "original" in lowTxt ||
                    isMediaOrHost) &&
                subPages.none { it.second == href }
            ) {
                subPages.add(txt to href)
            }
        }

        val wantFullSeriesSubPages = episode == 0
        if (subPages.isNotEmpty()) {
            val prioritizedSubPages = if (wantFullSeriesSubPages) {
                subPages.sortedWith(
                    compareBy<Pair<String, String>> { (subTxt, subUrl) ->
                        val p = parseEpisodeTag("$subTxt ${sanitizeUrlPathForTag(subUrl)}", defaultSeason = defaultSeason)
                        p?.season ?: 99
                    }.thenBy { (subTxt, subUrl) ->
                        val p = parseEpisodeTag("$subTxt ${sanitizeUrlPathForTag(subUrl)}", defaultSeason = defaultSeason)
                        p?.episodeStart ?: Int.MAX_VALUE
                    }.thenByDescending { (subTxt, subUrl) -> kuttyFolderPriority(subTxt, subUrl) }
                ).take(30)
            } else {
                subPages
                    .filter { (subTxt, subUrl) -> !hasSub720pMarker("$subTxt $subUrl") }
                    .ifEmpty { subPages }
                    .sortedByDescending { (subTxt, subUrl) -> kuttyFolderPriority(subTxt, subUrl) }
                    .take(8)
            }
            for ((subTxt, subUrl) in prioritizedSubPages) {
                val subHtml = fetchHtmlSmart(subUrl, effectiveUrl, 5000, allowWebView = true) ?: continue
                val subDoc = runCatching { Jsoup.parse(subHtml, subUrl) }.getOrNull() ?: continue
                val subSeasonDefault = extractTopicSeasonHint("$subTxt $subUrl") ?: defaultSeason
                for (sa in subDoc.select("div.f a[href], a.dwnLink[href], a[href], video source[src], iframe[src]")) {
                    val sHref = (sa.absUrl("href").ifBlank { sa.absUrl("src") }).trim()
                    val sTxt = sa.text().replace(Regex("\\s+"), " ").trim()
                    if (!ConnectivityRepository.isPublicHttpUrl(sHref)) continue
                    val lowS = "$sTxt $sHref".lowercase(Locale.US)
                    if (isAdOrJunkServerLink(sHref.lowercase(Locale.US), sTxt.lowercase(Locale.US)) ||
                        isSiteNavigationOrDirectoryPage(sHref.lowercase(Locale.US))
                    ) continue
                    val sCheck = "$sTxt $subTxt ${sanitizeUrlPathForTag(sHref)}".trim()
                    if (season > 0 && episode > 0 && episodeMatchScore(sCheck, season, episode, defaultSeason = subSeasonDefault) < 0) continue

                    val cls = sa.className().lowercase(Locale.US)
                    if (isMultiServerGatewayUrl(sHref, sTxt, cls)) {
                        if (seenGatewayUrls.add(sHref)) {
                            gatewayCandidates.add(
                                RawDownloadPageCandidate(
                                    url = sHref,
                                    label = sTxt,
                                    parentContext = "$subTxt $topicHeading $title",
                                    referer = subUrl,
                                    provider = provider,
                                    sourceKey = shortKey
                                )
                            )
                        }
                        continue
                    }

                    if (!seen.add(sHref)) continue
                    if (VIDEO_EXTRACT_RE.matcher(sHref).find() ||
                        TERMINAL_VIDEO_HOSTS.any { it in lowS } ||
                        SITE_SERVER_GATEWAY_HOSTS.any { it in lowS } ||
                        ("720p" in lowS || "1080p" in lowS || "mp4" in lowS || "server" in lowS)
                    ) {
                        val q = resolveQualityWithContext("$sTxt $sHref", "$subTxt $title")
                        if (isSub720pQualityLabel(q) && hasSub720pMarker("$sTxt $sHref $subTxt")) continue
                        val isDirect = isTrueDirectVideoUrl(sHref)
                        val parsed = parseEpisodeTag("$sTxt ${sanitizeUrlPathForTag(sHref)} $subTxt ${sanitizeUrlPathForTag(subUrl)}", defaultSeason = subSeasonDefault)
                        val epLabel = parsed?.let {
                            if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} E${it.episodeStart.toString().padStart(2, '0')}-${it.episodeEnd.toString().padStart(2, '0')}"
                            else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
                        }
                        val srvName = inferHostDisplayName(sHref, sTxt)
                        out.add(
                            MovieStreamOption(
                                id = "topic_${Math.abs(sHref.hashCode())}",
                                title = sTxt.ifBlank { subTxt.ifBlank { "$title · $provider" } },
                                displayTitle = listOfNotNull(epLabel, q, srvName, provider).joinToString(" · "),
                                sourceAddon = provider,
                                providerName = provider,
                                qualityLabel = q,
                                qualityRank = qualityRank(q),
                                directUrl = if (isDirect) sHref else null,
                                pendingResolveUrl = if (!isDirect) sHref else null,
                                needsResolve = !isDirect,
                                referer = subUrl,
                                isTamilOrDual = true,
                                season = parsed?.season ?: subSeasonDefault.takeIf { topicSeasonHint != null },
                                episode = parsed?.episodeStart?.takeIf { it > 0 },
                                episodeEnd = parsed?.episodeEnd?.takeIf { it > 0 },
                                attachmentTag = if (isDirect) "Direct Link" else srvName
                            )
                        )
                    }
                }
            }
        }

        if (gatewayCandidates.isNotEmpty()) {
            expandSiteDownloadPageServers(
                candidates = gatewayCandidates,
                season = season,
                episode = episode,
                isSeries = topicSeasonHint != null || season > 0,
                out = out,
                seenUrls = seen,
                visitedGateways = HashSet()
            )
        }
        return out.sortedByDescending { it.qualityRank }
    }

    private fun extractLiveDisplayTitle(rawTopicTitle: String): String {
        var t = rawTopicTitle
            .replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?i)\\b(19\\d{2}|20\\d{2})\\b.*$"), " ")
            .replace(Regex("(?i)\\b(tamil|hindi|telugu|malayalam|kannada|english|multi|dual|audio|dubbed|true|hq|hdrip|web-?dl|webrip|bluray|dvdrip|predvd|camrip|1080p|720p|480p|360p|2160p|4k|uhd|x264|x265|hevc|ddp?5\\.1|esub|full\\s*movie|movie\\s*download|watch\\s*online)\\b"), " ")
            .replace(Regex("[._|:/-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (t.length < 2) {
            t = rawTopicTitle.replace(Regex("\\s+"), " ").trim().take(60)
        }
        return t
    }

    private suspend fun scrapeLiveWebsiteCatalog(
        context: Context,
        query: String?
    ): List<MovieCatalogItem> = coroutineScope {
        val qTrim = query?.trim().orEmpty()
        val cleanQ = if (qTrim.isNotEmpty()) cleanSearchTitle(qTrim) else ""
        val encQ = if (cleanQ.isNotEmpty()) encodeUrl(cleanQ) else ""
        val firstAlpha = cleanQ.firstOrNull { it.isLetter() }
        val curYrStr = currentCalendarYear().toString()

        data class SiteTarget(
            val source: String,
            val paths: List<String>,
            val topicMustContain: List<String>,
            val forceSeries: Boolean = false,
            val forceDubbed: Boolean = false
        )
        val targets = if (encQ.isNotEmpty()) {
            listOf(
                SiteTarget("tamilmv", listOf("/index.php?/search/&q=$encQ&quick=1&type=forums_topic", SiteRouteMap.TAMILMV_WEB_SERIES, SiteRouteMap.TAMILMV_TAMIL_WEB_HD), listOf("forums/topic/", "index.php?/topic/")),
                SiteTarget("tamilblasters", listOf("/?s=$encQ"), emptyList()),
                SiteTarget("moviesda", listOfNotNull("/brave-search.php?q=$encQ", SiteRouteMap.MOVIESDA_TAMIL_WEB_SERIES, firstAlpha?.let { SiteRouteMap.moviesdaLetterPath(it) }), emptyList()),
                SiteTarget("isaidub", listOfNotNull(firstAlpha?.let { SiteRouteMap.isaidubLetterPath(it) }, SiteRouteMap.ISAIDUB_DUBBED_SERIES, SiteRouteMap.ISAIDUB_RECENT_UPDATES), emptyList(), forceDubbed = true),
                SiteTarget("kuttymovies", listOfNotNull(firstAlpha?.let { SiteRouteMap.kuttyLetterPath(it, isDubbed = false) }, firstAlpha?.let { SiteRouteMap.kuttyLetterPath(it, isDubbed = true) }, SiteRouteMap.KUTTY_NEW_TAMIL), emptyList()),
                SiteTarget("netmirror", listOf("/?s=$encQ", "/search.php?q=$encQ"), emptyList())
            )
        } else {
            listOf(
                SiteTarget("tamilmv", listOf(SiteRouteMap.TAMILMV_TAMIL_WEB_HD), listOf("forums/topic/", "index.php?/topic/")),
                SiteTarget("tamilmv", listOf(SiteRouteMap.TAMILMV_WEB_SERIES), listOf("forums/topic/", "index.php?/topic/"), forceSeries = true),
                SiteTarget("tamilmv", listOf(SiteRouteMap.TAMILMV_HOLLYWOOD_MULTI), listOf("forums/topic/", "index.php?/topic/"), forceDubbed = true),
                SiteTarget("tamilblasters", listOf("/category/tamil-movies/", "/"), emptyList()),
                SiteTarget("moviesda", listOf(SiteRouteMap.MOVIESDA_TAMIL_WEB_SERIES), emptyList(), forceSeries = true, forceDubbed = false),
                SiteTarget("moviesda", listOf(SiteRouteMap.MOVIESDA_LATEST_UPDATES, SiteRouteMap.moviesdaYearPath(curYrStr)), emptyList()),
                SiteTarget("isaidub", listOf(SiteRouteMap.ISAIDUB_DUBBED_SERIES), emptyList(), forceSeries = true, forceDubbed = true),
                SiteTarget("isaidub", listOf(SiteRouteMap.ISAIDUB_RECENT_UPDATES, SiteRouteMap.isaidubYearPath(curYrStr)), emptyList(), forceDubbed = true),
                SiteTarget("kuttymovies", listOf(SiteRouteMap.KUTTY_NEW_TAMIL, "/kuttymovies/tamil_${curYrStr}_movies.html"), emptyList()),
                SiteTarget("kuttymovies", listOf(SiteRouteMap.KUTTY_NEW_DUBBED), emptyList(), forceDubbed = true)
            )
        }

        val perSite = targets.map { target ->
            async {
                val found = mutableListOf<MovieCatalogItem>()
                var res: Pair<String, String>? = null
                for (path in target.paths) {
                    res = fetchWithMirrorFailover(target.source, path, context, timeoutMs = 4500, allowWebViewOnBackup = true)
                    if (res != null) break
                }
                val (origin, html) = res ?: return@async found
                val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: return@async found
                val label = MIRROR_LABELS[target.source]?.first ?: target.source
                val seenTopics = HashSet<String>()

                for (a in doc.select("h2 a[href], h3 a[href], .entry-title a[href], article a[href], div.f a[href], div.menu a[href], a[href]")) {
                    val href = a.absUrl("href").trim()
                    var rawTitle = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
                    if (rawTitle.equals("Download Now", true) || rawTitle.equals("Download", true) || rawTitle.equals("Click Here", true)) {
                        val parentMenu = a.closest("div.menu, div.f, li")
                        val boldTitle = parentMenu?.selectFirst("b, strong")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                        val fullRow = parentMenu?.text()?.replace(Regex("(?i)download\\s*now|movie\\s*latest\\s*added"), "")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                        rawTitle = if (fullRow.length > boldTitle.length) fullRow else boldTitle
                    }
                    if (rawTitle.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                    val lowHref = href.lowercase(Locale.US)
                    val lowRawTitle = rawTitle.lowercase(Locale.US)
                    if ("/category/" in lowHref || "/tag/" in lowHref || "/page/" in lowHref ||
                        "?s=" in lowHref || "?get-page=" in lowHref || "/search" in lowHref ||
                        "/login" in lowHref || "/register" in lowHref || "/forums/forum/" in lowHref ||
                        "#comment" in lowHref || "/feed" in lowHref || "/author/" in lowHref ||
                        "/download/" in lowHref || "/movies/download/" in lowHref ||
                        lowHref.trimEnd('/') == origin.trimEnd('/') ||
                        isAdOrJunkServerLink(lowHref, lowRawTitle) ||
                        isSiteNavigationOrDirectoryPage(lowHref)
                    ) continue

                    // Site-specific hub/category filtering so index links never show up as fake movies
                    if (target.source == "kuttymovies" && "/kuttymovies/" !in lowHref && "/movies/" !in lowHref) continue
                    if (target.source == "tamilblasters" && ("/tag/" in lowHref || "/category/" in lowHref || "/page/" in lowHref)) continue
                    if (target.topicMustContain.isNotEmpty() && target.topicMustContain.none { it in lowHref }) continue
                    if (Regex("^(?:all|more|view|latest|new|top|tamil|dubbed|english|hindi|telugu|malayalam)\\s+(?:movies?|series|updates?|collections?)$").matches(lowRawTitle)) continue
                    if (!seenTopics.add(href)) continue

                    if (cleanQ.isNotEmpty() && scoreSearchTitleMatch(rawTitle, cleanQ, null) < 4) continue
                    val displayName = extractLiveDisplayTitle(rawTitle)
                    if (displayName.length < 2) continue

                    val yr = parseYear(rawTitle)
                    val lowRaw = rawTitle.lowercase(Locale.US)
                    val isSeries = target.forceSeries || SERIES_MARKER_RE.matcher(rawTitle).find() || "web-series" in lowHref
                    val isDubbed = target.forceDubbed || target.source == "isaidub" || "dubbed" in lowRaw || "hindi" in lowRaw ||
                        "telugu" in lowRaw || "english" in lowRaw || "dual audio" in lowRaw
                    val imgEl = a.parent()?.selectFirst("img")
                        ?: a.closest("article, div.f, div.post, div")?.selectFirst("img")
                    val rawImg = imgEl?.let { el ->
                        el.absUrl("data-lazy-src")
                            .ifBlank { el.absUrl("data-original") }
                            .ifBlank { el.absUrl("data-src") }
                            .ifBlank { el.absUrl("src") }
                    }
                    val imgUrl = sanitizeImgUrl(rawImg)

                    found.add(
                        MovieCatalogItem(
                            id = "live_${target.source}_${Math.abs("${normalizeTitle(displayName)}_$yr".hashCode())}",
                            topicUrl = href,
                            name = displayName,
                            posterUrl = imgUrl.takeIf { it.isNotBlank() },
                            backgroundUrl = imgUrl.takeIf { it.isNotBlank() },
                            releaseYear = yr.toString(),
                            description = rawTitle,
                            catalogSource = label,
                            qualityBadge = extractQuality("$rawTitle $href"),
                            audioBadge = if (isDubbed) "TAMIL DUB" else "TAMIL",
                            isMultiAudio = "multi" in lowRaw || "dual" in lowRaw,
                            hasTamilAudio = true,
                            isSeries = isSeries,
                            isDubbed = isDubbed,
                            isDailyRelease = true,
                            contentCategory = if (isSeries) (if (isDubbed) "dubbed_series" else "tamil_series") else (if (isDubbed) "dubbed_movie" else "tamil_movie"),
                            addedAt = System.currentTimeMillis()
                        )
                    )
                    if (found.size >= (if (cleanQ.isNotEmpty()) 8 else 14)) break
                }
                found
            }
        }.awaitAll().flatten()

        // Merge cross-site hits instead of dropping poster/topicUrl metadata from alternate sites
        val merged = LinkedHashMap<String, MovieCatalogItem>()
        for (item in perSite) {
            val key = "${normalizeTitle(item.name)}::${item.releaseYear}"
            val prev = merged[key]
            if (prev == null) {
                merged[key] = item
            } else {
                val bestPoster = prev.posterUrl?.takeIf { !isWeakPosterUrl(it) }
                    ?: item.posterUrl?.takeIf { !isWeakPosterUrl(it) }
                    ?: prev.posterUrl
                    ?: item.posterUrl
                val bestBg = prev.backgroundUrl?.takeIf { !isWeakPosterUrl(it) }
                    ?: item.backgroundUrl?.takeIf { !isWeakPosterUrl(it) }
                    ?: prev.backgroundUrl
                    ?: item.backgroundUrl
                    ?: bestPoster
                merged[key] = prev.copy(
                    posterUrl = bestPoster,
                    backgroundUrl = bestBg,
                    topicUrl = prev.topicUrl ?: item.topicUrl,
                    imdbId = prev.imdbId ?: item.imdbId
                )
            }
        }
        merged.values.toList()
    }

    private suspend fun scrapeCustomConfigSources(
        cfg: ScraperConfigPayload,
        movie: MovieCatalogItem,
        season: Int = 0,
        episode: Int = 0
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val clean = cleanSearchTitle(movie.name)
        val enc = encodeUrl(clean)
        val ua = cfg.userAgent.takeIf { it.isNotBlank() }
        val timeout = cfg.timeoutMs.coerceIn(4000, 20000)

        for (src in cfg.sources) {
            val rawUrl = src.url.trim()
            if (!ConnectivityRepository.isPublicHttpUrl(rawUrl)) continue
            val searchUrl = when {
                "{query}" in rawUrl -> rawUrl.replace("{query}", enc)
                "{title}" in rawUrl -> rawUrl.replace("{title}", enc)
                "?" in rawUrl -> "$rawUrl&s=$enc"
                else -> "${rawUrl.trimEnd('/')}/?s=$enc"
            }
            val ref = cfg.defaultReferer.takeIf { it.isNotBlank() } ?: extractOrigin(rawUrl)
            val html = fetchHtmlSmart(searchUrl, ref, timeout, ua) ?: continue
            val doc = runCatching { Jsoup.parse(html, searchUrl) }.getOrNull() ?: continue
            val label = src.name.ifBlank { extractOrigin(rawUrl) ?: "Custom Source" }

            val itemEls = if (src.itemSelector.isNotBlank()) {
                runCatching { doc.select(src.itemSelector) }.getOrNull()
            } else null

            val candidateLinks = mutableListOf<Pair<String, String>>()
            if (!itemEls.isNullOrEmpty()) {
                for (el in itemEls) {
                    val titleTxt = if (src.titleSelector.isNotBlank()) {
                        runCatching { el.selectFirst(src.titleSelector)?.text() }.getOrNull()
                    } else null
                    val linkEl = if (src.linkSelector.isNotBlank()) {
                        runCatching { el.selectFirst(src.linkSelector) }.getOrNull()
                    } else el.selectFirst("a[href]")
                    val href = linkEl?.absUrl("href")?.trim().orEmpty()
                    val t = (titleTxt ?: linkEl?.text() ?: el.text()).trim()
                    if (ConnectivityRepository.isPublicHttpUrl(href) && scoreSearchTitleMatch(t, clean, movie.releaseYear) >= 4) {
                        candidateLinks.add(t to href)
                    }
                }
            } else {
                for (a in doc.select("a[href]")) {
                    val href = a.absUrl("href").trim()
                    val t = a.text().replace(Regex("\\s+"), " ").trim()
                    if (ConnectivityRepository.isPublicHttpUrl(href) && scoreSearchTitleMatch(t, clean, movie.releaseYear) >= 4) {
                        candidateLinks.add(t to href)
                        if (candidateLinks.size >= 3) break
                    }
                }
            }

            for ((_, detailUrl) in candidateLinks.take(2)) {
                val detailHtml = fetchHtmlSmart(detailUrl, searchUrl, timeout, ua) ?: continue
                val detailDoc = runCatching { Jsoup.parse(detailHtml, detailUrl) }.getOrNull() ?: continue
                val selector = listOf(cfg.qualityLinkSelector, cfg.fallbackVideoSelector)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                    .ifBlank { "a[href], video source[src], video[src]" }

                val elements = runCatching { detailDoc.select(selector) }.getOrElse { detailDoc.select("a[href]") }
                for (el in elements) {
                    val target = (el.absUrl("href").ifBlank { el.absUrl("src") }).trim()
                    if (!ConnectivityRepository.isPublicHttpUrl(target)) continue
                    val txt = el.text().replace(Regex("\\s+"), " ").trim()
                    if (season > 0 && episode > 0 && txt.isNotBlank() && episodeMatchScore(txt, season, episode) < 0) continue
                    val isDirect = cfg.allowedExtensions.any { target.lowercase(Locale.US).contains(it) } ||
                        VIDEO_EXTRACT_RE.matcher(target).find()
                    val q = extractQuality("$txt $target")
                    out.add(
                        MovieStreamOption(
                            id = "custom_${Math.abs(target.hashCode())}",
                            title = txt.ifBlank { "$clean · $label" },
                            displayTitle = "$q · $label",
                            sourceAddon = label,
                            providerName = label,
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            directUrl = if (isDirect) target else null,
                            pendingResolveUrl = if (!isDirect) target else null,
                            needsResolve = !isDirect,
                            userAgent = ua,
                            referer = detailUrl
                        )
                    )
                    if (out.size >= 8) break
                }
            }
        }
        return out
    }

    fun getMirrorsStatus(context: Context): List<MirrorStatusItem> {
        ensureInitialized(context)
        return DEFAULT_MIRRORS.keys.map { key ->
            val (label, role) = MIRROR_LABELS[key] ?: (key to "Mirror")
            MirrorStatusItem(
                source = key,
                label = label,
                role = role,
                origin = activeMirrors[key].orEmpty(),
                defaultOrigin = DEFAULT_MIRRORS[key].orEmpty(),
                via = mirrorVia[key] ?: "seed",
                verifiedAt = mirrorVerifiedAt[key] ?: 0L,
                configured = key in configuredMirrors
            )
        }
    }

    suspend fun refreshAllMirrors(context: Context, onlySource: String? = null): List<MirrorStatusItem> = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val targets = if (onlySource != null && onlySource in DEFAULT_MIRRORS) listOf(onlySource) else DEFAULT_MIRRORS.keys.toList()
        coroutineScope {
            targets.map { src ->
                async {
                    val res = fetchWithMirrorFailover(src, "/", context, timeoutMs = 4500, allowWebViewOnBackup = false)
                    if (res != null) {
                        activeMirrors[src] = res.first
                        mirrorVerifiedAt[src] = System.currentTimeMillis()
                        mirrorVia[src] = "probe"
                    }
                }
            }.awaitAll()
        }
        persistMirrors(context)
        getMirrorsStatus(context)
    }

    fun configureMirror(context: Context, source: String, origin: String?, clear: Boolean): List<MirrorStatusItem> {
        ensureInitialized(context)
        if (clear || origin.isNullOrBlank()) {
            configuredMirrors.remove(source)
            resolvedOriginCache.remove(source)
            activeMirrors[source] = DEFAULT_MIRRORS[source].orEmpty()
            mirrorVia[source] = "seed"
            mirrorVerifiedAt.remove(source)
        } else if (origin.trim().startsWith("https://")) {
            val clean = origin.trim().trimEnd('/')
            activeMirrors[source] = clean
            resolvedOriginCache[source] = clean to System.currentTimeMillis()
            configuredMirrors.add(source)
            mirrorVia[source] = "manual"
            mirrorVerifiedAt[source] = System.currentTimeMillis()
        }
        persistMirrors(context)
        return getMirrorsStatus(context)
    }

    private fun persistMirrors(context: Context) {
        val obj = JSONObject()
        obj.put("seedVersion", MIRROR_SEED_VERSION)
        for (src in DEFAULT_MIRRORS.keys) {
            val origin = activeMirrors[src] ?: continue
            obj.put(src, JSONObject().apply {
                put("source", src)
                put("origin", origin)
                put("via", if (src in configuredMirrors) "manual" else mirrorVia[src] ?: "seed")
                put("verifiedAt", mirrorVerifiedAt[src] ?: 0L)
            })
        }
        writeCache(context, MIRRORS_CACHE, obj.toString())
    }

    fun getScraperConfig(context: Context): ScraperConfigPayload {
        val raw = readCache(context, SCRAPER_CONFIG_CACHE) ?: return ScraperConfigPayload()
        return runCatching { jsonCodec.decodeFromString<ScraperConfigPayload>(raw) }.getOrElse { ScraperConfigPayload() }
    }

    fun saveScraperConfig(context: Context, config: ScraperConfigPayload): ScraperConfigPayload {
        writeCache(context, SCRAPER_CONFIG_CACHE, jsonCodec.encodeToString(config))
        return config
    }

    private fun findInLinkIndex(rawId: String, imdbId: String, title: String, year: String?): JSONObject? {
        if (rawId.isNotEmpty()) linkIndexByKey["id:${rawId.lowercase(Locale.US)}"]?.let { return it }
        if (imdbId.isNotEmpty()) linkIndexByKey["id:${imdbId.lowercase(Locale.US)}"]?.let { return it }
        val norm = normalizeTitle(title)
        if (norm.length < 2) return null
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()
        if (cleanYr.isNotEmpty()) linkIndexByKey["ty:$norm::$cleanYr"]?.let { return it }
        return linkIndexByKey["t:$norm"]
    }

    private fun queryImdbSuggestions(query: String): List<MovieCatalogItem> {
        val out = mutableListOf<MovieCatalogItem>()
        runCatching {
            val slug = query.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "_").trim('_')
            if (slug.isEmpty()) return out
            val url = "https://v3.sg.media-imdb.com/suggestion/${slug[0]}/${encodeUrl(slug)}.json"
            val d = JSONObject(ConnectivityRepository.getText(url, timeoutMs = 5000)).optJSONArray("d") ?: return out
            for (i in 0 until minOf(8, d.length())) {
                val row = d.optJSONObject(i) ?: continue
                val id = row.optString("id", "")
                if (!id.startsWith("tt")) continue
                val rec = JSONObject().apply {
                    put("i", id)
                    put("n", row.optString("l", ""))
                    put("y", row.optInt("y", currentCalendarYear()).takeIf { it > 1950 } ?: currentCalendarYear())
                    put("c", if ("series" in row.optString("qid", "")) "ts" else "tm")
                    row.optJSONObject("i")?.optString("imageUrl", "")?.let { if (it.isNotEmpty()) put("p", it) }
                }
                out.add(toCatalogItem(rec))
            }
        }
        return out
    }

    private suspend fun enrichMissingArtwork(maxItems: Int = 14): Int {
        val targets = synchronized(dbLock) {
            recordsById.values
                .filter { rec ->
                    val y = rec.optInt("y", 2000)
                    val isRecentOrDaily = rec.optBoolean("daily", false) || y >= 2025
                    if (!isRecentOrDaily) return@filter false
                    val p = rec.optString("p", "")
                    val b = rec.optString("b", "")
                    isWeakPosterUrl(p) || isStaleMirrorUrl(p) || isWeakPosterUrl(b) || isStaleMirrorUrl(b)
                }
                .sortedWith(
                    compareByDescending<JSONObject> { it.optInt("y", 2000) }
                        .thenByDescending { it.optLong("addedAt", 0L) }
                )
                .take(maxItems)
                .map { JSONObject(it.toString()) }
        }
        if (targets.isEmpty()) return 0

        var enrichedCount = 0
        coroutineScope {
            for (chunk in targets.chunked(4)) {
                val updates = chunk.map { rec ->
                    async {
                        withTimeoutOrNull(5500L) {
                            val id = rec.optString("i", "")
                            val name = rec.optString("n", "").trim()
                            val yr = rec.optInt("y", currentCalendarYear())
                            val cat = rec.optString("c", "tm")
                            val isSeries = cat == "ts" || cat == "ds"
                            var newPoster = sanitizeImgUrl(rec.optString("p", "")).takeUnless { isWeakPosterUrl(it) }.orEmpty()
                            var newBg = sanitizeImgUrl(rec.optString("b", "")).takeUnless { isWeakPosterUrl(it) }.orEmpty()
                            var newDesc = rec.optString("d", "")
                            var newRating = rec.optString("r", "")
                            var newGenres: JSONArray? = null

                            if (id.startsWith("tt")) {
                                runCatching {
                                    val cType = if (isSeries) "series" else "movie"
                                    val cRaw = ConnectivityRepository.getText("https://v3-cinemeta.strem.io/meta/$cType/$id.json", timeoutMs = 4000)
                                    val meta = JSONObject(cRaw).optJSONObject("meta")
                                    if (meta != null) {
                                        val cp = sanitizeImgUrl(meta.optString("poster", ""))
                                        val cb = sanitizeImgUrl(meta.optString("background", ""))
                                        if (newPoster.isEmpty() && cp.isNotEmpty() && !isWeakPosterUrl(cp)) newPoster = cp
                                        if (newBg.isEmpty() && cb.isNotEmpty() && !isWeakPosterUrl(cb)) newBg = cb
                                        if (newDesc.isBlank()) newDesc = meta.optString("description", "")
                                        if (newRating.isBlank()) newRating = meta.optString("imdbRating", "")
                                        newGenres = meta.optJSONArray("genres")
                                    }
                                }
                            }

                            val topicUrl = rec.optString("topicUrl", "").trim().let {
                                if (it.isNotEmpty()) rewriteAnySourceUrlToActiveMirror(it) else ""
                            }
                            if (newPoster.isEmpty() && topicUrl.isNotEmpty()) {
                                val tHtml = fetchHtmlSmart(topicUrl, extractOrigin(topicUrl)?.let { "$it/" }, 3800, allowWebView = false)
                                if (!tHtml.isNullOrBlank()) {
                                    val tDoc = runCatching { Jsoup.parse(tHtml, topicUrl) }.getOrNull()
                                    val ogImg = tDoc?.selectFirst("meta[property=og:image], meta[name=twitter:image]")?.absUrl("content").orEmpty()
                                    val bodyImg = tDoc?.selectFirst(".ipsPost img[src], .entry-content img[src], article img[src], .poster img[src]")?.let { img ->
                                        img.absUrl("data-lazy-src").ifBlank { img.absUrl("data-src") }.ifBlank { img.absUrl("src") }
                                    }.orEmpty()
                                    val siteImg = sanitizeImgUrl(ogImg.ifBlank { bodyImg })
                                    if (siteImg.isNotEmpty() && "logo" !in siteImg.lowercase(Locale.US) && "favicon" !in siteImg.lowercase(Locale.US)) {
                                        newPoster = siteImg
                                    }
                                }
                            }

                            if (newPoster.isEmpty() && name.length >= 2) {
                                val hits = queryImdbSuggestions(cleanSearchTitle(name))
                                val best = hits.firstOrNull { im ->
                                    !im.posterUrl.isNullOrBlank() && scoreSearchTitleMatch(im.name, name, yr.toString()) >= 5
                                }
                                if (best != null) {
                                    newPoster = sanitizeImgUrl(best.posterUrl)
                                    if (newBg.isEmpty()) newBg = sanitizeImgUrl(best.backgroundUrl)
                                }
                            }

                            if (newPoster.isNotEmpty() || newBg.isNotEmpty()) {
                                Triple(id, newPoster, Triple(newBg, newDesc, newRating to newGenres))
                            } else null
                        }
                    }
                }.awaitAll().filterNotNull()

                if (updates.isNotEmpty()) {
                    synchronized(dbLock) {
                        for ((id, newPoster, rest) in updates) {
                            val target = recordsById[id] ?: continue
                            val (newBg, newDesc, ratGenres) = rest
                            var changed = false
                            if (newPoster.isNotEmpty() && shouldUpgradeImageUrl(target.optString("p", ""), newPoster)) {
                                target.put("p", newPoster)
                                changed = true
                            }
                            if (newBg.isNotEmpty() && shouldUpgradeImageUrl(target.optString("b", ""), newBg)) {
                                target.put("b", newBg)
                                changed = true
                            }
                            if (target.optString("d", "").isBlank() && newDesc.isNotBlank()) target.put("d", newDesc)
                            if (target.optString("r", "").isBlank() && ratGenres.first.isNotBlank()) target.put("r", ratGenres.first)
                            if ((target.optJSONArray("g")?.length() ?: 0) == 0 && (ratGenres.second?.length() ?: 0) > 0) {
                                target.put("g", ratGenres.second)
                            }
                            if (changed) enrichedCount++
                        }
                    }
                }
            }
        }
        return enrichedCount
    }

    private fun persistDynamicRecords(context: Context) {
        runCatching {
            val recent = JSONArray()
            synchronized(dbLock) {
                for (r in recordsById.values) {
                    if (r.optBoolean("daily", false) || r.optInt("y", 2000) >= 2025) recent.put(r)
                }
            }
            val obj = JSONObject().apply {
                put("lastDailySyncAt", lastDailySyncAt)
                put("records", recent)
            }
            writeCache(context, DYNAMIC_UPDATES_CACHE, obj.toString())
        }
    }

    private data class ParsedEpisodeTag(
        val season: Int,
        val episodeStart: Int,
        val episodeEnd: Int,
        val hasExplicitSeason: Boolean = true
    )

    private fun parseEpisodeTag(text: String, defaultSeason: Int = 1): ParsedEpisodeTag? {
        val m1 = SXXEXX_RE.matcher(text)
        while (m1.find()) {
            val s = m1.group(1)?.toIntOrNull() ?: defaultSeason
            val e1 = m1.group(2)?.toIntOrNull() ?: continue
            val e2 = m1.group(3)?.toIntOrNull() ?: e1
            if (s in 1..40 && e1 in 1..250) {
                return ParsedEpisodeTag(s, e1, maxOf(e1, e2.coerceAtMost(250)), hasExplicitSeason = true)
            }
        }
        val mWords = SEASON_EP_WORDS_RE.matcher(text)
        while (mWords.find()) {
            val s = mWords.group(1)?.toIntOrNull() ?: defaultSeason
            val e1 = mWords.group(2)?.toIntOrNull() ?: continue
            val e2 = mWords.group(3)?.toIntOrNull() ?: e1
            if (s in 1..40 && e1 in 1..250) {
                return ParsedEpisodeTag(s, e1, maxOf(e1, e2.coerceAtMost(250)), hasExplicitSeason = true)
            }
        }
        val mx = X_FORMAT_RE.matcher(text)
        while (mx.find()) {
            val s = mx.group(1)?.toIntOrNull() ?: defaultSeason
            val e1 = mx.group(2)?.toIntOrNull() ?: continue
            val e2 = mx.group(3)?.toIntOrNull() ?: e1
            if (s in 1..40 && e1 in 1..250) {
                return ParsedEpisodeTag(s, e1, maxOf(e1, e2.coerceAtMost(250)), hasExplicitSeason = true)
            }
        }
        val m2 = EP_ONLY_RE.matcher(text)
        while (m2.find()) {
            val e1 = (m2.group(1) ?: m2.group(3))?.toIntOrNull() ?: continue
            val e2 = (m2.group(2) ?: m2.group(4))?.toIntOrNull() ?: e1
            // Guard against codec/resolution numbers accidentally matched (264, 265, 360, 480, 720, 1080)
            if (e1 !in 1..250 || e1 in setOf(264, 265, 360, 480, 720, 1080)) continue
            val sm = SEASON_ONLY_RE.matcher(text)
            val explicitS = if (sm.find()) (sm.group(1) ?: sm.group(2))?.toIntOrNull()?.takeIf { it in 1..40 } else null
            val s = explicitS ?: defaultSeason
            return ParsedEpisodeTag(s, e1, maxOf(e1, e2.coerceAtMost(250)), hasExplicitSeason = explicitS != null)
        }
        return null
    }

    private fun episodeMatchScore(
        text: String,
        targetSeason: Int,
        targetEpisode: Int,
        defaultSeason: Int = 1
    ): Int {
        val lower = text.lowercase(Locale.US)
        val parsed = parseEpisodeTag(text, defaultSeason)
        if (parsed != null) {
            if (parsed.season != targetSeason && (parsed.hasExplicitSeason || defaultSeason != targetSeason)) return -4
            if (parsed.episodeStart == parsed.episodeEnd) {
                return if (parsed.episodeStart == targetEpisode) {
                    if (parsed.hasExplicitSeason) 6 else 4
                } else -3
            }
            if (targetEpisode in parsed.episodeStart..parsed.episodeEnd) return 3
            return -3
        }
        val seasonM = SEASON_ONLY_RE.matcher(text)
        if (seasonM.find()) {
            val foundSeason = (seasonM.group(1) ?: seasonM.group(2))?.toIntOrNull()
            if (foundSeason != null && foundSeason != targetSeason) return -3
            if ("complete" in lower || "all ep" in lower || "pack" in lower || "full season" in lower) return 2
            return 1
        }
        if (defaultSeason != targetSeason && defaultSeason > 1) return -2
        return 0
    }

    private fun detectMirrorSourceKey(url: String): String? {
        val host = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(url)).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return when {
            "tamilmv" in host -> "tamilmv"
            "tamilblasters" in host -> "tamilblasters"
            "netmirror" in host || "netfree" in host || "net20." in host || "net22." in host || "net50." in host || "net51." in host -> "netmirror"
            "moviesda" in host -> "moviesda"
            "isaidub" in host -> "isaidub"
            "kuttymovies" in host -> "kuttymovies"
            else -> null
        }
    }

    private fun rewriteAnySourceUrlToActiveMirror(rawUrl: String): String {
        val src = detectMirrorSourceKey(rawUrl) ?: return rawUrl
        return rewriteUrlToActiveMirror(src, rawUrl)
    }

    private fun isStaleMirrorUrl(rawUrl: String): Boolean {
        val src = detectMirrorSourceKey(rawUrl) ?: return false
        val active = activeMirrors[src] ?: return false
        val rawHost = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(rawUrl)).host?.lowercase(Locale.US) }.getOrNull() ?: return false
        val activeHost = runCatching { URI.create(active).host?.lowercase(Locale.US) }.getOrNull() ?: return false
        return rawHost != activeHost
    }

    private fun isWeakPosterUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return true
        val low = rawUrl.lowercase(Locale.US)
        return "mediafusion.elfhosted.com" in low ||
            "images.metahub.space" in low ||
            "live.metahub.space" in low ||
            BROKEN_IMG_RE.matcher(rawUrl).find()
    }

    private fun rewriteUrlToActiveMirror(source: String, rawUrl: String): String {
        val active = activeMirrors[source] ?: return rawUrl
        return runCatching {
            val u = URI.create(ConnectivityRepository.sanitizeUrl(rawUrl))
            val host = u.host?.lowercase(Locale.US).orEmpty()
            val matches = when (source) {
                "tamilmv" -> "tamilmv" in host
                "tamilblasters" -> "tamilblasters" in host
                "netmirror" -> "netmirror" in host || "netfree" in host || "net20." in host || "net22." in host || "net50." in host || "net51." in host
                "moviesda" -> "moviesda" in host
                "isaidub" -> "isaidub" in host
                "kuttymovies" -> "kuttymovies" in host
                else -> false
            }
            if (matches) {
                val path = u.rawPath ?: "/"
                val query = u.rawQuery?.let { "?$it" }.orEmpty()
                "$active$path$query"
            } else rawUrl
        }.getOrDefault(rawUrl)
    }

    private fun extractOrigin(url: String): String? = runCatching {
        val u = URI.create(url.trim().replace(" ", "%20"))
        if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" else null
    }.getOrNull()

    internal fun sanitizeImgUrl(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (!t.startsWith("http") || BROKEN_IMG_RE.matcher(t).find()) return ""
        val metaFixed = t.replaceFirst(Regex("(?i)^https?://live\\.metahub\\.space/"), "https://images.metahub.space/")
        return rewriteAnySourceUrlToActiveMirror(metaFixed)
    }

    private fun normalizeTitle(s: String): String =
        s.lowercase(Locale.US).replace("&", " and ").replace(Regex("[^a-z0-9]"), "")

    private fun parseYear(s: String): Int =
        YEAR_RE.matcher(s).let { if (it.find()) it.group(1)?.toIntOrNull() ?: currentCalendarYear() else currentCalendarYear() }

    private fun extractQuality(s: String): String {
        val m = QUALITY_RE.matcher(s)
        var bestLabel = "HD"
        var bestRank = 0
        while (m.find()) {
            val raw = (m.group(1) ?: m.group(2)).orEmpty().uppercase(Locale.US)
                .replace(Regex("[\\s._-]+"), "")
            val normalized = when {
                raw == "2160P" || raw == "4K" || raw == "UHD" -> "4K"
                raw == "1080P" || raw == "FULLHD" || raw == "FHD" || raw == "1920X1080" -> "1080p"
                raw == "720P" || raw == "1280X720" -> "720p"
                raw == "480P" -> "480p"
                raw == "360P" -> "360p"
                else -> "HD"
            }
            val rank = qualityRank(normalized)
            if (rank > bestRank) {
                bestRank = rank
                bestLabel = normalized
            }
        }
        return bestLabel
    }

    private fun qualityRank(q: String): Int = when (q.uppercase(Locale.US).trim()) {
        "1080P", "FHD", "FULL HD", "FULLHD", "1920X1080" -> 400
        "4K", "2160P", "UHD" -> 320
        "720P", "1280X720" -> 250
        "HD" -> 160
        "480P" -> 60
        "360P" -> 40
        "240P", "SD", "LOW" -> 20
        else -> 100
    }

    private fun isTamilStream(raw: String): Boolean {
        val s = raw.lowercase(Locale.US)
        return "tamil" in s || "tam " in s || "[tam]" in s || "dual" in s || "multi" in s ||
            "1tamil" in s || "moviesda" in s || "isaidub" in s || "kuttymovies" in s
    }

    private fun encodeUrl(v: String): String = runCatching { URLEncoder.encode(v, "UTF-8") }.getOrDefault(v)
}
