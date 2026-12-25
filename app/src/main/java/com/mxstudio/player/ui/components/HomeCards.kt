package com.mxstudio.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mxstudio.player.data.LibraryStateUtils
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.model.MediaKind
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.OutfitFontFamily

private fun formatLeftText(item: MediaItem): String {
    if (item.durationSec <= 0) return "Ready"
    val remainingSec = (item.durationSec - item.resumeSec.toInt()).coerceAtLeast(0)
    val mins = remainingSec / 60
    val secs = remainingSec % 60
    return if (mins >= 60) {
        val hrs = mins / 60
        val remMins = mins % 60
        "${hrs}h ${remMins}m left"
    } else if (mins > 0) {
        "${mins}m ${secs}s left"
    } else {
        "${secs}s left"
    }
}

@Composable
fun HeroContinueWatchingCard(
    item: MediaItem,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pct = LibraryStateUtils.computeResumePercent(item.resumeSec, item.durationSec)
    val progress = if (item.durationSec > 0) {
        (item.resumeSec / item.durationSec.toDouble()).toFloat().coerceIn(0f, 1f)
    } else 0f
    val badgeText = listOfNotNull(
        item.folder.takeIf { it.isNotBlank() },
        item.codec.takeIf { it.isNotBlank() }?.uppercase()
    ).joinToString(" · ").ifBlank { item.kind.name }

    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(238.dp)
            .clickable(onClick = onPlay)
            .testTag("hero_continue_watching_card")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            MediaThumbnail(
                drawableResName = item.drawableResName,
                imageUrl = item.thumbnailUrl,
                contentDescription = item.title,
                isAudio = item.kind == MediaKind.AUDIO,
                modifier = Modifier.fillMaxSize()
            )
            // Rich cinema scrim so foreground controls pop crisply
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x7005070B),
                            0.42f to Color(0x5505070B),
                            0.78f to Color(0xD805070B),
                            1.0f to Color(0xF505070B)
                        )
                    )
            )

            // Top badge row
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(14.dp)
            ) {
                Surface(
                    color = Color(0xCC1E1505),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MxAmber.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "CONTINUE WATCHING",
                        color = MxAmberLight,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                Surface(
                    color = Color(0xB8090C12),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                ) {
                    Text(
                        text = badgeText,
                        color = MxTextPrimary,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Bottom title + info + amber ring play CTA
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 23.sp,
                        lineHeight = 27.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${formatLeftText(item)}  ·  $pct% played",
                        color = MxTextPrimary.copy(alpha = 0.85f),
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = Color(0x990A0E16),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.32f)),
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(onClick = onInfo)
                            .testTag("hero_info_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = "Media info",
                                tint = Color.White,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                    HeroPlayRingButton(
                        progress = progress,
                        colorBright = Color(0xFFFFD54F),
                        colorMid = MxAmber,
                        onClick = onPlay,
                        testTag = "hero_play_button"
                    )
                }
            }
        }
    }
}

@Composable
fun UpNextQueueCard(
    items: List<MediaItem>,
    onPlayItem: (MediaItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("up_next_queue_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "UP NEXT",
                    color = MxTextSecondary,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.4.sp
                )
                Text(
                    text = "${items.size} queued",
                    color = MxTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            items.forEachIndexed { index, item ->
                val pct = LibraryStateUtils.computeResumePercent(item.resumeSec, item.durationSec)
                val codec = item.codec.uppercase().ifBlank { item.kind.name }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPlayItem(item) }
                        .padding(vertical = 6.dp)
                        .testTag("up_next_item_${item.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 82.dp, height = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                    ) {
                        MediaThumbnail(
                            drawableResName = item.drawableResName,
                            imageUrl = item.thumbnailUrl,
                            contentDescription = item.title,
                            isAudio = item.kind == MediaKind.AUDIO,
                            modifier = Modifier.fillMaxSize()
                        )
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            color = MxAmberLight,
                            trackColor = Color.Black.copy(alpha = 0.45f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(3.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = MxTextPrimary,
                            fontFamily = ManropeFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val meta = if (pct > 0) {
                            "${formatLeftText(item)}  ·  $pct%  ·  $codec"
                        } else {
                            listOfNotNull(
                                SubtitleParser.formatDuration(item.durationSec).takeIf { item.durationSec > 0 },
                                codec
                            ).joinToString("  ·  ")
                        }
                        Text(
                            text = meta,
                            color = MxTextMuted,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MxSurface2,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MxBorder),
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { onPlayItem(item) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Play ${item.title}",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                if (index < items.lastIndex) {
                    HorizontalDivider(
                        color = MxBorder,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
            }
        }
    }
}
