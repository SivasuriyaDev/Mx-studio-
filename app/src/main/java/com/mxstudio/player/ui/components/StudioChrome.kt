package com.mxstudio.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mxstudio.player.ui.theme.JetBrainsMonoFamily
import com.mxstudio.player.ui.theme.ManropeFontFamily
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxAmberLight
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.OutfitFontFamily

fun Modifier.studioTopGlow(accent: Color, strength: Float = 0.16f): Modifier = drawBehind {
    val radius = maxOf(size.width, size.height) * 0.9f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                accent.copy(alpha = strength),
                accent.copy(alpha = strength * 0.25f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.18f, -size.height * 0.08f),
            radius = radius
        ),
        radius = radius,
        center = Offset(size.width * 0.18f, -size.height * 0.08f)
    )
}

@Composable
fun MxStudioHeader(
    title: String,
    subtitlePrefix: String,
    modifier: Modifier = Modifier,
    eyebrow: String = "MX STUDIO  ·  OTT",
    subtitleHighlight: String? = "Device Storage",
    accentColor: Color = MxAmberLight,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("studio_header_back_button")
            ) {
                Surface(
                    color = MxSurface2,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MxBorderStrong),
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MxTextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = eyebrow,
                    color = accentColor,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 1.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = title,
                color = MxTextPrimary,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            val subtitle = buildAnnotatedString {
                withStyle(SpanStyle(color = MxTextSecondary)) {
                    append(subtitlePrefix)
                }
                if (!subtitleHighlight.isNullOrBlank()) {
                    withStyle(SpanStyle(color = MxTextMuted)) {
                        append("  ·  ")
                    }
                    withStyle(SpanStyle(color = accentColor.copy(alpha = 0.92f))) {
                        append(subtitleHighlight)
                    }
                }
            }
            Text(
                text = subtitle,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = trailing
            )
        }
    }
}

@Composable
fun MxPillSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MxAmberLight
) {
    val active = query.isNotBlank()
    Surface(
        color = if (active) MxSurface2 else MxSurface1,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (active) accentColor.copy(alpha = 0.55f) else MxBorderStrong
        ),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, end = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = if (active) accentColor else MxTextMuted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = MxTextMuted,
                        fontFamily = ManropeFontFamily,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MxTextPrimary,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(accentColor),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = MxTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MxSortLayoutDspBar(
    sortLabel: String,
    isGridView: Boolean,
    onSortClick: () -> Unit,
    onSelectGrid: (Boolean) -> Unit,
    onOpenDsp: () -> Unit,
    modifier: Modifier = Modifier,
    sortMenuContent: @Composable () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            Surface(
                color = MxSurface1,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MxBorderStrong),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onSortClick)
                    .testTag("sort_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Sort: $sortLabel",
                        color = MxTextPrimary,
                        fontFamily = ManropeFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Sort options",
                        tint = MxTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            sortMenuContent()
        }

        // Segmented Grid / List Toggle
        Surface(
            color = MxSurface1,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MxBorderStrong)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(3.dp)
            ) {
                val gridActive = isGridView
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(width = 40.dp, height = 40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (gridActive) Color.White else Color.Transparent)
                        .clickable { onSelectGrid(true) }
                        .testTag("layout_grid_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.GridView,
                        contentDescription = "Grid view",
                        tint = if (gridActive) Color(0xFF0A0D12) else MxTextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(width = 40.dp, height = 40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (!gridActive) Color.White else Color.Transparent)
                        .clickable { onSelectGrid(false) }
                        .testTag("layout_list_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ViewList,
                        contentDescription = "List view",
                        tint = if (!gridActive) Color(0xFF0A0D12) else MxTextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // DSP Studio Pill
        Surface(
            color = Color(0xFF081B22),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MxCyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(onClick = onOpenDsp)
                .testTag("toolbar_dsp_button")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Open Audio DSP Studio",
                    tint = MxCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "DSP",
                    color = MxCyan,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
fun MxCountFilterChip(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    leadingIconTint: Color = MxAmberLight
) {
    Surface(
        color = if (selected) Color.White else MxSurface1,
        shape = CircleShape,
        border = if (selected) null else BorderStroke(1.dp, MxBorderStrong),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (selected) Color(0xFF0A0D12) else leadingIconTint,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = label,
                color = if (selected) Color(0xFF0A0D12) else MxTextPrimary,
                fontFamily = ManropeFontFamily,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = 13.sp,
                maxLines = 1
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    color = if (selected) Color(0xFF334155) else MxTextMuted,
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun QuickAddActionDialog(
    onDismiss: () -> Unit,
    onScanFolder: () -> Unit,
    onOpenFile: () -> Unit,
    onPickGallery: () -> Unit,
    onOpenStreamUrl: () -> Unit,
    onCreatePlaylist: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MxSurface1,
        title = {
            Text(
                text = "Quick Add Media",
                color = MxTextPrimary,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAddOptionRow(
                    icon = Icons.Filled.CreateNewFolder,
                    tint = MxCyan,
                    title = "Scan Device Folder",
                    subtitle = "Auto-detect local videos & music",
                    tag = "quick_add_scan_folder",
                    onClick = { onDismiss(); onScanFolder() }
                )
                QuickAddOptionRow(
                    icon = Icons.Filled.FolderOpen,
                    tint = MxAmberLight,
                    title = "Open Media File",
                    subtitle = "Pick MKV, MP4, FLAC, or MP3",
                    tag = "quick_add_open_file",
                    onClick = { onDismiss(); onOpenFile() }
                )
                QuickAddOptionRow(
                    icon = Icons.Filled.PhotoLibrary,
                    tint = MxEmerald,
                    title = "Pick from Gallery",
                    subtitle = "Import videos with zero storage perms",
                    tag = "quick_add_gallery",
                    onClick = { onDismiss(); onPickGallery() }
                )
                QuickAddOptionRow(
                    icon = Icons.Filled.Link,
                    tint = MxAmber,
                    title = "Open Stream URL",
                    subtitle = "Direct HTTP, HLS, DASH or YouTube",
                    tag = "quick_add_stream_url",
                    onClick = { onDismiss(); onOpenStreamUrl() }
                )
                QuickAddOptionRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    tint = MxTextPrimary,
                    title = "Create Playlist",
                    subtitle = "Group videos and music tracks",
                    tag = "quick_add_create_playlist",
                    onClick = { onDismiss(); onCreatePlaylist() }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MxTextSecondary)
            }
        }
    )
}

@Composable
private fun QuickAddOptionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        color = MxSurface2,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MxBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.14f))
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MxTextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = MxTextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
