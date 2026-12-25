package com.mxstudio.player.ui.components

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isMuted by remember { mutableStateOf(false) }
    var subtitlesOn by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    val cues = remember(streamResult) { streamResult?.subtitles.orEmpty() }
    val activeCue = remember(cues, positionMs, subtitlesOn) {
        if (subtitlesOn && cues.isNotEmpty()) SubtitleParser.findActiveCue(cues, positionMs) else null
    }

    // ExoPlayer for direct extracted trailer stream
    val exoPlayer = remember(trailer.id, streamResult?.url, useEmbedFallback) {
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
                    val uri = Uri.parse(streamResult.url)
                    val builder = MediaItem.Builder().setUri(uri)
                    if (streamResult.url.contains(".m3u8", true) || streamResult.url.contains("manifest/hls", true)) {
                        builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                    }
                    setMediaItem(builder.build())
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
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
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

    LaunchedEffect(exoPlayer) {
        while (exoPlayer != null) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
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

    // Embedded WebView fallback when direct stream extraction fails
    val safeYtId = remember(trailer.ytId) {
        trailer.ytId.trim().takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) } ?: ""
    }
    var embedWebView by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(embedWebView, isMuted, useEmbedFallback) {
        val wv = embedWebView ?: return@LaunchedEffect
        if (useEmbedFallback) {
            val cmd = if (isMuted) "mute" else "unMute"
            wv.evaluateJavascript(
                "if(window.mxYt && typeof window.mxYt.$cmd==='function'){window.mxYt.$cmd();}" +
                    "else{var f=document.querySelector('iframe');if(f&&f.contentWindow){f.contentWindow.postMessage(JSON.stringify({event:'command',func:'$cmd',args:[]}),'*');}}",
                null
            )
        }
    }

    LaunchedEffect(embedWebView, subtitlesOn, useEmbedFallback) {
        val wv = embedWebView ?: return@LaunchedEffect
        if (useEmbedFallback) {
            val fn = if (subtitlesOn) "loadModule" else "unloadModule"
            wv.evaluateJavascript(
                "if(window.mxYt && typeof window.mxYt.$fn==='function'){window.mxYt.$fn('captions');}",
                null
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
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
                    modifier = Modifier.fillMaxSize()
                )
            }

            useEmbedFallback && safeYtId.isNotEmpty() -> {
                val embedHtml = remember(safeYtId) {
                    """
                    <!DOCTYPE html>
                    <html>
                      <head>
                        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                        <style>
                          html, body, #ytplayer { margin:0; padding:0; width:100%; height:100%; background:#000; overflow:hidden; }
                        </style>
                      </head>
                      <body>
                        <div id="ytplayer"></div>
                        <script src="https://www.youtube.com/iframe_api"></script>
                        <script>
                          var mxYt = null;
                          function onYouTubeIframeAPIReady() {
                            mxYt = new YT.Player('ytplayer', {
                              videoId: '$safeYtId',
                              playerVars: { autoplay: 1, playsinline: 1, controls: 0, rel: 0, modestbranding: 1, cc_load_policy: 1, enablejsapi: 1 },
                              events: {
                                onReady: function(e) { e.target.playVideo(); }
                              }
                            });
                          }
                        </script>
                      </body>
                    </html>
                    """.trimIndent()
                }
                AndroidView(
                    factory = { ctx ->
                        @SuppressLint("SetJavaScriptEnabled")
                        val wv = WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.BLACK)
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val host = request?.url?.host?.lowercase(Locale.US).orEmpty()
                                    return !(host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com") || host.endsWith("ytimg.com") || host.endsWith("googlevideo.com"))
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
                            loadDataWithBaseURL("https://www.youtube-nocookie.com", embedHtml, "text/html", "UTF-8", null)
                        }
                        embedWebView = wv
                        wv
                    },
                    modifier = Modifier.fillMaxSize()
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
                    }
                }
            }
        }

        // Loading state
        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MxAmber, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(8.dp))
                    Text("Loading Trailer...", color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Active subtitle cue overlay
        if (activeCue != null && !loading) {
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

        // Top Bar: Back + Trailer Title + Close mini player
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                    )
                )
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
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = trailer.title,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (useEmbedFallback) "TRAILER · EMBEDDED" else "TRAILER · INLINE PLAYER",
                    color = MxAmber,
                    style = MaterialTheme.typography.labelSmall
                )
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

        // Bottom Compact Control Bar: Play/Pause, Mute/Unmute, Subtitles On/Off, Time + Progress
        if (controlsVisible || loading) {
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
                                    val cmd = if (next) "playVideo" else "pauseVideo"
                                    embedWebView?.evaluateJavascript(
                                        "if(window.mxYt && typeof window.mxYt.$cmd==='function'){window.mxYt.$cmd();}",
                                        null
                                    )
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
