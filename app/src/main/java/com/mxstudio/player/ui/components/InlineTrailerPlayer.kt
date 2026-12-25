package com.mxstudio.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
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
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.network.YouTubeStreamResult
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import kotlinx.coroutines.delay
import java.util.Locale

private data class TrailerEmbedSource(
    val label: String,
    val url: String,
    val referer: String? = null
)

@OptIn(UnstableApi::class)
@Composable
fun InlineTrailerPlayer(
    trailer: MovieTrailerItem,
    streamResult: YouTubeStreamResult?,
    loading: Boolean,
    useEmbedFallback: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onFallbackEmbed: () -> Unit,
    modifier: Modifier = Modifier,
    posterUrl: String? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isMuted by remember { mutableStateOf(false) }
    var subtitlesOn by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var videoFrameReady by remember(trailer.id, streamResult?.url, useEmbedFallback) { mutableStateOf(false) }

    val cues = remember(streamResult) { streamResult?.subtitles.orEmpty() }
    val activeCue = remember(cues, positionMs, subtitlesOn) {
        if (subtitlesOn && cues.isNotEmpty()) SubtitleParser.findActiveCue(cues, positionMs) else null
    }

    // ExoPlayer for direct extracted trailer stream (muxed, HLS, or merged adaptive video+audio)
    val exoPlayer = remember(trailer.id, streamResult?.url, streamResult?.audioUrl, useEmbedFallback) {
        if (streamResult != null && !useEmbedFallback) {
            val hdrs = LinkedHashMap<String, String>()
            streamResult.referer?.let { hdrs["Referer"] = it }
            val httpFactory = OkHttpDataSource.Factory(ConnectivityRepository.streamClient)
                .setUserAgent(streamResult.userAgent ?: ConnectivityRepository.DESKTOP_BROWSER_UA)
                .setDefaultRequestProperties(hdrs)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .build().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                            .build(),
                        true
                    )
                    val audioUrl = streamResult.audioUrl
                    if (!audioUrl.isNullOrBlank()) {
                        val progFactory = ProgressiveMediaSource.Factory(dataSourceFactory)
                        val videoSrc = progFactory.createMediaSource(MediaItem.fromUri(Uri.parse(streamResult.url)))
                        val audioSrc = progFactory.createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)))
                        setMediaSource(MergingMediaSource(videoSrc, audioSrc))
                    } else {
                        val uri = Uri.parse(streamResult.url)
                        val builder = MediaItem.Builder().setUri(uri)
                        if (streamResult.url.contains(".m3u8", true) || streamResult.url.contains("manifest/hls", true)) {
                            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                        }
                        setMediaItem(builder.build())
                    }
                    prepare()
                    playWhenReady = true
                }
        } else null
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                videoFrameReady = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    videoFrameReady = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) videoFrameReady = true
            }

            override fun onPlayerError(error: PlaybackException) {
                onFallbackEmbed()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            runCatching {
                exoPlayer.removeListener(listener)
                exoPlayer.stop()
                exoPlayer.release()
            }
        }
    }

    // Auto-fallback to embed if ExoPlayer stalls without rendering a frame within 6.5s
    LaunchedEffect(exoPlayer, videoFrameReady, useEmbedFallback) {
        if (exoPlayer != null && !useEmbedFallback && !videoFrameReady) {
            delay(6_500L)
            if (!videoFrameReady) {
                onFallbackEmbed()
            }
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        if (exoPlayer == null) return@LaunchedEffect
        positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        durationMs = exoPlayer.duration.coerceAtLeast(0L)
        while (isPlaying) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            delay(350L)
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer?.playWhenReady = false
                isPlaying = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Embedded WebView fallback when direct stream extraction fails.
    // Rotates automatically from YouTube embed -> Invidious/Piped no-login embeds if YouTube asks for Sign-In.
    val safeYtId = remember(trailer.ytId) {
        trailer.ytId.trim().takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: ""
    }
    val embedSources = remember(safeYtId) {
        if (safeYtId.isEmpty()) emptyList()
        else listOf(
            TrailerEmbedSource(
                label = "MIRROR 1",
                url = "https://inv.nadeko.net/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
                referer = "https://inv.nadeko.net/"
            ),
            TrailerEmbedSource(
                label = "MIRROR 2",
                url = "https://invidious.nerdvpn.de/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
                referer = "https://invidious.nerdvpn.de/"
            ),
            TrailerEmbedSource(
                label = "MIRROR 3",
                url = "https://yewtu.be/embed/$safeYtId?autoplay=1&local=true&subtitles=en",
                referer = "https://yewtu.be/"
            ),
            TrailerEmbedSource(
                label = "MIRROR 4",
                url = "https://piped.video/embed/$safeYtId?autoplay=1",
                referer = "https://piped.video/"
            ),
            TrailerEmbedSource(
                label = "YOUTUBE",
                url = "https://www.youtube-nocookie.com/embed/$safeYtId?autoplay=1&playsinline=1&cc_load_policy=1&rel=0&modestbranding=1&origin=https://mxstudio.app",
                referer = "https://mxstudio.app/"
            )
        )
    }
    var embedIndex by remember(safeYtId) { mutableIntStateOf(0) }
    var embedWebView by remember { mutableStateOf<WebView?>(null) }
    var loadedEmbedKey by remember(safeYtId) { mutableStateOf("") }

    val currentSource = embedSources.getOrNull(embedIndex)

    fun advanceEmbedSource() {
        if (embedSources.isNotEmpty() && embedIndex < embedSources.lastIndex) {
            embedIndex += 1
        }
    }

    fun applyWebControls(wv: WebView?, muted: Boolean, subs: Boolean, wantPlay: Boolean?) {
        if (wv == null) return
        val js = buildString {
            append("(function(){try{")
            append("var v=document.querySelector('video');")
            append("if(v){")
            append("v.muted=").append(if (muted) "true" else "false").append(";")
            if (wantPlay == true) append("if(v.paused){v.play().catch(function(){});}")
            if (wantPlay == false) append("if(!v.paused){v.pause();}")
            append("if(v.textTracks){for(var i=0;i<v.textTracks.length;i++){v.textTracks[i].mode=").append(if (subs) "'showing'" else "'disabled'").append(";}}")
            append("}")
            append("var cc=document.querySelector('.ytp-subtitles-button, .vjs-subs-caps-button');")
            append("if(cc){var pressed=cc.getAttribute('aria-pressed');var want=").append(if (subs) "'true'" else "'false'").append(";")
            append("if(pressed!==null && pressed!==want){cc.click();}}")
            append("}catch(e){}})();")
        }
        wv.evaluateJavascript(js, null)
    }

    LaunchedEffect(embedWebView, useEmbedFallback, embedIndex, currentSource?.url) {
        val wv = embedWebView ?: return@LaunchedEffect
        val src = currentSource ?: return@LaunchedEffect
        if (!useEmbedFallback) return@LaunchedEffect
        val key = "${src.url}#$embedIndex"
        if (loadedEmbedKey != key) {
            loadedEmbedKey = key
            if (src.label == "YOUTUBE") {
                val html = """
                    <!DOCTYPE html><html><head>
                    <meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no">
                    <meta name="referrer" content="strict-origin-when-cross-origin">
                    <style>html,body,iframe{margin:0;padding:0;width:100%;height:100%;border:0;background:#000;overflow:hidden;}</style>
                    </head><body>
                    <iframe src="${src.url}" referrerpolicy="strict-origin-when-cross-origin" allow="autoplay; encrypted-media; fullscreen; picture-in-picture" allowfullscreen></iframe>
                    </body></html>
                """.trimIndent()
                wv.loadDataWithBaseURL("https://mxstudio.app/", html, "text/html", "UTF-8", null)
            } else {
                val hdrs = if (src.referer != null) mapOf("Referer" to src.referer) else emptyMap()
                wv.loadUrl(src.url, hdrs)
            }
        }
    }

    LaunchedEffect(embedWebView, isMuted, subtitlesOn, useEmbedFallback) {
        if (useEmbedFallback) {
            applyWebControls(embedWebView, isMuted, subtitlesOn, null)
        }
    }

    // Monitor embedded player for Error 152-4 / Sign-In / unavailable states, auto-rotate mirrors,
    // AND ALWAYS reveal the active mirror once ready (fixing hidden WebView bug on last YouTube mirror!)
    LaunchedEffect(embedWebView, useEmbedFallback, embedIndex) {
        val wv = embedWebView ?: return@LaunchedEffect
        if (!useEmbedFallback) return@LaunchedEffect
        val isLastMirror = embedIndex >= embedSources.lastIndex
        val checkJs = """
            (function(){
              try {
                var txt = (document.body && document.body.innerText || '').toLowerCase();
                if (txt.indexOf('confirm you') >= 0 || txt.indexOf('not a bot') >= 0 || txt.indexOf('sign in to confirm') >= 0 ||
                    txt.indexOf('152') >= 0 || txt.indexOf('153') >= 0 || txt.indexOf('error 15') >= 0 ||
                    txt.indexOf('video unavailable') >= 0 || txt.indexOf('playback on other websites') >= 0 ||
                    txt.indexOf('watch video on youtube') >= 0 || txt.indexOf('could not') >= 0 ||
                    txt.indexOf('bad gateway') >= 0 || txt.indexOf('502') >= 0 || txt.indexOf('503') >= 0) {
                  return 'BOT_OR_ERR';
                }
                if (document.querySelector('a[href*="ServiceLogin"], a[href*="accounts.google.com"]')) {
                  return 'BOT_OR_ERR';
                }
                var err = document.querySelector('.ytp-error-content-wrap-reason, .ytp-error-content-wrap');
                if (err && (err.innerText || '').trim().length > 0) return 'BOT_OR_ERR';
                var v = document.querySelector('video');
                if (v && v.error) return 'BOT_OR_ERR';
                if (v && (v.readyState >= 1 || (v.currentSrc && v.currentSrc.length > 0))) return 'PLAYING_OK';
                return 'PENDING';
              } catch(e) { return 'PENDING'; }
            })();
        """.trimIndent()
        var pendingTicks = 0
        repeat(8) {
            delay(900L)
            if (!useEmbedFallback) return@LaunchedEffect
            if (isLastMirror) {
                // Always reveal the final YouTube embed quickly so user can see/interact instead of opaque poster
                videoFrameReady = true
                applyWebControls(wv, isMuted, subtitlesOn, true)
                return@LaunchedEffect
            }
            wv.evaluateJavascript(checkJs) { result ->
                val clean = result?.trim('"').orEmpty()
                if (clean == "PLAYING_OK") {
                    videoFrameReady = true
                    applyWebControls(wv, isMuted, subtitlesOn, true)
                } else if (clean == "BOT_OR_ERR") {
                    videoFrameReady = false
                    advanceEmbedSource()
                } else if (clean == "PENDING") {
                    pendingTicks += 1
                    if (pendingTicks >= 3) {
                        advanceEmbedSource()
                    }
                }
            }
        }
        // Safety net: never leave embed invisible behind poster after waiting
        videoFrameReady = true
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlsVisible = !controlsVisible }
            .testTag("inline_trailer_player")
    ) {
        when {
            exoPlayer != null && !useEmbedFallback -> {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setBackgroundColor(AndroidColor.BLACK)
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            player = exoPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) {
                            view.player = exoPlayer
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (videoFrameReady) 1f else 0f)
                )
            }

            useEmbedFallback && safeYtId.isNotEmpty() -> {
                AndroidView(
                    factory = { ctx ->
                        @SuppressLint("SetJavaScriptEnabled")
                        val wv = WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.BLACK)
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            runCatching {
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            }
                            // Strip Android "; wv)" marker so YouTube embed doesn't flag WebView as an automated bot
                            settings.userAgentString = ConnectivityRepository.BROWSER_UA
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val host = request?.url?.host?.lowercase(Locale.US).orEmpty()
                                    if (host.contains("accounts.google.") || host.contains("consent.youtube.")) {
                                        advanceEmbedSource()
                                        return true
                                    }
                                    val scheme = request?.url?.scheme?.lowercase(Locale.US).orEmpty()
                                    return scheme != "https" && scheme != "http"
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    applyWebControls(view, isMuted, subtitlesOn, true)
                                    if (embedIndex >= embedSources.lastIndex) {
                                        videoFrameReady = true
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        advanceEmbedSource()
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                                        advanceEmbedSource()
                                    }
                                }

                                @SuppressLint("NewApi")
                                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                    runCatching {
                                        view?.stopLoading()
                                        (view?.parent as? ViewGroup)?.removeView(view)
                                        view?.destroy()
                                    }
                                    embedWebView = null
                                    onClose()
                                    return true
                                }
                            }
                        }
                        embedWebView = wv
                        wv
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (videoFrameReady) 1f else 0f)
                )
                DisposableEffect(safeYtId) {
                    onDispose {
                        runCatching {
                            embedWebView?.stopLoading()
                            embedWebView?.webChromeClient = null
                            embedWebView?.webViewClient = WebViewClient()
                            embedWebView?.onPause()
                            embedWebView?.removeAllViews()
                            embedWebView?.destroy()
                        }
                        embedWebView = null
                        loadedEmbedKey = ""
                    }
                }
            }
        }

        // Silent background preparation: keep clean poster backdrop visible until video frame renders (zero spinner / mirror / pre-play text)
        if (!videoFrameReady) {
            AsyncImage(
                model = posterUrl ?: trailer.thumbnailUrl,
                contentDescription = trailer.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.25f),
                                Color.Black.copy(alpha = 0.45f)
                            )
                        )
                    )
            )
        }

        // Active subtitle cue overlay
        if (activeCue != null && videoFrameReady) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = if (controlsVisible) 56.dp else 14.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = activeCue.text,
                        color = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Minimal Top Controls only (plus mirror switch button when embed fallback is active)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .testTag("movie_detail_back")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (useEmbedFallback && embedSources.size > 1) {
                    IconButton(
                        onClick = {
                            videoFrameReady = false
                            embedIndex = (embedIndex + 1) % embedSources.size
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                            .testTag("inline_trailer_switch_mirror")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Switch trailer mirror", tint = MxCyan)
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .testTag("inline_trailer_close")
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close trailer", tint = Color.White)
                }
            }
        }

        // Bottom Compact Control Bar shown cleanly once video trailer is playing
        if (videoFrameReady && controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                if (exoPlayer != null && !useEmbedFallback) {
                                    val next = !exoPlayer.isPlaying
                                    exoPlayer.playWhenReady = next
                                    isPlaying = next
                                } else if (useEmbedFallback) {
                                    val next = !isPlaying
                                    isPlaying = next
                                    applyWebControls(embedWebView, isMuted, subtitlesOn, next)
                                }
                            },
                            modifier = Modifier.testTag("inline_trailer_play_pause")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause trailer" else "Play trailer",
                                tint = Color.White
                            )
                        }

                        if (!useEmbedFallback && durationMs > 0L) {
                            Text(
                                text = "${formatTrailerMs(positionMs)} / ${formatTrailerMs(durationMs)}",
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        // Subtitles On/Off button
                        IconButton(
                            onClick = { subtitlesOn = !subtitlesOn },
                            modifier = Modifier.testTag("inline_trailer_subtitles_toggle")
                        ) {
                            Surface(
                                color = if (subtitlesOn) MxCyan.copy(alpha = 0.22f) else MxSurface2.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (subtitlesOn) MxCyan else MxBorder)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (subtitlesOn) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionDisabled,
                                        contentDescription = if (subtitlesOn) "Turn subtitles off" else "Turn subtitles on",
                                        tint = if (subtitlesOn) MxCyan else MxTextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = if (subtitlesOn) "ON" else "OFF",
                                        color = if (subtitlesOn) MxCyan else MxTextMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Mute / Unmute button
                        IconButton(
                            onClick = { isMuted = !isMuted },
                            modifier = Modifier.testTag("inline_trailer_mute_toggle")
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isMuted) "Unmute trailer" else "Mute trailer",
                                tint = if (isMuted) MxAmber else Color.White
                            )
                        }
                    }
                }

                if (!useEmbedFallback && durationMs > 0L) {
                    val progress = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = MxAmber,
                        trackColor = MxCanvas.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }
            }
        }
    }
}

private fun formatTrailerMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
