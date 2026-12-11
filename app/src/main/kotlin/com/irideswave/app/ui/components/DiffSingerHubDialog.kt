package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.model.DiffSingerOnlineCatalog
import com.irideswave.model.InstalledDiffSingerVocoder
import com.irideswave.model.OpenUtauVoicebank
import com.irideswave.model.VocalBackendKind
import com.irideswave.model.VocalDownloadItem
import com.irideswave.model.VocalDownloadProgress

/**
 * OpenUtau DiffSinger Neural Voicebank & Vocoder Hub Dialog:
 *  - One-click download of official OpenVPI NSF-HiFiGAN / PC-NSF-HiFiGAN / Kouon neural vocoders (.oudep)
 *  - One-click download of open-source DiffSinger voicebanks (Chiaki Multilingual ZH/JA/EN, SPORE, etc.)
 *  - Direct custom URL downloader & local .zip / .oudep / .onnx importer
 *  - DiffSinger diffusion steps quality selector (6 / 10 / 20 steps)
 */
@Composable
fun DiffSingerHubDialog(
    isZh: Boolean,
    diffSingerSteps: Int,
    installedVocoders: List<InstalledDiffSingerVocoder>,
    installedVoicebanks: List<OpenUtauVoicebank>,
    downloadProgress: VocalDownloadProgress?,
    missingVocoderHint: String?,
    onChangeSteps: (Int) -> Unit,
    onDownloadItem: (VocalDownloadItem) -> Unit,
    onDownloadCustomUrl: (url: String, isVocoder: Boolean) -> Unit,
    onImportLocalFile: () -> Unit,
    onDeleteVocoder: (String) -> Unit,
    onDeleteVoicebank: (OpenUtauVoicebank) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val accentVocal = Color(0xFFD492B4L)
    val accentNeural = Color(0xFFA596C4L)
    var customUrl by remember { mutableStateOf("") }
    var customIsVocoder by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        ScaledUiOverlay {
            val shape = StudioRoundedShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .widthIn(max = 680.dp)
                    .fillMaxHeight(0.86f)
                    .clip(shape)
                    .background(p.bgElevated)
                    .glassBorder(shape)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(uiSpacing(12.dp))
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = accentVocal, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                text = if (isZh) "OpenUtau DiffSinger 神经声库与声码器中心" else "OpenUtau DiffSinger Voicebank & Vocoder Hub",
                                color = p.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isZh) {
                                    "真实神经网络歌声合成（ONNX Runtime）· 先装 1 个声码器，再装任意 DiffSinger 声库即可告别电子音"
                                } else {
                                    "Real neural singing synthesis (ONNX Runtime) · Install 1 neural vocoder + any DiffSinger voicebank"
                                },
                                color = p.textSecondary,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = p.textSecondary, modifier = Modifier.size(18.dp))
                    }
                }

                // Missing vocoder contextual alert
                if (!missingVocoderHint.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(12.dp))
                            .background(p.accentAmber.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isZh) {
                                "当前 DiffSinger 声库需要神经声码器（$missingVocoderHint），请点击下方「NSF-HiFiGAN 44.1k」一键下载安装。"
                            } else {
                                "Current DiffSinger voicebank requires vocoder ($missingVocoderHint). Tap NSF-HiFiGAN 44.1k below to install."
                            },
                            color = p.accentAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Active download progress banner
                downloadProgress?.let { dl ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(14.dp))
                            .background(accentNeural.copy(alpha = 0.15f))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(uiSpacing(6.dp))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${dl.title} · ${dl.statusText}",
                                color = p.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            val mbDone = dl.downloadedBytes / (1024f * 1024f)
                            val mbLabel = if (dl.totalBytes > 0L) {
                                val mbTot = dl.totalBytes / (1024f * 1024f)
                                "%.1f / %.1f MB".format(mbDone, mbTot)
                            } else {
                                "%.1f MB".format(mbDone)
                            }
                            Text(mbLabel, color = accentVocal, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp)
                        }
                        if (dl.progressFraction >= 0f) {
                            LinearProgressIndicator(
                                progress = { dl.progressFraction },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(StudioRoundedShape(3.dp)),
                                color = accentVocal,
                                trackColor = p.bgSurface
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(StudioRoundedShape(3.dp)),
                                color = accentVocal,
                                trackColor = p.bgSurface
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(uiSpacing(12.dp))
                ) {
                    // Quality / Steps bar + Local Import button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.bgSurface)
                            .padding(horizontal = 12.dp, vertical = uiSpacing(9.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (isZh) "推理步数:" else "Steps:",
                                color = p.textSecondary,
                                fontSize = 11.sp
                            )
                            listOf(6 to (if (isZh) "6 极速" else "6 Fast"), 10 to (if (isZh) "10 推荐" else "10 Bal"), 20 to (if (isZh) "20 精修" else "20 HQ")).forEach { (st, lbl) ->
                                val active = diffSingerSteps == st
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(9.dp))
                                        .background(if (active) accentNeural else p.bgCanvasAlt)
                                        .clickable { onChangeSteps(st) }
                                        .padding(horizontal = 9.dp, vertical = uiSpacing(4.dp))
                                ) {
                                    Text(lbl, color = if (active) Color.White else p.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(StudioRoundedShape(10.dp))
                                .background(accentVocal.copy(alpha = 0.22f))
                                .clickable(enabled = downloadProgress == null) { onImportLocalFile() }
                                .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = accentVocal, modifier = Modifier.size(14.dp))
                            Text(
                                text = if (isZh) "导入本地 .zip / .oudep" else "Import .zip / .oudep",
                                color = accentVocal,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // SECTION 1: Neural Vocoders
                    Text(
                        text = if (isZh) "① 神经声码器（DiffSinger 必需 · 已安装 ${installedVocoders.size} 个）" else "1. Neural Vocoders (Required for DiffSinger · ${installedVocoders.size} installed)",
                        color = p.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    DiffSingerOnlineCatalog.vocoders.forEach { item ->
                        val installedMatch = installedVocoders.firstOrNull {
                            it.id.contains(item.fileName.substringBeforeLast('.'), true) ||
                                it.name.contains(item.fileName.substringBeforeLast('.'), true) ||
                                item.fileName.contains(it.name, true)
                        }
                        DownloadCatalogRow(
                            item = item,
                            isZh = isZh,
                            isInstalled = installedMatch != null,
                            busy = downloadProgress != null,
                            accent = accentNeural,
                            onDownload = { onDownloadItem(item) },
                            onDelete = installedMatch?.let { v -> { onDeleteVocoder(v.id) } }
                        )
                    }

                    // SECTION 2: Open-Source DiffSinger Voicebanks
                    val installedDsBanks = installedVoicebanks.filter { it.backend == VocalBackendKind.OPENUTAU_DIFFSINGER }
                    Text(
                        text = if (isZh) "② 开源 DiffSinger 神经声库（已安装 ${installedDsBanks.size} 个）" else "2. Open-Source DiffSinger Voicebanks (${installedDsBanks.size} installed)",
                        color = p.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    DiffSingerOnlineCatalog.voicebanks.forEach { item ->
                        val key = item.fileName.substringBeforeLast('.').lowercase()
                        val installedMatch = installedDsBanks.firstOrNull {
                            it.id.lowercase().contains(key.take(6)) || it.name.lowercase().contains(key.take(6))
                        }
                        DownloadCatalogRow(
                            item = item,
                            isZh = isZh,
                            isInstalled = installedMatch != null,
                            busy = downloadProgress != null,
                            accent = accentVocal,
                            onDownload = { onDownloadItem(item) },
                            onDelete = installedMatch?.let { vb -> { onDeleteVoicebank(vb) } }
                        )
                    }

                    // Installed custom imported DiffSinger / UTAU voicebanks list
                    val otherExternalBanks = installedVoicebanks.filter { !it.isBundled }
                    if (otherExternalBanks.isNotEmpty()) {
                        Text(
                            text = if (isZh) "已安装的外部声库 (${otherExternalBanks.size})" else "Installed External Voicebanks (${otherExternalBanks.size})",
                            color = p.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        otherExternalBanks.forEach { vb ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(StudioRoundedShape(12.dp))
                                    .background(p.bgSurface)
                                    .padding(horizontal = 12.dp, vertical = uiSpacing(8.dp)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(vb.name, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${vb.language} · ${vb.author}", color = p.textMuted, fontSize = 10.sp)
                                }
                                IconButton(onClick = { onDeleteVoicebank(vb) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = p.accentArm, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // SECTION 3: Custom direct URL download
                    Text(
                        text = if (isZh) "③ 自定义直链下载（支持任意 OpenUtau DiffSinger .zip / .oudep 链接）" else "3. Custom Direct URL Download (.zip / .oudep / .onnx)",
                        color = p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.bgSurface)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(uiSpacing(8.dp))
                    ) {
                        OutlinedTextField(
                            value = customUrl,
                            onValueChange = { customUrl = it },
                            placeholder = {
                                Text(
                                    text = if (isZh) "粘贴 GitHub / HuggingFace / 直链 .zip 或 .oudep 地址" else "Paste direct .zip / .oudep / .onnx URL",
                                    fontSize = 11.sp,
                                    color = p.textMuted
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accentVocal,
                                unfocusedBorderColor = p.borderHairline,
                                focusedTextColor = p.textPrimary,
                                unfocusedTextColor = p.textPrimary
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(false to (if (isZh) "声库 (.zip)" else "Voicebank"), true to (if (isZh) "声码器 (.oudep/.onnx)" else "Vocoder")).forEach { (isV, lbl) ->
                                    val sel = customIsVocoder == isV
                                    Box(
                                        modifier = Modifier
                                            .clip(StudioRoundedShape(9.dp))
                                            .background(if (sel) accentNeural else p.bgCanvasAlt)
                                            .clickable { customIsVocoder = isV }
                                            .padding(horizontal = 10.dp, vertical = uiSpacing(5.dp))
                                    ) {
                                        Text(lbl, color = if (sel) Color.White else p.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(StudioRoundedShape(10.dp))
                                    .background(if (customUrl.startsWith("http") && downloadProgress == null) accentVocal else p.bgCanvasAlt)
                                    .clickable(enabled = customUrl.startsWith("http") && downloadProgress == null) {
                                        onDownloadCustomUrl(customUrl.trim(), customIsVocoder)
                                    }
                                    .padding(horizontal = 14.dp, vertical = uiSpacing(6.dp))
                            ) {
                                Text(
                                    text = if (isZh) "开始下载" else "Download",
                                    color = if (customUrl.startsWith("http") && downloadProgress == null) Color.White else p.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadCatalogRow(
    item: VocalDownloadItem,
    isZh: Boolean,
    isInstalled: Boolean,
    busy: Boolean,
    accent: Color,
    onDownload: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(14.dp))
            .background(p.bgSurface)
            .padding(horizontal = 12.dp, vertical = uiSpacing(10.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(uiSpacing(2.dp))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isZh) item.titleZh else item.titleEn,
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (isZh) item.subtitleZh else item.subtitleEn,
                color = p.textSecondary,
                fontSize = 10.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${item.sizeLabel} · ${item.licenseLabel}",
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp
            )
        }

        if (isInstalled) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = p.accentPlay, modifier = Modifier.size(15.dp))
                Text(if (isZh) "已安装" else "Installed", color = p.accentPlay, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                if (onDelete != null) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete", tint = p.textMuted, modifier = Modifier.size(15.dp))
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(StudioRoundedShape(10.dp))
                    .background(if (!busy) accent.copy(alpha = 0.24f) else p.bgCanvasAlt)
                    .clickable(enabled = !busy) { onDownload() }
                    .padding(horizontal = 10.dp, vertical = uiSpacing(6.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, tint = if (!busy) accent else p.textMuted, modifier = Modifier.size(14.dp))
                Text(
                    text = if (isZh) "下载" else "Get",
                    color = if (!busy) accent else p.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
