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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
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
    private val QUALITY_RE = Pattern.compile("\\b(2160p|4K|UHD|1080p|720p|480p|360p)\\b", Pattern.CASE_INSENSITIVE)
    private val YT_VIDEO_ID_RE = Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"")
    private val YT_RENDERER_RE = Pattern.compile(
        "\"videoRenderer\":\\{\"videoId\":\"([A-Za-z0-9_-]{11})\".*?\"title\":\\{\"runs\":\\[\\{\"text\":\"([^\"]{2,140})\"",
        Pattern.DOTALL
    )
    private val SIZE_RE = Pattern.compile("([\\d.]+\\s*(?:GB|MB|GiB|MiB))", Pattern.CASE_INSENSITIVE)
    private val SXXEXX_RE = Pattern.compile("\\bS(\\d{1,2})\\s*[-._ ]*E(\\d{1,3})(?:\\s*(?:-|to)\\s*(?:E)?(\\d{1,3}))?\\b", Pattern.CASE_INSENSITIVE)
    private val EP_ONLY_RE = Pattern.compile("\\b(?:Episode|Ep|Epi|E)\\s*[-._ ]*(\\d{1,3})(?:\\s*(?:-|to)\\s*(\\d{1,3}))?\\b", Pattern.CASE_INSENSITIVE)
    private val SEASON_ONLY_RE = Pattern.compile("\\bSeason\\s*[-._ ]*(\\d{1,2})\\b|\\bS(\\d{1,2})\\b", Pattern.CASE_INSENSITIVE)
    private val SERIES_MARKER_RE = Pattern.compile(
        "\\b(?:s\\d{1,3}(?:\\s*e(?:p)?\\s*\\d+)?|season[\\s._-]*0?\\d{1,2}|ep(?:isode)?[\\s._-]*\\(?\\d+|all\\s*episodes?|complete\\s*series|web[\\s._-]*series|mini[\\s._-]*series)\\b",
        Pattern.CASE_INSENSITIVE
    )

    private val MAGNET_HASH_RE = Pattern.compile("urn:btih:([A-Fa-f0-9]{40}|[A-Za-z2-7]{32})", Pattern.CASE_INSENSITIVE)

    private val TAMILMV_TLDS = listOf("pm", "fi", "io", "de", "pizza", "yt", "fans", "nl", "vet", "cz", "wtf", "org", "ink", "cfd", "lol", "bz", "gs", "tax", "lat", "pics", "win")
    private val TAMILBLASTERS_TLDS = listOf("dad", "shop", "store", "love", "art", "click", "bond", "cam", "lol", "top", "fans", "ink", "pics", "cfd", "lat", "vip", "bid")
    private val NETMIRROR_CANDIDATES = listOf(
        "https://netmirror.film", "https://netmirror.movie", "https://netmirror.app",
        "https://netmirror.gg", "https://netmirror.live", "https://netmirror.tv",
        "https://netmirror.cc", "https://netmirror.me", "https://netmirror.one",
        "https://netmirror.org", "https://netfree.cc", "https://netfree2.cc"
    )
    private val MOVIESDA_CANDIDATES = listOf(
        "https://moviesda15.com", "https://moviesda14.com", "https://moviesda13.com",
        "https://moviesda12.com", "https://moviesda11.com", "https://moviesda10.com",
        "https://moviesda38.com", "https://moviesda39.com", "https://moviesda40.com",
        "https://moviesda41.com", "https://moviesda37.com", "https://moviesda.mobi",
        "https://moviesdaweb.com", "https://moviesda.in"
    )
    private val ISAIDUB_CANDIDATES = listOf(
        "https://isaidub9.net", "https://isaidub.net", "https://isaidubmovies.com",
        "https://isaidub.com", "https://isaidub7.com", "https://isaidub8.com", "https://isaidub10.com"
    )
    private val KUTTYMOVIES_CANDIDATES = listOf(
        "https://www.kuttymovies.love", "https://www.kuttymovies.com", "https://kuttymovies.cam",
        "https://www.kuttymovies.net", "https://kuttymovies.mobi", "https://kuttymovies.in",
        "https://kuttymovies.org"
    )

    private val DEFAULT_MIRRORS = linkedMapOf(
        "tamilmv" to "https://www.1tamilmv.pm",
        "tamilblasters" to "https://www.1tamilblasters.dad",
        "netmirror" to "https://netmirror.film",
        "moviesda" to "https://moviesda15.com",
        "isaidub" to "https://isaidub9.net",
        "kuttymovies" to "https://www.kuttymovies.love"
    )

    private val MIRROR_LABELS = mapOf(
        "tamilmv" to ("1TamilMV" to "Primary Tamil / Multi-Audio Forum"),
        "tamilblasters" to ("1TamilBlasters" to "Tamil & Dubbed Forum Mirror"),
        "netmirror" to ("NetMirror" to "OTT Direct Mirror"),
        "moviesda" to ("Moviesda" to "Tamil MP4 Direct Index"),
        "isaidub" to ("isaiDub" to "Tamil Dubbed Direct Index"),
        "kuttymovies" to ("KuttyMovies" to "Tamil Mobile & HD Direct")
    )

    private val IGNORED_TOPIC_HOSTS = listOf(
        "1tamilmv.", "tamilmv.", "imdb.com", "youtube.com", "youtu.be", "facebook.com",
        "twitter.com", "x.com", "instagram.com", "imgur.com", "imgbb.com", "ibb.co",
        "postimg.cc", "postimages.org", "pixelbb.", "pixhost.", "imgbox.", "t.me", "telegram."
    )

    private val KNOWN_DIRECT_HOSTS = listOf(
        "drive.google.com", "drive.usercontent.google.com", "docs.google.com",
        "pixeldrain.com", "pixeldrain.dev", "pixeldrain.net", "gofile.io", "buzzheavier.com",
        "archive.org", "mediafire.com", "dropbox.com", "workers.dev", "r2.dev",
        "googleusercontent.com", "b-cdn.net", "bunnycdn"
    )

    private val KNOWN_WRAPPER_HOSTS = listOf(
        "gdflix", "gdtot", "driveleech", "driveseed", "hubcloud", "filepress", "appdrive",
        "kolop", "sharer.pw", "filebee", "vcloud", "gdlink", "ouo.io", "gplinks",
        "vik1ngfile", "vikingfile", "katfile", "rapidgator", "nitroflare", "drop.download",
        "1fichier", "uploady", "uploadev", "hexupload", "streamwish", "wishonly", "hlswish",
        "filelions", "vidhide", "lulustream", "streamhg", "uqload", "vidoza", "streamsb",
        "filesdl", "usersdrive", "megaup", "clicknupload", "racaty", "letsupload",
        "terabox", "1024terabox", "streamtape", "dood", "filemoon", "mixdrop", "voe.sx",
        "send.cm", "cyberloom", "stackmint", "downloadshr", "kuttyload", "downloadkutty",
        "moviespage", "fastbytes", "krakenfiles", "onestream"
    )
    private val VIDEO_EXTRACT_RE = Pattern.compile(
        "(https?://[^\"'\\s<>\\\\]+\\.(?:mp4|mkv|m3u8|webm|mov|m4v|ts|mpd)(?:\\?[^\"'\\s<>\\\\]*)?)",
        Pattern.CASE_INSENSITIVE
    )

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
    @Volatile
    private var lastDailySyncAt = 0L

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
        val raw = readCache(context, MIRRORS_CACHE) ?: readAssetSeed(context, "active-mirrors.json") ?: return
        runCatching {
            val obj = JSONObject(raw)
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
                if (origin.startsWith("https://")) {
                    activeMirrors[key] = origin.trimEnd('/')
                    mirrorVia[key] = via
                    if (verified > 0) mirrorVerifiedAt[key] = verified
                    if (via.equals("manual", true)) configuredMirrors.add(key)
                }
            }
        }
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

    private fun upsertRecordLocked(raw: JSONObject): Boolean {
        val id = raw.optString("i", "").trim()
        val name = raw.optString("n", "").trim()
        val year = raw.optInt("y", 2025)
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
        if (existing.optString("p").isEmpty() && raw.optString("p").isNotEmpty()) existing.put("p", raw.optString("p"))
        if (existing.optString("b").isEmpty() && raw.optString("b").isNotEmpty()) existing.put("b", raw.optString("b"))
        if (existing.optString("topicUrl").isEmpty() && raw.optString("topicUrl").isNotEmpty()) existing.put("topicUrl", raw.optString("topicUrl"))
        if (raw.optBoolean("daily", false)) existing.put("daily", true)
        return false
    }

    private fun toCatalogItem(rec: JSONObject): MovieCatalogItem {
        val id = rec.optString("i")
        val name = rec.optString("n")
        val year = rec.optInt("y", 2025)
        val cat = rec.optString("c", "tm")
        val isImdb = id.startsWith("tt")
        val isSeries = cat == "ts" || cat == "ds"
        val isDubbed = cat == "dm" || cat == "ds"
        var p = sanitizeImgUrl(rec.optString("p", ""))
        if (p.isEmpty() && isImdb) p = "https://images.metahub.space/poster/medium/$id/img"
        var b = sanitizeImgUrl(rec.optString("b", ""))
        if (b.isEmpty() && isImdb) b = "https://images.metahub.space/background/medium/$id/img"
        if (b.isEmpty()) b = p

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
            topicUrl = rec.optString("topicUrl", "").takeIf { it.isNotBlank() },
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
        val banners = mutableListOf<MovieCatalogItem>()
        val tm = mutableListOf<MovieCatalogItem>()
        val ts = mutableListOf<MovieCatalogItem>()
        val dm = mutableListOf<MovieCatalogItem>()
        val ds = mutableListOf<MovieCatalogItem>()
        val marvel = mutableListOf<MovieCatalogItem>()

        for (r in allRecs) {
            val c = r.optString("c", "tm")
            val y = r.optInt("y", 2020)
            val item = toCatalogItem(r)
            if ((r.optBoolean("daily", false) || y >= 2025) && daily.size < 36) {
                daily.add(item)
                if (!item.posterUrl.isNullOrBlank() && banners.size < 10) banners.add(item)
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

        val topRated = allRecs
            .sortedByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
            .filter { (it.optString("r", "0").toDoubleOrNull() ?: 0.0) >= 7.5 }
            .take(30)
            .map { toCatalogItem(it) }

        val sections = mutableListOf<MovieCategorySection>()
        if (daily.isNotEmpty()) sections.add(MovieCategorySection("db_daily", "Daily Releases & 2025–2026 New Arrivals", "Latest Tamil & Dubbed releases", "Daily Sync", daily))
        if (tm.isNotEmpty()) sections.add(MovieCategorySection("db_tamil", "Tamil Movies (1980–2026)", "Verified Tamil cinema collection", "Master DB", tm))
        if (ts.isNotEmpty()) sections.add(MovieCategorySection("db_series", "Tamil Web Series", "Top Tamil streaming originals", "Tamil Series", ts))
        if (dm.isNotEmpty()) sections.add(MovieCategorySection("db_dubbed", "Tamil Dubbed Hollywood & Pan-India", "Dual-audio & Tamil dubbed cinema", "Tamil Dubbed", dm))
        if (ds.isNotEmpty()) sections.add(MovieCategorySection("db_dubbed_series", "Tamil Dubbed Web Series", "Global series dubbed in Tamil", "Dubbed Series", ds))
        if (marvel.isNotEmpty()) sections.add(MovieCategorySection("db_marvel", "Marvel & Superhero Universe (Tamil Dub)", "MCU & Spider-Verse in Tamil", "Marvel Hub", marvel))
        if (topRated.isNotEmpty()) sections.add(MovieCategorySection("db_top_rated", "IMDb Top Rated Picks", "Highest-rated titles (1980–2026)", "IMDb Top", topRated))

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
                                val yr = parseYear(m.optString("releaseInfo", "2026"))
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
                                put("y", item.releaseYear?.toIntOrNull() ?: 2026)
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
            when (sort) {
                "year_asc" -> list.sortedBy { it.optInt("y", 2000) }
                "rating" -> list.sortedByDescending { it.optString("r", "0").toDoubleOrNull() ?: 0.0 }
                "az" -> list.sortedBy { it.optString("n", "") }
                else -> list.sortedWith(compareByDescending<JSONObject> { it.optInt("y", 2000) }.thenByDescending { it.optLong("addedAt", 0L) })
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

                // Merge live website catalog hits FIRST so newly released/site-only movies are guaranteed to appear with live topicUrl
                if (liveItems.isNotEmpty()) {
                    synchronized(dbLock) {
                        for (siteMovie in liveItems) {
                            val key = "${normalizeTitle(siteMovie.name)}::${siteMovie.releaseYear.orEmpty()}"
                            val rec = JSONObject().apply {
                                put("i", siteMovie.id)
                                put("n", siteMovie.name)
                                put("y", siteMovie.releaseYear?.toIntOrNull() ?: 2026)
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
                                if (cur.topicUrl.isNullOrBlank() && !siteMovie.topicUrl.isNullOrBlank()) {
                                    out[existingIdx] = cur.copy(
                                        topicUrl = siteMovie.topicUrl,
                                        posterUrl = cur.posterUrl ?: siteMovie.posterUrl
                                    )
                                }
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

    suspend fun getSeriesEpisodes(
        movie: MovieCatalogItem,
        context: Context? = null
    ): Pair<List<Int>, List<SeriesEpisodeOption>> = withContext(Dispatchers.IO) {
        context?.let { ensureInitialized(it) }
        val imdbId = movie.imdbId ?: movie.id.takeIf { it.startsWith("tt") }.orEmpty()
        val seasons = LinkedHashSet<Int>()
        val episodeMap = LinkedHashMap<Pair<Int, Int>, SeriesEpisodeOption>()

        // 1. Fetch official episodes from Cinemeta when IMDb ID exists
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
                    if (sNum <= 0 || eNum <= 0) continue
                    seasons.add(sNum)
                    val epTitle = v.optString("title", "").ifBlank { "Episode $eNum" }
                    val label = "S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')} · $epTitle"
                    episodeMap[sNum to eNum] = SeriesEpisodeOption(
                        id = "$imdbId:$sNum:$eNum",
                        season = sNum,
                        episode = eNum,
                        label = label,
                        episodeTitle = epTitle,
                        qualityLabel = "HD",
                        audioLabel = if (movie.hasTamilAudio) "Tamil / Multi" else "Original",
                        stream = MovieStreamOption(
                            id = "ep_${imdbId}_${sNum}_$eNum",
                            title = "${movie.name} S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')}",
                            displayTitle = label,
                            sourceAddon = "Series Index",
                            providerName = "Series Index",
                            qualityLabel = "HD",
                            qualityRank = 200
                        )
                    )
                }
            }
        }

        // 2. Discover real scraped/indexed episode links from TamilMV / TamilBlasters / Direct mirrors
        val scrapedCandidates = mutableListOf<MovieStreamOption>()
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
                    if (direct.isBlank() && pending.isBlank()) continue
                    val q = s.optString("qualityLabel", extractQuality(s.optString("title")))
                    scrapedCandidates.add(
                        MovieStreamOption(
                            id = s.optString("id", "idx_ep_$i"),
                            title = s.optString("title", "${movie.name} Direct"),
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
                            filename = s.optString("filename", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }

        coroutineScope {
            val tasks = mutableListOf<kotlinx.coroutines.Deferred<List<MovieStreamOption>>>()
            if (topicUrl.isNotBlank()) {
                tasks += async { scrapeDirectWebsiteTopic(topicUrl, movie.name, 0, 0, context) }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += async { scrapeDirectWebsiteTopic(tbTopicUrl, movie.name, 0, 0, context) }
            }
            if (!topicUrl.contains("tamilmv", true)) {
                tasks += async { search1TamilMv(movie.name, movie.releaseYear, 0, 0, context) }
            }
            if (!topicUrl.contains("tamilblasters", true) && tbTopicUrl.isBlank()) {
                tasks += async { search1TamilBlasters(movie.name, movie.releaseYear, 0, 0, context) }
            }
            tasks += async { searchMoviesdaOrIsaiDub(movie.name, 0, 0, context) }
            tasks += async { searchKuttyMoviesForTitle(movie.name, movie.releaseYear, 0, 0, context) }
            tasks += async { searchNetMirror(movie.name, movie.releaseYear, 0, 0, context) }
            scrapedCandidates.addAll(tasks.awaitAll().flatten())
        }

        // Map discovered links into episode slots (updating existing Cinemeta entries or creating missing Tamil series episodes)
        for (st in scrapedCandidates) {
            val text = "${st.title} ${st.filename.orEmpty()} ${st.pendingResolveUrl.orEmpty()}"
            val parsed = parseEpisodeTag(text)
            if (parsed != null && parsed.episodeStart > 0) {
                val sNum = parsed.season.coerceAtLeast(1)
                val endEp = parsed.episodeEnd.coerceIn(parsed.episodeStart, parsed.episodeStart + 15)
                for (eNum in parsed.episodeStart..endEp) {
                    seasons.add(sNum)
                    val key = sNum to eNum
                    val existing = episodeMap[key]
                    val hasPlayable = !st.directUrl.isNullOrBlank() || !st.pendingResolveUrl.isNullOrBlank()
                    val existingHasPlayable = existing != null &&
                        (!existing.stream.directUrl.isNullOrBlank() || !existing.stream.pendingResolveUrl.isNullOrBlank())
                    if (existing == null || (!existingHasPlayable && hasPlayable) || (hasPlayable && st.qualityRank > existing.stream.qualityRank)) {
                        val sLabel = "S${sNum.toString().padStart(2, '0')}E${eNum.toString().padStart(2, '0')}"
                        episodeMap[key] = SeriesEpisodeOption(
                            id = "${movie.id}:$sNum:$eNum",
                            season = sNum,
                            episode = eNum,
                            label = existing?.label ?: "$sLabel · Episode $eNum",
                            episodeTitle = existing?.episodeTitle ?: "Episode $eNum",
                            sizeLabel = st.sizeLabel ?: existing?.sizeLabel,
                            qualityLabel = st.qualityLabel,
                            audioLabel = st.audioLabel,
                            stream = st
                        )
                    }
                }
            }
        }

        // If still empty for a known series, provide Season 1 Episode 1..8 placeholders that fetch real Stremio/mirror streams on tap
        if (episodeMap.isEmpty()) {
            seasons.add(1)
            for (eNum in 1..8) {
                val sLabel = "S01E${eNum.toString().padStart(2, '0')}"
                episodeMap[1 to eNum] = SeriesEpisodeOption(
                    id = "${movie.id}:1:$eNum",
                    season = 1,
                    episode = eNum,
                    label = "$sLabel · Episode $eNum",
                    episodeTitle = "Episode $eNum",
                    qualityLabel = "HD",
                    audioLabel = if (movie.hasTamilAudio) "Tamil / Multi" else "Original",
                    stream = scrapedCandidates.firstOrNull() ?: MovieStreamOption(
                        id = "ep_${movie.id}_1_$eNum",
                        title = "${movie.name} $sLabel",
                        displayTitle = "$sLabel · Tap to fetch streams",
                        sourceAddon = "Series Index",
                        providerName = "Series Index",
                        qualityLabel = "HD",
                        qualityRank = 200
                    )
                )
            }
        }

        val sortedEpisodes = episodeMap.values.sortedWith(compareBy({ it.season }, { it.episode }))
        seasons.toList().sorted() to sortedEpisodes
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
                            filename = s.optString("filename", "").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }

        val scraperCfg = getScraperConfig(context)
        val liveChunks = coroutineScope {
            val tasks = mutableListOf<kotlinx.coroutines.Deferred<List<MovieStreamOption>>>()
            if (imdbId.isNotEmpty()) {
                val stremioId = if (movie.isSeries && season > 0 && episode > 0) "$imdbId:$season:$episode" else imdbId
                val stremioType = if (movie.isSeries || season > 0) "series" else "movie"
                tasks += async { queryStremioAddon("MediaFusion", "https://mediafusion.elfhosted.com/stream/$stremioType/${encodeUrl(stremioId)}.json") }
                tasks += async { queryStremioAddon("Torrentio", "https://torrentio.strem.fun/stream/$stremioType/${encodeUrl(stremioId)}.json") }
            }
            if (topicUrl.isNotBlank()) {
                tasks += async { scrapeDirectWebsiteTopic(topicUrl, movie.name, season, episode, context) }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += async { scrapeDirectWebsiteTopic(tbTopicUrl, movie.name, season, episode, context) }
            }
            if (!topicUrl.contains("tamilmv", true)) {
                tasks += async { search1TamilMv(movie.name, movie.releaseYear, season, episode, context) }
            }
            if (!topicUrl.contains("tamilblasters", true) && tbTopicUrl.isBlank()) {
                tasks += async { search1TamilBlasters(movie.name, movie.releaseYear, season, episode, context) }
            }
            tasks += async { searchKuttyMoviesForTitle(movie.name, movie.releaseYear, season, episode, context) }
            tasks += async { searchMoviesdaOrIsaiDub(movie.name, season, episode, context) }
            tasks += async { searchNetMirror(movie.name, movie.releaseYear, season, episode, context) }
            if (scraperCfg.sources.isNotEmpty()) {
                tasks += async { scrapeCustomConfigSources(scraperCfg, movie, season, episode) }
            }
            tasks.awaitAll().flatten()
        }
        streams.addAll(liveChunks)

        val seen = HashSet<String>()
        streams
            .filter { st ->
                if (season > 0 && episode > 0) {
                    val matchScore = episodeMatchScore("${st.title} ${st.filename.orEmpty()}", season, episode)
                    if (matchScore < 0) return@filter false
                }
                seen.add("${st.directUrl}|${st.pendingResolveUrl}|${st.infoHash}|${st.magnetUri}|${st.title}")
            }
            .sortedWith(
                compareByDescending<MovieStreamOption> {
                    if (season > 0 && episode > 0) episodeMatchScore("${it.title} ${it.filename.orEmpty()}", season, episode) else 0
                }
                    .thenByDescending { streamPriorityTier(it) }
                    .thenByDescending { it.isTamilOrDual }
                    .thenByDescending { it.qualityRank }
                    .thenByDescending { it.seeders }
            )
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
            "tamilmv" -> TAMILMV_TLDS.forEach { list.add("https://www.1tamilmv.$it") }
            "tamilblasters" -> {
                TAMILBLASTERS_TLDS.forEach { list.add("https://www.1tamilblasters.$it") }
                TAMILBLASTERS_TLDS.take(4).forEach { list.add("https://www.tamilblasters.$it") }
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
            "attention required!" in low) && html.length < 45_000
    }

    private fun isDomainWorkingHtml(html: String?): Boolean {
        if (html.isNullOrBlank() || html.length < 350) return false
        val low = html.lowercase(Locale.US)
        if ("domain for sale" in low || "buy this domain" in low || "sedoparking" in low ||
            "this domain is parked" in low || "godaddy.com/forsale" in low || "hugedomains.com" in low
        ) return false
        return !isCloudflareChallengeHtml(html)
    }

    private suspend fun fetchHtmlSmart(
        url: String,
        referer: String? = null,
        timeoutMs: Int = 6500,
        userAgent: String? = null,
        allowWebView: Boolean = true
    ): String? {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return null
        val hdrs = LinkedHashMap<String, String>()
        if (!referer.isNullOrBlank()) hdrs["Referer"] = referer
        if (!userAgent.isNullOrBlank()) hdrs["User-Agent"] = userAgent

        var direct: String? = null
        var httpChallengeCode = false
        try {
            direct = ConnectivityRepository.getText(url, hdrs, timeoutMs)
        } catch (e: java.io.IOException) {
            val msg = e.message.orEmpty()
            httpChallengeCode = msg.startsWith("HTTP 403") || msg.startsWith("HTTP 429") || msg.startsWith("HTTP 503")
        } catch (_: Throwable) {
        }

        if (isDomainWorkingHtml(direct)) return direct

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
                    timeoutMs = timeoutMs.coerceIn(7500, 12000).toLong()
                )
                if (isDomainWorkingHtml(wv?.html)) return wv?.html
            }
        }
        return direct?.takeIf { it.length >= 350 && !isCloudflareChallengeHtml(it) }
    }

    private suspend fun fetchWithMirrorFailover(
        source: String,
        pathSuffix: String,
        context: Context? = null,
        timeoutMs: Int = 5500,
        allowWebViewOnBackup: Boolean = true
    ): Pair<String, String>? {
        val candidates = candidateOriginsFor(source)
        if (candidates.isEmpty()) return null
        val suffix = if (pathSuffix.startsWith("/")) pathSuffix else "/$pathSuffix"

        fun markWorking(origin: String): String {
            if (activeMirrors[source] != origin) {
                activeMirrors[source] = origin
                mirrorVerifiedAt[source] = System.currentTimeMillis()
                mirrorVia[source] = "auto-failover"
                context?.let { persistMirrors(it) }
            }
            return origin
        }

        // 1. Try current primary active mirror first (with WebView CF fallback enabled)
        val firstOrigin = candidates.first()
        val firstHtml = fetchHtmlSmart(
            url = "$firstOrigin$suffix",
            referer = "$firstOrigin/",
            timeoutMs = timeoutMs,
            allowWebView = true
        )
        if (isDomainWorkingHtml(firstHtml)) {
            return markWorking(firstOrigin) to firstHtml!!
        }

        // 2. Probe remaining candidate TLDs in parallel batches of 5 for fast discovery
        val cfCandidates = mutableListOf<String>()
        val probeTimeout = minOf(timeoutMs, 3800)
        for (batch in candidates.drop(1).chunked(5)) {
            val batchResults = coroutineScope {
                batch.map { origin ->
                    async {
                        val targetUrl = "$origin$suffix"
                        var html: String? = null
                        var maybeCf = false
                        try {
                            html = ConnectivityRepository.getText(
                                targetUrl,
                                mapOf("Referer" to "$origin/"),
                                probeTimeout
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
                return markWorking(winner.first) to winner.second!!
            }
            batchResults.filter { it.third }.forEach { cfCandidates.add(it.first) }
        }

        // 3. Fallback: try WebView CF challenge bypass on live Cloudflare-gated mirrors
        if (allowWebViewOnBackup) {
            val wvTargets = cfCandidates.take(3).ifEmpty { candidates.drop(1).take(2) }
            for (origin in wvTargets) {
                val html = fetchHtmlSmart(
                    url = "$origin$suffix",
                    referer = "$origin/",
                    timeoutMs = maxOf(timeoutMs, 8000),
                    allowWebView = true
                )
                if (isDomainWorkingHtml(html)) {
                    return markWorking(origin) to html!!
                }
            }
        }
        return null
    }

    private fun cleanSearchTitle(title: String): String =
        title.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?i)\\b(tamil|dubbed|hd|hq|1080p|720p|480p|360p|2160p|4k|uhd|web-?dl|webrip|hdrip|bluray|dvdrip|predvd|camrip|esub|hdtv|hevc|x264|x265|ddp?5\\.1|aac|full\\s*movie)\\b"), " ")
            .replace(Regex("[._|:/-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title.trim() }

    private fun collapseVowelDoubles(s: String): String =
        s.replace("aa", "a")
            .replace("ee", "i")
            .replace("oo", "u")
            .replace("th", "t")
            .replace("dh", "d")

    private fun scoreSearchTitleMatch(candidateText: String, targetTitle: String, year: String?): Int {
        val normCand = normalizeTitle(candidateText)
        val normTarget = normalizeTitle(targetTitle)
        if (normTarget.length < 2 || normCand.length < 2) return -1
        val lowCand = candidateText.lowercase(Locale.US).replace(Regex("[._-]+"), " ")
        var score = 0
        if (normCand.contains(normTarget)) {
            score += 10
        } else if (normTarget.length >= 4 && collapseVowelDoubles(normCand).contains(collapseVowelDoubles(normTarget))) {
            score += 8
        } else {
            val words = targetTitle.lowercase(Locale.US)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 2 || (it.length == 1 && it[0].isDigit()) }
            if (words.isEmpty()) return -1
            val candTokens = lowCand.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()
            val hits = words.count { w ->
                w in candTokens || (w.length >= 3 && w in normCand) ||
                    (w.length >= 4 && collapseVowelDoubles(w) in collapseVowelDoubles(normCand))
            }
            if (hits == words.size) score += 7
            else if (words.size >= 2 && hits * 10 >= words.size * 6) score += 5
            else if (words.size == 1 && hits == 1) score += 6
            else return -1
        }
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }
        if (cleanYr != null && cleanYr in candidateText) score += 3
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
            val scope = doc.select("article .cPost_contentWrap, div[data-role=commentContent], .entry-content, article").ifEmpty { doc.select("body") }
            val provider = if ("tamilblasters" in usedUrl) "1TamilBlasters" else "1TamilMV"
            val seen = LinkedHashSet<String>()
            val seenHashes = LinkedHashSet<String>()

            // 1. Scan all anchors, magnet links, and embedded iframes/video sources
            for (el in scope.select("a[href], iframe[src], video source[src], video[src]")) {
                val rawHref = (el.absUrl("href").ifBlank { el.attr("href") }.ifBlank { el.absUrl("src") }).trim()
                if (rawHref.isEmpty()) continue
                val anchorText = el.text().replace(Regex("\\s+"), " ").trim()
                val parentLine = el.parent()?.text()?.replace(Regex("\\s+"), " ")?.trim()?.take(220).orEmpty()
                val contextText = if (anchorText.length >= 6) anchorText else "$parentLine $anchorText".trim()

                if (rawHref.startsWith("magnet:", ignoreCase = true)) {
                    val hm = MAGNET_HASH_RE.matcher(rawHref)
                    if (hm.find()) {
                        val hash = hm.group(1)?.lowercase(Locale.US).orEmpty()
                        if (hash.isNotEmpty() && seenHashes.add(hash)) {
                            if (season > 0 && episode > 0 && episodeMatchScore(contextText, season, episode) < 0) continue
                            val q = extractQuality("$contextText $rawHref")
                            val sz = SIZE_RE.matcher(contextText).let { if (it.find()) it.group(1)?.uppercase(Locale.US) else null }
                            val epLabel = parseEpisodeTag(contextText)?.let {
                                if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} Pack"
                                else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
                            }
                            torrentOut.add(
                                MovieStreamOption(
                                    id = "${provider.lowercase(Locale.US)}_mag_${hash.take(10)}",
                                    title = contextText.ifBlank { "$provider · $q Magnet" },
                                    displayTitle = listOfNotNull(epLabel, q, "In-App Torrent").joinToString(" · "),
                                    sourceAddon = "$provider Magnet",
                                    providerName = "$provider · Magnet",
                                    qualityLabel = q,
                                    qualityRank = qualityRank(q),
                                    sizeLabel = sz,
                                    infoHash = hash,
                                    magnetUri = rawHref,
                                    isTorrentFile = true,
                                    referer = usedUrl
                                )
                            )
                        }
                    }
                    continue
                }

                if (!ConnectivityRepository.isPublicHttpUrl(rawHref)) continue
                val lower = rawHref.lowercase(Locale.US)
                val host = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(rawHref)).host?.lowercase(Locale.US) }.getOrNull() ?: continue
                val isAttachmentTorrent = isTorrentUrl(lower)
                if (!isAttachmentTorrent && IGNORED_TOPIC_HOSTS.any { it in host }) continue
                if (Regex(".*\\.(jpg|jpeg|png|gif|webp|svg|ico|css|js)(?:[?#]|$).*").matches(lower)) continue
                if (!seen.add(rawHref)) continue

                val isGDrive = "drive.google.com" in host || "drive.usercontent.google.com" in host
                val isDirectHost = isGDrive || KNOWN_DIRECT_HOSTS.any { it in host }
                val isWrapper = KNOWN_WRAPPER_HOSTS.any { it in host }
                val signal = "$contextText $lower".lowercase(Locale.US)
                val mentionsDirect = isAttachmentTorrent ||
                    "drive" in signal || "direct" in signal || "download" in signal ||
                    "watch" in signal || "online" in signal || "stream" in signal ||
                    "ep" in signal || "s0" in signal || "1080p" in signal || "720p" in signal ||
                    "480p" in signal || "4k" in signal || "hdrip" in signal || "web-dl" in signal ||
                    SIZE_RE.matcher(contextText).find()
                if (!isDirectHost && !isWrapper && !mentionsDirect && !VIDEO_EXTRACT_RE.matcher(rawHref).find()) continue

                if (season > 0 && episode > 0 && episodeMatchScore(contextText, season, episode) < 0) continue

                val q = extractQuality("$contextText $lower")
                val sz = SIZE_RE.matcher(contextText).let { if (it.find()) it.group(1)?.uppercase(Locale.US) else null }
                val epLabel = parseEpisodeTag(contextText)?.let {
                    if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} Pack"
                    else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
                }

                if (isAttachmentTorrent) {
                    torrentOut.add(
                        MovieStreamOption(
                            id = "${provider.lowercase(Locale.US)}_tor_${Math.abs(rawHref.hashCode())}",
                            title = contextText.ifBlank { "$provider · $q Torrent" },
                            displayTitle = listOfNotNull(epLabel, q, "Torrent File").joinToString(" · "),
                            sourceAddon = "$provider Torrent",
                            providerName = "$provider · Torrent",
                            qualityLabel = q,
                            qualityRank = qualityRank(q),
                            sizeLabel = sz,
                            pendingResolveUrl = rawHref,
                            needsResolve = false,
                            isTorrentFile = true,
                            referer = usedUrl
                        )
                    )
                } else {
                    val directVideo = if (VIDEO_EXTRACT_RE.matcher(rawHref).find()) rawHref else null
                    directOut.add(
                        MovieStreamOption(
                            id = "${provider.lowercase(Locale.US)}_${Math.abs(rawHref.hashCode())}",
                            title = contextText.ifBlank { "$provider · $q Direct" },
                            displayTitle = listOfNotNull(epLabel, q, if (isGDrive) "GDrive Direct" else "Tamil Direct").joinToString(" · "),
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
                            referer = usedUrl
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
                val cand = pm.group(0)?.trimEnd('.', ',', ';', ']') ?: continue
                if (!ConnectivityRepository.isPublicHttpUrl(cand)) continue
                val lowC = cand.lowercase(Locale.US)
                if (isTorrentUrl(lowC)) continue
                val cHost = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(cand)).host?.lowercase(Locale.US) }.getOrNull() ?: continue
                if (IGNORED_TOPIC_HOSTS.any { it in cHost }) continue
                val isUsefulDirect = VIDEO_EXTRACT_RE.matcher(cand).find() ||
                    "drive.google.com" in cHost ||
                    KNOWN_DIRECT_HOSTS.any { it in cHost } ||
                    KNOWN_WRAPPER_HOSTS.any { it in cHost }
                if (!isUsefulDirect || !seen.add(cand)) continue
                extraPlainCount++
                val isDirect = VIDEO_EXTRACT_RE.matcher(cand).find()
                val isGDrive = "drive.google.com" in cHost || "drive.usercontent.google.com" in cHost
                val q = extractQuality(cand)
                directOut.add(
                    MovieStreamOption(
                        id = "${provider.lowercase(Locale.US)}_txt_${Math.abs(cand.hashCode())}",
                        title = "$provider · $q Direct",
                        displayTitle = "$q · ${if (isGDrive) "GDrive Direct" else "Tamil Direct"}",
                        sourceAddon = "$provider Direct",
                        providerName = if (isGDrive) "$provider · Google Drive" else "$provider · Direct",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = if (isDirect) cand else null,
                        pendingResolveUrl = if (!isDirect) cand else null,
                        needsResolve = !isDirect,
                        isGoogleDrive = isGDrive,
                        isMultiHopAdLink = KNOWN_WRAPPER_HOSTS.any { it in cHost },
                        referer = usedUrl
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
                            title = "$provider · Magnet",
                            displayTitle = "HD · In-App Torrent",
                            sourceAddon = "$provider Magnet",
                            providerName = "$provider · Magnet",
                            qualityLabel = "HD",
                            qualityRank = 180,
                            infoHash = hash,
                            isTorrentFile = true,
                            referer = usedUrl
                        )
                    )
                }
            }
        }
        // Strictly return Direct links FIRST, then Torrents/Magnets as fallback
        return directOut.sortedByDescending { streamPriorityTier(it) * 1000 + it.qualityRank } +
            torrentOut.sortedByDescending { it.qualityRank }
    }

    private suspend fun search1TamilMv(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val clean = cleanSearchTitle(title)
        if (clean.length < 2) return emptyList()
        val enc = encodeUrl(clean)

        val candidatePages = listOf(
            "/index.php?/search/&q=$enc&quick=1&type=forums_topic",
            "/index.php?/search/&q=$enc",
            "/?s=$enc",
            if (season > 0) "/index.php?/forums/forum/13-tamil-web-series/" else "/index.php?/forums/forum/11-tamil-movies/",
            "/"
        )

        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()
        for (path in candidatePages) {
            val res = fetchWithMirrorFailover("tamilmv", path, context, timeoutMs = 5500, allowWebViewOnBackup = true) ?: continue
            val (origin, html) = res
            val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: continue
            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href").trim()
                val text = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
                if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                if ("forums/topic/" !in lowHref && "index.php?/topic/" !in lowHref) continue
                if (!seenUrls.add(href)) continue
                val sc = scoreSearchTitleMatch(text, clean, year)
                if (sc >= 4) topicCandidates.add(sc to href)
            }
            if (topicCandidates.isNotEmpty()) break
        }

        val topTopics = topicCandidates.sortedByDescending { it.first }.take(3).map { it.second }
        if (topTopics.isEmpty()) return emptyList()
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= 15) break
        }
        return out
    }

    private suspend fun search1TamilBlasters(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val clean = cleanSearchTitle(title)
        if (clean.length < 2) return emptyList()
        val enc = encodeUrl(clean)

        val candidatePages = listOf(
            "/?s=$enc",
            "/category/tamil-movies/",
            "/"
        )

        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()
        for (path in candidatePages) {
            val res = fetchWithMirrorFailover("tamilblasters", path, context, timeoutMs = 5500, allowWebViewOnBackup = true) ?: continue
            val (origin, html) = res
            val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: continue
            val anchors = doc.select("h2 a[href], h3 a[href], .entry-title a[href], article a[href], a[href]")
            for (a in anchors) {
                val href = a.absUrl("href").trim()
                val text = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
                if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                if ("/category/" in lowHref || "/tag/" in lowHref || "/page/" in lowHref || "?s=" in lowHref) continue
                if (!seenUrls.add(href)) continue
                val sc = scoreSearchTitleMatch(text, clean, year)
                if (sc >= 4) topicCandidates.add(sc to href)
            }
            if (topicCandidates.isNotEmpty()) break
        }

        val topTopics = topicCandidates.sortedByDescending { it.first }.take(3).map { it.second }
        if (topTopics.isEmpty()) return emptyList()
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= 15) break
        }
        return out
    }

    private suspend fun searchNetMirror(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val clean = cleanSearchTitle(title)
        if (clean.length < 2) return emptyList()
        val enc = encodeUrl(clean)
        val searchRes = fetchWithMirrorFailover("netmirror", "/?s=$enc", context, timeoutMs = 5500, allowWebViewOnBackup = true)
            ?: fetchWithMirrorFailover("netmirror", "/search.php?q=$enc", context, timeoutMs = 5500, allowWebViewOnBackup = true)
            ?: fetchWithMirrorFailover("netmirror", "/", context, timeoutMs = 5000, allowWebViewOnBackup = true)
            ?: return emptyList()

        val (origin, html) = searchRes
        val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: return emptyList()
        val detailPages = mutableListOf<Pair<Int, String>>()
        val seen = HashSet<String>()
        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").trim()
            val text = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
            if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
            if (!seen.add(href)) continue
            val sc = scoreSearchTitleMatch(text, clean, year)
            if (sc >= 4) detailPages.add(sc to href)
        }

        val out = mutableListOf<MovieStreamOption>()
        for ((_, pageUrl) in detailPages.sortedByDescending { it.first }.take(2)) {
            val pageHtml = fetchHtmlSmart(pageUrl, origin, 5500, allowWebView = true) ?: continue
            val pageDoc = runCatching { Jsoup.parse(pageHtml, pageUrl) }.getOrNull() ?: continue

            val vm = VIDEO_EXTRACT_RE.matcher(pageHtml)
            while (vm.find() && out.size < 6) {
                val media = vm.group(1) ?: continue
                if (!ConnectivityRepository.isPublicHttpUrl(media)) continue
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
                        referer = pageUrl
                    )
                )
            }

            for (a in pageDoc.select("a[href], iframe[src], video source[src], video[src]")) {
                val cand = (a.absUrl("href").ifBlank { a.absUrl("src") }).trim()
                if (!ConnectivityRepository.isPublicHttpUrl(cand)) continue
                val low = cand.lowercase(Locale.US)
                val label = a.text().replace(Regex("\\s+"), " ").trim()
                if (season > 0 && episode > 0 && label.isNotBlank() && episodeMatchScore(label, season, episode) < 0) continue
                val isMedia = VIDEO_EXTRACT_RE.matcher(cand).find() ||
                    KNOWN_DIRECT_HOSTS.any { it in low } || KNOWN_WRAPPER_HOSTS.any { it in low } ||
                    "watch" in low || "stream" in low || "play" in low || "download" in low
                if (!isMedia) continue
                val q = extractQuality("$label $cand")
                val isDirect = VIDEO_EXTRACT_RE.matcher(cand).find()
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
                        referer = pageUrl
                    )
                )
                if (out.size >= 8) break
            }
        }
        return out
    }

    private suspend fun searchKuttyMoviesForTitle(
        title: String,
        year: String?,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val clean = cleanSearchTitle(title)
        val uSlug = clean.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')
        val hSlug = uSlug.replace('_', '-')
        if (uSlug.length < 2) return out
        val cleanYr = year?.takeIf { Regex("(19|20)\\d{2}").matches(it) }.orEmpty()

        val paths = listOfNotNull(
            if (cleanYr.isNotEmpty()) "/kuttymovies/${uSlug}_$cleanYr.html" else null,
            "/kuttymovies/$uSlug.html",
            if (cleanYr.isNotEmpty()) "/tamil-movies/$hSlug-$cleanYr-movie-download/" else null,
            if (cleanYr.isNotEmpty()) "/$hSlug-$cleanYr-tamil-movie/" else null,
            "/$hSlug-movie-download/",
            "/$hSlug/",
            "/?s=${encodeUrl(clean)}",
            "/search/?q=${encodeUrl(clean)}",
            if (cleanYr.isNotEmpty()) "/tamil-$cleanYr-movies/" else "/tamil-2026-movies/",
            "/"
        )

        val seenUrls = HashSet<String>()
        for (path in paths) {
            val res = fetchWithMirrorFailover("kuttymovies", path, context, timeoutMs = 5000, allowWebViewOnBackup = true) ?: continue
            val (origin, html) = res
            val doc = runCatching { Jsoup.parse(html, "$origin$path") }.getOrNull() ?: continue
            val subPagesToVisit = mutableListOf<String>()

            for (a in doc.select("a[href]")) {
                val href = a.absUrl("href").trim()
                val label = a.text().replace(Regex("\\s+"), " ").trim()
                if (!ConnectivityRepository.isPublicHttpUrl(href)) continue
                val lowHref = href.lowercase(Locale.US)
                val lowLabel = label.lowercase(Locale.US)
                if ("trailer" in lowLabel || "sample" in lowLabel) continue

                val isDownloadLink = "/movies/download/" in lowHref ||
                    "dwnlink" in a.className().lowercase(Locale.US) ||
                    VIDEO_EXTRACT_RE.matcher(href).find() ||
                    KNOWN_DIRECT_HOSTS.any { it in lowHref } ||
                    KNOWN_WRAPPER_HOSTS.any { it in lowHref }

                if (isDownloadLink && seenUrls.add(href)) {
                    if (season > 0 && episode > 0 && episodeMatchScore(label, season, episode) < 0) continue
                    val q = extractQuality("$label $href")
                    val isDirect = VIDEO_EXTRACT_RE.matcher(href).find()
                    out.add(
                        MovieStreamOption(
                            id = "kutty_${Math.abs(href.hashCode())}",
                            title = (label.ifBlank { clean }) + " · KuttyMovies",
                            displayTitle = "$q · Tamil Direct",
                            sourceAddon = "KuttyMovies",
                            providerName = "KuttyMovies",
                            qualityLabel = if (q == "HD") "720p" else q,
                            qualityRank = qualityRank(q),
                            directUrl = if (isDirect) href else null,
                            pendingResolveUrl = if (!isDirect) href else null,
                            needsResolve = !isDirect,
                            referer = "$origin$path"
                        )
                    )
                    if (out.size >= 8) return out
                } else if ((("/movies/" in lowHref && scoreSearchTitleMatch(label.ifBlank { lowHref }, clean, year) >= 4) ||
                        scoreSearchTitleMatch(label, clean, year) >= 5) &&
                    subPagesToVisit.size < 3 && href !in subPagesToVisit
                ) {
                    subPagesToVisit.add(href)
                }
            }

            if (out.isEmpty() && subPagesToVisit.isNotEmpty()) {
                for (subUrl in subPagesToVisit) {
                    val subHtml = fetchHtmlSmart(subUrl, "$origin$path", 5000, allowWebView = true) ?: continue
                    val subDoc = runCatching { Jsoup.parse(subHtml, subUrl) }.getOrNull() ?: continue
                    for (subA in subDoc.select("a[href]")) {
                        val subHref = subA.absUrl("href").trim()
                        val subLabel = subA.text().replace(Regex("\\s+"), " ").trim()
                        if (!ConnectivityRepository.isPublicHttpUrl(subHref) || !seenUrls.add(subHref)) continue
                        val lowSub = subHref.lowercase(Locale.US)
                        if ("/movies/download/" in lowSub || VIDEO_EXTRACT_RE.matcher(subHref).find() ||
                            KNOWN_DIRECT_HOSTS.any { it in lowSub } || KNOWN_WRAPPER_HOSTS.any { it in lowSub } ||
                            "download" in subLabel.lowercase(Locale.US) || "720p" in subLabel.lowercase(Locale.US) ||
                            "1080p" in subLabel.lowercase(Locale.US) || "mp4" in subLabel.lowercase(Locale.US)
                        ) {
                            if (season > 0 && episode > 0 && episodeMatchScore(subLabel, season, episode) < 0) continue
                            val q = extractQuality("$subLabel $subHref")
                            val isDirect = VIDEO_EXTRACT_RE.matcher(subHref).find()
                            out.add(
                                MovieStreamOption(
                                    id = "kutty_${Math.abs(subHref.hashCode())}",
                                    title = (subLabel.ifBlank { clean }) + " · KuttyMovies",
                                    displayTitle = "$q · Tamil Direct",
                                    sourceAddon = "KuttyMovies",
                                    providerName = "KuttyMovies",
                                    qualityLabel = if (q == "HD") "720p" else q,
                                    qualityRank = qualityRank(q),
                                    directUrl = if (isDirect) subHref else null,
                                    pendingResolveUrl = if (!isDirect) subHref else null,
                                    needsResolve = !isDirect,
                                    referer = subUrl
                                )
                            )
                            if (out.size >= 8) return out
                        }
                    }
                }
            }
            if (out.isNotEmpty()) break
        }
        return out
    }

    private suspend fun searchMoviesdaOrIsaiDub(
        title: String,
        season: Int = 0,
        episode: Int = 0,
        context: Context? = null
    ): List<MovieStreamOption> {
        val out = mutableListOf<MovieStreamOption>()
        val clean = cleanSearchTitle(title)
        val normTarget = normalizeTitle(clean)
        if (normTarget.length < 2) return out
        val hSlug = clean.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val searchQuery = if (season > 0) "$clean season $season" else clean
        val encQ = encodeUrl(searchQuery)

        for (sourceKey in listOf("moviesda", "isaidub")) {
            val provider = if (sourceKey == "isaidub") "isaiDub" else "Moviesda"
            val candidatePaths = listOfNotNull(
                "/search/?q=$encQ",
                "/?s=$encQ",
                if (hSlug.length >= 2) "/$hSlug-movie-download/" else null,
                "/tamil-2026-movies/",
                "/tamil-2025-movies/",
                "/"
            )

            val candidatePages = mutableListOf<Pair<String, String>>()
            val seenHrefs = HashSet<String>()
            var activeBase = ""
            for (cPath in candidatePaths) {
                val res = fetchWithMirrorFailover(sourceKey, cPath, context, timeoutMs = 5500, allowWebViewOnBackup = true) ?: continue
                activeBase = res.first
                val doc = runCatching { Jsoup.parse(res.second, "$activeBase$cPath") }.getOrNull() ?: continue
                for (a in doc.select("a[href]")) {
                    val text = a.text().replace(Regex("\\s+"), " ").trim()
                    val href = a.absUrl("href").trim()
                    if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                    if (!seenHrefs.add(href)) continue
                    if (scoreSearchTitleMatch(text, clean, null) >= 4 || normalizeTitle(text).contains(normTarget)) {
                        candidatePages.add(text to href)
                        if (candidatePages.size >= 3) break
                    }
                }
                if (candidatePages.isNotEmpty()) break
            }
            val base = activeBase.ifBlank { activeMirrors[sourceKey].orEmpty() }

            // Traverse 1–2 hops into matched movie/series page to reach actual quality/download links
            for ((pageTitle, pageHref) in candidatePages) {
                val subHtml = fetchHtmlSmart(pageHref, "$base/", 5000, allowWebView = true) ?: continue
                val subDoc = runCatching { Jsoup.parse(subHtml, pageHref) }.getOrNull() ?: continue
                val deepFolders = mutableListOf<Pair<String, String>>()

                for (subA in subDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                    val subTxt = subA.text().replace(Regex("\\s+"), " ").trim()
                    val subHref = subA.absUrl("href").trim()
                    if (subTxt.length < 2 || !ConnectivityRepository.isPublicHttpUrl(subHref)) continue
                    val lowSub = subTxt.lowercase(Locale.US)
                    val lowHref = subHref.lowercase(Locale.US)
                    if ("trailer" in lowSub || "sample" in lowSub || "home" == lowSub || "disclaimer" in lowSub) continue

                    if (season > 0 && episode > 0) {
                        val sc = episodeMatchScore(subTxt, season, episode)
                        if (sc < 0) continue
                    }

                    val looksLikeQualityOrDownload = VIDEO_EXTRACT_RE.matcher(subHref).find() ||
                        "/download/" in lowHref || "dwnlink" in subA.className().lowercase(Locale.US) ||
                        "1080p" in lowSub || "720p" in lowSub || "480p" in lowSub ||
                        "single part" in lowSub || "original" in lowSub || "mp4" in lowSub ||
                        KNOWN_DIRECT_HOSTS.any { it in lowHref } || KNOWN_WRAPPER_HOSTS.any { it in lowHref }

                    if (looksLikeQualityOrDownload && seenHrefs.add("res:$subHref")) {
                        val q = extractQuality("$subTxt $pageTitle")
                        val isDirect = VIDEO_EXTRACT_RE.matcher(subHref).find()
                        out.add(
                            MovieStreamOption(
                                id = "${sourceKey}_${Math.abs(subHref.hashCode())}",
                                title = "$subTxt · $provider",
                                displayTitle = "$q · $provider",
                                sourceAddon = provider,
                                providerName = provider,
                                qualityLabel = q,
                                qualityRank = qualityRank(q),
                                directUrl = if (isDirect) subHref else null,
                                pendingResolveUrl = if (!isDirect) subHref else null,
                                needsResolve = !isDirect,
                                referer = pageHref
                            )
                        )
                    } else if ((subA.parent()?.hasClass("f") == true || "/download" in lowHref || "server" in lowSub) &&
                        deepFolders.size < 3 && subHref != pageHref
                    ) {
                        deepFolders.add(subTxt to subHref)
                    }
                }

                if (out.isEmpty() && deepFolders.isNotEmpty()) {
                    for ((folderTitle, folderUrl) in deepFolders) {
                        val fHtml = fetchHtmlSmart(folderUrl, pageHref, 4500, allowWebView = true) ?: continue
                        val fDoc = runCatching { Jsoup.parse(fHtml, folderUrl) }.getOrNull() ?: continue
                        for (fa in fDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                            val fTxt = fa.text().replace(Regex("\\s+"), " ").trim()
                            val fHref = fa.absUrl("href").trim()
                            if (fTxt.length < 2 || !ConnectivityRepository.isPublicHttpUrl(fHref) || !seenHrefs.add("res:$fHref")) continue
                            if (season > 0 && episode > 0 && episodeMatchScore(fTxt, season, episode) < 0) continue
                            val lowF = "$fTxt $fHref".lowercase(Locale.US)
                            if (VIDEO_EXTRACT_RE.matcher(fHref).find() || "download" in lowF || "720p" in lowF ||
                                "1080p" in lowF || "mp4" in lowF || KNOWN_DIRECT_HOSTS.any { it in lowF } ||
                                KNOWN_WRAPPER_HOSTS.any { it in lowF }
                            ) {
                                val q = extractQuality("$fTxt $folderTitle $pageTitle")
                                val isDirect = VIDEO_EXTRACT_RE.matcher(fHref).find()
                                out.add(
                                    MovieStreamOption(
                                        id = "${sourceKey}_${Math.abs(fHref.hashCode())}",
                                        title = "$fTxt · $provider",
                                        displayTitle = "$q · $provider",
                                        sourceAddon = provider,
                                        providerName = provider,
                                        qualityLabel = q,
                                        qualityRank = qualityRank(q),
                                        directUrl = if (isDirect) fHref else null,
                                        pendingResolveUrl = if (!isDirect) fHref else null,
                                        needsResolve = !isDirect,
                                        referer = folderUrl
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (out.isEmpty()) {
                for ((text, href) in candidatePages) {
                    if (season > 0 && episode > 0 && episodeMatchScore(text, season, episode) < 0) continue
                    out.add(
                        MovieStreamOption(
                            id = "${sourceKey}_${Math.abs(href.hashCode())}",
                            title = "$text · Direct MP4",
                            displayTitle = "HD · $provider",
                            sourceAddon = provider,
                            providerName = provider,
                            qualityLabel = "720p",
                            qualityRank = 200,
                            pendingResolveUrl = href,
                            needsResolve = true,
                            referer = "$base/"
                        )
                    )
                    if (out.size >= 4) break
                }
            }
        }
        return out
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
            "netmirror" in low || "netfree" in low -> "netmirror"
            else -> ""
        }
        val provider = MIRROR_LABELS[sourceKey]?.first ?: "Direct Mirror"
        val effectiveUrl = if (sourceKey.isNotEmpty()) rewriteUrlToActiveMirror(sourceKey, rawUrl) else rawUrl
        val html = fetchHtmlSmart(effectiveUrl, extractOrigin(effectiveUrl)?.let { "$it/" }, 6500, allowWebView = true)
            ?: return emptyList()
        val doc = runCatching { Jsoup.parse(html, effectiveUrl) }.getOrNull() ?: return emptyList()

        val out = mutableListOf<MovieStreamOption>()
        val seen = HashSet<String>()
        val subPages = mutableListOf<Pair<String, String>>()

        val vm = VIDEO_EXTRACT_RE.matcher(html)
        while (vm.find() && out.size < 6) {
            val media = vm.group(1) ?: continue
            if (!ConnectivityRepository.isPublicHttpUrl(media) || !seen.add(media)) continue
            val q = extractQuality("$media $title")
            out.add(
                MovieStreamOption(
                    id = "topic_${Math.abs(media.hashCode())}",
                    title = "$title · $provider",
                    displayTitle = "$q · $provider Direct",
                    sourceAddon = provider,
                    providerName = provider,
                    qualityLabel = q,
                    qualityRank = qualityRank(q),
                    directUrl = media,
                    referer = effectiveUrl
                )
            )
        }

        for (a in doc.select("div.f a[href], a.dwnLink[href], a[href], iframe[src]")) {
            val href = (a.absUrl("href").ifBlank { a.absUrl("src") }).trim()
            val txt = a.text().replace(Regex("\\s+"), " ").trim()
            if (!ConnectivityRepository.isPublicHttpUrl(href) || !seen.add(href)) continue
            val lowHref = href.lowercase(Locale.US)
            val lowTxt = txt.lowercase(Locale.US)
            if ("home" == lowTxt || "disclaimer" in lowTxt || "trailer" in lowTxt || "sample" in lowTxt) continue
            if (season > 0 && episode > 0 && txt.isNotBlank() && episodeMatchScore(txt, season, episode) < 0) continue

            val isMediaOrHost = VIDEO_EXTRACT_RE.matcher(href).find() ||
                "/download/" in lowHref || "/movies/download/" in lowHref ||
                "dwnlink" in a.className().lowercase(Locale.US) ||
                KNOWN_DIRECT_HOSTS.any { it in lowHref } || KNOWN_WRAPPER_HOSTS.any { it in lowHref } ||
                "1080p" in lowTxt || "720p" in lowTxt || "480p" in lowTxt || "mp4" in lowTxt || "single part" in lowTxt

            if (isMediaOrHost) {
                val q = extractQuality("$txt $title $lowHref")
                val isDirect = VIDEO_EXTRACT_RE.matcher(href).find()
                out.add(
                    MovieStreamOption(
                        id = "topic_${Math.abs(href.hashCode())}",
                        title = txt.ifBlank { "$title · $provider" },
                        displayTitle = "$q · $provider",
                        sourceAddon = provider,
                        providerName = provider,
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        directUrl = if (isDirect) href else null,
                        pendingResolveUrl = if (!isDirect) href else null,
                        needsResolve = !isDirect,
                        referer = effectiveUrl
                    )
                )
            } else if ((a.parent()?.hasClass("f") == true || "server" in lowTxt || "download" in lowTxt) && subPages.size < 3) {
                subPages.add(txt to href)
            }
        }

        if (out.isEmpty() && subPages.isNotEmpty()) {
            for ((subTxt, subUrl) in subPages) {
                val subHtml = fetchHtmlSmart(subUrl, effectiveUrl, 5000, allowWebView = true) ?: continue
                val subDoc = runCatching { Jsoup.parse(subHtml, subUrl) }.getOrNull() ?: continue
                for (sa in subDoc.select("a.dwnLink[href], a[href], video source[src]")) {
                    val sHref = (sa.absUrl("href").ifBlank { sa.absUrl("src") }).trim()
                    val sTxt = sa.text().replace(Regex("\\s+"), " ").trim()
                    if (!ConnectivityRepository.isPublicHttpUrl(sHref) || !seen.add(sHref)) continue
                    val lowS = "$sTxt $sHref".lowercase(Locale.US)
                    if (VIDEO_EXTRACT_RE.matcher(sHref).find() || "download" in lowS ||
                        KNOWN_DIRECT_HOSTS.any { it in lowS } || KNOWN_WRAPPER_HOSTS.any { it in lowS } ||
                        "720p" in lowS || "1080p" in lowS || "mp4" in lowS
                    ) {
                        val q = extractQuality("$sTxt $subTxt $title")
                        val isDirect = VIDEO_EXTRACT_RE.matcher(sHref).find()
                        out.add(
                            MovieStreamOption(
                                id = "topic_${Math.abs(sHref.hashCode())}",
                                title = sTxt.ifBlank { "$title · $provider" },
                                displayTitle = "$q · $provider",
                                sourceAddon = provider,
                                providerName = provider,
                                qualityLabel = q,
                                qualityRank = qualityRank(q),
                                directUrl = if (isDirect) sHref else null,
                                pendingResolveUrl = if (!isDirect) sHref else null,
                                needsResolve = !isDirect,
                                referer = subUrl
                            )
                        )
                    }
                }
            }
        }
        return out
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

        data class SiteTarget(val source: String, val paths: List<String>, val topicMustContain: List<String>)
        val targets = if (encQ.isNotEmpty()) {
            listOf(
                SiteTarget("tamilmv", listOf("/index.php?/search/&q=$encQ&quick=1&type=forums_topic", "/?s=$encQ"), listOf("forums/topic/", "index.php?/topic/")),
                SiteTarget("tamilblasters", listOf("/?s=$encQ"), emptyList()),
                SiteTarget("moviesda", listOf("/search/?q=$encQ", "/?s=$encQ"), emptyList()),
                SiteTarget("isaidub", listOf("/search/?q=$encQ", "/?s=$encQ"), emptyList()),
                SiteTarget("kuttymovies", listOf("/?s=$encQ", "/search/?q=$encQ"), emptyList()),
                SiteTarget("netmirror", listOf("/?s=$encQ", "/search.php?q=$encQ"), emptyList())
            )
        } else {
            listOf(
                SiteTarget("tamilmv", listOf("/index.php?/forums/forum/11-tamil-movies/", "/"), listOf("forums/topic/", "index.php?/topic/")),
                SiteTarget("tamilblasters", listOf("/category/tamil-movies/", "/"), emptyList()),
                SiteTarget("moviesda", listOf("/tamil-2026-movies/", "/"), emptyList()),
                SiteTarget("isaidub", listOf("/tamil-2026-movies/", "/"), emptyList()),
                SiteTarget("kuttymovies", listOf("/tamil-2026-movies/", "/"), emptyList())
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

                for (a in doc.select("h2 a[href], h3 a[href], .entry-title a[href], article a[href], div.f a[href], a[href]")) {
                    val href = a.absUrl("href").trim()
                    val rawTitle = a.text().ifBlank { a.attr("title") }.replace(Regex("\\s+"), " ").trim()
                    if (rawTitle.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
                    val lowHref = href.lowercase(Locale.US)
                    if ("/category/" in lowHref || "/tag/" in lowHref || "/page/" in lowHref ||
                        "?s=" in lowHref || "/search" in lowHref || "/login" in lowHref ||
                        "/register" in lowHref || lowHref.trimEnd('/') == origin.trimEnd('/')
                    ) continue
                    if (target.topicMustContain.isNotEmpty() && target.topicMustContain.none { it in lowHref }) continue
                    if (!seenTopics.add(href)) continue

                    if (cleanQ.isNotEmpty() && scoreSearchTitleMatch(rawTitle, cleanQ, null) < 4) continue
                    val displayName = extractLiveDisplayTitle(rawTitle)
                    if (displayName.length < 2) continue

                    val yr = parseYear(rawTitle)
                    val lowRaw = rawTitle.lowercase(Locale.US)
                    val isSeries = SERIES_MARKER_RE.matcher(rawTitle).find()
                    val isDubbed = target.source == "isaidub" || "dubbed" in lowRaw || "hindi" in lowRaw ||
                        "telugu" in lowRaw || "english" in lowRaw || "dual audio" in lowRaw
                    val imgEl = a.parent()?.selectFirst("img") ?: a.closest("article, div")?.selectFirst("img")
                    val imgUrl = sanitizeImgUrl(imgEl?.absUrl("src")?.ifBlank { imgEl.absUrl("data-src") })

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
                            qualityBadge = extractQuality(rawTitle),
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

        perSite.distinctBy { "${normalizeTitle(it.name)}::${it.releaseYear}" }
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
                    val res = fetchWithMirrorFailover(src, "/", context, timeoutMs = 4500, allowWebViewOnBackup = true)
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
            activeMirrors[source] = DEFAULT_MIRRORS[source].orEmpty()
            mirrorVia[source] = "seed"
            mirrorVerifiedAt.remove(source)
        } else if (origin.trim().startsWith("https://")) {
            val clean = origin.trim().trimEnd('/')
            activeMirrors[source] = clean
            configuredMirrors.add(source)
            mirrorVia[source] = "manual"
            mirrorVerifiedAt[source] = System.currentTimeMillis()
        }
        persistMirrors(context)
        return getMirrorsStatus(context)
    }

    private fun persistMirrors(context: Context) {
        val obj = JSONObject()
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
                    put("y", row.optInt("y", 2024).takeIf { it > 1950 } ?: 2024)
                    put("c", if ("series" in row.optString("qid", "")) "ts" else "tm")
                    row.optJSONObject("i")?.optString("imageUrl", "")?.let { if (it.isNotEmpty()) put("p", it) }
                }
                out.add(toCatalogItem(rec))
            }
        }
        return out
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
        val episodeEnd: Int
    )

    private fun parseEpisodeTag(text: String): ParsedEpisodeTag? {
        val m1 = SXXEXX_RE.matcher(text)
        if (m1.find()) {
            val s = m1.group(1)?.toIntOrNull() ?: 1
            val e1 = m1.group(2)?.toIntOrNull() ?: return null
            val e2 = m1.group(3)?.toIntOrNull() ?: e1
            return ParsedEpisodeTag(s, e1, maxOf(e1, e2))
        }
        val m2 = EP_ONLY_RE.matcher(text)
        if (m2.find()) {
            val s = SEASON_ONLY_RE.matcher(text).let { sm ->
                if (sm.find()) (sm.group(1) ?: sm.group(2))?.toIntOrNull() ?: 1 else 1
            }
            val e1 = m2.group(1)?.toIntOrNull() ?: return null
            val e2 = m2.group(2)?.toIntOrNull() ?: e1
            return ParsedEpisodeTag(s, e1, maxOf(e1, e2))
        }
        return null
    }

    private fun episodeMatchScore(text: String, targetSeason: Int, targetEpisode: Int): Int {
        val lower = text.lowercase(Locale.US)
        val parsed = parseEpisodeTag(text)
        if (parsed != null) {
            if (parsed.season != targetSeason && SXXEXX_RE.matcher(text).find()) return -3
            if (parsed.episodeStart == parsed.episodeEnd) {
                return if (parsed.episodeStart == targetEpisode) {
                    if (SXXEXX_RE.matcher(text).find()) 5 else 4
                } else -2
            }
            if (targetEpisode in parsed.episodeStart..parsed.episodeEnd) return 2
            return -2
        }
        val seasonM = SEASON_ONLY_RE.matcher(text)
        if (seasonM.find()) {
            val foundSeason = (seasonM.group(1) ?: seasonM.group(2))?.toIntOrNull()
            if (foundSeason != null && foundSeason != targetSeason) return -2
            if ("complete" in lower || "all ep" in lower || "pack" in lower || "full season" in lower) return 2
        }
        return 0
    }

    private fun rewriteUrlToActiveMirror(source: String, rawUrl: String): String {
        val active = activeMirrors[source] ?: return rawUrl
        return runCatching {
            val u = URI.create(ConnectivityRepository.sanitizeUrl(rawUrl))
            val host = u.host?.lowercase(Locale.US).orEmpty()
            val matches = when (source) {
                "tamilmv" -> "tamilmv" in host
                "tamilblasters" -> "tamilblasters" in host
                "netmirror" -> "netmirror" in host || "netfree" in host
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

    private fun sanitizeImgUrl(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (!t.startsWith("http") || BROKEN_IMG_RE.matcher(t).find()) return ""
        return t.replaceFirst(Regex("(?i)^https?://live\\.metahub\\.space/"), "https://images.metahub.space/")
    }

    private fun normalizeTitle(s: String): String =
        s.lowercase(Locale.US).replace("&", " and ").replace(Regex("[^a-z0-9]"), "")

    private fun parseYear(s: String): Int =
        YEAR_RE.matcher(s).let { if (it.find()) it.group(1)?.toIntOrNull() ?: 2025 else 2025 }

    private fun extractQuality(s: String): String {
        val m = QUALITY_RE.matcher(s)
        return if (m.find()) {
            val q = m.group(1).orEmpty().uppercase(Locale.US)
            if (q == "2160P" || q == "UHD") "4K" else q
        } else "HD"
    }

    private fun qualityRank(q: String): Int = when (q.uppercase(Locale.US)) {
        "4K" -> 400
        "1080P" -> 300
        "720P" -> 200
        else -> 100
    }

    private fun isTamilStream(raw: String): Boolean {
        val s = raw.lowercase(Locale.US)
        return "tamil" in s || "tam " in s || "[tam]" in s || "dual" in s || "multi" in s ||
            "1tamil" in s || "moviesda" in s || "isaidub" in s || "kuttymovies" in s
    }

    private fun encodeUrl(v: String): String = runCatching { URLEncoder.encode(v, "UTF-8") }.getOrDefault(v)
}
