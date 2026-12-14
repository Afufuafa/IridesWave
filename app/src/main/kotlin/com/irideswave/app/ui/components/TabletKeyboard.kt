package com.irideswave.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.engine.AapHostManager
import com.irideswave.model.AnimationSpeed
import com.irideswave.model.AppLanguage
import com.irideswave.model.ChordHarmonyEngine
import com.irideswave.model.DemoProjectFactory
import com.irideswave.model.DetectedChord
import com.irideswave.model.DeviceBackend
import com.irideswave.model.DeviceModel
import android.view.MotionEvent
import android.view.View
import androidx.compose.ui.viewinterop.AndroidView
import com.irideswave.model.PianoAftertouchXTarget
import com.irideswave.model.PianoAftertouchYTarget
import com.irideswave.model.PianoSustainMode
import com.irideswave.model.ScaleType
import com.irideswave.model.SoundFontCatalog
import com.irideswave.model.SoundFontPresetSpec
import com.irideswave.model.SynthPresetCatalog
import com.irideswave.model.SynthPresetSpec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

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
private const val PIANO_88_MIN_MIDI = 21  // A0
private const val PIANO_88_MAX_MIDI = 108 // C8
private val WHITE_PITCH_CLASSES = setOf(0, 2, 4, 5, 7, 9, 11)
// Standard 88-key piano: 52 white keys from A0 (MIDI 21, idx 0) through C8 (MIDI 108, idx 51)
// Key anchor indices: A0=0, B0=1, C1=2, C2=9, C3=16, C4=23, C5=30, C6=37, C7=44, C8=51
private val PIANO_88_WHITE_MIDIS: IntArray = (PIANO_88_MIN_MIDI..PIANO_88_MAX_MIDI)
    .filter { (it % 12) in WHITE_PITCH_CLASSES }
    .toIntArray()

private fun hasBlackKeyAfter(midi: Int): Boolean {
    if (midi >= PIANO_88_MAX_MIDI) return false
    return when (midi % 12) {
        0, 2, 5, 7, 9 -> true
        else -> false
    }
}

private fun formatMidiNoteName(midi: Int): String {
    val safe = midi.coerceIn(0, 127)
    return "${NOTE_NAMES_SHORT[safe % 12]}${(safe / 12) - 1}"
}

private fun formatWhiteKeySpan(startWhiteIdx: Int, whiteKeys: Int): String {
    val sIdx = startWhiteIdx.coerceIn(0, PIANO_88_WHITE_MIDIS.lastIndex)
    val eIdx = (sIdx + whiteKeys - 1).coerceIn(sIdx, PIANO_88_WHITE_MIDIS.lastIndex)
    return "${formatMidiNoteName(PIANO_88_WHITE_MIDIS[sIdx])}–${formatMidiNoteName(PIANO_88_WHITE_MIDIS[eIdx])}"
}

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
    /** Steps inside a user-imported .sf2 bank without leaving it (bank, program). */
    onSelectImportedSoundFontPreset: (Int, Int) -> Unit = { _, _ -> },
    /** Auditions a preset of an imported bank (path, bank, program). */
    onPreviewImportedSoundFontPreset: (String, Int, Int) -> Unit = { _, _, _ -> },
    /** Imported .sf2 banks, listed in the instrument menu so they can be picked here too. */
    importedSoundFonts: List<ImportedSoundFont> = emptyList(),
    onPreviewSynthPreset: (SynthPresetSpec) -> Unit = {},
    onPreviewSoundFontPreset: (SoundFontPresetSpec) -> Unit = {},
    aapPresets: List<AapHostManager.AapPresetInfo> = emptyList(),
    auditioningAapPresetIndex: Int? = null,
    onPreviewAapPreset: (Int) -> Unit = {},
    onStopAapPresetPreview: () -> Unit = {},
    onSelectAapPreset: (Int) -> Unit = {},
    onOpenAapGui: () -> Unit = {},
    onPresetDialogOpenChange: (Boolean) -> Unit = {},
    isRecording: Boolean,
    showKeyLabels: Boolean,
    sustainMode: PianoSustainMode,
    aftertouchEnabled: Boolean = false,
    aftertouchYTarget: PianoAftertouchYTarget = PianoAftertouchYTarget.CHANNEL_PRESSURE,
    aftertouchXTarget: PianoAftertouchXTarget = PianoAftertouchXTarget.PITCH_BEND_VIBRATO,
    vibratoRangeSemitones: Float = 0.75f,
    aftertouchSensitivity: Float = 1.0f,
    pianoHeightDp: Float,
    whiteKeyCount: Int,
    dualRow: Boolean,
    clipScaleEnabled: Boolean = false,
    clipScaleRoot: Int = 0,
    clipScaleType: ScaleType = ScaleType.MAJOR,
    scaleAutoSnapExternal: Boolean? = null,
    onScaleAutoSnapChange: ((Boolean) -> Unit)? = null,
    externalPressedNotes: Set<Int>,
    activeSongPitches: Set<Int> = emptySet(),
    maxSheetHeightDp: Float = 760f,
    onBoundsInRoot: (Rect) -> Unit = {},
    onResizeHeightDp: (Float) -> Unit,
    onChangeWhiteKeyCount: (Int) -> Unit,
    onToggleDualRow: () -> Unit,
    onNoteOn: (pitch: Int, velocity: Float) -> Unit,
    onNoteOff: (pitch: Int) -> Unit,
    onPolyAftertouch: (pitch: Int, pressure01: Float) -> Unit = { _, _ -> },
    onChannelPressure: (pressure01: Float) -> Unit = {},
    onExpressionCc: (ccNumber: Int, normValue: Float) -> Unit = { _, _ -> },
    onExpressionPitchBend: (bipolarValue: Float) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val density = LocalDensity.current

    // 88-key white-key window indices (0 = A0 .. 51 = C8); default C3 (16) and C5 (30)
    var lowerStartWhiteIdx by remember { mutableIntStateOf(16) }
    var upperStartWhiteIdx by remember { mutableIntStateOf(30) }
    var sheetWidthDp by remember { mutableStateOf(640.dp) }
    var draggingHeightDp by remember { mutableStateOf<Float?>(null) }
    var sustainActive by remember { mutableStateOf(false) }
    var velocity by remember { mutableFloatStateOf(0.88f) }
    var showInstMenu by remember { mutableStateOf(false) }
    var showSynthBrowser by remember { mutableStateOf(false) }
    var showSoundFontBrowser by remember { mutableStateOf(false) }
    var browserImportedFont by remember { mutableStateOf<ImportedSoundFont?>(null) }
    // Distinguishes "browse the bundled bank" from "browse an imported bank" even when the current
    // instrument is an imported one: tapping the bundled entry must always show GeneralUser GS.
    var browserFromBuiltin by remember { mutableStateOf(false) }
    var showAapPresetBrowser by remember { mutableStateOf(false) }
    val latestOnPresetDialogOpenChange by rememberUpdatedState(onPresetDialogOpenChange)
    LaunchedEffect(showSynthBrowser, showSoundFontBrowser, showAapPresetBrowser) {
        latestOnPresetDialogOpenChange(showSynthBrowser || showSoundFontBrowser || showAapPresetBrowser)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnPresetDialogOpenChange(false) }
    }
    val isZh = language == AppLanguage.ZH_CN

    val isRealSoundFont = activeInstrumentDevice?.backend == DeviceBackend.BUILTIN_INSTRUMENT &&
        activeInstrumentDevice.pluginId == DemoProjectFactory.BUILTIN_SOUNDFONT_PLUGIN_ID
    val isRemoteAap = activeInstrumentDevice?.backend == DeviceBackend.REMOTE_AAP_PLUGIN
    val isExternalPlugin = activeInstrumentDevice?.backend == DeviceBackend.LOCAL_CLAP_PLUGIN ||
        activeInstrumentDevice?.backend == DeviceBackend.REMOTE_LAN_BRIDGE
    val isVocal = activeInstrumentDevice?.backend == DeviceBackend.OPENUTAU_VOCAL

    // Imported banks name their own presets; the bundled catalog only applies to GeneralUser GS.
    val importedSfName = remember(activeInstrumentDevice, isRealSoundFont) {
        val dev = activeInstrumentDevice
        if (isRealSoundFont && dev != null && dev.sourcePath.isNotBlank()) {
            val b = dev.parameters.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
            val pr = dev.parameters.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
            com.irideswave.model.SoundFontFileReader.nameFor(dev.sourcePath, b, pr)
        } else null
    }
    val importedSfPresets = remember(activeInstrumentDevice, isRealSoundFont) {
        val path = activeInstrumentDevice?.sourcePath.orEmpty()
        if (isRealSoundFont && path.isNotBlank()) com.irideswave.model.SoundFontFileReader.presetsFor(path) else emptyList()
    }
    val importedSfIdx = remember(importedSfPresets, activeInstrumentDevice) {
        val b = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
        val pr = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
        importedSfPresets.indexOfFirst { it.bank == b && it.program == pr }
    }
    val currentSfSpec = remember(activeInstrumentDevice, isRealSoundFont) {
        if (isRealSoundFont) {
            val b = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: 0
            val pr = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 1 }?.value?.toInt() ?: 0
            SoundFontCatalog.findByBankProgram(b, pr)
        } else null
    }
    val currentSynthSpec = remember(activeInstrumentDevice, isRealSoundFont, isRemoteAap, isExternalPlugin, isVocal) {
        if (!isRealSoundFont && !isRemoteAap && !isExternalPlugin && !isVocal && activeInstrumentDevice != null) {
            SynthPresetCatalog.findMatchingPreset(activeInstrumentDevice)
        } else null
    }
    val activeInstrumentBadge = when {
        isRemoteAap -> "AAP"
        isRealSoundFont -> "SF2"
        activeInstrumentDevice?.backend == DeviceBackend.LOCAL_CLAP_PLUGIN -> "CLAP"
        activeInstrumentDevice?.backend == DeviceBackend.REMOTE_LAN_BRIDGE -> "PC"
        isVocal -> if (isZh) "歌声" else "VOX"
        else -> if (isZh) "合成" else "SYN"
    }
    val activePresetLabel = when {
        isRemoteAap && activeInstrumentDevice != null -> {
            if (activeInstrumentDevice.aapPresetName.isNotBlank()) {
                "${activeInstrumentDevice.displayName} · ${activeInstrumentDevice.aapPresetName}"
            } else {
                activeInstrumentDevice.displayName
            }
        }
        (isExternalPlugin || isVocal) && activeInstrumentDevice != null -> activeInstrumentDevice.displayName
        currentSfSpec != null -> importedSfName ?: currentSfSpec.displayName(language)
        currentSynthSpec != null -> currentSynthSpec.displayName(language)
        else -> activeInstrumentDevice?.displayName ?: activeTrackName
    }
    val activePresetAccent = when {
        currentSfSpec != null -> Color(currentSfSpec.accentHex)
        currentSynthSpec != null -> Color(currentSynthSpec.accentHex)
        else -> Color(activeTrackColor)
    }

    // Scale guide follows clip's scaleEnable state automatically while remaining user-toggleable on piano toolbar!
    var scaleGuideOn by remember { mutableStateOf(clipScaleEnabled) }
    LaunchedEffect(clipScaleEnabled) {
        scaleGuideOn = clipScaleEnabled
    }
    var localScaleAutoSnap by remember { mutableStateOf(scaleAutoSnapExternal ?: false) }
    val scaleAutoSnap = scaleAutoSnapExternal ?: localScaleAutoSnap
    fun toggleScaleAutoSnap() {
        val next = !scaleAutoSnap
        localScaleAutoSnap = next
        onScaleAutoSnapChange?.invoke(next)
    }
    var harmonyHintsOn by remember { mutableStateOf(true) }

    val effectiveMaxH = maxSheetHeightDp.coerceIn(180f, 760f)
    val safeHeightDp = (draggingHeightDp ?: pianoHeightDp).coerceIn(120f, effectiveMaxH)
    val safeWhiteKeys = whiteKeyCount.coerceIn(7, 28)
    val effectiveWhiteKeys = if (sheetWidthDp < 460.dp) safeWhiteKeys.coerceAtMost(12) else safeWhiteKeys
    val maxStartWhiteIdx = (PIANO_88_WHITE_MIDIS.size - effectiveWhiteKeys).coerceAtLeast(0)
    val clampedLowerStartIdx = lowerStartWhiteIdx.coerceIn(0, maxStartWhiteIdx)
    val clampedUpperStartIdx = upperStartWhiteIdx.coerceIn(0, maxStartWhiteIdx)

    LaunchedEffect(maxStartWhiteIdx) {
        lowerStartWhiteIdx = lowerStartWhiteIdx.coerceIn(0, maxStartWhiteIdx)
        upperStartWhiteIdx = upperStartWhiteIdx.coerceIn(0, maxStartWhiteIdx)
    }

    val touchPressedNotes = remember { mutableStateMapOf<Int, Int>() }
    val sustainedNotes = remember { mutableStateListOf<Int>() }
    val activeAftertouchLevels = remember { mutableStateMapOf<Int, Float>() }

    val currentSustain by rememberUpdatedState(sustainActive)
    val currentSustainMode by rememberUpdatedState(sustainMode)
    val currentVelocity by rememberUpdatedState(velocity)
    val currentHeightDp by rememberUpdatedState(safeHeightDp)
    val currentScaleGuideOn by rememberUpdatedState(scaleGuideOn)
    val currentScaleAutoSnap by rememberUpdatedState(scaleAutoSnap)
    val currentScaleRoot by rememberUpdatedState(clipScaleRoot)
    val currentScaleType by rememberUpdatedState(clipScaleType)
    val currentAftertouchEnabled by rememberUpdatedState(aftertouchEnabled)
    val currentAtYTarget by rememberUpdatedState(aftertouchYTarget)
    val currentAtXTarget by rememberUpdatedState(aftertouchXTarget)
    val currentVibRangeSemis by rememberUpdatedState(vibratoRangeSemitones)
    val currentAtSensitivity by rememberUpdatedState(aftertouchSensitivity)
    val resizeCb by rememberUpdatedState(onResizeHeightDp)
    val noteOnCb by rememberUpdatedState(onNoteOn)
    val noteOffCb by rememberUpdatedState(onNoteOff)
    val polyAtCb by rememberUpdatedState(onPolyAftertouch)
    val chPressCb by rememberUpdatedState(onChannelPressure)
    val exprCcCb by rememberUpdatedState(onExpressionCc)
    val exprPbCb by rememberUpdatedState(onExpressionPitchBend)

    fun resetExpressionOutputs() {
        if (activeAftertouchLevels.isNotEmpty()) {
            activeAftertouchLevels.keys.toList().forEach { p ->
                polyAtCb(p, 0f)
            }
            activeAftertouchLevels.clear()
        }
        // Only zero the targets this piano actually drives, so an external MIDI controller's
        // modulation wheel / brightness / pitch-bend state is never stomped by a piano touch.
        if (currentAftertouchEnabled) {
            when (currentAtYTarget) {
                PianoAftertouchYTarget.CHANNEL_PRESSURE -> chPressCb(0f)
                PianoAftertouchYTarget.POLY_AFTERTOUCH -> Unit
                PianoAftertouchYTarget.CC1_MODULATION -> exprCcCb(1, 0f)
                PianoAftertouchYTarget.CC74_BRIGHTNESS -> exprCcCb(74, 0f)
                PianoAftertouchYTarget.OFF -> Unit
            }
            when (currentAtXTarget) {
                PianoAftertouchXTarget.PITCH_BEND_VIBRATO -> exprPbCb(0f)
                PianoAftertouchXTarget.CC1_VIBRATO -> exprCcCb(1, 0f)
                PianoAftertouchXTarget.OFF -> Unit
            }
        }
    }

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

    DisposableEffect(clampedLowerStartIdx, clampedUpperStartIdx, dualRow, activeTrackName) {
        onDispose {
            touchPressedNotes.keys.toList().forEach { pitch -> noteOffCb(pitch) }
            touchPressedNotes.clear()
            releaseAllSustained()
            resetExpressionOutputs()
        }
    }

    LaunchedEffect(aftertouchEnabled, aftertouchYTarget, aftertouchXTarget) {
        resetExpressionOutputs()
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
            if (activeAftertouchLevels.remove(pitch) != null && currentAtYTarget == PianoAftertouchYTarget.POLY_AFTERTOUCH) {
                polyAtCb(pitch, 0f)
            }
            if (currentSustain) {
                if (!sustainedNotes.contains(pitch)) sustainedNotes.add(pitch)
            } else {
                noteOffCb(pitch)
            }
            if (touchPressedNotes.isEmpty()) {
                resetExpressionOutputs()
            }
        } else {
            touchPressedNotes[pitch] = prev - 1
        }
    }

    // Aggregated expression dispatcher shared by upper & lower keybed rows
    val rowExpressionMap = remember { HashMap<String, Pair<Float, Float>>(4) } // rowId -> (maxYPressure, xVibratoBipolar)
    val rowPerPitchMap = remember { HashMap<String, Map<Int, Float>>(4) }
    fun dispatchAggregateExpression(rowId: String, yMax: Float, xVibBipolar: Float, perPitchY: Map<Int, Float>) {
        if (!currentAftertouchEnabled) return
        if (yMax <= 0f && xVibBipolar == 0f && perPitchY.isEmpty()) {
            rowExpressionMap.remove(rowId)
            rowPerPitchMap.remove(rowId)
        } else {
            rowExpressionMap[rowId] = yMax to xVibBipolar
            rowPerPitchMap[rowId] = perPitchY
        }
        var aggY = 0f
        var aggX = 0f
        for ((ry, rx) in rowExpressionMap.values) {
            if (ry > aggY) aggY = ry
            if (abs(rx) > abs(aggX)) aggX = rx
        }
        val mergedPerPitch = HashMap<Int, Float>(8)
        for (rowMap in rowPerPitchMap.values) {
            rowMap.forEach { (pitch, pVal) ->
                val cur = mergedPerPitch[pitch] ?: 0f
                if (pVal > cur) mergedPerPitch[pitch] = pVal
            }
        }
        // Sync per-key visual levels across both rows
        val staleKeys = activeAftertouchLevels.keys.filter { it !in mergedPerPitch }
        staleKeys.forEach { activeAftertouchLevels.remove(it) }
        mergedPerPitch.forEach { (p, v) ->
            if (v > 0.01f) activeAftertouchLevels[p] = v else activeAftertouchLevels.remove(p)
        }
        when (currentAtYTarget) {
            PianoAftertouchYTarget.CHANNEL_PRESSURE -> chPressCb(aggY.coerceIn(0f, 1f))
            PianoAftertouchYTarget.POLY_AFTERTOUCH -> {
                mergedPerPitch.forEach { (pitch, pVal) ->
                    polyAtCb(pitch, pVal.coerceIn(0f, 1f))
                }
            }
            PianoAftertouchYTarget.CC1_MODULATION -> {
                val combinedCc1 = if (currentAtXTarget == PianoAftertouchXTarget.CC1_VIBRATO) {
                    max(aggY, abs(aggX)).coerceIn(0f, 1f)
                } else {
                    aggY.coerceIn(0f, 1f)
                }
                exprCcCb(1, combinedCc1)
            }
            PianoAftertouchYTarget.CC74_BRIGHTNESS -> exprCcCb(74, aggY.coerceIn(0f, 1f))
            PianoAftertouchYTarget.OFF -> Unit
        }
        when (currentAtXTarget) {
            PianoAftertouchXTarget.PITCH_BEND_VIBRATO -> {
                // Native engine pitch bend maps [-1, +1] -> [-12, +12] semitones for Wavetable/Piano/Orchestra
                val bendNorm = (aggX * (currentVibRangeSemis / 12f)).coerceIn(-1f, 1f)
                exprPbCb(bendNorm)
            }
            PianoAftertouchXTarget.CC1_VIBRATO -> {
                if (currentAtYTarget != PianoAftertouchYTarget.CC1_MODULATION) {
                    exprCcCb(1, abs(aggX).coerceIn(0f, 1f))
                }
            }
            PianoAftertouchXTarget.OFF -> Unit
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

    val sheetShape = StudioRoundedShape(topStart = 22.dp, topEnd = 22.dp)
    val clipAccent = Color(activeTrackColor)
    val scaleLabelShort = "${NOTE_NAMES_SHORT[clipScaleRoot.coerceIn(0, 11)]} ${s.scaleTypeName(clipScaleType)}"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(safeHeightDp.dp)
            .onSizeChanged { sz ->
                if (sz.width > 0) {
                    sheetWidthDp = with(density) { sz.width.toDp() }
                }
            }
            .onGloballyPositioned { coords -> onBoundsInRoot(coords.boundsInRoot()) }
            .shadow(26.dp, sheetShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(sheetShape)
            .background(p.bgElevated.copy(alpha = 0.98f))
            .glassBorder(sheetShape)
            // Swallow taps on empty sheet background so they don't reach the arrangement behind it.
            // A plain tap recognizer only claims taps (children are hit first and keep working,
            // drags/multi-finger gestures are never consumed) — the previous Final-pass consumer
            // made the sheet's own menu buttons intermittently unresponsive.
            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
    ) {
        // 1. Top Drag-to-Resize Handle Bar (120dp .. effectiveMaxH!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .pointerInput(effectiveMaxH) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            draggingHeightDp = currentHeightDp
                        },
                        onDragEnd = {
                            val finalH = draggingHeightDp
                            if (finalH != null) {
                                resizeCb(finalH.coerceIn(120f, effectiveMaxH))
                            }
                            draggingHeightDp = null
                        },
                        onDragCancel = {
                            val finalH = draggingHeightDp
                            if (finalH != null) {
                                resizeCb(finalH.coerceIn(120f, effectiveMaxH))
                            }
                            draggingHeightDp = null
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            val deltaDp = with(density) { dragAmount.toDp().value }
                            val base = draggingHeightDp ?: currentHeightDp
                            draggingHeightDp = (base - deltaDp).coerceIn(120f, effectiveMaxH)
                        }
                    )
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
                // 1. Direct Instrument / Preset Picker Pill (with quick < / > stepping & menu to AAP / SF2 / Synth browser!)
                Box {
                    val canStepPresets = when {
                        isRemoteAap -> aapPresets.isNotEmpty()
                        isExternalPlugin || isVocal -> false
                        else -> true
                    }
                    Row(
                        modifier = Modifier
                            .height(27.dp)
                            .clip(StudioRoundedShape(13.5.dp))
                            .background(activePresetAccent.copy(alpha = 0.16f))
                            .border(0.8.dp, activePresetAccent.copy(alpha = 0.50f), StudioRoundedShape(13.5.dp))
                            .padding(horizontal = if (canStepPresets) 3.dp else 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (canStepPresets) {
                            IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 10.dp, onClick = {
                                when {
                                    isRemoteAap && aapPresets.isNotEmpty() -> {
                                        val curPos = aapPresets.indexOfFirst { it.index == activeInstrumentDevice?.aapPresetIndex }
                                        val prev = if (curPos < 0) {
                                            aapPresets.last()
                                        } else {
                                            aapPresets[(curPos - 1 + aapPresets.size) % aapPresets.size]
                                        }
                                        onSelectAapPreset(prev.index)
                                    }
                                    importedSfPresets.isNotEmpty() && importedSfIdx >= 0 -> {
                                        val target = importedSfPresets[(importedSfIdx - 1 + importedSfPresets.size) % importedSfPresets.size]
                                        onSelectImportedSoundFontPreset(target.bank, target.program)
                                    }
                                    currentSfSpec != null -> {
                                        val all = SoundFontCatalog.allPresets
                                        val idx = all.indexOfFirst { it.id == currentSfSpec.id }.coerceAtLeast(0)
                                        onSelectSoundFontPreset(all[(idx - 1 + all.size) % all.size])
                                    }
                                    !isExternalPlugin && !isVocal && !isRemoteAap -> {
                                        val all = SynthPresetCatalog.allPresets
                                        val idx = all.indexOfFirst { it.id == currentSynthSpec?.id }.coerceAtLeast(0)
                                        onSelectSynthPreset(all[(idx - 1 + all.size) % all.size])
                                    }
                                }
                            }) { fg ->
                                Icon(Icons.Default.ChevronLeft, null, tint = fg, modifier = Modifier.size(13.dp))
                            }
                        }

                        Row(
                            modifier = Modifier
                                .clip(StudioRoundedShape(10.dp))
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
                                text = activeInstrumentBadge,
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
                                modifier = Modifier.widthIn(max = if (isRemoteAap) 156.dp else 112.dp)
                            )
                            Icon(Icons.Default.ArrowDropDown, null, tint = activePresetAccent, modifier = Modifier.size(14.dp))
                        }

                        if (canStepPresets) {
                            IconToolButton(width = 20.dp, height = 20.dp, cornerRadius = 10.dp, onClick = {
                                when {
                                    isRemoteAap && aapPresets.isNotEmpty() -> {
                                        val curPos = aapPresets.indexOfFirst { it.index == activeInstrumentDevice?.aapPresetIndex }
                                        val next = if (curPos < 0) {
                                            aapPresets.first()
                                        } else {
                                            aapPresets[(curPos + 1) % aapPresets.size]
                                        }
                                        onSelectAapPreset(next.index)
                                    }
                                    importedSfPresets.isNotEmpty() && importedSfIdx >= 0 -> {
                                        val target = importedSfPresets[(importedSfIdx + 1) % importedSfPresets.size]
                                        onSelectImportedSoundFontPreset(target.bank, target.program)
                                    }
                                    currentSfSpec != null -> {
                                        val all = SoundFontCatalog.allPresets
                                        val idx = all.indexOfFirst { it.id == currentSfSpec.id }.coerceAtLeast(0)
                                        onSelectSoundFontPreset(all[(idx + 1) % all.size])
                                    }
                                    !isExternalPlugin && !isVocal && !isRemoteAap -> {
                                        val all = SynthPresetCatalog.allPresets
                                        val idx = all.indexOfFirst { it.id == currentSynthSpec?.id }.coerceAtLeast(0)
                                        onSelectSynthPreset(all[(idx + 1) % all.size])
                                    }
                                }
                            }) { fg ->
                                Icon(Icons.Default.ChevronRight, null, tint = fg, modifier = Modifier.size(13.dp))
                            }
                        }
                    }

                    StudioDropdownMenu(expanded = showInstMenu, onDismissRequest = { showInstMenu = false }) {
                        if (isRemoteAap && activeInstrumentDevice != null) {
                            val supportsAapPresets = aapPresets.isNotEmpty()
                            val aapLabel = if (supportsAapPresets) {
                                "${activeInstrumentDevice.displayName} (${aapPresets.size})"
                            } else {
                                activeInstrumentDevice.displayName
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(min = 220.dp)
                                    .heightIn(min = 42.dp)
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(StudioRoundedShape(8.dp))
                                        .then(
                                            if (supportsAapPresets) {
                                                Modifier.clickable {
                                                    showInstMenu = false
                                                    showAapPresetBrowser = true
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Extension,
                                        contentDescription = null,
                                        tint = if (supportsAapPresets) p.accentPrimary else p.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = aapLabel,
                                        color = if (supportsAapPresets) p.accentPrimary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (activeInstrumentDevice.hasNativeGui) {
                                    IconToolButton(
                                        width = 26.dp,
                                        height = 26.dp,
                                        cornerRadius = 7.dp,
                                        onClick = {
                                            showInstMenu = false
                                            onOpenAapGui()
                                        }
                                    ) { fg ->
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = if (isZh) "打开插件界面" else "Open Plugin GUI",
                                            tint = p.accentPrimary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = p.borderHairline)
                        }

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
                            onClick = { showInstMenu = false; browserImportedFont = null; browserFromBuiltin = true; showSoundFontBrowser = true }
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
                            onClick = { showInstMenu = false; browserImportedFont = null; browserFromBuiltin = false; showSynthBrowser = true }
                        )
                        if (importedSoundFonts.isNotEmpty()) {
                            HorizontalDivider(color = p.borderHairline)
                            Row(
                                modifier = Modifier.fillMaxWidth().widthIn(min = 220.dp).padding(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    if (isZh) "导入的音源" else "Imported banks",
                                    color = p.textMuted, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold
                                )
                            }
                            importedSoundFonts.forEach { font ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "${font.displayName} (${font.presets.size})",
                                            color = p.accentPlay,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.MusicNote, null, tint = p.accentPlay, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        showInstMenu = false
                                        browserImportedFont = font
                                        browserFromBuiltin = false
                                        showSoundFontBrowser = true
                                    }
                                )
                            }
                        }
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
                        .clip(StudioRoundedShape(13.dp))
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
                        // Quick Split Preset: Left Hand C2 (idx 9) + Right Hand C4 (idx 23)
                        val splitLowerTarget = 9.coerceAtMost(maxStartWhiteIdx)
                        val splitUpperTarget = 23.coerceAtMost(maxStartWhiteIdx)
                        val isSplitActive = clampedUpperStartIdx == splitUpperTarget && clampedLowerStartIdx == splitLowerTarget
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(StudioRoundedShape(12.dp))
                                .background(if (isSplitActive) p.accentPrimary.copy(alpha = 0.24f) else p.bgSurface)
                                .clickable {
                                    upperStartWhiteIdx = splitUpperTarget
                                    lowerStartWhiteIdx = splitLowerTarget
                                }
                                .padding(horizontal = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isZh) "分奏 C4/C2" else "Split C4/C2",
                                color = if (isSplitActive) p.accentPrimary else p.textSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        // Quick Continuous Preset: Upper continues seamlessly above Lower across full 88 keys
                        val expectedChainUpper = (clampedLowerStartIdx + effectiveWhiteKeys).coerceAtMost(maxStartWhiteIdx)
                        val isCont = clampedUpperStartIdx == expectedChainUpper && clampedUpperStartIdx != clampedLowerStartIdx
                        Box(
                            modifier = Modifier
                                .height(24.dp)
                                .clip(StudioRoundedShape(12.dp))
                                .background(if (isCont) p.accentSecondary.copy(alpha = 0.24f) else p.bgSurface)
                                .clickable {
                                    val nextLower = clampedLowerStartIdx.coerceAtMost((maxStartWhiteIdx - effectiveWhiteKeys).coerceAtLeast(0))
                                    lowerStartWhiteIdx = nextLower
                                    upperStartWhiteIdx = (nextLower + effectiveWhiteKeys).coerceAtMost(maxStartWhiteIdx)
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
                        .clip(StudioRoundedShape(13.dp))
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
                            .clip(StudioRoundedShape(13.dp))
                            .background(if (scaleAutoSnap) p.accentPlay else p.bgSurface)
                            .clickable { toggleScaleAutoSnap() }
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
                        .clip(StudioRoundedShape(13.dp))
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
                        .clip(StudioRoundedShape(13.dp))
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
                        .clip(StudioRoundedShape(13.dp))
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

        // 2b. Intuitive Visual 88-Key Range Strip (A0..C8; continuous drag + smooth spring tap-to-jump!)
        PianoVisualRangeBar(
            dualRow = dualRow,
            upperStartWhiteIdx = clampedUpperStartIdx,
            lowerStartWhiteIdx = clampedLowerStartIdx,
            whiteKeyCount = effectiveWhiteKeys,
            upperSpanLabel = formatWhiteKeySpan(clampedUpperStartIdx, effectiveWhiteKeys),
            lowerSpanLabel = formatWhiteKeySpan(clampedLowerStartIdx, effectiveWhiteKeys),
            isZh = isZh,
            onChangeUpperStartWhiteIdx = { upperStartWhiteIdx = it.coerceIn(0, maxStartWhiteIdx) },
            onChangeLowerStartWhiteIdx = { lowerStartWhiteIdx = it.coerceIn(0, maxStartWhiteIdx) }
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

            Column(modifier = Modifier.fillMaxSize()) {
                if (dualRowFraction > 0.01f) {
                    key("upper_keybed") {
                        PianoKeybedRow(
                            startWhiteIdx = clampedUpperStartIdx,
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
                            aftertouchEnabled = aftertouchEnabled,
                            aftertouchYEnabled = aftertouchYTarget != PianoAftertouchYTarget.OFF,
                            aftertouchSensitivity = aftertouchSensitivity,
                            activeAftertouchLevels = activeAftertouchLevels,
                            resolvePitch = ::resolvePlayablePitch,
                            onPressPitch = ::pressPitch,
                            onReleasePitch = ::releasePitch,
                            onExpressionUpdate = { yMax, xVib, perPitch ->
                                dispatchAggregateExpression("upper", yMax, xVib, perPitch)
                            },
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
                        startWhiteIdx = clampedLowerStartIdx,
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
                        aftertouchEnabled = aftertouchEnabled,
                        aftertouchYEnabled = aftertouchYTarget != PianoAftertouchYTarget.OFF,
                        aftertouchSensitivity = aftertouchSensitivity,
                        activeAftertouchLevels = activeAftertouchLevels,
                        resolvePitch = ::resolvePlayablePitch,
                        onPressPitch = ::pressPitch,
                        onReleasePitch = ::releasePitch,
                        onExpressionUpdate = { yMax, xVib, perPitch ->
                            dispatchAggregateExpression("lower", yMax, xVib, perPitch)
                        },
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
        val sfPath = activeInstrumentDevice?.sourcePath.orEmpty()
        val activeFont = if (browserFromBuiltin) null
            else browserImportedFont ?: importedSoundFonts.firstOrNull { it.path == sfPath && it.presets.isNotEmpty() }
        val sfBankNow = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 0 }?.value?.toInt() ?: -1
        val sfProgNow = activeInstrumentDevice?.parameters?.firstOrNull { it.id == 1 }?.value?.toInt() ?: -1
        SoundFontPresetBrowserDialog(
            language = language,
            activePresetId = currentSfSpec?.id ?: "",
            previewPlayingPresetKey = previewPlayingPresetKey,
            previewLoadingPresetKey = previewLoadingPresetKey,
            onPreviewPreset = onPreviewSoundFontPreset,
            onSelectPreset = onSelectSoundFontPreset,
            onDismiss = { showSoundFontBrowser = false; browserImportedFont = null; browserFromBuiltin = false },
            importedBankName = activeFont?.displayName,
            importedPresets = activeFont?.presets.orEmpty(),
            activeImportedBank = sfBankNow,
            activeImportedProgram = sfProgNow,
            onSelectImportedPreset = { preset ->
                browserImportedFont = null
                onSelectImportedSoundFontPreset(preset.bank, preset.program)
            },
            onPreviewImportedPreset = if (activeFont != null) {
                { preset -> onPreviewImportedSoundFontPreset(activeFont.path, preset.bank, preset.program) }
            } else null,
            importedPath = activeFont?.path.orEmpty()
        )
    }

    if (showAapPresetBrowser && isRemoteAap && activeInstrumentDevice != null && aapPresets.isNotEmpty()) {
        AapPresetBrowserDialog(
            pluginName = activeInstrumentDevice.displayName,
            language = language,
            presets = aapPresets,
            activePresetIndex = activeInstrumentDevice.aapPresetIndex,
            canAudition = activeInstrumentDevice.isInstrument,
            auditioningPresetIndex = auditioningAapPresetIndex,
            onPreviewPreset = onPreviewAapPreset,
            onSelectPreset = onSelectAapPreset,
            onDismiss = {
                onStopAapPresetPreview()
                showAapPresetBrowser = false
            }
        )
    }
}

/**
 * Spatial Visual 88-Key Piano Range Bar (A0..C8, 52 white keys):
 *  - In Single-Row mode: displays 1 interactive mini 88-key track with `-8va / +8va`, continuous drag & tap-to-jump.
 *  - In Dual-Row mode: displays 2 stacked intuitive tracks (`⬆ 上排` above `⬇ 下排`), matching the physical
 *    top/bottom keybeds directly below! Grab & slide the highlighted window or tap anywhere to glide smoothly.
 */
@Composable
private fun PianoVisualRangeBar(
    dualRow: Boolean,
    upperStartWhiteIdx: Int,
    lowerStartWhiteIdx: Int,
    whiteKeyCount: Int,
    upperSpanLabel: String,
    lowerSpanLabel: String,
    isZh: Boolean,
    onChangeUpperStartWhiteIdx: (Int) -> Unit,
    onChangeLowerStartWhiteIdx: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(StudioRoundedShape(10.dp))
            .background(p.bgPanel.copy(alpha = 0.85f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (dualRow) {
            VisualOctaveLaneRow(
                tag = if (isZh) "⬆ 上排" else "⬆ Top",
                spanLabel = upperSpanLabel,
                startWhiteIdx = upperStartWhiteIdx,
                whiteKeyCount = whiteKeyCount,
                accent = p.accentSecondary,
                onChangeStartWhiteIdx = onChangeUpperStartWhiteIdx
            )
        }
        VisualOctaveLaneRow(
            tag = if (dualRow) (if (isZh) "⬇ 下排" else "⬇ Low") else (if (isZh) "音域" else "Range"),
            spanLabel = lowerSpanLabel,
            startWhiteIdx = lowerStartWhiteIdx,
            whiteKeyCount = whiteKeyCount,
            accent = p.accentPrimary,
            onChangeStartWhiteIdx = onChangeLowerStartWhiteIdx
        )
    }
}

private val RANGE_BAR_OCTAVE_TICKS: List<Pair<Int, String>> = listOf(
    0 to "A0",
    2 to "C1",
    9 to "C2",
    16 to "C3",
    23 to "C4",
    30 to "C5",
    37 to "C6",
    44 to "C7",
    51 to "C8"
)

@Composable
private fun VisualOctaveLaneRow(
    tag: String,
    spanLabel: String,
    startWhiteIdx: Int,
    whiteKeyCount: Int,
    accent: Color,
    onChangeStartWhiteIdx: (Int) -> Unit
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val totalWhiteKeys = PIANO_88_WHITE_MIDIS.size // 52
    val safeWhiteCount = whiteKeyCount.coerceIn(1, totalWhiteKeys)
    val maxStartIdx = (totalWhiteKeys - safeWhiteCount).coerceAtLeast(0)
    val clampedStartIdx = startWhiteIdx.coerceIn(0, maxStartIdx)

    val currentStartIdx by rememberUpdatedState(clampedStartIdx)
    val currentMaxStartIdx by rememberUpdatedState(maxStartIdx)
    val currentWhiteCount by rememberUpdatedState(safeWhiteCount)
    val changeCb by rememberUpdatedState(onChangeStartWhiteIdx)

    // Continuous finger-tracking position while dragging; null when idle so spring animation glides smoothly!
    var dragStartWhiteFloat by remember { mutableStateOf<Float?>(null) }
    val isDragging = dragStartWhiteFloat != null
    val slideAnimSpec: AnimationSpec<Float> = remember(animSpeed, isDragging) {
        when {
            isDragging -> snap()
            animSpeed == AnimationSpeed.OFF -> snap()
            animSpeed == AnimationSpeed.SLOW -> spring(dampingRatio = 0.84f, stiffness = 240f)
            animSpeed == AnimationSpeed.FAST -> spring(dampingRatio = 0.82f, stiffness = 700f)
            else -> spring(dampingRatio = 0.82f, stiffness = 420f)
        }
    }
    val displayedStartFloat by animateFloatAsState(
        targetValue = (dragStartWhiteFloat ?: clampedStartIdx.toFloat()).coerceIn(0f, maxStartIdx.toFloat()),
        animationSpec = slideAnimSpec,
        label = "pianoRangeWindowSlide"
    )

    val tickBoldTypeface = remember {
        android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
    }
    val tickNormalTypeface = remember {
        android.graphics.Typeface.MONOSPACE
    }
    val tickLabelPaint = remember(tickNormalTypeface) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            typeface = tickNormalTypeface
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(21.dp),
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
                .clip(StudioRoundedShape(6.dp))
                .background(p.bgSurface)
                .clickable { onChangeStartWhiteIdx((clampedStartIdx - 7).coerceAtLeast(0)) },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.ChevronLeft, null, tint = p.textSecondary, modifier = Modifier.size(13.dp))
        }

        // Interactive Mini 88-Key Piano Map: continuous horizontal drag OR smooth tap-to-jump!
        Box(
            modifier = Modifier
                .weight(1f)
                .height(18.dp)
                .clip(StudioRoundedShape(5.dp))
                .background(p.bgDeepest)
                .pointerInput(Unit) {
                    val touchSlopPx = 4.dp.toPx()
                    val grabSlopPx = 6.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val barW = size.width.toFloat().coerceAtLeast(1f)
                        val whiteW = barW / PIANO_88_WHITE_MIDIS.size.toFloat()
                        val maxStart = currentMaxStartIdx
                        val visibleCount = currentWhiteCount
                        val startIdx0 = currentStartIdx
                        val winLeftPx = startIdx0 * whiteW
                        val winRightPx = (startIdx0 + visibleCount) * whiteW
                        val grabbedWindow = down.position.x in (winLeftPx - grabSlopPx)..(winRightPx + grabSlopPx)
                        val grabOffsetKeys = (down.position.x / whiteW) - startIdx0.toFloat()

                        var movedBeyondSlop = false
                        var lastEmitted = startIdx0

                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change == null || !change.pressed) {
                                    if (change != null && change.previousPressed) {
                                        change.consume()
                                    }
                                    if (!movedBeyondSlop && !grabbedWindow) {
                                        val target = (down.position.x / whiteW - visibleCount * 0.5f)
                                            .roundToInt()
                                            .coerceIn(0, maxStart)
                                        if (target != startIdx0) {
                                            changeCb(target)
                                        }
                                    }
                                    break
                                }
                                val dx = change.position.x - down.position.x
                                if (!movedBeyondSlop && abs(dx) >= touchSlopPx) {
                                    movedBeyondSlop = true
                                }
                                if (movedBeyondSlop) {
                                    change.consume()
                                    val nextFloat = if (grabbedWindow) {
                                        (change.position.x / whiteW - grabOffsetKeys).coerceIn(0f, maxStart.toFloat())
                                    } else {
                                        (change.position.x / whiteW - visibleCount * 0.5f).coerceIn(0f, maxStart.toFloat())
                                    }
                                    dragStartWhiteFloat = nextFloat
                                    val snapped = nextFloat.roundToInt().coerceIn(0, maxStart)
                                    if (snapped != lastEmitted) {
                                        lastEmitted = snapped
                                        changeCb(snapped)
                                    }
                                }
                            }
                        } finally {
                            dragStartWhiteFloat = null
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@Canvas

                val whiteW = w / totalWhiteKeys.toFloat()
                val blackW = whiteW * 0.56f
                val blackH = h * 0.46f

                // 1. Subtle mini 88-key white key backdrop & dividers
                val whiteKeyFill = if (p.isLight) Color(0xFFFFFFFF).copy(alpha = 0.58f) else Color(0xFFFFFFFF).copy(alpha = 0.08f)
                val whiteDivCol = p.borderHairline.copy(alpha = if (p.isLight) 0.55f else 0.36f)
                val octaveDivCol = p.borderHairline.copy(alpha = if (p.isLight) 0.92f else 0.78f)
                val blackKeyCol = if (p.isLight) Color(0xFF1E222E).copy(alpha = 0.48f) else Color(0xFF07080C).copy(alpha = 0.76f)

                drawRect(color = whiteKeyFill, topLeft = Offset.Zero, size = Size(w, h))

                for (i in 1 until totalWhiteKeys) {
                    val x = i * whiteW
                    val isCStart = (PIANO_88_WHITE_MIDIS[i] % 12) == 0
                    drawLine(
                        color = if (isCStart) octaveDivCol else whiteDivCol,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = if (isCStart) 1.dp.toPx() else 0.45.dp.toPx()
                    )
                }

                // 2. Subtle mini black keys along the top half
                for (i in 0 until totalWhiteKeys) {
                    val midi = PIANO_88_WHITE_MIDIS[i]
                    if (hasBlackKeyAfter(midi)) {
                        val bx = (i + 1) * whiteW - blackW * 0.5f
                        drawRoundRect(
                            color = blackKeyCol,
                            topLeft = Offset(bx, 0f),
                            size = Size(blackW, blackH),
                            cornerRadius = CornerRadius(1.dp.toPx())
                        )
                    }
                }

                // 3. Highlighted active playable viewport window (smoothly animated / 1:1 dragged)
                val winX = (displayedStartFloat * whiteW).coerceIn(0f, (w - whiteW).coerceAtLeast(0f))
                val winW = (safeWhiteCount * whiteW).coerceAtMost(w - winX).coerceAtLeast(whiteW)
                val padY = 0.8.dp.toPx()
                val winCorner = CornerRadius(4.dp.toPx())
                drawRoundRect(
                    color = accent.copy(alpha = if (isDragging) 0.44f else 0.34f),
                    topLeft = Offset(winX, padY),
                    size = Size(winW, h - padY * 2f),
                    cornerRadius = winCorner
                )
                drawRoundRect(
                    color = accent,
                    topLeft = Offset(winX, padY),
                    size = Size(winW, h - padY * 2f),
                    cornerRadius = winCorner,
                    style = Stroke(width = (if (isDragging) 1.5.dp else 1.2.dp).toPx())
                )

                // 4. Crisp octave tick labels (A0, C1..C8) aligned to exact white-key positions
                tickLabelPaint.textSize = 6.8.sp.toPx()
                val activeTextArgb = p.textPrimary.toArgb()
                val mutedTextArgb = p.textMuted.copy(alpha = 0.82f).toArgb()
                val fm = tickLabelPaint.fontMetrics
                val labelBaselineY = (h * 0.76f) - (fm.ascent + fm.descent) * 0.5f
                val minPadPx = 2.dp.toPx()
                val a0Width = tickLabelPaint.measureText("A0")
                val showC1 = (2f * whiteW) >= (a0Width + 3.dp.toPx())

                for ((tickIdx, label) in RANGE_BAR_OCTAVE_TICKS) {
                    if (tickIdx == 2 && !showC1) continue
                    val inWindow = tickIdx.toFloat() >= displayedStartFloat - 0.3f &&
                        tickIdx.toFloat() < displayedStartFloat + safeWhiteCount - 0.2f
                    tickLabelPaint.typeface = if (inWindow) tickBoldTypeface else tickNormalTypeface
                    tickLabelPaint.color = if (inWindow) activeTextArgb else mutedTextArgb
                    val x = when (tickIdx) {
                        0 -> {
                            tickLabelPaint.textAlign = android.graphics.Paint.Align.LEFT
                            minPadPx
                        }
                        51 -> {
                            tickLabelPaint.textAlign = android.graphics.Paint.Align.RIGHT
                            w - minPadPx
                        }
                        else -> {
                            tickLabelPaint.textAlign = android.graphics.Paint.Align.LEFT
                            tickIdx * whiteW + 1.5.dp.toPx()
                        }
                    }
                    drawContext.canvas.nativeCanvas.drawText(label, x, labelBaselineY, tickLabelPaint)
                }
            }
        }

        Box(
            modifier = Modifier
                .size(19.dp)
                .clip(StudioRoundedShape(6.dp))
                .background(p.bgSurface)
                .clickable { onChangeStartWhiteIdx((clampedStartIdx + 7).coerceAtMost(maxStartIdx)) },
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
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(52.dp)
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
            .clip(StudioRoundedShape(13.dp))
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
    startWhiteIdx: Int,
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
    aftertouchEnabled: Boolean = false,
    aftertouchYEnabled: Boolean = true,
    aftertouchSensitivity: Float = 1.0f,
    activeAftertouchLevels: Map<Int, Float> = emptyMap(),
    resolvePitch: (Int) -> Int,
    onPressPitch: (Int) -> Unit,
    onReleasePitch: (Int) -> Unit,
    onExpressionUpdate: (yMax: Float, xVibBipolar: Float, perPitchY: Map<Int, Float>) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val edgeSlopPx = with(density) { 8.dp.toPx() }
    val deadzonePx = with(density) { 6.dp.toPx() }
    val xDeadzonePx = with(density) { 3.5.dp.toPx() }
    val xFullSpanPx = with(density) { 26.dp.toPx() }
    val yFullSpanMinPx = with(density) { 44.dp.toPx() }
    val hysteresisPx = with(density) { 4.dp.toPx() }

    val resolveCb by rememberUpdatedState(resolvePitch)
    val pressCb by rememberUpdatedState(onPressPitch)
    val releaseCb by rememberUpdatedState(onReleasePitch)
    val exprCb by rememberUpdatedState(onExpressionUpdate)
    val latestAtEnabled by rememberUpdatedState(aftertouchEnabled)
    val latestAtYEnabled by rememberUpdatedState(aftertouchYEnabled)
    val latestAtSens by rememberUpdatedState(aftertouchSensitivity)

    var rowSizePx by remember { mutableStateOf(IntSize.Zero) }
    val widthPx = rowSizePx.width.toFloat().coerceAtLeast(1f)
    val heightPx = rowSizePx.height.toFloat().coerceAtLeast(1f)

    val (whiteKeys, blackKeys) = remember(startWhiteIdx, whiteKeyCount, widthPx, heightPx) {
        val safeCount = whiteKeyCount.coerceIn(1, PIANO_88_WHITE_MIDIS.size)
        val maxStart = (PIANO_88_WHITE_MIDIS.size - safeCount).coerceAtLeast(0)
        val safeStart = startWhiteIdx.coerceIn(0, maxStart)
        val whiteW = widthPx / safeCount.toFloat()
        val blackW = whiteW * 0.62f
        val blackH = heightPx * 0.60f
        val blackHitW = whiteW * 0.66f
        val blackHitH = heightPx * 0.62f
        val whites = ArrayList<PianoKeyGeom>(safeCount)
        val blacks = ArrayList<PianoKeyGeom>(safeCount)
        for (i in 0 until safeCount) {
            val pitch = PIANO_88_WHITE_MIDIS[safeStart + i]
            val x = i * whiteW
            whites.add(PianoKeyGeom(pitch, false, Rect(x, 0f, x + whiteW, heightPx)))
            if (hasBlackKeyAfter(pitch) && i < safeCount - 1) {
                val bPitch = (pitch + 1).coerceIn(PIANO_88_MIN_MIDI, PIANO_88_MAX_MIDI)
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

    data class ActiveTouchState(
        var pitch: Int,
        var anchorX: Float,
        var anchorY: Float,
        var lastYLevel: Float = 0f,
        var lastXBipolar: Float = 0f
    )

    // Keyed by raw Android native pointerId (Int) — 100% immune to Compose PointerId churn,
    // Android system multi-finger Cancel/Abort, or recomposition!
    val nativePointerStates = remember { HashMap<Int, ActiveTouchState>(16) }
    val pitchRefCount = remember { HashMap<Int, Int>(16) }
    var lastDispatchUptimeMs by remember { mutableStateOf(0L) }
    var lastSentYMax by remember { mutableStateOf(-1f) }
    var lastSentX by remember { mutableStateOf(0f) }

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
            nativePointerStates.clear()
            held.forEach { releaseCb(it) }
        } else {
            nativePointerStates.clear()
        }
        lastSentYMax = -1f
        lastSentX = 0f
        exprCb(0f, 0f, emptyMap())
    }

    // Release any held fingers cleanly when range/key-count changes or when this row unmounts
    DisposableEffect(startWhiteIdx, whiteKeyCount) {
        onDispose {
            releaseAllLocal()
        }
    }

    fun dispatchExpressionFromPointers(force: Boolean = false) {
        if (!latestAtEnabled) return
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (!force && (nowMs - lastDispatchUptimeMs) < 16L) return
        var yMax = 0f
        var xBest = 0f
        val perPitch = HashMap<Int, Float>(nativePointerStates.size.coerceAtLeast(2))
        for (st in nativePointerStates.values) {
            if (st.lastYLevel > yMax) yMax = st.lastYLevel
            if (abs(st.lastXBipolar) > abs(xBest)) xBest = st.lastXBipolar
            val prevP = perPitch[st.pitch] ?: 0f
            if (st.lastYLevel > prevP) perPitch[st.pitch] = st.lastYLevel
        }
        if (!force &&
            abs(yMax - lastSentYMax) < 0.015f &&
            abs(xBest - lastSentX) < 0.02f &&
            nativePointerStates.isNotEmpty()
        ) {
            return
        }
        lastDispatchUptimeMs = nowMs
        lastSentYMax = yMax
        lastSentX = xBest
        exprCb(yMax, xBest, perPitch)
    }

    fun handleMotionEvent(ev: MotionEvent) {
        val action = ev.actionMasked
        if (action == MotionEvent.ACTION_CANCEL) {
            releaseAllLocal()
            return
        }
        val rowW = latestRowSize.width.toFloat()
        val rowH = latestRowSize.height.toFloat()
        if (rowW <= 1f || rowH <= 1f) return

        val actionIdx = ev.actionIndex
        val upPointerId = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            ev.getPointerId(actionIdx)
        } else {
            -1
        }
        val downPointerId = if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            ev.getPointerId(actionIdx)
        } else {
            -1
        }

        // Reconcile full active pointer set every frame so no finger ID can ever leak as a ghost pointer
        val presentNativeIds = HashSet<Int>((ev.pointerCount * 2).coerceAtLeast(8))
        val atMode = latestAtEnabled
        val sens = latestAtSens.coerceIn(0.5f, 2.0f)
        val ySpan = (rowH * 0.55f).coerceAtLeast(yFullSpanMinPx) / sens

        for (i in 0 until ev.pointerCount) {
            val pid = ev.getPointerId(i)
            if (pid == upPointerId) {
                nativePointerStates.remove(pid)?.let { st ->
                    releaseLocal(st.pitch)
                }
                continue
            }
            presentNativeIds.add(pid)
            val px = ev.getX(i)
            val py = ev.getY(i)

            val existing = if (pid == downPointerId) {
                // Defensive cleanup if Android ever reuses a pointer ID with a fresh ACTION_DOWN/POINTER_DOWN
                nativePointerStates.remove(pid)?.let { releaseLocal(it.pitch) }
                null
            } else {
                nativePointerStates[pid]
            }
            if (existing == null) {
                val rawPitch = hitTestPianoKey(
                    pos = Offset(px, py),
                    whiteKeys = latestWhiteKeys,
                    blackKeys = latestBlackKeys,
                    widthPx = rowW,
                    heightPx = rowH,
                    edgeSlopPx = latestEdgeSlopPx
                )
                val resolved = rawPitch?.let { resolveCb(it) }
                if (resolved != null) {
                    nativePointerStates[pid] = ActiveTouchState(
                        pitch = resolved,
                        anchorX = px,
                        anchorY = py
                    )
                    pressLocal(resolved)
                }
            } else if (atMode) {
                // Aftertouch Expression Mode: lock pitch on press.
                // Y: ONLY upward displacement from the initial touch point creates pressure — sliding
                //    below the initial touch point must stay at the minimum value (never increase).
                // X: horizontal wiggle -> bipolar vibrato.
                val yLevel = if (!latestAtYEnabled) {
                    0f
                } else {
                    val upPx = existing.anchorY - py
                    if (upPx <= deadzonePx) 0f else ((upPx - deadzonePx) / ySpan).coerceIn(0f, 1f)
                }
                val dx = px - existing.anchorX
                val dxAbs = abs(dx)
                val xBipolar = if (dxAbs <= xDeadzonePx) {
                    0f
                } else {
                    (dx.sign * ((dxAbs - xDeadzonePx) / (xFullSpanPx / sens))).coerceIn(-1f, 1f)
                }
                existing.lastYLevel = yLevel
                existing.lastXBipolar = xBipolar
            } else {
                // Glissando Mode: slide freely across keys with 4dp hysteresis
                val rawPitch = hitTestPianoKey(
                    pos = Offset(px, py),
                    whiteKeys = latestWhiteKeys,
                    blackKeys = latestBlackKeys,
                    widthPx = rowW,
                    heightPx = rowH,
                    edgeSlopPx = latestEdgeSlopPx
                )
                val candidatePitch = rawPitch?.let { resolveCb(it) }
                val oldPitch = existing.pitch
                val newPitch = if (candidatePitch != null && candidatePitch != oldPitch) {
                    val oldGeom = latestBlackKeys.firstOrNull { resolveCb(it.pitch) == oldPitch }
                        ?: latestWhiteKeys.firstOrNull { resolveCb(it.pitch) == oldPitch }
                    val stillInsideHysteresis = oldGeom != null &&
                        px >= oldGeom.rect.left - hysteresisPx &&
                        px <= oldGeom.rect.right + hysteresisPx &&
                        (!oldGeom.isBlack || py <= oldGeom.rect.bottom + hysteresisPx)
                    if (stillInsideHysteresis && (oldGeom?.isBlack == true || latestBlackKeys.none { it.hitRect.contains(Offset(px, py)) })) {
                        oldPitch
                    } else {
                        candidatePitch
                    }
                } else {
                    candidatePitch
                }
                if (newPitch != oldPitch) {
                    releaseLocal(oldPitch)
                    if (newPitch != null) {
                        existing.pitch = newPitch
                        existing.anchorX = px
                        existing.anchorY = py
                        pressLocal(newPitch)
                    } else {
                        nativePointerStates.remove(pid)
                    }
                }
            }
        }

        if (nativePointerStates.isNotEmpty()) {
            var staleIds: MutableList<Int>? = null
            for (trackedPid in nativePointerStates.keys) {
                if (trackedPid !in presentNativeIds) {
                    if (staleIds == null) staleIds = ArrayList(2)
                    staleIds.add(trackedPid)
                }
            }
            if (staleIds != null) {
                for (sid in staleIds) {
                    nativePointerStates.remove(sid)?.let { releaseLocal(it.pitch) }
                }
            }
        }

        // Only if ACTION_UP leaves zero pointers, guarantee clean zero state
        if (action == MotionEvent.ACTION_UP && nativePointerStates.isNotEmpty()) {
            releaseAllLocal()
            return
        }

        if (atMode) {
            dispatchExpressionFromPointers(force = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || nativePointerStates.isEmpty()))
        }
    }

    val latestHandleMotion by rememberUpdatedState(::handleMotionEvent)
    val latestReleaseAll by rememberUpdatedState(::releaseAllLocal)

    Box(
        modifier = modifier
            .clip(StudioRoundedShape(12.dp))
            .background(Color(0xFF0E0F12))
            .onSizeChanged { newSize -> rowSizePx = newSize }
    ) {
        // Transparent native Android View touch surface:
        // 1) Calls parent.requestDisallowInterceptTouchEvent(true) on ACTION_DOWN / ACTION_POINTER_DOWN
        //    so ancestor Compose/AndroidView gesture detectors & system edge-swipes cannot hijack chord touches;
        // 2) Reconciles raw Android MotionEvent pointer IDs directly without Compose pointerInput coroutine suspension;
        // 3) Clears all stuck notes on ACTION_CANCEL or window focus loss.
        AndroidView(
            factory = { ctx ->
                object : View(ctx) {
                    init {
                        isClickable = false
                        isFocusable = false
                    }

                    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        latestHandleMotion(event)
                        return true
                    }

                    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                        super.onWindowFocusChanged(hasWindowFocus)
                        if (!hasWindowFocus) {
                            latestReleaseAll()
                        }
                    }

                    override fun onDetachedFromWindow() {
                        super.onDetachedFromWindow()
                        latestReleaseAll()
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )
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

                    val wkAtLevel = if (aftertouchEnabled && aftertouchYEnabled && isPressed) (activeAftertouchLevels[wk.pitch] ?: 0f) else 0f
                    if (wkAtLevel > 0.02f) {
                        val barH = (keySize.height * wkAtLevel.coerceIn(0f, 1f)).coerceAtLeast(3.dp.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.25f + 0.35f * wkAtLevel),
                                    accent.copy(alpha = 0.85f)
                                ),
                                startY = keySize.height - barH,
                                endY = keySize.height
                            ),
                            topLeft = Offset(topLeft.x, keySize.height - barH),
                            size = Size(keySize.width, barH),
                            cornerRadius = corner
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

                    val bkAtLevel = if (aftertouchEnabled && aftertouchYEnabled && isPressed) (activeAftertouchLevels[bk.pitch] ?: 0f) else 0f
                    if (bkAtLevel > 0.02f) {
                        val barH = (keySize.height * bkAtLevel.coerceIn(0f, 1f)).coerceAtLeast(3.dp.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.30f + 0.40f * bkAtLevel),
                                    accent.copy(alpha = 0.90f)
                                ),
                                startY = keySize.height - barH,
                                endY = keySize.height
                            ),
                            topLeft = Offset(topLeft.x, keySize.height - barH),
                            size = Size(keySize.width, barH),
                            cornerRadius = corner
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
                        val isA0 = (wk.pitch == PIANO_88_MIN_MIDI)
                        val isRoot = scaleHighlight && ((wk.pitch % 12) == scaleRoot)
                        val isPressed = allActiveNotes.contains(wk.pitch)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                            Text(
                                text = if (isC || isA0) formatMidiNoteName(wk.pitch) else NOTE_NAMES_SHORT[wk.pitch % 12],
                                color = when {
                                    isPressed -> Color.White
                                    isRoot || isC || isA0 -> Color(0xFF14161D)
                                    else -> Color(0xFF6B707F)
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = if (isC || isRoot || isA0) 9.5.sp else 7.5.sp,
                                fontWeight = if (isC || isRoot || isA0) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(bottom = if (scaleHighlight) 9.dp else 5.dp)
                            )
                        }
                    }
                }
            }
    }
}
