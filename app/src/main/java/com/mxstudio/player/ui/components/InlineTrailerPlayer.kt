package com.mxstudio.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.LayoutInflater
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mxstudio.player.R
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.MovieTrailerItem
import com.mxstudio.player.network.ConnectivityRepository
import com.mxstudio.player.network.YouTubeStreamResult
import com.mxstudio.player.ui.player.SleekMediaSeekBar
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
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
    var isBuffering by remember(trailer.id, streamResult?.url, useEmbedFallback) { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var hudNonce by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedPositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var videoFrameReady by remember(trailer.id, streamResult?.url, useEmbedFallback) { mutableStateOf(false) }

    val videoSurfaceAlpha by animateFloatAsState(
        targetValue = if (videoFrameReady) 1f else 0f,
        animationSpec = tween(durationMillis = 260),
        label = "trailer_surface_alpha"
    )

    val cues = remember(streamResult) { streamResult?.subtitles.orEmpty() }
    val activeCue = remember(cues, positionMs, subtitlesOn) {
        if (subtitlesOn && cues.isNotEmpty()) SubtitleParser.findActiveCue(cues, positionMs) else null
    }

    // Fast-start ExoPlayer backed by TextureView so scrolling MovieDetailScreen never tears or stutters
    val exoPlayer = remember(trailer.id, streamResult?.url, streamResult?.audioUrl, useEmbedFallback) {
        if (streamResult != null && !useEmbedFallback) {
            val hdrs = LinkedHashMap<String, String>()
            streamResult.referer?.let { hdrs["Referer"] = it }
            val httpFactory = OkHttpDataSource.Factory(ConnectivityRepository.streamClient)
                .setUserAgent(streamResult.userAgent ?: ConnectivityRepository.DESKTOP_BROWSER_UA)
                .setDefaultRequestProperties(hdrs)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)

            val fastLoadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(1_500, 18_000, 450, 900)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()

            val renderersFactory = DefaultRenderersFactory(context)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                .setEnableDecoderFallback(true)

            ExoPlayer.Builder(context, renderersFactory)
                .setLoadControl(fastLoadControl)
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
                isBuffering = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    videoFrameReady = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    videoFrameReady = true
                    isBuffering = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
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

    // Auto-hide controls after 3.5s while trailer is playing
    LaunchedEffect(controlsVisible, isPlaying, videoFrameReady, hudNonce) {
        if (videoFrameReady && controlsVisible && isPlaying) {
            delay(3_500L)
            controlsVisible = false
        }
    }

    // Auto-fallback to embed if ExoPlayer stalls without rendering a frame within 5.5s
    LaunchedEffect(exoPlayer, videoFrameReady, useEmbedFallback) {
        if (exoPlayer != null && !useEmbedFallback && !videoFrameReady) {
            delay(5_500L)
            if (!videoFrameReady) {
                onFallbackEmbed()
            }
        }
    }

    LaunchedEffect(exoPlayer, isPlaying) {
        if (exoPlayer == null) return@LaunchedEffect
        positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(positionMs)
        durationMs = exoPlayer.duration.coerceAtLeast(0L)
        while (isPlaying) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(positionMs)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            isPlaying = exoPlayer.isPlaying
            delay(250L)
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
    var embedRendererDead by remember(safeYtId) { mutableStateOf(false) }
    var embedDestroyed by remember(safeYtId) { mutableStateOf(false) }

    val currentSource = embedSources.getOrNull(embedIndex)

    fun advanceEmbedSource() {
        if (embedSources.isNotEmpty() && embedIndex < embedSources.lastIndex) {
            embedIndex += 1
        }
    }

    fun applyWebControls(wv: WebView?, muted: Boolean, subs: Boolean, wantPlay: Boolean?) {
        if (wv == null || embedRendererDead || embedDestroyed) return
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
        runCatching { wv.evaluateJavascript(js, null) }
    }

    LaunchedEffect(embedWebView, useEmbedFallback, embedIndex, currentSource?.url) {
        val wv = embedWebView ?: return@LaunchedEffect
        val src = currentSource ?: return@LaunchedEffect
        if (!useEmbedFallback) return@LaunchedEffect
        val key = "${src.url}#$embedIndex"
        if (loadedEmbedKey != key) {
            loadedEmbedKey = key
            isBuffering = true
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

    // Monitor embedded player for availability, auto-rotate fast (700ms ticks, max 2 pending checks per mirror)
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
            delay(700L)
            if (!useEmbedFallback || embedRendererDead || embedDestroyed || embedWebView !== wv) return@LaunchedEffect
            if (isLastMirror) {
                videoFrameReady = true
                isBuffering = false
                applyWebControls(wv, isMuted, subtitlesOn, true)
                return@LaunchedEffect
            }
            runCatching {
                wv.evaluateJavascript(checkJs) { result ->
                    if (embedRendererDead || embedDestroyed) return@evaluateJavascript
                    val clean = result?.trim('"').orEmpty()
                    if (clean == "PLAYING_OK") {
                        videoFrameReady = true
                        isBuffering = false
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
        }
        videoFrameReady = true
        isBuffering = false
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                controlsVisible = !controlsVisible
                hudNonce++
            }
            .testTag("inline_trailer_player")
    ) {
        when {
            exoPlayer != null && !useEmbedFallback -> {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.mx_video_player_view, null, false) as PlayerView).apply {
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
                        .alpha(videoSurfaceAlpha)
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
                                        advanceEmbedSource()
                                        return true
                                    }
                                    val scheme = request?.url?.scheme?.lowercase(Locale.US).orEmpty()
                                    return scheme != "https" || !ConnectivityRepository.isPublicHttpUrl(urlStr)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    applyWebControls(view, isMuted, subtitlesOn, true)
                                    if (embedIndex >= embedSources.lastIndex) {
                                        videoFrameReady = true
                                        isBuffering = false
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
                                    embedRendererDead = true
                                    if (!embedDestroyed) {
                                        embedDestroyed = true
                                        runCatching {
                                            (view?.parent as? ViewGroup)?.removeView(view)
                                            view?.destroy()
                                        }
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
                        .alpha(videoSurfaceAlpha)
                )
                DisposableEffect(safeYtId) {
                    onDispose {
                        val wv = embedWebView
                        embedWebView = null
                        loadedEmbedKey = ""
                        if (wv != null && !embedDestroyed) {
                            embedDestroyed = true
                            runCatching {
                                if (!embedRendererDead) {
                                    wv.stopLoading()
                                    wv.webChromeClient = null
                                    wv.webViewClient = WebViewClient()
                                    wv.onPause()
                                }
                                (wv.parent as? ViewGroup)?.removeView(wv)
                                wv.removeAllViews()
                                wv.destroy()
                            }
                        }
                    }
                }
            }
        }

        // Smooth poster crossfade backdrop while initial frame buffers
        if (videoSurfaceAlpha < 0.99f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(1f - videoSurfaceAlpha)
            ) {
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
        }

        // Subtle buffering spinner while loading / rebuffering
        if (loading || (isBuffering && !videoFrameReady) || isBuffering) {
            CircularProgressIndicator(
                color = MxAmber,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .size(34.dp)
                    .align(Alignment.Center)
            )
        }

        // Active subtitle cue overlay
        if (activeCue != null && videoFrameReady) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = if (controlsVisible) 66.dp else 14.dp)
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

        // Top Controls (Back, Mirror Switch when embed fallback active, Close)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("movie_detail_back")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (useEmbedFallback && embedSources.size > 1) {
                    IconButton(
                        onClick = {
                            videoFrameReady = false
                            isBuffering = true
                            embedIndex = (embedIndex + 1) % embedSources.size
                        },
                        modifier = Modifier.testTag("inline_trailer_switch_mirror")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .border(1.dp, MxCyan.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Switch trailer mirror", tint = MxCyan)
                        }
                    }
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("inline_trailer_close")
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close trailer", tint = Color.White)
                    }
                }
            }
        }

        // Bottom Interactive Control Bar with Scrubbable Seekbar
        AnimatedVisibility(
            visible = videoFrameReady && controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                if (!useEmbedFallback && durationMs > 0L) {
                    SleekMediaSeekBar(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        bufferedPositionMs = bufferedPositionMs,
                        onSeekToMs = { targetMs ->
                            hudNonce++
                            exoPlayer?.seekTo(targetMs)
                            positionMs = targetMs
                        },
                        activeTrackColor = MxAmber,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                        thumbColor = MxAmber,
                        thumbBorderColor = Color.White,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                hudNonce++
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
                                color = Color.White.copy(alpha = 0.88f),
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                hudNonce++
                                subtitlesOn = !subtitlesOn
                            },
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

                        IconButton(
                            onClick = {
                                hudNonce++
                                isMuted = !isMuted
                            },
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
