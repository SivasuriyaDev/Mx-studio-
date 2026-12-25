package com.mxstudio.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mxstudio.player.data.SubtitleParser
import com.mxstudio.player.model.MediaItem
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary

/**
 * App-icon inspired 3D obsidian medallion with glowing sound-wave arcs and a beveled play triangle.
 * Styled distinctly per media category (Golden-Amber for Video Resume, Emerald-Cyan for Music Resume).
 */
@Composable
fun AppIconPlayMedallion(
    primaryBright: Color,
    primaryMid: Color,
    primaryDark: Color,
    ringGlow: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f

        // 1. Ambient outer glow matching app icon ring
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(ringGlow.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(cx, cy),
                radius = radius
            ),
            radius = radius,
            center = Offset(cx, cy)
        )

        // 2. Dark obsidian metallic core sphere
        val orbRadius = radius * 0.80f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF232C3E), Color(0xFF0B0F17)),
                center = Offset(cx - orbRadius * 0.22f, cy - orbRadius * 0.25f),
                radius = orbRadius * 1.4f
            ),
            radius = orbRadius,
            center = Offset(cx, cy)
        )

        // Subtle metallic rim bevel around sphere
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(Color.White.copy(alpha = 0.34f), primaryDark.copy(alpha = 0.65f)),
                start = Offset(cx - orbRadius, cy - orbRadius),
                end = Offset(cx + orbRadius, cy + orbRadius)
            ),
            radius = orbRadius,
            center = Offset(cx, cy),
            style = Stroke(width = radius * 0.06f)
        )

        // 3. Glowing sonic wave arcs flanking left & right like the MX Studio launcher icon
        val waveInsetOuter = radius * 0.12f
        val waveInsetInner = radius * 0.25f
        val outerArcRect = Size((radius - waveInsetOuter) * 2f, (radius - waveInsetOuter) * 2f)
        val innerArcRect = Size((radius - waveInsetInner) * 2f, (radius - waveInsetInner) * 2f)
        val outerTopLeft = Offset(waveInsetOuter, waveInsetOuter)
        val innerTopLeft = Offset(waveInsetInner, waveInsetInner)

        val arcStroke = Stroke(width = radius * 0.095f, cap = StrokeCap.Round)
        val innerArcStroke = Stroke(width = radius * 0.075f, cap = StrokeCap.Round)

        // Left sound-wave arcs
        drawArc(
            color = primaryBright.copy(alpha = 0.85f),
            startAngle = 148f,
            sweepAngle = 64f,
            useCenter = false,
            topLeft = outerTopLeft,
            size = outerArcRect,
            style = arcStroke
        )
        drawArc(
            color = primaryMid.copy(alpha = 0.72f),
            startAngle = 154f,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = innerTopLeft,
            size = innerArcRect,
            style = innerArcStroke
        )

        // Right sound-wave arcs
        drawArc(
            color = primaryBright.copy(alpha = 0.85f),
            startAngle = -32f,
            sweepAngle = 64f,
            useCenter = false,
            topLeft = outerTopLeft,
            size = outerArcRect,
            style = arcStroke
        )
        drawArc(
            color = primaryMid.copy(alpha = 0.72f),
            startAngle = -26f,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = innerTopLeft,
            size = innerArcRect,
            style = innerArcStroke
        )

        // 4. 3D beveled metallic play triangle
        val triR = orbRadius * 0.44f
        val triOffsetX = cx + triR * 0.14f
        val p1 = Offset(triOffsetX - triR * 0.65f, cy - triR * 0.78f)
        val p2 = Offset(triOffsetX + triR * 0.90f, cy)
        val p3 = Offset(triOffsetX - triR * 0.65f, cy + triR * 0.78f)

        val shadowPath = Path().apply {
            moveTo(p1.x, p1.y + radius * 0.06f)
            lineTo(p2.x, p2.y + radius * 0.06f)
            lineTo(p3.x, p3.y + radius * 0.06f)
            close()
        }
        drawPath(
            path = shadowPath,
            color = Color.Black.copy(alpha = 0.65f)
        )

        val triPath = Path().apply {
            moveTo(p1.x, p1.y)
            lineTo(p2.x, p2.y)
            lineTo(p3.x, p3.y)
            close()
        }
        drawPath(
            path = triPath,
            brush = Brush.linearGradient(
                colors = listOf(primaryBright, primaryMid, primaryDark),
                start = p1,
                end = p3
            )
        )
        drawPath(
            path = triPath,
            color = Color.White.copy(alpha = 0.55f),
            style = Stroke(width = radius * 0.055f, join = StrokeJoin.Round)
        )
    }
}

/**
 * Floating circular resume orb matching the MX Studio OTT hero screenshots:
 * concentric dark obsidian rings, progress arc, glowing central play button,
 * and overlapping media-kind corner badge.
 */
@Composable
fun FloatingResumeOrb(
    progress: Float,
    primaryBright: Color,
    primaryMid: Color,
    primaryDark: Color,
    badgeIcon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(66.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Canvas(modifier = Modifier.size(66.dp)) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) / 2f

            // Ambient outer shadow & dark obsidian ring backing
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryMid.copy(alpha = 0.34f), Color(0xCC06090F), Color.Transparent),
                    center = Offset(cx, cy),
                    radius = r
                ),
                radius = r,
                center = Offset(cx, cy)
            )
            drawCircle(
                color = Color(0xEB0E131B),
                radius = r * 0.88f,
                center = Offset(cx, cy)
            )
            // Subtle concentric track ring
            val trackRadius = r * 0.81f
            drawCircle(
                color = Color.White.copy(alpha = 0.14f),
                radius = trackRadius,
                center = Offset(cx, cy),
                style = Stroke(width = 2.6.dp.toPx())
            )
            // Active progress arc around orb
            val sweep = (progress.coerceIn(0.08f, 1f)) * 360f
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(primaryDark, primaryBright, primaryMid, primaryDark)
                ),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(cx - trackRadius, cy - trackRadius),
                size = Size(trackRadius * 2f, trackRadius * 2f),
                style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
            )
            // Inner glowing solid play sphere
            val innerR = r * 0.56f
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(primaryBright, primaryMid, primaryDark),
                    start = Offset(cx - innerR, cy - innerR),
                    end = Offset(cx + innerR, cy + innerR)
                ),
                radius = innerR,
                center = Offset(cx, cy)
            )
            // Crisp dark play triangle inside
            val triR = innerR * 0.50f
            val tx = cx + triR * 0.12f
            val tri = Path().apply {
                moveTo(tx - triR * 0.62f, cy - triR * 0.78f)
                lineTo(tx + triR * 0.90f, cy)
                lineTo(tx - triR * 0.62f, cy + triR * 0.78f)
                close()
            }
            drawPath(path = tri, color = Color(0xFF06080D))
        }

        // Overlapping bottom-right media-kind corner chip
        Surface(
            color = primaryBright,
            shape = CircleShape,
            border = BorderStroke(2.dp, Color(0xFF06080D)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-2).dp, y = (-2).dp)
                .size(23.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = contentDescription,
                    tint = Color(0xFF06080D),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/**
 * Circular play button with subtle outer progress arc used inside the hero Continue Watching card.
 */
@Composable
fun HeroPlayRingButton(
    progress: Float,
    colorBright: Color,
    colorMid: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(54.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Canvas(modifier = Modifier.size(54.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = minOf(size.width, size.height) / 2f
            drawCircle(
                color = colorBright.copy(alpha = 0.25f),
                radius = r * 0.94f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )
            drawArc(
                color = colorBright,
                startAngle = -90f,
                sweepAngle = (progress.coerceIn(0.12f, 1f)) * 360f,
                useCenter = false,
                topLeft = Offset(cx - r * 0.94f, cy - r * 0.94f),
                size = Size(r * 1.88f, r * 1.88f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )
            drawCircle(
                brush = Brush.linearGradient(listOf(colorBright, colorMid)),
                radius = r * 0.78f,
                center = Offset(cx, cy)
            )
            val triR = r * 0.34f
            val tx = cx + triR * 0.14f
            val tri = Path().apply {
                moveTo(tx - triR * 0.62f, cy - triR * 0.78f)
                lineTo(tx + triR * 0.88f, cy)
                lineTo(tx - triR * 0.62f, cy + triR * 0.78f)
                close()
            }
            drawPath(path = tri, color = Color(0xFF06080D))
        }
    }
}

@Composable
fun ResumeControlDeck(
    resumeEnabled: Boolean,
    lastVideoItem: MediaItem?,
    lastAudioItem: MediaItem?,
    onToggleResumeEnabled: (Boolean) -> Unit,
    onResumeVideo: () -> Unit,
    onResumeAudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("resume_control_deck")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "RESUME PLAY",
                        color = MxTextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (resumeEnabled) {
                            "Auto-resume enabled"
                        } else {
                            "Paused · Toggle on or tap an icon"
                        },
                        color = if (resumeEnabled) MxEmerald else MxTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = resumeEnabled,
                    onCheckedChange = onToggleResumeEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MxCanvas,
                        checkedTrackColor = MxAmber,
                        uncheckedThumbColor = MxTextSecondary,
                        uncheckedTrackColor = MxSurface2
                    ),
                    modifier = Modifier.testTag("resume_play_enable_switch")
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val videoAmberBright = Color(0xFFFFE082)
                val videoAmberMid = Color(0xFFF59E0B)
                val videoAmberDark = Color(0xFFB45309)
                val vidProgress = if (lastVideoItem != null && lastVideoItem.durationSec > 0) {
                    (lastVideoItem.resumeSec / lastVideoItem.durationSec.toDouble()).toFloat().coerceIn(0f, 1f)
                } else 0f

                Surface(
                    color = MxSurface2,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, videoAmberMid.copy(alpha = 0.42f)),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onResumeVideo)
                        .testTag("resume_video_control_btn")
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.linearGradient(
                                    listOf(videoAmberMid.copy(alpha = 0.14f), Color.Transparent)
                                )
                            )
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIconPlayMedallion(
                                primaryBright = videoAmberBright,
                                primaryMid = videoAmberMid,
                                primaryDark = videoAmberDark,
                                ringGlow = videoAmberMid,
                                size = 38.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Video",
                                    color = videoAmberBright,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = lastVideoItem?.title ?: "No video yet",
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val vidPos = if (lastVideoItem != null && lastVideoItem.resumeSec > 0.5) {
                                    SubtitleParser.formatDuration(lastVideoItem.resumeSec.toInt())
                                } else "Ready"
                                Text(text = vidPos, color = MxTextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (vidProgress > 0.01f) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { vidProgress },
                                color = videoAmberMid,
                                trackColor = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                        }
                    }
                }

                val musicMintBright = Color(0xFF6EE7B7)
                val musicEmeraldMid = Color(0xFF10B981)
                val musicCyanDeep = Color(0xFF0E7490)
                val musicGlow = Color(0xFF06B6D4)
                val audProgress = if (lastAudioItem != null && lastAudioItem.durationSec > 0) {
                    (lastAudioItem.resumeSec / lastAudioItem.durationSec.toDouble()).toFloat().coerceIn(0f, 1f)
                } else 0f

                Surface(
                    color = MxSurface2,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, musicGlow.copy(alpha = 0.42f)),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onResumeAudio)
                        .testTag("resume_music_control_btn")
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.linearGradient(
                                    listOf(musicGlow.copy(alpha = 0.14f), Color.Transparent)
                                )
                            )
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIconPlayMedallion(
                                primaryBright = musicMintBright,
                                primaryMid = musicEmeraldMid,
                                primaryDark = musicCyanDeep,
                                ringGlow = musicGlow,
                                size = 38.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Music",
                                    color = musicMintBright,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = lastAudioItem?.title ?: "No song yet",
                                    color = MxTextPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val audPos = if (lastAudioItem != null && lastAudioItem.resumeSec > 0.5) {
                                    SubtitleParser.formatDuration(lastAudioItem.resumeSec.toInt())
                                } else "Ready"
                                Text(text = audPos, color = MxTextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (audProgress > 0.01f) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { audProgress },
                                color = musicEmeraldMid,
                                trackColor = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier.fillMaxWidth().height(3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
