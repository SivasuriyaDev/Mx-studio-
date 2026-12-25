package com.mxstudio.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mxstudio.player.player.TorrentPhase
import com.mxstudio.player.player.TorrentStreamState
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import java.util.Locale

@Composable
fun TorrentBufferingDialog(
    state: TorrentStreamState,
    onCancel: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val isError = state.phase == TorrentPhase.ERROR
    val accent = when (state.phase) {
        TorrentPhase.ERROR -> MxRose
        TorrentPhase.BUFFERING -> MxEmerald
        TorrentPhase.CONNECTING_PEERS -> MxCyan
        else -> MxAmberLight
    }
    val phaseLabel = when (state.phase) {
        TorrentPhase.FETCHING_METADATA -> "Fetching torrent metadata..."
        TorrentPhase.CONNECTING_PEERS -> "Connecting to peers & seeders..."
        TorrentPhase.BUFFERING -> "Buffering sequential video..."
        TorrentPhase.READY -> "Starting playback..."
        TorrentPhase.ERROR -> "Torrent Stream Unavailable"
        TorrentPhase.IDLE -> ""
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
    ) {
        Surface(
            color = MxSurface1,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("torrent_buffering_dialog")
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f))
                    ) {
                        if (isError) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Torrent error",
                                tint = accent,
                                modifier = Modifier.size(24.dp)
                            )
                        } else {
                            CircularProgressIndicator(
                                color = accent,
                                strokeWidth = 2.6.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = phaseLabel,
                            color = accent,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = state.title.ifBlank { "In-App Torrent Stream" },
                            color = MxTextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isError) {
                    Text(
                        text = state.errorMessage ?: "Could not buffer this torrent. Try a Direct HTTP link or open externally.",
                        color = MxTextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    if (state.fileName.isNotBlank()) {
                        Surface(
                            color = MxSurface2,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MxBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDownload,
                                    contentDescription = null,
                                    tint = MxCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = state.fileName,
                                    color = MxTextSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (state.fileSizeBytes > 0L) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = formatTorrentBytes(state.fileSizeBytes),
                                        color = MxTextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (state.phase == TorrentPhase.BUFFERING && state.progressPercent > 0) {
                            LinearProgressIndicator(
                                progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                                color = accent,
                                trackColor = MxSurface2,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                color = accent,
                                trackColor = MxSurface2,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (state.phase == TorrentPhase.BUFFERING) {
                                    "Buffer ${state.progressPercent}% (${formatTorrentBytes(state.bufferedBytes)})"
                                } else {
                                    "Preparing sequential stream..."
                                },
                                color = MxTextMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                            Text(
                                text = "${formatTorrentBytes(state.downloadSpeedBps)}/s",
                                color = MxAmberLight,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TorrentStatChip(
                            icon = Icons.Filled.SupervisorAccount,
                            label = "Seeders",
                            value = "${state.seeders}",
                            tint = if (state.seeders > 0) MxEmerald else MxTextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        TorrentStatChip(
                            icon = Icons.Filled.SupervisorAccount,
                            label = "Peers",
                            value = "${state.peers}",
                            tint = if (state.peers > 0) MxCyan else MxTextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        TorrentStatChip(
                            icon = Icons.Filled.Speed,
                            label = "Speed",
                            value = formatTorrentSpeedShort(state.downloadSpeedBps),
                            tint = MxAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        border = BorderStroke(1.dp, MxBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("torrent_cancel_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            tint = MxTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Cancel", color = MxTextPrimary, maxLines = 1)
                    }
                    if (!state.magnetFallbackUri.isNullOrBlank()) {
                        Button(
                            onClick = onOpenExternal,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isError) MxAmber else MxSurface2,
                                contentColor = if (isError) MxCanvas else MxCyan
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("torrent_external_btn")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("External", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TorrentStatChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MxSurface2,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                color = MxTextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = label,
                color = MxTextMuted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

private fun formatTorrentBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

private fun formatTorrentSpeedShort(bps: Long): String {
    if (bps <= 0L) return "0K"
    val kb = bps / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0fK", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1fM", mb)
}
