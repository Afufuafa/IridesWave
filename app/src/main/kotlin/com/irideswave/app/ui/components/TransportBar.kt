package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.engine.CountInSoundPlayer
import com.irideswave.model.CountInSoundType
import com.irideswave.model.ScaleType
import com.irideswave.model.TransportTelemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.floor

private val GLOBAL_NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

/**
 * ReveriePaint-inspired Floating Capsule Top Bar:
 *  - Left: Home · Resource Browser · Undo / Redo
 *  - Tempo/Meter Island: TAP button · BPM (tap to type / drag) · Time Signature (4/4) · Global Scale · Metronome
 *  - Center: RTZ · Play · Stop · REC · Overdub · Loop · Bar.Beat.16th + Real MM:SS.d
 *  - Right: MIDI Input Activity LED (flashes on MIDI input, zero extra text!) · Master Meter + Wide Master Fader
 *           · Bottom Dock · Piano · Info Bar Toggle · File/Export Popover · Settings
 */
@Composable
fun TransportBar(
    telemetry: TransportTelemetry = TransportTelemetry(),
    telemetryFlow: StateFlow<TransportTelemetry>? = null,
    timeSigNumerator: Int,
    timeSigDenominator: Int,
    globalScaleEnabled: Boolean,
    globalScaleRoot: Int,
    globalScaleType: ScaleType,
    globalScaleSnapEnabled: Boolean = false,
    onToggleGlobalScaleSnap: () -> Unit = {},
    isRecording: Boolean,
    countInRemaining: Int,
    countInBeats: Int,
    countInSoundType: CountInSoundType,
    recordOverdub: Boolean,
    masterVolume: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    showResourceBrowser: Boolean,
    showHistoryPopover: Boolean,
    showBottomDock: Boolean,
    showKeyboard: Boolean,
    showInfoBar: Boolean,
    showFilePopover: Boolean,
    aiCopilotEnabled: Boolean = true,
    showAiCopilot: Boolean = false,
    midiDeviceCount: Int,
    lastMidiActivityMs: Long,
    onNavigateHome: () -> Unit,
    onToggleResourceBrowser: () -> Unit,
    onToggleHistoryPopover: () -> Unit,
    onToggleFilePopover: () -> Unit,
    onToggleAiCopilot: () -> Unit = {},
    onToggleInfoBar: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onToggleRecord: () -> Unit,
    onToggleOverdub: () -> Unit,
    onReturnToZero: () -> Unit,
    onToggleLoop: () -> Unit,
    onToggleMetronome: () -> Unit,
    onCountInBeatsChange: (Int) -> Unit,
    onCountInSoundTypeChange: (CountInSoundType) -> Unit,
    onBpmDragStart: () -> Unit,
    onBpmChange: (Double) -> Unit,
    onGlobalTimeSigChange: (Int, Int) -> Unit,
    onGlobalScaleChange: (Boolean, Int, ScaleType) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onToggleBottomDock: () -> Unit,
    onToggleKeyboard: () -> Unit,
    onOpenSettings: () -> Unit,
    onInfoHint: (String) -> Unit,
    hasUnsavedChanges: Boolean = false,
    isSaving: Boolean = false,
    onSaveProject: () -> Unit = {},
    onAuditionScaleKeyDown: ((Int) -> Unit)? = null,
    onAuditionScaleKeyUp: ((Int) -> Unit)? = null
) {
    val liveTelemetry = if (telemetryFlow != null) telemetryFlow.collectAsState().value else telemetry
    val telemetry = liveTelemetry
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val currentBpm by rememberUpdatedState(telemetry.bpm)
    val currentBpmCb by rememberUpdatedState(onBpmChange)
    val bpmStartCb by rememberUpdatedState(onBpmDragStart)

    var isEditingBpm by remember { mutableStateOf(false) }
    var bpmEditCommitted by remember { mutableStateOf(false) }
    var bpmFieldValue by remember { mutableStateOf(TextFieldValue("")) }
    var showTimeSigPopover by remember { mutableStateOf(false) }
    var showGlobalScalePopover by remember { mutableStateOf(false) }
    var scaleMenuInsidePopoverOpen by remember { mutableStateOf(false) }

    LaunchedEffect(showGlobalScalePopover) {
        if (!showGlobalScalePopover) {
            scaleMenuInsidePopoverOpen = false
        }
    }

    fun commitBpmEdit() {
        if (!isEditingBpm || bpmEditCommitted) return
        bpmEditCommitted = true
        val parsed = bpmFieldValue.text.trim().replace(',', '.').toDoubleOrNull()
        if (parsed != null) {
            onBpmDragStart()
            onBpmChange(parsed.coerceIn(40.0, 240.0))
        }
        isEditingBpm = false
    }

    // Tap Tempo rolling buffer (resets after >2.2s pause)
    val tapTimestamps = remember { mutableStateListOf<Long>() }
    var tapFlash by remember { mutableStateOf(false) }
    LaunchedEffect(tapFlash) {
        if (tapFlash) {
            delay(130L)
            tapFlash = false
        }
    }

    fun handleTapTempo() {
        val now = System.currentTimeMillis()
        tapFlash = true
        if (tapTimestamps.isNotEmpty() && (now - tapTimestamps.last()) > 2200L) {
            tapTimestamps.clear()
        }
        tapTimestamps.add(now)
        if (tapTimestamps.size > 6) tapTimestamps.removeAt(0)
        if (tapTimestamps.size >= 2) {
            var sumMs = 0L
            for (i in 1 until tapTimestamps.size) {
                sumMs += (tapTimestamps[i] - tapTimestamps[i - 1])
            }
            val avgMs = sumMs.toDouble() / (tapTimestamps.size - 1)
            if (avgMs > 180.0) {
                val measured = (60_000.0 / avgMs).coerceIn(40.0, 240.0)
                val rounded = kotlin.math.round(measured * 2.0) / 2.0
                onBpmDragStart()
                onBpmChange(rounded)
                onInfoHint("${s.tapTempo}: %.1f BPM".format(rounded))
            }
        } else {
            onInfoHint("${s.tapTempo} · 连续点击测算速度")
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "recPulse")
    val recPulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "recAlpha"
    )

    var midiLedFlash by remember { mutableStateOf(false) }
    LaunchedEffect(lastMidiActivityMs) {
        if (lastMidiActivityMs > 0L) {
            midiLedFlash = true
            delay(160L)
            midiLedFlash = false
        }
    }

    val beatsPerBar = (timeSigNumerator.coerceIn(1, 16) * (4.0 / timeSigDenominator.coerceIn(1, 16))).coerceAtLeast(0.5)
    val computedBar = floor(telemetry.beatPosition / beatsPerBar).toInt() + 1
    val beatWithinBar = floor(telemetry.beatPosition % beatsPerBar).toInt() + 1

    var metroMenuOpen by remember { mutableStateOf(false) }

    val navIsland: @Composable () -> Unit = {
        StudioPillGroup {
            IconToolButton(onClick = { onInfoHint(s.backToHome); onNavigateHome() }) { _ ->
                Icon(Icons.Default.GridView, contentDescription = s.backToHome, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
            }
            IconToolButton(
                active = showResourceBrowser,
                activeColor = p.accentPrimary,
                onClick = { onInfoHint(s.resourceBrowser); onToggleResourceBrowser() }
            ) { fg ->
                Icon(Icons.Default.LibraryMusic, contentDescription = s.resourceBrowser, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(
                enabled = !isSaving,
                onClick = { onInfoHint(s.fileSave); onSaveProject() }
            ) { fg ->
                if (isSaving) {
                    CircularProgressIndicator(
                        color = p.accentPrimary,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Icon(
                        Icons.Default.Save,
                        contentDescription = s.fileSave,
                        tint = if (hasUnsavedChanges) p.accentPrimary else fg,
                        modifier = Modifier.size(16.dp)
                    )
                    if (hasUnsavedChanges) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(p.accentAmber)
                        )
                    }
                }
            }
            IconToolButton(
                active = showHistoryPopover,
                activeColor = p.accentSecondary,
                onClick = { onInfoHint(s.historyTitle); onToggleHistoryPopover() }
            ) { fg ->
                Icon(Icons.Default.History, contentDescription = s.historyTitle, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(enabled = canUndo, onClick = { onInfoHint(s.undo); onUndo() }) { fg ->
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = s.undo, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(enabled = canRedo, onClick = { onInfoHint(s.redo); onRedo() }) { fg ->
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = s.redo, tint = fg, modifier = Modifier.size(16.dp))
            }
        }
    }

    val tempoIsland: @Composable () -> Unit = {
        StudioPillGroup {
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .clip(StudioRoundedShape(13.dp))
                    .background(if (tapFlash) p.accentPrimary else p.bgSurface.copy(alpha = 0.85f))
                    .clickable { handleTapTempo() }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.tapTempo,
                    color = if (tapFlash) p.onAccent else p.accentPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .then(
                        if (!isEditingBpm) {
                            Modifier.pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { bpmStartCb() },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val delta = dragAmount.x * 0.22
                                        currentBpmCb((currentBpm + delta).coerceIn(40.0, 240.0))
                                    }
                                )
                            }
                        } else Modifier
                    )
                    .padding(horizontal = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "%.1f".format(telemetry.bpm),
                        color = if (isEditingBpm) Color.Transparent else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(StudioRoundedShape(6.dp))
                            .clickable(enabled = !isEditingBpm) {
                                onInfoHint("BPM")
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                val txt = "%.1f".format(telemetry.bpm)
                                bpmFieldValue = TextFieldValue(txt, TextRange(0, txt.length))
                                bpmEditCommitted = false
                                isEditingBpm = true
                            }
                            .wrapContentHeight(Alignment.CenterVertically)
                    )

                    if (isEditingBpm) {
                        Popup(
                            alignment = Alignment.TopStart,
                            offset = IntOffset(0, 0),
                            onDismissRequest = { commitBpmEdit() },
                            properties = PopupProperties(
                                focusable = true,
                                dismissOnClickOutside = true,
                                dismissOnBackPress = true
                            )
                        ) {
                            val focusRequester = remember { FocusRequester() }
                            LaunchedEffect(Unit) {
                                focusRequester.requestFocus()
                            }
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .height(24.dp)
                                    .clip(StudioRoundedShape(6.dp))
                                    .background(p.bgElevated)
                                    .background(p.accentPrimary.copy(alpha = 0.14f))
                                    .border(1.dp, p.accentPrimary, StudioRoundedShape(6.dp))
                                    .padding(horizontal = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                BasicTextField(
                                    value = bpmFieldValue,
                                    onValueChange = { next ->
                                        if (next.text.length <= 6) {
                                            bpmFieldValue = next
                                        }
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = p.textPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    ),
                                    cursorBrush = SolidColor(p.accentPrimary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = { commitBpmEdit() }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                )
                            }
                        }
                    }
                }
            }
            Box(modifier = Modifier.width(1.dp).height(14.dp).background(p.borderHairline))
            Box {
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(StudioRoundedShape(10.dp))
                        .background(if (showTimeSigPopover) p.accentPrimary.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable {
                            onInfoHint("${s.globalTimeSigTitle}: $timeSigNumerator/$timeSigDenominator")
                            val nextOpen = !showTimeSigPopover
                            showTimeSigPopover = nextOpen
                            if (nextOpen) {
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$timeSigNumerator/$timeSigDenominator",
                        color = if (showTimeSigPopover) p.accentPrimary else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StudioAnchoredPopover(
                    expanded = showTimeSigPopover,
                    onDismissRequest = { showTimeSigPopover = false },
                    width = 256.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = s.globalTimeSigTitle,
                                color = p.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$timeSigNumerator/$timeSigDenominator",
                                color = p.accentPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconToolButton(
                            width = 22.dp,
                            height = 22.dp,
                            onClick = { showTimeSigPopover = false }
                        ) { fg ->
                            Icon(
                                Icons.Default.Close,
                                contentDescription = s.close,
                                tint = fg,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }

                    // Quick common presets (apply immediately!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf(4 to 4, 3 to 4, 6 to 8, 5 to 4, 7 to 8).forEach { (n, d) ->
                            val sel = (timeSigNumerator == n && timeSigDenominator == d)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(StudioRoundedShape(9.dp))
                                    .background(if (sel) p.accentPrimary else p.bgSurface)
                                    .clickable { onGlobalTimeSigChange(n, d) }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$n/$d",
                                    color = if (sel) p.onAccent else p.textPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Numerator 1..16 (apply immediately!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isZh) "分子" else "Beats",
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IconToolButton(
                                width = 26.dp,
                                height = 26.dp,
                                onClick = {
                                    onGlobalTimeSigChange((timeSigNumerator - 1).coerceAtLeast(1), timeSigDenominator)
                                }
                            ) { fg ->
                                Icon(Icons.Default.Remove, null, tint = fg, modifier = Modifier.size(15.dp))
                            }
                            Text(
                                text = "$timeSigNumerator",
                                color = p.accentPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            IconToolButton(
                                width = 26.dp,
                                height = 26.dp,
                                onClick = {
                                    onGlobalTimeSigChange((timeSigNumerator + 1).coerceAtMost(16), timeSigDenominator)
                                }
                            ) { fg ->
                                Icon(Icons.Default.Add, null, tint = fg, modifier = Modifier.size(15.dp))
                            }
                        }
                    }

                    // Denominator 2 / 4 / 8 / 16 (apply immediately!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isZh) "分母" else "Unit",
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(2, 4, 8, 16).forEach { d ->
                                val sel = (timeSigDenominator == d)
                                Box(
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(8.dp))
                                        .background(if (sel) p.accentSecondary else p.bgSurface)
                                        .clickable { onGlobalTimeSigChange(timeSigNumerator, d) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "$d",
                                        color = if (sel) p.onAccent else p.textPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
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

    val scaleIsland: @Composable () -> Unit = {
        Box {
            StudioPillGroup {
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(StudioRoundedShape(14.dp))
                        .background(
                            when {
                                globalScaleEnabled -> p.accentSecondary.copy(alpha = 0.22f)
                                showGlobalScalePopover -> p.accentSecondary.copy(alpha = 0.12f)
                                else -> Color.Transparent
                            }
                        )
                        .clickable {
                            onInfoHint(s.globalScaleTitle)
                            val nextOpen = !showGlobalScalePopover
                            showGlobalScalePopover = nextOpen
                            if (nextOpen) {
                                showTimeSigPopover = false
                                metroMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = s.globalScaleTitle,
                            tint = if (globalScaleEnabled || showGlobalScalePopover) p.accentSecondary else p.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (globalScaleEnabled) "${GLOBAL_NOTE_NAMES[globalScaleRoot.coerceIn(0, 11)]} ${s.scaleTypeName(globalScaleType).take(3)}" else s.clipScaleLabel,
                            color = if (globalScaleEnabled || showGlobalScalePopover) p.accentSecondary else p.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (globalScaleEnabled) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }

            StudioAnchoredPopover(
                expanded = showGlobalScalePopover,
                onDismissRequest = {
                    if (!scaleMenuInsidePopoverOpen) {
                        showGlobalScalePopover = false
                    }
                },
                width = 308.dp,
                anchorYOffsetDp = 40.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (globalScaleEnabled) p.accentSecondary else p.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.globalScaleTitle,
                            color = p.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val snapVisualActive = globalScaleEnabled && globalScaleSnapEnabled
                        IconToolButton(
                            width = 22.dp,
                            height = 22.dp,
                            cornerRadius = 7.dp,
                            active = snapVisualActive,
                            activeColor = p.accentPlay,
                            activeContentColor = Color(0xFF101218),
                            onClick = {
                                if (!globalScaleEnabled && !globalScaleSnapEnabled) {
                                    onGlobalScaleChange(true, globalScaleRoot, globalScaleType)
                                }
                                onToggleGlobalScaleSnap()
                            }
                        ) { fg ->
                            Icon(
                                imageVector = Icons.Default.AutoFixHigh,
                                contentDescription = s.pianoScaleSnap,
                                tint = fg,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(StudioRoundedShape(8.dp))
                                .background(if (globalScaleEnabled) p.accentSecondary else p.bgSurface)
                                .clickable {
                                    onGlobalScaleChange(!globalScaleEnabled, globalScaleRoot, globalScaleType)
                                }
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (globalScaleEnabled) "ON" else "OFF",
                                color = if (globalScaleEnabled) p.onAccent else p.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        IconToolButton(
                            width = 22.dp,
                            height = 22.dp,
                            onClick = { showGlobalScalePopover = false }
                        ) { fg ->
                            Icon(
                                Icons.Default.Close,
                                contentDescription = s.close,
                                tint = fg,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                ScalePianoControl(
                    enabled = globalScaleEnabled,
                    root = globalScaleRoot,
                    scaleType = globalScaleType,
                    snapToScale = globalScaleSnapEnabled,
                    compact = false,
                    onSelectRoot = { r -> onGlobalScaleChange(true, r, globalScaleType) },
                    onSelectScaleType = { st -> onGlobalScaleChange(true, globalScaleRoot, st) },
                    onPlayKeyDown = onAuditionScaleKeyDown,
                    onPlayKeyUp = onAuditionScaleKeyUp,
                    modifier = Modifier.fillMaxWidth(),
                    onScaleMenuExpandedChange = { open -> scaleMenuInsidePopoverOpen = open }
                )
            }
        }
    }

    val metroIsland: @Composable () -> Unit = {
        Box {
            StudioPillGroup {
                val metroActive = telemetry.metronomeEnabled
                val metroFg = if (metroActive) p.onAccent else p.textSecondary
                Box(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(StudioRoundedShape(14.dp))
                        .background(if (metroActive) p.accentAmber else Color.Transparent)
                        .contextMenuPointer(
                            key = "metronome_btn",
                            onTap = {
                                onInfoHint("${s.metronome} · ${s.metronomeSettingsTitle}")
                                onToggleMetronome()
                            },
                            onContextMenu = {
                                onInfoHint(s.metronomeSettingsTitle)
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                isEditingBpm = false
                                metroMenuOpen = true
                            }
                        )
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Canvas(modifier = Modifier.size(14.dp)) {
                            drawCircle(color = metroFg, radius = 2.6.dp.toPx(), center = Offset(size.width * 0.28f, size.height * 0.5f))
                            drawCircle(color = metroFg.copy(alpha = 0.45f), radius = 2.6.dp.toPx(), center = Offset(size.width * 0.72f, size.height * 0.5f))
                        }
                        if (countInBeats > 0) {
                            Text(
                                text = "${countInBeats}B",
                                color = metroFg,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            StudioAnchoredPopover(
                expanded = metroMenuOpen,
                onDismissRequest = { metroMenuOpen = false },
                width = 268.dp,
                anchorYOffsetDp = 40.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(p.accentAmber)
                        )
                        Text(
                            text = s.metronomeSettingsTitle,
                            color = p.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconToolButton(
                        width = 22.dp,
                        height = 22.dp,
                        onClick = { metroMenuOpen = false }
                    ) { fg ->
                        Icon(
                            Icons.Default.Close,
                            contentDescription = s.close,
                            tint = fg,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(s.countInSoundLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CountInSoundType.entries.forEach { st ->
                            val sel = countInSoundType == st
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .clip(StudioRoundedShape(8.dp))
                                    .background(if (sel) p.accentAmber else p.bgSurface)
                                    .clickable {
                                        onCountInSoundTypeChange(st)
                                        CountInSoundPlayer.playBeatTone(st, true)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = s.countInSoundName(st),
                                    color = if (sel) p.onAccent else p.textSecondary,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(s.countInLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0, 1, 2, 4, 8).forEach { beats ->
                            val sel = countInBeats == beats
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .clip(StudioRoundedShape(8.dp))
                                    .background(if (sel) p.accentPrimary else p.bgSurface)
                                    .clickable { onCountInBeatsChange(beats) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (beats == 0) "OFF" else "$beats",
                                    color = if (sel) p.onAccent else p.textSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val transportIsland: @Composable () -> Unit = {
        StudioPillGroup {
            IconToolButton(onClick = { onInfoHint(s.returnToStart); onReturnToZero() }) { fg ->
                Icon(Icons.Default.SkipPrevious, contentDescription = s.returnToStart, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(active = telemetry.playing, activeColor = p.accentPlay, width = 32.dp, onClick = { onInfoHint(s.play); onPlay() }) { fg ->
                Icon(Icons.Default.PlayArrow, contentDescription = s.play, tint = fg, modifier = Modifier.size(18.dp))
            }
            IconToolButton(onClick = { onInfoHint(s.stop); onStop() }) { fg ->
                Icon(Icons.Default.Stop, contentDescription = s.stop, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(
                active = isRecording || countInRemaining > 0,
                activeColor = p.accentArm.copy(alpha = if (isRecording || countInRemaining > 0) recPulseAlpha else 1f),
                activeContentColor = Color.White,
                onClick = { onInfoHint(s.record); onToggleRecord() }
            ) { _ ->
                if (countInRemaining > 0) {
                    Text(
                        text = "$countInRemaining",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isRecording) Color.White else p.accentArm)
                    )
                }
            }
            IconToolButton(
                active = recordOverdub,
                activeColor = p.accentSecondary,
                onClick = { onInfoHint(s.recordOverdub); onToggleOverdub() }
            ) { fg ->
                Icon(Icons.Default.LibraryAdd, contentDescription = s.recordOverdub, tint = fg, modifier = Modifier.size(14.dp))
            }
            IconToolButton(active = telemetry.loopEnabled, activeColor = p.accentAmber, onClick = { onInfoHint(s.loop); onToggleLoop() }) { fg ->
                Icon(Icons.Default.Repeat, contentDescription = s.loop, tint = fg, modifier = Modifier.size(15.dp))
            }
            Box(modifier = Modifier.width(1.dp).height(14.dp).background(p.borderHairline))
            val sixteenth = ((telemetry.beatPhase * 4f).toInt() + 1).coerceIn(1, 4)
            val totalSeconds = (telemetry.beatPosition * 60.0 / telemetry.bpm.coerceAtLeast(1.0)).coerceAtLeast(0.0)
            val mins = (totalSeconds / 60.0).toInt()
            val secs = (totalSeconds % 60.0).toInt()
            val tenths = ((totalSeconds * 10.0).toInt()) % 10
            Row(
                modifier = Modifier.padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "%03d.%d.%d".format(computedBar, beatWithinBar, sixteenth),
                    color = if (isRecording) p.accentArm else p.accentPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(modifier = Modifier.width(1.dp).height(11.dp).background(p.borderHairline))
                Text(
                    text = "%02d:%02d.%d".format(mins, secs, tenths),
                    color = p.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }

    val masterIsland: @Composable () -> Unit = {
        StudioPillGroup {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .clickable { onInfoHint(s.midiSectionTitle); onOpenSettings() },
                contentAlignment = Alignment.Center
            ) {
                if (midiLedFlash) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(p.accentPlay.copy(alpha = 0.35f))
                    )
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                midiLedFlash -> p.accentPlay
                                midiDeviceCount > 0 -> p.accentPrimary.copy(alpha = 0.72f)
                                else -> p.textMuted.copy(alpha = 0.32f)
                            }
                        )
                )
            }
            SegmentedLedMeter(
                peakL = telemetry.masterPeakL,
                peakR = telemetry.masterPeakR,
                modifier = Modifier.padding(horizontal = 3.dp)
            )
            StudioLevelSlider(
                volume = masterVolume,
                accentColor = p.accentPrimary,
                dialogTitle = s.numericMasterTitle,
                onDragStart = { onInfoHint(s.numericMasterTitle) },
                onVolumeChange = onMasterVolumeChange,
                modifier = Modifier.width(108.dp).padding(end = 4.dp)
            )
        }
    }

    val workspaceIsland: @Composable () -> Unit = {
        StudioPillGroup {
            if (aiCopilotEnabled) {
                IconToolButton(
                    active = showAiCopilot,
                    activeColor = p.accentPrimary,
                    onClick = { onInfoHint(s.aiTitle); onToggleAiCopilot() }
                ) { fg ->
                    Icon(Icons.Default.AutoAwesome, contentDescription = s.aiTitle, tint = fg, modifier = Modifier.size(16.dp))
                }
            }
            IconToolButton(active = showBottomDock, activeColor = p.accentSecondary, onClick = { onInfoHint(s.toggleBottomDock); onToggleBottomDock() }) { fg ->
                Icon(Icons.Default.ViewAgenda, contentDescription = s.toggleBottomDock, tint = fg, modifier = Modifier.size(15.dp))
            }
            IconToolButton(active = showKeyboard, activeColor = p.accentPrimary, onClick = { onInfoHint(s.keyboard); onToggleKeyboard() }) { fg ->
                Icon(Icons.Default.Piano, contentDescription = s.keyboard, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(active = showInfoBar, activeColor = p.accentPrimary, onClick = { onToggleInfoBar() }) { fg ->
                Icon(Icons.Default.Info, contentDescription = s.toggleInfoBar, tint = fg, modifier = Modifier.size(15.dp))
            }
            IconToolButton(active = showFilePopover, activeColor = p.accentPrimary, onClick = { onInfoHint(s.exportTitle); onToggleFilePopover() }) { fg ->
                Icon(Icons.Default.IosShare, contentDescription = s.fileMenu, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(onClick = { onInfoHint(s.settings); onOpenSettings() }) { fg ->
                Icon(Icons.Default.Tune, contentDescription = s.settings, tint = fg, modifier = Modifier.size(16.dp))
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .background(p.bgDeepest)
    ) {
        when {
            maxWidth < 720.dp -> {
                // Phone Portrait Compact 2-Row Transport Bar (zero clipping, instant access!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        navIsland()
                        workspaceIsland()
                        tempoIsland()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        transportIsland()
                        scaleIsland()
                        metroIsland()
                        masterIsland()
                    }
                }
            }
            maxWidth < 1080.dp -> {
                // Phone Landscape / Compact Tablet: Horizontally Scrollable Single Row (zero squishing!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    navIsland()
                    tempoIsland()
                    scaleIsland()
                    metroIsland()
                    transportIsland()
                    masterIsland()
                    workspaceIsland()
                }
            }
            else -> {
                // Full Tablet / Desktop Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    navIsland()
                    tempoIsland()
                    scaleIsland()
                    metroIsland()
                    Spacer(Modifier.weight(1f))
                    transportIsland()
                    Spacer(Modifier.weight(1f))
                    masterIsland()
                    workspaceIsland()
                }
            }
        }
    }
}

/**
 * Top-anchored Morandi Liquid-Glass popover matching HistoryPopover & FileExportPopover,
 * driven by StudioMotion.topAnchoredPopoverEnter/Exit with MutableTransitionState so both
 * enter and exit animations complete cleanly before the Popup window detaches.
 */
@Composable
private fun StudioAnchoredPopover(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    width: Dp,
    anchorYOffsetDp: Dp = 34.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val density = LocalDensity.current
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded

    if (visibleState.currentState || visibleState.targetState) {
        val yOffsetPx = with(density) { anchorYOffsetDp.roundToPx() }
        val cardShape = StudioRoundedShape(18.dp)
        Popup(
            alignment = Alignment.TopStart,
            offset = IntOffset(0, yOffsetPx),
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)
        ) {
            AnimatedVisibility(
                visibleState = visibleState,
                enter = StudioMotion.topAnchoredPopoverEnter(animSpeed),
                exit = StudioMotion.topAnchoredPopoverExit(animSpeed)
            ) {
                Column(
                    modifier = Modifier
                        .padding(top = 4.dp, start = 2.dp, end = 12.dp, bottom = 14.dp)
                        .width(width)
                        .shadow(20.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(cardShape)
                        .background(p.bgElevated.copy(alpha = 0.97f))
                        .glassBorder(cardShape)
                        .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
            }
        }
    }
}
