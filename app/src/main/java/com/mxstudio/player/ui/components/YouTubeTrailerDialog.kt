package com.mxstudio.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import kotlinx.coroutines.delay
import java.util.Locale

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeTrailerDialog(
    trailer: MovieTrailerItem,
    onClose: () -> Unit
) {
    BackHandler { onClose() }
    val context = LocalContext.current
    val safeYtId = remember(trailer.ytId) {
        trailer.ytId.trim().takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: ""
    }
    val embedMirrors = remember(safeYtId) {
        if (safeYtId.isEmpty()) emptyList()
        else listOf(
            "Mirror 1" to "https://inv.nadeko.net/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
            "Mirror 2" to "https://invidious.nerdvpn.de/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
            "Mirror 3" to "https://yewtu.be/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
            "Mirror 4" to "https://piped.video/embed/$safeYtId?autoplay=1",
            "YouTube" to "https://www.youtube-nocookie.com/embed/$safeYtId?autoplay=1&playsinline=1&rel=0&modestbranding=1&origin=https://mxstudio.app"
        )
    }
    var mirrorIdx by remember(safeYtId) { mutableIntStateOf(0) }
    var loadedKey by remember(safeYtId) { mutableStateOf("") }
    var rendererDead by remember(safeYtId) { mutableStateOf(false) }
    var isDestroyed by remember(safeYtId) { mutableStateOf(false) }

    fun advanceMirror() {
        if (embedMirrors.isNotEmpty() && mirrorIdx < embedMirrors.lastIndex) {
            mirrorIdx += 1
        }
    }

    val webView = remember(safeYtId) {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            runCatching {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            }
            settings.userAgentString = ConnectivityRepository.BROWSER_UA
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mediaPlaybackRequiresUserGesture = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                settings.safeBrowsingEnabled = true
                runCatching {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                }
            }
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val urlStr = request?.url?.toString().orEmpty()
                    val host = request?.url?.host?.lowercase(Locale.US).orEmpty()
                    if (host.contains("accounts.google.") || host.contains("consent.youtube.")) {
                        advanceMirror()
                        return true
                    }
                    val scheme = request?.url?.scheme?.lowercase(Locale.US).orEmpty()
                    return scheme != "https" || !ConnectivityRepository.isPublicHttpUrl(urlStr)
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame == true) advanceMirror()
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                        advanceMirror()
                    }
                }

                @SuppressLint("NewApi")
                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    rendererDead = true
                    if (!isDestroyed) {
                        isDestroyed = true
                        runCatching {
                            (view?.parent as? ViewGroup)?.removeView(view)
                            view?.destroy()
                        }
                    }
                    onClose()
                    return true
                }
            }
        }
    }

    val currentMirror = embedMirrors.getOrNull(mirrorIdx)

    LaunchedEffect(safeYtId, mirrorIdx, currentMirror?.second) {
        if (rendererDead || isDestroyed) return@LaunchedEffect
        val url = currentMirror?.second ?: return@LaunchedEffect
        val key = "$url#$mirrorIdx"
        if (loadedKey != key) {
            loadedKey = key
            if (currentMirror.first == "YouTube") {
                val html = """
                    <!DOCTYPE html><html><head>
                    <meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no">
                    <meta name="referrer" content="strict-origin-when-cross-origin">
                    <style>html,body,iframe{margin:0;padding:0;width:100%;height:100%;border:0;background:#000;overflow:hidden;}</style>
                    </head><body>
                    <iframe src="$url" referrerpolicy="strict-origin-when-cross-origin" allow="autoplay; encrypted-media; fullscreen; picture-in-picture" allowfullscreen></iframe>
                    </body></html>
                """.trimIndent()
                runCatching { webView.loadDataWithBaseURL("https://mxstudio.app/", html, "text/html", "UTF-8", null) }
            } else {
                runCatching { webView.loadUrl(url) }
            }
        }
    }

    LaunchedEffect(safeYtId, mirrorIdx) {
        if (mirrorIdx >= embedMirrors.lastIndex) return@LaunchedEffect
        val checkJs = """
            (function(){
              try {
                var txt = (document.body && document.body.innerText || '').toLowerCase();
                if (txt.indexOf('confirm you') >= 0 || txt.indexOf('not a bot') >= 0 || txt.indexOf('sign in to confirm') >= 0 ||
                    txt.indexOf('152') >= 0 || txt.indexOf('153') >= 0 || txt.indexOf('error 15') >= 0 ||
                    txt.indexOf('video unavailable') >= 0 || txt.indexOf('watch video on youtube') >= 0 ||
                    txt.indexOf('could not') >= 0 || txt.indexOf('502') >= 0 || txt.indexOf('503') >= 0) {
                  return 'BOT';
                }
                if (document.querySelector('a[href*="ServiceLogin"], a[href*="accounts.google.com"], .ytp-error-content-wrap')) {
                  return 'BOT';
                }
                var v = document.querySelector('video');
                if (v && v.error) return 'BOT';
                if (v && (v.readyState >= 1 || (v.currentSrc && v.currentSrc.length > 0))) return 'OK';
                return 'PENDING';
              } catch(e) { return 'PENDING'; }
            })();
        """.trimIndent()
        var pendingTicks = 0
        repeat(8) {
            delay(750L)
            if (rendererDead || isDestroyed) return@LaunchedEffect
            runCatching {
                webView.evaluateJavascript(checkJs) { res ->
                    if (rendererDead || isDestroyed) return@evaluateJavascript
                    val clean = res?.trim('"').orEmpty()
                    if (clean == "BOT") {
                        advanceMirror()
                    } else if (clean == "PENDING") {
                        pendingTicks += 1
                        if (pendingTicks >= 3) advanceMirror()
                    }
                }
            }
        }
    }

    DisposableEffect(safeYtId) {
        onDispose {
            if (!isDestroyed) {
                isDestroyed = true
                runCatching {
                    if (!rendererDead) {
                        webView.stopLoading()
                        webView.webChromeClient = null
                        webView.webViewClient = WebViewClient()
                        webView.onPause()
                    }
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    webView.removeAllViews()
                    webView.destroy()
                }
            }
        }
    }

    Surface(
        color = MxCanvas,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MxSurface1)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("yt_fallback_back")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MxTextPrimary)
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = trailer.title,
                        color = MxTextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "No-Login Trailer · ${currentMirror?.first ?: "Embed"}",
                        color = MxAmber,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                if (embedMirrors.size > 1) {
                    IconButton(
                        onClick = { mirrorIdx = (mirrorIdx + 1) % embedMirrors.size },
                        modifier = Modifier.testTag("yt_fallback_switch_mirror")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Switch trailer mirror", tint = MxCyan)
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .clip(CircleShape)
                        .testTag("yt_fallback_close")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close trailer", tint = MxTextMuted)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                )
            }
        }
    }
}
