package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.model.AppLanguage
import com.irideswave.model.ChordHarmonyEngine
import com.irideswave.model.DemoProjectFactory
import com.irideswave.model.DetectedChord
import com.irideswave.model.DeviceBackend
import com.irideswave.model.DeviceModel
import com.irideswave.model.PianoSustainMode
import com.irideswave.model.ScaleType
import com.irideswave.model.SoundFontCatalog
import com.irideswave.model.SoundFontPresetSpec
import com.irideswave.model.SynthPresetCatalog
import com.irideswave.model.SynthPresetSpec
import kotlin.math.roundToInt

private data class PianoKeyGeom(
    val pitch: Int,
    val isBlack: Boolean,
    val rect: Rect,
    val hitRect: Rect = rect
)

private fun hitTestPianoKey(
    pos: Offset,
    whiteKeys: List<PianoKeyGeom>,
    blackKeys: List<PianoKeyGeom>,
    widthPx: Float,
    heightPx: Float,
    edgeSlopPx: Float
): Int? {
    if (widthPx <= 1f || heightPx <= 1f) return null
    if (pos.x < -edgeSlopPx || pos.x > widthPx + edgeSlopPx || pos.y < -edgeSlopPx || pos.y > heightPx + edgeSlopPx) {
        return null
    }
    val cx = pos.x.coerceIn(0f, (widthPx - 0.01f).coerceAtLeast(0f))
    val cy = pos.y.coerceIn(0f, (heightPx - 0.01f).coerceAtLeast(0f))
    val clamped = Offset(cx, cy)
    for (i in blackKeys.indices) {
        val b = blackKeys[i]
        if (b.hitRect.contains(clamped)) return b.pitch
    }
    for (i in whiteKeys.indices) {
        val w = whiteKeys[i]
        if (w.hitRect.contains(clamped)) return w.pitch
    }
    return whiteKeys.lastOrNull()?.pitch
}

private val NOTE_NAMES_SHORT = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private val WHITE_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private val BLACK_AFTER_WHITE = intArrayOf(1, 3, -1, 6, 8, 10, -1)

/**
 * Fixed Bottom-Anchored Slide-Up / Slide-Down Piano Sheet (ReveriePaint Glass Style):
 *  - Instrument & tint always follow the currently selected Clip / MIDI Track!
 *  - Responds to the selected clip's Scale with an independent Scale toggle + smooth animated Auto-Snap toggle!
 *  - Dual-Row Mode smoothly animates both the Upper Octave selector pill and the Upper Keybed row!
 *  - Draggable top handle resizes piano height from 120dp all the way up to 760dp!
 *  - Sustain Pedal supports Momentary Hold (default) or Toggle mode (configurable in Settings).
 */
@Composable
fun BottomPianoSheet(
    activeTrackName: String,
    activeTrackColor: Long,
    activeInstrumentDevice: DeviceModel? = null,
    language: AppLanguage = AppLanguage.ZH_CN,
    previewPlayingPresetKey: String? = null,
    previewLoadingPresetKey: String? = null,
    onSelectSynthPreset: (SynthPresetSpec) -> Unit = {},
    onSelectSoundFontPreset: (SoundFontPresetSpec) -> Unit = {},
    onPreviewSynthPreset: (SynthPresetSpec) -> Unit = {},
    onPreviewSoundFontPreset: (SoundFontPresetSpec) -> Unit = {},
    isRecording: Boolean,
    showKeyLabels: Boolean,
    sustainMode: PianoSustainMode,
    pianoHeightDp: Float,
    whiteKeyCount: Int,
    dualRow: Boolean,
    clipScaleEnabled: Boolean = false,
    clipScaleRoot: Int = 0,
    clipScaleType: ScaleType = ScaleType.MAJOR,
    externalPressedNotes: Set<Int>,
    activeSongPitches: Set<Int> = emptySet(),
    maxSheetHeightDp: Float = 760f,
    onBoundsInRoot: (Rect) -> Unit = {},
    onResizeHeightDp: (Float) -> Unit,
    onChangeWhiteKeyCount: (Int) -> Unit,
    onToggleDualRow: () -> Unit,
    onNoteOn: (pitch: Int, velocity: Float) -> Unit,
    onNoteOff: (pitch: Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val density = LocalDensity.current

    var lowerOctave by remember { mutableIntStateOf(3) }
    var upperOctave by remember { mutableIntStateOf(4) }
    var sustainActive by remember { mutableStateOf(false) }
    var velocity by remember { mutableFloatStateOf(0.88f) }
    var showInstMenu by remember { mutableStateOf(false) }
    var showSynthBrowser by remember { mutableStateOf(false) }
    var showSoundFontBrowser by remember { mutableStateOf(false) }
    val isZh = language == AppLanguage.ZH_CN

    val isRealSoundFont = activeInstrumentDevice?.backend == DeviceBackend.BUILTIN_INSTRUMENT &&
        activeInstrumentDevice.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
    val currentSfSpec = remember(activeInstrumentDevice) {
        if (isRealSoundFont) {
            val b = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
            val pr = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
            SoundFontCatalog.findByBankProgram(b, pr)
        } else null
    }
    val currentSynthSpec = remember(activeInstrumentDevice) {
        if (!isRealSoundFont && activeInstrumentDevice != null) {
            SynthPresetCatalog.findMatchingPreset(activeInstrumentDevice)
        } else null
    }
    val activePresetLabel = when {
        currentSfSpec != null -> currentSfSpec.displayName(language)
        currentSynthSpec != null -> currentSynthSpec.displayName(language)
        else -> activeInstrumentDevice?.displayName ?: activeTrackName
    }
    val activePresetAccent = when {
        currentSfSpec != null -> Color(currentSfSpec.accentHex)
        currentSynthSpec != null -> Color(currentSynthSpec.accentHex)
        else -> Color(activeTrackColor)
    }

    fun formatOctaveSpan(startOctave: Int, whiteKeys: Int): String {
        val endIdx = (whiteKeys - 1).coerceAtLeast(0)
        val endOct = startOctave + (endIdx / 7)
        val endNote = NOTE_NAMES_SHORT[WHITE_SEMITONES[endIdx % 7]]
        return "C$startOctave–$endNote$endOct"
    }

    // Scale guide follows clip's scaleEnable state automatically while remaining user-toggleable on piano toolbar!
    var scaleGuideOn by remember { mutableStateOf(clipScaleEnabled) }
    LaunchedEffect(clipScaleEnabled) {
        scaleGuideOn = clipScaleEnabled
    }
    var scaleAutoSnap by remember { mutableStateOf(false) }
    var harmonyHintsOn by remember { mutableStateOf(true) }

    val effectiveMaxH = maxSheetHeightDp.coerceIn(180f, 760f)
    val safeHeightDp = pianoHeightDp.coerceIn(120f, effectiveMaxH)
    val safeWhiteKeys = whiteKeyCount.coerceIn(7, 28)
    val lowerBaseMidi = (lowerOctave + 1) * 12
    val upperBaseMidi = (upperOctave + 1) * 12

    val touchPressedNotes = remember { mutableStateMapOf<Int, Int>() }
    val sustainedNotes = remember { mutableStateListOf<Int>() }

    val currentSustain by rememberUpdatedState(sustainActive)
    val currentSustainMode by rememberUpdatedState(sustainMode)
    val currentVelocity by rememberUpdatedState(velocity)
    val currentHeightDp by rememberUpdatedState(safeHeightDp)
    val currentScaleGuideOn by rememberUpdatedState(scaleGuideOn)
    val currentScaleAutoSnap by rememberUpdatedState(scaleAutoSnap)
    val currentScaleRoot by rememberUpdatedState(clipScaleRoot)
    val currentScaleType by rememberUpdatedState(clipScaleType)
    val resizeCb by rememberUpdatedState(onResizeHeightDp)
    val noteOnCb by rememberUpdatedState(onNoteOn)
    val noteOffCb by rememberUpdatedState(onNoteOff)

    fun resolvePlayablePitch(rawPitch: Int): Int {
        return if (currentScaleGuideOn && currentScaleAutoSnap) {
            currentScaleType.snapToNearestInScale(rawPitch, currentScaleRoot)
        } else {
            rawPitch
        }
    }

    fun releaseAllSustained() {
        sustainedNotes.toList().forEach { pitch ->
            if (!touchPressedNotes.containsKey(pitch)) {
                noteOffCb(pitch)
            }
        }
        sustainedNotes.clear()
    }

    LaunchedEffect(sustainMode) {
        if (sustainActive) {
            sustainActive = false
            releaseAllSustained()
        }
    }

    DisposableEffect(lowerBaseMidi, upperBaseMidi, dualRow, activeTrackName) {
        onDispose {
            touchPressedNotes.keys.toList().forEach { pitch -> noteOffCb(pitch) }
            touchPressedNotes.clear()
            releaseAllSustained()
        }
    }

    fun pressPitch(pitch: Int) {
        val prev = touchPressedNotes[pitch] ?: 0
        touchPressedNotes[pitch] = prev + 1
        if (prev == 0) {
            sustainedNotes.remove(pitch)
            noteOnCb(pitch, currentVelocity)
        }
    }

    fun releasePitch(pitch: Int) {
        val prev = touchPressedNotes[pitch] ?: return
        if (prev <= 1) {
            touchPressedNotes.remove(pitch)
            if (currentSustain) {
                if (!sustainedNotes.contains(pitch)) sustainedNotes.add(pitch)
            } else {
                noteOffCb(pitch)
            }
        } else {
            touchPressedNotes[pitch] = prev - 1
        }
    }

    val allActiveNotes = remember(
        touchPressedNotes.keys.toSet(),
        sustainedNotes.toSet(),
        externalPressedNotes
    ) {
        touchPressedNotes.keys + sustainedNotes.toSet() + externalPressedNotes
    }

    // Live Chord Recognition + Functional Harmony Prediction for Piano Toolbar & Subtle Key Hints!
    val chordInputPitches = remember(allActiveNotes, activeSongPitches) {
        if (allActiveNotes.isNotEmpty()) allActiveNotes else activeSongPitches
    }
    val liveDetectedChord = remember(chordInputPitches) {
        ChordHarmonyEngine.detectChord(chordInputPitches)
    }
    var lastDetectedChord by remember(activeTrackName) { mutableStateOf<DetectedChord?>(null) }
    LaunchedEffect(liveDetectedChord) {
        if (liveDetectedChord != null) lastDetectedChord = liveDetectedChord
    }
    val nextHarmonies = remember(liveDetectedChord, lastDetectedChord, scaleGuideOn, clipScaleRoot, clipScaleType) {
        ChordHarmonyEngine.predictNextChords(
            currentChord = liveDetectedChord ?: lastDetectedChord,
            scaleEnabled = scaleGuideOn,
            scaleRoot = clipScaleRoot,
            scaleType = clipScaleType
        )
    }
    val primaryPredicted = nextHarmonies.firstOrNull()
    val predictedPitchClasses = remember(harmonyHintsOn, primaryPredicted) {
        if (harmonyHintsOn && primaryPredicted != null) primaryPredicted.pitchClasses else emptySet()
    }
    val predictedRootPc = if (harmonyHintsOn) primaryPredicted?.rootPc else null

    val motionDur = StudioMotion.durationMs(230, animSpeed)
    val pillEnter = remember(motionDur) {
        fadeIn(tween(motionDur)) + expandHorizontally(
            animationSpec = tween(motionDur, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Start
        )
    }
    val pillExit = remember(motionDur) {
        fadeOut(tween((motionDur * 0.75f).toInt().coerceAtLeast(1))) + shrinkHorizontally(
            animationSpec = tween(motionDur, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Start
        )
    }

    val dualRowFraction by animateFloatAsState(
        targetValue = if (dualRow) 1f else 0f,
        animationSpec = tween(durationMillis = StudioMotion.durationMs(250, animSpeed), easing = FastOutSlowInEasing),
        label = "pianoDualRowSplit"
    )

    val sheetShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    val clipAccent = Color(activeTrackColor)
    val scaleLabelShort = "${NOTE_NAMES_SHORT[clipScaleRoot.coerceIn(0, 11)]} ${s.scaleTypeName(clipScaleType)}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(safeHeightDp.dp)
            .onGloballyPositioned { coords -> onBoundsInRoot(coords.boundsInRoot()) }
            .shadow(26.dp, sheetShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(sheetShape)
            .background(p.bgElevated.copy(alpha = 0.98f))
            .glassBorder(sheetShape)
            // Absorb any unconsumed touch on sheet gaps/padding so multi-touch fingers never leak to Arrangement/PianoRoll behind!
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        for (i in event.changes.indices) {
                            val ch = event.changes[i]
                            if (!ch.isConsumed && (ch.pressed || ch.previousPressed)) {
                                ch.consume()
                            }
                        }
                    }
                }
            }
    ) {
        // 1. Top Drag-to-Resize Handle Bar (120dp .. effectiveMaxH!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .pointerInput(effectiveMaxH) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaDp = with(density) { dragAmount.toDp().value }
                        resizeCb((currentHeightDp - deltaDp).coerceIn(120f, effectiveMaxH))
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(p.textMuted.copy(alpha = 0.48f))
            )
        }

        // 2. Controls Bar (Smoothly animated Dual-Row Upper Octave + Scale & Auto-Snap Pills + Zoom + Sustain)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .animateContentSize(animationSpec = tween(motionDur, easing = FastOutSlowInEasing)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                // 1. Direct Instrument / Preset Picker Pill (with quick < / > stepping & menu to SF2 / Synth browser!)
                Box {
                    Row(
                        modifier = Modifier
                            .height(27.dp)
                            .clip(RoundedCornerShape(13.5.dp))
                            .background(activePresetAccent.copy(alpha = 0.16f))
                            .border(0.8.dp, activePresetAccent.copy(alpha = 0.50f), RoundedCornerShape(13.5.dp))
                            .padding(horizontal = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 10.dp, onClick = {
                            if (currentSfSpec != null) {
                                val all = SoundFontCatalog.allPresets
                                val idx = all.indexOfFirst { it.id == currentSfSpec.id }.coerceAtLeast(0)
                                onSelectSoundFontPreset(all[(idx - 1 + all.size) % all.size])
                            } else {
                                val all = SynthPresetCatalog.allPresets
                                val idx = all.indexOfFirst { it.id == currentSynthSpec?.id }.coerceAtLeast(0)
                                onSelectSynthPreset(all[(idx - 1 + all.size) % all.size])
                            }
                        }) { fg ->
                            Icon(Icons.Default.ChevronLeft, null, tint = fg, modifier = Modifier.size(13.dp))
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showInstMenu = true }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isRecording) p.accentArm else activePresetAccent)
                            )
                            Text(
                                text = if (isRealSoundFont) "SF2" else if (isZh) "合成" else "SYN",
                                color = activePresetAccent,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activePresetLabel,
                                color = p.textPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 112.dp)
                            )
                            Icon(Icons.Default.ArrowDropDown, null, tint = activePresetAccent, modifier = Modifier.size(14.dp))
                        }

                        IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 10.dp, onClick = {
                            if (currentSfSpec != null) {
                                val all = SoundFontCatalog.allPresets
                                val idx = all.indexOfFirst { it.id == currentSfSpec.id }.coerceAtLeast(0)
                                onSelectSoundFontPreset(all[(idx + 1) % all.size])
                            } else {
                                val all = SynthPresetCatalog.allPresets
                                val idx = all.indexOfFirst { it.id == currentSynthSpec?.id }.coerceAtLeast(0)
                                onSelectSynthPreset(all[(idx + 1) % all.size])
                            }
                        }) { fg ->
                            Icon(Icons.Default.ChevronRight, null, tint = fg, modifier = Modifier.size(13.dp))
                        }
                    }

                    StudioDropdownMenu(expanded = showInstMenu, onDismissRequest = { showInstMenu = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isZh) "真实采样音源库 (${SoundFontCatalog.allPresets.size} 款真实乐器)" else "Real Sampled Bank (${SoundFontCatalog.allPresets.size} SF2)",
                                    color = p.accentPlay,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.LibraryMusic, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                            onClick = { showInstMenu = false; showSoundFontBrowser = true }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isZh) "IridesWave 合成器预设 (${SynthPresetCatalog.allPresets.size} 款音色)" else "IridesWave Synth Presets (${SynthPresetCatalog.allPresets.size})",
                                    color = p.accentPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Waves, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = { showInstMenu = false; showSynthBrowser = true }
                        )
                    }
                }

                if (isRecording) {
                    Text(
                        text = s.recordingLiveTag,
                        color = p.accentArm,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // 2. Intuitive Dual-Row Toggle + Clear Range Presets right beside it!
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (dualRow) p.accentSecondary else p.bgSurface)
                        .clickable { onToggleDualRow() }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.ViewStream,
                        contentDescription = null,
                        tint = if (dualRow) p.onAccent else p.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = s.pianoDualRow,
                        color = if (dualRow) p.onAccent else p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                AnimatedVisibility(visible = dualRow, enter = pillEnter, exit = pillExit) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Quick Split Preset: Left Hand C2 + Right Hand C4
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (upperOctave == 4 && lowerOctave == 2) p.accentPrimary.copy(alpha = 0.24f) else p.bgSurface)
                                .clickable { upperOctave = 4; lowerOctave = 2 }
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isZh) "分奏 C4/C2" else "Split C4/C2",
                                color = if (upperOctave == 4 && lowerOctave == 2) p.accentPrimary else p.textSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        // Quick Continuous Preset: Upper continues seamlessly above Lower
                        val octSpan = (safeWhiteKeys / 7).coerceAtLeast(1)
                        val isCont = upperOctave == (lowerOctave + octSpan).coerceAtMost(6)
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCont) p.accentSecondary.copy(alpha = 0.24f) else p.bgSurface)
                                .clickable {
                                    lowerOctave = lowerOctave.coerceAtMost(6 - octSpan)
                                    upperOctave = (lowerOctave + octSpan).coerceAtMost(6)
                                }
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isZh) "连贯音域" else "Chain",
                                color = if (isCont) p.accentSecondary else p.textSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Scale Guide Toggle Pill (responds to active Clip's Scale!) + Smooth Auto-Snap Toggle!
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (scaleGuideOn) clipAccent else p.bgSurface)
                        .clickable { scaleGuideOn = !scaleGuideOn }
                        .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = if (scaleGuideOn) Color(0xFF101218) else p.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (scaleGuideOn) scaleLabelShort else s.pianoScaleToggle,
                        color = if (scaleGuideOn) Color(0xFF101218) else p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                AnimatedVisibility(
                    visible = scaleGuideOn,
                    enter = pillEnter,
                    exit = pillExit
                ) {
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (scaleAutoSnap) p.accentPlay else p.bgSurface)
                            .clickable { scaleAutoSnap = !scaleAutoSnap }
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = null,
                            tint = if (scaleAutoSnap) Color(0xFF101218) else p.textSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = s.pianoScaleSnap,
                            color = if (scaleAutoSnap) Color(0xFF101218) else p.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Compact Live Chord & Next Harmony Pill + Subtle Key Hint Toggle on Piano Toolbar!
                val shownPianoChord = liveDetectedChord ?: lastDetectedChord
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (harmonyHintsOn) p.accentSecondary.copy(alpha = 0.20f) else p.bgSurface)
                        .clickable { harmonyHintsOn = !harmonyHintsOn }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    liveDetectedChord != null -> p.accentPlay
                                    harmonyHintsOn -> p.accentSecondary
                                    else -> p.textMuted.copy(alpha = 0.4f)
                                }
                            )
                    )
                    Text(
                        text = shownPianoChord?.symbol ?: s.pianoHarmonyHintToggle,
                        color = if (shownPianoChord != null) p.textPrimary else if (harmonyHintsOn) p.accentSecondary else p.textMuted,
                        fontFamily = if (shownPianoChord != null) FontFamily.Monospace else FontFamily.Default,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    if (harmonyHintsOn && nextHarmonies.isNotEmpty()) {
                        Text(
                            text = "→ " + nextHarmonies.take(2).joinToString("·") { it.symbol },
                            color = p.accentSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Wide Key-Count Zoom Slider (108dp) WITH Clickable - / + Stepper Buttons on Both Ends!
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(p.bgSurface)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 11.dp, onClick = {
                        onChangeWhiteKeyCount((safeWhiteKeys - 1).coerceIn(7, 28))
                    }) { fg ->
                        Icon(Icons.Default.Remove, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                    }
                    StudioHorizontalSlider(
                        value = safeWhiteKeys.toFloat(),
                        valueRange = 7f..28f,
                        accentColor = p.accentPrimary,
                        onValueChange = { onChangeWhiteKeyCount(it.roundToInt().coerceIn(7, 28)) },
                        trackHeight = 5.dp,
                        modifier = Modifier.width(100.dp)
                    )
                    IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 11.dp, onClick = {
                        onChangeWhiteKeyCount((safeWhiteKeys + 1).coerceIn(7, 28))
                    }) { fg ->
                        Icon(Icons.Default.Add, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                    }
                    Text(
                        text = "${safeWhiteKeys}K",
                        color = p.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }

                // Sustain Pedal: Momentary HOLD (default) OR Toggle (configurable in Settings!)
                Box(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (sustainActive) p.accentAmber else p.bgSurface)
                        .pointerInput(sustainMode) {
                            if (currentSustainMode == PianoSustainMode.HOLD) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    sustainActive = true
                                    waitForUpOrCancellation()
                                    sustainActive = false
                                    releaseAllSustained()
                                }
                            } else {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    val up = waitForUpOrCancellation()
                                    if (up != null) {
                                        sustainActive = !sustainActive
                                        if (!sustainActive) releaseAllSustained()
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.sustain,
                        color = if (sustainActive) p.onAccent else p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Velocity Slider
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(s.velocityLane, color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 9.sp)
                    StudioHorizontalSlider(
                        value = velocity,
                        valueRange = 0.2f..1.0f,
                        accentColor = p.accentSecondary,
                        onValueChange = { velocity = it },
                        trackHeight = 4.dp,
                        modifier = Modifier.width(60.dp)
                    )
                    Text(
                        text = "${(velocity * 127).toInt()}",
                        color = p.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        modifier = Modifier.width(24.dp)
                    )
                }
            }

            // Close / Hide Keyboard Sheet Button (always pinned at right!)
            IconToolButton(width = 26.dp, height = 26.dp, onClick = onClose) { fg ->
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = s.close, tint = fg, modifier = Modifier.size(18.dp))
            }
        }

        // 2b. Intuitive Visual Octave Range Strip (shows exact C0–C7 span for Upper & Lower rows; tap to jump!)
        PianoVisualRangeBar(
            dualRow = dualRow,
            upperOctave = upperOctave,
            lowerOctave = lowerOctave,
            whiteKeyCount = safeWhiteKeys,
            upperSpanLabel = formatOctaveSpan(upperOctave, safeWhiteKeys),
            lowerSpanLabel = formatOctaveSpan(lowerOctave, safeWhiteKeys),
            isZh = isZh,
            onChangeUpperOctave = { upperOctave = it.coerceIn(0, 6) },
            onChangeLowerOctave = { lowerOctave = it.coerceIn(0, 6) }
        )

        // 3. Single or Dual Stacked Polyphonic Multi-Touch Piano Rows with Smooth Vertical Split Transition!
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)
        ) {
            val totalH = maxHeight
            val gapDp = 5.dp
            val upperH = ((totalH - gapDp).coerceAtLeast(0.dp) * 0.5f) * dualRowFraction
            val activeGap = gapDp * dualRowFraction
            val lowerH = (totalH - upperH - activeGap).coerceAtLeast(24.dp)

            val effectiveWhiteKeys = if (maxWidth < 460.dp) safeWhiteKeys.coerceAtMost(12) else safeWhiteKeys

            Column(modifier = Modifier.fillMaxSize()) {
                if (dualRowFraction > 0.01f) {
                    key("upper_keybed") {
                        PianoKeybedRow(
                            baseMidi = upperBaseMidi,
                            whiteKeyCount = effectiveWhiteKeys,
                            activeTrackColor = activeTrackColor,
                            showKeyLabels = showKeyLabels,
                            scaleHighlight = scaleGuideOn,
                            scaleAutoSnap = scaleAutoSnap,
                            scaleRoot = clipScaleRoot,
                            scaleType = clipScaleType,
                            predictedPitchClasses = predictedPitchClasses,
                            predictedRootPc = predictedRootPc,
                            allActiveNotes = allActiveNotes,
                            resolvePitch = ::resolvePlayablePitch,
                            onPressPitch = ::pressPitch,
                            onReleasePitch = ::releasePitch,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(upperH)
                                .graphicsLayer { alpha = dualRowFraction }
                        )
                    }
                    Spacer(modifier = Modifier.height(activeGap))
                }
                key("lower_keybed") {
                    PianoKeybedRow(
                        baseMidi = lowerBaseMidi,
                        whiteKeyCount = effectiveWhiteKeys,
                        activeTrackColor = activeTrackColor,
                        showKeyLabels = showKeyLabels,
                        scaleHighlight = scaleGuideOn,
                        scaleAutoSnap = scaleAutoSnap,
                        scaleRoot = clipScaleRoot,
                        scaleType = clipScaleType,
                        predictedPitchClasses = predictedPitchClasses,
                        predictedRootPc = predictedRootPc,
                        allActiveNotes = allActiveNotes,
                        resolvePitch = ::resolvePlayablePitch,
                        onPressPitch = ::pressPitch,
                        onReleasePitch = ::releasePitch,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(lowerH)
                    )
                }
            }
        }
    }

    if (showSynthBrowser) {
        SynthPresetBrowserDialog(
            language = language,
            activePresetId = currentSynthSpec?.id ?: "",
            previewPlayingPresetKey = previewPlayingPresetKey,
            previewLoadingPresetKey = previewLoadingPresetKey,
            onPreviewPreset = onPreviewSynthPreset,
            onSelectPreset = onSelectSynthPreset,
            onDismiss = { showSynthBrowser = false }
        )
    }

    if (showSoundFontBrowser) {
        SoundFontPresetBrowserDialog(
            language = language,
            activePresetId = currentSfSpec?.id ?: "",
            previewPlayingPresetKey = previewPlayingPresetKey,
            previewLoadingPresetKey = previewLoadingPresetKey,
            onPreviewPreset = onPreviewSoundFontPreset,
            onSelectPreset = onSelectSoundFontPreset,
            onDismiss = { showSoundFontBrowser = false }
        )
    }
}

/**
 * Spatial Visual 8-Octave Range Bar (C0..C7):
 *  - In Single-Row mode: displays 1 interactive octave track `[C3–E5]` with `-8va / +8va` & tap-to-jump.
 *  - In Dual-Row mode: displays 2 stacked intuitive tracks (`⬆ 上排` above `⬇ 下排`), matching the physical
 *    top/bottom keybeds directly below! Tap anywhere on either mini keyboard lane to jump its octave immediately.
 */
@Composable
private fun PianoVisualRangeBar(
    dualRow: Boolean,
    upperOctave: Int,
    lowerOctave: Int,
    whiteKeyCount: Int,
    upperSpanLabel: String,
    lowerSpanLabel: String,
    isZh: Boolean,
    onChangeUpperOctave: (Int) -> Unit,
    onChangeLowerOctave: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(p.bgPanel.copy(alpha = 0.85f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (dualRow) {
            VisualOctaveLaneRow(
                tag = if (isZh) "⬆ 上排" else "⬆ Top",
                spanLabel = upperSpanLabel,
                octave = upperOctave,
                whiteKeyCount = whiteKeyCount,
                accent = p.accentSecondary,
                onChangeOctave = onChangeUpperOctave
            )
        }
        VisualOctaveLaneRow(
            tag = if (dualRow) (if (isZh) "⬇ 下排" else "⬇ Low") else (if (isZh) "音域" else "Range"),
            spanLabel = lowerSpanLabel,
            octave = lowerOctave,
            whiteKeyCount = whiteKeyCount,
            accent = p.accentPrimary,
            onChangeOctave = onChangeLowerOctave
        )
    }
}

@Composable
private fun VisualOctaveLaneRow(
    tag: String,
    spanLabel: String,
    octave: Int,
    whiteKeyCount: Int,
    accent: Color,
    onChangeOctave: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    val totalOctaves = 8f // C0 .. C7
    val spanOctaves = (whiteKeyCount / 7f).coerceIn(1f, 4f)

    Row(
        modifier = Modifier.fillMaxWidth().height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = tag,
            color = accent,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(38.dp)
        )
        Box(
            modifier = Modifier
                .size(19.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(p.bgSurface)
                .clickable { onChangeOctave((octave - 1).coerceAtLeast(0)) },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ChevronLeft, null, tint = p.textSecondary, modifier = Modifier.size(13.dp))
        }

        // Interactive Mini 8-Octave Piano Map: tap anywhere to center/start the row at that octave!
        Box(
            modifier = Modifier
                .weight(1f)
                .height(16.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(p.bgDeepest)
                .pointerInput(octave, whiteKeyCount) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 0.999f)
                        val tappedOct = (frac * totalOctaves - spanOctaves * 0.35f).roundToInt().coerceIn(0, 6)
                        onChangeOctave(tappedOct)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val octW = size.width / totalOctaves
                // Subtle octave dividers (C0..C7)
                for (o in 1..7) {
                    val x = o * octW
                    drawLine(
                        color = p.borderHairline,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f
                    )
                }
                // Highlighted active playable window
                val winX = (octave * octW).coerceIn(0f, size.width - octW)
                val winW = (spanOctaves * octW).coerceAtMost(size.width - winX)
                drawRoundRect(
                    color = accent.copy(alpha = 0.34f),
                    topLeft = Offset(winX, 1.dp.toPx()),
                    size = Size(winW, size.height - 2.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(winX, 1.dp.toPx()),
                    size = Size(winW, size.height - 2.dp.toPx()),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }
            Row(modifier = Modifier.fillMaxSize()) {
                for (o in 0..7) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "C$o",
                            color = if (o == octave) p.textPrimary else p.textMuted.copy(alpha = 0.72f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 7.5.sp,
                            fontWeight = if (o == octave) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .size(19.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(p.bgSurface)
                .clickable { onChangeOctave((octave + 1).coerceAtMost(6)) },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ChevronRight, null, tint = p.textSecondary, modifier = Modifier.size(13.dp))
        }

        Text(
            text = spanLabel,
            color = p.textSecondary,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(48.dp)
        )
    }
}

@Composable
private fun OctaveStepperPill(
    prefix: String?,
    octave: Int,
    accent: Color,
    onDec: () -> Unit,
    onInc: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(p.bgSurface)
            .padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        if (prefix != null) {
            Text(
                text = prefix,
                color = p.textMuted,
                fontSize = 9.sp,
                modifier = Modifier.padding(start = 5.dp, end = 2.dp)
            )
        }
        IconToolButton(width = 21.dp, height = 21.dp, cornerRadius = 11.dp, onClick = onDec) { fg ->
            Icon(Icons.Default.ChevronLeft, null, tint = fg, modifier = Modifier.size(14.dp))
        }
        Text(
            text = "C$octave",
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 3.dp)
        )
        IconToolButton(width = 21.dp, height = 21.dp, cornerRadius = 11.dp, onClick = onInc) { fg ->
            Icon(Icons.Default.ChevronRight, null, tint = fg, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun PianoKeybedRow(
    baseMidi: Int,
    whiteKeyCount: Int,
    activeTrackColor: Long,
    showKeyLabels: Boolean,
    scaleHighlight: Boolean,
    scaleAutoSnap: Boolean,
    scaleRoot: Int,
    scaleType: ScaleType,
    predictedPitchClasses: Set<Int> = emptySet(),
    predictedRootPc: Int? = null,
    allActiveNotes: Set<Int>,
    resolvePitch: (Int) -> Int,
    onPressPitch: (Int) -> Unit,
    onReleasePitch: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val edgeSlopPx = with(density) { 8.dp.toPx() }
    val resolveCb by rememberUpdatedState(resolvePitch)
    val pressCb by rememberUpdatedState(onPressPitch)
    val releaseCb by rememberUpdatedState(onReleasePitch)

    var rowSizePx by remember { mutableStateOf(IntSize.Zero) }
    val widthPx = rowSizePx.width.toFloat().coerceAtLeast(1f)
    val heightPx = rowSizePx.height.toFloat().coerceAtLeast(1f)

    val (whiteKeys, blackKeys) = remember(baseMidi, whiteKeyCount, widthPx, heightPx) {
        val whiteW = widthPx / whiteKeyCount.toFloat()
        val blackW = whiteW * 0.62f
        val blackH = heightPx * 0.60f
        val blackHitW = whiteW * 0.66f
        val blackHitH = heightPx * 0.62f
        val whites = ArrayList<PianoKeyGeom>(whiteKeyCount)
        val blacks = ArrayList<PianoKeyGeom>(whiteKeyCount)
        for (i in 0 until whiteKeyCount) {
            val octOffset = i / 7
            val degree = i % 7
            val pitch = (baseMidi + octOffset * 12 + WHITE_SEMITONES[degree]).coerceIn(0, 127)
            val x = i * whiteW
            whites.add(PianoKeyGeom(pitch, false, Rect(x, 0f, x + whiteW, heightPx)))
            val blackSemi = BLACK_AFTER_WHITE[degree]
            if (blackSemi >= 0 && i < whiteKeyCount - 1) {
                val bPitch = (baseMidi + octOffset * 12 + blackSemi).coerceIn(0, 127)
                val bx = x + whiteW - blackW * 0.5f
                val bhx = x + whiteW - blackHitW * 0.5f
                blacks.add(
                    PianoKeyGeom(
                        pitch = bPitch,
                        isBlack = true,
                        rect = Rect(bx, 0f, bx + blackW, blackH),
                        hitRect = Rect(bhx, 0f, bhx + blackHitW, blackHitH)
                    )
                )
            }
        }
        whites to blacks
    }

    val latestWhiteKeys by rememberUpdatedState(whiteKeys)
    val latestBlackKeys by rememberUpdatedState(blackKeys)
    val latestRowSize by rememberUpdatedState(rowSizePx)
    val latestEdgeSlopPx by rememberUpdatedState(edgeSlopPx)

    // Independent 10-finger multi-touch pointer table + per-pitch reference counter (never recreated on note press!)
    val pointerToPitch = remember { HashMap<PointerId, Int>(16) }
    val pitchRefCount = remember { HashMap<Int, Int>(16) }

    fun pressLocal(pitch: Int) {
        val prev = pitchRefCount[pitch] ?: 0
        pitchRefCount[pitch] = prev + 1
        if (prev == 0) {
            pressCb(pitch)
        }
    }

    fun releaseLocal(pitch: Int) {
        val prev = pitchRefCount[pitch] ?: return
        if (prev <= 1) {
            pitchRefCount.remove(pitch)
            releaseCb(pitch)
        } else {
            pitchRefCount[pitch] = prev - 1
        }
    }

    fun releaseAllLocal() {
        if (pitchRefCount.isNotEmpty()) {
            val held = pitchRefCount.keys.toList()
            pitchRefCount.clear()
            pointerToPitch.clear()
            held.forEach { releaseCb(it) }
        } else {
            pointerToPitch.clear()
        }
    }

    // Release any held fingers cleanly when octave/key-count changes or when this row unmounts
    DisposableEffect(baseMidi, whiteKeyCount) {
        onDispose {
            releaseAllLocal()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0E0F12))
            .onSizeChanged { newSize -> rowSizePx = newSize }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val changes = event.changes

                        // Ignore pure hover frames (mouse/stylus moving with no pressed or previously pressed pointers)
                        if (changes.isNotEmpty() && changes.none { it.pressed || it.previousPressed }) {
                            continue
                        }

                        val presentIds = HashSet<PointerId>((changes.size * 2).coerceAtLeast(8))
                        val rowW = latestRowSize.width.toFloat()
                        val rowH = latestRowSize.height.toFloat()

                        for (i in changes.indices) {
                            val change = changes[i]
                            val pid = change.id
                            presentIds.add(pid)

                            if (change.pressed) {
                                val rawPitch = hitTestPianoKey(
                                    pos = change.position,
                                    whiteKeys = latestWhiteKeys,
                                    blackKeys = latestBlackKeys,
                                    widthPx = rowW,
                                    heightPx = rowH,
                                    edgeSlopPx = latestEdgeSlopPx
                                )
                                val newPitch = rawPitch?.let { resolveCb(it) }
                                val oldPitch = pointerToPitch[pid]
                                if (newPitch != oldPitch) {
                                    if (oldPitch != null) {
                                        releaseLocal(oldPitch)
                                    }
                                    if (newPitch != null) {
                                        pointerToPitch[pid] = newPitch
                                        pressLocal(newPitch)
                                    } else {
                                        pointerToPitch.remove(pid)
                                    }
                                }
                                change.consume()
                            } else {
                                val oldPitch = pointerToPitch.remove(pid)
                                if (oldPitch != null) {
                                    releaseLocal(oldPitch)
                                }
                                if (change.previousPressed) {
                                    change.consume()
                                }
                            }
                        }

                        // Prune any stale PointerId dropped/cancelled by Android (palm rejection / system cancel)
                        // without ever interrupting other still-pressed chord fingers!
                        if (pointerToPitch.isNotEmpty()) {
                            var staleIds: MutableList<PointerId>? = null
                            for (trackedId in pointerToPitch.keys) {
                                if (trackedId !in presentIds) {
                                    if (staleIds == null) staleIds = ArrayList(2)
                                    staleIds.add(trackedId)
                                }
                            }
                            if (staleIds != null) {
                                for (staleId in staleIds) {
                                    val oldPitch = pointerToPitch.remove(staleId)
                                    if (oldPitch != null) {
                                        releaseLocal(oldPitch)
                                    }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (rowSizePx.width <= 1 || rowSizePx.height <= 1) return@Canvas
            val accent = Color(activeTrackColor)

                for (wk in whiteKeys) {
                    val isPressed = allActiveNotes.contains(wk.pitch)
                    val isRoot = scaleHighlight && ((wk.pitch % 12) == scaleRoot)
                    val inScale = scaleHighlight && scaleType.containsPitch(wk.pitch, scaleRoot)
                    val gap = 1.6.dp.toPx()
                    val topLeft = Offset(wk.rect.left + gap * 0.5f, 0f)
                    val keySize = Size(wk.rect.width - gap, wk.rect.height)
                    val corner = CornerRadius(7.dp.toPx())
                    val brush = when {
                        isPressed -> Brush.verticalGradient(listOf(accent.copy(alpha = 0.90f), accent.copy(alpha = 0.55f)))
                        scaleHighlight && scaleAutoSnap && !inScale -> Brush.verticalGradient(
                            listOf(Color(0xFFD5D8E0), Color(0xFFDDE0E7), Color(0xFFC8CCD6))
                        )
                        else -> Brush.verticalGradient(listOf(Color(0xFFF3F4F8), Color(0xFFFCFCFE), Color(0xFFE1E5ED)))
                    }
                    drawRoundRect(brush, topLeft, keySize, corner)

                    // Rich Scale Key Highlight: widened solid bottom/base tint + soft upward wash!
                    if (scaleHighlight && inScale && !isPressed) {
                        val washH = keySize.height * (if (isRoot) 0.50f else 0.34f)
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = if (isRoot) 0.42f else 0.18f),
                                    accent.copy(alpha = if (isRoot) 0.86f else 0.50f)
                                ),
                                startY = keySize.height - washH,
                                endY = keySize.height
                            ),
                            topLeft = Offset(topLeft.x, keySize.height - washH),
                            size = Size(keySize.width, washH),
                            cornerRadius = corner
                        )
                        val solidBandH = (if (isRoot) 9.dp else 5.5.dp).toPx().coerceAtMost(keySize.height * 0.25f)
                        drawRoundRect(
                            color = accent.copy(alpha = if (isRoot) 0.95f else 0.66f),
                            topLeft = Offset(topLeft.x, keySize.height - solidBandH),
                            size = Size(keySize.width, solidBandH),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }

                    drawRoundRect(Color(0xFF1A1C22).copy(alpha = 0.32f), topLeft, keySize, corner, Stroke(0.75.dp.toPx()))

                    // Subtle Translucent Harmony Prediction Halo at TOP of key ("隐隐标识")
                    val wkPc = wk.pitch % 12
                    if (predictedPitchClasses.contains(wkPc) && !isPressed) {
                        val isPredRoot = (predictedRootPc == wkPc)
                        val hintColor = Color(0xFFB39DDB)
                        val topGlowH = keySize.height * (if (isPredRoot) 0.24f else 0.17f)
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    hintColor.copy(alpha = if (isPredRoot) 0.38f else 0.22f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = topGlowH
                            ),
                            topLeft = topLeft,
                            size = Size(keySize.width, topGlowH),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                        drawCircle(
                            color = hintColor.copy(alpha = if (isPredRoot) 0.62f else 0.38f),
                            radius = (if (isPredRoot) 3.0.dp else 2.2.dp).toPx(),
                            center = Offset(topLeft.x + keySize.width * 0.5f, 6.5.dp.toPx())
                        )
                    }
                }

                for (bk in blackKeys) {
                    val isPressed = allActiveNotes.contains(bk.pitch)
                    val isRoot = scaleHighlight && ((bk.pitch % 12) == scaleRoot)
                    val inScale = scaleHighlight && scaleType.containsPitch(bk.pitch, scaleRoot)
                    val topLeft = Offset(bk.rect.left, 0f)
                    val keySize = Size(bk.rect.width, bk.rect.height)
                    val corner = CornerRadius(5.5.dp.toPx())
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.36f),
                        Offset(bk.rect.left + 1.5.dp.toPx(), 3.dp.toPx()),
                        Size(bk.rect.width, bk.rect.height + 2.dp.toPx()),
                        corner
                    )
                    val blackBrush = when {
                        isPressed -> Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.65f)))
                        scaleHighlight && scaleAutoSnap && !inScale -> Brush.verticalGradient(
                            listOf(Color(0xFF282A30), Color(0xFF1A1B20), Color(0xFF121317))
                        )
                        else -> Brush.verticalGradient(listOf(Color(0xFF34363E), Color(0xFF1E1F25), Color(0xFF121318)))
                    }
                    drawRoundRect(blackBrush, topLeft, keySize, corner)

                    if (scaleHighlight && inScale && !isPressed) {
                        val washH = keySize.height * (if (isRoot) 0.56f else 0.40f)
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = if (isRoot) 0.48f else 0.24f),
                                    accent.copy(alpha = if (isRoot) 0.90f else 0.60f)
                                ),
                                startY = keySize.height - washH,
                                endY = keySize.height
                            ),
                            topLeft = Offset(topLeft.x, keySize.height - washH),
                            size = Size(keySize.width, washH),
                            cornerRadius = corner
                        )
                        val solidBandH = (if (isRoot) 7.5.dp else 4.5.dp).toPx().coerceAtMost(keySize.height * 0.25f)
                        drawRoundRect(
                            color = accent.copy(alpha = if (isRoot) 0.96f else 0.70f),
                            topLeft = Offset(topLeft.x, keySize.height - solidBandH),
                            size = Size(keySize.width, solidBandH),
                            cornerRadius = CornerRadius(3.5.dp.toPx())
                        )
                    }

                    // Subtle Translucent Harmony Prediction Halo at TOP of black key
                    val bkPc = bk.pitch % 12
                    if (predictedPitchClasses.contains(bkPc) && !isPressed) {
                        val isPredRoot = (predictedRootPc == bkPc)
                        val hintColor = Color(0xFFC5B4EE)
                        val topGlowH = keySize.height * (if (isPredRoot) 0.28f else 0.20f)
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    hintColor.copy(alpha = if (isPredRoot) 0.44f else 0.26f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = topGlowH
                            ),
                            topLeft = topLeft,
                            size = Size(keySize.width, topGlowH),
                            cornerRadius = CornerRadius(3.dp.toPx())
                        )
                        drawCircle(
                            color = hintColor.copy(alpha = if (isPredRoot) 0.68f else 0.44f),
                            radius = (if (isPredRoot) 2.5.dp else 1.8.dp).toPx(),
                            center = Offset(topLeft.x + keySize.width * 0.5f, 5.5.dp.toPx())
                        )
                    }
                }
            }

            if (showKeyLabels) {
                Row(modifier = Modifier.fillMaxSize()) {
                    for (wk in whiteKeys) {
                        val isC = (wk.pitch % 12 == 0)
                        val isRoot = scaleHighlight && ((wk.pitch % 12) == scaleRoot)
                        val isPressed = allActiveNotes.contains(wk.pitch)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                            Text(
                                text = if (isC) "C${(wk.pitch / 12) - 1}" else NOTE_NAMES_SHORT[wk.pitch % 12],
                                color = when {
                                    isPressed -> Color.White
                                    isRoot || isC -> Color(0xFF14161D)
                                    else -> Color(0xFF6B707F)
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = if (isC || isRoot) 9.5.sp else 7.5.sp,
                                fontWeight = if (isC || isRoot) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(bottom = if (scaleHighlight) 9.dp else 5.dp)
                            )
                        }
                    }
                }
            }
    }
}
