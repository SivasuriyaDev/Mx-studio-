package com.mxstudio.player.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mxstudio.player.model.AppLanguage
import com.mxstudio.player.model.BufferProfile
import com.mxstudio.player.model.ConnectivitySettings
import com.mxstudio.player.model.DecoderMode
import com.mxstudio.player.model.DnsProtocol
import com.mxstudio.player.model.DnsProviderId
import com.mxstudio.player.model.MirrorStatusItem
import com.mxstudio.player.model.PlayerSettings
import com.mxstudio.player.model.ScraperConfigPayload
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.mxstudio.player.ui.MxUiState
import com.mxstudio.player.ui.components.MxStudioHeader
import com.mxstudio.player.ui.components.studioTopGlow
import com.mxstudio.player.ui.theme.MxAmber
import com.mxstudio.player.ui.theme.MxBlue
import com.mxstudio.player.ui.theme.MxBorder
import com.mxstudio.player.ui.theme.MxBorderStrong
import com.mxstudio.player.ui.theme.MxCanvas
import com.mxstudio.player.ui.theme.MxCyan
import com.mxstudio.player.ui.theme.MxEmerald
import com.mxstudio.player.ui.theme.MxRose
import com.mxstudio.player.ui.theme.MxSurface1
import com.mxstudio.player.ui.theme.MxSurface2
import com.mxstudio.player.ui.theme.MxTextMuted
import com.mxstudio.player.ui.theme.MxTextPrimary
import com.mxstudio.player.ui.theme.MxTextSecondary
import com.mxstudio.player.ui.theme.OutfitFontFamily

@Composable
fun SettingsScreen(
    uiState: MxUiState,
    onSetLanguage: (AppLanguage) -> Unit,
    onUpdateSettings: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onConnectSafTree: (Uri) -> Unit,
    onRescanSafTree: () -> Unit,
    onOpenAudioStudio: () -> Unit,
    onUpdateConnectivity: (ConnectivitySettings) -> Unit,
    onRunDnsProbe: () -> Unit,
    onRunDiagnostic: (String) -> Unit,
    onRunHealthSweep: () -> Unit,
    onClearLogs: () -> Unit,
    onRefreshMirrors: (String?) -> Unit,
    onConfigureMirror: (String, String?, Boolean) -> Unit,
    onSaveScraperConfig: (ScraperConfigPayload) -> Unit,
    onRequestMediaPermission: () -> Unit = {}
) {
    val strings = uiState.strings
    val settings = uiState.persisted.settings
    val conn = uiState.connectivitySettings
    var diagUrl by remember { mutableStateOf("https://cloudflare-dns.com/") }
    var editMirrorTarget by remember { mutableStateOf<MirrorStatusItem?>(null) }

    val safTreeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onConnectSafTree(uri)
    }

    LazyColumn(
        contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(MxCanvas)
            .studioTopGlow(MxBlue, strength = 0.14f)
    ) {
        item {
            MxStudioHeader(
                title = strings.settingsTitle,
                eyebrow = "PREFERENCES  ·  ENGINE",
                subtitlePrefix = strings.settingsSubtitle,
                subtitleHighlight = null,
                accentColor = MxBlue
            )
        }

        // 1. Multi-Language Selector
        item {
            SettingsCard(title = "App Language", icon = { Icon(Icons.Filled.Language, contentDescription = null, tint = MxAmber) }) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AppLanguage.entries) { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onSetLanguage(lang) },
                            label = { Text("${lang.nativeLabel} (${lang.code.uppercase()})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MxAmber.copy(alpha = 0.2f),
                                selectedLabelColor = MxAmber
                            )
                        )
                    }
                }
            }
        }

        // 2. Media Permission Auto-Scan & SAF Storage
        item {
            SettingsCard(title = strings.storageBannerTitle, icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = MxCyan) }) {
                Text(
                    text = when {
                        uiState.hasMediaPermission && uiState.persisted.connectedTreeUri != null ->
                            "Auto-scan active (media permission + SAF folder linked)"
                        uiState.hasMediaPermission ->
                            "Auto-scan active via media permission"
                        uiState.persisted.connectedTreeUri != null ->
                            "Folder linked via SAF persistent permission"
                        else ->
                            "No media permission or storage folder linked yet"
                    },
                    color = MxTextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!uiState.hasMediaPermission) {
                        item {
                            Button(
                                onClick = onRequestMediaPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = MxCyan, contentColor = MxCanvas),
                                modifier = Modifier.testTag("settings_allow_media_button")
                            ) { Text("Allow Media Access") }
                        }
                    }
                    item {
                        if (uiState.hasMediaPermission) {
                            OutlinedButton(onClick = { safTreeLauncher.launch(null) }) {
                                Text("Select Folder", color = MxCyan)
                            }
                        } else {
                            OutlinedButton(onClick = { safTreeLauncher.launch(null) }) {
                                Text(strings.connectStorageBtn, color = MxCyan)
                            }
                        }
                    }
                    if (uiState.hasMediaPermission || uiState.persisted.connectedTreeUri != null) {
                        item {
                            Button(
                                onClick = onRescanSafTree,
                                colors = ButtonDefaults.buttonColors(containerColor = MxCyan, contentColor = MxCanvas),
                                modifier = Modifier.testTag("settings_rescan_media_button")
                            ) { Text("Re-Scan") }
                        }
                    }
                }
            }
        }

        // 3. Player & Decoder Preferences
        item {
            SettingsCard(title = "Playback & Hardware Decoder", icon = { Icon(Icons.Filled.Build, contentDescription = null, tint = MxEmerald) }) {
                Text("Default Decoder", color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DecoderMode.entries) { mode ->
                        FilterChip(
                            selected = settings.defaultDecoder == mode,
                            onClick = { onUpdateSettings { it.copy(defaultDecoder = mode) } },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MxEmerald.copy(alpha = 0.2f), selectedLabelColor = MxEmerald)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Buffer Profile", color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(BufferProfile.entries) { prof ->
                        FilterChip(
                            selected = settings.bufferProfile == prof,
                            onClick = { onUpdateSettings { it.copy(bufferProfile = prof) } },
                            label = { Text(if (prof == BufferProfile.SMOOTH) "Smooth" else "Fast") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MxAmber.copy(alpha = 0.2f), selectedLabelColor = MxAmber)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Double-Tap Seek Step", color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(5, 10, 15, 30)) { sec ->
                        FilterChip(
                            selected = settings.seekStepSec == sec,
                            onClick = { onUpdateSettings { it.copy(seekStepSec = sec) } },
                            label = { Text("${sec}s") }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Resume Playback Position", color = MxTextPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.resumePlayback,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(resumePlayback = v) } }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Subtitles (On / Off)", color = MxTextPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.subtitlesEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(subtitlesEnabled = v) } },
                        modifier = Modifier.testTag("settings_subtitles_switch")
                    )
                }
            }
        }

        // 4. Audio DSP Studio Launch Card
        item {
            SettingsCard(title = "Audio DSP Studio", icon = { Icon(Icons.Filled.Equalizer, contentDescription = null, tint = MxCyan) }) {
                Text(
                    "Active Profile: ${uiState.persisted.dspState.profileId.uppercase()} · 10-Band EQ, Sub-Bass, Tube Amp & Spatializer",
                    color = MxTextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onOpenAudioStudio,
                    colors = ButtonDefaults.buttonColors(containerColor = MxCyan, contentColor = MxCanvas),
                    modifier = Modifier.testTag("settings_open_dsp_btn")
                ) {
                    Text("Open Audio Studio")
                }
            }
        }

        // 5. Connectivity & DoH / DoT Bypass Engine
        item {
            SettingsCard(title = "Connectivity & DoH/DoT DNS", icon = { Icon(Icons.Filled.Dns, contentDescription = null, tint = MxAmber) }) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Enable Custom DoH / DoT DNS", color = MxTextPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = conn.masterEnabled,
                        onCheckedChange = { onUpdateConnectivity(conn.copy(masterEnabled = it)) },
                        modifier = Modifier.testTag("connectivity_master_switch")
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text("Protocol", color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DnsProtocol.entries) { proto ->
                        FilterChip(
                            selected = conn.dnsProtocol == proto,
                            onClick = { onUpdateConnectivity(conn.copy(dnsProtocol = proto)) },
                            label = { Text(proto.wire.uppercase()) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MxCyan.copy(alpha = 0.2f), selectedLabelColor = MxCyan)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("DNS Provider", color = MxTextSecondary, style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DnsProviderId.entries) { prov ->
                        FilterChip(
                            selected = conn.preferredDnsProvider == prov,
                            onClick = { onUpdateConnectivity(conn.copy(preferredDnsProvider = prov)) },
                            label = { Text(prov.label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MxAmber.copy(alpha = 0.2f), selectedLabelColor = MxAmber)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRunDnsProbe) { Text("Benchmark DNS", color = MxCyan) }
                    OutlinedButton(onClick = onRunHealthSweep) { Text("Health Sweep", color = MxEmerald) }
                }

                if (uiState.dnsHealthList.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    uiState.dnsHealthList.forEach { h ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(
                                imageVector = if (h.reachable) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                contentDescription = null,
                                tint = if (h.reachable) MxEmerald else MxRose,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${h.provider.label}: ${if (h.reachable) "${h.latencyMs}ms" else (h.error ?: "Failed")}",
                                color = MxTextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = diagUrl,
                        onValueChange = { diagUrl = it },
                        label = { Text("Test URL Reachability") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onRunDiagnostic(diagUrl) },
                        enabled = !uiState.diagnosticRunning,
                        colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
                    ) {
                        if (uiState.diagnosticRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MxCanvas)
                        } else {
                            Text("Test")
                        }
                    }
                }
                uiState.diagnosticResult?.let { res ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (res.reachable) "OK HTTP ${res.httpCode} (${res.latencyMs}ms) via ${res.resolvedVia}" else "Unreachable: ${res.error ?: "HTTP ${res.httpCode}"}",
                        color = if (res.reachable) MxEmerald else MxRose,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (uiState.connectivityLogs.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Recent Network Logs", color = MxTextMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onClearLogs) { Text("Clear", color = MxRose) }
                    }
                    uiState.connectivityLogs.take(5).forEach { log ->
                        Text(
                            text = "[${log.category}] ${log.message}",
                            color = MxTextMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 6. Active Movie Mirrors & Scraper Config
        item {
            SettingsCard(
                title = "Movie Mirrors & Scraper",
                icon = { Icon(Icons.Filled.Public, contentDescription = null, tint = MxCyan) },
                trailing = {
                    IconButton(onClick = { onRefreshMirrors(null) }, enabled = !uiState.mirrorsRefreshing) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Verify mirrors", tint = MxAmber)
                    }
                }
            ) {
                uiState.mirrorsStatus.forEach { m ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editMirrorTarget = m }
                            .padding(vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${m.label} · ${if (m.configured) "Manual" else "Default"}",
                                color = MxTextPrimary,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(m.origin, color = MxCyan, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { editMirrorTarget = m }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit mirror URL", tint = MxTextSecondary)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val sc = uiState.scraperConfig
                Text(
                    "Scraper Timeout: ${sc.timeoutMs}ms · Retries: ${sc.maxRetries}",
                    color = MxTextMuted,
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    listOf(10000, 15000, 25000).forEach { ms ->
                        FilterChip(
                            selected = sc.timeoutMs == ms,
                            onClick = { onSaveScraperConfig(sc.copy(timeoutMs = ms)) },
                            label = { Text("${ms / 1000}s") }
                        )
                    }
                }
            }
        }
    }

    editMirrorTarget?.let { m ->
        var originInput by remember(m.source) { mutableStateOf(m.origin) }
        AlertDialog(
            onDismissRequest = { editMirrorTarget = null },
            containerColor = MxSurface1,
            title = { Text("Configure ${m.label} Mirror", color = MxTextPrimary) },
            text = {
                OutlinedTextField(
                    value = originInput,
                    onValueChange = { originInput = it },
                    label = { Text("Mirror Origin (https://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConfigureMirror(m.source, originInput, false)
                        editMirrorTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MxAmber, contentColor = MxCanvas)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    onConfigureMirror(m.source, null, true)
                    editMirrorTarget = null
                }) { Text("Reset Default", color = MxRose) }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        color = MxSurface1,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MxBorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MxSurface2)
                        .border(1.dp, MxBorder, RoundedCornerShape(10.dp))
                ) {
                    icon()
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    title,
                    color = MxTextPrimary,
                    fontFamily = OutfitFontFamily,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (trailing != null) trailing()
            }
            HorizontalDivider(
                color = MxBorder,
                modifier = Modifier.padding(vertical = 12.dp)
            )
            content()
        }
    }
}
