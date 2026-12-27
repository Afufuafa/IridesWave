package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.model.FlexMarker
import com.irideswave.model.FlexSyncMode
import com.irideswave.model.MidiClipModel
import com.irideswave.model.WaveformDetail
import com.irideswave.model.WaveformStyle
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Dedicated Desktop-Class Audio Clip Inspector & High-Resolution Waveform Editor:
 * Replaces the Piano Roll bottom tab whenever an Audio Track / Audio Clip is active.
 *  - Left Ableton-style Audio Clip Inspector: Gain (dB + numeric input), Start Offset (s),
 *    Clip Length / Reset Full Length, Active/Mute & Loop toggles, File & Duration readout.
 *  - Right Synchronized Beat/Bar Ruler + High-Resolution Mirrored Waveform Canvas:
 *    visualizes clipGain and audioOffsetSec in real time, supports 1-finger tap seek and 2-finger pan.
 */
@Composable
fun AudioClipEditor(
    clip: MidiClipModel?,
    bpm: Double,
    beatsPerBar: Double,
    beatStep: Double,
    trackColorHex: Long,
    playheadBeat: Double,
    playheadBeatProvider: () -> Double = { playheadBeat },
    waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    isApplyingAudio: Boolean = false,
    onEstimateBpm: (suspend (MidiClipModel) -> Double)? = null,
    onPreviewClip: (MidiClipModel) -> Unit = {},
    onUpdateClip: (MidiClipModel, commitHistory: Boolean) -> Unit,
    onSeekBeat: (Double) -> Unit,
    onImportAudioClick: () -> Unit,
    onInfoHint: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val scope = rememberCoroutineScope()

    if (clip == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(p.bgCanvas),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = p.textMuted.copy(alpha = 0.65f),
                    modifier = Modifier.size(30.dp)
                )
                Text(s.audioClipNoClip, color = p.textMuted, fontSize = 12.sp)
                Row(
                    modifier = Modifier
                        .clip(StudioRoundedShape(14.dp))
                        .background(p.accentPrimary.copy(alpha = 0.16f))
                        .glassBorder(StudioRoundedShape(14.dp))
                        .clickable { onImportAudioClick() }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.AudioFile, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                    Text(s.fileImportAudio, color = p.accentPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        return
    }

    var showInspector by remember { mutableStateOf(true) }
    var beatWidthDp by remember { mutableFloatStateOf(36f) }
    var isDetectingBpm by remember { mutableStateOf(false) }
    // Local 60/120fps draft preview state during slider/marker drags -> zero JNI/audio stalls until finger lifts!
    var draftGain by remember(clip.id, clip.clipGain) { mutableFloatStateOf(clip.clipGain) }
    var draftOffsetSec by remember(clip.id, clip.audioOffsetSec) { mutableDoubleStateOf(clip.audioOffsetSec) }
    var draftLengthBeats by remember(clip.id, clip.lengthBeats) { mutableDoubleStateOf(clip.lengthBeats) }
    var draftFlexBpm by remember(clip.id, clip.flexOriginalBpm) { mutableDoubleStateOf(clip.flexOriginalBpm) }
    var draftFlexPitch by remember(clip.id, clip.flexPitchSemitones) { mutableFloatStateOf(clip.flexPitchSemitones) }
    var draftFlexMarkers by remember(clip.id) { mutableStateOf(clip.flexMarkers) }
    // Pure Draw-Phase marker states: read directly inside Canvas.onDraw for instant zero-recomposition finger tracking!
    val liveFlexMarkersState = remember(clip.id) { mutableStateOf(clip.flexMarkers) }
    val liveDraggedMarkerIdxState = remember(clip.id) { mutableIntStateOf(-1) }
    LaunchedEffect(clip.id, clip.flexMarkers) {
        if (liveDraggedMarkerIdxState.intValue < 0) {
            draftFlexMarkers = clip.flexMarkers
            liveFlexMarkersState.value = clip.flexMarkers
        }
    }
    val displayClip = remember(clip, draftGain, draftOffsetSec, draftLengthBeats, draftFlexBpm, draftFlexPitch, draftFlexMarkers) {
        clip.copy(
            clipGain = draftGain,
            audioOffsetSec = draftOffsetSec,
            lengthBeats = draftLengthBeats,
            flexOriginalBpm = draftFlexBpm,
            flexPitchSemitones = draftFlexPitch,
            flexMarkers = draftFlexMarkers
        )
    }

    val horizontalScroll = rememberScrollState()
    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.dp.toPx() }
    val clipColor = Color(if (clip.muted) 0xFF6B7280L else clip.colorHex)

    val safeBpm = bpm.coerceIn(40.0, 240.0)
    val safeBeatsPerBar = beatsPerBar.coerceAtLeast(1.0)
    val safeBeatStep = beatStep.coerceAtLeast(0.25)

    val contentEndBeat = clip.endBeat
    val visibleBars = (ceil(contentEndBeat / safeBeatsPerBar).toInt() + 8).coerceAtLeast(16)
    val totalSongBeats = visibleBars * safeBeatsPerBar
    val gridWidthDp = (totalSongBeats * beatWidthDp).dp

    val latestClip by rememberUpdatedState(clip)
    val latestDisplayClip by rememberUpdatedState(displayClip)
    val latestPreviewCb by rememberUpdatedState(onPreviewClip)
    val latestUpdateCb by rememberUpdatedState(onUpdateClip)
    val latestSeekCb by rememberUpdatedState(onSeekBeat)
    var lastTapMs by remember { mutableLongStateOf(0L) }
    var lastTapX by remember { mutableFloatStateOf(-999f) }
    var lastSliderPreviewMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(clip.id) {
        val targetX = ((clip.startBeat - 0.5).coerceAtLeast(0.0) * beatPx).toInt()
        horizontalScroll.scrollTo(targetX.coerceAtLeast(0))
    }

    fun formatDuration(sec: Double): String {
        val safe = sec.coerceAtLeast(0.0)
        val mins = (safe / 60.0).toInt()
        val rem = safe - mins * 60.0
        return "%d:%04.1f".format(mins, rem)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(p.bgCanvas)
    ) {
        val isCompactNarrow = maxWidth < 560.dp
        LaunchedEffect(isCompactNarrow) {
            if (isCompactNarrow) showInspector = false
        }
        Column(modifier = Modifier.fillMaxSize()) {
        // ================= TOP TOOLBAR =================
        val isZhToolbar = s.flexSyncTitle.any { it.code >= 0x4E00 }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .background(p.bgPanel)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconToolButton(
                active = showInspector,
                activeColor = p.accentPrimary.copy(alpha = 0.24f),
                activeContentColor = p.accentPrimary,
                width = 26.dp,
                height = 24.dp,
                cornerRadius = 12.dp,
                onClick = { showInspector = !showInspector; onInfoHint(s.clipInspectorTitle) }
            ) { fg ->
                Icon(Icons.Default.Tune, contentDescription = s.clipInspectorTitle, tint = fg, modifier = Modifier.size(14.dp))
            }

            Row(
                modifier = Modifier
                    .height(24.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(clipColor.copy(alpha = 0.16f))
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Default.GraphicEq, null, tint = clipColor, modifier = Modifier.size(13.dp))
                Text(
                    text = clip.name,
                    color = p.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = "${formatDuration(clip.audioDurationSec)} · %.1f B".format(clip.lengthBeats / safeBeatsPerBar),
                color = p.textSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )

            Spacer(Modifier.width(4.dp))

            // Horizontal Waveform Zoom Compact Steppable Slider
            StudioCompactSlider(
                icon = Icons.Default.ZoomIn,
                label = if (isZhToolbar) "缩放" else "Zoom",
                value = beatWidthDp,
                valueRange = 8f..160f,
                step = 8f,
                valueText = "${beatWidthDp.roundToInt()}",
                accentColor = p.accentSecondary,
                defaultValue = 36f,
                onValueChange = { beatWidthDp = it },
                modifier = Modifier.width(172.dp)
            )

            IconToolButton(
                width = 24.dp,
                height = 24.dp,
                onClick = {
                    beatWidthDp = 36f
                    scope.launch {
                        horizontalScroll.scrollTo(((clip.startBeat - 0.5).coerceAtLeast(0.0) * with(density) { 36f.dp.toPx() }).toInt())
                    }
                }
            ) { fg ->
                Icon(Icons.Default.FitScreen, contentDescription = s.fitView, tint = fg, modifier = Modifier.size(14.dp))
            }

            ElevatedIconToolButton(
                width = 26.dp,
                height = 24.dp,
                onClick = onImportAudioClick
            ) { _ ->
                Icon(Icons.Default.AudioFile, contentDescription = s.fileImportAudio, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

        // ================= BODY: [AUDIO CLIP INSPECTOR] | [WAVEFORM TIMELINE] =================
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showInspector,
                enter = StudioMotion.leftPanelEnter(animSpeed),
                exit = StudioMotion.leftPanelExit(animSpeed)
            ) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    AudioClipInspectorSidebar(
                        clip = displayClip,
                        bpm = safeBpm,
                        beatsPerBar = safeBeatsPerBar,
                        accentColor = Color(trackColorHex),
                        isDetectingBpm = isDetectingBpm,
                        formatDuration = ::formatDuration,
                        onDetectBpm = {
                            val cb = onEstimateBpm ?: return@AudioClipInspectorSidebar
                            if (isDetectingBpm) return@AudioClipInspectorSidebar
                            isDetectingBpm = true
                            scope.launch {
                                try {
                                    val est = cb(displayClip).coerceIn(40.0, 240.0)
                                    draftFlexBpm = est
                                    val updated = displayClip.copy(
                                        flexEnabled = true,
                                        flexOriginalBpm = est
                                    )
                                    onUpdateClip(updated, true)
                                    onInfoHint("${s.flexSyncTitle}: %.0f BPM".format(est))
                                } finally {
                                    isDetectingBpm = false
                                }
                            }
                        },
                        onDraftChange = { newGain, newOffsetSec, newLenBeats, newFlexBpm, newFlexPitch ->
                            draftGain = newGain
                            draftOffsetSec = newOffsetSec
                            draftLengthBeats = newLenBeats
                            draftFlexBpm = newFlexBpm
                            draftFlexPitch = newFlexPitch
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastSliderPreviewMs >= 16L) {
                                lastSliderPreviewMs = nowMs
                                latestPreviewCb(
                                    latestDisplayClip.copy(
                                        clipGain = newGain,
                                        audioOffsetSec = newOffsetSec,
                                        lengthBeats = newLenBeats,
                                        flexOriginalBpm = newFlexBpm,
                                        flexPitchSemitones = newFlexPitch,
                                        flexMarkers = liveFlexMarkersState.value
                                    )
                                )
                            }
                        },
                        onCommitDraft = {
                            val committed = clip.copy(
                                clipGain = draftGain,
                                audioOffsetSec = draftOffsetSec,
                                lengthBeats = draftLengthBeats,
                                flexOriginalBpm = draftFlexBpm,
                                flexPitchSemitones = draftFlexPitch,
                                flexMarkers = liveFlexMarkersState.value
                            )
                            draftFlexMarkers = liveFlexMarkersState.value
                            onUpdateClip(committed, true)
                        },
                        onCommitClip = { updatedClip ->
                            draftGain = updatedClip.clipGain
                            draftOffsetSec = updatedClip.audioOffsetSec
                            draftLengthBeats = updatedClip.lengthBeats
                            draftFlexBpm = updatedClip.flexOriginalBpm
                            draftFlexPitch = updatedClip.flexPitchSemitones
                            draftFlexMarkers = updatedClip.flexMarkers
                            liveFlexMarkersState.value = updatedClip.flexMarkers
                            onUpdateClip(updatedClip, true)
                        }
                    )
                    Box(modifier = Modifier.width(0.5.dp).fillMaxHeight().background(p.borderHairline))
                }
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                // Bar / Beat Ruler (tap to seek playhead!)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .background(p.bgPanel)
                        .horizontalScroll(horizontalScroll)
                        .pointerInput(beatPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                latestSeekCb((down.position.x / beatPx).toDouble().coerceAtLeast(0.0))
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.width(gridWidthDp).fillMaxHeight()) {
                        // Active clip highlight strip on ruler
                        drawRoundRect(
                            color = clipColor.copy(alpha = 0.85f),
                            topLeft = Offset((clip.startBeat * beatPx).toFloat(), 2.dp.toPx()),
                            size = Size((clip.lengthBeats * beatPx).toFloat(), 5.dp.toPx()),
                            cornerRadius = CornerRadius(2.5.dp.toPx())
                        )

                        val totalSteps = ceil(totalSongBeats / safeBeatStep).toInt()
                        for (st in 0..totalSteps) {
                            val beat = st * safeBeatStep
                            val x = (beat * beatPx).toFloat()
                            val modBar = beat % safeBeatsPerBar
                            val isBar = modBar < 1e-3 || abs(modBar - safeBeatsPerBar) < 1e-3
                            drawLine(
                                color = if (isBar) p.gridBarLine else p.gridBeatLine,
                                start = Offset(x, if (isBar) 8.dp.toPx() else size.height * 0.62f),
                                end = Offset(x, size.height),
                                strokeWidth = if (isBar) 1.dp.toPx() else 0.6.dp.toPx()
                            )
                        }
                    }
                    val barStepLabel = if (beatWidthDp < 16f) 4 else if (beatWidthDp < 24f) 2 else 1
                    for (bar in 0 until visibleBars step barStepLabel) {
                        Text(
                            text = "${bar + 1}",
                            color = p.textSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.5.sp,
                            modifier = Modifier.offset(x = (bar * safeBeatsPerBar * beatWidthDp + 4.0).dp, y = 9.dp)
                        )
                    }
                }

                Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

                // Main Full-Height Mirrored Waveform Canvas (1-finger tap seek, 2-finger pan)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalScroll(horizontalScroll, enabled = false)
                ) {
                    Canvas(
                        modifier = Modifier
                            .width(gridWidthDp)
                            .fillMaxHeight()
                            .pointerInput(clip.id, beatPx) {
                                val hitRadiusPx = 28.dp.toPx()
                                awaitEachGesture {
                                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                                    val downPos = firstDown.position
                                    val curClip = latestDisplayClip
                                    val initialMarkers = liveFlexMarkersState.value.sortedBy { it.targetBeat }
                                    // Pick the closest FlexSync anchor marker pin within generous touch radius
                                    var draggedMarkerIdx = -1
                                    if (curClip.flexEnabled && initialMarkers.isNotEmpty()) {
                                        var bestDist = hitRadiusPx
                                        for (idx in initialMarkers.indices) {
                                            val mx = ((curClip.startBeat + initialMarkers[idx].targetBeat) * beatPx).toFloat()
                                            val d = abs(downPos.x - mx)
                                            if (d <= bestDist) {
                                                bestDist = d
                                                draggedMarkerIdx = idx
                                            }
                                        }
                                    }
                                    if (draggedMarkerIdx >= 0) {
                                        firstDown.consume()
                                        liveDraggedMarkerIdxState.intValue = draggedMarkerIdx
                                    }
                                    var moved = false
                                    var isPan = false
                                    var workingMarkers = initialMarkers
                                    var lastPreviewMs = 0L
                                    try {
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val pressed = ev.changes.filter { it.pressed }
                                            if (pressed.isEmpty()) {
                                                liveDraggedMarkerIdxState.intValue = -1
                                                if (draggedMarkerIdx >= 0 && moved) {
                                                    val finalMarkers = workingMarkers.toList()
                                                    liveFlexMarkersState.value = finalMarkers
                                                    draftFlexMarkers = finalMarkers
                                                    val committed = latestDisplayClip.copy(flexMarkers = finalMarkers)
                                                    latestUpdateCb(committed, true)
                                                } else if (!moved && !isPan) {
                                                    val nowMs = System.currentTimeMillis()
                                                    val isDoubleTap = (nowMs - lastTapMs) < 320L && abs(downPos.x - lastTapX) < 32f
                                                    lastTapMs = nowMs
                                                    lastTapX = downPos.x
                                                    val tappedSongBeat = (downPos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                                    if (isDoubleTap && curClip.flexEnabled &&
                                                        tappedSongBeat > curClip.startBeat + 0.125 &&
                                                        tappedSongBeat < curClip.endBeat - 0.125
                                                    ) {
                                                        val localBeat = (tappedSongBeat - curClip.startBeat).coerceIn(0.125, curClip.lengthBeats - 0.125)
                                                        val existingIdx = workingMarkers.indexOfFirst { abs(it.targetBeat - localBeat) < 0.25 }
                                                        val nextMarkers = if (existingIdx >= 0) {
                                                            // Double-tapping an existing anchor removes it!
                                                            workingMarkers.filterIndexed { i, _ -> i != existingIdx }
                                                        } else {
                                                            val origSecPerBeat = 60.0 / curClip.flexOriginalBpm.coerceIn(40.0, 240.0)
                                                            val srcSec = if (workingMarkers.isEmpty()) {
                                                                curClip.audioOffsetSec + localBeat * origSecPerBeat
                                                            } else {
                                                                var prevBeat = 0.0
                                                                var prevSec = curClip.audioOffsetSec
                                                                var mapped: Double? = null
                                                                for (mk in workingMarkers) {
                                                                    if (mk.targetBeat <= prevBeat + 1e-6) continue
                                                                    if (localBeat <= mk.targetBeat) {
                                                                        val t = (localBeat - prevBeat) / (mk.targetBeat - prevBeat)
                                                                        mapped = prevSec + t * (mk.sourceSec - prevSec)
                                                                        break
                                                                    }
                                                                    prevBeat = mk.targetBeat
                                                                    prevSec = mk.sourceSec
                                                                }
                                                                mapped ?: (prevSec + (localBeat - prevBeat) * origSecPerBeat)
                                                            }
                                                            (workingMarkers + FlexMarker(sourceSec = srcSec, targetBeat = localBeat))
                                                                .sortedBy { it.targetBeat }
                                                        }
                                                        liveFlexMarkersState.value = nextMarkers
                                                        draftFlexMarkers = nextMarkers
                                                        latestUpdateCb(curClip.copy(flexMarkers = nextMarkers), true)
                                                    } else {
                                                        latestSeekCb(tappedSongBeat)
                                                    }
                                                }
                                                break
                                            }
                                            if (pressed.size >= 2) {
                                                isPan = true
                                                draggedMarkerIdx = -1
                                                liveDraggedMarkerIdxState.intValue = -1
                                                var sumDx = 0f
                                                for (ch in pressed) {
                                                    sumDx += ch.positionChange().x
                                                    ch.consume()
                                                }
                                                val avgDx = sumDx / pressed.size
                                                if (abs(avgDx) > 0.2f) {
                                                    scope.launch {
                                                        horizontalScroll.scrollTo(
                                                            (horizontalScroll.value - avgDx.toInt()).coerceIn(0, horizontalScroll.maxValue)
                                                        )
                                                    }
                                                }
                                            } else {
                                                val ch = pressed.first()
                                                val dx = ch.positionChange().x
                                                val moveThreshold = if (draggedMarkerIdx >= 0) 1.5f else 6f
                                                if (!moved && (ch.position - downPos).getDistance() > moveThreshold) {
                                                    moved = true
                                                }
                                                if (draggedMarkerIdx >= 0) {
                                                    ch.consume()
                                                    if (moved) {
                                                        val localBeatRaw = ((ch.position.x / beatPx).toDouble() - curClip.startBeat)
                                                        val prevLimit = if (draggedMarkerIdx > 0) workingMarkers[draggedMarkerIdx - 1].targetBeat + 0.125 else 0.125
                                                        val nextLimit = if (draggedMarkerIdx + 1 < workingMarkers.size) workingMarkers[draggedMarkerIdx + 1].targetBeat - 0.125 else (curClip.lengthBeats - 0.125).coerceAtLeast(prevLimit)
                                                        val clampedBeat = localBeatRaw.coerceIn(prevLimit, nextLimit.coerceAtLeast(prevLimit))
                                                        val updatedList = workingMarkers.mapIndexed { idx, mk ->
                                                            if (idx == draggedMarkerIdx) mk.copy(targetBeat = clampedBeat) else mk
                                                        }
                                                        workingMarkers = updatedList
                                                        // Direct draw-phase invalidation: tracks finger instantaneously at 60/120fps!
                                                        liveFlexMarkersState.value = updatedList
                                                        val nowMs = System.currentTimeMillis()
                                                        if (nowMs - lastPreviewMs >= 16L) {
                                                            lastPreviewMs = nowMs
                                                            latestPreviewCb(latestDisplayClip.copy(flexMarkers = updatedList))
                                                        }
                                                    }
                                                } else if (moved) {
                                                    ch.consume()
                                                    scope.launch {
                                                        horizontalScroll.scrollTo(
                                                            (horizontalScroll.value - dx.toInt()).coerceIn(0, horizontalScroll.maxValue)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        liveDraggedMarkerIdxState.intValue = -1
                                    }
                                }
                            }
                    ) {
                        val liveMarkers = liveFlexMarkersState.value
                        val activeDragIdx = liveDraggedMarkerIdxState.intValue
                        val activeStartX = (displayClip.startBeat * beatPx).toFloat()
                        val activeEndX = (displayClip.endBeat * beatPx).toFloat()
                        val activeWidth = (activeEndX - activeStartX).coerceAtLeast(2f)
                        val midY = size.height * 0.5f

                        // 1. Dimmed outside-clip timeline background
                        if (activeStartX > 0f) {
                            drawRect(
                                color = p.bgDeepest.copy(alpha = 0.45f),
                                topLeft = Offset.Zero,
                                size = Size(activeStartX, size.height)
                            )
                        }
                        if (activeEndX < size.width) {
                            drawRect(
                                color = p.bgDeepest.copy(alpha = 0.45f),
                                topLeft = Offset(activeEndX, 0f),
                                size = Size((size.width - activeEndX).coerceAtLeast(0f), size.height)
                            )
                        }

                        // 2. Active Clip Subtle Glass Backdrop
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    clipColor.copy(alpha = 0.14f),
                                    clipColor.copy(alpha = 0.06f),
                                    clipColor.copy(alpha = 0.14f)
                                )
                            ),
                            topLeft = Offset(activeStartX, 0f),
                            size = Size(activeWidth, size.height)
                        )

                        // 3. Beat & Bar Grid Lines
                        val totalSteps = ceil(totalSongBeats / safeBeatStep).toInt()
                        for (st in 0..totalSteps) {
                            val beat = st * safeBeatStep
                            val x = (beat * beatPx).toFloat()
                            val modBar = beat % safeBeatsPerBar
                            val isBar = modBar < 1e-3 || abs(modBar - safeBeatsPerBar) < 1e-3
                            drawLine(
                                color = if (isBar) p.gridBarLine.copy(alpha = 0.72f) else p.gridBeatLine.copy(alpha = 0.42f),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = if (isBar) 0.9.dp.toPx() else 0.5.dp.toPx()
                            )
                        }

                        // 4. Center Zero-Crossing Hairline
                        drawLine(
                            color = p.textMuted.copy(alpha = 0.28f),
                            start = Offset(0f, midY),
                            end = Offset(size.width, midY),
                            strokeWidth = 0.8.dp.toPx()
                        )

                        // 5. IridesWave Signature Waveform Renderer (respects Settings style & detail!)
                        val peaks = displayClip.waveformPeaks
                        if (peaks.isNotEmpty() && activeWidth > 2f) {
                            val totalDurSec = displayClip.audioDurationSec.coerceAtLeast(0.01)
                            val clipDurSec = (displayClip.lengthBeats * (60.0 / safeBpm)).coerceAtLeast(0.005)
                            val startSec = displayClip.audioOffsetSec.coerceIn(0.0, totalDurSec)
                            val endSec = (startSec + clipDurSec).coerceAtMost(totalDurSec)
                            val startFrac = (startSec / totalDurSec).coerceIn(0.0, 0.999)
                            val endFrac = (endSec / totalDurSec).coerceIn(startFrac + 1e-4, 1.0)
                            val visibleAudioRatio = if (displayClip.flexEnabled) {
                                1.0
                            } else {
                                ((endSec - startSec) / clipDurSec).coerceIn(0.0, 1.0)
                            }
                            val audioDrawWidth = (activeWidth * visibleAudioRatio.toFloat()).coerceAtMost(activeWidth)
                            clipRect(left = activeStartX, top = 0f, right = activeEndX, bottom = size.height) {
                                if (audioDrawWidth > 2f) {
                                    drawStudioWaveform(
                                        peaks = peaks,
                                        startFrac = startFrac,
                                        endFrac = endFrac,
                                        originX = activeStartX,
                                        drawWidth = audioDrawWidth,
                                        drawHeight = size.height,
                                        clipColor = clipColor,
                                        accentPrimary = p.accentPrimary,
                                        accentSecondary = p.accentSecondary,
                                        isLight = p.isLight,
                                        gainVisual = displayClip.clipGain.coerceIn(0.05f, 2.0f),
                                        style = waveformStyle,
                                        detail = waveformDetail,
                                        flexEnabled = displayClip.flexEnabled,
                                        bpm = safeBpm,
                                        flexOriginalBpm = displayClip.flexOriginalBpm,
                                        audioOffsetSec = displayClip.audioOffsetSec,
                                        audioDurationSec = displayClip.audioDurationSec,
                                        clipLengthBeats = displayClip.lengthBeats,
                                        flexMarkers = liveMarkers
                                    )
                                }
                            }
                        }

                        // 6. Clip Start / End Boundary Markers
                        drawLine(
                            color = clipColor.copy(alpha = 0.92f),
                            start = Offset(activeStartX, 0f),
                            end = Offset(activeStartX, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
                        drawLine(
                            color = clipColor.copy(alpha = 0.92f),
                            start = Offset(activeEndX, 0f),
                            end = Offset(activeEndX, size.height),
                            strokeWidth = 2.dp.toPx()
                        )

                        // 6b. FlexSync Elastic Anchor Pins (amber diamond pinhead + vertical guide line!)
                        if (displayClip.flexEnabled && liveMarkers.isNotEmpty()) {
                            val pinHalfBase = 6.dp.toPx()
                            val pinTop = 4.dp.toPx()
                            liveMarkers.forEachIndexed { idx, mk ->
                                val isActiveDrag = idx == activeDragIdx
                                val pinHalf = if (isActiveDrag) pinHalfBase * 1.25f else pinHalfBase
                                val mx = ((displayClip.startBeat + mk.targetBeat) * beatPx).toFloat()
                                if (mx in activeStartX..activeEndX) {
                                    if (isActiveDrag) {
                                        drawCircle(
                                            color = p.accentAmber.copy(alpha = 0.28f),
                                            radius = pinHalf * 2.0f,
                                            center = Offset(mx, pinTop + pinHalf)
                                        )
                                    }
                                    drawLine(
                                        color = if (isActiveDrag) p.accentAmber else p.accentAmber.copy(alpha = 0.88f),
                                        start = Offset(mx, pinTop + pinHalf),
                                        end = Offset(mx, size.height),
                                        strokeWidth = if (isActiveDrag) 2.4.dp.toPx() else 1.6.dp.toPx()
                                    )
                                    val diamond = Path().apply {
                                        moveTo(mx, pinTop)
                                        lineTo(mx + pinHalf, pinTop + pinHalf)
                                        lineTo(mx, pinTop + pinHalf * 2f)
                                        lineTo(mx - pinHalf, pinTop + pinHalf)
                                        close()
                                    }
                                    drawPath(diamond, color = if (isActiveDrag) Color.White else p.accentAmber)
                                    if (isActiveDrag) {
                                        drawPath(
                                            diamond,
                                            color = p.accentAmber,
                                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.6.dp.toPx())
                                        )
                                    }
                                }
                            }
                        }

                        // 7. Playhead Line (Draw-phase read avoids 60Hz recomposition!)
                        val playX = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
                        drawLine(
                            color = p.playheadLine,
                            start = Offset(playX, 0f),
                            end = Offset(playX, size.height),
                            strokeWidth = 1.6.dp.toPx()
                        )
                    }
                }
            }
        }

        // Sleek Translucent Loading Pill while applying audio edits asynchronously off UI thread!
        androidx.compose.animation.AnimatedVisibility(
            visible = isApplyingAudio,
            enter = StudioMotion.scrimEnter(animSpeed),
            exit = StudioMotion.scrimExit(animSpeed),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
        ) {
            val pillShape = StudioRoundedShape(14.dp)
            Row(
                modifier = Modifier
                    .clip(pillShape)
                    .background(p.bgElevated.copy(alpha = 0.95f))
                    .glassBorder(pillShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    color = p.accentPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = s.applyingAudioChanges,
                    color = p.textPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        }
        }
    }
}

@Composable
private fun AudioClipInspectorSidebar(
    clip: MidiClipModel,
    bpm: Double,
    beatsPerBar: Double,
    accentColor: Color,
    isDetectingBpm: Boolean = false,
    formatDuration: (Double) -> String,
    onDetectBpm: () -> Unit = {},
    onDraftChange: (gain: Float, offsetSec: Double, lengthBeats: Double, flexBpm: Double, flexPitch: Float) -> Unit,
    onCommitDraft: () -> Unit,
    onCommitClip: (MidiClipModel) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.flexSyncTitle.any { it.code >= 0x4E00 }
    var showGainInput by remember { mutableStateOf(false) }
    var showFlexBpmInput by remember { mutableStateOf(false) }
    var showFlexPitchInput by remember { mutableStateOf(false) }

    val gainDb = (20.0 * log10(clip.clipGain.coerceAtLeast(0.01f).toDouble())).toFloat()
    val gainLabel = if (gainDb >= 0f) "+%.1fdB".format(gainDb) else "%.1fdB".format(gainDb)
    val maxOffsetSec = (clip.audioDurationSec - 0.25).coerceAtLeast(0.0).toFloat()
    val fullLengthBeats = (clip.audioDurationSec * bpm / 60.0).coerceAtLeast(1.0)

    Column(
        modifier = Modifier
            .width(224.dp)
            .fillMaxHeight()
            .background(p.bgPanel.copy(alpha = 0.92f))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Audio Clip Gain (-24 dB .. +12 dB) — unified with MIDI Clip Gain + flanking steppers
        val gainCardShape = StudioRoundedShape(12.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(gainCardShape)
                .background(p.bgCanvas.copy(alpha = 0.72f))
                .glassBorder(gainCardShape, strokeWidth = 0.5.dp)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioCompactSlider(
                icon = Icons.Default.VolumeUp,
                label = s.clipGainLabel,
                value = gainDb.coerceIn(-24f, 12f),
                valueRange = -24f..12f,
                step = 0.5f,
                valueText = gainLabel,
                accentColor = accentColor,
                defaultValue = 0f,
                onValueChange = { db ->
                    val lin = 10.0.pow(db.toDouble() / 20.0).toFloat().coerceIn(0.05f, 4.0f)
                    onDraftChange(lin, clip.audioOffsetSec, clip.lengthBeats, clip.flexOriginalBpm, clip.flexPitchSemitones)
                },
                onValueChangeFinished = onCommitDraft,
                onValueClick = { showGainInput = true },
                showSteppers = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(-6f to "-6dB", 0f to "0dB", 3f to "+3dB").forEach { (db, lbl) ->
                    val lin = 10.0.pow(db.toDouble() / 20.0).toFloat()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(StudioRoundedShape(7.dp))
                            .background(p.bgSurface)
                            .clickable { onCommitClip(clip.copy(clipGain = lin)) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(lbl, color = p.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 2. Start Offset & Trim Control — tactile Morandi steppable slider
        AudioInspectorCard(
            title = s.audioStartOffset
        ) {
            if (maxOffsetSec > 0.05f) {
                StudioCompactSlider(
                    icon = Icons.Default.Schedule,
                    label = s.audioStartOffset,
                    value = clip.audioOffsetSec.toFloat().coerceIn(0f, maxOffsetSec),
                    valueRange = 0f..maxOffsetSec,
                    step = 0.05f,
                    valueText = formatDuration(clip.audioOffsetSec),
                    accentColor = p.accentSecondary,
                    defaultValue = 0f,
                    onValueChange = { sec ->
                        val remainingBeats = ((clip.audioDurationSec - sec.toDouble()) * bpm / 60.0).coerceAtLeast(0.5)
                        onDraftChange(clip.clipGain, sec.toDouble(), clip.lengthBeats.coerceAtMost(remainingBeats), clip.flexOriginalBpm, clip.flexPitchSemitones)
                    },
                    onValueChangeFinished = onCommitDraft,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clip(StudioRoundedShape(8.dp))
                    .background(p.bgSurface)
                    .clickable {
                        onCommitClip(
                            clip.copy(
                                audioOffsetSec = 0.0,
                                lengthBeats = fullLengthBeats,
                                loopLengthBeats = fullLengthBeats
                            )
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(s.audioResetTrim, color = p.accentPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // 2a. Clip Fade In / Fade Out Controls (synced live with Arrangement clip fade handles!)
        run {
            val isZhFade = s.flexSyncTitle.any { it.code >= 0x4E00 }
            val maxFadeIn = (clip.lengthBeats - clip.fadeOutBeats).coerceAtLeast(0.25).toFloat()
            val maxFadeOut = (clip.lengthBeats - clip.fadeInBeats).coerceAtLeast(0.25).toFloat()
            AudioInspectorCard(
                title = if (isZhFade) "淡入 / 淡出" else "Fade In / Out",
                trailing = {
                    if (clip.fadeInBeats > 0.01 || clip.fadeOutBeats > 0.01) {
                        Text(
                            text = if (isZhFade) "清零" else "Reset",
                            color = p.accentAmber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(StudioRoundedShape(6.dp))
                                .clickable { onCommitClip(clip.copy(fadeInBeats = 0.0, fadeOutBeats = 0.0)) }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            ) {
                StudioCompactSlider(
                    icon = Icons.Default.Gradient,
                    label = if (isZhFade) "淡入" else "Fade In",
                    value = clip.fadeInBeats.toFloat().coerceIn(0f, maxFadeIn),
                    valueRange = 0f..maxFadeIn,
                    step = 0.25f,
                    valueText = "%.2fb".format(clip.fadeInBeats),
                    accentColor = p.accentAmber,
                    defaultValue = 0f,
                    onValueChange = { v ->
                        val fin = v.toDouble().coerceIn(0.0, (clip.lengthBeats - clip.fadeOutBeats).coerceAtLeast(0.0))
                        onCommitClip(clip.copy(fadeInBeats = fin))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                StudioCompactSlider(
                    icon = Icons.Default.Gradient,
                    label = if (isZhFade) "淡出" else "Fade Out",
                    value = clip.fadeOutBeats.toFloat().coerceIn(0f, maxFadeOut),
                    valueRange = 0f..maxFadeOut,
                    step = 0.25f,
                    valueText = "%.2fb".format(clip.fadeOutBeats),
                    accentColor = p.accentAmber,
                    defaultValue = 0f,
                    onValueChange = { v ->
                        val fout = v.toDouble().coerceIn(0.0, (clip.lengthBeats - clip.fadeInBeats).coerceAtLeast(0.0))
                        onCommitClip(clip.copy(fadeOutBeats = fout))
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2b. FlexSync Elastic Time-Stretch, BPM Sync & Pitch-Shift Card
        AudioInspectorCard(
            title = s.flexSyncTitle,
            trailing = {
                Box(
                    modifier = Modifier
                        .clip(StudioRoundedShape(7.dp))
                        .background(if (clip.flexEnabled) p.accentAmber else p.bgSurface)
                        .clickable {
                            val nextOn = !clip.flexEnabled
                            onCommitClip(
                                clip.copy(
                                    flexEnabled = nextOn,
                                    flexOriginalBpm = if (nextOn && clip.flexOriginalBpm <= 0.0) bpm else clip.flexOriginalBpm
                                )
                            )
                        }
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (clip.flexEnabled) "ON" else "OFF",
                        color = if (clip.flexEnabled) Color(0xFF101218) else p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        ) {
            if (clip.flexEnabled) {
                // FlexSync Algorithm Mode Selector (2x2 grid: Beat Slice / Tonal Smooth / Vocal Studio / Repitch)
                val modeRows = listOf(
                    listOf(FlexSyncMode.BEAT_SLICE, FlexSyncMode.TONAL_SMOOTH),
                    listOf(FlexSyncMode.VOCAL_STUDIO, FlexSyncMode.REPITCH)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    modeRows.forEach { rowModes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            rowModes.forEach { m ->
                                val sel = clip.flexMode == m
                                val modeLabel = s.flexModeName(m)
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(25.dp)
                                        .clip(StudioRoundedShape(7.dp))
                                        .background(if (sel) p.accentAmber.copy(alpha = 0.24f) else p.bgSurface)
                                        .clickable { onCommitClip(clip.copy(flexMode = m)) }
                                        .padding(horizontal = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = modeLabel,
                                        color = if (sel) p.accentAmber else p.textSecondary,
                                        fontSize = 9.sp,
                                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Original Clip BPM + Auto-Detect Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(6.dp))
                            .background(p.accentPrimary.copy(alpha = 0.18f))
                            .clickable(enabled = !isDetectingBpm) { onDetectBpm() }
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (isDetectingBpm) "..." else s.flexDetectBpm,
                            color = p.accentPrimary,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                val flexBpmText = if (abs(clip.flexOriginalBpm - clip.flexOriginalBpm.roundToInt()) < 0.05) {
                    "%.0f".format(clip.flexOriginalBpm)
                } else {
                    "%.1f".format(clip.flexOriginalBpm)
                }
                StudioCompactSlider(
                    icon = Icons.Default.Speed,
                    label = s.flexOriginalBpm,
                    value = clip.flexOriginalBpm.toFloat().coerceIn(40f, 240f),
                    valueRange = 40f..240f,
                    step = 1f,
                    valueText = flexBpmText,
                    accentColor = p.accentAmber,
                    defaultValue = bpm.toFloat().coerceIn(40f, 240f),
                    onValueChange = { v ->
                        val cleanBpm = ((v.toDouble() * 10.0).roundToInt() / 10.0).coerceIn(40.0, 240.0)
                        onDraftChange(clip.clipGain, clip.audioOffsetSec, clip.lengthBeats, cleanBpm, clip.flexPitchSemitones)
                    },
                    onValueChangeFinished = onCommitDraft,
                    onValueClick = { showFlexBpmInput = true },
                    showSteppers = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Independent Pitch Shift (-12 .. +12 st)
                val isPitchIntegral = abs(clip.flexPitchSemitones - clip.flexPitchSemitones.roundToInt()) < 0.05f
                val stText = if (isPitchIntegral) {
                    if (clip.flexPitchSemitones >= 0f) "+%.0fst".format(clip.flexPitchSemitones) else "%.0fst".format(clip.flexPitchSemitones)
                } else {
                    if (clip.flexPitchSemitones >= 0f) "+%.1fst".format(clip.flexPitchSemitones) else "%.1fst".format(clip.flexPitchSemitones)
                }
                StudioCompactSlider(
                    icon = Icons.Default.MusicNote,
                    label = s.flexPitchLabel,
                    value = clip.flexPitchSemitones.coerceIn(-12f, 12f),
                    valueRange = -12f..12f,
                    step = 1f,
                    valueText = stText,
                    accentColor = p.accentSecondary,
                    defaultValue = 0f,
                    onValueChange = { v ->
                        val cleanSt = ((v * 10f).roundToInt() / 10f).coerceIn(-12f, 12f)
                        onDraftChange(clip.clipGain, clip.audioOffsetSec, clip.lengthBeats, clip.flexOriginalBpm, cleanSt)
                    },
                    onValueChangeFinished = onCommitDraft,
                    onValueClick = { showFlexPitchInput = true },
                    showSteppers = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(-12f to "-12", 0f to "0", 12f to "+12").forEach { (st, lbl) ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(21.dp)
                                .clip(StudioRoundedShape(6.dp))
                                .background(p.bgSurface)
                                .clickable { onCommitClip(clip.copy(flexPitchSemitones = st)) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(lbl, color = p.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Anchor Pins Hint + Clear Button
                Text(
                    text = s.flexAddAnchorHint,
                    color = p.textMuted,
                    fontSize = 8.5.sp,
                    lineHeight = 11.sp
                )
                if (clip.flexMarkers.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .clip(StudioRoundedShape(7.dp))
                            .background(p.accentArm.copy(alpha = 0.16f))
                            .clickable { onCommitClip(clip.copy(flexMarkers = emptyList())) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${s.flexClearAnchors} (${clip.flexMarkers.size})",
                            color = p.accentArm,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 3. Playback State & File Metadata
        AudioInspectorCard(title = s.audioDuration, trailing = {
            Text(
                text = formatDuration(clip.audioDurationSec),
                color = p.textSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp
            )
        }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(26.dp)
                        .clip(StudioRoundedShape(8.dp))
                        .background(if (!clip.muted) p.accentPlay.copy(alpha = 0.18f) else p.accentAmber.copy(alpha = 0.20f))
                        .clickable { onCommitClip(clip.copy(muted = !clip.muted)) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (clip.muted) s.menuActivateClip else s.menuDeactivateClip,
                        color = if (clip.muted) p.accentAmber else p.accentPlay,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = "%.1f Bars · @%.0f BPM".format(clip.lengthBeats / beatsPerBar, bpm),
                color = p.textMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp
            )
        }
    }

    if (showGainInput) {
        NumericInputDialog(
            title = s.clipGainLabel,
            initialText = "%.1f".format(gainDb),
            unit = "dB (-24 .. +12)",
            onDismiss = { showGainInput = false },
            onConfirm = { v ->
                val clamped = v.toFloat().coerceIn(-24f, 12f)
                val lin = 10.0.pow(clamped.toDouble() / 20.0).toFloat()
                onCommitClip(clip.copy(clipGain = lin))
                showGainInput = false
            }
        )
    }

    if (showFlexBpmInput) {
        val bpmInit = if (abs(clip.flexOriginalBpm - clip.flexOriginalBpm.roundToInt()) < 0.05) {
            "%.0f".format(clip.flexOriginalBpm)
        } else {
            "%.1f".format(clip.flexOriginalBpm)
        }
        NumericInputDialog(
            title = s.flexOriginalBpm,
            initialText = bpmInit,
            unit = "BPM",
            onDismiss = { showFlexBpmInput = false },
            onConfirm = { v ->
                val clamped = v.coerceIn(40.0, 240.0)
                onCommitClip(clip.copy(flexOriginalBpm = clamped, flexEnabled = true))
                showFlexBpmInput = false
            }
        )
    }

    if (showFlexPitchInput) {
        val pitchInit = if (abs(clip.flexPitchSemitones - clip.flexPitchSemitones.roundToInt()) < 0.05f) {
            "%.0f".format(clip.flexPitchSemitones)
        } else {
            "%.1f".format(clip.flexPitchSemitones)
        }
        NumericInputDialog(
            title = s.flexPitchLabel,
            initialText = pitchInit,
            unit = "st",
            onDismiss = { showFlexPitchInput = false },
            onConfirm = { v ->
                val clamped = v.coerceIn(-12.0, 12.0).toFloat()
                onCommitClip(clip.copy(flexPitchSemitones = clamped, flexEnabled = true))
                showFlexPitchInput = false
            }
        )
    }
}

@Composable
private fun AudioInspectorCard(
    title: String,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgCanvas.copy(alpha = 0.72f))
            .glassBorder(shape, strokeWidth = 0.5.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            trailing()
        }
        content()
    }
}
