package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.i18n.formatWorkDuration
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.model.AudioExportConfig
import com.irideswave.model.AudioExportMetadata
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.DawProjectModel
import com.irideswave.model.DawSettingsModel
import com.irideswave.model.M4aAudioCodec
import com.irideswave.model.ProjectStructureSnapshot
import com.irideswave.model.SavedProjectMeta
import com.irideswave.model.TrackModel
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

enum class ExportFormat(val extension: String, val mimeType: String, val shortLabel: String) {
    AUDIO_WAV("wav", "audio/wav", "WAV"),
    AUDIO_MP3("mp3", "audio/mpeg", "MP3"),
    AUDIO_M4A("m4a", "audio/mp4", "M4A"),
    AUDIO_FLAC("flac", "audio/flac", "FLAC"),
    MIDI_SMF("mid", "audio/midi", "MIDI"),
    PROJECT_IRSP("irsp", "application/zip", "IRSP");

    val isAudio: Boolean
        get() = this == AUDIO_WAV || this == AUDIO_MP3 || this == AUDIO_M4A || this == AUDIO_FLAC
}

data class ExportRangeSpec(
    val startBeat: Double,
    val endBeat: Double,
    val startBar: Int,
    val endBar: Int
)

private fun formatBytesCompact(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L)
    return when {
        b >= 1024L * 1024L -> "%.1f MB".format(b / (1024.0 * 1024.0))
        b >= 1024L -> "%.1f KB".format(b / 1024.0)
        else -> "$b B"
    }
}

private fun formatDescriptionText(
    format: ExportFormat,
    config: AudioExportConfig,
    includeSnapshotsInIrsp: Boolean,
    isZh: Boolean
): String = when (format) {
    ExportFormat.AUDIO_WAV -> if (isZh) {
        val depthStr = if (config.bitDepth == 32) "32-bit 浮点" else "${config.bitDepth}-bit PCM"
        "无损非压缩标准母带音频（${config.sampleRate / 1000.0} kHz · $depthStr），支持 RIFF INFO + ID3v2 UTF-8 元数据，适合二次混音与专业后期。"
    } else {
        val depthStr = if (config.bitDepth == 32) "32-bit Float" else "${config.bitDepth}-bit PCM"
        "Uncompressed studio master WAV (${config.sampleRate / 1000.0} kHz · $depthStr) with RIFF INFO + ID3v2 UTF-8 metadata."
    }
    ExportFormat.AUDIO_MP3 -> if (isZh) {
        "高兼容性有损压缩音频（LAME ${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz），内嵌 ID3v2.4 UTF-8 标签，体积小巧便于试听分享。"
    } else {
        "Universal lossy MP3 (LAME ${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz) with UTF-8 ID3v2.4 tags for easy sharing."
    }
    ExportFormat.AUDIO_M4A -> when (config.m4aCodec) {
        M4aAudioCodec.ALAC -> if (isZh) {
            "Apple Lossless 无损音频（ALAC ${config.bitDepth}-bit · ${config.sampleRate / 1000.0} kHz），兼容苹果生态与现代播放器，内嵌 MP4 UTF-8 元数据。"
        } else {
            "Apple Lossless (ALAC ${config.bitDepth}-bit · ${config.sampleRate / 1000.0} kHz) in M4A container with UTF-8 MP4 metadata."
        }
        M4aAudioCodec.HE_AAC -> if (isZh) {
            "高效压缩 HE-AAC 音频（${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz），在极低码率下保持明亮高频，适合网络传输与语音小样。"
        } else {
            "High-Efficiency AAC (${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz) optimized for compact streaming demos."
        }
        M4aAudioCodec.AAC_LC -> if (isZh) {
            "现代通用 AAC-LC 音频（${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz），同码率下音质优于 MP3，内嵌标准 MP4 UTF-8 标签。"
        } else {
            "Modern AAC-LC (${config.bitrateKbps} kbps · ${config.sampleRate / 1000.0} kHz) offering cleaner highs than MP3 with UTF-8 MP4 tags."
        }
    }
    ExportFormat.AUDIO_FLAC -> if (isZh) {
        "开源无损压缩音频（${config.bitDepth}-bit · ${config.sampleRate / 1000.0} kHz），音质与 WAV 完全一致且体积更小，内嵌 VORBIS_COMMENT UTF-8 标签。"
    } else {
        "Open-source lossless FLAC (${config.bitDepth}-bit · ${config.sampleRate / 1000.0} kHz) with bit-exact audio and UTF-8 VORBIS_COMMENT tags."
    }
    ExportFormat.MIDI_SMF -> if (isZh) {
        "标准多轨 MIDI 工程文件（SMF Type 1 · 480 PPQ），仅导出音符、速度与 UTF-8 曲目信息，可在任意桌面/移动端宿主中重新编配。"
    } else {
        "Standard Multi-Track MIDI (SMF Type 1 · 480 PPQ) containing notes, tempo, and UTF-8 text metadata for cross-DAW exchange."
    }
    ExportFormat.PROJECT_IRSP -> if (isZh) {
        val snapNote = if (includeSnapshotsInIrsp) "包含历史快照（可在设置中关闭）" else "不含历史快照（可在设置中开启）"
        "IridesWave 自包含工程归档包（ZIP）：内含 project.irides、全部采样 samples/ 与试听音频，$snapNote，跨设备迁移不丢音频。"
    } else {
        val snapNote = if (includeSnapshotsInIrsp) "includes history snapshots (configurable in Settings)" else "excludes history snapshots (configurable in Settings)"
        "Self-contained IridesWave Project Archive (ZIP): bundles project.irides, all samples/, and preview audio; $snapNote."
    }
}

private fun allowedSampleRatesFor(format: ExportFormat, m4aCodec: M4aAudioCodec): List<Int> = when (format) {
    ExportFormat.AUDIO_MP3 -> listOf(44100, 48000)
    ExportFormat.AUDIO_M4A -> if (m4aCodec == M4aAudioCodec.ALAC) {
        listOf(44100, 48000, 88200, 96000)
    } else {
        listOf(44100, 48000)
    }
    ExportFormat.AUDIO_WAV, ExportFormat.AUDIO_FLAC -> listOf(44100, 48000, 88200, 96000)
    else -> listOf(48000)
}

private fun allowedBitDepthsFor(format: ExportFormat, m4aCodec: M4aAudioCodec): List<Int> = when (format) {
    ExportFormat.AUDIO_WAV -> listOf(16, 24, 32)
    ExportFormat.AUDIO_FLAC -> listOf(16, 24)
    ExportFormat.AUDIO_M4A -> if (m4aCodec == M4aAudioCodec.ALAC) listOf(16, 24) else emptyList()
    else -> emptyList()
}

private fun allowedBitratesFor(format: ExportFormat, m4aCodec: M4aAudioCodec): List<Int> = when (format) {
    ExportFormat.AUDIO_MP3 -> listOf(128, 192, 256, 320)
    ExportFormat.AUDIO_M4A -> when (m4aCodec) {
        M4aAudioCodec.AAC_LC -> listOf(128, 192, 256, 320)
        M4aAudioCodec.HE_AAC -> listOf(64, 96, 128)
        M4aAudioCodec.ALAC -> emptyList()
    }
    else -> emptyList()
}

private fun formatSampleRateLabel(sr: Int): String = when (sr) {
    44100 -> "44.1k"
    48000 -> "48k"
    88200 -> "88.2k"
    96000 -> "96k"
    else -> "${sr / 1000}k"
}

/**
 * Top-Right Floating File / Export / Share / Project Structure / Creative Log Popover.
 *  - Export formats: WAV / MP3 / M4A (AAC-LC, HE-AAC, ALAC) / FLAC / MIDI / IRSP (.irsp ZIP).
 *  - Per-format explanation box + audio format parameter selectors + UTF-8 metadata editor.
 *  - Current Project File Structure Manager + Collect All Audio button.
 *  - Creative Log sits cleanly at the BOTTOM.
 */
@Composable
fun FileExportPopover(
    visible: Boolean,
    project: DawProjectModel,
    settings: DawSettingsModel,
    structure: ProjectStructureSnapshot?,
    onSaveLocalProject: (String) -> Unit,
    onExportSaveFormat: (ExportFormat, ExportRangeSpec?, AudioExportConfig) -> Unit,
    onExportShareFormat: (ExportFormat, ExportRangeSpec?, AudioExportConfig) -> Unit,
    onSyncLoopRangeToTimeline: (Double, Double) -> Unit = { _, _ -> },
    onCollectAllMedia: () -> Unit = {},
    onDeleteProjectSample: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val isZh = s.cancel == "取消"
    var nameInput by remember(project.name) { mutableStateOf(project.name) }
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var useRangeExport by remember { mutableStateOf(false) }

    // Audio encoding parameters & metadata state
    var sampleRate by remember { mutableIntStateOf(48000) }
    var bitDepth by remember { mutableIntStateOf(24) }
    var bitrateKbps by remember { mutableIntStateOf(320) }
    var m4aCodec by remember { mutableStateOf(M4aAudioCodec.AAC_LC) }

    val defaultYear = remember { Calendar.getInstance().get(Calendar.YEAR).toString() }
    var metaTitle by remember(project.name) { mutableStateOf(project.name) }
    var metaArtist by remember(settings.defaultExportArtist) { mutableStateOf(settings.defaultExportArtist) }
    var metaAlbum by remember(settings.defaultExportAlbum) { mutableStateOf(settings.defaultExportAlbum) }
    var metaYear by remember { mutableStateOf(defaultYear) }
    var metaGenre by remember { mutableStateOf("") }
    var metaBpmText by remember(project.bpm) { mutableStateOf(project.bpm.roundToInt().toString()) }
    var metaCopyright by remember(settings.defaultExportCopyright) { mutableStateOf(settings.defaultExportCopyright) }
    var metaComment by remember { mutableStateOf("") }
    var showMetadataEditor by remember { mutableStateOf(false) }
    var showStructureTree by remember { mutableStateOf(true) }
    var showSamplesList by remember { mutableStateOf(false) }

    // Keep parameter selections valid whenever format or M4A codec changes
    LaunchedEffect(selectedFormat, m4aCodec) {
        val validSrs = allowedSampleRatesFor(selectedFormat, m4aCodec)
        if (validSrs.isNotEmpty() && sampleRate !in validSrs) {
            sampleRate = validSrs.lastOrNull { it <= 48000 } ?: validSrs.first()
        }
        val validDepths = allowedBitDepthsFor(selectedFormat, m4aCodec)
        if (validDepths.isNotEmpty() && bitDepth !in validDepths) {
            bitDepth = validDepths.firstOrNull { it == 24 } ?: validDepths.first()
        }
        val validRates = allowedBitratesFor(selectedFormat, m4aCodec)
        if (validRates.isNotEmpty() && bitrateKbps !in validRates) {
            bitrateKbps = if (m4aCodec == M4aAudioCodec.HE_AAC) 96 else validRates.last()
        }
    }

    fun buildExportConfig(): AudioExportConfig = AudioExportConfig(
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        m4aCodec = m4aCodec,
        metadata = AudioExportMetadata(
            title = metaTitle.trim().ifBlank { nameInput.trim().ifBlank { project.name } },
            artist = metaArtist.trim(),
            album = metaAlbum.trim(),
            year = metaYear.trim(),
            genre = metaGenre.trim(),
            bpm = metaBpmText.toIntOrNull()?.coerceIn(20, 400) ?: project.bpm.roundToInt(),
            copyright = metaCopyright.trim(),
            comment = metaComment.trim()
        )
    )

    val beatsPerBar = project.beatsPerBar.coerceAtLeast(1.0)
    var cachedSongTotalBars by remember { mutableIntStateOf(project.totalBars.coerceAtLeast(4)) }
    if (visible) {
        cachedSongTotalBars = remember(project.editCount, project.totalBars, beatsPerBar) {
            max(
                ceil(ClipArrangementOps.computeProjectLengthBeats(project) / beatsPerBar).toInt(),
                project.totalBars
            ).coerceAtLeast(4)
        }
    }
    val songTotalBars = cachedSongTotalBars
    var rangeStartBar by remember(visible, project.loopStartBeat) {
        mutableIntStateOf((floor(project.loopStartBeat / beatsPerBar).toInt() + 1).coerceIn(1, songTotalBars))
    }
    var rangeEndBar by remember(visible, project.loopEndBeat) {
        mutableIntStateOf(ceil(project.loopEndBeat / beatsPerBar).toInt().coerceIn(rangeStartBar, songTotalBars))
    }
    val cardShape = StudioRoundedShape(22.dp)

    fun currentExportRangeOrNull(): ExportRangeSpec? {
        if (!useRangeExport || selectedFormat == ExportFormat.PROJECT_IRSP) return null
        val sb = rangeStartBar.coerceIn(1, songTotalBars)
        val eb = rangeEndBar.coerceIn(sb, songTotalBars)
        return ExportRangeSpec(
            startBeat = (sb - 1) * beatsPerBar,
            endBeat = eb * beatsPerBar,
            startBar = sb,
            endBar = eb
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.topRightPopoverEnter(animSpeed),
            exit = StudioMotion.topRightPopoverExit(animSpeed),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 56.dp, end = 14.dp, bottom = 14.dp)
        ) {
            Column(
                modifier = Modifier
                    .width(376.dp)
                    .shadow(26.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.97f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(s.exportTitle, color = p.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    IconToolButton(width = 26.dp, height = 26.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(15.dp))
                    }
                }

                // 1. Project Name + Local Save
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val nameShape = StudioRoundedShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(nameShape)
                            .background(p.bgPanel)
                            .border(0.8.dp, p.borderSubtle, nameShape)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (nameInput.isEmpty()) {
                            Text(s.fileProjectNameHint, color = p.textMuted, fontSize = 12.sp, maxLines = 1)
                        }
                        BasicTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            singleLine = true,
                            textStyle = TextStyle(color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(p.accentPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier
                            .height(38.dp)
                            .clip(StudioRoundedShape(12.dp))
                            .background(p.accentPrimary.copy(alpha = 0.18f))
                            .clickable { onSaveLocalProject(nameInput.trim().ifBlank { project.name }) }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = s.fileSave, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
                        Text(s.exportSaveAction, color = p.accentPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 2. Multi-Format Export Selector (WAV / MP3 / M4A + FLAC / MIDI / IRSP)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgPanel)
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_WAV, ExportFormat.AUDIO_MP3, ExportFormat.AUDIO_M4A).forEach { fmt ->
                            FormatPill(
                                label = fmt.shortLabel,
                                selected = selectedFormat == fmt,
                                modifier = Modifier.weight(1f)
                            ) { selectedFormat = fmt }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_FLAC, ExportFormat.MIDI_SMF, ExportFormat.PROJECT_IRSP).forEach { fmt ->
                            FormatPill(
                                label = fmt.shortLabel,
                                selected = selectedFormat == fmt,
                                modifier = Modifier.weight(1f)
                            ) { selectedFormat = fmt }
                        }
                    }
                }

                // 2b. Per-Format Explanation Box
                val currentCfg = buildExportConfig()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(11.dp))
                        .background(p.accentPrimary.copy(alpha = 0.08f))
                        .border(0.6.dp, p.accentPrimary.copy(alpha = 0.22f), StudioRoundedShape(11.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (selectedFormat == ExportFormat.PROJECT_IRSP) Icons.Default.FolderZip else Icons.Default.Info,
                        contentDescription = null,
                        tint = p.accentPrimary,
                        modifier = Modifier.padding(top = 1.dp).size(14.dp)
                    )
                    Text(
                        text = formatDescriptionText(selectedFormat, currentCfg, settings.includeSnapshotsInIrsp, isZh),
                        color = p.textSecondary,
                        fontSize = 10.sp,
                        lineHeight = 14.sp
                    )
                }

                // 2c. Export Scope: Full Song vs Bar Range (hidden for .irsp full project archive)
                AnimatedVisibility(visible = selectedFormat != ExportFormat.PROJECT_IRSP) {
                    ExportRangeSelectorCard(
                        project = project,
                        useRangeExport = useRangeExport,
                        startBar = rangeStartBar,
                        endBar = rangeEndBar,
                        totalSongBars = songTotalBars,
                        onToggleUseRange = { useRangeExport = it },
                        onChangeBars = { sb, eb ->
                            val cStart = sb.coerceIn(1, songTotalBars)
                            val cEnd = eb.coerceIn(cStart, songTotalBars)
                            rangeStartBar = cStart
                            rangeEndBar = cEnd
                        },
                        onPullFromTimelineLoop = {
                            val sb = (floor(project.loopStartBeat / beatsPerBar).toInt() + 1).coerceIn(1, songTotalBars)
                            val eb = ceil(project.loopEndBeat / beatsPerBar).toInt().coerceIn(sb, songTotalBars)
                            rangeStartBar = sb
                            rangeEndBar = eb
                        },
                        onPushToTimelineLoop = {
                            val sb = rangeStartBar.coerceIn(1, songTotalBars)
                            val eb = rangeEndBar.coerceIn(sb, songTotalBars)
                            onSyncLoopRangeToTimeline((sb - 1) * beatsPerBar, eb * beatsPerBar)
                        }
                    )
                }

                // 2d. Audio Format Parameters (M4A Codec / Sample Rate / Bit Depth or Bitrate)
                AnimatedVisibility(visible = selectedFormat.isAudio) {
                    AudioExportParamsCard(
                        format = selectedFormat,
                        sampleRate = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrateKbps,
                        m4aCodec = m4aCodec,
                        onSampleRateChange = { sampleRate = it },
                        onBitDepthChange = { bitDepth = it },
                        onBitrateChange = { bitrateKbps = it },
                        onM4aCodecChange = { m4aCodec = it }
                    )
                }

                // 2e. Collapsible UTF-8 Metadata Card (for Audio & MIDI)
                AnimatedVisibility(visible = selectedFormat != ExportFormat.PROJECT_IRSP) {
                    AudioMetadataAccordionCard(
                        expanded = showMetadataEditor,
                        onToggleExpanded = { showMetadataEditor = !showMetadataEditor },
                        title = metaTitle, onTitleChange = { metaTitle = it },
                        artist = metaArtist, onArtistChange = { metaArtist = it },
                        album = metaAlbum, onAlbumChange = { metaAlbum = it },
                        year = metaYear, onYearChange = { metaYear = it },
                        genre = metaGenre, onGenreChange = { metaGenre = it },
                        bpmText = metaBpmText, onBpmChange = { metaBpmText = it },
                        copyright = metaCopyright, onCopyrightChange = { metaCopyright = it },
                        comment = metaComment, onCommentChange = { metaComment = it }
                    )
                }

                // 3. Dual Action CTA: Export to File + Share
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1.15f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                val range = currentExportRangeOrNull()
                                val cfg = buildExportConfig()
                                onDismiss()
                                onExportSaveFormat(selectedFormat, range, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportToFileAction, color = p.onAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }

                    Row(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(StudioRoundedShape(14.dp))
                            .clickable {
                                val range = currentExportRangeOrNull()
                                val cfg = buildExportConfig()
                                onDismiss()
                                onExportShareFormat(selectedFormat, range, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }

                // 4. Current Project File Structure Manager + Collect All Audio
                ProjectFileStructureCard(
                    structure = structure,
                    expanded = showStructureTree,
                    samplesExpanded = showSamplesList,
                    onToggleExpanded = { showStructureTree = !showStructureTree },
                    onToggleSamples = { showSamplesList = !showSamplesList },
                    onCollectAllMedia = onCollectAllMedia,
                    onDeleteProjectSample = onDeleteProjectSample
                )

                // 5. Creative Log Card at the BOTTOM (Work Time + Edits + Stats)
                val logShape = StudioRoundedShape(14.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(logShape)
                        .background(p.bgPanel)
                        .glassBorder(logShape)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Schedule, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(14.dp))
                            Text(s.creativeLogTitle, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = "%.0f BPM".format(project.bpm),
                            color = p.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LogMetricChip(
                            label = s.logWorkTime,
                            value = formatWorkDuration(project.workTimeSeconds),
                            accent = p.accentPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        LogMetricChip(
                            label = s.logEdits,
                            value = "${project.editCount}",
                            accent = p.accentSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        LogMetricChip(
                            label = s.homeMyProjects,
                            value = "${project.tracks.size}T/${project.tracks.sumOf { it.clips.size }}C",
                            accent = p.accentPlay,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioExportParamsCard(
    format: ExportFormat,
    sampleRate: Int,
    bitDepth: Int,
    bitrateKbps: Int,
    m4aCodec: M4aAudioCodec,
    onSampleRateChange: (Int) -> Unit,
    onBitDepthChange: (Int) -> Unit,
    onBitrateChange: (Int) -> Unit,
    onM4aCodecChange: (M4aAudioCodec) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val sampleRates = allowedSampleRatesFor(format, m4aCodec)
    val bitDepths = allowedBitDepthsFor(format, m4aCodec)
    val bitrates = allowedBitratesFor(format, m4aCodec)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(13.dp))
            .background(p.bgPanel)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (format == ExportFormat.AUDIO_M4A) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.exportM4aCodecLabel, color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    M4aAudioCodec.entries.forEach { codec ->
                        FormatPill(
                            label = codec.label,
                            selected = m4aCodec == codec,
                            modifier = Modifier.weight(1f)
                        ) { onM4aCodecChange(codec) }
                    }
                }
            }
        }

        if (sampleRates.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.exportSampleRateLabel, color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    sampleRates.forEach { sr ->
                        FormatPill(
                            label = formatSampleRateLabel(sr),
                            selected = sampleRate == sr,
                            modifier = Modifier.weight(1f)
                        ) { onSampleRateChange(sr) }
                    }
                }
            }
        }

        if (bitDepths.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.exportBitDepthLabel, color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    bitDepths.forEach { bd ->
                        FormatPill(
                            label = if (bd == 32) "32-bit Float" else "$bd-bit",
                            selected = bitDepth == bd,
                            modifier = Modifier.weight(1f)
                        ) { onBitDepthChange(bd) }
                    }
                }
            }
        }

        if (bitrates.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.exportBitrateLabel, color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.Medium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    bitrates.forEach { br ->
                        FormatPill(
                            label = "${br}k",
                            selected = bitrateKbps == br,
                            modifier = Modifier.weight(1f)
                        ) { onBitrateChange(br) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioMetadataAccordionCard(
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    title: String, onTitleChange: (String) -> Unit,
    artist: String, onArtistChange: (String) -> Unit,
    album: String, onAlbumChange: (String) -> Unit,
    year: String, onYearChange: (String) -> Unit,
    genre: String, onGenreChange: (String) -> Unit,
    bpmText: String, onBpmChange: (String) -> Unit,
    copyright: String, onCopyrightChange: (String) -> Unit,
    comment: String, onCommentChange: (String) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(13.dp))
            .background(p.bgPanel)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpanded() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Label, null, tint = p.accentSecondary, modifier = Modifier.size(13.dp))
                Text(s.exportMetadataTitle, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = p.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactMetaField(s.exportMetaTitleField, title, onTitleChange, Modifier.weight(1f))
                    CompactMetaField(s.exportMetaArtistField, artist, onArtistChange, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactMetaField(s.exportMetaAlbumField, album, onAlbumChange, Modifier.weight(1f))
                    CompactMetaField(s.exportMetaGenreField, genre, onGenreChange, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CompactMetaField(s.exportMetaYearField, year, { onYearChange(it.filter { ch -> ch.isDigit() }.take(4)) }, Modifier.weight(0.9f), isNumeric = true)
                    CompactMetaField(s.exportMetaBpmField, bpmText, { onBpmChange(it.filter { ch -> ch.isDigit() }.take(3)) }, Modifier.weight(0.8f), isNumeric = true)
                    CompactMetaField(s.exportMetaCopyrightField, copyright, onCopyrightChange, Modifier.weight(1.3f))
                }
                CompactMetaField(s.exportMetaCommentField, comment, onCommentChange, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CompactMetaField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isNumeric: Boolean = false
) {
    val p = LocalStudioPalette.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(StudioRoundedShape(8.dp))
                .background(p.bgSurface)
                .border(0.6.dp, p.borderHairline, StudioRoundedShape(8.dp))
                .padding(horizontal = 7.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = if (isNumeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                textStyle = TextStyle(color = p.textPrimary, fontSize = 10.5.sp),
                cursorBrush = SolidColor(p.accentPrimary),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ProjectFileStructureCard(
    structure: ProjectStructureSnapshot?,
    expanded: Boolean,
    samplesExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onToggleSamples: () -> Unit,
    onCollectAllMedia: () -> Unit,
    onDeleteProjectSample: (String) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val cardShape = StudioRoundedShape(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(p.bgPanel)
            .glassBorder(cardShape)
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggleExpanded() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.AccountTree, contentDescription = null, tint = p.accentAmber, modifier = Modifier.size(14.dp))
                Text(s.projectStructureTitle, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (structure != null) {
                    Text(
                        text = formatBytesCompact(structure.totalSizeBytes),
                        color = p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp
                    )
                }
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val snap = structure
                if (snap == null) {
                    Text(
                        text = if (isZh) "保存工程后即可查看单文件夹结构" else "Save project to inspect its single-folder structure",
                        color = p.textMuted,
                        fontSize = 10.sp
                    )
                } else {
                    // Folder root header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(9.dp))
                            .background(p.bgSurface.copy(alpha = 0.65f))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Folder, null, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                        Text(
                            text = "projects/${snap.projectDirName}/",
                            color = p.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Tree rows
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StructureTreeRow(
                            icon = Icons.Default.Description,
                            tint = p.accentPrimary,
                            name = "project.irides",
                            trailing = if (snap.projectFileBytes > 0L) formatBytesCompact(snap.projectFileBytes) else (if (isZh) "未保存" else "Unsaved")
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(StudioRoundedShape(7.dp))
                                .clickable(enabled = snap.sampleFiles.isNotEmpty()) { onToggleSamples() }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.LibraryMusic, null, tint = p.accentPlay, modifier = Modifier.size(12.dp))
                                Text(
                                    text = "samples/ (${snap.sampleFiles.size})",
                                    color = p.textPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = formatBytesCompact(snap.sampleFiles.sumOf { it.sizeBytes }),
                                    color = p.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp
                                )
                                if (snap.sampleFiles.isNotEmpty()) {
                                    Icon(
                                        if (samplesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        null,
                                        tint = p.textMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }

                        if (samplesExpanded && snap.sampleFiles.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp)
                                    .heightIn(max = 110.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                snap.sampleFiles.forEach { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(StudioRoundedShape(6.dp))
                                            .background(p.bgSurface.copy(alpha = 0.5f))
                                            .padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = entry.displayName,
                                            color = p.textSecondary,
                                            fontSize = 9.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = formatBytesCompact(entry.sizeBytes),
                                            color = p.textMuted,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                            modifier = Modifier.padding(horizontal = 5.dp)
                                        )
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = null,
                                            tint = p.accentArm.copy(alpha = 0.85f),
                                            modifier = Modifier
                                                .size(13.dp)
                                                .clickable { onDeleteProjectSample(entry.relativePath) }
                                        )
                                    }
                                }
                            }
                        }

                        StructureTreeRow(
                            icon = Icons.Default.History,
                            tint = p.accentSecondary,
                            name = "snapshots/ (${snap.snapshotCount})",
                            trailing = formatBytesCompact(snap.snapshotTotalBytes)
                        )
                        StructureTreeRow(
                            icon = Icons.Default.GraphicEq,
                            tint = p.textMuted,
                            name = "preview.wav",
                            trailing = if (snap.hasPreviewAudio) formatBytesCompact(snap.previewBytes) else "—"
                        )
                    }

                    // External audio status banner + Collect All CTA
                    val extCount = snap.externalAudioPaths.size
                    val statusTint = if (extCount > 0) p.accentAmber else p.accentPlay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(9.dp))
                            .background(statusTint.copy(alpha = 0.10f))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (extCount > 0) Icons.Default.WarningAmber else Icons.Default.CheckCircleOutline,
                            contentDescription = null,
                            tint = statusTint,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (extCount > 0) s.projectStructureExternalWarning(extCount) else s.projectStructureSelfContained,
                            color = statusTint,
                            fontSize = 9.5.sp,
                            lineHeight = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .clip(StudioRoundedShape(10.dp))
                            .background(p.accentAmber.copy(alpha = if (extCount > 0) 0.22f else 0.12f))
                            .border(0.7.dp, p.accentAmber.copy(alpha = 0.36f), StudioRoundedShape(10.dp))
                            .clickable { onCollectAllMedia() }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = p.accentAmber, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.fileCollectAll, color = p.accentAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StructureTreeRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    name: String,
    trailing: String
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(12.dp))
            Text(name, color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        }
        Text(trailing, color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp)
    }
}

/**
 * Animated Floating Modal for Single-Track OR Multi-Track Mix Export triggered from Track menus.
 */
@Composable
fun TrackExportOverlay(
    project: DawProjectModel,
    tracks: List<TrackModel>,
    settings: DawSettingsModel,
    onExportSave: (List<TrackModel>, ExportFormat, ExportRangeSpec?, AudioExportConfig) -> Unit,
    onExportShare: (List<TrackModel>, ExportFormat, ExportRangeSpec?, AudioExportConfig) -> Unit,
    onSyncLoopRangeToTimeline: (Double, Double) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val isZh = s.cancel == "取消"
    var rememberedTracks by remember { mutableStateOf(tracks) }
    if (tracks.isNotEmpty()) rememberedTracks = tracks
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var useRangeExport by remember { mutableStateOf(false) }

    var sampleRate by remember { mutableIntStateOf(48000) }
    var bitDepth by remember { mutableIntStateOf(24) }
    var bitrateKbps by remember { mutableIntStateOf(320) }
    var m4aCodec by remember { mutableStateOf(M4aAudioCodec.AAC_LC) }

    LaunchedEffect(selectedFormat, m4aCodec) {
        val validSrs = allowedSampleRatesFor(selectedFormat, m4aCodec)
        if (validSrs.isNotEmpty() && sampleRate !in validSrs) {
            sampleRate = validSrs.lastOrNull { it <= 48000 } ?: validSrs.first()
        }
        val validDepths = allowedBitDepthsFor(selectedFormat, m4aCodec)
        if (validDepths.isNotEmpty() && bitDepth !in validDepths) {
            bitDepth = validDepths.firstOrNull { it == 24 } ?: validDepths.first()
        }
        val validRates = allowedBitratesFor(selectedFormat, m4aCodec)
        if (validRates.isNotEmpty() && bitrateKbps !in validRates) {
            bitrateKbps = if (m4aCodec == M4aAudioCodec.HE_AAC) 96 else validRates.last()
        }
    }

    fun buildTrackConfig(activeTracks: List<TrackModel>): AudioExportConfig {
        val suffix = if (activeTracks.size == 1) activeTracks.first().name else "${activeTracks.size} Tracks"
        return AudioExportConfig(
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            m4aCodec = m4aCodec,
            metadata = AudioExportMetadata(
                title = "${project.name} - $suffix",
                artist = settings.defaultExportArtist,
                album = settings.defaultExportAlbum,
                bpm = project.bpm.roundToInt(),
                copyright = settings.defaultExportCopyright
            )
        )
    }

    val beatsPerBar = project.beatsPerBar.coerceAtLeast(1.0)
    val songTotalBars = remember(project) {
        max(
            ceil(ClipArrangementOps.computeProjectLengthBeats(project) / beatsPerBar).toInt(),
            project.totalBars
        ).coerceAtLeast(4)
    }
    var rangeStartBar by remember(tracks.isNotEmpty(), project.loopStartBeat) {
        mutableIntStateOf((floor(project.loopStartBeat / beatsPerBar).toInt() + 1).coerceIn(1, songTotalBars))
    }
    var rangeEndBar by remember(tracks.isNotEmpty(), project.loopEndBeat) {
        mutableIntStateOf(ceil(project.loopEndBeat / beatsPerBar).toInt().coerceIn(rangeStartBar, songTotalBars))
    }
    val cardShape = StudioRoundedShape(22.dp)
    val visible = tracks.isNotEmpty()

    fun currentTrackExportRangeOrNull(): ExportRangeSpec? {
        if (!useRangeExport) return null
        val sb = rangeStartBar.coerceIn(1, songTotalBars)
        val eb = rangeEndBar.coerceIn(sb, songTotalBars)
        return ExportRangeSpec((sb - 1) * beatsPerBar, eb * beatsPerBar, sb, eb)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.modalEnter(animSpeed),
            exit = StudioMotion.modalExit(animSpeed),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val activeTracks = rememberedTracks
            if (activeTracks.isEmpty()) return@AnimatedVisibility
            val firstTrack = activeTracks.first()
            val headerTitle = if (activeTracks.size == 1) {
                s.exportTrackTitle(firstTrack.name)
            } else {
                "${s.menuMixExportTracks} (${activeTracks.size})"
            }
            Column(
                modifier = Modifier
                    .width(366.dp)
                    .heightIn(max = 560.dp)
                    .shadow(26.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.98f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            activeTracks.take(4).forEach { tr ->
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(StudioRoundedShape(4.5.dp))
                                        .background(Color(tr.colorHex))
                                )
                            }
                        }
                        Text(
                            text = headerTitle,
                            color = p.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconToolButton(width = 26.dp, height = 26.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(15.dp))
                    }
                }

                ExportRangeSelectorCard(
                    project = project,
                    useRangeExport = useRangeExport,
                    startBar = rangeStartBar,
                    endBar = rangeEndBar,
                    totalSongBars = songTotalBars,
                    onToggleUseRange = { useRangeExport = it },
                    onChangeBars = { sb, eb ->
                        val cStart = sb.coerceIn(1, songTotalBars)
                        val cEnd = eb.coerceIn(cStart, songTotalBars)
                        rangeStartBar = cStart
                        rangeEndBar = cEnd
                    },
                    onPullFromTimelineLoop = {
                        val sb = (floor(project.loopStartBeat / beatsPerBar).toInt() + 1).coerceIn(1, songTotalBars)
                        val eb = ceil(project.loopEndBeat / beatsPerBar).toInt().coerceIn(sb, songTotalBars)
                        rangeStartBar = sb
                        rangeEndBar = eb
                    },
                    onPushToTimelineLoop = {
                        val sb = rangeStartBar.coerceIn(1, songTotalBars)
                        val eb = rangeEndBar.coerceIn(sb, songTotalBars)
                        onSyncLoopRangeToTimeline((sb - 1) * beatsPerBar, eb * beatsPerBar)
                    }
                )

                // Formats: WAV / MP3 / M4A / FLAC / MIDI
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgPanel)
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_WAV, ExportFormat.AUDIO_MP3, ExportFormat.AUDIO_M4A).forEach { fmt ->
                            FormatPill(fmt.shortLabel, selectedFormat == fmt, Modifier.weight(1f)) { selectedFormat = fmt }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_FLAC, ExportFormat.MIDI_SMF).forEach { fmt ->
                            FormatPill(fmt.shortLabel, selectedFormat == fmt, Modifier.weight(1f)) { selectedFormat = fmt }
                        }
                    }
                }

                Text(
                    text = formatDescriptionText(selectedFormat, buildTrackConfig(activeTracks), settings.includeSnapshotsInIrsp, isZh),
                    color = p.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.accentPrimary.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )

                AnimatedVisibility(visible = selectedFormat.isAudio) {
                    AudioExportParamsCard(
                        format = selectedFormat,
                        sampleRate = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrateKbps,
                        m4aCodec = m4aCodec,
                        onSampleRateChange = { sampleRate = it },
                        onBitDepthChange = { bitDepth = it },
                        onBitrateChange = { bitrateKbps = it },
                        onM4aCodecChange = { m4aCodec = it }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1.1f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                val range = currentTrackExportRangeOrNull()
                                val cfg = buildTrackConfig(activeTracks)
                                onDismiss()
                                onExportSave(activeTracks, selectedFormat, range, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportToFileAction, color = p.onAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(0.9f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(StudioRoundedShape(14.dp))
                            .clickable {
                                val range = currentTrackExportRangeOrNull()
                                val cfg = buildTrackConfig(activeTracks)
                                onDismiss()
                                onExportShare(activeTracks, selectedFormat, range, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * Direct Home-Screen Project Export Dialog (WAV / MP3 / M4A / FLAC / MIDI / IRSP)
 */
@Composable
fun HomeProjectExportDialog(
    projectMeta: SavedProjectMeta?,
    settings: DawSettingsModel,
    structureProvider: (String) -> ProjectStructureSnapshot? = { null },
    onCollectAllMedia: (SavedProjectMeta) -> Unit = {},
    onDeleteProjectSample: (SavedProjectMeta, String) -> Unit = { _, _ -> },
    onExportSave: (SavedProjectMeta, ExportFormat, AudioExportConfig) -> Unit,
    onExportShare: (SavedProjectMeta, ExportFormat, AudioExportConfig) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val isZh = s.cancel == "取消"
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var sampleRate by remember { mutableIntStateOf(48000) }
    var bitDepth by remember { mutableIntStateOf(24) }
    var bitrateKbps by remember { mutableIntStateOf(320) }
    var m4aCodec by remember { mutableStateOf(M4aAudioCodec.AAC_LC) }
    var showStructureTree by remember { mutableStateOf(true) }
    var showSamplesList by remember { mutableStateOf(false) }

    LaunchedEffect(selectedFormat, m4aCodec) {
        val validSrs = allowedSampleRatesFor(selectedFormat, m4aCodec)
        if (validSrs.isNotEmpty() && sampleRate !in validSrs) {
            sampleRate = validSrs.lastOrNull { it <= 48000 } ?: validSrs.first()
        }
        val validDepths = allowedBitDepthsFor(selectedFormat, m4aCodec)
        if (validDepths.isNotEmpty() && bitDepth !in validDepths) {
            bitDepth = validDepths.firstOrNull { it == 24 } ?: validDepths.first()
        }
        val validRates = allowedBitratesFor(selectedFormat, m4aCodec)
        if (validRates.isNotEmpty() && bitrateKbps !in validRates) {
            bitrateKbps = if (m4aCodec == M4aAudioCodec.HE_AAC) 96 else validRates.last()
        }
    }

    var rememberedMeta by remember { mutableStateOf<SavedProjectMeta?>(null) }
    if (projectMeta != null) rememberedMeta = projectMeta
    val activeMeta = projectMeta ?: rememberedMeta
    val visible = projectMeta != null
    val cardShape = StudioRoundedShape(22.dp)

    fun buildMetaConfig(meta: SavedProjectMeta): AudioExportConfig = AudioExportConfig(
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        m4aCodec = m4aCodec,
        metadata = AudioExportMetadata(
            title = meta.projectName,
            artist = settings.defaultExportArtist,
            album = settings.defaultExportAlbum,
            bpm = meta.bpm.roundToInt(),
            copyright = settings.defaultExportCopyright
        )
    )

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { onDismiss() }
            )
        }

        AnimatedVisibility(
            visible = visible && activeMeta != null,
            enter = StudioMotion.modalEnter(animSpeed),
            exit = StudioMotion.modalExit(animSpeed),
            modifier = Modifier.align(Alignment.Center)
        ) {
            if (activeMeta == null) return@AnimatedVisibility
            Column(
                modifier = Modifier
                    .widthIn(min = 300.dp, max = 376.dp)
                    .padding(horizontal = 16.dp)
                    .shadow(24.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.98f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = s.homeExportTitle,
                            color = p.textMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = activeMeta.projectName,
                            color = p.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconToolButton(width = 28.dp, height = 28.dp, onClick = onDismiss) { fg ->
                        Icon(Icons.Default.Close, contentDescription = s.close, tint = fg, modifier = Modifier.size(16.dp))
                    }
                }

                // All 6 Formats: WAV / MP3 / M4A + FLAC / MIDI / IRSP
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgPanel)
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_WAV, ExportFormat.AUDIO_MP3, ExportFormat.AUDIO_M4A).forEach { fmt ->
                            FormatPill(fmt.shortLabel, selectedFormat == fmt, Modifier.weight(1f)) { selectedFormat = fmt }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(ExportFormat.AUDIO_FLAC, ExportFormat.MIDI_SMF, ExportFormat.PROJECT_IRSP).forEach { fmt ->
                            FormatPill(fmt.shortLabel, selectedFormat == fmt, Modifier.weight(1f)) { selectedFormat = fmt }
                        }
                    }
                }

                val curCfg = buildMetaConfig(activeMeta)
                Text(
                    text = formatDescriptionText(selectedFormat, curCfg, settings.includeSnapshotsInIrsp, isZh),
                    color = p.textSecondary,
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.accentPrimary.copy(alpha = 0.08f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )

                AnimatedVisibility(visible = selectedFormat.isAudio) {
                    AudioExportParamsCard(
                        format = selectedFormat,
                        sampleRate = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrateKbps,
                        m4aCodec = m4aCodec,
                        onSampleRateChange = { sampleRate = it },
                        onBitDepthChange = { bitDepth = it },
                        onBitrateChange = { bitrateKbps = it },
                        onM4aCodecChange = { m4aCodec = it }
                    )
                }

                AnimatedVisibility(visible = selectedFormat == ExportFormat.PROJECT_IRSP) {
                    val homeStructure = remember(activeMeta.projectName, selectedFormat) {
                        structureProvider(activeMeta.projectName)
                    }
                    ProjectFileStructureCard(
                        structure = homeStructure,
                        expanded = showStructureTree,
                        samplesExpanded = showSamplesList,
                        onToggleExpanded = { showStructureTree = !showStructureTree },
                        onToggleSamples = { showSamplesList = !showSamplesList },
                        onCollectAllMedia = { onCollectAllMedia(activeMeta) },
                        onDeleteProjectSample = { rel -> onDeleteProjectSample(activeMeta, rel) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1.1f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                val cfg = buildMetaConfig(activeMeta)
                                onDismiss()
                                onExportSave(activeMeta, selectedFormat, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportToFileAction, color = p.onAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(0.9f)
                            .height(40.dp)
                            .clip(StudioRoundedShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(StudioRoundedShape(14.dp))
                            .clickable {
                                val cfg = buildMetaConfig(activeMeta)
                                onDismiss()
                                onExportShare(activeMeta, selectedFormat, cfg)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogMetricChip(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val p = LocalStudioPalette.current
    Column(
        modifier = modifier
            .clip(StudioRoundedShape(10.dp))
            .background(p.bgSurface.copy(alpha = 0.7f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = p.textMuted, fontSize = 9.sp, maxLines = 1)
        Text(value, color = accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun FormatPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(StudioRoundedShape(9.dp))
            .background(if (selected) p.bgSurfaceHover else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) p.textPrimary else p.textMuted,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun ExportRangeSelectorCard(
    project: DawProjectModel,
    useRangeExport: Boolean,
    startBar: Int,
    endBar: Int,
    totalSongBars: Int,
    onToggleUseRange: (Boolean) -> Unit,
    onChangeBars: (Int, Int) -> Unit,
    onPullFromTimelineLoop: () -> Unit,
    onPushToTimelineLoop: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val safeTotalBars = totalSongBars.coerceAtLeast(1)
    val safeStart = startBar.coerceIn(1, safeTotalBars)
    val safeEnd = endBar.coerceIn(safeStart, safeTotalBars)
    val beatsPerBar = project.beatsPerBar.coerceAtLeast(1.0)
    val selectedBars = (safeEnd - safeStart + 1).coerceAtLeast(1)
    val selectedSec = selectedBars * beatsPerBar * 60.0 / project.bpm.coerceAtLeast(20.0)

    var startText by remember(safeStart) { mutableStateOf(safeStart.toString()) }
    var endText by remember(safeEnd) { mutableStateOf(safeEnd.toString()) }

    val latestStart by rememberUpdatedState(safeStart)
    val latestEnd by rememberUpdatedState(safeEnd)
    val latestChangeBars by rememberUpdatedState(onChangeBars)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(StudioRoundedShape(13.dp))
            .background(p.bgPanel)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StudioRoundedShape(10.dp))
                .background(p.bgSurface.copy(alpha = 0.72f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FormatPill(
                label = s.exportRangeFull,
                selected = !useRangeExport,
                modifier = Modifier.weight(1f)
            ) { onToggleUseRange(false) }
            FormatPill(
                label = s.exportRangeSelection,
                selected = useRangeExport,
                modifier = Modifier.weight(1f)
            ) { onToggleUseRange(true) }
        }

        AnimatedVisibility(visible = useRangeExport) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(StudioRoundedShape(10.dp))
                        .background(p.bgCanvas.copy(alpha = 0.92f))
                        .border(0.75.dp, p.borderHairline, StudioRoundedShape(10.dp))
                        .pointerInput(safeTotalBars) {
                            var dragTarget = 0
                            var initStart = 1
                            var initEnd = 1
                            var accumDx = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val curS = latestStart
                                    val curE = latestEnd
                                    initStart = curS
                                    initEnd = curE
                                    accumDx = 0f
                                    val startX = ((curS - 1).toFloat() / safeTotalBars) * w
                                    val endX = (curE.toFloat() / safeTotalBars) * w
                                    val touchX = offset.x
                                    val distStart = abs(touchX - startX)
                                    val distEnd = abs(touchX - endX)
                                    val hitTol = 28f
                                    dragTarget = when {
                                        distStart <= hitTol && distStart <= distEnd -> 1
                                        distEnd <= hitTol -> 2
                                        touchX in startX..endX -> 3
                                        else -> {
                                            val barAt = (floor((touchX / w) * safeTotalBars).toInt() + 1).coerceIn(1, safeTotalBars)
                                            if (abs(barAt - curS) <= abs(barAt - curE)) {
                                                latestChangeBars(barAt.coerceAtMost(curE), curE)
                                                initStart = barAt.coerceAtMost(curE)
                                                1
                                            } else {
                                                latestChangeBars(curS, barAt.coerceAtLeast(curS))
                                                initEnd = barAt.coerceAtLeast(curS)
                                                2
                                            }
                                        }
                                    }
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    accumDx += dragAmount
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val deltaBars = ((accumDx / w) * safeTotalBars).roundToInt()
                                    when (dragTarget) {
                                        1 -> {
                                            val ns = (initStart + deltaBars).coerceIn(1, initEnd)
                                            latestChangeBars(ns, initEnd)
                                        }
                                        2 -> {
                                            val ne = (initEnd + deltaBars).coerceIn(initStart, safeTotalBars)
                                            latestChangeBars(initStart, ne)
                                        }
                                        3 -> {
                                            val span = initEnd - initStart
                                            val ns = (initStart + deltaBars).coerceIn(1, (safeTotalBars - span).coerceAtLeast(1))
                                            latestChangeBars(ns, (ns + span).coerceAtMost(safeTotalBars))
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val totalBeatsF = (safeTotalBars * beatsPerBar).toFloat().coerceAtLeast(1f)

                        val barStep = when {
                            safeTotalBars <= 16 -> 1
                            safeTotalBars <= 48 -> 4
                            else -> 8
                        }
                        for (b in 0..safeTotalBars step barStep) {
                            val x = (b.toFloat() / safeTotalBars) * w
                            drawLine(
                                color = p.borderHairline,
                                start = Offset(x, 0f),
                                end = Offset(x, h),
                                strokeWidth = StudioTokens.BorderHairline.toPx()
                            )
                        }

                        val visibleTracks = project.tracks.filterNot { it.isGroupTrack }
                        val rowH = if (visibleTracks.isNotEmpty()) ((h - 10f) / visibleTracks.size).coerceIn(3f, 8f) else 4f
                        visibleTracks.forEachIndexed { idx, tr ->
                            val y = 5f + idx * rowH
                            val col = Color(tr.colorHex).copy(alpha = 0.45f)
                            tr.clips.forEach { clip ->
                                val cx0 = ((clip.startBeat.toFloat() / totalBeatsF) * w).coerceIn(0f, w)
                                val cx1 = ((clip.endBeat.toFloat() / totalBeatsF) * w).coerceIn(cx0 + 1.5f, w)
                                drawRoundRect(
                                    color = col,
                                    topLeft = Offset(cx0, y),
                                    size = Size((cx1 - cx0).coerceAtLeast(1.5f), (rowH - 1.5f).coerceAtLeast(1.5f)),
                                    cornerRadius = CornerRadius(2f, 2f)
                                )
                            }
                        }

                        val selX0 = ((safeStart - 1).toFloat() / safeTotalBars) * w
                        val selX1 = (safeEnd.toFloat() / safeTotalBars) * w
                        drawRect(
                            color = p.accentPrimary.copy(alpha = 0.22f),
                            topLeft = Offset(selX0, 0f),
                            size = Size((selX1 - selX0).coerceAtLeast(3f), h)
                        )
                        if (selX0 > 0f) {
                            drawRect(Color.Black.copy(alpha = 0.26f), Offset.Zero, Size(selX0, h))
                        }
                        if (selX1 < w) {
                            drawRect(Color.Black.copy(alpha = 0.26f), Offset(selX1, 0f), Size(w - selX1, h))
                        }
                        drawRect(p.accentPrimary, Offset(selX0, 0f), Size(3.dp.toPx(), h))
                        drawRect(p.accentPrimary, Offset((selX1 - 3.dp.toPx()).coerceAtLeast(selX0), 0f), Size(3.dp.toPx(), h))
                    }

                    Text(
                        text = if (isZh) "第 $safeStart–$safeEnd 小节 · ${"%.1f".format(selectedSec)}s"
                        else "Bar $safeStart–$safeEnd · ${"%.1f".format(selectedSec)}s",
                        color = p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                            .clip(StudioRoundedShape(6.dp))
                            .background(p.bgElevated.copy(alpha = 0.85f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ExportBarNumberField(
                        label = s.exportStartBar,
                        text = startText,
                        onTextChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(4)
                            startText = digits
                            digits.toIntOrNull()?.let { v ->
                                val clamped = v.coerceIn(1, safeTotalBars)
                                onChangeBars(clamped, safeEnd.coerceAtLeast(clamped))
                            }
                        },
                        onStep = { delta ->
                            val next = (safeStart + delta).coerceIn(1, safeEnd)
                            onChangeBars(next, safeEnd)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    ExportBarNumberField(
                        label = s.exportEndBar,
                        text = endText,
                        onTextChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(4)
                            endText = digits
                            digits.toIntOrNull()?.let { v ->
                                val clamped = v.coerceIn(safeStart, safeTotalBars)
                                onChangeBars(safeStart, clamped)
                            }
                        },
                        onStep = { delta ->
                            val next = (safeEnd + delta).coerceIn(safeStart, safeTotalBars)
                            onChangeBars(safeStart, next)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(StudioRoundedShape(8.dp))
                            .background(p.bgSurface)
                            .clickable { onPullFromTimelineLoop() }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Loop, null, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = s.exportSyncFromTimeline,
                            color = p.textPrimary,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(StudioRoundedShape(8.dp))
                            .background(p.bgSurface)
                            .clickable { onPushToTimelineLoop() }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.SyncAlt, null, tint = p.textSecondary, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isZh) "同步到时间轴循环" else "Sync to Loop Bar",
                            color = p.textSecondary,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportBarNumberField(
    label: String,
    text: String,
    onTextChange: (String) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = p.textMuted, fontSize = 9.5.sp, maxLines = 1)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(StudioRoundedShape(8.dp))
                .background(p.bgSurface)
                .border(0.6.dp, p.borderHairline, StudioRoundedShape(8.dp))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(StudioRoundedShape(6.dp))
                    .clickable { onStep(-1) },
                contentAlignment = Alignment.Center
            ) {
                Text("−", color = p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = TextStyle(
                    color = p.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                cursorBrush = SolidColor(p.accentPrimary),
                modifier = Modifier.widthIn(min = 24.dp, max = 56.dp)
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(StudioRoundedShape(6.dp))
                    .clickable { onStep(1) },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
