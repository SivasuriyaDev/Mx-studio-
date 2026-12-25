package com.mxstudio.player.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.http.SslError
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern

data class WebViewPageResult(
    val finalUrl: String,
    val html: String,
    val cookie: String?,
    val userAgent: String
)

data class WebViewMediaResult(
    val mediaUrl: String,
    val referer: String,
    val cookie: String?,
    val userAgent: String
)

object WebViewStreamResolver {

    // Serialize headless WebView sessions and reuse one pooled WebView instance so Chromium's
    // renderer process is NOT repeatedly spawned and SIGKILL'd (which triggers
    // aw_browser_terminator.cc "Renderer process crash detected (code -1)" storms on emulators).
    private val webViewMutex = Mutex()
    private val sessionSeq = AtomicLong(0L)

    @Volatile
    private var pooledWebView: WebView? = null

    @Volatile
    private var activeHandler: SessionHandler? = null

    // Circuit-breaker & host-level memoization to prevent rapid retry storms.
    private const val MIN_SESSION_GAP_MS = 250L
    private const val CRASH_WINDOW_MS = 180_000L
    private const val HOST_FAILURE_COOLDOWN_MS = 60_000L

    private val hostCooldownUntilMs = ConcurrentHashMap<String, Long>()

    @Volatile
    private var consecutiveCrashCount: Int = 0

    @Volatile
    private var lastCrashAtMs: Long = 0L

    @Volatile
    private var cooldownUntilMs: Long = 0L

    @Volatile
    private var lastSessionEndedAtMs: Long = 0L

    private val MEDIA_URL_RE = Pattern.compile(
        "\\.(?:mp4|mkv|m3u8|mpd|webm|m4v|mov|ts)(?:[?#]|$)|/hls/|master\\.txt|videoplayback|pixeldrain\\.(?:com|dev)/api/file/|drive\\.usercontent\\.google\\.com/download|gofile\\.io/download/|workers\\.dev/|r2\\.dev/",
        Pattern.CASE_INSENSITIVE
    )
    private val NOISE_URL_RE = Pattern.compile(
        "\\.(?:css|png|jpg|jpeg|gif|webp|svg|woff2?|ttf|ico)(?:[?#]|$)|googlesyndication|doubleclick|google-analytics|googletagmanager|facebook\\.net|adservice|popads|onclickalgo|yandex\\.ru|mc\\.yandex",
        Pattern.CASE_INSENSITIVE
    )
    private val JS_OR_CHUNK_RE = Pattern.compile(
        "\\.(?:js|ts|m4s|aac|vtt|srt)(?:[?#]|$)",
        Pattern.CASE_INSENSITIVE
    )

    private interface SessionHandler {
        val sessionId: Long
        val deadOrCancelled: AtomicBoolean
        fun onIntercept(request: WebResourceRequest?): WebResourceResponse?
        fun onPageFinished(finishedUrl: String?)
        fun onMainFrameError()
        fun onRenderGone()
    }

    fun isInCooldown(): Boolean = System.currentTimeMillis() < cooldownUntilMs

    private fun extractHostKey(url: String): String =
        runCatching { URI.create(url).host?.lowercase(Locale.US).orEmpty() }.getOrDefault("")

    private fun isHostInCooldown(url: String): Boolean {
        val host = extractHostKey(url)
        if (host.isEmpty()) return false
        val until = hostCooldownUntilMs[host] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun markHostFailure(url: String) {
        val host = extractHostKey(url)
        if (host.isNotEmpty()) {
            hostCooldownUntilMs[host] = System.currentTimeMillis() + HOST_FAILURE_COOLDOWN_MS
        }
    }

    private fun clearHostFailure(url: String) {
        val host = extractHostKey(url)
        if (host.isNotEmpty()) {
            hostCooldownUntilMs.remove(host)
        }
    }

    private fun recordRendererCrash() {
        val now = System.currentTimeMillis()
        consecutiveCrashCount = if (now - lastCrashAtMs <= CRASH_WINDOW_MS) {
            consecutiveCrashCount + 1
        } else {
            1
        }
        lastCrashAtMs = now
        val backoffMs = when {
            consecutiveCrashCount >= 3 -> 600_000L
            consecutiveCrashCount == 2 -> 180_000L
            else -> 60_000L
        }
        cooldownUntilMs = maxOf(cooldownUntilMs, now + backoffMs)
    }

    private fun recordCleanSession() {
        consecutiveCrashCount = 0
        cooldownUntilMs = 0L
    }

    private fun emptyWebResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun isWebViewProviderAvailable(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage() != null }.getOrDefault(false)
        } else {
            true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun obtainPooledWebView(
        context: Context,
        allowMediaAutoplay: Boolean
    ): WebView? {
        if (!isWebViewProviderAvailable()) return null
        val existing = pooledWebView
        if (existing != null) {
            runCatching {
                existing.settings.mediaPlaybackRequiresUserGesture = !allowMediaAutoplay
                existing.onResume()
            }.onFailure {
                destroyDeadPooledWebView(existing)
                return null
            }
            return existing
        }

        return runCatching {
            runCatching { CookieManager.getInstance().setAcceptCookie(true) }
            WebView(context.applicationContext).apply {
                // Use software layer for the off-screen headless resolver so Chromium does not
                // allocate an unattached GL surface on software/emulator renderers.
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                    }
                }
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.mediaPlaybackRequiresUserGesture = !allowMediaAutoplay
                settings.loadsImagesAutomatically = false
                settings.blockNetworkImage = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    settings.safeBrowsingEnabled = false
                }
                settings.userAgentString = ConnectivityRepository.DESKTOP_BROWSER_UA
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val handler = activeHandler ?: return emptyWebResponse()
                        if (handler.deadOrCancelled.get()) return emptyWebResponse()
                        val reqUrl = request?.url?.toString().orEmpty()
                        if (reqUrl == "about:blank") return null
                        if (!ConnectivityRepository.isPublicHttpUrl(reqUrl)) {
                            return emptyWebResponse()
                        }
                        if (NOISE_URL_RE.matcher(reqUrl).find()) {
                            return emptyWebResponse()
                        }
                        return handler.onIntercept(request) ?: super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        if (finishedUrl == "about:blank") return
                        val handler = activeHandler ?: return
                        if (!handler.deadOrCancelled.get()) {
                            handler.onPageFinished(finishedUrl)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            val handler = activeHandler ?: return
                            if (!handler.deadOrCancelled.get()) {
                                handler.onMainFrameError()
                            }
                        }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val u = request?.url?.toString().orEmpty()
                        return u != "about:blank" && !ConnectivityRepository.isPublicHttpUrl(u)
                    }

                    override fun onReceivedSslError(
                        view: WebView?,
                        handler: SslErrorHandler?,
                        error: SslError?
                    ) {
                        handler?.cancel()
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        val handler = activeHandler
                        activeHandler = null
                        recordRendererCrash()
                        handler?.onRenderGone()
                        destroyDeadPooledWebView(view)
                        return true
                    }
                }
            }.also {
                pooledWebView = it
            }
        }.getOrNull()
    }

    private fun parkPooledWebView(webView: WebView?) {
        activeHandler = null
        if (webView != null && webView === pooledWebView) {
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.onPause()
            }
        }
        lastSessionEndedAtMs = System.currentTimeMillis()
    }

    private fun destroyDeadPooledWebView(webView: WebView?) {
        activeHandler = null
        if (webView != null && webView === pooledWebView) {
            pooledWebView = null
        } else if (pooledWebView != null && webView == null) {
            pooledWebView = null
        }
        if (webView != null) {
            // Per Android docs: after onRenderProcessGone, only detach & destroy once.
            runCatching {
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.destroy()
            }
        }
        lastSessionEndedAtMs = System.currentTimeMillis()
    }

    @SuppressLint("SetJavaScriptEnabled", "NewApi")
    suspend fun fetchRenderedHtml(
        context: Context,
        url: String,
        referer: String? = null,
        timeoutMs: Long = 10_000L
    ): WebViewPageResult? {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return null
        if (isInCooldown() || isHostInCooldown(url)) return null
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_500L) {
            webViewMutex.withLock {
                if (isInCooldown() || isHostInCooldown(safeUrl)) return@withLock null
                val sinceLast = System.currentTimeMillis() - lastSessionEndedAtMs
                if (sinceLast in 0 until MIN_SESSION_GAP_MS) {
                    delay(MIN_SESSION_GAP_MS - sinceLast)
                }
                if (isInCooldown()) return@withLock null

                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewPageResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        val deadOrCancelled = AtomicBoolean(false)
                        val pageFinished = CompletableDeferred<String>()
                        val sid = sessionSeq.incrementAndGet()
                        var wv: WebView? = null
                        val handler = object : SessionHandler {
                            override val sessionId: Long = sid
                            override val deadOrCancelled: AtomicBoolean = deadOrCancelled
                            override fun onIntercept(request: WebResourceRequest?): WebResourceResponse? = null
                            override fun onPageFinished(finishedUrl: String?) {
                                if (!pageFinished.isCompleted) {
                                    pageFinished.complete(finishedUrl ?: safeUrl)
                                }
                            }
                            override fun onMainFrameError() {
                                if (!pageFinished.isCompleted) pageFinished.complete("")
                                if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                            }
                            override fun onRenderGone() {
                                deadOrCancelled.set(true)
                                if (!pageFinished.isCompleted) pageFinished.complete("")
                                if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                            }
                        }

                        try {
                            wv = obtainPooledWebView(context, allowMediaAutoplay = false)
                            if (wv == null) {
                                markHostFailure(safeUrl)
                                resultDeferred.complete(null)
                                return@withContext
                            }
                            val ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA
                            activeHandler = handler

                            val hdrs = if (!referer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(referer)) {
                                mapOf("Referer" to ConnectivityRepository.sanitizeUrl(referer))
                            } else emptyMap()
                            wv.loadUrl(safeUrl, hdrs)

                            val finished = pageFinished.await()
                            if (finished.isEmpty() || deadOrCancelled.get() || resultDeferred.isCompleted) {
                                if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                                return@withContext
                            }

                            val deadline = System.currentTimeMillis() + (timeoutMs - 1800L).coerceAtLeast(2500L)
                            var spaPolls = 0
                            while (!deadOrCancelled.get() && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                val rawJson = evaluateJsSuspend(
                                    wv,
                                    "(function(){return JSON.stringify({url:location.href,html:document.documentElement?document.documentElement.outerHTML:''});})();",
                                    deadOrCancelled
                                )
                                if (deadOrCancelled.get()) break
                                val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
                                val html = parsed?.optString("html", "").orEmpty()
                                val finalUrl = parsed?.optString("url", safeUrl).orEmpty().ifBlank { safeUrl }
                                val low = html.lowercase(Locale.US)
                                val isCfChallenge = ("just a moment" in low || "checking your browser" in low || "cf-browser-verification" in low || "enable javascript and cookies" in low) && html.length < 45_000
                                val looksLikeSpaLoading = spaPolls < 2 && html.length < 2400 && ("loading" in low || "skeleton" in low) && !("forums/topic" in low || ".m3u8" in low || ".mp4" in low)
                                if (html.length > 350 && !isCfChallenge && !looksLikeSpaLoading) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val mergedCookie = ConnectivityRepository.getMergedCookieHeader(finalUrl, safeUrl)
                                        ?: runCatching { CookieManager.getInstance().getCookie(finalUrl) }.getOrNull()
                                    mergedCookie?.let { ConnectivityRepository.seedCookieHeader(finalUrl, it) }
                                    clearHostFailure(safeUrl)
                                    recordCleanSession()
                                    resultDeferred.complete(WebViewPageResult(finalUrl, html, mergedCookie?.takeIf { it.isNotBlank() }, ua))
                                    break
                                }
                                spaPolls++
                                delay(650L)
                            }
                            if (!resultDeferred.isCompleted) {
                                markHostFailure(safeUrl)
                                resultDeferred.complete(null)
                            }
                        } catch (_: Throwable) {
                            markHostFailure(safeUrl)
                            if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                        } finally {
                            deadOrCancelled.set(true)
                            withContext(NonCancellable) {
                                if (wv != null && wv === pooledWebView) {
                                    parkPooledWebView(wv)
                                } else {
                                    activeHandler = null
                                }
                            }
                        }
                    }
                    resultDeferred.await()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "NewApi")
    suspend fun interceptPlayableMedia(
        context: Context,
        url: String,
        referer: String? = null,
        timeoutMs: Long = 11_000L
    ): WebViewMediaResult? {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return null
        if (isInCooldown() || isHostInCooldown(url)) return null
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_500L) {
            webViewMutex.withLock {
                if (isInCooldown() || isHostInCooldown(safeUrl)) return@withLock null
                val sinceLast = System.currentTimeMillis() - lastSessionEndedAtMs
                if (sinceLast in 0 until MIN_SESSION_GAP_MS) {
                    delay(MIN_SESSION_GAP_MS - sinceLast)
                }
                if (isInCooldown()) return@withLock null

                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewMediaResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        val deadOrCancelled = AtomicBoolean(false)
                        val sid = sessionSeq.incrementAndGet()
                        var wv: WebView? = null
                        var ua = ConnectivityRepository.DESKTOP_BROWSER_UA

                        val handler = object : SessionHandler {
                            override val sessionId: Long = sid
                            override val deadOrCancelled: AtomicBoolean = deadOrCancelled
                            override fun onIntercept(request: WebResourceRequest?): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                val lowReq = reqUrl.lowercase(Locale.US)
                                val isJsOrChunk = JS_OR_CHUNK_RE.matcher(lowReq).find() && "/hls/" !in lowReq && ".m3u8" !in lowReq
                                if (!isJsOrChunk && MEDIA_URL_RE.matcher(reqUrl).find() && !resultDeferred.isCompleted) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val reqRef = request?.requestHeaders?.get("Referer") ?: safeUrl
                                    val cookies = ConnectivityRepository.getMergedCookieHeader(reqUrl, reqRef, safeUrl)
                                        ?: runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                                    cookies?.let { ConnectivityRepository.seedCookieHeader(reqUrl, it) }
                                    clearHostFailure(safeUrl)
                                    recordCleanSession()
                                    resultDeferred.complete(
                                        WebViewMediaResult(
                                            mediaUrl = reqUrl,
                                            referer = reqRef,
                                            cookie = cookies?.takeIf { it.isNotBlank() },
                                            userAgent = ua
                                        )
                                    )
                                }
                                return null
                            }
                            override fun onPageFinished(finishedUrl: String?) = Unit
                            override fun onMainFrameError() {
                                if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                            }
                            override fun onRenderGone() {
                                deadOrCancelled.set(true)
                                if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                            }
                        }

                        try {
                            wv = obtainPooledWebView(context, allowMediaAutoplay = true)
                            if (wv == null) {
                                markHostFailure(safeUrl)
                                resultDeferred.complete(null)
                                return@withContext
                            }
                            ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA
                            activeHandler = handler

                            val hdrs = if (!referer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(referer)) {
                                mapOf("Referer" to ConnectivityRepository.sanitizeUrl(referer))
                            } else emptyMap()
                            wv.loadUrl(safeUrl, hdrs)

                            val deadline = System.currentTimeMillis() + (timeoutMs - 1000L).coerceAtLeast(2500L)
                            while (!deadOrCancelled.get() && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                delay(700L)
                                if (deadOrCancelled.get() || resultDeferred.isCompleted) break
                                val probeJson = evaluateJsSuspend(
                                    wv,
                                    """
                                    (function(){
                                      var v = document.querySelector('video[src], video source[src]');
                                      if (v && v.src && /^https?:/i.test(v.src)) return JSON.stringify({media:v.src, cur:location.href});
                                      if (window.jwplayer) {
                                        try {
                                          var jw = jwplayer();
                                          var item = jw && jw.getPlaylistItem && jw.getPlaylistItem();
                                          if (item && item.file) return JSON.stringify({media:item.file, cur:location.href});
                                          if (item && item.sources && item.sources.length && item.sources[0].file) return JSON.stringify({media:item.sources[0].file, cur:location.href});
                                        } catch(e) {}
                                      }
                                      var entries = (window.performance && performance.getEntriesByType) ? performance.getEntriesByType('resource') : [];
                                      for (var j = entries.length - 1; j >= 0; j--) {
                                        var ru = entries[j].name || '';
                                        if (/(\.m3u8|\.mp4|\.mkv|\.mpd|\/hls\/|master\.txt)/i.test(ru) && !/\.(js|css|png|jpg|jpeg|webp|svg|woff)/i.test(ru)) {
                                          return JSON.stringify({media:ru, cur:location.href});
                                        }
                                      }
                                      var dl = document.querySelector('a#downloadButton[href], a[href*="pixeldrain"], a[href*="drive.usercontent"], a[href*="workers.dev"], a[href*="r2.dev"], a[href*=".mp4"], a[href*=".m3u8"], a[href*=".mkv"]');
                                      if (dl && dl.href && /^https?:/i.test(dl.href)) return JSON.stringify({media:dl.href, cur:location.href});
                                      if (!window.__mxClicked) {
                                        var playBtn = document.querySelector('.vjs-big-play-button, .jw-display-icon-container, button[aria-label*="play" i], .plyr__control--overlaid');
                                        if (playBtn) { window.__mxClicked = true; playBtn.click(); return JSON.stringify({media:'', cur:location.href}); }
                                        var btns = Array.from(document.querySelectorAll('a,button'));
                                        for (var i=0;i<btns.length;i++) {
                                          var t = (btns[i].innerText || btns[i].value || '').toLowerCase();
                                          if (/(instant|direct|generate|get link|download now|continue|cloud download|fsl|10gbps|server 1|watch now|play now|stream)/i.test(t) && btns[i].offsetParent !== null) {
                                            window.__mxClicked = true;
                                            btns[i].click();
                                            break;
                                          }
                                        }
                                      }
                                      return JSON.stringify({media:'', cur:location.href});
                                    })();
                                    """.trimIndent(),
                                    deadOrCancelled
                                )
                                if (deadOrCancelled.get()) break
                                val obj = runCatching { JSONObject(probeJson) }.getOrNull()
                                val rawFound = obj?.optString("media", "").orEmpty()
                                val cur = obj?.optString("cur", safeUrl).orEmpty().ifBlank { safeUrl }
                                val found = if (rawFound.startsWith("http", true)) rawFound else if (rawFound.startsWith("/") || rawFound.startsWith("//")) {
                                    runCatching { URI.create(cur).resolve(rawFound).toString() }.getOrDefault("")
                                } else ""
                                if (found.startsWith("http", true) && ConnectivityRepository.isPublicHttpUrl(found) && !NOISE_URL_RE.matcher(found).find()) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val cookies = ConnectivityRepository.getMergedCookieHeader(found, cur, safeUrl)
                                        ?: runCatching { CookieManager.getInstance().getCookie(found) }.getOrNull()
                                    cookies?.let { ConnectivityRepository.seedCookieHeader(found, it) }
                                    clearHostFailure(safeUrl)
                                    recordCleanSession()
                                    resultDeferred.complete(
                                        WebViewMediaResult(
                                            mediaUrl = found,
                                            referer = cur,
                                            cookie = cookies?.takeIf { it.isNotBlank() },
                                            userAgent = ua
                                        )
                                    )
                                    break
                                }
                            }
                            if (!resultDeferred.isCompleted) {
                                markHostFailure(safeUrl)
                                resultDeferred.complete(null)
                            }
                        } catch (_: Throwable) {
                            markHostFailure(safeUrl)
                            if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                        } finally {
                            deadOrCancelled.set(true)
                            withContext(NonCancellable) {
                                if (wv != null && wv === pooledWebView) {
                                    parkPooledWebView(wv)
                                } else {
                                    activeHandler = null
                                }
                            }
                        }
                    }
                    resultDeferred.await()
                }
            }
        }
    }

    private suspend fun evaluateJsSuspend(
        webView: WebView,
        script: String,
        deadOrCancelled: AtomicBoolean
    ): String {
        if (deadOrCancelled.get() || webView !== pooledWebView) return ""
        val done = CompletableDeferred<String>()
        runCatching {
            webView.evaluateJavascript(script) { raw ->
                val cleaned = if (raw == null || raw == "null") {
                    ""
                } else if (raw.startsWith("\"") && raw.endsWith("\"") && raw.length >= 2) {
                    runCatching { JSONObject("{\"v\":$raw}").optString("v", "") }.getOrDefault("")
                } else {
                    raw
                }
                if (!done.isCompleted) done.complete(cleaned)
            }
        }.onFailure {
            if (!done.isCompleted) done.complete("")
        }
        val deadline = System.currentTimeMillis() + 1800L
        while (!done.isCompleted && !deadOrCancelled.get() && System.currentTimeMillis() < deadline) {
            delay(50L)
        }
        return if (done.isCompleted && !deadOrCancelled.get()) done.getCompleted() else ""
    }
}
