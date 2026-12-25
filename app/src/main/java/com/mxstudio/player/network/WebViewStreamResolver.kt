package com.mxstudio.player.network

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale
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

    private val MEDIA_URL_RE = Pattern.compile(
        "\\.(?:mp4|mkv|m3u8|mpd|webm|m4v|mov|ts)(?:[?#]|$)|videoplayback|pixeldrain\\.(?:com|dev)/api/file/|drive\\.usercontent\\.google\\.com/download|gofile\\.io/download/|workers\\.dev/|r2\\.dev/",
        Pattern.CASE_INSENSITIVE
    )
    private val NOISE_URL_RE = Pattern.compile(
        "\\.(?:css|png|jpg|jpeg|gif|webp|svg|woff2?|ttf|ico)(?:[?#]|$)|googlesyndication|doubleclick|google-analytics|googletagmanager|facebook\\.net|adservice|popads|onclickalgo|yandex\\.ru|mc\\.yandex",
        Pattern.CASE_INSENSITIVE
    )

    private fun emptyWebResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun destroySafely(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.onPause()
            webView.removeAllViews()
            webView.destroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "NewApi")
    suspend fun fetchRenderedHtml(
        context: Context,
        url: String,
        referer: String? = null,
        timeoutMs: Long = 10_000L
    ): WebViewPageResult? {
        if (!ConnectivityRepository.isPublicHttpUrl(url)) return null
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_000L) {
            webViewMutex.withLock {
                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewPageResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        var webView: WebView? = null
                        var rendererDead = false
                        try {
                            CookieManager.getInstance().setAcceptCookie(true)
                            val wv = WebView(context.applicationContext).apply {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.loadsImagesAutomatically = false
                                settings.blockNetworkImage = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.userAgentString = ConnectivityRepository.DESKTOP_BROWSER_UA
                            }
                            webView = wv
                            val ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA
                            val pageFinished = CompletableDeferred<String>()

                            wv.webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (reqUrl.startsWith("http", true) && NOISE_URL_RE.matcher(reqUrl).find()) {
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
                                    return !u.startsWith("http://", true) && !u.startsWith("https://", true)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        detail?.didCrash()
                                    }
                                    rendererDead = true
                                    if (!pageFinished.isCompleted) pageFinished.complete(safeUrl)
                                    if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                                    destroySafely(view)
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
                            while (!rendererDead && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                val rawJson = evaluateJsSuspend(
                                    wv,
                                    "(function(){return JSON.stringify({url:location.href,html:document.documentElement?document.documentElement.outerHTML:''});})();"
                                )
                                if (rendererDead) break
                                val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
                                val html = parsed?.optString("html", "").orEmpty()
                                val finalUrl = parsed?.optString("url", safeUrl).orEmpty().ifBlank { safeUrl }
                                val low = html.lowercase(Locale.US)
                                val isCfChallenge = ("just a moment" in low || "checking your browser" in low || "cf-browser-verification" in low) && html.length < 40_000
                                if (html.length > 350 && !isCfChallenge) {
                                    val cookies = runCatching { CookieManager.getInstance().getCookie(finalUrl) }.getOrNull()
                                    resultDeferred.complete(WebViewPageResult(finalUrl, html, cookies?.takeIf { it.isNotBlank() }, ua))
                                    break
                                }
                                delay(650L)
                            }
                            if (!resultDeferred.isCompleted) {
                                resultDeferred.complete(null)
                            }
                        } catch (_: Throwable) {
                            if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                        } finally {
                            destroySafely(webView)
                            webView = null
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
        val safeUrl = ConnectivityRepository.sanitizeUrl(url)

        return withTimeoutOrNull(timeoutMs + 3_000L) {
            webViewMutex.withLock {
                withTimeoutOrNull(timeoutMs) {
                    val resultDeferred = CompletableDeferred<WebViewMediaResult?>()
                    withContext(Dispatchers.Main.immediate) {
                        var webView: WebView? = null
                        var rendererDead = false
                        try {
                            CookieManager.getInstance().setAcceptCookie(true)
                            val wv = WebView(context.applicationContext).apply {
                                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.loadsImagesAutomatically = false
                                settings.blockNetworkImage = true
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                settings.userAgentString = ConnectivityRepository.DESKTOP_BROWSER_UA
                            }
                            webView = wv
                            val ua = wv.settings.userAgentString ?: ConnectivityRepository.DESKTOP_BROWSER_UA

                            wv.webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString().orEmpty()
                                    if (reqUrl.startsWith("http", true) && NOISE_URL_RE.matcher(reqUrl).find()) {
                                        return emptyWebResponse()
                                    }
                                    if (reqUrl.startsWith("http", true) && MEDIA_URL_RE.matcher(reqUrl).find()) {
                                        if (!resultDeferred.isCompleted && ConnectivityRepository.isPublicHttpUrl(reqUrl)) {
                                            val reqRef = request?.requestHeaders?.get("Referer") ?: view?.url ?: safeUrl
                                            val cookies = runCatching { CookieManager.getInstance().getCookie(reqUrl) }.getOrNull()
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
                                    return !u.startsWith("http://", true) && !u.startsWith("https://", true)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    rendererDead = true
                                    if (!resultDeferred.isCompleted) resultDeferred.complete(null)
                                    destroySafely(view)
                                    webView = null
                                    return true
                                }
                            }

                            val hdrs = if (!referer.isNullOrBlank() && ConnectivityRepository.isPublicHttpUrl(referer)) {
                                mapOf("Referer" to ConnectivityRepository.sanitizeUrl(referer))
                            } else emptyMap()
                            wv.loadUrl(safeUrl, hdrs)

                            val deadline = System.currentTimeMillis() + (timeoutMs - 1000L).coerceAtLeast(2500L)
                            while (!rendererDead && System.currentTimeMillis() < deadline && !resultDeferred.isCompleted) {
                                delay(700L)
                                if (rendererDead || resultDeferred.isCompleted) break
                                val probeJson = evaluateJsSuspend(
                                    wv,
                                    """
                                    (function(){
                                      var v = document.querySelector('video[src], video source[src]');
                                      if (v && v.src && /^https?:/i.test(v.src)) return JSON.stringify({media:v.src, cur:location.href});
                                      var dl = document.querySelector('a#downloadButton[href], a[href*="pixeldrain"], a[href*="drive.usercontent"], a[href*="workers.dev"], a[href*="r2.dev"], a[href*=".mp4"], a[href*=".m3u8"], a[href*=".mkv"]');
                                      if (dl && dl.href && /^https?:/i.test(dl.href)) return JSON.stringify({media:dl.href, cur:location.href});
                                      if (!window.__mxClicked) {
                                        var btns = Array.from(document.querySelectorAll('a,button'));
                                        for (var i=0;i<btns.length;i++) {
                                          var t = (btns[i].innerText || btns[i].value || '').toLowerCase();
                                          if (/(instant|direct|generate|get link|download now|continue|cloud download|fsl|10gbps|server 1)/i.test(t) && btns[i].offsetParent !== null) {
                                            window.__mxClicked = true;
                                            btns[i].click();
                                            break;
                                          }
                                        }
                                      }
                                      return JSON.stringify({media:'', cur:location.href});
                                    })();
                                    """.trimIndent()
                                )
                                if (rendererDead) break
                                val obj = runCatching { JSONObject(probeJson) }.getOrNull()
                                val found = obj?.optString("media", "").orEmpty()
                                val cur = obj?.optString("cur", safeUrl).orEmpty().ifBlank { safeUrl }
                                if (found.startsWith("http", true) && ConnectivityRepository.isPublicHttpUrl(found) && !NOISE_URL_RE.matcher(found).find()) {
                                    val cookies = runCatching { CookieManager.getInstance().getCookie(found) }.getOrNull()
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
                            destroySafely(webView)
                            webView = null
                        }
                    }
                    resultDeferred.await()
                }
            }
        }
    }

    private suspend fun evaluateJsSuspend(webView: WebView, script: String): String {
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
        return withTimeoutOrNull(2000L) { done.await() } ?: ""
    }
}
