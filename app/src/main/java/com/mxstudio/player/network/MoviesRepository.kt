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

    private val TAMILMV_TLDS = listOf("de", "pizza", "fi", "io", "yt", "fans", "nl", "vet", "cz", "wtf", "org", "ink", "cfd", "lol", "bz", "gs", "tax")
    private val TAMILBLASTERS_TLDS = listOf("store", "shop", "love", "art", "dad", "click", "bond", "cam", "lol", "top", "fans", "ink", "pics", "cfd")
    private val NETMIRROR_CANDIDATES = listOf(
        "https://netmirror.film", "https://netmirror.movie", "https://netmirror.app",
        "https://netmirror.gg", "https://netmirror.live", "https://netmirror.tv",
        "https://netmirror.cc", "https://netmirror.me", "https://netmirror.one",
        "https://netmirror.org", "https://netfree.cc"
    )
    private val MOVIESDA_CANDIDATES = listOf(
        "https://moviesda38.com", "https://moviesda39.com", "https://moviesda40.com",
        "https://moviesda37.com", "https://moviesda10.com", "https://moviesda.mobi",
        "https://moviesdaweb.com"
    )
    private val ISAIDUB_CANDIDATES = listOf(
        "https://isaidubmovies.com", "https://isaidub.net", "https://isaidub.com",
        "https://isaidub8.com", "https://isaidub9.com"
    )
    private val KUTTYMOVIES_CANDIDATES = listOf(
        "https://www.kuttymovies.love", "https://www.kuttymovies.com", "https://kuttymovies.cam",
        "https://www.kuttymovies.net", "https://kuttymovies.mobi"
    )

    private val DEFAULT_MIRRORS = linkedMapOf(
        "tamilmv" to "https://www.1tamilmv.de",
        "tamilblasters" to "https://www.1tamilblasters.store",
        "netmirror" to "https://netmirror.film",
        "moviesda" to "https://moviesda38.com",
        "isaidub" to "https://isaidubmovies.com",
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
        "pixeldrain.com", "pixeldrain.dev", "gofile.io", "buzzheavier.com",
        "archive.org", "mediafire.com", "dropbox.com", "workers.dev", "r2.dev", "googleusercontent.com"
    )

    private val KNOWN_WRAPPER_HOSTS = listOf(
        "gdflix", "gdtot", "driveleech", "driveseed", "hubcloud", "filepress", "appdrive",
        "kolop", "sharer.pw", "filebee", "vcloud", "gdlink", "ouo.io", "gplinks",
        "streamtape", "dood", "filemoon", "mixdrop", "voe.sx", "send.cm", "cyberloom",
        "stackmint", "downloadshr", "kuttyload", "downloadkutty", "moviespage", "fastbytes"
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
        val qLow = query.trim().lowercase(Locale.US)
        if (qLow.isEmpty()) return@withContext emptyList()
        val matches = synchronized(dbLock) {
            recordsById.values.filter {
                it.optString("n", "").lowercase(Locale.US).contains(qLow) || it.optString("i", "").equals(qLow, true)
            }
        }.sortedWith(
            compareByDescending<JSONObject> {
                val n = it.optString("n", "").lowercase(Locale.US)
                n == qLow || n.startsWith(qLow)
            }.thenByDescending { it.optInt("y", 2000) }
        )

        val out = matches.take(80).map { toCatalogItem(it) }.toMutableList()
        val seenIds = out.map { it.id }.toHashSet()
        if (out.size < 8 && qLow.length >= 2) {
            queryImdbSuggestions(query.trim()).forEach { extra ->
                if (seenIds.add(extra.id)) out.add(extra)
            }
        }
        out
    }

    suspend fun getTrailers(title: String, year: String?, isSeries: Boolean): List<MovieTrailerItem> = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?i)\\b(1080p|720p|480p|2160p|4k|uhd|web-?dl|webrip|hdrip|bluray|hevc|x264|x265|tamil\\s*dubbed|dual\\s*audio)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { title.trim() }
        if (clean.isEmpty()) return@withContext emptyList()
        val out = mutableListOf<MovieTrailerItem>()
        val seen = LinkedHashSet<String>()
        val queries = listOf(
            "$clean ${year.orEmpty()} ${if (isSeries) "official trailer" else "official trailer"}".trim(),
            "$clean tamil trailer"
        )
        for (q in queries) {
            if (out.size >= 4) break
            runCatching {
                val req = JSONObject().apply {
                    put("query", q)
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
                    7000
                )
                val rm = YT_RENDERER_RE.matcher(resp)
                while (rm.find() && seen.size < 4) {
                    val ytId = rm.group(1) ?: continue
                    val vTitle = rm.group(2)?.replace("\\\"", "\"")?.trim().orEmpty()
                    if (!seen.add(ytId)) continue
                    out.add(
                        MovieTrailerItem(
                            id = "yt_$ytId",
                            ytId = ytId,
                            title = vTitle.ifBlank { "$clean — Official Trailer" },
                            thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                            embedUrl = "https://www.youtube.com/embed/$ytId",
                            watchUrl = "https://www.youtube.com/watch?v=$ytId"
                        )
                    )
                }
                if (out.isEmpty()) {
                    val m = YT_VIDEO_ID_RE.matcher(resp)
                    while (m.find() && seen.size < 4) {
                        val ytId = m.group(1) ?: continue
                        if (!seen.add(ytId)) continue
                        out.add(
                            MovieTrailerItem(
                                id = "yt_$ytId",
                                ytId = ytId,
                                title = "$clean — Official Trailer",
                                thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                                embedUrl = "https://www.youtube.com/embed/$ytId",
                                watchUrl = "https://www.youtube.com/watch?v=$ytId"
                            )
                        )
                    }
                }
            }
        }
        // Piped search fallback if YouTube search was unreachable
        if (out.isEmpty()) {
            runCatching {
                val qEnc = encodeUrl(queries.first())
                val raw = ConnectivityRepository.getText("https://pipedapi.kavin.rocks/search?q=$qEnc&filter=videos", timeoutMs = 6000)
                val items = JSONObject(raw).optJSONArray("items")
                if (items != null) {
                    for (i in 0 until minOf(4, items.length())) {
                        val row = items.optJSONObject(i) ?: continue
                        val ytId = row.optString("url", "").substringAfter("v=").take(11)
                        if (ytId.length != 11 || !seen.add(ytId)) continue
                        out.add(
                            MovieTrailerItem(
                                id = "yt_$ytId",
                                ytId = ytId,
                                title = row.optString("title", "$clean — Trailer"),
                                thumbnailUrl = row.optString("thumbnail", "https://i.ytimg.com/vi/$ytId/hqdefault.jpg"),
                                embedUrl = "https://www.youtube.com/embed/$ytId",
                                watchUrl = "https://www.youtube.com/watch?v=$ytId"
                            )
                        )
                    }
                }
            }
        }
        out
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
            if (topicUrl.contains("tamilmv", true) || topicUrl.contains("tamilblasters", true)) {
                tasks += async { scrapeForumTopicLinks(topicUrl, 0, 0, context) }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += async { scrapeForumTopicLinks(tbTopicUrl, 0, 0, context) }
            }
            if (topicUrl.isBlank()) {
                tasks += async { search1TamilMv(movie.name, movie.releaseYear, 0, 0, context) }
            }
            if (tbTopicUrl.isBlank()) {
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
            if (topicUrl.contains("tamilmv", true) || topicUrl.contains("tamilblasters", true)) {
                tasks += async { scrapeForumTopicLinks(topicUrl, season, episode, context) }
            }
            if (tbTopicUrl.isNotBlank() && tbTopicUrl != topicUrl) {
                tasks += async { scrapeForumTopicLinks(tbTopicUrl, season, episode, context) }
            }
            if (topicUrl.isBlank()) {
                tasks += async { search1TamilMv(movie.name, movie.releaseYear, season, episode, context) }
            }
            if (tbTopicUrl.isBlank()) {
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
                seen.add("${st.directUrl}|${st.pendingResolveUrl}|${st.infoHash}|${st.title}")
            }
            .sortedWith(
                compareByDescending<MovieStreamOption> {
                    if (season > 0 && episode > 0) episodeMatchScore("${it.title} ${it.filename.orEmpty()}", season, episode) else 0
                }
                    .thenByDescending { !it.directUrl.isNullOrBlank() || !it.pendingResolveUrl.isNullOrBlank() }
                    .thenByDescending { it.isTamilOrDual }
                    .thenByDescending { it.qualityRank }
            )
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
        allowWebViewOnBackup: Boolean = false
    ): Pair<String, String>? {
        val candidates = candidateOriginsFor(source)
        val suffix = if (pathSuffix.startsWith("/")) pathSuffix else "/$pathSuffix"
        for ((idx, origin) in candidates.withIndex()) {
            val targetUrl = "$origin$suffix"
            val html = fetchHtmlSmart(
                url = targetUrl,
                referer = "$origin/",
                timeoutMs = timeoutMs,
                allowWebView = (idx == 0) || allowWebViewOnBackup
            )
            if (isDomainWorkingHtml(html)) {
                if (activeMirrors[source] != origin) {
                    activeMirrors[source] = origin
                    mirrorVerifiedAt[source] = System.currentTimeMillis()
                    mirrorVia[source] = "auto-failover"
                    context?.let { persistMirrors(it) }
                }
                return origin to html!!
            }
        }
        return null
    }

    private fun cleanSearchTitle(title: String): String =
        title.replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}"), " ")
            .replace(Regex("(?i)\\b(tamil|dubbed|hd|1080p|720p|480p|web-?dl|bluray|full\\s*movie)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title.trim() }

    private fun scoreSearchTitleMatch(candidateText: String, targetTitle: String, year: String?): Int {
        val normCand = normalizeTitle(candidateText)
        val normTarget = normalizeTitle(targetTitle)
        if (normTarget.length < 2 || normCand.length < 2) return -1
        var score = 0
        if (normCand.contains(normTarget)) score += 10
        else {
            val words = targetTitle.lowercase(Locale.US)
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
            if (words.isEmpty()) return -1
            val hits = words.count { it in candidateText.lowercase(Locale.US) }
            if (hits == words.size) score += 7
            else if (words.size >= 2 && hits >= words.size - 1) score += 4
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
        var html = fetchHtmlSmart(effectiveUrl, extractOrigin(effectiveUrl)?.let { "$it/" }, 6500).orEmpty()

        // Failover to backup TLDs if the cached mirror topic failed
        if (!isDomainWorkingHtml(html)) {
            val uri = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(rawTopicUrl)) }.getOrNull()
            val suffix = if (uri != null) "${uri.rawPath ?: "/"}${uri.rawQuery?.let { "?$it" }.orEmpty()}" else null
            if (!suffix.isNullOrBlank()) {
                val backup = fetchWithMirrorFailover(srcKey, suffix, context, timeoutMs = 5500, allowWebViewOnBackup = false)
                if (backup != null) {
                    usedUrl = "${backup.first}$suffix"
                    html = backup.second
                }
            }
        }
        if (html.length < 300) return out

        runCatching {
            val doc = Jsoup.parse(html, usedUrl)
            val scope = doc.select("article .cPost_contentWrap, div[data-role=commentContent], .entry-content, article").ifEmpty { doc.select("body") }
            val provider = if ("tamilblasters" in usedUrl) "1TamilBlasters" else "1TamilMV"
            val seen = LinkedHashSet<String>()
            for (a in scope.select("a[href]")) {
                val abs = a.absUrl("href").trim()
                if (abs.isEmpty() || !ConnectivityRepository.isPublicHttpUrl(abs)) continue
                val lower = abs.lowercase(Locale.US)
                val host = runCatching { URI.create(ConnectivityRepository.sanitizeUrl(abs)).host?.lowercase(Locale.US) }.getOrNull() ?: continue
                if (IGNORED_TOPIC_HOSTS.any { it in host }) continue
                if (Regex(".*\\.(jpg|jpeg|png|gif|webp|svg|ico|css|js)(?:[?#]|$).*").matches(lower)) continue
                if (!seen.add(abs)) continue

                val anchorText = a.text().replace(Regex("\\s+"), " ").trim()
                val parentLine = a.parent()?.text()?.replace(Regex("\\s+"), " ")?.trim()?.take(180).orEmpty()
                val contextText = if (anchorText.length >= 6) anchorText else "$parentLine $anchorText".trim()

                val isGDrive = "drive.google.com" in host || "drive.usercontent.google.com" in host
                val isDirectHost = isGDrive || KNOWN_DIRECT_HOSTS.any { it in host }
                val isWrapper = KNOWN_WRAPPER_HOSTS.any { it in host }
                val signal = "$contextText $lower".lowercase(Locale.US)
                val mentionsDirect = "drive" in signal || "direct" in signal || "download" in signal ||
                    "watch" in signal || "ep" in signal || "s0" in signal || "1080p" in signal || "720p" in signal ||
                    "pixeldrain" in signal || "gofile" in signal || "hubcloud" in signal || "gdflix" in signal
                if (!isDirectHost && !isWrapper && !mentionsDirect) continue

                if (season > 0 && episode > 0 && episodeMatchScore(contextText, season, episode) < 0) continue

                val q = extractQuality("$contextText $lower")
                val sz = SIZE_RE.matcher(contextText).let { if (it.find()) it.group(1)?.uppercase(Locale.US) else null }
                val epLabel = parseEpisodeTag(contextText)?.let {
                    if (it.episodeEnd > it.episodeStart) "S${it.season.toString().padStart(2, '0')} Pack"
                    else "S${it.season.toString().padStart(2, '0')}E${it.episodeStart.toString().padStart(2, '0')}"
                }
                val directVideo = if (VIDEO_EXTRACT_RE.matcher(abs).find()) abs else null
                out.add(
                    MovieStreamOption(
                        id = "${provider.lowercase(Locale.US)}_${Math.abs(abs.hashCode())}",
                        title = contextText.ifBlank { "$provider · $q Direct" },
                        displayTitle = listOfNotNull(epLabel, q, "Tamil Direct").joinToString(" · "),
                        sourceAddon = "$provider Direct",
                        providerName = if (isGDrive) "$provider · Google Drive" else "$provider · Direct",
                        qualityLabel = q,
                        qualityRank = qualityRank(q),
                        sizeLabel = sz,
                        directUrl = directVideo,
                        pendingResolveUrl = if (directVideo == null) abs else null,
                        needsResolve = directVideo == null,
                        isGoogleDrive = isGDrive,
                        isMultiHopAdLink = isWrapper,
                        referer = usedUrl
                    )
                )
            }
        }
        return out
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
        val searchRes = fetchWithMirrorFailover(
            "tamilmv",
            "/index.php?/search/&q=$enc&quick=1&type=forums_topic",
            context,
            timeoutMs = 6000
        ) ?: fetchWithMirrorFailover("tamilmv", "/?s=$enc", context, timeoutMs = 6000) ?: return emptyList()

        val (origin, html) = searchRes
        val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: return emptyList()
        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()

        for (a in doc.select("a[href]")) {
            val href = a.absUrl("href").trim()
            val text = a.text().replace(Regex("\\s+"), " ").trim()
            if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
            val lowHref = href.lowercase(Locale.US)
            if ("forums/topic/" !in lowHref && "index.php?/topic/" !in lowHref) continue
            if (!seenUrls.add(href)) continue
            val sc = scoreSearchTitleMatch(text, clean, year)
            if (sc >= 4) {
                topicCandidates.add(sc to href)
            }
        }

        val topTopics = topicCandidates.sortedByDescending { it.first }.take(2).map { it.second }
        if (topTopics.isEmpty()) return emptyList()
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= 12) break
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
        val searchRes = fetchWithMirrorFailover("tamilblasters", "/?s=$enc", context, timeoutMs = 6000)
            ?: return emptyList()

        val (origin, html) = searchRes
        val doc = runCatching { Jsoup.parse(html, origin) }.getOrNull() ?: return emptyList()
        val topicCandidates = mutableListOf<Pair<Int, String>>()
        val seenUrls = HashSet<String>()

        val anchors = doc.select("h2 a[href], h3 a[href], .entry-title a[href], article a[href], a[href]")
        for (a in anchors) {
            val href = a.absUrl("href").trim()
            val text = a.text().replace(Regex("\\s+"), " ").trim()
            if (text.length < 3 || !ConnectivityRepository.isPublicHttpUrl(href)) continue
            val lowHref = href.lowercase(Locale.US)
            if ("/category/" in lowHref || "/tag/" in lowHref || "/page/" in lowHref || "?s=" in lowHref) continue
            if (!seenUrls.add(href)) continue
            val sc = scoreSearchTitleMatch(text, clean, year)
            if (sc >= 4) {
                topicCandidates.add(sc to href)
            }
        }

        val topTopics = topicCandidates.sortedByDescending { it.first }.take(2).map { it.second }
        if (topTopics.isEmpty()) return emptyList()
        val out = mutableListOf<MovieStreamOption>()
        for (tUrl in topTopics) {
            out.addAll(scrapeForumTopicLinks(tUrl, season, episode, context))
            if (out.size >= 12) break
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
        val searchRes = fetchWithMirrorFailover("netmirror", "/?s=$enc", context, timeoutMs = 5500)
            ?: fetchWithMirrorFailover("netmirror", "/search.php?q=$enc", context, timeoutMs = 5500)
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
            val pageHtml = fetchHtmlSmart(pageUrl, origin, 5500) ?: continue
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
            if (cleanYr.isNotEmpty()) "/$hSlug-$cleanYr-tamil-movie/" else null,
            "/$hSlug/",
            "/?s=${encodeUrl(clean)}"
        )

        val seenUrls = HashSet<String>()
        for (path in paths) {
            val res = fetchWithMirrorFailover("kuttymovies", path, context, timeoutMs = 5000) ?: continue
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
                } else if (("/movies/" in lowHref || scoreSearchTitleMatch(label, clean, year) >= 7) &&
                    subPagesToVisit.size < 2 && href !in subPagesToVisit
                ) {
                    subPagesToVisit.add(href)
                }
            }

            if (out.isEmpty() && subPagesToVisit.isNotEmpty()) {
                for (subUrl in subPagesToVisit) {
                    val subHtml = fetchHtmlSmart(subUrl, "$origin$path", 5000) ?: continue
                    val subDoc = runCatching { Jsoup.parse(subHtml, subUrl) }.getOrNull() ?: continue
                    for (subA in subDoc.select("a[href]")) {
                        val subHref = subA.absUrl("href").trim()
                        val subLabel = subA.text().replace(Regex("\\s+"), " ").trim()
                        if (!ConnectivityRepository.isPublicHttpUrl(subHref) || !seenUrls.add(subHref)) continue
                        val lowSub = subHref.lowercase(Locale.US)
                        if ("/movies/download/" in lowSub || VIDEO_EXTRACT_RE.matcher(subHref).find() ||
                            "download" in subLabel.lowercase(Locale.US) || "720p" in subLabel.lowercase(Locale.US) ||
                            "1080p" in subLabel.lowercase(Locale.US)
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
        val searchQuery = if (season > 0) "$clean season $season" else clean
        val encQ = encodeUrl(searchQuery)

        for (sourceKey in listOf("moviesda", "isaidub")) {
            val provider = if (sourceKey == "isaidub") "isaiDub" else "Moviesda"
            val searchRes = fetchWithMirrorFailover(sourceKey, "/search/?q=$encQ", context, timeoutMs = 5500)
                ?: fetchWithMirrorFailover(sourceKey, "/?s=$encQ", context, timeoutMs = 5500)
                ?: continue
            val (base, html) = searchRes
            val doc = runCatching { Jsoup.parse(html, base) }.getOrNull() ?: continue

            val candidatePages = mutableListOf<Pair<String, String>>()
            val seenHrefs = HashSet<String>()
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

            // Traverse 1–2 hops into matched movie/series page to reach actual quality/download links
            for ((pageTitle, pageHref) in candidatePages) {
                val subHtml = fetchHtmlSmart(pageHref, "$base/", 5000) ?: continue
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
                    } else if (subA.parent()?.hasClass("f") == true && deepFolders.size < 2 && subHref != pageHref) {
                        deepFolders.add(subTxt to subHref)
                    }
                }

                if (out.isEmpty() && deepFolders.isNotEmpty()) {
                    for ((folderTitle, folderUrl) in deepFolders) {
                        val fHtml = fetchHtmlSmart(folderUrl, pageHref, 4500) ?: continue
                        val fDoc = runCatching { Jsoup.parse(fHtml, folderUrl) }.getOrNull() ?: continue
                        for (fa in fDoc.select("div.f a[href], a.dwnLink[href], a[href]")) {
                            val fTxt = fa.text().replace(Regex("\\s+"), " ").trim()
                            val fHref = fa.absUrl("href").trim()
                            if (fTxt.length < 2 || !ConnectivityRepository.isPublicHttpUrl(fHref) || !seenHrefs.add("res:$fHref")) continue
                            if (season > 0 && episode > 0 && episodeMatchScore(fTxt, season, episode) < 0) continue
                            val lowF = "$fTxt $fHref".lowercase(Locale.US)
                            if (VIDEO_EXTRACT_RE.matcher(fHref).find() || "download" in lowF || "720p" in lowF || "1080p" in lowF || "mp4" in lowF) {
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
        for (src in targets) {
            val cands = candidateOriginsFor(src)
            for ((idx, cand) in cands.withIndex()) {
                val html = fetchHtmlSmart(
                    url = "$cand/",
                    referer = "$cand/",
                    timeoutMs = 3800,
                    allowWebView = idx == 0
                )
                if (isDomainWorkingHtml(html)) {
                    activeMirrors[src] = cand
                    mirrorVerifiedAt[src] = System.currentTimeMillis()
                    mirrorVia[src] = "probe"
                    break
                }
            }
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
