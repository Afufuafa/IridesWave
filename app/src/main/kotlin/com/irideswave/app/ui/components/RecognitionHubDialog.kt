package com.irideswave.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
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
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.InstalledRecognitionModel
import com.irideswave.model.RecognitionDownloadProgress
import com.irideswave.model.RecognitionModelCatalog
import com.irideswave.model.RecognitionModelCategory
import com.irideswave.model.RecognitionModelSpec

/**
 * Categorized Local ONNX Model Hub Dialog:
 *  - Grouped by output type: MIDI / Vocal Pitch / Lyrics ASR / Audio Process (Denoise, De-reverb, Vocal Extract).
 *  - One-click download & removal with specialty descriptions, licenses, sizes, and live progress.
 */
@Composable
fun RecognitionHubDialog(
    isZh: Boolean,
    installedModels: List<InstalledRecognitionModel>,
    downloadProgress: RecognitionDownloadProgress?,
    initialCategory: RecognitionModelCategory? = null,
    onDownloadModel: (RecognitionModelSpec) -> Unit,
    onDeleteModel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val accentRecog = Color(0xFF8AB4A8L)
    val installedById = remember(installedModels) { installedModels.associateBy { it.id } }
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }

    val displayedModels = remember(selectedCategory) {
        RecognitionModelCatalog.modelsForCategory(selectedCategory)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val shape = StudioRoundedShape(20.dp)
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth(0.90f)
                .fillMaxHeight(0.84f)
                .clip(shape)
                .background(p.bgElevated)
                .glassBorder(shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = accentRecog, modifier = Modifier.size(19.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isZh) "本地神经网络模型中心" else "Local Neural Model Hub",
                                color = p.textPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .clip(StudioRoundedShape(6.dp))
                                    .background(p.accentAmber.copy(alpha = 0.16f))
                                    .border(0.6.dp, p.accentAmber.copy(alpha = 0.55f), StudioRoundedShape(6.dp))
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "BETA",
                                    color = p.accentAmber,
                                    fontSize = 8.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(
                            text = if (isZh) {
                                "按输出类型分类管理开源 ONNX 模型 · 100% 端侧离线运行"
                            } else {
                                "Categorized open-source ONNX models · 100% offline on device"
                            },
                            color = p.textSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = p.textSecondary, modifier = Modifier.size(17.dp))
                }
            }

            // Category Filter Tabs (All / MIDI / Vocal Pitch / Lyrics / Audio Process)
            val tabs: List<Pair<RecognitionModelCategory?, String>> = listOf(
                null to (if (isZh) "全部 (${RecognitionModelCatalog.allModels.size})" else "All (${RecognitionModelCatalog.allModels.size})"),
                RecognitionModelCategory.MIDI to (if (isZh) "转 MIDI" else "MIDI"),
                RecognitionModelCategory.VOCAL_PITCH to (if (isZh) "歌声基频" else "Vocal F0"),
                RecognitionModelCategory.LYRICS to (if (isZh) "离线歌词" else "Lyrics"),
                RecognitionModelCategory.AUDIO_PROCESS to (if (isZh) "音频处理" else "Audio Process")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tabs.forEach { (cat, label) ->
                    val active = selectedCategory == cat
                    val tabAccent = categoryAccentColor(cat, accentRecog, p.accentPrimary)
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(10.dp))
                            .background(if (active) tabAccent.copy(alpha = 0.22f) else p.bgSurface)
                            .border(
                                width = if (active) 1.dp else 0.6.dp,
                                color = if (active) tabAccent.copy(alpha = 0.72f) else p.borderHairline,
                                shape = StudioRoundedShape(10.dp)
                            )
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (active) tabAccent else p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // Live Download Progress Banner
            if (downloadProgress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(12.dp))
                        .background(accentRecog.copy(alpha = 0.14f))
                        .border(0.7.dp, accentRecog.copy(alpha = 0.35f), StudioRoundedShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = downloadProgress.title,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = downloadProgress.statusText,
                            color = accentRecog,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                    val frac = downloadProgress.progressFraction
                    if (frac >= 0f) {
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(StudioRoundedShape(3.dp)),
                            color = accentRecog,
                            trackColor = p.bgSurface
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(StudioRoundedShape(3.dp)),
                            color = accentRecog,
                            trackColor = p.bgSurface
                        )
                    }
                }
            }

            // Models List
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                displayedModels.forEach { spec ->
                    val installed = installedById[spec.id]
                    val isDownloadingThis = downloadProgress?.modelId == spec.id
                    val cardShape = StudioRoundedShape(14.dp)
                    val primaryCat = spec.categories.firstOrNull()
                    val catColor = categoryAccentColor(primaryCat, accentRecog, p.accentPrimary)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(p.bgPanel)
                            .glassBorder(cardShape)
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = spec.title(isZh),
                                        color = p.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (spec.recommended) {
                                        Box(
                                            modifier = Modifier
                                                .clip(StudioRoundedShape(5.dp))
                                                .background(catColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = if (isZh) "推荐" else "Rec",
                                                color = catColor,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    if (installed != null) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = p.accentPlay,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "${spec.sizeLabel} · ${spec.licenseLabel}" +
                                            if (installed != null) {
                                                if (isZh) " · 已安装" else " · Installed"
                                            } else {
                                                if (isZh) " · 未下载" else " · Not installed"
                                            },
                                        color = if (installed != null) p.accentPlay else p.textMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (installed != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(9.dp))
                                        .background(p.accentArm.copy(alpha = 0.14f))
                                        .clickable(enabled = downloadProgress == null) { onDeleteModel(spec.id) }
                                        .padding(horizontal = 9.dp, vertical = 5.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = null, tint = p.accentArm, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = if (isZh) "删除" else "Remove",
                                            color = p.accentArm,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            } else {
                                val enabled = downloadProgress == null
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(9.dp))
                                        .background(if (enabled) catColor.copy(alpha = 0.20f) else p.bgSurface)
                                        .border(0.7.dp, catColor.copy(alpha = if (enabled) 0.55f else 0.2f), StudioRoundedShape(9.dp))
                                        .clickable(enabled = enabled) { onDownloadModel(spec) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (isDownloadingThis) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(11.dp),
                                                strokeWidth = 1.6.dp,
                                                color = catColor
                                            )
                                        } else {
                                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = catColor, modifier = Modifier.size(13.dp))
                                        }
                                        Text(
                                            text = if (isDownloadingThis) {
                                                if (isZh) "下载中…" else "Downloading…"
                                            } else {
                                                if (isZh) "下载" else "Download"
                                            },
                                            color = catColor,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        // Category tags + specialty description
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            spec.categories.forEach { c ->
                                val tagColor = categoryAccentColor(c, accentRecog, p.accentPrimary)
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(5.dp))
                                        .background(tagColor.copy(alpha = 0.12f))
                                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                ) {
                                    Text(
                                        text = categoryShortLabel(c, isZh),
                                        color = tagColor,
                                        fontSize = 8.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(9.dp))
                                .background(p.bgSurface)
                                .padding(horizontal = 9.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = spec.specialty(isZh),
                                color = p.textSecondary,
                                fontSize = 10.5.sp,
                                lineHeight = 14.5.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun categoryAccentColor(
    cat: RecognitionModelCategory?,
    defaultAccent: Color,
    primaryAccent: Color
): Color = when (cat) {
    null -> defaultAccent
    RecognitionModelCategory.MIDI -> primaryAccent
    RecognitionModelCategory.VOCAL_PITCH -> Color(0xFFD492B4L)
    RecognitionModelCategory.LYRICS -> Color(0xFF8AB4A8L)
    RecognitionModelCategory.AUDIO_PROCESS -> Color(0xFFD4A276L)
}

private fun categoryShortLabel(cat: RecognitionModelCategory, isZh: Boolean): String = when (cat) {
    RecognitionModelCategory.MIDI -> if (isZh) "转 MIDI" else "MIDI"
    RecognitionModelCategory.VOCAL_PITCH -> if (isZh) "歌声基频" else "Vocal F0"
    RecognitionModelCategory.LYRICS -> if (isZh) "离线歌词" else "Lyrics ASR"
    RecognitionModelCategory.AUDIO_PROCESS -> if (isZh) "音频处理" else "Audio Process"
}
