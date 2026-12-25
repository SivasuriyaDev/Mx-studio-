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
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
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

    // Serialize headless WebView sessions so concurrent scraper tasks never exhaust Chromium's renderer
    private val webViewMutex = Mutex()

    // Circuit-breaker & process-exit pacing to prevent aw_browser_terminator renderer crash storms
    private const val MIN_SESSION_GAP_MS = 350L
    private const val CRASH_WINDOW_MS = 120_000L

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

    fun isInCooldown(): Boolean = System.currentTimeMillis() < cooldownUntilMs

    private fun recordRendererCrash() {
        val now = System.currentTimeMillis()
        consecutiveCrashCount = if (now - lastCrashAtMs <= CRASH_WINDOW_MS) {
            consecutiveCrashCount + 1
        } else {
            1
        }
        lastCrashAtMs = now
        val backoffMs = when {
            consecutiveCrashCount >= 3 -> 180_000L
            consecutiveCrashCount == 2 -> 60_000L
            else -> 15_000L
        }
        cooldownUntilMs = maxOf(cooldownUntilMs, now + backoffMs)
    }

    private fun recordCleanSession() {
        consecutiveCrashCount = 0
        cooldownUntilMs = 0L
    }

    private fun emptyWebResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun createConfiguredWebView(
        context: Context,
        allowMediaAutoplay: Boolean
    ): WebView {
        runCatching { CookieManager.getInstance().setAcceptCookie(true) }
        return WebView(context.applicationContext).apply {
            runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                }
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = false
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
            // Give Chromium a valid viewport size instead of a 0x0 unmeasured off-screen surface
            measure(
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 1280, 720)
        }
    }

    private fun destroyLiveWebView(webView: WebView?, destroyedFlag: AtomicBoolean) {
        if (webView == null || !destroyedFlag.compareAndSet(false, true)) return
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.onPause()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeAllViews()
            webView.destroy()
        }
        lastSessionEndedAtMs = System.currentTimeMillis()
    }

    private fun destroyDeadWebView(webView: WebView?, destroyedFlag: AtomicBoolean) {
        if (webView == null || !destroyedFlag.compareAndSet(false, true)) return
        // Per Android docs: once onRenderProcessGone fires, only detach & destroy once; do not invoke stopLoading/onPause.
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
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
        if (isInCooldown()) return null
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_500L) {
            webViewMutex.withLock {
                if (isInCooldown()) return@withLock null
                val sinceLast = System.currentTimeMillis() - lastSessionEndedAtMs
                if (sinceLast in 0 until MIN_SESSION_GAP_MS) {
                    delay(MIN_SESSION_GAP_MS - sinceLast)
                }
                if (isInCooldown()) return@withLock null

                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewPageResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        var webView: WebView? = null
                        val destroyedFlag = AtomicBoolean(false)
                        val rendererDeadFlag = AtomicBoolean(false)
                        val pageFinished = CompletableDeferred<String>()
                        try {
                            val wv = createConfiguredWebView(context, allowMediaAutoplay = false)
                            webView = wv
                            val ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA

                            wv.webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    if (rendererDeadFlag.get()) return emptyWebResponse()
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (!ConnectivityRepository.isPublicHttpUrl(reqUrl)) {
                                        return emptyWebResponse()
                                    }
                                    if (NOISE_URL_RE.matcher(reqUrl).find()) {
                                        return emptyWebResponse()
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                                    if (!pageFinished.isCompleted) {
                                        pageFinished.complete(finishedUrl ?: safeUrl)
                                    }
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val u = request?.url?.toString().orEmpty()
                                    return !ConnectivityRepository.isPublicHttpUrl(u)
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
                                    rendererDeadFlag.set(true)
                                    recordRendererCrash()
                                    if (!pageFinished.isCompleted) pageFinished.complete(safeUrl)
                                    if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                                    destroyDeadWebView(view, destroyedFlag)
                                    webView = null
                                    return true
                                }
                            }

                            val hdrs = if (!referer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(referer)) {
                                mapOf("Referer" to ConnectivityRepository.sanitizeUrl(referer))
                            } else emptyMap()
                            wv.loadUrl(safeUrl, hdrs)

                            pageFinished.await()
                            val deadline = System.currentTimeMillis() + (timeoutMs - 1800L).coerceAtLeast(2500L)
                            var spaPolls = 0
                            while (!rendererDeadFlag.get() && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                val rawJson = evaluateJsSuspend(
                                    wv,
                                    "(function(){return JSON.stringify({url:location.href,html:document.documentElement?document.documentElement.outerHTML:''});})();",
                                    rendererDeadFlag
                                )
                                if (rendererDeadFlag.get()) break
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
                                    recordCleanSession()
                                    resultDeferred.complete(WebViewPageResult(finalUrl, html, mergedCookie?.takeIf { it.isNotBlank() }, ua))
                                    break
                                }
                                spaPolls++
                                delay(650L)
                            }
                            if (!rendererDeadFlag.get() && resultDeferred.isCompleted) {
                                recordCleanSession()
                            }
                            if (!resultDeferred.isCompleted) {
                                resultDeferred.complete(null)
                            }
                        } catch (_: Throwable) {
                            if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                        } finally {
                            withContext(NonCancellable) {
                                val wvRef = webView
                                webView = null
                                if (rendererDeadFlag.get()) {
                                    destroyDeadWebView(wvRef, destroyedFlag)
                                } else {
                                    destroyLiveWebView(wvRef, destroyedFlag)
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
        if (isInCooldown()) return null
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_500L) {
            webViewMutex.withLock {
                if (isInCooldown()) return@withLock null
                val sinceLast = System.currentTimeMillis() - lastSessionEndedAtMs
                if (sinceLast in 0 until MIN_SESSION_GAP_MS) {
                    delay(MIN_SESSION_GAP_MS - sinceLast)
                }
                if (isInCooldown()) return@withLock null

                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewMediaResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        var webView: WebView? = null
                        val destroyedFlag = AtomicBoolean(false)
                        val rendererDeadFlag = AtomicBoolean(false)
                        try {
                            val wv = createConfiguredWebView(context, allowMediaAutoplay = true)
                            webView = wv
                            val ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA

                            wv.webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    if (rendererDeadFlag.get()) return emptyWebResponse()
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (!ConnectivityRepository.isPublicHttpUrl(reqUrl)) {
                                        return emptyWebResponse()
                                    }
                                    if (NOISE_URL_RE.matcher(reqUrl).find()) {
                                        return emptyWebResponse()
                                    }
                                    val lowReq = reqUrl.lowercase(Locale.US)
                                    val isJsOrChunk = JS_OR_CHUNK_RE.matcher(lowReq).find() && "/hls/" !in lowReq && ".m3u8" !in lowReq
                                    if (!isJsOrChunk && MEDIA_URL_RE.matcher(reqUrl).find()) {
                                        if (!resultDeferred.isCompleted) {
                                            runCatching { CookieManager.getInstance().flush() }
                                            val reqRef = request?.requestHeaders?.get("Referer") ?: view?.url ?: safeUrl
                                            val cookies = ConnectivityRepository.getMergedCookieHeader(reqUrl, reqRef, safeUrl)
                                                ?: runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
                                            cookies?.let { ConnectivityRepository.seedCookieHeader(reqUrl, it) }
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
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val u = request?.url?.toString().orEmpty()
                                    return !ConnectivityRepository.isPublicHttpUrl(u)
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
                                    rendererDeadFlag.set(true)
                                    recordRendererCrash()
                                    if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                                    destroyDeadWebView(view, destroyedFlag)
                                    webView = null
                                    return true
                                }
                            }

                            val hdrs = if (!referer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(referer)) {
                                mapOf("Referer" to ConnectivityRepository.sanitizeUrl(referer))
                            } else emptyMap()
                            wv.loadUrl(safeUrl, hdrs)

                            val deadline = System.currentTimeMillis() + (timeoutMs - 1000L).coerceAtLeast(2500L)
                            while (!rendererDeadFlag.get() && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                delay(700L)
                                if (rendererDeadFlag.get() || resultDeferred.isCompleted) break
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
                                    rendererDeadFlag
                                )
                                if (rendererDeadFlag.get()) break
                                val obj = runCatching { JSONObject(probeJson) }.getOrNull()
                                val rawFound = obj?.optString("media", "").orEmpty()
                                val cur = obj?.optString("cur", safeUrl).orEmpty().ifBlank { safeUrl }
                                val found = if (rawFound.startsWith("http", true)) rawFound else if (rawFound.startsWith("/") || rawFound.startsWith("//")) {
                                    runCatching { java.net.URI.create(cur).resolve(rawFound).toString() }.getOrDefault("")
                                } else ""
                                if (found.startsWith("http", true) && ConnectivityRepository.isPublicHttpUrl(found) && !NOISE_URL_RE.matcher(found).find()) {
                                    runCatching { CookieManager.getInstance().flush() }
                                    val cookies = ConnectivityRepository.getMergedCookieHeader(found, cur, safeUrl)
                                        ?: runCatching { CookieManager.getInstance().getCookie(found) }.getOrNull()
                                    cookies?.let { ConnectivityRepository.seedCookieHeader(found, it) }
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
                                resultDeferred.complete(null)
                            }
                        } catch (_: Throwable) {
                            if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                        } finally {
                            withContext(NonCancellable) {
                                val wvRef = webView
                                webView = null
                                if (rendererDeadFlag.get()) {
                                    destroyDeadWebView(wvRef, destroyedFlag)
                                } else {
                                    destroyLiveWebView(wvRef, destroyedFlag)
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
        rendererDeadFlag: AtomicBoolean
    ): String {
        if (rendererDeadFlag.get()) return ""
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
        while (!done.isCompleted && !rendererDeadFlag.get() && System.currentTimeMillis() < deadline) {
            delay(50L)
        }
        return if (done.isCompleted && !rendererDeadFlag.get()) done.getCompleted() else ""
    }
}
