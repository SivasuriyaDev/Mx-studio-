package com.mxstudio.player.network

import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.SubtitleCue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.Pattern

data class ResolvedStreamResult(
    val ok: Boolean,
    val finalUrl: String? = null,
    val filename: String? = null,
    val sizeLabel: String? = null,
    val cookie: String? = null,
    val referer: String? = null,
    val origin: String? = null,
    val userAgent: String? = null,
    val usedGDrive: Boolean = false,
    val blockedByCaptcha: Boolean = false,
    val hops: List<String> = emptyList(),
    val fallbackOpenUrl: String? = null,
    val error: String? = null
)

data class YouTubeStreamResult(
    val url: String,
    val title: String,
    val audioUrl: String? = null,
    val userAgent: String? = null,
    val referer: String? = null,
    val subtitles: List<SubtitleCue> = emptyList()
)

data class LinkPrecheckResult(
    val isDead: Boolean = false,
    val isVerifiedAlive: Boolean = false,
    val directMediaUrl: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val filename: String? = null,
    val sizeLabel: String? = null,
    val reason: String? = null
)

object StreamExtractor {

    private const val YT_CACHE_TTL_MS = 15L * 60L * 1000L
    private val ytStreamCache = ConcurrentHashMap<String, Pair<YouTubeStreamResult, Long>>()

    private val VIDEO_URL_RE = Pattern.compile(
        "(https?://[^\"'\\s<>\\\\]+\\.(?:m3u8|mp4|mkv|webm|mov|m4v|avi|ts|m2ts|mpd)(?:\\?[^\"'\\s<>\\\\]*)?)",
        Pattern.CASE_INSENSITIVE
    )
    private val HLS_PATH_URL_RE = Pattern.compile(
        "(https?://[^\"'\\s<>\\\\]+/hls/[^\"'\\s<>\\\\]+)",
        Pattern.CASE_INSENSITIVE
    )
    private val REL_MEDIA_QUOTED_RE = Pattern.compile(
        "[\"']((?:https?://|//|/hls/)[^\"'\\s<>\\\\]+(?:\\.(?:m3u8|mp4|mkv|mpd|webm|ts)|/hls/[^\"'\\s<>\\\\]*|master\\.txt)(?:\\?[^\"'\\s<>\\\\]*)?)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val VIDEO_EXT_RE = Pattern.compile(
        "\\.(?:mp4|mkv|webm|mov|m4v|avi|ts|m2ts|mp3|flac|m4a|m3u8|mpd)(?:[?#]|$)",
        Pattern.CASE_INSENSITIVE
    )
    private val PIXELDRAIN_RE = Pattern.compile("pixeldrain\\.(?:com|dev|net)/(?:u|api/file)/([A-Za-z0-9_-]{4,24})", Pattern.CASE_INSENSITIVE)
    private val PIXELDRAIN_LIST_RE = Pattern.compile("pixeldrain\\.(?:com|dev|net)/l/([A-Za-z0-9_-]{4,24})", Pattern.CASE_INSENSITIVE)
    private val GOFILE_RE = Pattern.compile("gofile\\.io/(?:d|download)/([A-Za-z0-9]{4,24})", Pattern.CASE_INSENSITIVE)
    private val GDRIVE_RE = Pattern.compile("(?:drive|docs)\\.google\\.com/(?:file/d/|uc\\?[^#]*id=|open\\?[^#]*id=)([A-Za-z0-9_-]{15,80})", Pattern.CASE_INSENSITIVE)
    private val YT_ID_RE = Pattern.compile("(?:youtube\\.com/watch\\?v=|youtu\\.be/|youtube\\.com/shorts/|youtube\\.com/embed/)([A-Za-z0-9_-]{11})", Pattern.CASE_INSENSITIVE)
    private val SIZE_RE = Pattern.compile("([\\d.]+\\s*(?:GB|MB|GiB|MiB))", Pattern.CASE_INSENSITIVE)

    private val KNOWN_DIRECT_HOSTS = listOf(
        "drive.google.com", "drive.usercontent.google.com", "docs.google.com",
        "pixeldrain.com", "pixeldrain.dev", "pixeldrain.net", "gofile.io",
        "buzzheavier.com", "bzzhr.co", "fuckingfast.co",
        "archive.org", "mediafire.com", "dropbox.com", "dl.dropboxusercontent.com",
        "workers.dev", "r2.dev", "r2.cloudflarestorage.com", "googleusercontent.com", "b-cdn.net", "bunnycdn",
        "ranoz.gg", "akirabox.com", "vikingfile.com", "vik1ngfile.com",
        "qiwi.gg", "send.now", "datanodes.to", "1cloudfile.com"
    )
    private val KNOWN_WRAPPER_HOSTS = listOf(
        "gdflix", "gdtot", "driveleech", "driveseed", "hubcloud", "filepress",
        "appdrive", "kolop", "sharer.pw", "filebee", "vcloud", "gdlink",
        "cyberloom", "stackmint", "inkvoyage", "messycloud", "juicybits",
        "vik1ngfile", "vikingfile", "uploady", "uploadev", "hexupload",
        "streamwish", "wishonly", "hlswish", "embedwish", "swishsrv",
        "flaswish", "obeywish", "awish", "dwish",
        "filelions", "fviplions", "alions", "dlions", "mlions", "peytonepre", "ryderjet",
        "vidhide", "vidhidepro", "vidhidevip", "dhtpre", "movearnpre",
        "lulustream", "luluvdo", "streamhg", "hglink", "haxloppd", "cavernopen", "cybervynx",
        "uqload", "vidoza", "streamsb", "filesdl", "usersdrive", "megaup",
        "ouo.io", "ouo.press", "gplinks", "shrinkme", "droplink", "tnlink", "rocklinks", "cuty.io",
        "streamtape", "tapewithadblock", "shavetape",
        "dood", "ds2play", "d000d", "do0od", "vidmoly", "filemoon", "moonmov", "kerapoxy",
        "mixdrop", "voe.sx", "send.cm", "upstream.to", "upns.pro", "upns.live",
        "rpmvid", "p2pplay", "seekstreaming", "mp4upload",
        "krakenfiles", "downloadshr", "dlshr.php", "downloadkutty", "kuttyload",
        "moviespage", "dubpage", "dubmv", "dubshare", "downloadpage", "download.isaidub",
        "kollyview", "kollydown", "fastbytes", "onestream",
        "streamcash", "luplaylu", "swissupload", "apexfinancemortgageinsurancewealthcapital",
        "filecrypt", "modijiurl"
    )

    private class SimpleCookieJar {
        private val byHost = LinkedHashMap<String, MutableMap<String, String>>()

        private fun normalizeHost(urlOrHost: String?): String {
            if (urlOrHost.isNullOrBlank()) return ""
            return runCatching {
                URI.create(urlOrHost.trim().replace(" ", "%20")).host
            }.getOrNull()?.lowercase(Locale.US)?.trim('.') ?: urlOrHost.lowercase(Locale.US).trim('.')
        }

        fun ingest(headers: okhttp3.Headers, requestUrl: String) {
            val reqHost = normalizeHost(requestUrl)
            if (reqHost.isEmpty()) return
            for (raw in headers.values("Set-Cookie")) {
                val parts = raw.split(';')
                if (parts.isEmpty()) continue
                val first = parts[0].trim()
                val eq = first.indexOf('=')
                if (eq <= 0) continue
                val name = first.substring(0, eq).trim()
                val valPart = first.substring(eq + 1).trim()
                if (name.isEmpty()) continue

                var domainKey = reqHost
                for (i in 1 until parts.size) {
                    val attr = parts[i].trim()
                    if (attr.lowercase(Locale.US).startsWith("domain=")) {
                        val cand = attr.substring(7).trim().lowercase(Locale.US).trim('.')
                        if (cand.contains(".") && (reqHost == cand || reqHost.endsWith(".$cand"))) {
                            domainKey = cand
                        }
                    }
                }
                if (byHost.size > 60 && domainKey !in byHost) {
                    byHost.clear()
                }
                val hostCookies = byHost.getOrPut(domainKey) { LinkedHashMap() }
                if (hostCookies.size < 40 || name in hostCookies) {
                    hostCookies[name] = valPart
                }
            }
        }

        fun toHeader(targetUrl: String): String {
            val targetHost = normalizeHost(targetUrl)
            if (targetHost.isEmpty()) return ""
            val matched = LinkedHashMap<String, String>()
            for ((domain, map) in byHost) {
                if (targetHost == domain || targetHost.endsWith(".$domain")) {
                    matched.putAll(map)
                }
            }
            return matched.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        fun ingestCookieHeader(cookieHeader: String, requestUrl: String) {
            val reqHost = normalizeHost(requestUrl)
            if (reqHost.isEmpty() || cookieHeader.isBlank()) return
            val map = byHost.getOrPut(reqHost) { LinkedHashMap() }
            for (pair in cookieHeader.split(';')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim()
                    val v = pair.substring(eq + 1).trim()
                    if (k.isNotEmpty()) map[k] = v
                }
            }
        }
    }

    internal data class InterstitialStep(
        val nextUrl: String? = null,
        val postUrl: String? = null,
        val postBody: String? = null,
        val blockedByCaptcha: Boolean = false
    )

    suspend fun resolveDirectLink(rawUrl: String, initialReferer: String? = null): ResolvedStreamResult =
        withContext(Dispatchers.IO) {
            val hops = mutableListOf<String>()
            if (!ConnectivityRepository.isPublicHttpUrl(rawUrl)) {
                return@withContext ResolvedStreamResult(ok = false, error = "Invalid or unsafe URL.")
            }
            val jar = SimpleCookieJar()
            val visited = HashSet<String>()
            var currentUrl = ConnectivityRepository.sanitizeUrl(rawUrl)
            var currentReferer = if (!initialReferer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(initialReferer)) {
                ConnectivityRepository.sanitizeUrl(initialReferer)
            } else ""
            ConnectivityRepository.getMergedCookieHeader(currentUrl, currentReferer)?.let { merged ->
                jar.ingestCookieHeader(merged, currentUrl)
                if (currentReferer.isNotEmpty()) jar.ingestCookieHeader(merged, currentReferer)
            }
            var pendingPostUrl: String? = null
            var pendingPostBody: String? = null
            var finalUrl: String? = null
            var foundFilename = ""
            var foundSizeLabel = ""
            var resolvedUa: String? = null
            var usedGDrive = false
            var blockedByCaptcha = false
            var deadHost = false
            var deadReason: String? = null
            var retriesLeft = 2
            val deadline = System.currentTimeMillis() + 24_000L

            var hop = 0
            while (hop < 14) {
                hop++
                if (System.currentTimeMillis() > deadline) break
                if (!ConnectivityRepository.isPublicHttpUrl(currentUrl)) break

                val hostLabel = getHostLabel(currentUrl)
                if (hops.lastOrNull() != hostLabel) hops.add(hostLabel)

                if (pendingPostUrl == null) {
                    val unwrapped = unwrapRedirectUrlParams(currentUrl)
                    if (unwrapped != null && ConnectivityRepository.isPublicHttpUrl(unwrapped) && !visited.contains("GET:$unwrapped")) {
                        visited.add("GET:$currentUrl")
                        currentReferer = currentUrl
                        currentUrl = unwrapped
                        continue
                    }
                }

                val pdList = PIXELDRAIN_LIST_RE.matcher(currentUrl)
                if (pdList.find()) {
                    val listId = pdList.group(1).orEmpty()
                    val firstFile = resolvePixeldrainListFirstFile(listId)
                    if (firstFile != null) {
                        currentReferer = currentUrl
                        currentUrl = "https://pixeldrain.com/api/file/$firstFile?download"
                        if ("Pixeldrain List" !in hops) hops.add("Pixeldrain List")
                        continue
                    }
                }

                val pd = PIXELDRAIN_RE.matcher(currentUrl)
                if (pd.find() && !currentUrl.contains("/api/file/")) {
                    currentReferer = currentUrl
                    currentUrl = "https://pixeldrain.com/api/file/${pd.group(1)}?download"
                    if ("Pixeldrain Direct" !in hops) hops.add("Pixeldrain Direct")
                    continue
                }

                val gf = GOFILE_RE.matcher(currentUrl)
                if (gf.find()) {
                    val gfRes = extractGoFileDirect(gf.group(1).orEmpty())
                    if (gfRes != null) {
                        return@withContext ResolvedStreamResult(
                            ok = true,
                            finalUrl = gfRes.url,
                            filename = gfRes.filename.ifBlank { inferFilenameFromUrl(gfRes.url) }.takeIf { it.isNotEmpty() },
                            sizeLabel = gfRes.sizeLabel.takeIf { it.isNotEmpty() },
                            cookie = gfRes.cookie,
                            referer = currentUrl,
                            hops = hops + "GoFile API"
                        )
                    }
                }

                val gd = GDRIVE_RE.matcher(currentUrl)
                if (gd.find()) {
                    usedGDrive = true
                    if (!currentUrl.contains("drive.usercontent.google.com") && !currentUrl.contains("confirm=")) {
                        currentReferer = currentUrl
                        currentUrl = "https://drive.usercontent.google.com/download?id=${encodeQuery(gd.group(1).orEmpty())}&export=download&confirm=t"
                    }
                }

                val activeTarget = pendingPostUrl ?: currentUrl
                val visitKey = if (pendingPostUrl != null) "POST:$pendingPostUrl:${pendingPostBody.orEmpty()}" else "GET:$currentUrl"
                if (!visited.add(visitKey)) break

                val headers = LinkedHashMap<String, String>()
                if (currentReferer.isNotEmpty()) {
                    headers["Referer"] = currentReferer
                    if (pendingPostUrl != null) {
                        ConnectivityRepository.deriveOrigin(currentReferer)?.let { headers["Origin"] = it }
                    }
                }
                ConnectivityRepository.getMergedCookieHeader(activeTarget)?.let { jar.ingestCookieHeader(it, activeTarget) }
                val cookieHdr = jar.toHeader(activeTarget)
                if (cookieHdr.isNotEmpty()) headers["Cookie"] = cookieHdr

                val reqMethod = if (pendingPostUrl != null) "POST" else "GET"
                val reqBody = pendingPostBody
                val prevPostUrl = pendingPostUrl
                val prevPostBody = pendingPostBody
                pendingPostUrl = null
                pendingPostBody = null

                val remainingMs = (deadline - System.currentTimeMillis()).coerceIn(2000L, 9000L).toInt()
                try {
                    ConnectivityRepository.executeManualRequest(reqMethod, activeTarget, headers, reqBody, remainingMs).use { resp ->
                        jar.ingest(resp.headers, activeTarget)
                        val code = resp.code
                        if (code in 300..399) {
                            val loc = resp.header("Location")?.trim()
                            if (loc.isNullOrEmpty()) return@withContext ResolvedStreamResult(false, hops = hops, fallbackOpenUrl = currentUrl, error = "Broken redirect")
                            val nextRedirect = resolveRelativeUrl(activeTarget, loc)
                            if (nextRedirect == null || !ConnectivityRepository.isPublicHttpUrl(nextRedirect)) {
                                return@withContext ResolvedStreamResult(false, hops = hops, fallbackOpenUrl = currentUrl, error = "Unsafe redirect")
                            }
                            currentReferer = activeTarget
                            currentUrl = nextRedirect
                            return@use
                        }

                        val ct = resp.header("Content-Type").orEmpty()
                        val disp = resp.header("Content-Disposition").orEmpty()
                        val cl = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                        val peekSample = if (resp.isSuccessful) {
                            runCatching { resp.peekBody(512).string() }.getOrDefault("").trimStart()
                        } else ""
                        val lowPeek = peekSample.lowercase(Locale.US)
                        val looksLikeHtmlOrError = lowPeek.startsWith("<!doctype") ||
                            lowPeek.startsWith("<html") ||
                            lowPeek.startsWith("<head") ||
                            lowPeek.startsWith("<body") ||
                            lowPeek.startsWith("<script") ||
                            lowPeek.startsWith("<?xml") ||
                            lowPeek.startsWith("{\"error") ||
                            lowPeek.startsWith("{\"success\":false") ||
                            lowPeek.startsWith("{\"status\":\"error") ||
                            lowPeek == "file not found" ||
                            lowPeek.startsWith("not found")
                        val isTinyNonPlaylistStub = cl in 0L..1023L && !lowPeek.startsWith("#extm3u")

                        if (resp.isSuccessful && !looksLikeHtmlOrError && !isTinyNonPlaylistStub && isBinaryMediaContentType(ct, disp, activeTarget)) {
                            finalUrl = activeTarget
                            val dispFile = extractFilenameFromDisposition(disp)
                            if (dispFile.isNotEmpty()) foundFilename = dispFile
                            if (foundSizeLabel.isEmpty() && cl > 0L) {
                                foundSizeLabel = if (cl >= 1024L * 1024L * 1024L) {
                                    String.format(Locale.US, "%.2f GB", cl / (1024.0 * 1024.0 * 1024.0))
                                } else {
                                    "${maxOf(1L, cl / (1024L * 1024L))} MB"
                                }
                            }
                            return@use
                        }

                        if (code in 500..503) {
                            val errSample = runCatching { resp.peekBody(4096).string() }.getOrDefault("").lowercase(Locale.US)
                            if ("downloads unavailable" in errSample || "no downloads available" in errSample || "file not found" in errSample) {
                                deadHost = true
                                deadReason = "Host downloads are currently unavailable (HTTP $code)."
                                hop = 99
                                return@use
                            }
                            if (retriesLeft > 0 && (deadline - System.currentTimeMillis()) > 1500L) {
                                retriesLeft--
                                visited.remove(visitKey)
                                pendingPostUrl = prevPostUrl
                                pendingPostBody = prevPostBody
                                hop--
                                return@use
                            }
                        }

                        if (code == 403 || code == 429 || code == 503) {
                            val appCtx = ConnectivityRepository.getAppContextOrNull()
                            if (appCtx != null) {
                                val wvPage = WebViewStreamResolver.fetchRenderedHtml(appCtx, activeTarget, currentReferer.takeIf { it.isNotEmpty() }, 9500L)
                                if (wvPage != null && wvPage.html.length > 350) {
                                    wvPage.cookie?.let { jar.ingestCookieHeader(it, wvPage.finalUrl) }
                                    resolvedUa = wvPage.userAgent
                                    val wvStep = extractNextStep(wvPage.html, wvPage.finalUrl)
                                    if (wvStep.nextUrl != null && wvStep.nextUrl != activeTarget) {
                                        currentReferer = wvPage.finalUrl
                                        currentUrl = wvStep.nextUrl
                                        if ("Browser CF Pass" !in hops) hops.add("Browser CF Pass")
                                        return@use
                                    } else if (wvStep.postUrl != null) {
                                        currentReferer = wvPage.finalUrl
                                        pendingPostUrl = wvStep.postUrl
                                        pendingPostBody = wvStep.postBody.orEmpty()
                                        currentUrl = wvStep.postUrl
                                        if ("Browser CF Pass" !in hops) hops.add("Browser CF Pass")
                                        return@use
                                    }
                                }
                            }
                        }

                        if (code == 404 || code == 410 || code == 451) {
                            deadHost = true
                            deadReason = "File removed or not found (HTTP $code)."
                            hop = 99
                            return@use
                        }

                        if (code >= 400) {
                            hop = 99
                            return@use
                        }

                        val html = resp.body?.string().orEmpty().take(750_000)
                        if (html.trimStart().startsWith("#EXTM3U", ignoreCase = true)) {
                            finalUrl = activeTarget
                            return@use
                        }
                        if (isDeadHostPageHtml(html)) {
                            deadHost = true
                            deadReason = "File was removed, deleted, or expired on this host."
                            hop = 99
                            return@use
                        }

                        // Host-specific fast extractors (Dood / Streamtape / Buzzheavier / Uqload / Mixdrop / Voe / Unpacked JS)
                        extractHostSpecificStreamUrl(html, activeTarget, jar)?.let { hostDirect ->
                            if (ConnectivityRepository.isPublicHttpUrl(hostDirect) && hostDirect != activeTarget && !visited.contains("GET:$hostDirect")) {
                                currentReferer = activeTarget
                                currentUrl = hostDirect
                                if ("Host Extractor" !in hops) hops.add("Host Extractor")
                                return@use
                            }
                        }

                        if (activeTarget.contains("drive.google.com") ||
                            activeTarget.contains("drive.usercontent.google.com") ||
                            activeTarget.contains("docs.google.com")
                        ) {
                            usedGDrive = true
                            val (dl, fn, sz) = parseGoogleDriveConfirmHtml(html, activeTarget)
                            if (fn.isNotEmpty()) foundFilename = fn
                            if (sz.isNotEmpty()) foundSizeLabel = sz
                            if (dl != null && !visited.contains("GET:$dl")) {
                                currentReferer = activeTarget
                                currentUrl = dl
                                if ("Google Drive Direct" !in hops) hops.add("Google Drive Direct")
                                return@use
                            }
                        }

                        val step = extractNextStep(html, activeTarget)
                        when {
                            step.nextUrl != null && step.nextUrl != activeTarget -> {
                                currentReferer = activeTarget
                                currentUrl = step.nextUrl
                            }
                            step.postUrl != null -> {
                                currentReferer = activeTarget
                                pendingPostUrl = step.postUrl
                                pendingPostBody = step.postBody.orEmpty()
                                currentUrl = step.postUrl
                            }
                            step.blockedByCaptcha -> {
                                blockedByCaptcha = true
                                hop = 99
                            }
                            else -> hop = 99
                        }
                    }
                } catch (_: IOException) {
                    if (retriesLeft > 0 && (deadline - System.currentTimeMillis()) > 1800L) {
                        retriesLeft--
                        visited.remove(visitKey)
                        pendingPostUrl = prevPostUrl
                        pendingPostBody = prevPostBody
                        hop--
                    } else {
                        break
                    }
                }
                if (finalUrl != null) break
            }

            var resolvedUrl = finalUrl?.let { ConnectivityRepository.sanitizeUrl(it) }
            resolvedUrl?.let { u ->
                ConnectivityRepository.getMergedCookieHeader(u, currentReferer)?.let { merged ->
                    jar.ingestCookieHeader(merged, u)
                }
            }
            var resolvedCookie: String? = resolvedUrl?.let { jar.toHeader(it).takeIf { c -> c.isNotEmpty() } }
            if ((resolvedUrl.isNullOrBlank() || !ConnectivityRepository.isPublicHttpUrl(resolvedUrl)) && !deadHost && !blockedByCaptcha) {
                val appCtx = ConnectivityRepository.getAppContextOrNull()
                if (appCtx != null && ConnectivityRepository.isPublicHttpUrl(currentUrl)) {
                    val wvMedia = WebViewStreamResolver.interceptPlayableMedia(
                        context = appCtx,
                        url = currentUrl,
                        referer = currentReferer.takeIf { it.isNotEmpty() },
                        timeoutMs = 10_500L
                    )
                    if (wvMedia != null && ConnectivityRepository.isPublicHttpUrl(wvMedia.mediaUrl)) {
                        resolvedUrl = ConnectivityRepository.sanitizeUrl(wvMedia.mediaUrl)
                        wvMedia.cookie?.let {
                            jar.ingestCookieHeader(it, resolvedUrl!!)
                            ConnectivityRepository.seedCookieHeader(resolvedUrl, it)
                        }
                        resolvedCookie = jar.toHeader(resolvedUrl!!).takeIf { c -> c.isNotEmpty() }
                            ?: wvMedia.cookie
                            ?: ConnectivityRepository.getMergedCookieHeader(resolvedUrl, currentReferer)
                        resolvedUa = wvMedia.userAgent
                        currentReferer = wvMedia.referer
                        if ("Chromium Interceptor" !in hops) hops.add("Chromium Interceptor")
                    }
                }
            }

            if (resolvedUrl.isNullOrBlank() || !ConnectivityRepository.isPublicHttpUrl(resolvedUrl)) {
                return@withContext ResolvedStreamResult(
                    ok = false,
                    usedGDrive = usedGDrive,
                    blockedByCaptcha = blockedByCaptcha,
                    hops = hops,
                    fallbackOpenUrl = currentUrl,
                    error = when {
                        blockedByCaptcha -> "Host requires human CAPTCHA verification. Try another stream link or open externally."
                        deadHost && !deadReason.isNullOrBlank() -> deadReason
                        else -> "Could not extract a direct playable video URL from this host."
                    }
                )
            }

            val resolvedLower = resolvedUrl.lowercase(Locale.US)
            val needsCorsOrigin = ".m3u8" in resolvedLower || ".mpd" in resolvedLower ||
                "/hls/" in resolvedLower || "master.txt" in resolvedLower ||
                "netmirror" in resolvedLower || "netfree" in resolvedLower
            val resolvedOrigin = if (needsCorsOrigin) {
                ConnectivityRepository.deriveOrigin(currentReferer)
                    ?: ConnectivityRepository.deriveOrigin(resolvedUrl)
            } else null

            ResolvedStreamResult(
                ok = true,
                finalUrl = resolvedUrl,
                filename = foundFilename.ifBlank { inferFilenameFromUrl(resolvedUrl) }.takeIf { it.isNotEmpty() },
                sizeLabel = foundSizeLabel.takeIf { it.isNotEmpty() },
                cookie = resolvedCookie,
                referer = currentReferer.takeIf { it.isNotEmpty() },
                origin = resolvedOrigin,
                userAgent = resolvedUa,
                usedGDrive = usedGDrive,
                hops = hops
            )
        }

    suspend fun extractWebOrYouTubeStream(rawUrl: String): YouTubeStreamResult? = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (!ConnectivityRepository.isPublicHttpUrl(trimmed)) return@withContext null
        if (isDirectMediaExtension(trimmed)) return@withContext YouTubeStreamResult(trimmed, "Direct Stream")

        val yt = YT_ID_RE.matcher(trimmed)
        if (yt.find()) {
            val ytId = yt.group(1)
            if (!ytId.isNullOrBlank()) {
                extractYouTubeTrailerStreamDetailed(ytId)?.let { return@withContext it }
            }
        }

        runCatching {
            val html = ConnectivityRepository.getText(trimmed, timeoutMs = 12_000)
            val doc = Jsoup.parse(html, trimmed)
            val vm = VIDEO_URL_RE.matcher(html)
            if (vm.find()) {
                val found = vm.group(1)?.replace("\\/", "/")
                if (!found.isNullOrBlank()) {
                    return@withContext YouTubeStreamResult(found, doc.title().ifBlank { "Extracted Stream" }, referer = trimmed)
                }
            }
        }
        null
    }

    suspend fun extractYouTubeTrailerStream(ytId: String): Pair<String, String>? =
        extractYouTubeTrailerStreamDetailed(ytId)?.let { it.url to it.title }

    suspend fun extractYouTubeTrailerStreamDetailed(ytId: String): YouTubeStreamResult? = withContext(Dispatchers.IO) {
        val cleanId = ytId.trim()
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(cleanId)) return@withContext null

        val now = System.currentTimeMillis()
        ytStreamCache[cleanId]?.let { (cached, ts) ->
            if (now - ts < YT_CACHE_TTL_MS) {
                return@withContext cached
            }
        }

        data class ClientSpec(
            val name: String,
            val version: String,
            val ua: String,
            val sdk: Int?,
            val clientHeaderId: String,
            val includeThirdParty: Boolean = false,
            val clientScreen: String? = null
        )

        val specs = listOf(
            ClientSpec(
                name = "ANDROID_VR",
                version = "1.62.27",
                ua = "com.google.android.apps.youtube.vr.oculus/1.62.27 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                sdk = 32,
                clientHeaderId = "28"
            ),
            ClientSpec(
                name = "IOS",
                version = "20.11.6",
                ua = "com.google.ios.youtube/20.11.6 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                sdk = null,
                clientHeaderId = "5"
            ),
            ClientSpec(
                name = "ANDROID_TESTSUITE",
                version = "1.9",
                ua = "com.google.android.youtube/1.9 (Linux; U; Android 14) gzip",
                sdk = 34,
                clientHeaderId = "30"
            ),
            ClientSpec(
                name = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                version = "2.0",
                ua = ConnectivityRepository.DESKTOP_BROWSER_UA,
                sdk = null,
                clientHeaderId = "85",
                includeThirdParty = true,
                clientScreen = "EMBED"
            )
        )

        val invHosts = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://yewtu.be",
            "https://invidious.jing.rocks"
        )
        val pipedHosts = listOf(
            "https://api.piped.private.coffee",
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de"
        )

        // Race all fast extractors concurrently and return the VERY FIRST playable stream (hard cap 5.5s)
        val winner: YouTubeStreamResult? = withTimeoutOrNull(5_500L) {
            supervisorScope {
                val results = Channel<YouTubeStreamResult>(capacity = Channel.UNLIMITED)
                val totalTasks = specs.size + 1 + invHosts.size + pipedHosts.size
                val remaining = AtomicInteger(totalTasks)

                fun submit(block: suspend () -> YouTubeStreamResult?) {
                    launch(Dispatchers.IO) {
                        try {
                            val found = runCatching { block() }.getOrNull()
                            if (found != null) results.trySend(found)
                        } finally {
                            if (remaining.decrementAndGet() == 0) {
                                results.close()
                            }
                        }
                    }
                }

                // 1. Direct Innertube mobile/VR/embed API calls (no blocking visitorData pre-roundtrip!)
                for (spec in specs) {
                    submit {
                        val contextObj = JSONObject().apply {
                            put("client", JSONObject().apply {
                                put("clientName", spec.name)
                                put("clientVersion", spec.version)
                                put("hl", "en")
                                put("gl", "IN")
                                if (spec.sdk != null) put("androidSdkVersion", spec.sdk)
                                if (spec.clientScreen != null) put("clientScreen", spec.clientScreen)
                            })
                            if (spec.includeThirdParty) {
                                put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
                            }
                        }
                        val payload = JSONObject().apply {
                            put("videoId", cleanId)
                            put("contentCheckOk", true)
                            put("racyCheckOk", true)
                            put("context", contextObj)
                        }
                        val reqHeaders = LinkedHashMap<String, String>().apply {
                            put("User-Agent", spec.ua)
                            put("X-YouTube-Client-Name", spec.clientHeaderId)
                            put("X-YouTube-Client-Version", spec.version)
                            put("Origin", "https://www.youtube.com")
                            put("Referer", "https://www.youtube.com/watch?v=$cleanId")
                        }
                        val resp = ConnectivityRepository.postJson(
                            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
                            payload.toString(),
                            reqHeaders,
                            4_000
                        )
                        val isWebClient = spec.name.startsWith("TVHTML5")
                        parseInnertubePlayerJson(JSONObject(resp), spec.ua, sendWebReferer = isWebClient)
                    }
                }

                // 2. Direct mobile watch HTML parse in parallel
                submit { extractFromYouTubePageHtml(cleanId) }

                // 3. Invidious no-login API & proxied streams in parallel
                for (host in invHosts) {
                    submit { extractFromInvidiousHost(host, cleanId) }
                }

                // 4. Piped no-login API in parallel
                for (host in pipedHosts) {
                    submit { extractFromPipedHost(host, cleanId) }
                }

                val first = withTimeoutOrNull(5_200L) {
                    // Wait for first successful stream; returns null immediately if all tasks fail
                    runCatching { results.receive() }.getOrNull()
                }
                coroutineContext.cancelChildren()
                first
            }
        }

        if (winner != null) {
            ytStreamCache[cleanId] = winner to System.currentTimeMillis()
        }
        winner
    }

    private fun extractFromInvidiousHost(host: String, cleanId: String): YouTubeStreamResult? {
        val raw = ConnectivityRepository.getText("$host/api/v1/videos/$cleanId?local=true", timeoutMs = 3_800)
        val obj = JSONObject(raw)
        val title = obj.optString("title", "Trailer").ifBlank { "Trailer" }
        val subs = runCatching { extractInvidiousCaptions(host, obj.optJSONArray("captions")) }.getOrDefault(emptyList())

        val hls = obj.optString("hlsUrl", "")
        if (hls.startsWith("http") || hls.startsWith("/")) {
            val fullHls = if (hls.startsWith("http")) hls else "$host$hls"
            if (isRemotePlayable(fullHls, host)) {
                return YouTubeStreamResult(fullHls, title, referer = host, subtitles = subs)
            }
        }

        val formats = obj.optJSONArray("formatStreams")
        if (formats != null) {
            var bestUrl: String? = null
            for (i in 0 until formats.length()) {
                val s = formats.optJSONObject(i) ?: continue
                val uRaw = s.optString("url", "")
                val u = when {
                    uRaw.startsWith("http") -> uRaw
                    uRaw.startsWith("/") -> "$host$uRaw"
                    else -> ""
                }
                if (u.isNotBlank()) {
                    bestUrl = u
                    if ("720" in s.optString("qualityLabel", "")) break
                }
            }
            if (!bestUrl.isNullOrBlank() && isRemotePlayable(bestUrl, host)) {
                return YouTubeStreamResult(bestUrl, title, referer = host, subtitles = subs)
            }
        }

        val proxyDirect = "$host/latest_version?id=$cleanId&itag=18&local=true"
        if (isRemotePlayable(proxyDirect, host)) {
            return YouTubeStreamResult(proxyDirect, title, referer = host, subtitles = subs)
        }
        return null
    }

    private fun extractFromPipedHost(host: String, cleanId: String): YouTubeStreamResult? {
        val raw = ConnectivityRepository.getText("$host/streams/$cleanId", timeoutMs = 3_800)
        val obj = JSONObject(raw)
        val title = obj.optString("title", "Trailer").ifBlank { "Trailer" }
        val subs = runCatching { extractPipedCaptions(obj.optJSONArray("subtitles")) }.getOrDefault(emptyList())
        val hls = obj.optString("hls", "")
        if (hls.startsWith("http")) {
            return YouTubeStreamResult(hls, title, subtitles = subs)
        }
        val streams = obj.optJSONArray("videoStreams")
        val audioStreams = obj.optJSONArray("audioStreams")
        if (streams != null) {
            var bestMuxedUrl: String? = null
            var bestMuxedH = 0
            var bestDashVideo: String? = null
            var bestDashH = 0
            for (i in 0 until streams.length()) {
                val s = streams.optJSONObject(i) ?: continue
                val u = s.optString("url", "")
                if (!u.startsWith("http")) continue
                val h = s.optInt("height", 360)
                if (!s.optBoolean("videoOnly", true)) {
                    if (h >= bestMuxedH) {
                        bestMuxedH = h
                        bestMuxedUrl = u
                    }
                } else if (s.optString("mimeType", "").contains("mp4", true) && h in 360..1080) {
                    val preferredScore = if (h in 480..720) 2000 + h else h
                    if (preferredScore > bestDashH) {
                        bestDashH = preferredScore
                        bestDashVideo = u
                    }
                }
            }
            if (!bestMuxedUrl.isNullOrBlank()) {
                return YouTubeStreamResult(bestMuxedUrl, title, subtitles = subs)
            }
            if (!bestDashVideo.isNullOrBlank() && audioStreams != null) {
                var bestAudio: String? = null
                var bestBr = 0
                for (i in 0 until audioStreams.length()) {
                    val a = audioStreams.optJSONObject(i) ?: continue
                    val u = a.optString("url", "")
                    if (!u.startsWith("http")) continue
                    if (a.optString("mimeType", "").contains("mp4", true)) {
                        val br = a.optInt("bitrate", 128000)
                        if (br >= bestBr) {
                            bestBr = br
                            bestAudio = u
                        }
                    }
                }
                if (!bestAudio.isNullOrBlank()) {
                    return YouTubeStreamResult(bestDashVideo, title, audioUrl = bestAudio, subtitles = subs)
                }
            }
        }
        return null
    }

    private fun fetchYouTubeVisitorData(cleanId: String): String? {
        runCatching {
            val html = ConnectivityRepository.getText(
                "https://www.youtube.com/embed/$cleanId",
                mapOf("User-Agent" to ConnectivityRepository.BROWSER_UA),
                timeoutMs = 3500
            )
            val m = Pattern.compile("\"(?:VISITOR_DATA|visitorData)\"\\s*:\\s*\"([^\"]{10,})\"").matcher(html)
            if (m.find()) return m.group(1)
        }
        return runCatching {
            val resp = ConnectivityRepository.postJson(
                "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false",
                """{"context":{"client":{"clientName":"WEB","clientVersion":"2.20250319.01.00","hl":"en","gl":"IN"}}}""",
                mapOf("User-Agent" to ConnectivityRepository.DESKTOP_BROWSER_UA),
                3500
            )
            JSONObject(resp).optJSONObject("responseContext")?.optString("visitorData", "")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun extractFromYouTubePageHtml(cleanId: String): YouTubeStreamResult? {
        return runCatching {
            val html = ConnectivityRepository.getText(
                "https://m.youtube.com/watch?v=$cleanId&has_verified=1",
                mapOf(
                    "User-Agent" to ConnectivityRepository.BROWSER_UA,
                    "Accept-Language" to "en-US,en;q=0.9"
                ),
                timeoutMs = 4500
            )
            val marker = "ytInitialPlayerResponse"
            val idx = html.indexOf(marker)
            if (idx < 0) return null
            val braceStart = html.indexOf('{', idx)
            if (braceStart < 0) return null
            val jsonStr = extractBalancedJson(html, braceStart) ?: return null
            parseInnertubePlayerJson(JSONObject(jsonStr), ConnectivityRepository.BROWSER_UA)
        }.getOrNull()
    }

    private fun extractBalancedJson(text: String, startIdx: Int): String? {
        var depth = 0
        var inStr = false
        var esc = false
        val limit = minOf(text.length, startIdx + 300_000)
        for (i in startIdx until limit) {
            val c = text[i]
            if (inStr) {
                if (esc) {
                    esc = false
                } else if (c == '\\') {
                    esc = true
                } else if (c == '"') {
                    inStr = false
                }
            } else {
                when (c) {
                    '"' -> inStr = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(startIdx, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun isRemotePlayable(url: String, referer: String? = null): Boolean {
        return runCatching {
            val hdrs = LinkedHashMap<String, String>()
            hdrs["Range"] = "bytes=0-1"
            if (!referer.isNullOrBlank()) hdrs["Referer"] = referer
            ConnectivityRepository.executeManualRequest(
                method = "GET",
                url = url,
                headers = hdrs,
                timeoutMs = 2_800
            ).use { resp ->
                val ct = resp.header("Content-Type").orEmpty()
                resp.code in listOf(200, 206, 301, 302, 303, 307, 308) && !ct.contains("text/html", true)
            }
        }.getOrDefault(false)
    }

    private fun parseInnertubePlayerJson(json: JSONObject, ua: String, sendWebReferer: Boolean = true): YouTubeStreamResult? {
        val status = json.optJSONObject("playabilityStatus")?.optString("status", "") ?: ""
        if (status.equals("LOGIN_REQUIRED", true) ||
            status.equals("ERROR", true) ||
            status.equals("UNPLAYABLE", true)
        ) {
            return null
        }
        val title = json.optJSONObject("videoDetails")?.optString("title", "Trailer") ?: "Trailer"
        val streaming = json.optJSONObject("streamingData") ?: return null
        val ref = if (sendWebReferer) "https://www.youtube.com/" else null

        val hls = streaming.optString("hlsManifestUrl", "")
        if (hls.startsWith("http")) {
            val subs = extractInnertubeCaptions(json, ua)
            return YouTubeStreamResult(hls, title, userAgent = ua, referer = ref, subtitles = subs)
        }

        val formats = streaming.optJSONArray("formats")
        if (formats != null) {
            var bestUrl: String? = null
            var bestHeight = 0
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val u = f.optString("url", "")
                val h = f.optInt("height", 360)
                if (u.startsWith("http") && h in 1..1080 && h >= bestHeight) {
                    bestHeight = h
                    bestUrl = u
                }
            }
            if (!bestUrl.isNullOrBlank()) {
                val subs = extractInnertubeCaptions(json, ua)
                return YouTubeStreamResult(bestUrl, title, userAgent = ua, referer = ref, subtitles = subs)
            }
        }

        val adaptive = streaming.optJSONArray("adaptiveFormats")
        if (adaptive != null) {
            var bestVideo: String? = null
            var bestVideoH = 0
            var bestAudio: String? = null
            var bestAudioBitrate = 0
            for (i in 0 until adaptive.length()) {
                val f = adaptive.optJSONObject(i) ?: continue
                val u = f.optString("url", "")
                if (!u.startsWith("http")) continue
                val mime = f.optString("mimeType", "").lowercase(Locale.US)
                if (mime.contains("video/mp4")) {
                    val h = f.optInt("height", 360)
                    if (h in 240..1080) {
                        val preferredScore = if (h in 480..720) 2000 + h else h
                        if (preferredScore > bestVideoH) {
                            bestVideoH = preferredScore
                            bestVideo = u
                        }
                    }
                } else if (mime.contains("audio/mp4")) {
                    val br = f.optInt("bitrate", 128000)
                    if (br >= bestAudioBitrate) {
                        bestAudioBitrate = br
                        bestAudio = u
                    }
                }
            }
            if (!bestVideo.isNullOrBlank() && !bestAudio.isNullOrBlank()) {
                val subs = extractInnertubeCaptions(json, ua)
                return YouTubeStreamResult(bestVideo, title, audioUrl = bestAudio, userAgent = ua, referer = ref, subtitles = subs)
            }
        }
        return null
    }

    private fun extractInnertubeCaptions(playerJson: JSONObject, ua: String): List<SubtitleCue> {
        val tracks = playerJson.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks") ?: return emptyList()
        var chosenUrl = ""
        var bestScore = -1
        for (i in 0 until tracks.length()) {
            val t = tracks.optJSONObject(i) ?: continue
            val base = t.optString("baseUrl", "").trim()
            if (!base.startsWith("http")) continue
            val lang = t.optString("languageCode", "").lowercase(Locale.US)
            val isAsr = t.optString("kind", "").equals("asr", true)
            var score = 1
            if (lang.startsWith("en")) score += 10 else if (lang.startsWith("ta")) score += 8
            if (!isAsr) score += 4
            if (score > bestScore) {
                bestScore = score
                chosenUrl = base
            }
        }
        if (chosenUrl.isBlank()) return emptyList()
        val vttUrl = if ("fmt=" in chosenUrl) chosenUrl.replace(Regex("fmt=[^&]+"), "fmt=vtt") else "$chosenUrl&fmt=vtt"
        return fetchAndParseVtt(vttUrl, mapOf("User-Agent" to ua))
    }

    private fun extractPipedCaptions(subtitles: JSONArray?): List<SubtitleCue> {
        if (subtitles == null || subtitles.length() == 0) return emptyList()
        var chosenUrl = ""
        var bestScore = -1
        for (i in 0 until subtitles.length()) {
            val s = subtitles.optJSONObject(i) ?: continue
            val u = s.optString("url", "").trim()
            if (!u.startsWith("http")) continue
            val code = s.optString("code", "").lowercase(Locale.US)
            val auto = s.optBoolean("autoGenerated", false)
            var score = 1
            if (code.startsWith("en")) score += 10 else if (code.startsWith("ta")) score += 8
            if (!auto) score += 4
            if (score > bestScore) {
                bestScore = score
                chosenUrl = u
            }
        }
        return if (chosenUrl.isNotBlank()) fetchAndParseVtt(chosenUrl) else emptyList()
    }

    private fun extractInvidiousCaptions(host: String, captions: JSONArray?): List<SubtitleCue> {
        if (captions == null || captions.length() == 0) return emptyList()
        var chosenUrl = ""
        var bestScore = -1
        for (i in 0 until captions.length()) {
            val c = captions.optJSONObject(i) ?: continue
            val rawUrl = c.optString("url", "").trim()
            if (rawUrl.isBlank()) continue
            val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "$host$rawUrl"
            val code = c.optString("language_code", c.optString("languageCode", "")).lowercase(Locale.US)
            var score = 1
            if (code.startsWith("en")) score += 10 else if (code.startsWith("ta")) score += 8
            if (score > bestScore) {
                bestScore = score
                chosenUrl = fullUrl
            }
        }
        return if (chosenUrl.isNotBlank()) fetchAndParseVtt(chosenUrl) else emptyList()
    }

    private fun fetchAndParseVtt(url: String, headers: Map<String, String> = emptyMap()): List<SubtitleCue> {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return emptyList()
        return runCatching {
            val raw = ConnectivityRepository.getText(url, headers, timeoutMs = 4000)
            if (raw.isBlank()) emptyList() else SubtitleParser.parseSubtitles(raw)
        }.getOrDefault(emptyList())
    }

    private fun parseGoogleDriveConfirmHtml(html: String, baseUrl: String): Triple<String?, String, String> {
        var downloadUrl: String? = null
        var filename = ""
        var sizeLabel = ""
        runCatching {
            val doc = Jsoup.parse(html, baseUrl)
            val nameSpan = doc.selectFirst(".uc-name-size")
            val rawName = doc.selectFirst(".uc-name-size a")?.text()?.trim() ?: nameSpan?.text()?.trim().orEmpty()
            if (rawName.isNotEmpty()) filename = rawName.replace(Regex("\\s*\\([^)]+\\)\\s*$"), "").trim()
            nameSpan?.text()?.trim()?.let { szTxt ->
                val sm = SIZE_RE.matcher(szTxt)
                if (sm.find()) sizeLabel = sm.group(1).orEmpty().uppercase(Locale.US)
            }
            val form = doc.selectFirst("#download-form") ?: doc.selectFirst("form[action*=download]")
            if (form != null) {
                val rawAction = form.attr("action").trim()
                val actionBase = if (rawAction.isNotEmpty()) resolveRelativeUrl(baseUrl, rawAction) else baseUrl
                if (actionBase != null && ConnectivityRepository.isPublicHttpUrl(actionBase)) {
                    val q = LinkedHashMap<String, String>()
                    for (inp in form.select("input[name]")) {
                        val n = inp.attr("name")
                        if (n.isNotEmpty()) q[n] = inp.attr("value")
                    }
                    q.putIfAbsent("confirm", "t")
                    q.putIfAbsent("export", "download")
                    val built = appendQueryParams(actionBase, q)
                    if (ConnectivityRepository.isPublicHttpUrl(built)) downloadUrl = built
                }
            }
            if (downloadUrl == null) {
                val anchor = doc.selectFirst("a#uc-download-link") ?: doc.selectFirst("a[href*=confirm=][href*=export=download]")
                val abs = anchor?.absUrl("href")?.takeIf { it.isNotEmpty() }
                    ?: anchor?.attr("href")?.let { resolveRelativeUrl("https://drive.google.com/", it) }
                if (abs != null && ConnectivityRepository.isPublicHttpUrl(abs)) {
                    downloadUrl = abs.replace(" ", "%20")
                }
            }
        }
        return Triple(downloadUrl, filename, sizeLabel)
    }

    private fun isDeadHostPageHtml(html: String): Boolean {
        if (html.isBlank() || html.length > 160_000) return false
        val low = html.lowercase(Locale.US)
        if (("downloads unavailable" in low || "download unavailable" in low || "no downloads available" in low) &&
            "window.__pcr" !in low && "<video" !in low && "download-button" !in low
        ) {
            return true
        }
        // If page actually contains an embedded video/packed stream/player hook, it's NOT dead
        if (".m3u8" in low || ".mp4" in low || "eval(function(p,a,c,k,e," in low ||
            "robotlink" in low || "/pass_md5/" in low || "hx-get" in low || "window.__pcr" in low ||
            ("jwplayer(" in low && "sources" in low)
        ) {
            return false
        }
        val deadSignals = listOf(
            "file not found",
            "file was deleted",
            "file has been deleted",
            "file has been removed",
            "file is no longer available",
            "this file is no longer available",
            "file does not exist",
            "this file doesn't exist",
            "this file does not exist",
            "the file you were looking for could not be found",
            "video not found",
            "video was deleted",
            "video has been deleted",
            "video has been removed",
            "this video has been removed",
            "this video is no longer available",
            "this video doesn't exist",
            "this video does not exist",
            "no longer available due to",
            "removed due to copyright",
            "removed due to dmca",
            "link has expired",
            "this link has expired",
            "sorry, this file is not available",
            "page not working",
            "404 - not found",
            "404 page not found",
            "oops! page not found",
            "\"value\":\"file_not_found\"",
            "\"status\":\"notfound\""
        )
        return deadSignals.any { it in low }
    }

    private fun unpackDeanEdwardsPacker(html: String): List<String> {
        val results = mutableListOf<String>()
        var searchFrom = 0
        var count = 0
        while (count < 4) {
            val idx = html.indexOf("eval(function(p,a,c,k,e,", searchFrom)
            if (idx < 0) break
            count++
            val argsStart = html.indexOf("}(", idx)
            if (argsStart < 0 || argsStart - idx > 700) {
                searchFrom = idx + 24
                continue
            }
            var pos = argsStart + 2
            val len = html.length

            fun skipWs() {
                while (pos < len && html[pos].isWhitespace()) pos++
            }

            fun readQuotedString(): String? {
                skipWs()
                if (pos >= len) return null
                val quote = html[pos]
                if (quote != '\'' && quote != '"') return null
                pos++
                val sb = StringBuilder()
                while (pos < len) {
                    val ch = html[pos++]
                    if (ch == '\\' && pos < len) {
                        val next = html[pos++]
                        when (next) {
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            '\\' -> sb.append('\\')
                            '\'' -> sb.append('\'')
                            '"' -> sb.append('"')
                            else -> sb.append(next)
                        }
                    } else if (ch == quote) {
                        return sb.toString()
                    } else {
                        sb.append(ch)
                    }
                }
                return null
            }

            fun readInt(): Int? {
                skipWs()
                val start = pos
                while (pos < len && html[pos].isDigit()) pos++
                return if (pos > start) html.substring(start, pos).toIntOrNull() else null
            }

            val payload = readQuotedString()
            skipWs()
            if (payload == null || pos >= len || html[pos] != ',') {
                searchFrom = argsStart + 2
                continue
            }
            pos++ // ','
            val radix = readInt() ?: 36
            skipWs()
            if (pos >= len || html[pos] != ',') {
                searchFrom = argsStart + 2
                continue
            }
            pos++ // ','
            val symCount = readInt() ?: 0
            skipWs()
            if (pos >= len || html[pos] != ',') {
                searchFrom = argsStart + 2
                continue
            }
            pos++ // ','
            val dictRaw = readQuotedString()
            searchFrom = pos.coerceAtLeast(argsStart + 2)
            if (dictRaw == null || symCount <= 0 || radix !in 2..62) continue

            val sym = dictRaw.split('|')
            val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
            fun encodeBase(num: Int): String {
                val prefix = if (num >= radix) encodeBase(num / radix) else ""
                val rem = num % radix
                val ch = alphabet[rem]
                return prefix + ch
            }

            val lookup = HashMap<String, String>(sym.size)
            for (i in 0 until minOf(symCount, sym.size)) {
                val word = sym[i]
                if (word.isNotEmpty()) {
                    lookup[encodeBase(i)] = word
                }
            }
            val tokenRe = Regex("\\b[0-9a-zA-Z]+\\b")
            val unpacked = tokenRe.replace(payload) { m ->
                lookup[m.value] ?: m.value
            }
            if (unpacked.isNotBlank()) results.add(unpacked)
        }
        return results
    }

    internal fun extractHostSpecificStreamUrl(html: String, baseUrl: String): String? =
        extractHostSpecificStreamUrl(html, baseUrl, SimpleCookieJar())

    private fun extractHostSpecificStreamUrl(html: String, baseUrl: String, jar: SimpleCookieJar): String? {
        val lowBase = baseUrl.lowercase(Locale.US)
        val lowHtml = html.lowercase(Locale.US)

        // 0. StreamCash (window.__PCr = '<base64 json with src m3u8>')
        if ("streamcash" in lowBase || "window.__pcr" in lowHtml || "__pcr=" in lowHtml) {
            extractStreamcashUrl(html, baseUrl)?.let { return it }
        }

        // 0b. Onestream / direct HTML5 <video><source src="..."> (Moviesda fastbytes / isaiDub download.php)
        if ("onestream" in lowBase || "<video" in lowHtml) {
            extractOnestreamOrHtml5VideoUrl(html, baseUrl)?.let { return it }
        }

        // 1. Streamtape (robotlink / norobotlink / ideoooolink JS concatenation)
        if ("streamtape" in lowBase || "tapewithadblock" in lowBase || "shavetape" in lowBase || "robotlink" in lowHtml) {
            extractStreamtapeUrl(html)?.let { return it }
        }

        // 2. DoodStream / Ds2play / D000d / Do0od (/pass_md5/ handshake)
        if ("dood" in lowBase || "ds2play" in lowBase || "d000d" in lowBase || "do0od" in lowBase || "/pass_md5/" in lowHtml) {
            extractDoodStreamUrl(html, baseUrl, jar)?.let { return it }
        }

        // 3. Buzzheavier / bzzhr / fuckingfast (hx-get -> Hx-Redirect)
        if ("buzzheavier" in lowBase || "bzzhr" in lowBase || "fuckingfast" in lowBase) {
            extractBuzzheavierDirect(html, baseUrl, jar)?.let { return it }
        }

        // 4. Uqload (sources: ["https://.../v.mp4"])
        if ("uqload" in lowBase) {
            extractUqloadUrl(html, baseUrl)?.let { return it }
        }

        // 5. Voe.sx (hls / atob JSON)
        if ("voe." in lowBase) {
            extractVoeUrl(html, baseUrl)?.let { return it }
        }

        // 6. Dean Edwards JS Unpacker (StreamWish, Filelions, VidHide, Lulustream, StreamHG, Filemoon, Mixdrop, Vidmoly, Upstream)
        if ("eval(function(p,a,c,k,e," in html) {
            val unpackedList = unpackDeanEdwardsPacker(html)
            for (unpacked in unpackedList) {
                extractMixdropUrl(unpacked, baseUrl)?.let { return it }
                extractMediaUrlFromScriptText(unpacked, baseUrl)?.let { return it }
            }
        }

        // 7. Plain Mixdrop / JS sources fallback
        if ("mixdrop" in lowBase || "MDCore.wurl" in html) {
            extractMixdropUrl(html, baseUrl)?.let { return it }
        }
        return null
    }

    private fun extractStreamcashUrl(html: String, baseUrl: String): String? {
        val m = Pattern.compile(
            "window\\.__PCr\\s*=\\s*['\"]([A-Za-z0-9+/=_-]{12,})['\"]",
            Pattern.CASE_INSENSITIVE
        ).matcher(html)
        while (m.find()) {
            val b64 = m.group(1).orEmpty().trim()
            val decoded = runCatching {
                var padded = b64.replace('-', '+').replace('_', '/')
                while (padded.length % 4 != 0) padded += "="
                String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8).trim()
            }.getOrNull().orEmpty()
            if (decoded.startsWith("{")) {
                val found = runCatching {
                    extractMediaUrlFromJsonNode(JSONObject(decoded), baseUrl)
                }.getOrNull() ?: extractMediaUrlFromScriptText(decoded, baseUrl)
                if (!found.isNullOrBlank()) return found
            }
        }
        return null
    }

    private fun extractOnestreamOrHtml5VideoUrl(html: String, baseUrl: String): String? = runCatching {
        val doc = Jsoup.parse(html, baseUrl)
        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE
        for (el in doc.select("video source[src], video[src]")) {
            val raw = el.absUrl("src").ifBlank { resolveRelativeUrl(baseUrl, el.attr("src")).orEmpty() }
            if (raw.isBlank()) continue
            val sanitized = ConnectivityRepository.sanitizeUrl(raw)
            if (!ConnectivityRepository.isPublicHttpUrl(sanitized) || sanitized == baseUrl) continue
            val low = sanitized.lowercase(Locale.US)
            val labelHint = "${el.attr("label")} ${el.attr("size")} ${el.attr("res")} ${el.attr("title")} $low".lowercase(Locale.US)
            var score = scoreMediaQualityHint(labelHint)
            if (".m3u8" in low) score += 80
            if ("fastbytes" in low || "download.isaidub" in low || isDirectMediaExtension(low)) score += 120
            if (score > bestScore) {
                bestScore = score
                bestUrl = sanitized
            }
        }
        bestUrl
    }.getOrNull()

    private fun scoreMediaQualityHint(text: String): Int {
        val low = text.lowercase(Locale.US)
        return when {
            "1080p" in low || "1920x1080" in low || "fullhd" in low || "full hd" in low || "fhd" in low -> 400
            "2160p" in low || "4k" in low || "uhd" in low -> 300
            "720p" in low || "1280x720" in low -> 220
            "480p" in low -> -350
            "360p" in low || "240p" in low -> -450
            "hd" in low -> 100
            else -> 0
        }
    }

    private fun extractMediaUrlFromScriptText(scriptText: String, baseUrl: String): String? {
        val unescaped = scriptText.replace("\\/", "/")
        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE
        fun considerCandidate(cand: String, contextBonus: Int = 0) {
            if (!ConnectivityRepository.isPublicHttpUrl(cand) || cand == baseUrl) return
            val lowC = cand.lowercase(Locale.US)
            if (lowC.endsWith(".vtt") || lowC.endsWith(".srt") || "favicon" in lowC || "preview" in lowC || "thumb" in lowC) return
            val qScore = scoreMediaQualityHint(lowC) + contextBonus + if (".m3u8" in lowC) 60 else 0
            if (qScore > bestScore) {
                bestScore = qScore
                bestUrl = cand
            }
        }

        val mJson = Pattern.compile(
            "\"?(?:file|hls|hlsUrl|src|url|source|streamUrl|playlist)\"?\\s*[:=]\\s*[\"']((?:https?:)?//[^\"']+\\.(?:m3u8|mp4|mkv|mpd|webm)(?:\\?[^\"']*)?|/hls/[^\"']+|/[^\"']+\\.m3u8[^\"']*)[\"']",
            Pattern.CASE_INSENSITIVE
        ).matcher(unescaped)
        while (mJson.find()) {
            val abs = resolveRelativeUrl(baseUrl, mJson.group(1).orEmpty())?.let { ConnectivityRepository.sanitizeUrl(it) }
            if (abs != null) considerCandidate(abs, contextBonus = 150)
        }
        val vm = VIDEO_URL_RE.matcher(unescaped)
        while (vm.find()) {
            considerCandidate(ConnectivityRepository.sanitizeUrl(vm.group(1).orEmpty()), contextBonus = 80)
        }
        val hm = HLS_PATH_URL_RE.matcher(unescaped)
        while (hm.find()) {
            considerCandidate(ConnectivityRepository.sanitizeUrl(hm.group(1).orEmpty()), contextBonus = 60)
        }
        return bestUrl
    }

    private fun extractStreamtapeUrl(html: String): String? {
        val rx = Pattern.compile(
            "document\\.getElementById\\(['\"](?:robotlink|norobotlink|ideoooolink)['\"]\\)\\.innerHTML\\s*=\\s*([^;\\r\\n]+)",
            Pattern.CASE_INSENSITIVE
        )
        val m = rx.matcher(html)
        var best: String? = null
        while (m.find()) {
            val expr = m.group(1).orEmpty()
            val partRx = Pattern.compile("['\"]([^'\"]+)['\"](?:\\s*\\)\\s*\\.substring\\((\\d+)\\))?")
            val pm = partRx.matcher(expr)
            val sb = StringBuilder()
            while (pm.find()) {
                val seg = pm.group(1).orEmpty()
                val sub = pm.group(2)?.toIntOrNull()
                if (sub != null && sub in 0 until seg.length) {
                    sb.append(seg.substring(sub))
                } else {
                    sb.append(seg)
                }
            }
            var raw = sb.toString().trim()
            if (raw.startsWith("//")) raw = "https:$raw"
            else if (raw.startsWith("/get_video")) raw = "https://streamtape.com$raw"
            if (raw.startsWith("https://") && "get_video" in raw) {
                if ("&stream=" !in raw) raw += "&stream=1"
                best = raw
                if ("robotlink" in m.group(0).orEmpty()) return best
            }
        }
        return best
    }

    private fun extractDoodStreamUrl(html: String, baseUrl: String, jar: SimpleCookieJar): String? {
        val passMatch = Pattern.compile("['\"](/pass_md5/[^'\"]+)['\"]").matcher(html)
        if (!passMatch.find()) return null
        val passPath = passMatch.group(1).orEmpty()
        val passUrl = resolveRelativeUrl(baseUrl, passPath) ?: return null
        val tokenFromMakePlay = Pattern.compile("\\?token=([A-Za-z0-9_-]+)").matcher(html).let {
            if (it.find()) it.group(1).orEmpty() else passPath.trimEnd('/').substringAfterLast('/')
        }
        return runCatching {
            val hdrs = LinkedHashMap<String, String>()
            hdrs["Referer"] = baseUrl
            val c = jar.toHeader(passUrl)
            if (c.isNotEmpty()) hdrs["Cookie"] = c
            ConnectivityRepository.executeManualRequest("GET", passUrl, hdrs, timeoutMs = 4500).use { resp ->
                jar.ingest(resp.headers, passUrl)
                if (!resp.isSuccessful) return@use null
                val prefix = resp.body?.string().orEmpty().trim()
                if (!prefix.startsWith("http") || "<html" in prefix.lowercase(Locale.US)) return@use null
                val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
                val rand = (1..10).map { chars[(Math.random() * chars.length).toInt().coerceIn(0, chars.length - 1)] }.joinToString("")
                "$prefix$rand?token=$tokenFromMakePlay&expiry=${System.currentTimeMillis()}"
            }
        }.getOrNull()
    }

    private fun extractBuzzheavierDirect(html: String, baseUrl: String, jar: SimpleCookieJar): String? {
        val hxMatch = Pattern.compile("hx-get\\s*=\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE).matcher(html)
        var candPath: String? = null
        while (hxMatch.find()) {
            val p = hxMatch.group(1).orEmpty().trim()
            if ("download" in p.lowercase(Locale.US) || candPath == null) {
                candPath = p
                if ("download" in p.lowercase(Locale.US)) break
            }
        }
        val target = candPath?.let { resolveRelativeUrl(baseUrl, it) } ?: return null
        if (!ConnectivityRepository.isPublicHttpUrl(target)) return null
        return runCatching {
            val hdrs = LinkedHashMap<String, String>()
            hdrs["Referer"] = baseUrl
            hdrs["HX-Request"] = "true"
            hdrs["HX-Current-URL"] = baseUrl
            val c = jar.toHeader(target)
            if (c.isNotEmpty()) hdrs["Cookie"] = c
            ConnectivityRepository.executeManualRequest("GET", target, hdrs, timeoutMs = 4500).use { resp ->
                jar.ingest(resp.headers, target)
                val hxRedir = resp.header("Hx-Redirect") ?: resp.header("HX-Redirect") ?: resp.header("Location")
                hxRedir?.trim()?.let { resolveRelativeUrl(target, it) }
            }
        }.getOrNull()
    }

    private fun extractUqloadUrl(html: String, baseUrl: String): String? {
        val m = Pattern.compile("sources\\s*:\\s*\\[\\s*[\"']([^\"']+\\.(?:mp4|m3u8)[^\"']*)[\"']", Pattern.CASE_INSENSITIVE).matcher(html)
        if (m.find()) {
            return resolveRelativeUrl(baseUrl, m.group(1).orEmpty())
        }
        return null
    }

    private fun extractVoeUrl(html: String, baseUrl: String): String? {
        val hlsM = Pattern.compile("['\"]hls['\"]\\s*:\\s*['\"]([^'\"]+)['\"]", Pattern.CASE_INSENSITIVE).matcher(html)
        if (hlsM.find()) {
            val raw = hlsM.group(1).orEmpty()
            val decoded = if (raw.startsWith("http")) raw else tryDecodeBase64Url(raw) ?: resolveRelativeUrl(baseUrl, raw)
            if (!decoded.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(decoded)) return decoded
        }
        val b64M = Pattern.compile("atob\\(\\s*['\"]([A-Za-z0-9+/=]{24,})['\"]\\s*\\)").matcher(html)
        while (b64M.find()) {
            val decodedStr = runCatching {
                String(Base64.getDecoder().decode(b64M.group(1).orEmpty()), StandardCharsets.UTF_8)
            }.getOrNull().orEmpty()
            if (decodedStr.trimStart().startsWith("{")) {
                runCatching {
                    val obj = JSONObject(decodedStr)
                    extractMediaUrlFromJsonNode(obj, baseUrl)?.let { return it }
                }
            } else if (decodedStr.startsWith("http") && ConnectivityRepository.isPublicHttpUrl(decodedStr)) {
                return decodedStr
            }
        }
        return null
    }

    private fun extractMixdropUrl(text: String, baseUrl: String): String? {
        val m = Pattern.compile("MDCore\\.wurl\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(text)
        if (m.find()) {
            val raw = m.group(1).orEmpty().trim()
            val abs = if (raw.startsWith("//")) "https:$raw" else resolveRelativeUrl(baseUrl, raw)
            if (abs != null && ConnectivityRepository.isPublicHttpUrl(abs)) return abs
        }
        return null
    }

    private fun extractMediaUrlFromJsonNode(node: Any?, baseUrl: String): String? {
        when (node) {
            is JSONObject -> {
                val isOkResponse = node.optString("status", "").equals("ok", true) ||
                    node.optBoolean("success", false)
                for (key in listOf("file", "hls", "hlsUrl", "streamUrl", "downloadUrl", "directUrl", "src", "url", "playlist")) {
                    val raw = node.optString(key, "").trim().replace("\\/", "/")
                    if (raw.isNotEmpty()) {
                        val abs = resolveRelativeUrl(baseUrl, raw)
                        if (abs != null && ConnectivityRepository.isPublicHttpUrl(abs) && abs != baseUrl) {
                            val low = abs.lowercase(Locale.US)
                            if (isDirectMediaExtension(low) || "/hls/" in low || "master.txt" in low ||
                                "playlist" in low || "force-download" in low ||
                                (isOkResponse && (key == "url" || key == "downloadUrl" || key == "directUrl"))
                            ) {
                                return ConnectivityRepository.sanitizeUrl(abs)
                            }
                        }
                    }
                }
                for (arrKey in listOf("sources", "playlist", "streams", "tracks")) {
                    val arr = node.optJSONArray(arrKey)
                    if (arr != null) {
                        extractMediaUrlFromJsonNode(arr, baseUrl)?.let { return it }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = node.opt(k)
                    if (v is JSONObject || v is JSONArray) {
                        extractMediaUrlFromJsonNode(v, baseUrl)?.let { return it }
                    }
                }
            }
            is JSONArray -> {
                var bestUrl: String? = null
                var bestScore = Int.MIN_VALUE
                for (i in 0 until node.length()) {
                    val item = node.opt(i)
                    val cand = extractMediaUrlFromJsonNode(item, baseUrl) ?: continue
                    val labelHint = if (item is JSONObject) {
                        "${item.optString("label")} ${item.optString("quality")} ${item.optString("res")} $cand"
                    } else cand
                    val score = scoreMediaQualityHint(labelHint) + if (".m3u8" in cand.lowercase(Locale.US)) 50 else 0
                    if (score > bestScore) {
                        bestScore = score
                        bestUrl = cand
                    }
                }
                return bestUrl
            }
        }
        return null
    }

    internal fun extractNextStep(html: String, baseUrl: String): InterstitialStep {
        if (html.isEmpty()) return InterstitialStep()
        runCatching {
            val trimmed = html.trimStart()
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                val parsedJson: Any? = if (trimmed.startsWith("{")) {
                    runCatching { JSONObject(trimmed) }.getOrNull()
                } else {
                    runCatching { JSONArray(trimmed) }.getOrNull()
                }
                extractMediaUrlFromJsonNode(parsedJson, baseUrl)?.let {
                    return InterstitialStep(nextUrl = it)
                }
            }

            if (isDeadHostPageHtml(html)) {
                return InterstitialStep()
            }

            val doc = Jsoup.parse(html, baseUrl)
            doc.selectFirst("meta[http-equiv=refresh]")?.let { meta ->
                val m = Pattern.compile("url\\s*=\\s*['\"]?([^'\";\\s]+)", Pattern.CASE_INSENSITIVE).matcher(meta.attr("content"))
                if (m.find()) {
                    val cand = resolveRelativeUrl(baseUrl, m.group(1)?.trim().orEmpty())
                    if (cand != null && ConnectivityRepository.isPublicHttpUrl(cand)) {
                        return InterstitialStep(nextUrl = cand)
                    }
                }
            }

            var bestEmbedded: String? = null
            var bestEmbeddedScore = Int.MIN_VALUE
            for (media in doc.select("video[src], video source[src], iframe[src], iframe[data-src]")) {
                val src = media.absUrl("src").ifBlank { media.absUrl("data-src") }
                if (src.isNotEmpty() && ConnectivityRepository.isPublicHttpUrl(src) && src != baseUrl) {
                    val low = src.lowercase(Locale.US)
                    if (isDirectMediaExtension(low) || "/hls/" in low || KNOWN_DIRECT_HOSTS.any { it in low } || KNOWN_WRAPPER_HOSTS.any { it in low }) {
                        val isVideoEl = media.tagName().equals("video", true) || media.tagName().equals("source", true)
                        val labelHint = "${media.attr("label")} ${media.attr("size")} ${media.attr("title")} $low"
                        var sc = scoreMediaQualityHint(labelHint) + (if (isVideoEl) 500 else 100)
                        if ("streamcash" in low || "fastbytes" in low || "download.isaidub" in low) sc += 140
                        if ("luplaylu" in low) sc -= 40
                        if (sc > bestEmbeddedScore) {
                            bestEmbeddedScore = sc
                            bestEmbedded = src.trim().replace(" ", "%20")
                        }
                    }
                }
            }
            if (bestEmbedded != null) return InterstitialStep(nextUrl = bestEmbedded)

            var bestUrl: String? = null
            var bestScore = 0
            for (el in doc.select("a[href], button[data-href], button[data-url], [data-link], a[data-scrambled-url]")) {
                var raw = if (el.hasAttr("data-scrambled-url")) {
                    tryDecodeBase64Url(el.attr("data-scrambled-url")).orEmpty()
                } else ""
                if (raw.isEmpty() && el.hasAttr("href")) raw = el.absUrl("href")
                if (raw.isEmpty() && el.hasAttr("href")) raw = resolveRelativeUrl(baseUrl, el.attr("href")).orEmpty()
                if (raw.isEmpty()) {
                    val d = el.attr("data-href").ifEmpty { el.attr("data-url").ifEmpty { el.attr("data-link") } }
                    if (d.isNotEmpty()) raw = resolveRelativeUrl(baseUrl, d.trim()).orEmpty()
                }
                if (raw.isEmpty() || raw.startsWith("#") || raw.lowercase(Locale.US).startsWith("javascript:")) continue
                val abs = ConnectivityRepository.sanitizeUrl(raw)
                if (!ConnectivityRepository.isPublicHttpUrl(abs) || abs == baseUrl) continue
                val lower = abs.lowercase(Locale.US)
                val txt = el.text().replace(Regex("\\s+"), " ").trim().lowercase(Locale.US)
                val cls = "${el.attr("class")} ${el.attr("id")} ${el.attr("aria-label")}".lowercase(Locale.US)
                if (txt in setOf("copy", "qr", "close", "login", "register", "sign up", "back to home", "home", "report", "dmca", "privacy", "terms", "contact", "faq") ||
                    "t.me/" in lower || "telegram." in lower || "facebook." in lower || "twitter." in lower ||
                    "x.com/" in lower || "instagram." in lower || "whatsapp." in lower ||
                    "adsterra" in lower || "popads" in lower || "propellerads" in lower || "onclickalgo" in lower ||
                    "choto.click" in lower || "tartoto" in lower ||
                    "doubleclick" in lower || "googlesyndication" in lower || "exoclick" in lower || "shorte.st" in lower ||
                    "1tamilmv." in lower || "1tamilblasters." in lower || "tamilblasters." in lower ||
                    "report" in txt || "dmca" in txt || "chrome" in txt || "extension" in txt ||
                    "telegram" in txt || "android app" in txt || "ios app" in txt || "vpn" in txt ||
                    lower.endsWith(".apk") || lower.endsWith(".exe") || lower.endsWith(".zip")
                ) continue

                var score = 0
                if (VIDEO_EXT_RE.matcher(lower).find() || "/hls/" in lower) score += 900
                if (GDRIVE_RE.matcher(abs).find()) score += 850
                if (PIXELDRAIN_RE.matcher(abs).find()) score += 820
                if (GOFILE_RE.matcher(abs).find()) score += 800
                if ("workers.dev" in lower || "r2.dev" in lower || "r2.cloudflarestorage" in lower ||
                    "googleusercontent.com" in lower || "b-cdn.net" in lower ||
                    ("download" in lower && "mediafire.com" in lower)
                ) score += 780
                if (KNOWN_DIRECT_HOSTS.any { it in lower }) score += 700
                if (KNOWN_WRAPPER_HOSTS.any { it in lower }) score += 520
                if ("downloadbutton" in cls || "download-btn" in cls || "download-button" in cls ||
                    "dwnlink" in cls || "player-0" in cls || cls.trim() == "dl"
                ) score += 480
                if (txt.contains("get link") || txt.contains("continue") || txt.contains("direct download") ||
                    txt.contains("direct link") || txt.contains("instant download") || txt.contains("instant dl") ||
                    txt.contains("fast cloud") || txt.contains("resume download") || txt.contains("cloud download") ||
                    txt.contains("download now") || txt.contains("download file") || txt.contains("download server") ||
                    txt.contains("generate") || txt.contains("drivebot") || txt.contains("fsl") || txt.contains("10gbps") ||
                    txt.contains("zipdisk") || txt.contains("server 1") || txt.contains("server 2") ||
                    txt.contains("fast server") || txt.contains("watch online") || txt.contains("player") ||
                    txt.contains("click here") || txt == "download" || txt.startsWith("download ") ||
                    "/download/" in lower || "/downloads/" in lower || "/download-now/" in lower ||
                    "/download-page/" in lower || "/open/file/" in lower || "/stream/page/" in lower ||
                    "/stream/video/" in lower || "/file/" in lower || "/dload/" in lower ||
                    (("moviesda" in baseUrl.lowercase(Locale.US) || "isaidub" in baseUrl.lowercase(Locale.US) || "kuttymovies" in baseUrl.lowercase(Locale.US) ||
                        "dubpage" in baseUrl.lowercase(Locale.US) || "dubmv" in baseUrl.lowercase(Locale.US) ||
                        "kollyview" in baseUrl.lowercase(Locale.US) || "kollydown" in baseUrl.lowercase(Locale.US) ||
                        "moviespage" in baseUrl.lowercase(Locale.US) || "downloadkutty" in baseUrl.lowercase(Locale.US)) &&
                        (txt.contains("1080p") || txt.contains("full hd") || txt.contains("fhd") || txt.contains("720p") || txt.contains("480p") || txt.contains("hd") || txt.contains("mp4") || txt.contains("original")))
                ) score += 440
                if (score >= 420) {
                    val qualityText = "$txt $lower"
                    when {
                        "1080p" in qualityText || "1920x1080" in qualityText || "full hd" in qualityText || "fullhd" in qualityText || "fhd" in qualityText -> score += 400
                        "2160p" in qualityText || "4k" in qualityText || "uhd" in qualityText -> score += 260
                        "720p" in qualityText || "1280x720" in qualityText -> score += 200
                        "480p" in qualityText -> score -= 350
                        "360p" in qualityText || "240p" in qualityText -> score -= 450
                    }
                }
                if (score >= 420 && score > bestScore) {
                    bestScore = score
                    bestUrl = abs
                }
            }
            if (bestUrl != null) return InterstitialStep(nextUrl = bestUrl)

            val unescaped = html.replace("\\/", "/")
            val jsPatterns = listOf(
                Pattern.compile("(?:window|top|self)?\\.?location(?:\\.href)?\\s*=\\s*[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE),
                Pattern.compile("location\\.(?:replace|assign)\\(\\s*[\"'](https?://[^\"']+)[\"']\\s*\\)", Pattern.CASE_INSENSITIVE),
                Pattern.compile("(?:var|let|const)\\s+(?:link|url|go_url|redirectUrl|finalUrl|targetUrl|downloadUrl|href)\\s*=\\s*[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE),
                Pattern.compile("\"(?:file|src|url|hls|hlsUrl|downloadUrl|streamUrl|playlist)\"\\s*:\\s*\"((?:https?:)?//[^\"]+|/hls/[^\"]+|/[^\"]+\\.m3u8[^\"]*)\"", Pattern.CASE_INSENSITIVE)
            )
            for (rx in jsPatterns) {
                val m = rx.matcher(unescaped)
                if (m.find()) {
                    val resolvedCand = resolveRelativeUrl(baseUrl, m.group(1).orEmpty())
                    val cand = resolvedCand?.let { ConnectivityRepository.sanitizeUrl(it) }
                    if (cand != null && ConnectivityRepository.isPublicHttpUrl(cand) && cand != baseUrl &&
                        !cand.lowercase(Locale.US).endsWith(".js") && !cand.lowercase(Locale.US).endsWith(".css")
                    ) {
                        return InterstitialStep(nextUrl = cand)
                    }
                }
            }
            val atobMatcher = Pattern.compile("atob\\(\\s*[\"']([A-Za-z0-9+/=_-]{16,})[\"']\\s*\\)").matcher(unescaped)
            while (atobMatcher.find()) {
                val decoded = tryDecodeBase64Url(atobMatcher.group(1).orEmpty())
                if (decoded != null && ConnectivityRepository.isPublicHttpUrl(decoded) && decoded != baseUrl) {
                    return InterstitialStep(nextUrl = decoded)
                }
            }
            val vm = VIDEO_URL_RE.matcher(unescaped)
            if (vm.find()) {
                val cand = ConnectivityRepository.sanitizeUrl(vm.group(1).orEmpty())
                if (!cand.lowercase(Locale.US).contains("favicon") && ConnectivityRepository.isPublicHttpUrl(cand)) {
                    return InterstitialStep(nextUrl = cand)
                }
            }
            val hm = HLS_PATH_URL_RE.matcher(unescaped)
            if (hm.find()) {
                val cand = ConnectivityRepository.sanitizeUrl(hm.group(1).orEmpty())
                if (ConnectivityRepository.isPublicHttpUrl(cand)) {
                    return InterstitialStep(nextUrl = cand)
                }
            }
            val rm = REL_MEDIA_QUOTED_RE.matcher(unescaped)
            if (rm.find()) {
                val rawRel = rm.group(1).orEmpty()
                val abs = resolveRelativeUrl(baseUrl, rawRel)?.let { ConnectivityRepository.sanitizeUrl(it) }
                if (abs != null && ConnectivityRepository.isPublicHttpUrl(abs) && abs != baseUrl &&
                    !abs.lowercase(Locale.US).endsWith(".js")
                ) {
                    return InterstitialStep(nextUrl = abs)
                }
            }

            for (form in doc.select("form")) {
                val rawAction = form.attr("action").trim()
                val actionUrl = if (rawAction.isEmpty()) baseUrl else resolveRelativeUrl(baseUrl, rawAction)
                if (actionUrl == null || !ConnectivityRepository.isPublicHttpUrl(actionUrl)) continue
                val method = if (form.attr("method").equals("POST", true)) "POST" else "GET"
                val params = LinkedHashMap<String, String>()
                for (inp in form.select("input[name]")) {
                    val n = inp.attr("name")
                    if (n.isNotEmpty()) params[n] = inp.attr("value")
                }
                if (params.isNotEmpty()) {
                    if (method == "GET") {
                        val finalGet = appendQueryParams(actionUrl, params)
                        if (ConnectivityRepository.isPublicHttpUrl(finalGet) && finalGet != baseUrl) {
                            return InterstitialStep(nextUrl = finalGet)
                        }
                    } else {
                        return InterstitialStep(postUrl = actionUrl, postBody = buildFormEncoded(params))
                    }
                }
            }

            val lowHtml = html.lowercase(Locale.US)
            val blocked = "g-recaptcha" in lowHtml || "cf-turnstile" in lowHtml || "h-captcha" in lowHtml || "verify you are human" in lowHtml
            if (blocked) return InterstitialStep(blockedByCaptcha = true)
        }
        return InterstitialStep()
    }

    /**
     * Fast non-WebView liveness & direct-stream check used by scrapers (e.g. 1TamilBlasters / 1TamilMV)
     * to prune dead 404/deleted/expired links and promote direct streams before showing them to the user.
     */
    suspend fun fastPrecheckLink(rawUrl: String, referer: String? = null): LinkPrecheckResult = withContext(Dispatchers.IO) {
        if (!ConnectivityRepository.isPublicHttpUrl(rawUrl)) {
            return@withContext LinkPrecheckResult(isDead = true, reason = "Invalid URL")
        }
        var current = ConnectivityRepository.sanitizeUrl(rawUrl)
        unwrapRedirectUrlParams(current)?.let { unwrapped ->
            if (ConnectivityRepository.isPublicHttpUrl(unwrapped)) current = unwrapped
        }

        // Fast Pixeldrain API metadata check (avoids downloading bytes and accurately catches 404 deleted files)
        val pd = PIXELDRAIN_RE.matcher(current)
        if (pd.find()) {
            val fileId = pd.group(1).orEmpty()
            val infoRes = runCatching {
                val infoRaw = ConnectivityRepository.getText("https://pixeldrain.com/api/file/$fileId/info", timeoutMs = 2_800)
                JSONObject(infoRaw)
            }.getOrNull()
            if (infoRes != null) {
                if (!infoRes.optBoolean("success", true)) {
                    return@withContext LinkPrecheckResult(isDead = true, reason = "Pixeldrain file removed")
                }
                val mime = infoRes.optString("mime_type", "").lowercase(Locale.US)
                val fname = infoRes.optString("name", "").takeIf { it.isNotBlank() }
                if (mime.startsWith("video/") || mime.startsWith("audio/") || "matroska" in mime ||
                    fname?.let { VIDEO_EXT_RE.matcher(it).find() } == true
                ) {
                    return@withContext LinkPrecheckResult(
                        isVerifiedAlive = true,
                        directMediaUrl = "https://pixeldrain.com/api/file/$fileId?download",
                        referer = current,
                        filename = fname
                    )
                }
            }
        }

        val gf = GOFILE_RE.matcher(current)
        if (gf.find()) {
            val gfRes = extractGoFileDirect(gf.group(1).orEmpty())
            if (gfRes != null) {
                return@withContext LinkPrecheckResult(
                    isVerifiedAlive = true,
                    directMediaUrl = gfRes.url,
                    referer = current,
                    filename = gfRes.filename.takeIf { it.isNotBlank() },
                    sizeLabel = gfRes.sizeLabel.takeIf { it.isNotBlank() }
                )
            }
        }

        val jar = SimpleCookieJar()
        var ref = referer?.takeIf { ConnectivityRepository.isPublicHttpUrl(it) }
        for (hop in 0 until 3) {
            val hdrs = LinkedHashMap<String, String>()
            hdrs["Range"] = "bytes=0-16383"
            ref?.let { hdrs["Referer"] = it }
            val probe = runCatching {
                ConnectivityRepository.executeManualRequest("GET", current, hdrs, timeoutMs = 3_200).use { resp ->
                    jar.ingest(resp.headers, current)
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location")?.trim()
                        val nextUrl = loc?.let { resolveRelativeUrl(current, it) }
                        return@use Triple(code, "redirect:$nextUrl", "")
                    }
                    val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                    val disp = resp.header("Content-Disposition").orEmpty()
                    val cl = resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                    val sample = if (resp.isSuccessful || code == 503) {
                        runCatching { resp.peekBody(131_072).string() }.getOrDefault("")
                    } else ""
                    if (code == 404 || code == 410 || code == 451 ||
                        (code == 503 && ("downloads unavailable" in sample.lowercase(Locale.US) || "no downloads available" in sample.lowercase(Locale.US)))
                    ) {
                        return@use Triple(code, "dead", "")
                    }
                    val lowSample = sample.trimStart().lowercase(Locale.US)
                    val isHtmlOrErr = lowSample.startsWith("<!doctype") || lowSample.startsWith("<html") ||
                        lowSample.startsWith("<head") || lowSample.startsWith("<script") ||
                        lowSample.startsWith("{\"error") || lowSample.startsWith("{\"success\":false") ||
                        lowSample == "file not found"
                    val isTinyDead = cl in 0L..511L && !lowSample.startsWith("#extm3u")
                    if (resp.isSuccessful && !isHtmlOrErr && !isTinyDead && isBinaryMediaContentType(ct, disp, current)) {
                        val fn = extractFilenameFromDisposition(disp).ifBlank { inferFilenameFromUrl(current) }.takeIf { it.isNotBlank() }
                        return@use Triple(code, "direct:${fn.orEmpty()}", "")
                    }
                    Triple(code, ct, sample)
                }
            }.getOrElse { ex ->
                // Hard DNS failure / unresolvable domain means link is dead
                if (ex is java.net.UnknownHostException) {
                    return@withContext LinkPrecheckResult(isDead = true, reason = "Dead host DNS")
                }
                return@withContext LinkPrecheckResult(isVerifiedAlive = false)
            }

            val (code, tag, body) = probe
            if (tag == "dead") {
                return@withContext LinkPrecheckResult(isDead = true, reason = "HTTP $code")
            }
            if (tag.startsWith("redirect:")) {
                val next = tag.removePrefix("redirect:").trim()
                if (next.isNotBlank() && ConnectivityRepository.isPublicHttpUrl(next)) {
                    ref = current
                    current = next
                    continue
                }
                return@withContext LinkPrecheckResult(isDead = true, reason = "Broken redirect")
            }
            if (tag.startsWith("direct:")) {
                val fn = tag.removePrefix("direct:").takeIf { it.isNotBlank() }
                return@withContext LinkPrecheckResult(
                    isVerifiedAlive = true,
                    directMediaUrl = ConnectivityRepository.sanitizeUrl(current),
                    referer = ref,
                    filename = fn
                )
            }
            if (code in 200..299 && body.isNotBlank()) {
                if (body.trimStart().startsWith("#EXTM3U", ignoreCase = true)) {
                    return@withContext LinkPrecheckResult(
                        isVerifiedAlive = true,
                        directMediaUrl = ConnectivityRepository.sanitizeUrl(current),
                        referer = ref
                    )
                }
                if (isDeadHostPageHtml(body)) {
                    return@withContext LinkPrecheckResult(isDead = true, reason = "Deleted/expired page")
                }
                extractHostSpecificStreamUrl(body, current, jar)?.let { extracted ->
                    if (ConnectivityRepository.isPublicHttpUrl(extracted) &&
                        (isDirectMediaExtension(extracted) || "/hls/" in extracted.lowercase(Locale.US))
                    ) {
                        return@withContext LinkPrecheckResult(
                            isVerifiedAlive = true,
                            directMediaUrl = ConnectivityRepository.sanitizeUrl(extracted),
                            referer = current
                        )
                    }
                }
                return@withContext LinkPrecheckResult(isVerifiedAlive = true, referer = ref)
            }
            // 403/429/503 may be Cloudflare-protected rather than dead
            return@withContext LinkPrecheckResult(isVerifiedAlive = false)
        }
        LinkPrecheckResult(isVerifiedAlive = false)
    }

    fun unwrapRedirectUrlParams(rawUrl: String): String? {
        val lowRaw = rawUrl.lowercase(Locale.US)
        val pathLow = runCatching { URI.create(rawUrl.trim().replace(" ", "%20")).rawPath.orEmpty().lowercase(Locale.US) }.getOrDefault(lowRaw)
        val isSignedGateway = "download.isaidub" in lowRaw ||
            "isaidub" in lowRaw ||
            "fastbytes" in lowRaw ||
            "kollyview" in lowRaw ||
            "kollydown" in lowRaw ||
            "dubpage" in lowRaw ||
            "dubmv" in lowRaw ||
            "downloadkutty" in lowRaw ||
            "kuttyload" in lowRaw ||
            "swissupload" in lowRaw ||
            "apexfinancemortgageinsurancewealthcapital" in lowRaw ||
            "download.php" in pathLow ||
            "open.php" in pathLow ||
            "dlshr.php" in pathLow ||
            "dl.php" in pathLow
        if (isSignedGateway) return null
        fun tryExtractUrl(candidate: String): String? {
            var v = candidate.trim()
            repeat(2) {
                if ((v.startsWith("http://") || v.startsWith("https://")) && ConnectivityRepository.isPublicHttpUrl(v)) {
                    return v.replace(" ", "%20")
                }
                val decodedOnce = runCatching { URLDecoder.decode(v, "UTF-8").trim() }.getOrDefault(v)
                if (decodedOnce == v) return tryDecodeBase64Url(v)
                v = decodedOnce
            }
            return tryDecodeBase64Url(v)
        }
        runCatching {
            val uri = URI.create(rawUrl.trim().replace(" ", "%20"))
            val query = uri.rawQuery
            val keys = listOf("url", "link", "u", "go", "target", "dest", "destination", "redirect", "redirect_to", "r", "next", "to", "out", "data", "token", "s")
            if (!query.isNullOrEmpty()) {
                val map = LinkedHashMap<String, String>()
                for (pair in query.split('&')) {
                    val eq = pair.indexOf('=')
                    if (eq > 0) {
                        val k = URLDecoder.decode(pair.substring(0, eq), "UTF-8").lowercase(Locale.US)
                        val v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8").trim()
                        map[k] = v
                    }
                }
                for (key in keys) {
                    val v = map[key] ?: continue
                    tryExtractUrl(v)?.let { return it }
                }
            }
            val frag = uri.rawFragment?.trim().orEmpty()
            if (frag.isNotEmpty()) {
                if (frag.contains('=')) {
                    for (pair in frag.split('&')) {
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            tryExtractUrl(pair.substring(eq + 1))?.let { return it }
                        }
                    }
                } else {
                    tryExtractUrl(frag)?.let { return it }
                }
            }
        }
        return null
    }

    private fun tryDecodeBase64Url(raw: String): String? {
        val t = raw.trim()
        if (t.length !in 12..4096 || !Regex("^[A-Za-z0-9+/_=-]+$").matches(t)) return null
        return runCatching {
            var padded = t.replace('-', '+').replace('_', '/')
            while (padded.length % 4 != 0) padded += "="
            val str = String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8).trim()
            if ((str.startsWith("http://") || str.startsWith("https://")) && ConnectivityRepository.isPublicHttpUrl(str)) {
                str.replace(" ", "%20")
            } else null
        }.getOrNull()
    }

    private fun isBinaryMediaContentType(ct: String, disp: String, url: String): Boolean {
        val ctL = ct.lowercase(Locale.US)
        val cdL = disp.lowercase(Locale.US)
        return ctL.startsWith("video/") || ctL.startsWith("audio/") ||
            "x-matroska" in ctL || "mpegurl" in ctL || "dash+xml" in ctL ||
            ("application/octet-stream" in ctL && "text/" !in ctL) ||
            ("attachment" in cdL && "text/html" !in ctL) ||
            (VIDEO_EXT_RE.matcher(url).find() && "text/html" !in ctL && "xhtml" !in ctL)
    }

    private fun isDirectMediaExtension(url: String): Boolean {
        val path = url.lowercase(Locale.US).substringBefore('?')
        return path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".mkv") ||
            path.endsWith(".webm") || path.endsWith(".mp3") || path.endsWith(".flac") ||
            path.endsWith(".m4a") || path.endsWith(".mpd") || "pixeldrain.com/api/file/" in url.lowercase(Locale.US)
    }

    private fun getHostLabel(url: String): String =
        runCatching { URI.create(url).host?.replaceFirst(Regex("(?i)^www\\."), "") }.getOrNull() ?: "link"

    private fun resolveRelativeUrl(baseUrl: String, target: String): String? = runCatching {
        val clean = target.trim().replace(" ", "%20")
        if (clean.startsWith("http://") || clean.startsWith("https://")) clean
        else URI.create(baseUrl.trim().replace(" ", "%20")).resolve(clean).toString()
    }.getOrNull()

    private fun appendQueryParams(baseUrl: String, params: Map<String, String>): String {
        val sb = StringBuilder(baseUrl)
        var hasQ = '?' in baseUrl
        for ((k, v) in params) {
            sb.append(if (hasQ) '&' else '?')
            hasQ = true
            sb.append(encodeQuery(k)).append('=').append(encodeQuery(v))
        }
        return sb.toString()
    }

    private fun buildFormEncoded(params: Map<String, String>): String =
        params.entries.joinToString("&") { "${encodeQuery(it.key)}=${encodeQuery(it.value)}" }

    private fun encodeQuery(s: String): String = runCatching { URLEncoder.encode(s, "UTF-8") }.getOrDefault(s)

    private fun inferFilenameFromUrl(url: String): String = runCatching {
        val seg = URI.create(url).path?.substringAfterLast('/').orEmpty()
        val dec = URLDecoder.decode(seg, "UTF-8")
        if (VIDEO_EXT_RE.matcher(dec).find()) dec else ""
    }.getOrDefault("")

    private data class GoFileResult(
        val url: String,
        val filename: String,
        val sizeLabel: String,
        val cookie: String
    )

    private fun extractGoFileDirect(contentId: String): GoFileResult? {
        if (contentId.isBlank()) return null
        return runCatching {
            val accRaw = ConnectivityRepository.postJson("https://api.gofile.io/accounts", "{}", timeoutMs = 6000)
            val token = JSONObject(accRaw).optJSONObject("data")?.optString("token", "").orEmpty()
            if (token.isBlank()) return@runCatching null
            val contentRaw = ConnectivityRepository.getText(
                "https://api.gofile.io/contents/$contentId?wt=4fd6sg89d7s6",
                mapOf("Authorization" to "Bearer $token"),
                timeoutMs = 7000
            )
            val children = JSONObject(contentRaw).optJSONObject("data")?.optJSONObject("children") ?: return@runCatching null
            val keys = children.names() ?: return@runCatching null
            var bestUrl = ""
            var bestName = ""
            var bestSize = 0L
            for (i in 0 until keys.length()) {
                val item = children.optJSONObject(keys.optString(i)) ?: continue
                val link = item.optString("link", "").trim()
                val name = item.optString("name", "").trim()
                val size = item.optLong("size", 0L)
                if (link.startsWith("http") && (bestUrl.isEmpty() || size > bestSize)) {
                    bestUrl = link
                    bestName = name
                    bestSize = size
                }
            }
            if (bestUrl.isBlank()) return@runCatching null
            val szLabel = if (bestSize >= 1024L * 1024L * 1024L) {
                String.format(Locale.US, "%.2f GB", bestSize / (1024.0 * 1024.0 * 1024.0))
            } else if (bestSize > 0L) {
                "${maxOf(1L, bestSize / (1024L * 1024L))} MB"
            } else ""
            GoFileResult(bestUrl, bestName, szLabel, "accountToken=$token")
        }.getOrNull()
    }

    private fun resolvePixeldrainListFirstFile(listId: String): String? {
        if (listId.isBlank()) return null
        return runCatching {
            val raw = ConnectivityRepository.getText("https://pixeldrain.com/api/list/$listId", timeoutMs = 6000)
            val files = JSONObject(raw).optJSONArray("files") ?: return@runCatching null
            var bestId: String? = null
            var bestSize = -1L
            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val id = f.optString("id", "")
                val mime = f.optString("mime_type", "")
                val size = f.optLong("size", 0L)
                if (id.isNotBlank() && (mime.startsWith("video/") || bestId == null) && size > bestSize) {
                    bestId = id
                    bestSize = size
                }
            }
            bestId
        }.getOrNull()
    }

    private fun extractFilenameFromDisposition(disp: String): String {
        if (disp.isBlank()) return ""
        val m = Pattern.compile("filename\\s*=\\s*[\"']?([^\"';\\r\\n]+)[\"']?", Pattern.CASE_INSENSITIVE).matcher(disp)
        return if (m.find()) m.group(1)?.trim().orEmpty() else ""
    }
}
