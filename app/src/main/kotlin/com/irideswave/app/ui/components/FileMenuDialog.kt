package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.DawProjectModel
import com.irideswave.model.SavedProjectMeta
import com.irideswave.model.TrackModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    PROJECT_IRIDES("irides", "application/json", "IRIDES")
}

data class ExportRangeSpec(
    val startBeat: Double,
    val endBeat: Double,
    val startBar: Int,
    val endBar: Int
)

/**
 * ReveriePaint-inspired Top-Right Floating File / Export / Share / Creative Log Popover.
 *  - Unified entry/exit animation driven by StudioMotion & user AnimationSpeed.
 *  - Supports WAV, MP3 (320k LAME), M4A (AAC), FLAC (Lossless), MIDI, and .irides Project export (Save & Share).
 *  - Creative Log sits cleanly at the BOTTOM below all file & export actions.
 */
@Composable
fun FileExportPopover(
    visible: Boolean,
    project: DawProjectModel,
    savedProjects: List<SavedProjectMeta>,
    onSaveLocalProject: (String) -> Unit,
    onExportSaveFormat: (ExportFormat, ExportRangeSpec?) -> Unit,
    onExportShareFormat: (ExportFormat, ExportRangeSpec?) -> Unit,
    onSyncLoopRangeToTimeline: (Double, Double) -> Unit = { _, _ -> },
    onImportAudio: () -> Unit,
    onImportProjectFile: () -> Unit,
    onCollectAllMedia: () -> Unit = {},
    onExportProjectPackage: () -> Unit = {},
    onNewProject: () -> Unit,
    onLoadProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    var nameInput by remember(project.name) { mutableStateOf(project.name) }
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var useRangeExport by remember { mutableStateOf(false) }
    val beatsPerBar = project.beatsPerBar.coerceAtLeast(1.0)
    // Skip computing project bar length on every edit while the popover is hidden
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
    var showLocalList by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val cardShape = RoundedCornerShape(22.dp)

    fun currentExportRangeOrNull(): ExportRangeSpec? {
        if (!useRangeExport) return null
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
        // Dimmed click-outside scrim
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

        // Animated Top-Right Floating Glass Card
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
                    .width(348.dp)
                    .shadow(26.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.97f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { /* eat clicks inside popover */ }
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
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

                // 1. Project Name + Local Save (lightweight Morandi BasicTextField for zero-lag popover open!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val nameShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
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
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.accentPrimary.copy(alpha = 0.18f))
                            .clickable { onSaveLocalProject(nameInput.trim().ifBlank { project.name }) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Save, contentDescription = s.fileSave, tint = p.accentPrimary, modifier = Modifier.size(18.dp))
                    }
                }

                // 1b. Export Scope: Full Song vs Fragment Range (Numeric Bars + Visual Mini-Timeline!)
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

                // 2. Multi-Format Export Selector (2 Rows x 3 Columns: WAV / MP3 / M4A + FLAC / MIDI / IRIDES)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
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
                        listOf(ExportFormat.AUDIO_FLAC, ExportFormat.MIDI_SMF, ExportFormat.PROJECT_IRIDES).forEach { fmt ->
                            FormatPill(
                                label = fmt.shortLabel,
                                selected = selectedFormat == fmt,
                                modifier = Modifier.weight(1f)
                            ) { selectedFormat = fmt }
                        }
                    }
                }

                // 3. ReveriePaint Dual Action CTA: Save + Share
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                val range = currentExportRangeOrNull()
                                onDismiss()
                                onExportSaveFormat(selectedFormat, range)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportSaveAction, color = p.onAccent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(RoundedCornerShape(14.dp))
                            .clickable {
                                val range = currentExportRangeOrNull()
                                onDismiss()
                                onExportShareFormat(selectedFormat, range)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // 4. Quick Import / New Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactActionTile(Icons.Default.AudioFile, s.fileImportAudio, p.accentPlay, Modifier.weight(1f)) {
                        onDismiss(); onImportAudio()
                    }
                    CompactActionTile(Icons.Default.FileUpload, s.fileImportProject, p.accentSecondary, Modifier.weight(1f)) {
                        onDismiss(); onImportProjectFile()
                    }
                    CompactActionTile(Icons.AutoMirrored.Filled.NoteAdd, s.fileNewProject, p.textSecondary, Modifier.weight(0.75f)) {
                        onDismiss(); onNewProject()
                    }
                }

                // 4b. Collect All & Self-Contained .iridespkg Package Export (T5)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactActionTile(Icons.Default.Inventory2, s.fileCollectAll, p.accentAmber, Modifier.weight(1f)) {
                        onDismiss(); onCollectAllMedia()
                    }
                    CompactActionTile(Icons.Default.FolderZip, s.fileExportPackage, p.accentPrimary, Modifier.weight(1f)) {
                        onDismiss(); onExportProjectPackage()
                    }
                }

                // 5. Toggleable Local Projects Accordion
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgPanel)
                        .clickable { showLocalList = !showLocalList }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${s.fileSavedList} (${savedProjects.size})", color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Icon(
                        if (showLocalList) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }

                if (showLocalList) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 156.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        savedProjects.take(24).forEach { meta ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(p.bgPanel)
                                    .clickable { onLoadProject(meta.fileName); onDismiss() }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(meta.projectName, color = p.textPrimary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(dateFmt.format(Date(meta.lastModifiedMs)), color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp)
                                }
                                IconToolButton(width = 24.dp, height = 24.dp, onClick = { onDeleteProject(meta.fileName) }) { _ ->
                                    Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }

                // 6. Creative Log Card at the BOTTOM (Work Time + Edits + Stats)
                val logShape = RoundedCornerShape(14.dp)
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

/**
 * Animated Floating Modal for Single-Track OR Multi-Track Mix Export triggered from Track menus.
 */
@Composable
fun TrackExportOverlay(
    project: DawProjectModel,
    tracks: List<TrackModel>,
    onExportSave: (List<TrackModel>, ExportFormat, ExportRangeSpec?) -> Unit,
    onExportShare: (List<TrackModel>, ExportFormat, ExportRangeSpec?) -> Unit,
    onSyncLoopRangeToTimeline: (Double, Double) -> Unit = { _, _ -> },
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    var rememberedTracks by remember { mutableStateOf(tracks) }
    if (tracks.isNotEmpty()) rememberedTracks = tracks
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var useRangeExport by remember { mutableStateOf(false) }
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
    val cardShape = RoundedCornerShape(22.dp)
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
                    .width(350.dp)
                    .shadow(26.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.98f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                                        .clip(RoundedCornerShape(4.5.dp))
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
                        .clip(RoundedCornerShape(13.dp))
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                val range = currentTrackExportRangeOrNull()
                                onDismiss()
                                onExportSave(activeTracks, selectedFormat, range)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportSaveAction, color = p.onAccent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(RoundedCornerShape(14.dp))
                            .clickable {
                                val range = currentTrackExportRangeOrNull()
                                onDismiss()
                                onExportShare(activeTracks, selectedFormat, range)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/**
 * Direct Home-Screen Project Export Dialog (WAV / MP3 / M4A / FLAC / MIDI / IRIDES)
 * so users can export or share any saved project without entering Studio!
 */
@Composable
fun HomeProjectExportDialog(
    projectMeta: SavedProjectMeta?,
    onExportSave: (SavedProjectMeta, ExportFormat) -> Unit,
    onExportShare: (SavedProjectMeta, ExportFormat) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    var selectedFormat by remember { mutableStateOf(ExportFormat.AUDIO_WAV) }
    var rememberedMeta by remember { mutableStateOf<SavedProjectMeta?>(null) }
    if (projectMeta != null) rememberedMeta = projectMeta
    val activeMeta = projectMeta ?: rememberedMeta
    val visible = projectMeta != null
    val cardShape = RoundedCornerShape(22.dp)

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
                    .widthIn(min = 280.dp, max = 356.dp)
                    .padding(horizontal = 16.dp)
                    .shadow(24.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(cardShape)
                    .background(p.bgElevated.copy(alpha = 0.98f))
                    .glassBorder(cardShape)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) {}
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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

                // All 6 Formats: WAV / MP3 / M4A + FLAC / MIDI / IRIDES
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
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
                        listOf(ExportFormat.AUDIO_FLAC, ExportFormat.MIDI_SMF, ExportFormat.PROJECT_IRIDES).forEach { fmt ->
                            FormatPill(fmt.shortLabel, selectedFormat == fmt, Modifier.weight(1f)) { selectedFormat = fmt }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                onDismiss()
                                onExportSave(activeMeta, selectedFormat)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.FileDownload, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportSaveAction, color = p.onAccent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.bgSurface)
                            .glassBorder(RoundedCornerShape(14.dp))
                            .clickable {
                                onDismiss()
                                onExportShare(activeMeta, selectedFormat)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.Share, null, tint = p.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.exportShareAction, color = p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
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
            .clip(RoundedCornerShape(10.dp))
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
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) p.bgSurfaceHover else Color.Transparent)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) p.textPrimary else p.textMuted,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(p.bgPanel)
            .clickable { onClick() }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = tint, fontSize = 10.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
            .clip(RoundedCornerShape(13.dp))
            .background(p.bgPanel)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Mode Toggle: Full Song vs Selected Bar Range
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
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
                // Visual Mini-Timeline Strip with draggable Start / End handles and range body
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.bgCanvas.copy(alpha = 0.92f))
                        .border(0.75.dp, p.borderHairline, RoundedCornerShape(10.dp))
                        .pointerInput(safeTotalBars) {
                            var dragTarget = 0 // 0=none, 1=startHandle, 2=endHandle, 3=body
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
                                            // Jump closer edge to touch position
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

                        // Bar ticks
                        val barStep = when {
                            safeTotalBars <= 16 -> 1
                            safeTotalBars <= 48 -> 4
                            else -> 8
                        }
                        for (b in 0..safeTotalBars step barStep) {
                            val x = (b.toFloat() / safeTotalBars) * w
                            drawLine(
                                color = p.borderHairline.copy(alpha = 0.55f),
                                start = Offset(x, 0f),
                                end = Offset(x, h),
                                strokeWidth = 1f
                            )
                        }

                        // Mini clip bars per track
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

                        // Highlighted selected export range
                        val selX0 = ((safeStart - 1).toFloat() / safeTotalBars) * w
                        val selX1 = (safeEnd.toFloat() / safeTotalBars) * w
                        drawRect(
                            color = p.accentPrimary.copy(alpha = 0.22f),
                            topLeft = Offset(selX0, 0f),
                            size = Size((selX1 - selX0).coerceAtLeast(3f), h)
                        )
                        // Dimmed exterior regions
                        if (selX0 > 0f) {
                            drawRect(Color.Black.copy(alpha = 0.26f), Offset.Zero, Size(selX0, h))
                        }
                        if (selX1 < w) {
                            drawRect(Color.Black.copy(alpha = 0.26f), Offset(selX1, 0f), Size(w - selX1, h))
                        }
                        // Crisp start / end drag handles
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
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.bgElevated.copy(alpha = 0.85f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }

                // Numeric Bar Input Steppers (Start Bar / End Bar)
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

                // Timeline Loop Bar 2-way sync actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(8.dp))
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
                            .clip(RoundedCornerShape(8.dp))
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
                .clip(RoundedCornerShape(8.dp))
                .background(p.bgSurface)
                .border(0.6.dp, p.borderHairline, RoundedCornerShape(8.dp))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(RoundedCornerShape(6.dp))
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
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onStep(1) },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = p.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
