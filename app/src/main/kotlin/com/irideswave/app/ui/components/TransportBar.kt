package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.ApplyNativeDialogWindowBlur
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.computeContrastingOnAccent
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.engine.CountInSoundPlayer
import com.irideswave.model.CountInSoundType
import com.irideswave.model.ScaleType
import com.irideswave.model.TransportTelemetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.floor

private val GLOBAL_NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

private val CompactTransportTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)

/**
 * ReveriePaint-inspired Floating Capsule Top Bar:
 *  - Left: Home · Resource Browser · auto-save status (while saving) · History · Undo / Redo
 *  - Tempo/Meter Island: TAP button · BPM (tap to type / drag) · Time Signature (4/4) · Global Scale
 *  - Metronome Island: twin-dot icon button (beat-synced brightness) opening one popover
 *    (click on/off · record-only · count-in)
 *  - Center: RTZ · Play · Stop · REC · Overdub · Loop · Bar.Beat.16th + Real MM:SS.d
 *  - Right: MIDI Input Activity LED (flashes on MIDI input, zero extra text!) · Master Meter + Wide Master Fader
 *           · Bottom Dock · Piano · Info Bar Toggle · File/Export Popover · Settings
 *
 * `compactTwoRow` switches the bar to two scrollable rows: a nav + aggregate "music control
 * centre" row (BPM / meter / scale / master level with live meter, all in a single popover) and
 * the regular play transport row. In that mode the play row does NOT show the standalone master
 * island, because master level is already part of the aggregate popover; every other layout
 * (compactTwoRow == false) keeps the dedicated master island exactly as before.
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
    // IDE-style dockable workspace: replaces the AI / bottom-dock toggles with a unified panels menu
    showAiToggle: Boolean = true,
    showBottomDockToggle: Boolean = true,
    showDockPanelsButton: Boolean = false,
    dockPanelsMenuExpanded: Boolean = false,
    onDockPanelsMenuExpandedChange: (Boolean) -> Unit = {},
    dockPanelsMenuContent: @Composable ColumnScope.() -> Unit = {},
    onAuditionScaleKeyDown: ((Int) -> Unit)? = null,
    onAuditionScaleKeyUp: ((Int) -> Unit)? = null,
    // Metronome "record only" mode (arms the metronome only while recording). Defaults keep
    // every existing call site compiling unchanged; the host screen may hoist these later.
    metronomeRecordOnly: Boolean = false,
    onToggleMetronomeRecordOnly: (Boolean) -> Unit = {},
    // Narrow-screen two-row layout: aggregate tempo/time-sig/scale/master into one popover
    // on the first row while the play transport keeps its own row below.
    compactTwoRow: Boolean = false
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
    // Compact two-row aggregate popover (time base + tempo + scale + master).
    var showTempoPopover by remember { mutableStateOf(false) }
    var moreToolsMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(showGlobalScalePopover) {
        if (!showGlobalScalePopover) {
            scaleMenuInsidePopoverOpen = false
        }
    }

    LaunchedEffect(showTempoPopover) {
        if (!showTempoPopover) {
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

    // ---------------------------------------------------------------------
    // Metronome / "record only" single source of truth (mutually consistent):
    //   * turning "record only" ON while the click is OFF also turns the click ON
    //   * turning the click OFF also turns "record only" OFF
    // The metronome icon no longer toggles the click directly, so these two helpers are
    // the only entry points that can ever produce an inconsistent (OFF + ONLY ON) state.
    // ---------------------------------------------------------------------
    fun applyMetronomeEnabled(enabled: Boolean) {
        if (enabled == telemetry.metronomeEnabled) return
        if (!enabled && metronomeRecordOnly) {
            onToggleMetronomeRecordOnly(false)
        }
        onToggleMetronome()
    }

    fun applyMetronomeRecordOnly(enabled: Boolean) {
        if (enabled == metronomeRecordOnly) return
        onToggleMetronomeRecordOnly(enabled)
        if (enabled && !telemetry.metronomeEnabled) {
            onToggleMetronome()
        }
    }

    // Safety net for the same invariant when the host turns the click OFF from elsewhere
    // (shortcut, project load, engine state): never leave the click OFF with ONLY armed.
    // Keyed on the metronome flag only, so arming ONLY (which also turns the click on) never
    // races with its own intermediate recomposition.
    LaunchedEffect(telemetry.metronomeEnabled) {
        if (!telemetry.metronomeEnabled && metronomeRecordOnly) {
            onToggleMetronomeRecordOnly(false)
        }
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

    val navIsland: @Composable (compact: Boolean) -> Unit = { compact ->
        StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
            IconToolButton(onClick = { onInfoHint(s.backToHome); onNavigateHome() }) { _ ->
                Icon(Icons.Default.GridView, contentDescription = s.backToHome, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
            }
            // Auto-save status capsule: informational only (never clickable). The manual Save
            // action no longer lives in the nav island; `onSaveProject` remains for other hosts.
            if (isSaving) {
                Row(
                    modifier = Modifier
                        .height(uiSpacing(28.dp))
                        .clip(StudioRoundedShape(14.dp))
                        .background(p.accentPrimary.copy(alpha = 0.10f))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CircularProgressIndicator(
                        color = p.accentPrimary,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isZh) "保存中…" else "Saving…",
                        color = p.textSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        style = CompactTransportTextStyle,
                        maxLines = 1
                    )
                }
            }
            IconToolButton(enabled = canUndo, onClick = { onInfoHint(s.undo); onUndo() }) { fg ->
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = s.undo, tint = fg, modifier = Modifier.size(16.dp))
            }
            IconToolButton(enabled = canRedo, onClick = { onInfoHint(s.redo); onRedo() }) { fg ->
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = s.redo, tint = fg, modifier = Modifier.size(16.dp))
            }
            if (!compact) {
                IconToolButton(
                    active = showResourceBrowser,
                    activeColor = p.accentPrimary,
                    onClick = { onInfoHint(s.resourceBrowser); onToggleResourceBrowser() }
                ) { fg ->
                    Icon(Icons.Default.LibraryMusic, contentDescription = s.resourceBrowser, tint = fg, modifier = Modifier.size(16.dp))
                }
                IconToolButton(
                    active = showHistoryPopover,
                    activeColor = p.accentSecondary,
                    onClick = { onInfoHint(s.historyTitle); onToggleHistoryPopover() }
                ) { fg ->
                    Icon(Icons.Default.History, contentDescription = s.historyTitle, tint = fg, modifier = Modifier.size(16.dp))
                }
            }
        }
    }

    val tempoIsland: @Composable () -> Unit = {
        StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
            Box(
                modifier = Modifier
                    .height(uiSpacing(26.dp))
                    .clip(StudioRoundedShape(13.dp))
                    .background(if (tapFlash) p.accentPrimary else p.bgSurface.copy(alpha = 0.85f))
                    .clickable { handleTapTempo() }
                    .padding(horizontal = 8.dp)
                    .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = s.tapTempo,
                    color = if (tapFlash) p.onAccent else p.accentPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = CompactTransportTextStyle,
                    maxLines = 1
                )
            }
            Row(
                modifier = Modifier
                    .height(uiSpacing(28.dp))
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
                        .height(uiSpacing(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "%.1f".format(telemetry.bpm),
                        color = if (isEditingBpm) Color.Transparent else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        style = CompactTransportTextStyle,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(StudioRoundedShape(6.dp))
                            .clickable(enabled = !isEditingBpm) {
                                onInfoHint("BPM")
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                moreToolsMenuOpen = false
                                val txt = "%.1f".format(telemetry.bpm)
                                bpmFieldValue = TextFieldValue(txt, TextRange(0, txt.length))
                                bpmEditCommitted = false
                                isEditingBpm = true
                            }
                            // Unbounded: the BPM text keeps its natural line height and is centred
                            // inside the (spacing-scaled) read-out box instead of being clamped by
                            // it, which is what made the digits look pushed towards one edge.
                            .wrapContentHeight(Alignment.CenterVertically, unbounded = true)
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
                            ScaledUiOverlay {
                                val focusRequester = remember { FocusRequester() }
                                val bpmInputShape = StudioRoundedShape(StudioTokens.RadiusSm)
                                LaunchedEffect(Unit) {
                                    focusRequester.requestFocus()
                                }
                                Box(
                                    modifier = Modifier
                                        .width(58.dp)
                                        .height(uiSpacing(24.dp))
                                        .clip(bpmInputShape)
                                        .background(p.bgElevated)
                                        .background(p.accentPrimary.copy(alpha = 0.14f))
                                        .border(StudioTokens.BorderFocus, p.accentPrimary, bpmInputShape)
                                        .padding(horizontal = 4.dp)
                                        .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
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
                                            textAlign = TextAlign.Center,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false)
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
            }
            Box(modifier = Modifier.width(1.dp).height(uiSpacing(14.dp)).background(p.borderHairline))
            Box {
                Box(
                    modifier = Modifier
                        .height(uiSpacing(26.dp))
                        .clip(StudioRoundedShape(10.dp))
                        .background(if (showTimeSigPopover) p.accentPrimary.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable {
                            onInfoHint("${s.globalTimeSigTitle}: $timeSigNumerator/$timeSigDenominator")
                            val nextOpen = !showTimeSigPopover
                            showTimeSigPopover = nextOpen
                            if (nextOpen) {
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                moreToolsMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 6.dp)
                        .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$timeSigNumerator/$timeSigDenominator",
                        color = if (showTimeSigPopover) p.accentPrimary else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = CompactTransportTextStyle,
                        maxLines = 1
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

                    // Shared time-signature controls (also reused by the compact aggregate popover).
                    TransportTimeSigControls(
                        timeSigNumerator = timeSigNumerator,
                        timeSigDenominator = timeSigDenominator,
                        isZh = isZh,
                        onGlobalTimeSigChange = onGlobalTimeSigChange
                    )
                }
            }
        }
    }

    val scaleIsland: @Composable () -> Unit = {
        Box {
            StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
                Box(
                    modifier = Modifier
                        .height(uiSpacing(28.dp))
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
                                moreToolsMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 9.dp)
                        .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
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
                            fontWeight = if (globalScaleEnabled) FontWeight.SemiBold else FontWeight.Medium,
                            style = CompactTransportTextStyle,
                            maxLines = 1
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
                            activeContentColor = computeContrastingOnAccent(p.accentPlay),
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
                                .padding(horizontal = 9.dp, vertical = uiSpacing(3.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (globalScaleEnabled) "ON" else "OFF",
                                color = if (globalScaleEnabled) p.onAccent else p.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                style = CompactTransportTextStyle,
                                maxLines = 1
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
            StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
                val metroActive = telemetry.metronomeEnabled
                // Beat-synced flash — deliberately NOT a free-running rememberInfiniteTransition:
                // the real transport position drives the brightness, one beat per cycle.
                //   phase 0.0 ⇒ beat start (brightest), phase → 1.0 ⇒ beat tail (darkest).
                // `beatsPerBar` is the same meter-aware value the bar/beat readout uses, so the
                // first beat of every bar (downbeat) gets an extra brightness kick.
                val rawPhase = (telemetry.beatPosition / 1.0) % 1.0
                val metroPhase = if (rawPhase < 0.0) rawPhase + 1.0 else rawPhase
                val metroDownbeat = (telemetry.beatPosition % beatsPerBar) < 1.0
                val metroDotAlpha = if (metroActive) {
                    (1f - metroPhase.toFloat() + if (metroDownbeat) 0.25f else 0f).coerceIn(0f, 1f)
                } else {
                    // Click OFF ⇒ two dots stay visible but static and dim (never flash).
                    0.35f
                }
                val metroTint = when {
                    metroActive -> p.onAccent
                    metroMenuOpen -> p.accentAmber
                    else -> p.textSecondary
                }
                Box(
                    modifier = Modifier
                        .height(uiSpacing(28.dp))
                        .clip(StudioRoundedShape(14.dp))
                        .background(
                            when {
                                metroActive -> p.accentAmber
                                metroMenuOpen -> p.accentAmber.copy(alpha = 0.16f)
                                else -> Color.Transparent
                            }
                        )
                        .clickable {
                            onInfoHint("${s.metronome} · ${s.metronomeSettingsTitle}")
                            val nextOpen = !metroMenuOpen
                            metroMenuOpen = nextOpen
                            if (nextOpen) {
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                showTempoPopover = false
                                moreToolsMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Old-style twin-dot metronome glyph, drawn with Canvas so both dots can pulse
                    // in sync with the real beat. The 17.dp footprint matches the previous icon slot.
                    Canvas(
                        modifier = Modifier
                            .size(17.dp)
                            .semantics { contentDescription = s.metronome }
                    ) {
                        val dotRadius = 1.75.dp.toPx() // ≈ 3.5 dp diameter
                        val dotGap = 3.dp.toPx()
                        val centerX = size.width / 2f
                        val centerY = size.height / 2f
                        val dotOffset = dotGap / 2f + dotRadius
                        val dotColor = metroTint.copy(alpha = metroDotAlpha)
                        drawCircle(
                            color = dotColor,
                            radius = dotRadius,
                            center = Offset(centerX - dotOffset, centerY)
                        )
                        drawCircle(
                            color = dotColor,
                            radius = dotRadius,
                            center = Offset(centerX + dotOffset, centerY)
                        )
                    }
                }
            }

            StudioAnchoredPopover(
                expanded = metroMenuOpen,
                onDismissRequest = { metroMenuOpen = false },
                width = 284.dp,
                anchorYOffsetDp = 34.dp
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

                // Metronome master switch (the only place the click can be disabled).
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
                            Icons.Default.Timer,
                            contentDescription = null,
                            tint = if (telemetry.metronomeEnabled) p.accentAmber else p.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.metronome,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(8.dp))
                            .background(if (telemetry.metronomeEnabled) p.accentAmber else p.bgSurface)
                            .clickable { applyMetronomeEnabled(!telemetry.metronomeEnabled) }
                            .padding(horizontal = 10.dp, vertical = uiSpacing(4.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (telemetry.metronomeEnabled) "ON" else "OFF",
                            color = if (telemetry.metronomeEnabled) p.onAccent else p.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Record-only arm: MIC + ONLY, highlighted with the record accent when armed.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isZh) "仅录制时开启" else "Record only",
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isZh) "节拍器仅在录制时发声" else "Click sounds only while recording",
                            color = p.textMuted,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(9.dp))
                            .background(if (metronomeRecordOnly) p.accentArm else p.bgSurface)
                            .clickable { applyMetronomeRecordOnly(!metronomeRecordOnly) }
                            .padding(horizontal = 8.dp, vertical = uiSpacing(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = null,
                                tint = if (metronomeRecordOnly) p.onAccent else p.textSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "ONLY",
                                color = if (metronomeRecordOnly) p.onAccent else p.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(5.dp))) {
                    Text(s.countInSoundLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CountInSoundType.entries.forEach { st ->
                            val sel = countInSoundType == st
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(uiSpacing(26.dp))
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
                Column(verticalArrangement = Arrangement.spacedBy(uiSpacing(5.dp))) {
                    Text(s.countInLabel, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0, 1, 2, 4, 8).forEach { beats ->
                            val sel = countInBeats == beats
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(uiSpacing(26.dp))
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
                                    fontWeight = FontWeight.Bold,
                                    style = CompactTransportTextStyle,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val transportIsland: @Composable () -> Unit = {
        StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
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
                activeContentColor = computeContrastingOnAccent(p.accentArm),
                onClick = { onInfoHint(s.record); onToggleRecord() }
            ) { _ ->
                if (countInRemaining > 0) {
                    Text(
                        text = "$countInRemaining",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        style = CompactTransportTextStyle,
                        maxLines = 1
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
            Box(modifier = Modifier.width(1.dp).height(uiSpacing(14.dp)).background(p.borderHairline))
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
                    fontWeight = FontWeight.SemiBold,
                    style = CompactTransportTextStyle,
                    maxLines = 1
                )
                Box(modifier = Modifier.width(1.dp).height(uiSpacing(11.dp)).background(p.borderHairline))
                Text(
                    text = "%02d:%02d.%d".format(mins, secs, tenths),
                    color = p.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    style = CompactTransportTextStyle,
                    maxLines = 1
                )
            }
        }
    }

    val masterIsland: @Composable () -> Unit = {
        StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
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

    val workspaceIsland: @Composable (compactOverflow: Boolean, includeNavSecondaryInOverflow: Boolean) -> Unit = { compactOverflow, includeNavSecondaryInOverflow ->
        StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
            if (showDockPanelsButton) {
                Box {
                    IconToolButton(
                        active = dockPanelsMenuExpanded,
                        activeColor = p.accentPrimary,
                        onClick = {
                            onInfoHint(s.dockWorkspacePanelsMenu)
                            val nextOpen = !dockPanelsMenuExpanded
                            onDockPanelsMenuExpandedChange(nextOpen)
                            // Mutual exclusion, identical to the meter / scale / metronome popovers:
                            // opening the workspace-panels popover closes every sibling overlay.
                            if (nextOpen) {
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                showTempoPopover = false
                                moreToolsMenuOpen = false
                                isEditingBpm = false
                                if (showFilePopover) onToggleFilePopover()
                                if (showHistoryPopover) onToggleHistoryPopover()
                            }
                        }
                    ) { fg ->
                        Icon(
                            Icons.Default.Dashboard,
                            contentDescription = s.dockWorkspacePanelsMenu,
                            tint = fg,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    // Same top-anchored popover shell as the time signature / scale / metronome /
                    // aggregate tempo islands, so all top-bar overlays share one frame + animation.
                    // The content slot is rendered inside a plain Column: no second card
                    // background / border / shadow is drawn here, the popover frame supplies it.
                    StudioAnchoredPopover(
                        expanded = dockPanelsMenuExpanded,
                        onDismissRequest = { onDockPanelsMenuExpandedChange(false) },
                        width = 248.dp,
                        anchorYOffsetDp = 40.dp
                    ) {
                        // `dockPanelsMenuContent` is a ColumnScope receiver lambda, so it must be
                        // emitted from inside a Column; that Column adds no card background,
                        // border or shadow, so the popover frame stays the only visible card.
                        Column {
                            dockPanelsMenuContent()
                        }
                    }
                }
            }
            if (!compactOverflow) {
                if (showAiToggle && aiCopilotEnabled) {
                    IconToolButton(
                        active = showAiCopilot,
                        activeColor = p.accentPrimary,
                        onClick = { onInfoHint(s.aiTitle); onToggleAiCopilot() }
                    ) { fg ->
                        Icon(Icons.Default.AutoAwesome, contentDescription = s.aiTitle, tint = fg, modifier = Modifier.size(16.dp))
                    }
                }
                if (showBottomDockToggle) {
                    IconToolButton(active = showBottomDock, activeColor = p.accentSecondary, onClick = { onInfoHint(s.toggleBottomDock); onToggleBottomDock() }) { fg ->
                        Icon(Icons.Default.ViewAgenda, contentDescription = s.toggleBottomDock, tint = fg, modifier = Modifier.size(15.dp))
                    }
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
            } else {
                val anySecondaryActive = (includeNavSecondaryInOverflow && (showResourceBrowser || showHistoryPopover)) ||
                    (showAiToggle && aiCopilotEnabled && showAiCopilot) ||
                    (showBottomDockToggle && showBottomDock) ||
                    showKeyboard || showInfoBar || showFilePopover
                Box {
                    IconToolButton(
                        active = moreToolsMenuOpen || anySecondaryActive,
                        activeColor = if (moreToolsMenuOpen) p.accentPrimary else p.accentPrimary.copy(alpha = 0.22f),
                        activeContentColor = if (moreToolsMenuOpen) p.onAccent else p.accentPrimary,
                        onClick = {
                            onInfoHint(s.toolbarMoreToolsMenu)
                            val nextOpen = !moreToolsMenuOpen
                            moreToolsMenuOpen = nextOpen
                            if (nextOpen) {
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                showTempoPopover = false
                                isEditingBpm = false
                                onDockPanelsMenuExpandedChange(false)
                            }
                        }
                    ) { fg ->
                        Icon(
                            Icons.Default.MoreHoriz,
                            contentDescription = s.toolbarMoreToolsMenu,
                            tint = fg,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    StudioDropdownMenu(
                        expanded = moreToolsMenuOpen,
                        onDismissRequest = { moreToolsMenuOpen = false }
                    ) {
                        if (includeNavSecondaryInOverflow) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.resourceBrowser,
                                        color = if (showResourceBrowser) p.accentPrimary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (showResourceBrowser) FontWeight.SemiBold else FontWeight.Medium,
                                        style = CompactTransportTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.LibraryMusic, null, tint = if (showResourceBrowser) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp))
                                },
                                trailingIcon = if (showResourceBrowser) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = { moreToolsMenuOpen = false; onInfoHint(s.resourceBrowser); onToggleResourceBrowser() }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.historyTitle,
                                        color = if (showHistoryPopover) p.accentSecondary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (showHistoryPopover) FontWeight.SemiBold else FontWeight.Medium,
                                        style = CompactTransportTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.History, null, tint = if (showHistoryPopover) p.accentSecondary else p.textSecondary, modifier = Modifier.size(16.dp))
                                },
                                trailingIcon = if (showHistoryPopover) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentSecondary, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = { moreToolsMenuOpen = false; onInfoHint(s.historyTitle); onToggleHistoryPopover() }
                            )
                            HorizontalDivider(color = p.borderHairline)
                        }
                        if (showAiToggle && aiCopilotEnabled) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.aiTitle,
                                        color = if (showAiCopilot) p.accentPrimary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (showAiCopilot) FontWeight.SemiBold else FontWeight.Medium,
                                        style = CompactTransportTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.AutoAwesome, null, tint = if (showAiCopilot) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp))
                                },
                                trailingIcon = if (showAiCopilot) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = { moreToolsMenuOpen = false; onInfoHint(s.aiTitle); onToggleAiCopilot() }
                            )
                        }
                        if (showBottomDockToggle) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.toggleBottomDock,
                                        color = if (showBottomDock) p.accentSecondary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (showBottomDock) FontWeight.SemiBold else FontWeight.Medium,
                                        style = CompactTransportTextStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.ViewAgenda, null, tint = if (showBottomDock) p.accentSecondary else p.textSecondary, modifier = Modifier.size(16.dp))
                                },
                                trailingIcon = if (showBottomDock) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentSecondary, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = { moreToolsMenuOpen = false; onInfoHint(s.toggleBottomDock); onToggleBottomDock() }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    s.keyboard,
                                    color = if (showKeyboard) p.accentPrimary else p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (showKeyboard) FontWeight.SemiBold else FontWeight.Medium,
                                    style = CompactTransportTextStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Piano, null, tint = if (showKeyboard) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = if (showKeyboard) {
                                { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = { moreToolsMenuOpen = false; onInfoHint(s.keyboard); onToggleKeyboard() }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    s.toggleInfoBar,
                                    color = if (showInfoBar) p.accentPrimary else p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (showInfoBar) FontWeight.SemiBold else FontWeight.Medium,
                                    style = CompactTransportTextStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Info, null, tint = if (showInfoBar) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = if (showInfoBar) {
                                { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = { moreToolsMenuOpen = false; onToggleInfoBar() }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    s.fileMenu,
                                    color = if (showFilePopover) p.accentPrimary else p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (showFilePopover) FontWeight.SemiBold else FontWeight.Medium,
                                    style = CompactTransportTextStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.IosShare, null, tint = if (showFilePopover) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp))
                            },
                            trailingIcon = if (showFilePopover) {
                                { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = { moreToolsMenuOpen = false; onInfoHint(s.exportTitle); onToggleFilePopover() }
                        )
                    }
                }
            }
            IconToolButton(onClick = { onInfoHint(s.settings); onOpenSettings() }) { fg ->
                Icon(Icons.Default.Tune, contentDescription = s.settings, tint = fg, modifier = Modifier.size(16.dp))
            }
        }
    }

    // Compact (narrow screen) aggregate island: a single music-note trigger that opens ONE
    // popover acting as the bar's music control centre — BPM, time signature, global scale and
    // master level (live stereo meter + fader) in that order. All sections reuse the very same
    // implementations the single-row islands use, so the aggregate can never drift from them.
    val tempoAggregateIsland: @Composable () -> Unit = {
        Box {
            StudioPillGroup(height = uiSpacing(StudioTokens.TopBarHeight)) {
                Box(
                    modifier = Modifier
                        .height(uiSpacing(28.dp))
                        .clip(StudioRoundedShape(14.dp))
                        .background(if (showTempoPopover) p.accentPrimary.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable {
                            onInfoHint(if (isZh) "主控栏" else "Master Bar")
                            val nextOpen = !showTempoPopover
                            showTempoPopover = nextOpen
                            if (nextOpen) {
                                showTimeSigPopover = false
                                showGlobalScalePopover = false
                                metroMenuOpen = false
                                moreToolsMenuOpen = false
                                isEditingBpm = false
                            }
                        }
                        .padding(horizontal = 8.dp)
                        .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                    contentAlignment = Alignment.Center
                ) {
                    // Exactly one plain music-note glyph: this island is the bar's master
                    // control entry (tempo · meter · key · master), not a BPM read-out, so it
                    // deliberately carries no BPM digits, no meter text and no badge icon.
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = if (isZh) "主控栏" else "Master Bar",
                        tint = if (showTempoPopover) p.accentPrimary else p.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            StudioAnchoredPopover(
                expanded = showTempoPopover,
                onDismissRequest = {
                    if (!scaleMenuInsidePopoverOpen) {
                        showTempoPopover = false
                    }
                },
                width = 320.dp,
                anchorYOffsetDp = 40.dp
            ) {
                // Header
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
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isZh) "主控栏" else "Master Bar",
                            color = p.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    IconToolButton(
                        width = 22.dp,
                        height = 22.dp,
                        onClick = { showTempoPopover = false }
                    ) { fg ->
                        Icon(
                            Icons.Default.Close,
                            contentDescription = s.close,
                            tint = fg,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                // BPM (drag the value, tap it for exact numeric entry). The TAP pad sits at the
                // far left of this row as its own sibling hit-target, so it shares the existing
                // tap-tempo logic (`handleTapTempo` / `tapFlash`) without ever competing with the
                // drag-or-type gestures owned by `TransportBpmControl` on the right.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .height(uiSpacing(26.dp))
                            .clip(StudioRoundedShape(13.dp))
                            .background(if (tapFlash) p.accentPrimary else p.bgSurface.copy(alpha = 0.85f))
                            .clickable { handleTapTempo() }
                            .padding(horizontal = 8.dp)
                            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s.tapTempo.ifBlank { "TAP" },
                            color = if (tapFlash) p.onAccent else p.accentPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = CompactTransportTextStyle,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "BPM",
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isZh) "拖动或点按输入" else "Drag or tap to type",
                            color = p.textMuted,
                            fontSize = 9.sp,
                            maxLines = 1
                        )
                    }
                    TransportBpmControl(
                        bpm = telemetry.bpm,
                        onBpmDragStart = onBpmDragStart,
                        onBpmChange = onBpmChange
                    )
                }

                // Time signature (shared controls)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = s.globalTimeSigTitle,
                        color = p.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "$timeSigNumerator/$timeSigDenominator",
                        color = p.accentPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                TransportTimeSigControls(
                    timeSigNumerator = timeSigNumerator,
                    timeSigDenominator = timeSigDenominator,
                    isZh = isZh,
                    onGlobalTimeSigChange = onGlobalTimeSigChange
                )

                // Global scale (header + shared scale piano)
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
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (globalScaleEnabled) p.accentSecondary else p.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.globalScaleTitle,
                            color = p.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconToolButton(
                            width = 22.dp,
                            height = 22.dp,
                            cornerRadius = 7.dp,
                            active = globalScaleEnabled && globalScaleSnapEnabled,
                            activeColor = p.accentPlay,
                            activeContentColor = computeContrastingOnAccent(p.accentPlay),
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
                                .padding(horizontal = 9.dp, vertical = uiSpacing(3.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (globalScaleEnabled) "ON" else "OFF",
                                color = if (globalScaleEnabled) p.onAccent else p.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                style = CompactTransportTextStyle,
                                maxLines = 1
                            )
                        }
                    }
                }
                ScalePianoControl(
                    enabled = globalScaleEnabled,
                    root = globalScaleRoot,
                    scaleType = globalScaleType,
                    snapToScale = globalScaleSnapEnabled,
                    compact = true,
                    onSelectRoot = { r -> onGlobalScaleChange(true, r, globalScaleType) },
                    onSelectScaleType = { st -> onGlobalScaleChange(true, globalScaleRoot, st) },
                    onPlayKeyDown = onAuditionScaleKeyDown,
                    onPlayKeyUp = onAuditionScaleKeyUp,
                    modifier = Modifier.fillMaxWidth(),
                    onScaleMenuExpandedChange = { open -> scaleMenuInsidePopoverOpen = open }
                )

                // Master: the popover's final block, and its "music control centre" section.
                // It reuses the exact live stereo meter `masterIsland` draws plus the master
                // fader, grouped as one unit, so the aggregate popover fully owns master level
                // and the play row no longer needs a second, duplicate master island.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(uiSpacing(6.dp))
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
                                imageVector = Icons.Default.Equalizer,
                                contentDescription = null,
                                tint = p.accentPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (isZh) "总电平" else "Master",
                                color = p.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            text = "%.0f%%".format(masterVolume * 100f),
                            color = p.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    // Same meter composable the dedicated `masterIsland` uses, stretched to the
                    // popover width, so both master views can never drift apart visually.
                    SegmentedLedMeter(
                        peakL = telemetry.masterPeakL,
                        peakR = telemetry.masterPeakR,
                        modifier = Modifier.fillMaxWidth()
                    )
                    StudioLevelSlider(
                        volume = masterVolume,
                        accentColor = p.accentPrimary,
                        dialogTitle = s.numericMasterTitle,
                        onDragStart = { onInfoHint(s.numericMasterTitle) },
                        onVolumeChange = onMasterVolumeChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
    ) {
        val barAvailWidth = maxWidth
        val barPadH = uiSpacing(StudioTokens.SpaceSm)
        val compactPadH = uiSpacing(StudioTokens.SpaceXs)
        val islandGap = uiSpacing(StudioTokens.SpaceXs)

        when {
            !compactTwoRow && barAvailWidth >= 1040.dp -> {
                // Wide Desktop / Large Tablet: symmetrical 3 islands — centered transport — 3 islands
                val wideScroll = rememberScrollState()
                val innerMinW = (barAvailWidth - barPadH * 2).coerceAtLeast(0.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(uiSpacing(40.dp))
                        .padding(horizontal = barPadH)
                        .horizontalEdgeFade(wideScroll)
                        .horizontalScroll(wideScroll),
                    contentAlignment = Alignment.CenterStart
                ) {
                    SymmetricalTransportBarRow(
                        minWidth = innerMinW,
                        spacing = islandGap,
                        left = {
                            navIsland(false)
                            tempoIsland()
                            scaleIsland()
                        },
                        center = {
                            transportIsland()
                        },
                        right = {
                            metroIsland()
                            masterIsland()
                            workspaceIsland(false, false)
                        }
                    )
                }
            }
            !compactTwoRow && barAvailWidth >= 720.dp -> {
                // Tablet Landscape / Split (720dp..1040dp): symmetrical 2 islands — centered transport — 2 islands
                val collapseSecondary = barAvailWidth < 860.dp
                val mediumScroll = rememberScrollState()
                val innerMinW = (barAvailWidth - barPadH * 2).coerceAtLeast(0.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(uiSpacing(40.dp))
                        .padding(horizontal = barPadH)
                        .horizontalEdgeFade(mediumScroll)
                        .horizontalScroll(mediumScroll),
                    contentAlignment = Alignment.CenterStart
                ) {
                    SymmetricalTransportBarRow(
                        minWidth = innerMinW,
                        spacing = islandGap,
                        left = {
                            navIsland(collapseSecondary)
                            tempoAggregateIsland()
                        },
                        center = {
                            transportIsland()
                        },
                        right = {
                            metroIsland()
                            workspaceIsland(collapseSecondary, collapseSecondary)
                        }
                    )
                }
            }
            else -> {
                // Compact Two-Row Mode / Phone Portrait:
                // Row 1: nav (left) — aggregate control center (centered) — workspace (right)
                // Row 2: transport + metronome centered horizontally
                val collapseCompact = if (compactTwoRow) barAvailWidth < 520.dp else true
                val rowInnerMinW = (barAvailWidth - compactPadH * 2).coerceAtLeast(0.dp)
                val compactRow1Scroll = rememberScrollState()
                val compactRow2Scroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = compactPadH, vertical = uiSpacing(StudioTokens.SpaceXxs)),
                    verticalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceXxs))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalEdgeFade(compactRow1Scroll)
                            .horizontalScroll(compactRow1Scroll),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        SymmetricalTransportBarRow(
                            minWidth = rowInnerMinW,
                            spacing = islandGap,
                            left = { navIsland(collapseCompact) },
                            center = { tempoAggregateIsland() },
                            right = { workspaceIsland(collapseCompact, collapseCompact) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalEdgeFade(compactRow2Scroll)
                            .horizontalScroll(compactRow2Scroll),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.widthIn(min = rowInnerMinW),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(islandGap, Alignment.CenterHorizontally)
                        ) {
                            transportIsland()
                            metroIsland()
                        }
                    }
                }
            }
        }
    }
}

/**
 * Three-slot layout that keeps the [center] slot geometrically centered across the bar whenever
 * the three groups fit within [minWidth], never overlapping [left] or [right], and expanding
 * naturally inside an outer horizontal scroll container when space is constrained.
 */
@Composable
private fun SymmetricalTransportBarRow(
    minWidth: Dp,
    spacing: Dp,
    modifier: Modifier = Modifier,
    left: @Composable () -> Unit,
    center: @Composable () -> Unit,
    right: @Composable () -> Unit
) {
    Layout(
        modifier = modifier,
        content = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) { left() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) { center() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) { right() }
        }
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0
        )
        val leftPlaceable = measurables[0].measure(childConstraints)
        val centerPlaceable = measurables[1].measure(childConstraints)
        val rightPlaceable = measurables[2].measure(childConstraints)

        val minW = minWidth.roundToPx().coerceAtLeast(0)
        val gap = spacing.roundToPx().coerceAtLeast(0)
        val naturalW = leftPlaceable.width + centerPlaceable.width + rightPlaceable.width + gap * 2
        val layoutW = maxOf(minW, naturalW)
        val rawH = maxOf(leftPlaceable.height, centerPlaceable.height, rightPlaceable.height)
        val layoutH = if (constraints.hasBoundedHeight) {
            rawH.coerceIn(constraints.minHeight, constraints.maxHeight)
        } else {
            maxOf(constraints.minHeight, rawH)
        }

        layout(layoutW, layoutH) {
            val leftX: Int
            val centerX: Int
            val rightX: Int
            if (naturalW <= layoutW) {
                leftX = 0
                rightX = layoutW - rightPlaceable.width
                val idealCenterX = (layoutW - centerPlaceable.width) / 2
                val minCenterX = leftPlaceable.width + gap
                val maxCenterX = (rightX - gap - centerPlaceable.width).coerceAtLeast(minCenterX)
                centerX = idealCenterX.coerceIn(minCenterX, maxCenterX)
            } else {
                leftX = 0
                centerX = leftPlaceable.width + gap
                rightX = centerX + centerPlaceable.width + gap
            }

            leftPlaceable.placeRelative(leftX, (layoutH - leftPlaceable.height) / 2)
            centerPlaceable.placeRelative(centerX, (layoutH - centerPlaceable.height) / 2)
            rightPlaceable.placeRelative(rightX, (layoutH - rightPlaceable.height) / 2)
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
    val outerView = LocalView.current
    val outerConfig = LocalConfiguration.current
    var anchorWindowBottomY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .size(0.dp)
            .onGloballyPositioned { coords ->
                anchorWindowBottomY = coords.positionInWindow().y
            }
    )

    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = expanded

    if (visibleState.currentState || visibleState.targetState) {
        // The anchor gap is vertical spacing, so it follows the same spacing scale as the bar:
        // the popover stays proportionally below the (vertically scaled) top bar.
        val scaledAnchorY = uiSpacing(anchorYOffsetDp)
        val yOffsetPx = with(density) { scaledAnchorY.roundToPx() }
        val visibleFrame = remember { android.graphics.Rect() }
        outerView.getWindowVisibleDisplayFrame(visibleFrame)
        val rootHeight = outerView.rootView?.height ?: 0
        val windowBottomPx = when {
            visibleFrame.height() > 0 && visibleFrame.top >= 0 && rootHeight > 0 ->
                minOf(visibleFrame.bottom, rootHeight)
            visibleFrame.height() > 0 -> visibleFrame.bottom
            rootHeight > 0 -> rootHeight
            else -> with(density) { outerConfig.screenHeightDp.dp.roundToPx() }
        }
        val fallbackTopPx = with(density) { 44.dp.toPx() }
        val effectiveAnchorY = if (anchorWindowBottomY > 1f) anchorWindowBottomY else fallbackTopPx
        val bottomSafePx = with(density) { 18.dp.toPx() }
        val availablePx = (windowBottomPx - effectiveAnchorY - yOffsetPx - bottomSafePx)
            .coerceAtLeast(with(density) { 120.dp.toPx() })
        val cardShape = StudioRoundedShape(18.dp)
        Popup(
            alignment = Alignment.TopStart,
            offset = IntOffset(0, yOffsetPx),
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true, clippingEnabled = true)
        ) {
            ApplyNativeDialogWindowBlur(blurRadiusDp = (22f * p.glassSheenStrength).dp)
            // Global UI-scale aware: popover content scales with the user's interface scale.
            ScaledUiOverlay {
                val scaledDensity = LocalDensity.current
                val maxCardHeightDp = with(scaledDensity) { availablePx.toDp() }.coerceAtLeast(108.dp)
                val popoverScroll = rememberScrollState()
                AnimatedVisibility(
                    visibleState = visibleState,
                    enter = StudioMotion.topAnchoredPopoverEnter(animSpeed),
                    exit = StudioMotion.topAnchoredPopoverExit(animSpeed)
                ) {
                    Box(
                        modifier = Modifier
                            .padding(
                                top = uiSpacing(4.dp),
                                start = 2.dp,
                                end = 12.dp,
                                bottom = uiSpacing(8.dp)
                            )
                            .width(width)
                            .heightIn(max = maxCardHeightDp)
                            .shadow(20.dp, cardShape, ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(cardShape)
                            .background(p.bgElevated.copy(alpha = 0.97f))
                            .glassBorder(cardShape)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(popoverScroll)
                                .padding(horizontal = 13.dp, vertical = uiSpacing(13.dp)),
                            verticalArrangement = Arrangement.spacedBy(uiSpacing(10.dp)),
                            content = content
                        )
                        if (popoverScroll.canScrollBackward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .height(14.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                p.bgElevated.copy(alpha = 0.96f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }
                        if (popoverScroll.canScrollForward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(18.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                p.bgElevated.copy(alpha = 0.96f)
                                            )
                                        )
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 4.dp)
                                        .width(28.dp)
                                        .height(2.5.dp)
                                        .clip(CircleShape)
                                        .background(p.textMuted.copy(alpha = 0.42f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared time-signature editor body (quick presets + numerator + denominator) reused by the
 * dedicated meter popover and by the compact aggregate "Master Bar" popover.
 * Must be called from a ColumnScope so the emitted rows inherit the popover spacing.
 */
@Composable
private fun TransportTimeSigControls(
    timeSigNumerator: Int,
    timeSigDenominator: Int,
    isZh: Boolean,
    onGlobalTimeSigChange: (Int, Int) -> Unit
) {
    val p = LocalStudioPalette.current

    // Quick common presets (apply immediately!)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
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
                    // Content-driven height (no fixed height): the vertical padding scales but the
                    // label stays centred, because the box height follows the text + padding.
                    .padding(vertical = uiSpacing(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$n/$d",
                    color = if (sel) p.onAccent else p.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = CompactTransportTextStyle,
                    maxLines = 1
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            listOf(2, 4, 8, 16).forEach { d ->
                val sel = (timeSigDenominator == d)
                Box(
                    modifier = Modifier
                        .clip(StudioRoundedShape(8.dp))
                        .background(if (sel) p.accentSecondary else p.bgSurface)
                        .clickable { onGlobalTimeSigChange(timeSigNumerator, d) }
                        .padding(horizontal = 10.dp, vertical = uiSpacing(5.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "$d",
                        color = if (sel) p.onAccent else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = CompactTransportTextStyle,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Reusable BPM value control used by the compact aggregate popover:
 * drag horizontally to nudge the tempo, tap to type an exact value.
 */
@Composable
private fun TransportBpmControl(
    bpm: Double,
    onBpmDragStart: () -> Unit,
    onBpmChange: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    var editing by remember { mutableStateOf(false) }
    var committed by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    val latestBpm by rememberUpdatedState(bpm)
    val startCb by rememberUpdatedState(onBpmDragStart)
    val changeCb by rememberUpdatedState(onBpmChange)

    fun commitInlineEdit() {
        if (!editing || committed) return
        committed = true
        val parsed = draft.text.trim().replace(',', '.').toDoubleOrNull()
        if (parsed != null) {
            startCb()
            changeCb(parsed.coerceIn(40.0, 240.0))
        }
        editing = false
    }

    Box(
        modifier = modifier
            .width(82.dp)
            .height(uiSpacing(28.dp))
            .clip(StudioRoundedShape(8.dp))
            .background(p.bgSurface)
            .then(
                if (!editing) {
                    Modifier.pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { startCb() },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                changeCb((latestBpm + dragAmount * 0.22).coerceIn(40.0, 240.0))
                            }
                        )
                    }
                } else Modifier
            )
            .clickable(enabled = !editing) {
                val txt = "%.1f".format(latestBpm)
                draft = TextFieldValue(txt, TextRange(0, txt.length))
                committed = false
                editing = true
            }
            // Centre the BPM value/editor at its natural height inside the spacing-scaled box.
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        contentAlignment = Alignment.Center
    ) {
        if (editing) {
            val focusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { focusRequester.requestFocus() }
            BasicTextField(
                value = draft,
                onValueChange = { next ->
                    if (next.text.length <= 6) {
                        draft = next
                    }
                },
                singleLine = true,
                textStyle = TextStyle(
                    color = p.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                cursorBrush = SolidColor(p.accentPrimary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { commitInlineEdit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .focusRequester(focusRequester)
            )
        } else {
            Text(
                text = "%.1f".format(bpm),
                color = p.textPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = CompactTransportTextStyle,
                maxLines = 1
            )
        }
    }
}
