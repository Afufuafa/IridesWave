package com.irideswave.app.ui.components

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.computeContrastingOnAccent
import com.irideswave.app.ui.theme.scaledRadius
import com.irideswave.model.AnimationSpeed
import com.irideswave.model.ClipArrangementOps
import com.irideswave.model.ClipEnvelopeLane
import com.irideswave.model.ChordHarmonyEngine
import com.irideswave.model.ChordSuggestion
import com.irideswave.model.DetectedChord
import com.irideswave.model.DeviceParamLane
import com.irideswave.model.MixPoint
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.EnvelopePoint
import com.irideswave.model.GhostNoteItem
import com.irideswave.model.GridSnap
import com.irideswave.model.MidiClipModel
import com.irideswave.model.MidiNoteIdGenerator
import com.irideswave.model.MidiNoteModel
import com.irideswave.model.MidiNoteQuantizer
import com.irideswave.model.PlayheadFollowGuard
import com.irideswave.model.PlayheadFollowMode
import com.irideswave.model.QuantizeGrid
import com.irideswave.model.QuantizeOptions
import com.irideswave.model.ScaleType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

private enum class PianoRollMode {
    HAND,       // 1-finger or 2-finger drag = Smooth H/V Pan (never selects/edits notes)
    EDIT,       // 1-finger drag empty = Marquee Box Select; drag note = Move/Resize; 2-finger = Pan
    PENCIL,     // 1-finger drag = Draw note length; tap note = Delete; 2-finger = Pan
    VELOCITY,   // Edit base, vertical drag on note edits Velocity/Loudness (locks pitch!); 2-finger = Pan
    ENVELOPE    // Automation Envelope overlay above notes (Control Points or Freehand Draw!)
}

private enum class EnvelopeSubMode {
    POINTS,
    DRAW
}

private enum class PianoFoldMode {
    ALL,
    SCALE,
    USED_NOTES
}

private val BLACK_PITCH_CLASSES = setOf(1, 3, 6, 8, 10)
private val PITCH_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private fun isBlackPitch(pitch: Int): Boolean = (pitch % 12) in BLACK_PITCH_CLASSES
private fun pitchLabel(pitch: Int): String = "${PITCH_NAMES[pitch % 12]}${(pitch / 12) - 1}"

/**
 * Infinite-Timeline Desktop Piano Roll Editor:
 *  - Ableton Live-style Left Clip Inspector (Scale, Local Time Signature, Gain dB, Transpose, Legato, ÷2/×2, Loop).
 *  - Subtle Scale Highlighting: tints ONLY the root/base edge of the left piano keys with clip color
 *    (stronger on tonic, lighter on other scale notes); right note grid remains completely clean!
 *  - Envelope / Automation Mode: draws selectable parameter automation curves directly over the notes,
 *    with Breakpoint Nodes & Freehand Draw sub-modes!
 *  - Wider H/V Zoom Sliders with clickable - / + fine-step buttons.
 *  - Zero-Latency Left Piano Key Labels (0ms press audition) & 2-finger pan in all modes.
 */
@Composable
fun PianoRollEditor(
    activeTrackIndex: Int,
    clip: MidiClipModel?,
    sameTrackOtherClips: List<MidiClipModel>,
    trackColorHex: Long,
    ghostNotesSongTimeline: List<GhostNoteItem>,
    playheadBeat: Double = 0.0,
    playheadBeatProvider: () -> Double = { playheadBeat },
    onSeekBeat: (Double) -> Unit = {},
    isVocalTrack: Boolean = false,
    showVocalWaveform: Boolean = true,
    onToggleShowVocalWaveform: (Boolean) -> Unit = {},
    vocalWaveformPeaks: List<Float> = emptyList(),
    onOpenChordGenerator: () -> Unit = {},
    isPlaying: Boolean = false,
    playheadFollowMode: PlayheadFollowMode = PlayheadFollowMode.PAGE_TURN,
    smoothReturnAndLoopScrollAnimation: Boolean = true,
    defaultGridSnap: GridSnap,
    noteSnapEnabled: Boolean,
    snapSensitivity: Float,
    velocityLaneHeightDp: Float,
    auditionEnabledDefault: Boolean,
    onSwitchToTrackClip: (trackIndex: Int, clipId: String) -> Unit,
    onUpdateClipMeta: (MidiClipModel) -> Unit,
    onToggleNoteSnap: (Boolean) -> Unit,
    onResizeVelocityLaneDp: (Float) -> Unit,
    onEditGestureStart: () -> Unit,
    onNotesChanged: (List<MidiNoteModel>) -> Unit,
    onAuditionNote: (pitch: Int, velocity: Float) -> Unit,
    onKeyAxisNoteOn: ((pitch: Int, velocity: Float) -> Unit)? = null,
    onKeyAxisNoteOff: ((pitch: Int) -> Unit)? = null,
    onInfoHint: (String) -> Unit = {},
    noteClipboard: List<MidiNoteModel> = emptyList(),
    onUpdateNoteClipboard: ((List<MidiNoteModel>) -> Unit)? = null,
    onAuditionChordDown: ((List<Int>) -> Unit)? = null,
    onAuditionChordUp: ((List<Int>) -> Unit)? = null,
    isMultiTouchSuppressed: () -> Boolean = { false },
    /** Clip-envelope parameters applicable to the current track (contextual; see clipEnvelopeParamsFor). */
    envelopeAllowedParams: List<EnvelopeParamType> = clipIntrinsicEnvelopeParams,
    /** Device parameter choices for the envelope menu (ids dev:<slot>:<paramId>). */
    deviceParamChoices: List<EnvParamChoice> = emptyList(),
    /** Track device-parameter automation lanes (absolute beats) shown in the clip window. */
    deviceLanes: List<DeviceParamLane> = emptyList(),
    /** Commits device-lane points for (slot, paramId) — absolute beats, normalized 0..1. */
    onDeviceLanePoints: (Int, Int, List<MixPoint>) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val isZhUi = s.cancel == "取消" || s.appName.contains("光波")
    val p = LocalStudioPalette.current
    val view = LocalView.current
    val animSpeed = LocalAnimationSpeed.current
    val scope = rememberCoroutineScope()

    if (clip == null) {
        Box(
            modifier = modifier.fillMaxSize().background(Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Text(s.pianoRollNoClip, color = p.textMuted, fontSize = 12.sp)
        }
        return
    }

    val minPitch = 0
    val maxPitch = 127

    var mode by remember { mutableStateOf(PianoRollMode.EDIT) }
    var envSubMode by remember { mutableStateOf(EnvelopeSubMode.POINTS) }
    var selectedEnvParam by remember { mutableStateOf(if (isVocalTrack) EnvelopeParamType.VOCAL_DYNAMICS else EnvelopeParamType.CLIP_GAIN) }
    // When non-null, the envelope editor shows the track's device-parameter lane (slot, paramId) for
    // the current clip window instead of a clip envelope — the same data the arrangement edits.
    var selectedDevice by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var envParamMenuOpen by remember { mutableStateOf(false) }
    var bottomLaneEnvParam by remember { mutableStateOf<EnvelopeParamType?>(null) }
    var bottomLaneMenuOpen by remember { mutableStateOf(false) }
    // Bottom lane can also show a track device-parameter lane (slot, paramId) for the clip window.
    var bottomDevice by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var activeBottomEnvHud by remember { mutableStateOf<Float?>(null) }

    val vocalOnlyEnvParams = remember {
        setOf(
            EnvelopeParamType.VOCAL_DYNAMICS,
            EnvelopeParamType.VOCAL_BREATH,
            EnvelopeParamType.VOCAL_GENDER,
            EnvelopeParamType.VOCAL_TENSION,
            EnvelopeParamType.VOCAL_VIBRATO,
            EnvelopeParamType.VOCAL_VIB_RATE
        )
    }
    LaunchedEffect(activeTrackIndex, isVocalTrack) {
        if (isVocalTrack && selectedEnvParam !in vocalOnlyEnvParams && selectedEnvParam != EnvelopeParamType.PITCH_BEND) {
            selectedEnvParam = EnvelopeParamType.VOCAL_DYNAMICS
        } else if (!isVocalTrack && selectedEnvParam in vocalOnlyEnvParams) {
            selectedEnvParam = EnvelopeParamType.PITCH_BEND
        }
        if (!isVocalTrack && bottomLaneEnvParam in vocalOnlyEnvParams) {
            bottomLaneEnvParam = null
        }
    }
    LaunchedEffect(isVocalTrack, selectedEnvParam, bottomLaneEnvParam, envelopeAllowedParams) {
        val allowed = envelopeAllowedParams + if (isVocalTrack) vocalOnlyEnvParams else emptySet()
        if (selectedEnvParam !in allowed) {
            selectedEnvParam = if (isVocalTrack) EnvelopeParamType.VOCAL_DYNAMICS else EnvelopeParamType.CLIP_GAIN
        }
        if (bottomLaneEnvParam != null && bottomLaneEnvParam !in allowed) {
            bottomLaneEnvParam = null
        }
    }

    fun defaultEnvValue(param: EnvelopeParamType): Float = 0.5f

    fun formatEnvValueLabel(param: EnvelopeParamType, v: Float): String = when (param) {
        EnvelopeParamType.PITCH_BEND -> {
            val st = (v - 0.5f) * 24f
            if (st >= 0f) "+%.1f st".format(st) else "%.1f st".format(st)
        }
        EnvelopeParamType.CLIP_GAIN -> "${(v * 200f).toInt()}%"
        EnvelopeParamType.PAN -> {
            val p100 = ((v * 2f - 1f) * 100f).toInt()
            when {
                p100 < -1 -> "L${-p100}"
                p100 > 1 -> "R$p100"
                else -> "C"
            }
        }
        EnvelopeParamType.VOCAL_GENDER -> {
            val g = v * 2f - 1f
            if (g >= 0f) "+%.2f".format(g) else "%.2f".format(g)
        }
        EnvelopeParamType.VOCAL_VIB_RATE -> "%.1f Hz".format(3.5f + v * 4.0f)
        EnvelopeParamType.VOCAL_DYNAMICS -> "${((0.15f + v * 1.50f) * 100f).toInt()}%"
        else -> "${(v * 100).toInt()}%"
    }

    fun shortBottomLaneLabel(param: EnvelopeParamType?): String {
        return when (param) {
            null -> s.velocityLane
            EnvelopeParamType.PITCH_BEND -> if (isZhUi) "弯音" else "PIT"
            EnvelopeParamType.CLIP_GAIN -> if (isZhUi) "增益" else "GAIN"
            EnvelopeParamType.PAN -> if (isZhUi) "声像" else "PAN"
            EnvelopeParamType.FILTER_CUTOFF -> if (isZhUi) "滤波" else "CUT"
            EnvelopeParamType.FILTER_RESO -> if (isZhUi) "共振" else "RES"
            EnvelopeParamType.WAVETABLE_MORPH -> if (isZhUi) "波表" else "MRPH"
            EnvelopeParamType.SEND_DELAY -> if (isZhUi) "延迟" else "DLY"
            EnvelopeParamType.SEND_REVERB -> if (isZhUi) "混响" else "REV"
            EnvelopeParamType.VOCAL_DYNAMICS -> if (isZhUi) "动态" else "DYN"
            EnvelopeParamType.VOCAL_BREATH -> if (isZhUi) "气声" else "BRE"
            EnvelopeParamType.VOCAL_GENDER -> if (isZhUi) "性别" else "GEN"
            EnvelopeParamType.VOCAL_TENSION -> if (isZhUi) "张力" else "TEN"
            EnvelopeParamType.VOCAL_VIBRATO -> if (isZhUi) "颤音" else "VIB"
            EnvelopeParamType.VOCAL_VIB_RATE -> if (isZhUi) "颤频" else "VRT"
        }
    }

    var foldMode by remember { mutableStateOf(PianoFoldMode.ALL) }
    var showClipInspector by remember { mutableStateOf(true) }
    var gridSnap by remember(defaultGridSnap) { mutableStateOf(defaultGridSnap) }
    var showQuantizeDialog by remember { mutableStateOf(false) }
    var quantizeOptions by remember { mutableStateOf(QuantizeOptions()) }
    var audition by remember(auditionEnabledDefault) { mutableStateOf(auditionEnabledDefault) }
    var showGhostNotes by remember { mutableStateOf(true) }
    var selectedNoteIds by remember(clip.id) { mutableStateOf<Set<Long>>(emptySet()) }
    var pressedAxisPitch by remember { mutableStateOf<Int?>(null) }
    var lastCreatedNoteDurationBeats by remember(clip.id) {
        mutableDoubleStateOf(gridSnap.beats.coerceAtLeast(0.25))
    }
    var localNoteClipboard by remember { mutableStateOf<List<MidiNoteModel>>(emptyList()) }
    val activeClipboard = if (onUpdateNoteClipboard != null) noteClipboard else localNoteClipboard

    var beatWidthDp by remember { mutableFloatStateOf(72f) }

    // Real-time Chord Detection (polled gently at ~120ms while playing so 60Hz playhead never recomposes PianoRoll!)
    var polledPlayheadPitches by remember(clip.id) { mutableStateOf<Set<Int>>(emptySet()) }
    LaunchedEffect(isPlaying, clip.id, clip.notes, clip.startBeat, clip.lengthBeats, clip.loopLengthBeats) {
        if (!isPlaying) {
            polledPlayheadPitches = emptySet()
            return@LaunchedEffect
        }
        while (true) {
            val nextPitches = ChordHarmonyEngine.activePitchesInClipAtBeat(clip, playheadBeatProvider()).toSet()
            if (nextPitches != polledPlayheadPitches) {
                polledPlayheadPitches = nextPitches
            }
            delay(120L)
        }
    }
    val livePlayingPitches = remember(clip.notes, polledPlayheadPitches, selectedNoteIds) {
        if (polledPlayheadPitches.isNotEmpty()) {
            polledPlayheadPitches
        } else if (selectedNoteIds.isNotEmpty()) {
            clip.notes.filter { it.id in selectedNoteIds }.map { it.pitch }.toSet()
        } else {
            emptySet()
        }
    }
    val liveDetectedChord = remember(livePlayingPitches, clip.scaleEnabled, clip.scaleRoot, clip.scaleType) {
        ChordHarmonyEngine.detectChord(
            pitches = livePlayingPitches,
            scaleEnabled = clip.scaleEnabled,
            scaleRoot = clip.scaleRoot,
            scaleType = clip.scaleType
        )
    }
    var lastDetectedChord by remember(clip.id) { mutableStateOf<DetectedChord?>(null) }
    LaunchedEffect(liveDetectedChord) {
        if (liveDetectedChord != null) lastDetectedChord = liveDetectedChord
    }
    val chordSuggestions = remember(liveDetectedChord, lastDetectedChord, clip.scaleEnabled, clip.scaleRoot, clip.scaleType) {
        ChordHarmonyEngine.predictNextChords(
            currentChord = liveDetectedChord ?: lastDetectedChord,
            scaleEnabled = clip.scaleEnabled,
            scaleRoot = clip.scaleRoot,
            scaleType = clip.scaleType
        )
    }
    var rowHeightDpFloat by remember { mutableFloatStateOf(19f) }

    // Clip-local meter drives local grid bars & ruler!
    val clipBeatsPerBar = clip.clipBeatsPerBar
    val clipBeatStep = (4.0 / clip.timeSigDenominator.coerceIn(2, 16)).coerceAtLeast(0.25)

    // Dynamic visible pitch list driven by Fold Mode (ALL / SCALE / USED_NOTES)
    // Scale fold NEVER hides pitches that already have notes in the clip!
    val visiblePitches = remember(foldMode, clip.scaleRoot, clip.scaleType, clip.notes, sameTrackOtherClips) {
        when (foldMode) {
            PianoFoldMode.ALL -> (maxPitch downTo minPitch).toList()
            PianoFoldMode.SCALE -> {
                val existingPitches = clip.notes.map { it.pitch }.toSet()
                (maxPitch downTo minPitch)
                    .filter { it in existingPitches || clip.scaleType.containsPitch(it, clip.scaleRoot) }
                    .ifEmpty { (maxPitch downTo minPitch).toList() }
            }
            PianoFoldMode.USED_NOTES -> {
                val used = clip.notes.map { it.pitch }.toMutableSet()
                if (used.isEmpty()) {
                    sameTrackOtherClips.forEach { oc -> oc.notes.forEach { used.add(it.pitch) } }
                }
                if (used.isEmpty()) (72 downTo 48).toList()
                else used.filter { it in minPitch..maxPitch }.sortedDescending()
            }
        }
    }
    val pitchToRow = remember(visiblePitches) {
        visiblePitches.withIndex().associate { (rowIdx, pitch) -> pitch to rowIdx }
    }
    val numRows = visiblePitches.size.coerceAtLeast(1)

    val rowHeightDp = rowHeightDpFloat.dp
    val keyAxisWidth = if (foldMode == PianoFoldMode.ALL) 48.dp else 54.dp
    val rulerHeight = 28.dp
    var draggingVelHeightDp by remember { mutableStateOf<Float?>(null) }
    val safeVelHeightDp = (draggingVelHeightDp ?: velocityLaneHeightDp).coerceIn(0f, 180f)

    // Infinite Song-Timeline Expansion (decoupled from playheadBeat to avoid 60Hz recomposition!)
    val contentMaxBeat = remember(clip, sameTrackOtherClips, ghostNotesSongTimeline) {
        val cEnd = clip.startBeat + clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats)
        val oEnd = sameTrackOtherClips.maxOfOrNull { it.endBeat } ?: 0.0
        val gEnd = ghostNotesSongTimeline.maxOfOrNull { it.startBeat + it.durationBeats } ?: 0.0
        maxOf(cEnd, oEnd, gEnd)
    }
    var extraBars by remember { mutableIntStateOf(16) }
    val minBars = ceil(contentMaxBeat / clipBeatsPerBar).toInt() + 12
    val visibleBars = max(extraBars, minBars).coerceAtLeast(24)
    val totalSongBeats = visibleBars * clipBeatsPerBar

    val density = LocalDensity.current
    val beatPx = with(density) { beatWidthDp.dp.toPx() }
    val rowPx = with(density) { rowHeightDp.toPx() }
    val gridWidthDp = (totalSongBeats * beatWidthDp).dp
    val gridHeightDp = rowHeightDp * numRows

    val horizontalScroll = rememberScrollState()
    val verticalScroll = rememberScrollState()
    var gridViewportWidthPx by remember { mutableIntStateOf(0) }
    var suppressNextAutoScrollClipId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(horizontalScroll.value, horizontalScroll.maxValue, visibleBars) {
        if (horizontalScroll.maxValue > 0 && horizontalScroll.value >= horizontalScroll.maxValue - 260) {
            extraBars = visibleBars + 16
        }
    }

    val playheadFollowGuard = remember { PlayheadFollowGuard(gracePeriodMs = 2000L) }
    var isProgrammaticPianoScroll by remember { mutableStateOf(false) }
    var isPianoPointerDragging by remember { mutableStateOf(false) }
    var isPianoFlingOrScroll by remember { mutableStateOf(false) }
    var isPianoTwoFingerPanning by remember { mutableStateOf(false) }
    var isScrubbingPlayhead by remember { mutableStateOf(false) }

    LaunchedEffect(horizontalScroll.interactionSource) {
        horizontalScroll.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> isPianoPointerDragging = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> isPianoPointerDragging = false
            }
        }
    }

    LaunchedEffect(horizontalScroll) {
        snapshotFlow { horizontalScroll.isScrollInProgress }.collect { inProgress ->
            if (!isProgrammaticPianoScroll) {
                isPianoFlingOrScroll = inProgress
            }
        }
    }

    val isUserPianoScrolling = isPianoPointerDragging || isPianoFlingOrScroll || isPianoTwoFingerPanning || isScrubbingPlayhead
    var hadPianoUserScroll by remember { mutableStateOf(false) }
    LaunchedEffect(isUserPianoScrolling) {
        val now = SystemClock.uptimeMillis()
        if (isUserPianoScrolling) {
            hadPianoUserScroll = true
            playheadFollowGuard.onUserScrollActive(now)
        } else if (hadPianoUserScroll) {
            playheadFollowGuard.onUserScrollEnded(now)
        }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) playheadFollowGuard.onPlaybackStopped()
    }

    val latestPlayheadProvider by rememberUpdatedState(playheadBeatProvider)
    val latestSmoothLoopAnim by rememberUpdatedState(smoothReturnAndLoopScrollAnimation)
    val latestAnimSpeedPiano by rememberUpdatedState(animSpeed)
    var isSmoothAnimatingPianoScroll by remember { mutableStateOf(false) }
    var smoothPianoScrollJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(isUserPianoScrolling) {
        if (isUserPianoScrolling) smoothPianoScrollJob?.cancel()
    }
    LaunchedEffect(isPlaying, playheadFollowMode, beatPx, gridViewportWidthPx) {
        if (!isPlaying || playheadFollowMode == PlayheadFollowMode.OFF) return@LaunchedEffect
        var prevBeat = Double.NaN
        while (true) {
            withFrameNanos {
                val beatNow = latestPlayheadProvider()
                if (isSmoothAnimatingPianoScroll) {
                    prevBeat = beatNow
                    return@withFrameNanos
                }
                val wrappedBack = !prevBeat.isNaN() && beatNow < prevBeat - 0.25
                prevBeat = beatNow
                val target = playheadFollowGuard.computeTargetScrollPx(
                    isPlaying = true,
                    mode = playheadFollowMode,
                    playheadX = (beatNow * beatPx).toFloat(),
                    scrollX = horizontalScroll.value.toFloat(),
                    viewportWidth = gridViewportWidthPx.toFloat(),
                    maxScroll = horizontalScroll.maxValue,
                    nowMs = SystemClock.uptimeMillis()
                )
                if (target != null && target != horizontalScroll.value) {
                    if (wrappedBack && latestSmoothLoopAnim && latestAnimSpeedPiano != AnimationSpeed.OFF && abs(target - horizontalScroll.value) > 20) {
                        smoothPianoScrollJob?.cancel()
                        smoothPianoScrollJob = scope.launch {
                            isProgrammaticPianoScroll = true
                            isSmoothAnimatingPianoScroll = true
                            try {
                                val durMs = StudioMotion.durationMs(340, latestAnimSpeedPiano).coerceIn(110, 650)
                                horizontalScroll.animateScrollTo(
                                    value = target.coerceIn(0, horizontalScroll.maxValue),
                                    animationSpec = tween(durationMillis = durMs, easing = FastOutSlowInEasing)
                                )
                            } finally {
                                isSmoothAnimatingPianoScroll = false
                                isProgrammaticPianoScroll = false
                            }
                        }
                    } else {
                        isProgrammaticPianoScroll = true
                        try {
                            horizontalScroll.dispatchRawDelta((target - horizontalScroll.value).toFloat())
                        } finally {
                            isProgrammaticPianoScroll = false
                        }
                    }
                }
            }
        }
    }

    // Preserve current viewport scroll when switching clips by tapping translucent notes inside Piano Roll!
    LaunchedEffect(clip.id) {
        if (suppressNextAutoScrollClipId == clip.id) {
            suppressNextAutoScrollClipId = null
            return@LaunchedEffect
        }
        val avgPitch = if (clip.notes.isNotEmpty()) {
            clip.notes.map { it.pitch }.average().toInt().coerceIn(minPitch, maxPitch)
        } else 60
        val nearestRow = pitchToRow[avgPitch]
            ?: visiblePitches.indices.minByOrNull { abs(visiblePitches[it] - avgPitch) }
            ?: (numRows / 2)
        val targetY = ((nearestRow - 5).coerceAtLeast(0) * rowPx).toInt()
        verticalScroll.scrollTo(targetY.coerceIn(0, verticalScroll.maxValue.coerceAtLeast(targetY)))
        val targetX = ((clip.startBeat - 0.5).coerceAtLeast(0.0) * beatPx).toInt()
        horizontalScroll.scrollTo(targetX.coerceAtLeast(0))
    }

    LaunchedEffect(foldMode) {
        val avgPitch = if (clip.notes.isNotEmpty()) {
            clip.notes.map { it.pitch }.average().toInt().coerceIn(minPitch, maxPitch)
        } else 60
        val nearestRow = pitchToRow[avgPitch]
            ?: visiblePitches.indices.minByOrNull { abs(visiblePitches[it] - avgPitch) }
            ?: (numRows / 2)
        val targetY = ((nearestRow - 5).coerceAtLeast(0) * rowPx).toInt()
        verticalScroll.scrollTo(targetY.coerceIn(0, verticalScroll.maxValue.coerceAtLeast(targetY)))
    }

    var showLyricDialog by remember { mutableStateOf(false) }
    var lyricDialogSingleNoteId by remember { mutableStateOf<Long?>(null) }
    var lyricInputText by remember { mutableStateOf("") }
    var noteContextMenuNote by remember { mutableStateOf<MidiNoteModel?>(null) }
    var noteContextMenuAnchorPx by remember { mutableStateOf(Offset.Zero) }
    val lyricPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.LEFT
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
    }
    val keyAxisBoldTypeface = remember {
        android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
    }
    val keyAxisNormalTypeface = remember {
        android.graphics.Typeface.MONOSPACE
    }
    val keyAxisLabelPaint = remember(keyAxisBoldTypeface) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.RIGHT
            typeface = keyAxisBoldTypeface
        }
    }

    // Auto-heal any legacy clip notes that share duplicate or 0L IDs so single-note selection & lyric edits always work!
    LaunchedEffect(clip.id, clip.notes) {
        val unique = MidiNoteIdGenerator.ensureUnique(clip.notes)
        if (unique !== clip.notes) {
            onNotesChanged(unique)
        }
    }

    fun freehandStepBeats(snap: GridSnap): Double = if (snap.beats > 0.0) snap.beats else 0.0625

    fun basePitchAtBeat(notes: List<MidiNoteModel>, relBeat: Double): Float {
        if (notes.isEmpty()) return 60f
        val sorted = notes.sortedBy { it.startBeat }
        // If inside one or more active notes, take the top melody pitch
        var activePitch = -1
        for (n in sorted) {
            if (relBeat >= n.startBeat - 1e-4 && relBeat <= n.startBeat + n.durationBeats + 1e-4) {
                if (n.pitch > activePitch) activePitch = n.pitch
            }
        }
        if (activePitch >= 0) return activePitch.toFloat()
        if (relBeat <= sorted.first().startBeat) return sorted.first().pitch.toFloat()
        if (relBeat >= sorted.last().startBeat + sorted.last().durationBeats) return sorted.last().pitch.toFloat()
        var prev = sorted.first()
        for (n in sorted) {
            if (n.startBeat > relBeat) {
                val prevEnd = prev.startBeat + prev.durationBeats
                val span = (n.startBeat - prevEnd).coerceAtLeast(1e-4)
                val t = ((relBeat - prevEnd) / span).toFloat().coerceIn(0f, 1f)
                return prev.pitch + (n.pitch - prev.pitch) * t
            }
            if (n.startBeat + n.durationBeats >= prev.startBeat + prev.durationBeats) {
                prev = n
            }
        }
        return sorted.last().pitch.toFloat()
    }

    fun pitchFloatToCanvasY(pitchF: Float, pitches: List<Int>, rPx: Float): Float {
        if (pitches.isEmpty()) return 0f
        val topP = pitches.first().toFloat()
        val botP = pitches.last().toFloat()
        if (pitches.size == (topP - botP).toInt() + 1) {
            return (topP - pitchF + 0.5f) * rPx
        }
        val clamped = pitchF.coerceIn(botP, topP)
        var hiIdx = 0
        for (i in pitches.indices) {
            if (pitches[i].toFloat() >= clamped) hiIdx = i else break
        }
        val loIdx = (hiIdx + 1).coerceAtMost(pitches.lastIndex)
        val pHi = pitches[hiIdx].toFloat()
        val pLo = pitches[loIdx].toFloat()
        val frac = if (abs(pHi - pLo) < 1e-4f) 0f else ((pHi - clamped) / (pHi - pLo)).coerceIn(0f, 1f)
        return (hiIdx + frac + 0.5f) * rPx
    }

    fun canvasYToPitchFloat(canvasY: Float, pitches: List<Int>, rPx: Float): Float {
        if (pitches.isEmpty()) return 60f
        val topP = pitches.first().toFloat()
        val botP = pitches.last().toFloat()
        val rowF = (canvasY / rPx) - 0.5f
        if (pitches.size == (topP - botP).toInt() + 1) {
            return (topP - rowF).coerceIn(botP, topP)
        }
        val idx0 = floor(rowF).toInt().coerceIn(0, pitches.lastIndex)
        val idx1 = (idx0 + 1).coerceIn(0, pitches.lastIndex)
        val frac = (rowF - idx0).coerceIn(0f, 1f)
        return pitches[idx0] + (pitches[idx1] - pitches[idx0]) * frac
    }

    fun sampleEnvPointsLinear(pts: List<EnvelopePoint>, relBeat: Double, defaultVal: Float = 0.5f): Float {
        if (pts.isEmpty()) return defaultVal
        if (relBeat < pts.first().beat - 1e-6) return defaultVal
        if (pts.size == 1 || relBeat >= pts.last().beat) return pts.last().value
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (relBeat >= a.beat - 1e-6 && relBeat <= b.beat + 1e-6) {
                if (i < pts.lastIndex && abs(relBeat - b.beat) <= 1e-6 && abs(pts[i + 1].beat - b.beat) <= 1e-6) {
                    continue
                }
                val span = b.beat - a.beat
                if (span <= 1e-6) return b.value
                val t = ((relBeat - a.beat) / span).coerceIn(0.0, 1.0).toFloat()
                return a.value + (b.value - a.value) * t
            }
        }
        return pts.last().value
    }

    fun recordFreehandSegment(
        strokeSamples: MutableMap<Int, Float>,
        fromBeat: Double,
        fromVal: Float,
        toBeat: Double,
        toVal: Float,
        stepBeats: Double,
        maxBeat: Double
    ) {
        val safeStep = stepBeats.coerceAtLeast(0.0625)
        val s0 = round(fromBeat.coerceIn(0.0, maxBeat) / safeStep).toInt()
        val s1 = round(toBeat.coerceIn(0.0, maxBeat) / safeStep).toInt()
        if (s0 == s1) {
            strokeSamples[s1] = toVal.coerceIn(0f, 1f)
        } else {
            val dir = if (s1 > s0) 1 else -1
            val total = abs(s1 - s0).coerceAtLeast(1)
            var s = s0
            while (true) {
                val t = abs(s - s0).toFloat() / total.toFloat()
                val v = (fromVal + (toVal - fromVal) * t).coerceIn(0f, 1f)
                strokeSamples[s] = v
                if (s == s1) break
                s += dir
            }
        }
    }

    fun applyFreehandStrokePreservingPrior(
        pointsSnapshotBeforeGesture: List<EnvelopePoint>,
        strokeSamples: Map<Int, Float>,
        stepBeats: Double,
        maxBeat: Double,
        defaultVal: Float
    ): MutableList<EnvelopePoint> {
        if (strokeSamples.isEmpty()) return pointsSnapshotBeforeGesture.toMutableList()
        val safeStep = stepBeats.coerceAtLeast(0.0625)
        val sortedStroke = strokeSamples.entries.sortedBy { it.key }
        val strokeMinBeat = (sortedStroke.first().key * safeStep).coerceIn(0.0, maxBeat)
        val strokeMaxBeat = (sortedStroke.last().key * safeStep).coerceIn(0.0, maxBeat)

        val result = mutableListOf<EnvelopePoint>()
        val priorPoints = pointsSnapshotBeforeGesture.filter { it.beat < strokeMinBeat - 1e-4 }
        result.addAll(priorPoints)

        if (priorPoints.isNotEmpty()) {
            val hasNearPrior = priorPoints.any { it.beat >= strokeMinBeat - 0.005 && it.beat < strokeMinBeat }
            if (!hasNearPrior && strokeMinBeat > 0.002) {
                val priorVal = sampleEnvPointsLinear(
                    pointsSnapshotBeforeGesture,
                    (strokeMinBeat - 1e-4).coerceAtLeast(0.0),
                    defaultVal
                )
                result.add(EnvelopePoint((strokeMinBeat - 0.002).coerceAtLeast(0.0), priorVal))
            }
        }

        for ((stepIdx, value) in sortedStroke) {
            val b = (stepIdx * safeStep).coerceIn(0.0, maxBeat)
            result.add(EnvelopePoint(b, value.coerceIn(0f, 1f)))
        }

        val afterPoints = pointsSnapshotBeforeGesture.filter { it.beat > strokeMaxBeat + 1e-4 }
        result.addAll(afterPoints)
        result.sortBy { it.beat }
        return result
    }

    val clipColor = Color(trackColorHex)
    val activeEnvPoints = remember(clip.envelopes, selectedEnvParam, selectedDevice, deviceLanes) {
        val dev = selectedDevice
        if (dev != null) {
            deviceLanes.firstOrNull { it.slotIndex == dev.first && it.paramId == dev.second }?.points.orEmpty()
                .filter { it.beat >= clip.startBeat - 1e-6 && it.beat <= clip.endBeat + 1e-6 }
                .map { EnvelopePoint(it.beat - clip.startBeat, it.value) }
        } else clip.envelopes.firstOrNull { it.param == selectedEnvParam }?.points ?: emptyList()
    }

    val latestClip by rememberUpdatedState(clip)
    val latestActiveTrackIdx by rememberUpdatedState(activeTrackIndex)
    val latestOtherClips by rememberUpdatedState(sameTrackOtherClips)
    val latestGhostNotes by rememberUpdatedState(ghostNotesSongTimeline)
    val latestShowGhost by rememberUpdatedState(showGhostNotes)
    val latestVisiblePitches by rememberUpdatedState(visiblePitches)
    val latestPitchToRow by rememberUpdatedState(pitchToRow)
    val latestEnvParam by rememberUpdatedState(selectedEnvParam)
    val latestActiveEnvPoints by rememberUpdatedState(activeEnvPoints)
    val latestEnvSubMode by rememberUpdatedState(envSubMode)
    val notesCallback by rememberUpdatedState(onNotesChanged)
    val clipMetaCallback by rememberUpdatedState(onUpdateClipMeta)
    val editStartCb by rememberUpdatedState(onEditGestureStart)
    val auditionCb by rememberUpdatedState(onAuditionNote)
    val keyAxisNoteOnCb by rememberUpdatedState(onKeyAxisNoteOn)
    val keyAxisNoteOffCb by rememberUpdatedState(onKeyAxisNoteOff)
    val switchTrackClipCb by rememberUpdatedState(onSwitchToTrackClip)
    val currentGridSnap by rememberUpdatedState(gridSnap)
    val currentSnapEnabled by rememberUpdatedState(noteSnapEnabled)
    val currentSnapSensitivity by rememberUpdatedState(snapSensitivity)
    val currentMode by rememberUpdatedState(mode)
    val currentAudition by rememberUpdatedState(audition)
    val currentVelHeight by rememberUpdatedState(safeVelHeightDp)
    val velResizeCb by rememberUpdatedState(onResizeVelocityLaneDp)
    val seekBeatCb by rememberUpdatedState(onSeekBeat)
    val latestBeatPx by rememberUpdatedState(beatPx)
    val latestTotalSongBeats by rememberUpdatedState(totalSongBeats)
    val latestClipboard by rememberUpdatedState(activeClipboard)
    val latestUpdateClipboardCb by rememberUpdatedState(onUpdateNoteClipboard)
    val latestInfoHintCb by rememberUpdatedState(onInfoHint)
    val multiTouchSuppressedCb by rememberUpdatedState(isMultiTouchSuppressed)

    var drawingNoteRel by remember { mutableStateOf<MidiNoteModel?>(null) }
    var marqueeRect by remember { mutableStateOf<Rect?>(null) }
    var activeVelocityHud by remember { mutableStateOf<Pair<Offset, Float>?>(null) }
    var activeEnvHud by remember { mutableStateOf<Float?>(null) }
    var lastEnvMultiTouchEndMs by remember(clip.id) { mutableLongStateOf(0L) }

    fun saveClipboard(notes: List<MidiNoteModel>) {
        val cb = latestUpdateClipboardCb
        if (cb != null) cb(notes) else localNoteClipboard = notes
    }

    fun commitNotesWithAutoExpand(updatedNotes: List<MidiNoteModel>, clipNow: MidiClipModel) {
        val maxNoteEnd = updatedNotes.maxOfOrNull { it.startBeat + it.durationBeats } ?: 0.0
        val barLen = clipNow.clipBeatsPerBar.coerceAtLeast(1.0)
        if (maxNoteEnd > clipNow.lengthBeats + 1e-4 || (clipNow.looping && maxNoteEnd > clipNow.loopLengthBeats + 1e-4)) {
            val expandedBars = ceil(maxNoteEnd / barLen).coerceAtLeast(1.0) * barLen
            val newLength = maxOf(clipNow.lengthBeats, expandedBars).coerceAtMost(512.0)
            val shouldExpandLoop = !clipNow.looping || clipNow.loopLengthBeats >= clipNow.lengthBeats - 1e-4 || maxNoteEnd > clipNow.loopLengthBeats
            val newLoopLen = if (shouldExpandLoop) maxOf(clipNow.loopLengthBeats, newLength) else clipNow.loopLengthBeats
            clipMetaCallback(clipNow.copy(lengthBeats = newLength, loopLengthBeats = newLoopLen, notes = updatedNotes))
        } else {
            notesCallback(updatedNotes)
        }
    }

    fun copySelectedNotes(explicitTarget: MidiNoteModel? = null) {
        val c = latestClip
        val sourceNotes = when {
            explicitTarget != null && (selectedNoteIds.isEmpty() || explicitTarget.id !in selectedNoteIds) -> listOf(explicitTarget)
            selectedNoteIds.isNotEmpty() -> c.notes.filter { it.id in selectedNoteIds }
            explicitTarget != null -> listOf(explicitTarget)
            else -> emptyList()
        }
        if (sourceNotes.isEmpty()) return
        val sorted = sourceNotes.sortedBy { it.startBeat }
        val minStart = sorted.first().startBeat
        val normalized = sorted.map { it.copy(startBeat = (it.startBeat - minStart).coerceAtLeast(0.0)) }
        saveClipboard(normalized)
        latestInfoHintCb(
            if (isZhUi) "已复制 ${normalized.size} 个音符"
            else "Copied ${normalized.size} note${if (normalized.size == 1) "" else "s"}"
        )
    }

    fun cutSelectedNotes(explicitTarget: MidiNoteModel? = null) {
        val c = latestClip
        val sourceNotes = when {
            explicitTarget != null && (selectedNoteIds.isEmpty() || explicitTarget.id !in selectedNoteIds) -> listOf(explicitTarget)
            selectedNoteIds.isNotEmpty() -> c.notes.filter { it.id in selectedNoteIds }
            explicitTarget != null -> listOf(explicitTarget)
            else -> emptyList()
        }
        if (sourceNotes.isEmpty()) return
        val sorted = sourceNotes.sortedBy { it.startBeat }
        val minStart = sorted.first().startBeat
        val normalized = sorted.map { it.copy(startBeat = (it.startBeat - minStart).coerceAtLeast(0.0)) }
        saveClipboard(normalized)
        val cutIds = sourceNotes.map { it.id }.toSet()
        editStartCb()
        notesCallback(c.notes.filterNot { it.id in cutIds })
        selectedNoteIds = selectedNoteIds - cutIds
        latestInfoHintCb(
            if (isZhUi) "已剪切 ${normalized.size} 个音符"
            else "Cut ${normalized.size} note${if (normalized.size == 1) "" else "s"}"
        )
    }

    fun pasteNotesAtPlayhead() {
        val clipBoard = latestClipboard
        if (clipBoard.isEmpty()) return
        val c = latestClip
        val rawLocalBeat = (latestPlayheadProvider() - c.startBeat).coerceAtLeast(0.0)
        val snapStep = currentGridSnap.beats
        val pasteBeat = if (currentSnapEnabled && snapStep > 0.0) {
            (round(rawLocalBeat / snapStep) * snapStep).coerceIn(0.0, 511.9375)
        } else {
            rawLocalBeat.coerceIn(0.0, 511.9375)
        }
        val pasted = clipBoard.map { n ->
            val newStart = (n.startBeat + pasteBeat).coerceAtMost(511.9375)
            val newDur = n.durationBeats.coerceIn(0.0625, (512.0 - newStart).coerceAtLeast(0.0625))
            n.copy(
                id = MidiNoteIdGenerator.next(),
                startBeat = newStart,
                durationBeats = newDur
            )
        }
        editStartCb()
        selectedNoteIds = pasted.map { it.id }.toSet()
        commitNotesWithAutoExpand((c.notes + pasted).sortedBy { it.startBeat }, c)
        latestInfoHintCb(
            if (isZhUi) "已在播放头粘贴 ${pasted.size} 个音符"
            else "Pasted ${pasted.size} note${if (pasted.size == 1) "" else "s"} at playhead"
        )
    }

    fun updateEnvelopePoints(param: EnvelopeParamType, nextPoints: List<EnvelopePoint>, devOverride: Pair<Int, Int>? = selectedDevice) {
        val c = latestClip
        val sorted = nextPoints.sortedBy { it.beat }
        val dev = devOverride
        if (dev != null) {
            onDeviceLanePoints(dev.first, dev.second, sorted.map { MixPoint(c.startBeat + it.beat, it.value.coerceIn(0f, 1f)) })
            return
        }
        val others = c.envelopes.filterNot { it.param == param }
        val nextEnvs = if (sorted.isEmpty()) others else others + ClipEnvelopeLane(param, sorted)
        clipMetaCallback(c.copy(envelopes = nextEnvs))
    }

    fun snapRelBeat(rawRel: Double, maxVal: Double): Double {
        return ClipArrangementOps.magneticSnap(
            rawBeat = rawRel,
            gridBeats = currentGridSnap.beats,
            snapEnabled = currentSnapEnabled,
            sensitivity = currentSnapSensitivity,
            minBeat = 0.0
        ).coerceIn(0.0, maxVal.coerceAtLeast(0.0))
    }

    fun snapDuration(rawDur: Double, maxDur: Double): Double {
        val minDur = if (currentSnapEnabled && currentGridSnap.beats > 0.0) currentGridSnap.beats else 0.0625
        return ClipArrangementOps.magneticSnap(
            rawBeat = rawDur,
            gridBeats = currentGridSnap.beats,
            snapEnabled = currentSnapEnabled,
            sensitivity = currentSnapSensitivity,
            minBeat = minDur
        ).coerceIn(0.0625, maxDur.coerceAtLeast(0.0625))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        val toolbarWidth = maxWidth
        val isCompactNarrow = toolbarWidth < 560.dp
        val expandGridSnap = toolbarWidth >= 740.dp
        val expandFold = toolbarWidth >= 590.dp
        val expandEditActions = toolbarWidth >= 500.dp
        val expandZoomView = toolbarWidth >= 420.dp
        val compactLabelStyle = remember {
            TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        }
        LaunchedEffect(isCompactNarrow) {
            if (isCompactNarrow) showClipInspector = false
        }
        var snapMenuOpen by remember { mutableStateOf(false) }
        var foldMenuOpen by remember { mutableStateOf(false) }
        var editActionsMenuOpen by remember { mutableStateOf(false) }
        var zoomViewMenuOpen by remember { mutableStateOf(false) }
        LaunchedEffect(expandGridSnap) { if (expandGridSnap) snapMenuOpen = false }
        LaunchedEffect(expandFold) { if (expandFold) foldMenuOpen = false }
        LaunchedEffect(expandEditActions) { if (expandEditActions) editActionsMenuOpen = false }
        LaunchedEffect(expandZoomView) { if (expandZoomView) zoomViewMenuOpen = false }
        Column(modifier = Modifier.fillMaxSize()) {
        // ================= TOP TOOLBAR: INSPECTOR · 5 MODES · SNAP · FOLD · EDIT · ZOOM =================
        val toolbarScroll = rememberScrollState()
        val singleSelNote = remember(clip.notes, selectedNoteIds) {
            if (selectedNoteIds.size == 1) clip.notes.firstOrNull { it.id in selectedNoteIds } else null
        }
        val hasNoteSelection = selectedNoteIds.isNotEmpty()
        val hasNoteClipboard = activeClipboard.isNotEmpty()
        val canDeleteSelected = selectedNoteIds.isNotEmpty() && mode != PianoRollMode.ENVELOPE && mode != PianoRollMode.HAND
        val openLyricDialog: () -> Unit = {
            val sortedNotes = clip.notes.sortedBy { it.startBeat }
            val selSorted = if (selectedNoteIds.isNotEmpty()) {
                sortedNotes.filter { it.id in selectedNoteIds }
            } else sortedNotes
            lyricDialogSingleNoteId = if (selSorted.size == 1) selSorted.first().id else null
            lyricInputText = when {
                selSorted.size == 1 -> selSorted.first().lyric
                selSorted.any { it.lyric.isNotBlank() } -> selSorted.joinToString(" ") { it.lyric.ifBlank { if (isVocalTrack) "a" else "-" } }
                else -> ""
            }
            showLyricDialog = true
        }
        val fitPianoRollView: () -> Unit = {
            beatWidthDp = 72f
            rowHeightDpFloat = if (foldMode == PianoFoldMode.ALL) 19f else 26f
            scope.launch {
                horizontalScroll.scrollTo(((clip.startBeat - 0.5).coerceAtLeast(0.0) * beatPx).toInt())
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .background(p.bgPanel)
                .horizontalEdgeFade(toolbarScroll)
                .horizontalScroll(toolbarScroll)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // 1. Clip Inspector Toggle + 5-Mode Pill Switcher (always visible)
            IconToolButton(
                active = showClipInspector,
                activeColor = p.accentPrimary.copy(alpha = 0.24f),
                activeContentColor = p.accentPrimary,
                width = 26.dp,
                height = 24.dp,
                cornerRadius = 12.dp,
                onClick = { showClipInspector = !showClipInspector; onInfoHint(s.clipInspectorTitle) }
            ) { fg ->
                Icon(Icons.Default.Tune, contentDescription = s.clipInspectorTitle, tint = fg, modifier = Modifier.size(14.dp))
            }

            // 5-Mode Pill Switcher: Hand / Edit / Pencil / Velocity / Envelope!
            Row(
                modifier = Modifier
                    .height(26.dp)
                    .clip(StudioRoundedShape(13.dp))
                    .background(p.bgSurface)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconToolButton(
                    active = mode == PianoRollMode.HAND,
                    activeColor = p.accentPrimary,
                    width = 25.dp,
                    height = 22.dp,
                    cornerRadius = 11.dp,
                    onClick = { mode = PianoRollMode.HAND; onInfoHint(s.modeHand) }
                ) { fg ->
                    Icon(Icons.Default.PanTool, contentDescription = s.modeHand, tint = fg, modifier = Modifier.size(13.dp))
                }
                IconToolButton(
                    active = mode == PianoRollMode.EDIT,
                    activeColor = p.accentPrimary,
                    width = 25.dp,
                    height = 22.dp,
                    cornerRadius = 11.dp,
                    onClick = { mode = PianoRollMode.EDIT; onInfoHint(s.modeEdit) }
                ) { fg ->
                    Icon(Icons.Default.NearMe, contentDescription = s.modeEdit, tint = fg, modifier = Modifier.size(13.dp))
                }
                IconToolButton(
                    active = mode == PianoRollMode.PENCIL,
                    activeColor = p.accentSecondary,
                    width = 25.dp,
                    height = 22.dp,
                    cornerRadius = 11.dp,
                    onClick = { mode = PianoRollMode.PENCIL; onInfoHint(s.modePencil) }
                ) { fg ->
                    Icon(Icons.Default.Edit, contentDescription = s.modePencil, tint = fg, modifier = Modifier.size(13.dp))
                }
                IconToolButton(
                    active = mode == PianoRollMode.VELOCITY,
                    activeColor = p.accentAmber,
                    width = 25.dp,
                    height = 22.dp,
                    cornerRadius = 11.dp,
                    onClick = { mode = PianoRollMode.VELOCITY; onInfoHint(s.velocityLane) }
                ) { fg ->
                    Icon(Icons.Default.Equalizer, contentDescription = s.velocityLane, tint = fg, modifier = Modifier.size(13.dp))
                }
                IconToolButton(
                    active = mode == PianoRollMode.ENVELOPE,
                    activeColor = p.accentPlay,
                    width = 25.dp,
                    height = 22.dp,
                    cornerRadius = 11.dp,
                    onClick = { mode = PianoRollMode.ENVELOPE; onInfoHint(s.modeEnvelope) }
                ) { fg ->
                    Icon(Icons.Default.ShowChart, contentDescription = s.modeEnvelope, tint = fg, modifier = Modifier.size(14.dp))
                }
            }

            // 2. Note grid snap group — expanded when >= 740dp, compact dropdown when narrow
            if (expandGridSnap) {
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgSurface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconToolButton(
                        active = noteSnapEnabled && gridSnap != GridSnap.FREE,
                        activeColor = p.accentAmber,
                        width = 23.dp,
                        height = 22.dp,
                        cornerRadius = 11.dp,
                        onClick = { onToggleNoteSnap(!noteSnapEnabled) }
                    ) { fg ->
                        Icon(Icons.Default.GridOn, contentDescription = s.toolbarGridSnapMenu, tint = fg, modifier = Modifier.size(12.dp))
                    }
                    GridSnap.entries.forEach { snap ->
                        val active = gridSnap == snap
                        Box(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(11.dp))
                                .background(
                                    when {
                                        active && snap == GridSnap.FREE -> p.accentPrimary
                                        active && noteSnapEnabled -> p.accentAmber
                                        active -> p.bgElevated
                                        else -> Color.Transparent
                                    }
                                )
                                .clickable {
                                    gridSnap = snap
                                    if (snap != GridSnap.FREE && !noteSnapEnabled) onToggleNoteSnap(true)
                                }
                                .padding(horizontal = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = snap.label,
                                color = when {
                                    active && (snap == GridSnap.FREE || noteSnapEnabled) -> p.onAccent
                                    active -> p.textPrimary
                                    else -> p.textSecondary
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                style = compactLabelStyle
                            )
                        }
                    }
                }
            } else {
                val snapActive = noteSnapEnabled && gridSnap != GridSnap.FREE
                val snapBg = if (snapActive) p.accentAmber.copy(alpha = 0.20f) else p.bgSurface
                val snapFg = if (snapActive) p.accentAmber else p.textSecondary
                val snapBorder = if (snapActive) p.accentAmber.copy(alpha = 0.55f) else p.borderHairline
                Box {
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(snapBg)
                            .border(0.6.dp, snapBorder, StudioRoundedShape(StudioTokens.RadiusSm))
                            .clickable { snapMenuOpen = true }
                            .padding(start = 6.dp, end = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            Icons.Default.GridOn,
                            contentDescription = s.toolbarGridSnapMenu,
                            tint = snapFg,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = gridSnap.label,
                            color = if (snapActive) p.accentAmber else p.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            style = compactLabelStyle
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = snapFg,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    StudioDropdownMenu(
                        expanded = snapMenuOpen,
                        onDismissRequest = { snapMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (noteSnapEnabled) {
                                        "${s.toolbarGridSnapMenu}: ${if (isZhUi) "已开启" else "On"}"
                                    } else {
                                        "${s.toolbarGridSnapMenu}: ${if (isZhUi) "已关闭" else "Off"}"
                                    },
                                    color = if (noteSnapEnabled) p.accentAmber else p.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = compactLabelStyle
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.GridOn,
                                    contentDescription = null,
                                    tint = if (noteSnapEnabled) p.accentAmber else p.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            trailingIcon = if (noteSnapEnabled) {
                                { Icon(Icons.Default.Check, null, tint = p.accentAmber, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = { onToggleNoteSnap(!noteSnapEnabled) }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        GridSnap.entries.forEach { snap ->
                            val active = gridSnap == snap
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = snap.label,
                                        color = if (active) {
                                            if (snap == GridSnap.FREE) p.accentPrimary else p.accentAmber
                                        } else p.textPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        style = compactLabelStyle
                                    )
                                },
                                trailingIcon = if (active) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            tint = if (snap == GridSnap.FREE) p.accentPrimary else p.accentAmber,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    gridSnap = snap
                                    if (snap != GridSnap.FREE && !noteSnapEnabled) onToggleNoteSnap(true)
                                    snapMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // 3. Key fold switcher (All / Scale / Notes) — expanded >= 590dp, compact dropdown < 590dp
            val foldEntries = listOf(
                PianoFoldMode.ALL to s.foldAll,
                PianoFoldMode.SCALE to s.foldScale,
                PianoFoldMode.USED_NOTES to s.foldNotes
            )
            if (expandFold) {
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgSurface)
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    foldEntries.forEach { (fm, label) ->
                        val active = foldMode == fm
                        Box(
                            modifier = Modifier
                                .height(22.dp)
                                .clip(StudioRoundedShape(11.dp))
                                .background(if (active) p.accentSecondary else Color.Transparent)
                                .clickable {
                                    foldMode = fm
                                    onInfoHint(label)
                                    if (fm == PianoFoldMode.SCALE && !clip.scaleEnabled) {
                                        clipMetaCallback(clip.copy(scaleEnabled = true))
                                    }
                                }
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) p.onAccent else p.textSecondary,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                style = compactLabelStyle
                            )
                        }
                    }
                }
            } else {
                val currentFoldLabel = foldEntries.firstOrNull { it.first == foldMode }?.second ?: s.foldAll
                val foldActive = foldMode != PianoFoldMode.ALL
                val foldBg = if (foldActive) p.accentSecondary.copy(alpha = 0.20f) else p.bgSurface
                val foldFg = if (foldActive) p.accentSecondary else p.textSecondary
                val foldBorder = if (foldActive) p.accentSecondary.copy(alpha = 0.55f) else p.borderHairline
                Box {
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(foldBg)
                            .border(0.6.dp, foldBorder, StudioRoundedShape(StudioTokens.RadiusSm))
                            .clickable { foldMenuOpen = true }
                            .padding(start = 6.dp, end = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            Icons.Default.UnfoldLess,
                            contentDescription = currentFoldLabel,
                            tint = foldFg,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = currentFoldLabel,
                            color = if (foldActive) p.accentSecondary else p.textPrimary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            style = compactLabelStyle
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = foldFg,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    StudioDropdownMenu(
                        expanded = foldMenuOpen,
                        onDismissRequest = { foldMenuOpen = false }
                    ) {
                        foldEntries.forEach { (fm, label) ->
                            val active = foldMode == fm
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = label,
                                        color = if (active) p.accentSecondary else p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        style = compactLabelStyle
                                    )
                                },
                                trailingIcon = if (active) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentSecondary, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = {
                                    foldMode = fm
                                    onInfoHint(label)
                                    if (fm == PianoFoldMode.SCALE && !clip.scaleEnabled) {
                                        clipMetaCallback(clip.copy(scaleEnabled = true))
                                    }
                                    foldMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }

            // 4. Edit & Clipboard actions — expanded >= 500dp, merged dropdown < 500dp
            if (expandEditActions) {
                // Unified Morandi Cut / Copy / Paste Compact Capsule
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgSurface)
                        .border(0.6.dp, p.borderHairline, StudioRoundedShape(13.dp))
                        .padding(horizontal = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconToolButton(
                        width = 26.dp,
                        height = 24.dp,
                        cornerRadius = StudioTokens.RadiusSm,
                        onClick = { if (hasNoteSelection) cutSelectedNotes() }
                    ) { fg ->
                        Icon(
                            imageVector = Icons.Default.ContentCut,
                            contentDescription = s.menuCut,
                            tint = if (hasNoteSelection) p.accentPrimary else fg.copy(alpha = 0.35f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    IconToolButton(
                        width = 26.dp,
                        height = 24.dp,
                        cornerRadius = StudioTokens.RadiusSm,
                        onClick = { if (hasNoteSelection) copySelectedNotes() }
                    ) { fg ->
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = s.menuCopy,
                            tint = if (hasNoteSelection) p.accentSecondary else fg.copy(alpha = 0.35f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                    IconToolButton(
                        width = 26.dp,
                        height = 24.dp,
                        cornerRadius = StudioTokens.RadiusSm,
                        onClick = { if (hasNoteClipboard) pasteNotesAtPlayhead() }
                    ) { fg ->
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = s.menuPaste,
                            tint = if (hasNoteClipboard) p.accentPlay else fg.copy(alpha = 0.35f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                // Quantize MIDI Notes Popover Trigger
                IconToolButton(
                    active = false,
                    activeColor = p.accentPrimary.copy(alpha = 0.16f),
                    activeContentColor = p.accentPrimary,
                    width = 24.dp,
                    height = 24.dp,
                    cornerRadius = 12.dp,
                    onClick = { showQuantizeDialog = true }
                ) { _ ->
                    Icon(
                        Icons.Default.Straighten,
                        contentDescription = s.quantizeButton,
                        tint = p.accentPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Ghost Notes Toggle
                IconToolButton(
                    active = showGhostNotes,
                    activeColor = p.accentPrimary.copy(alpha = 0.25f),
                    activeContentColor = p.accentPrimary,
                    width = 24.dp,
                    height = 24.dp,
                    cornerRadius = 12.dp,
                    onClick = { showGhostNotes = !showGhostNotes; onInfoHint(s.ghostNotes) }
                ) { fg ->
                    Icon(Icons.Default.Layers, contentDescription = s.ghostNotes, tint = fg, modifier = Modifier.size(14.dp))
                }

                // OpenUtau Singing Lyric Editor Button — classic "文A" icon
                Box(
                    modifier = Modifier
                        .height(24.dp)
                        .widthIn(min = 26.dp)
                        .clip(StudioRoundedShape(12.dp))
                        .background(p.accentVocal.copy(alpha = 0.18f))
                        .clickable(onClick = openLyricDialog)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val hasNoteLyric = singleSelNote?.lyric?.takeIf { it.isNotBlank() }
                    Text(
                        text = hasNoteLyric ?: "文A",
                        color = p.accentVocal,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        style = compactLabelStyle
                    )
                }

                // Vocal Track: Toggle translucent rendered vocal waveform + F0 pitch contour overlay
                if (isVocalTrack) {
                    Row(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(StudioRoundedShape(12.dp))
                            .background(
                                if (showVocalWaveform) p.accentPlay.copy(alpha = 0.22f)
                                else p.bgSurface
                            )
                            .border(
                                width = 0.6.dp,
                                color = if (showVocalWaveform) p.accentPlay.copy(alpha = 0.55f) else p.borderHairline,
                                shape = StudioRoundedShape(12.dp)
                            )
                            .clickable {
                                onToggleShowVocalWaveform(!showVocalWaveform)
                                onInfoHint(s.pianoRollVocalWavePitch)
                            }
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = s.pianoRollVocalWavePitch,
                            tint = if (showVocalWaveform) p.accentPlay else p.textSecondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = s.pianoRollVocalWavePitch,
                            color = if (showVocalWaveform) p.accentPlay else p.textSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            style = compactLabelStyle
                        )
                    }
                }

                // Chord / Rhythm Generator Pill
                Row(
                    modifier = Modifier
                        .height(24.dp)
                        .clip(StudioRoundedShape(12.dp))
                        .background(p.accentPrimary.copy(alpha = 0.16f))
                        .border(
                            width = 0.6.dp,
                            color = p.accentPrimary.copy(alpha = 0.42f),
                            shape = StudioRoundedShape(12.dp)
                        )
                        .clickable {
                            onOpenChordGenerator()
                            onInfoHint(s.pianoRollChordGenerator)
                        }
                        .padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoFixHigh,
                        contentDescription = s.pianoRollChordGenerator,
                        tint = p.accentPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = s.pianoRollChordGenerator,
                        color = p.accentPrimary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        style = compactLabelStyle
                    )
                }

                IconToolButton(
                    active = audition,
                    activeColor = p.accentPlay.copy(alpha = 0.25f),
                    activeContentColor = p.accentPlay,
                    width = 24.dp,
                    height = 24.dp,
                    cornerRadius = 12.dp,
                    onClick = { audition = !audition }
                ) { fg ->
                    Icon(
                        if (audition) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }

                if (canDeleteSelected) {
                    IconToolButton(
                        width = 24.dp,
                        height = 24.dp,
                        onClick = {
                            editStartCb()
                            notesCallback(clip.notes.filterNot { it.id in selectedNoteIds })
                            selectedNoteIds = emptySet()
                        }
                    ) { _ ->
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(13.dp))
                    }
                }
            } else {
                val editActive = hasNoteSelection || hasNoteClipboard
                val editBg = if (editActive) p.accentPrimary.copy(alpha = 0.16f) else p.bgSurface
                val editFg = if (editActive) p.accentPrimary else p.textSecondary
                val editBorder = if (editActive) p.accentPrimary.copy(alpha = 0.45f) else p.borderHairline
                Box {
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(editBg)
                            .border(0.6.dp, editBorder, StudioRoundedShape(StudioTokens.RadiusSm))
                            .clickable { editActionsMenuOpen = true }
                            .padding(start = 6.dp, end = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            Icons.Default.ContentCut,
                            contentDescription = s.toolbarEditActionsMenu,
                            tint = editFg,
                            modifier = Modifier.size(12.dp)
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = editFg,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    StudioDropdownMenu(
                        expanded = editActionsMenuOpen,
                        onDismissRequest = { editActionsMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = s.toolbarEditActionsMenu,
                                    color = p.textMuted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = compactLabelStyle
                                )
                            },
                            enabled = false,
                            onClick = {}
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.menuCut, color = if (hasNoteSelection) p.textPrimary else p.textMuted, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.ContentCut, null, tint = if (hasNoteSelection) p.accentPrimary else p.textMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp)) },
                            enabled = hasNoteSelection,
                            onClick = {
                                cutSelectedNotes()
                                editActionsMenuOpen = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(s.menuCopy, color = if (hasNoteSelection) p.textPrimary else p.textMuted, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = if (hasNoteSelection) p.accentSecondary else p.textMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp)) },
                            enabled = hasNoteSelection,
                            onClick = {
                                copySelectedNotes()
                                editActionsMenuOpen = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(s.menuPaste, color = if (hasNoteClipboard) p.textPrimary else p.textMuted, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.ContentPaste, null, tint = if (hasNoteClipboard) p.accentPlay else p.textMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp)) },
                            enabled = hasNoteClipboard,
                            onClick = {
                                pasteNotesAtPlayhead()
                                editActionsMenuOpen = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "全选音符" else "Select All Notes", color = if (clip.notes.isNotEmpty()) p.textPrimary else p.textMuted, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.SelectAll, null, tint = if (clip.notes.isNotEmpty()) p.textSecondary else p.textMuted.copy(alpha = 0.4f), modifier = Modifier.size(16.dp)) },
                            enabled = clip.notes.isNotEmpty(),
                            onClick = {
                                selectedNoteIds = clip.notes.map { it.id }.toSet()
                                editActionsMenuOpen = false
                            }
                        )
                        if (canDeleteSelected) {
                            DropdownMenuItem(
                                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = compactLabelStyle) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Backspace, null, tint = p.accentArm, modifier = Modifier.size(15.dp)) },
                                onClick = {
                                    editStartCb()
                                    notesCallback(clip.notes.filterNot { it.id in selectedNoteIds })
                                    selectedNoteIds = emptySet()
                                    editActionsMenuOpen = false
                                }
                            )
                        }
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.quantizeButton, color = p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.Straighten, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                editActionsMenuOpen = false
                                showQuantizeDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                val hasNoteLyric = singleSelNote?.lyric?.takeIf { it.isNotBlank() }
                                Text(
                                    text = if (hasNoteLyric != null) "${if (isZhUi) "歌词" else "Lyrics"}: $hasNoteLyric" else if (isZhUi) "歌词编辑 (文A)" else "Lyrics (文A)",
                                    color = p.accentVocal,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = compactLabelStyle
                                )
                            },
                            leadingIcon = {
                                Text(
                                    text = "文A",
                                    color = p.accentVocal,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = compactLabelStyle
                                )
                            },
                            onClick = {
                                editActionsMenuOpen = false
                                openLyricDialog()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(s.pianoRollChordGenerator, color = p.accentPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.AutoFixHigh, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                editActionsMenuOpen = false
                                onOpenChordGenerator()
                                onInfoHint(s.pianoRollChordGenerator)
                            }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.ghostNotes, color = if (showGhostNotes) p.accentPrimary else p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.Layers, null, tint = if (showGhostNotes) p.accentPrimary else p.textSecondary, modifier = Modifier.size(16.dp)) },
                            trailingIcon = if (showGhostNotes) {
                                { Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = {
                                showGhostNotes = !showGhostNotes
                                onInfoHint(s.ghostNotes)
                            }
                        )
                        if (isVocalTrack) {
                            DropdownMenuItem(
                                text = { Text(s.pianoRollVocalWavePitch, color = if (showVocalWaveform) p.accentPlay else p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                                leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = if (showVocalWaveform) p.accentPlay else p.textSecondary, modifier = Modifier.size(16.dp)) },
                                trailingIcon = if (showVocalWaveform) {
                                    { Icon(Icons.Default.Check, null, tint = p.accentPlay, modifier = Modifier.size(14.dp)) }
                                } else null,
                                onClick = {
                                    onToggleShowVocalWaveform(!showVocalWaveform)
                                    onInfoHint(s.pianoRollVocalWavePitch)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "点击试听" else "Note Audition", color = if (audition) p.accentPlay else p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = {
                                Icon(
                                    if (audition) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                    contentDescription = null,
                                    tint = if (audition) p.accentPlay else p.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            trailingIcon = if (audition) {
                                { Icon(Icons.Default.Check, null, tint = p.accentPlay, modifier = Modifier.size(14.dp)) }
                            } else null,
                            onClick = { audition = !audition }
                        )
                    }
                }
            }

            // 5. Zoom & View group — expanded >= 420dp, compact dropdown < 420dp
            if (expandZoomView) {
                Row(
                    modifier = Modifier
                        .height(28.dp)
                        .clip(StudioRoundedShape(13.dp))
                        .background(p.bgSurface)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = {
                        beatWidthDp = (beatWidthDp - 12f).coerceIn(32f, 180f)
                    }) { fg -> Icon(Icons.Default.ZoomOut, null, tint = fg, modifier = Modifier.size(13.dp)) }

                    StudioHorizontalSlider(
                        value = beatWidthDp,
                        valueRange = 32f..180f,
                        accentColor = p.accentPrimary,
                        onValueChange = { beatWidthDp = it },
                        trackHeight = 5.dp,
                        modifier = Modifier.width(68.dp)
                    )

                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = {
                        beatWidthDp = (beatWidthDp + 12f).coerceIn(32f, 180f)
                    }) { fg -> Icon(Icons.Default.ZoomIn, null, tint = fg, modifier = Modifier.size(13.dp)) }

                    Box(modifier = Modifier.width(1.dp).height(12.dp).background(p.borderHairline))

                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = {
                        rowHeightDpFloat = (rowHeightDpFloat - 2f).coerceIn(12f, 36f)
                    }) { fg -> Icon(Icons.Default.UnfoldLess, null, tint = fg, modifier = Modifier.size(13.dp)) }

                    StudioHorizontalSlider(
                        value = rowHeightDpFloat,
                        valueRange = 12f..36f,
                        accentColor = p.accentSecondary,
                        onValueChange = { rowHeightDpFloat = it },
                        trackHeight = 5.dp,
                        modifier = Modifier.width(68.dp)
                    )

                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = {
                        rowHeightDpFloat = (rowHeightDpFloat + 2f).coerceIn(12f, 36f)
                    }) { fg -> Icon(Icons.Default.UnfoldMore, null, tint = fg, modifier = Modifier.size(13.dp)) }
                }

                IconToolButton(
                    width = 24.dp,
                    height = 24.dp,
                    onClick = fitPianoRollView
                ) { fg ->
                    Icon(Icons.Default.FitScreen, contentDescription = s.fitView, tint = fg, modifier = Modifier.size(14.dp))
                }
            } else {
                Box {
                    Row(
                        modifier = Modifier
                            .height(26.dp)
                            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                            .background(p.bgSurface)
                            .border(0.6.dp, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusSm))
                            .clickable { zoomViewMenuOpen = true }
                            .padding(start = 6.dp, end = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            Icons.Default.ZoomIn,
                            contentDescription = s.toolbarZoomViewMenu,
                            tint = p.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = p.textSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    StudioDropdownMenu(
                        expanded = zoomViewMenuOpen,
                        onDismissRequest = { zoomViewMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = s.toolbarZoomViewMenu,
                                    color = p.textMuted,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = compactLabelStyle
                                )
                            },
                            enabled = false,
                            onClick = {}
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "水平放大 (${beatWidthDp.roundToInt()} dp)" else "Zoom In (${beatWidthDp.roundToInt()} dp)", color = p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.ZoomIn, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = { beatWidthDp = (beatWidthDp + 12f).coerceIn(32f, 180f) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "水平缩小 (${beatWidthDp.roundToInt()} dp)" else "Zoom Out (${beatWidthDp.roundToInt()} dp)", color = p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.ZoomOut, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = { beatWidthDp = (beatWidthDp - 12f).coerceIn(32f, 180f) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "琴键放大 (${rowHeightDpFloat.roundToInt()} dp)" else "Key Height + (${rowHeightDpFloat.roundToInt()} dp)", color = p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.UnfoldMore, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { rowHeightDpFloat = (rowHeightDpFloat + 2f).coerceIn(12f, 36f) }
                        )
                        DropdownMenuItem(
                            text = { Text(if (isZhUi) "琴键缩小 (${rowHeightDpFloat.roundToInt()} dp)" else "Key Height − (${rowHeightDpFloat.roundToInt()} dp)", color = p.textPrimary, fontSize = 12.sp, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.UnfoldLess, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { rowHeightDpFloat = (rowHeightDpFloat - 2f).coerceIn(12f, 36f) }
                        )
                        HorizontalDivider(color = p.borderHairline)
                        DropdownMenuItem(
                            text = { Text(s.fitView, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = compactLabelStyle) },
                            leadingIcon = { Icon(Icons.Default.FitScreen, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                            onClick = {
                                fitPianoRollView()
                                zoomViewMenuOpen = false
                            }
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

        // ================= BODY: [ABLETON-STYLE CLIP INSPECTOR SIDEBAR] | [PIANO ROLL GRID + ENVELOPE + VELOCITY] =================
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AnimatedVisibility(
                visible = showClipInspector,
                enter = StudioMotion.leftPanelEnter(animSpeed),
                exit = StudioMotion.leftPanelExit(animSpeed)
            ) {
                Row(modifier = Modifier.fillMaxHeight()) {
                    ClipInspectorSidebar(
                        clip = clip,
                        selectedNoteIds = selectedNoteIds,
                        accentColor = clipColor,
                        onUpdateClipMeta = clipMetaCallback,
                        onNormalizeToScale = {
                            if (clip.notes.isEmpty()) return@ClipInspectorSidebar
                            editStartCb()
                            if (!clip.scaleEnabled) {
                                clipMetaCallback(clip.copy(scaleEnabled = true))
                            }
                            val normalized = ClipArrangementOps.normalizeNotesToScale(
                                notes = clip.notes,
                                scaleRoot = clip.scaleRoot,
                                scaleType = clip.scaleType,
                                selectedIds = selectedNoteIds
                            )
                            val changedCount = clip.notes.zip(normalized).count { (a, b) -> a.pitch != b.pitch }
                            notesCallback(normalized)
                            onInfoHint(s.clipScaleNormalizedToast(changedCount))
                        },
                        onTranspose = { semis ->
                            if (clip.notes.isEmpty()) return@ClipInspectorSidebar
                            editStartCb()
                            val targetSet = selectedNoteIds.ifEmpty { clip.notes.map { it.id }.toSet() }
                            notesCallback(
                                clip.notes.map { n ->
                                    if (n.id in targetSet) n.copy(pitch = (n.pitch + semis).coerceIn(0, 127)) else n
                                }
                            )
                        },
                        onLegato = {
                            if (clip.notes.isEmpty()) return@ClipInspectorSidebar
                            editStartCb()
                            val sorted = clip.notes.sortedBy { it.startBeat }
                            val clipEnd = clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats)
                            val updated = sorted.mapIndexed { idx, n ->
                                val nextStart = sorted.drop(idx + 1).firstOrNull { it.startBeat > n.startBeat + 1e-4 }?.startBeat ?: clipEnd
                                val newDur = (nextStart - n.startBeat).coerceAtLeast(0.0625)
                                n.copy(durationBeats = newDur)
                            }
                            notesCallback(updated)
                        },
                        onScaleTime = { factor ->
                            if (clip.notes.isEmpty()) return@ClipInspectorSidebar
                            editStartCb()
                            val updated = if (factor > 1.0) {
                                clip.notes.map { n ->
                                    val ns = (n.startBeat * factor).coerceAtMost(511.9375)
                                    val nd = (n.durationBeats * factor).coerceIn(0.0625, (512.0 - ns).coerceAtLeast(0.0625))
                                    n.copy(startBeat = ns, durationBeats = nd)
                                }
                            } else {
                                val clipEnd = clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats)
                                clip.notes.mapNotNull { n ->
                                    val ns = n.startBeat * factor
                                    val nd = (n.durationBeats * factor).coerceAtLeast(0.0625)
                                    if (ns >= clipEnd) null else n.copy(startBeat = ns, durationBeats = nd.coerceAtMost(clipEnd - ns))
                                }
                            }
                            commitNotesWithAutoExpand(updated.sortedBy { it.startBeat }, latestClip)
                        },
                        liveDetectedChord = liveDetectedChord,
                        lastDetectedChord = lastDetectedChord,
                        chordSuggestions = chordSuggestions,
                        onAuditionChord = { pitches ->
                            pitches.forEach { pitch -> auditionCb(pitch, 0.82f) }
                        },
                        onAuditionChordDown = onAuditionChordDown,
                        onAuditionChordUp = onAuditionChordUp,
                        onInsertChord = { suggestion ->
                            editStartCb()
                            val localPlayBeat = (playheadBeatProvider() - clip.startBeat).coerceIn(0.0, 511.0)
                            val step = gridSnap.beats.coerceAtLeast(0.25)
                            val snappedBeat = (kotlin.math.round(localPlayBeat / step) * step).coerceAtLeast(0.0)
                            val dur = (clip.timeSigNumerator.coerceIn(1, 16) * (4.0 / clip.timeSigDenominator.coerceIn(2, 16)))
                                .coerceAtLeast(1.0)
                            val voicing = suggestion.midiVoicing(60)
                            val newNotes = voicing.map { pitch ->
                                MidiNoteModel(
                                    pitch = pitch.coerceIn(minPitch, maxPitch),
                                    startBeat = snappedBeat,
                                    durationBeats = dur,
                                    velocity = 0.82f
                                )
                            }
                            commitNotesWithAutoExpand((clip.notes + newNotes).sortedBy { it.startBeat }, latestClip)
                            voicing.forEach { pitch -> auditionCb(pitch, 0.82f) }
                            onInfoHint("${s.chordSectionTitle}: ${suggestion.symbol} (${suggestion.romanNumeral})")
                        }
                    )
                    Box(modifier = Modifier.width(0.5.dp).fillMaxHeight().background(p.borderHairline))
                }
            }

            // Right Main Piano Roll Column
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                // Local-Meter Song-Timeline Beat Ruler
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rulerHeight)
                        .background(p.bgPanel)
                ) {
                    Box(
                        modifier = Modifier
                            .width(keyAxisWidth)
                            .fillMaxHeight()
                            .background(p.bgCanvasAlt),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${clip.timeSigNumerator}/${clip.timeSigDenominator}",
                            color = p.textSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(horizontalScroll, enabled = false)
                    ) {
                        Canvas(modifier = Modifier.width(gridWidthDp).fillMaxHeight()) {
                            for (oc in sameTrackOtherClips) {
                                val x1 = (oc.startBeat * beatPx).toFloat()
                                val w = (oc.lengthBeats * beatPx).toFloat()
                                drawRoundRect(
                                    color = Color(oc.colorHex).copy(alpha = 0.25f),
                                    topLeft = Offset(x1, 2.dp.toPx()),
                                    size = Size(w, 5.5.dp.toPx()),
                                    cornerRadius = CornerRadius(2.75.dp.toPx())
                                )
                            }
                            drawRoundRect(
                                color = clipColor.copy(alpha = 0.85f),
                                topLeft = Offset((clip.startBeat * beatPx).toFloat(), 2.dp.toPx()),
                                size = Size((clip.lengthBeats * beatPx).toFloat(), 5.5.dp.toPx()),
                                cornerRadius = CornerRadius(2.75.dp.toPx())
                            )

                            val totalSteps = ceil(totalSongBeats / clipBeatStep).toInt()
                            for (st in 0..totalSteps) {
                                val beat = st * clipBeatStep
                                val x = (beat * beatPx).toFloat()
                                val modBar = beat % clipBeatsPerBar
                                val isBar = modBar < 1e-3 || abs(modBar - clipBeatsPerBar) < 1e-3
                                drawLine(
                                    color = if (isBar) p.gridBarLine else p.gridBeatLine,
                                    start = Offset(x, if (isBar) 9.dp.toPx() else size.height * 0.62f),
                                    end = Offset(x, size.height),
                                    strokeWidth = if (isBar) 1.dp.toPx() else 0.6.dp.toPx()
                                )
                            }
                        }
                        for (bar in 0 until visibleBars) {
                            Text(
                                text = "${bar + 1}",
                                color = p.textSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                modifier = Modifier.offset(x = (bar * clipBeatsPerBar * beatWidthDp + 4.0).dp, y = 9.dp)
                            )
                        }
                        // Interactive Tap-to-Seek + Horizontal Drag-to-Scrub Playhead Ruler Overlay (120fps draw-phase read!)
                        Canvas(
                            modifier = Modifier
                                .width(gridWidthDp)
                                .fillMaxHeight()
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        isScrubbingPlayhead = true
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)

                                        fun seekAtX(xPx: Float) {
                                            val bPx = latestBeatPx.coerceAtLeast(1f)
                                            val maxSongBeat = latestTotalSongBeats.coerceAtLeast(0.0)
                                            val songBeat = (xPx / bPx).toDouble().coerceIn(0.0, maxSongBeat)
                                            seekBeatCb(songBeat)
                                        }

                                        // Immediate seek on pointer DOWN
                                        seekAtX(down.position.x)

                                        var activePointerId = down.id
                                        var isTwoFingerPan = false
                                        var lastViewportX = down.position.x - horizontalScroll.value.toFloat()
                                        val edgeZonePx = 44.dp.toPx()
                                        val minSpeedPx = 170.dp.toPx()
                                        val maxSpeedPx = 920.dp.toPx()
                                        var scrubAutoScrollJob: Job? = scope.launch {
                                            runEdgeAutoScrollLoop(
                                                horizontalScroll = horizontalScroll,
                                                viewportWidthProvider = { gridViewportWidthPx.toFloat() },
                                                pointerViewportXProvider = {
                                                    if (isTwoFingerPan) Float.NaN else lastViewportX
                                                },
                                                edgeZonePx = edgeZonePx,
                                                minSpeedPxPerSec = minSpeedPx,
                                                maxSpeedPxPerSec = maxSpeedPx,
                                                onProgrammaticScroll = { isProgrammaticPianoScroll = it },
                                                onNearRightEnd = { extraBars = visibleBars + 16 },
                                                onScrolled = { _, _ ->
                                                    if (!isTwoFingerPan && lastViewportX.isFinite()) {
                                                        seekAtX(lastViewportX + horizontalScroll.value.toFloat())
                                                    }
                                                }
                                            )
                                        }

                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Main)
                                                val pressed = event.changes.filter { it.pressed }
                                                if (pressed.isEmpty()) {
                                                    event.changes.forEach { it.consume() }
                                                    break
                                                }

                                                if (pressed.size >= 2) {
                                                    if (!isTwoFingerPan) {
                                                        isTwoFingerPan = true
                                                        isScrubbingPlayhead = false
                                                        isPianoTwoFingerPanning = true
                                                        scrubAutoScrollJob?.cancel()
                                                        scrubAutoScrollJob = null
                                                    }
                                                    var sumDx = 0f
                                                    for (ch in pressed) {
                                                        sumDx += ch.positionChange().x
                                                        ch.consume()
                                                    }
                                                    val avgDx = sumDx / pressed.size
                                                    if (abs(avgDx) > 0.2f) {
                                                        scope.launch {
                                                            isProgrammaticPianoScroll = true
                                                            try {
                                                                horizontalScroll.scrollTo(
                                                                    (horizontalScroll.value - avgDx.toInt()).coerceIn(0, horizontalScroll.maxValue)
                                                                )
                                                            } finally {
                                                                isProgrammaticPianoScroll = false
                                                            }
                                                        }
                                                    }
                                                    continue
                                                }

                                                if (isTwoFingerPan) {
                                                    pressed.forEach { it.consume() }
                                                    continue
                                                }

                                                val ch = pressed.firstOrNull { it.id == activePointerId } ?: pressed.first().also {
                                                    activePointerId = it.id
                                                }
                                                ch.consume()
                                                lastViewportX = ch.position.x - horizontalScroll.value.toFloat()
                                                seekAtX(ch.position.x)
                                            }
                                        } finally {
                                            scrubAutoScrollJob?.cancel()
                                            isScrubbingPlayhead = false
                                            if (isTwoFingerPan) {
                                                isPianoTwoFingerPanning = false
                                            }
                                        }
                                    }
                                }
                        ) {
                            val playX = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
                            val handleHalfW = (if (isScrubbingPlayhead) 7.5.dp else 6.5.dp).toPx()
                            val handleTopY = 8.5.dp.toPx()
                            val handleShoulderY = size.height - 6.dp.toPx()
                            val handleTipY = size.height
                            val corner = 1.8.dp.toPx()

                            if (isScrubbingPlayhead) {
                                drawCircle(
                                    color = p.playheadLine.copy(alpha = 0.26f),
                                    radius = 12.dp.toPx(),
                                    center = Offset(playX, (handleTopY + handleTipY) * 0.5f)
                                )
                            }

                            drawLine(
                                color = p.playheadLine.copy(alpha = 0.72f),
                                start = Offset(playX, 0f),
                                end = Offset(playX, handleTopY),
                                strokeWidth = 1.4.dp.toPx()
                            )

                            val capPath = Path().apply {
                                moveTo(playX - handleHalfW + corner, handleTopY)
                                lineTo(playX + handleHalfW - corner, handleTopY)
                                lineTo(playX + handleHalfW, handleTopY + corner)
                                lineTo(playX + handleHalfW, handleShoulderY)
                                lineTo(playX, handleTipY)
                                lineTo(playX - handleHalfW, handleShoulderY)
                                lineTo(playX - handleHalfW, handleTopY + corner)
                                close()
                            }
                            drawPath(path = capPath, color = p.playheadLine)
                            drawPath(
                                path = capPath,
                                color = Color.White.copy(alpha = if (isScrubbingPlayhead) 0.58f else 0.32f),
                                style = Stroke(width = 0.8.dp.toPx(), join = StrokeJoin.Round)
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = if (isScrubbingPlayhead) 0.94f else 0.74f),
                                radius = 1.6.dp.toPx(),
                                center = Offset(playX, handleTopY + (handleShoulderY - handleTopY) * 0.48f)
                            )
                        }
                    }
                }

                // Main Infinite Song-Timeline Grid + Zero-Latency Key Axis
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    // ZERO-LATENCY Left Piano Key Ruler WITH SILKY GLIDING BASE-ANCHORED CLIP-COLOR SCALE GLOW!
                    // Tonic = strong clip color at root edge; other scale notes = soft light clip color at root edge;
                    // Right note canvas remains completely untouched!
                    val pianoGlowGlideSpec: AnimationSpec<Float> = remember(animSpeed) {
                        when (animSpeed) {
                            AnimationSpeed.OFF -> snap()
                            AnimationSpeed.SLOW -> spring(dampingRatio = 0.84f, stiffness = 210f)
                            AnimationSpeed.NORMAL -> spring(dampingRatio = 0.82f, stiffness = 380f)
                            AnimationSpeed.FAST -> spring(dampingRatio = 0.82f, stiffness = 680f)
                        }
                    }
                    val pianoGlowAlphaSpec: AnimationSpec<Float> = remember(animSpeed) {
                        if (animSpeed == AnimationSpeed.OFF) snap()
                        else tween(StudioMotion.durationMs(200, animSpeed), easing = FastOutSlowInEasing)
                    }
                    val safeScaleRoot = ((clip.scaleRoot % 12) + 12) % 12
                    val scaleIntervals = clip.scaleType.orderedIntervals
                    // 12 persistent spring-animated degree slots (unwrapped shortest-delta across octaves so
                    // root stepping and same-cardinality mode changes glide silkily with zero wrap-around jump!)
                    val pianoGlowSlots = List(12) { slot ->
                        val isActive = clip.scaleEnabled && slot < scaleIntervals.size
                        val initPc = if (slot < scaleIntervals.size) (safeScaleRoot + scaleIntervals[slot]) % 12 else safeScaleRoot
                        val targetHolder = remember { floatArrayOf(initPc.toFloat()) }
                        if (isActive) {
                            val pc = (safeScaleRoot + scaleIntervals[slot]) % 12
                            val prevMod = ((targetHolder[0].roundToInt() % 12) + 12) % 12
                            var delta = pc - prevMod
                            if (delta > 6) delta -= 12 else if (delta < -6) delta += 12
                            targetHolder[0] += delta.toFloat()
                        }
                        val animPcFloat by animateFloatAsState(
                            targetValue = targetHolder[0],
                            animationSpec = pianoGlowGlideSpec,
                            label = "pianoRollScaleSlotPc_$slot"
                        )
                        val animAlpha by animateFloatAsState(
                            targetValue = if (isActive) 1f else 0f,
                            animationSpec = pianoGlowAlphaSpec,
                            label = "pianoRollScaleSlotAlpha_$slot"
                        )
                        animPcFloat to animAlpha
                    }

                    DisposableEffect(activeTrackIndex) {
                        onDispose {
                            pressedAxisPitch?.let { pHeld ->
                                keyAxisNoteOffCb?.invoke(pHeld)
                                pressedAxisPitch = null
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(keyAxisWidth)
                            .fillMaxHeight()
                            .verticalScroll(verticalScroll, enabled = false)
                            .background(p.bgPanel)
                            .pointerInput(visiblePitches, rowPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    if (latestVisiblePitches.isEmpty()) return@awaitEachGesture
                                    fun pitchAtY(y: Float): Int {
                                        val row = floor(y / rowPx).toInt().coerceIn(0, latestVisiblePitches.lastIndex)
                                        return latestVisiblePitches[row]
                                    }
                                    var activePitch = pitchAtY(down.position.y)
                                    pressedAxisPitch = activePitch
                                    if (keyAxisNoteOnCb != null) {
                                        keyAxisNoteOnCb?.invoke(activePitch, 0.85f)
                                    } else {
                                        auditionCb(activePitch, 0.85f)
                                    }
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break
                                            change.consume()
                                            if (!change.pressed) {
                                                break
                                            }
                                            val nextPitch = pitchAtY(change.position.y)
                                            if (nextPitch != activePitch) {
                                                keyAxisNoteOffCb?.invoke(activePitch)
                                                activePitch = nextPitch
                                                pressedAxisPitch = activePitch
                                                if (keyAxisNoteOnCb != null) {
                                                    keyAxisNoteOnCb?.invoke(activePitch, 0.85f)
                                                } else {
                                                    auditionCb(activePitch, 0.85f)
                                                }
                                            }
                                        }
                                    } finally {
                                        keyAxisNoteOffCb?.invoke(activePitch)
                                        if (pressedAxisPitch == activePitch) {
                                            pressedAxisPitch = null
                                        }
                                    }
                                }
                            }
                    ) {
                        if (foldMode == PianoFoldMode.ALL) {
                            // Layer 1: Key bodies, dividers, silky gliding base-anchored gradient glow, & pressed state
                            Canvas(
                                modifier = Modifier
                                    .width(keyAxisWidth)
                                    .height(gridHeightDp)
                            ) {
                                val w = size.width
                                val h = size.height
                                if (w <= 0f || h <= 0f) return@Canvas

                                val borderCol = p.borderHairline.copy(alpha = if (p.isLight) 0.55f else 0.45f)
                                val borderStroke = 0.4.dp.toPx()

                                // Key backgrounds & horizontal borders
                                for (rowIdx in visiblePitches.indices) {
                                    val pitch = visiblePitches[rowIdx]
                                    val black = isBlackPitch(pitch)
                                    val topY = rowIdx * rowPx
                                    drawRect(
                                        color = if (black) (if (p.isLight) Color(0xFF3A3C46) else Color(0xFF26262C)) else (if (p.isLight) p.bgElevated else Color(0xFFEAECEF)),
                                        topLeft = Offset(0f, topY),
                                        size = Size(w, rowPx)
                                    )
                                    drawLine(
                                        color = borderCol,
                                        start = Offset(0f, topY),
                                        end = Offset(w, topY),
                                        strokeWidth = borderStroke
                                    )
                                }
                                drawLine(
                                    color = borderCol,
                                    start = Offset(w - borderStroke * 0.5f, 0f),
                                    end = Offset(w - borderStroke * 0.5f, h),
                                    strokeWidth = borderStroke
                                )

                                // Silky gliding base-anchored gradient glow across all visible octaves (non-root first, root on top)
                                val minOct = (minPitch / 12) - 1
                                val maxOct = (maxPitch / 12) + 1
                                val rootBaseW = 9.dp.toPx()
                                val degBaseW = 5.5.dp.toPx()
                                clipRect(0f, 0f, w, h) {
                                    fun drawSlotAcrossOctaves(slot: Int) {
                                        val (animPcFloat, slotAlpha) = pianoGlowSlots[slot]
                                        if (slotAlpha <= 0.01f) return
                                        val isRoot = (slot == 0)
                                        val wrappedPc = ((animPcFloat % 12f) + 12f) % 12f
                                        val washW = (w * (if (isRoot) 0.78f else 0.56f)).coerceAtLeast(1f)
                                        val baseW = if (isRoot) rootBaseW else degBaseW
                                        val washBrush = Brush.horizontalGradient(
                                            colors = listOf(
                                                clipColor.copy(alpha = (if (isRoot) 0.94f else 0.56f) * slotAlpha),
                                                clipColor.copy(alpha = (if (isRoot) 0.46f else 0.20f) * slotAlpha),
                                                Color.Transparent
                                            ),
                                            startX = 0f,
                                            endX = washW
                                        )
                                        val solidCol = clipColor.copy(alpha = (if (isRoot) 0.98f else 0.68f) * slotAlpha)
                                        for (oct in minOct..maxOct) {
                                            val pitchFloat = oct * 12f + wrappedPc
                                            val rowTopY = (maxPitch - pitchFloat) * rowPx
                                            if (rowTopY + rowPx < 0f || rowTopY > h) continue
                                            drawRect(
                                                brush = washBrush,
                                                topLeft = Offset(0f, rowTopY),
                                                size = Size(washW, rowPx)
                                            )
                                            drawRect(
                                                color = solidCol,
                                                topLeft = Offset(0f, rowTopY),
                                                size = Size(baseW, rowPx)
                                            )
                                        }
                                    }
                                    for (slot in 1 until 12) drawSlotAcrossOctaves(slot)
                                    drawSlotAcrossOctaves(0)
                                }

                                // Pressed key crisp overlay (sits beneath foreground labels)
                                val pressedPitch = pressedAxisPitch
                                if (pressedPitch != null && pressedPitch in minPitch..maxPitch) {
                                    val pressedRowTopY = (maxPitch - pressedPitch) * rowPx
                                    drawRect(
                                        color = clipColor.copy(alpha = 0.88f),
                                        topLeft = Offset(0f, pressedRowTopY),
                                        size = Size(w, rowPx)
                                    )
                                }

                                // Crisp C & Scale Root pitch labels drawn at exact float row centers (zero pixel drift!)
                                keyAxisLabelPaint.typeface = keyAxisBoldTypeface
                                keyAxisLabelPaint.textSize = (if (rowHeightDpFloat >= 16f) 8.5.sp else 7.sp).toPx()
                                val fm = keyAxisLabelPaint.fontMetrics
                                val textCenterOffset = -(fm.ascent + fm.descent) * 0.5f
                                val labelX = w - 4.dp.toPx()
                                val whiteTextArgb = computeContrastingOnAccent(clipColor).toArgb()
                                val lightTextArgb = Color(0xFFE5E7EB).toArgb()
                                val darkTextArgb = (if (p.isLight) p.textPrimary else Color(0xFF14161D)).toArgb()
                                for (rowIdx in visiblePitches.indices) {
                                    val pitch = visiblePitches[rowIdx]
                                    val isC = (pitch % 12 == 0)
                                    val isRoot = clip.scaleEnabled && ((pitch % 12) == safeScaleRoot)
                                    if (isC || isRoot) {
                                        val isPressed = (pressedPitch == pitch)
                                        val black = isBlackPitch(pitch)
                                        keyAxisLabelPaint.color = when {
                                            isPressed -> whiteTextArgb
                                            black -> lightTextArgb
                                            else -> darkTextArgb
                                        }
                                        val baselineY = rowIdx * rowPx + rowPx * 0.5f + textCenterOffset
                                        drawContext.canvas.nativeCanvas.drawText(
                                            pitchLabel(pitch),
                                            labelX,
                                            baselineY,
                                            keyAxisLabelPaint
                                        )
                                    }
                                }
                            }
                        } else {
                            // Folded SCALE / USED_NOTES mode: exact float Canvas rows + smooth per-pitch-class glow!
                            val foldedPcGlows = List(12) { pc ->
                                val isRoot = clip.scaleEnabled && (pc == safeScaleRoot)
                                val inScale = clip.scaleEnabled && clip.scaleType.containsPitch(pc, safeScaleRoot)
                                val glowAlpha by animateFloatAsState(
                                    targetValue = if (inScale) 1f else 0f,
                                    animationSpec = pianoGlowAlphaSpec,
                                    label = "foldedKeyGlowAlpha_$pc"
                                )
                                val rootFrac by animateFloatAsState(
                                    targetValue = if (isRoot) 1f else 0f,
                                    animationSpec = pianoGlowAlphaSpec,
                                    label = "foldedKeyRootFrac_$pc"
                                )
                                glowAlpha to rootFrac
                            }

                            Canvas(
                                modifier = Modifier
                                    .width(keyAxisWidth)
                                    .height(gridHeightDp)
                            ) {
                                val w = size.width
                                val h = size.height
                                if (w <= 0f || h <= 0f) return@Canvas

                                val borderCol = p.borderHairline.copy(alpha = if (p.isLight) 0.55f else 0.45f)
                                val borderStroke = 0.4.dp.toPx()
                                val pressedPitch = pressedAxisPitch
                                val labelX = w - 4.dp.toPx()
                                val labelSizePx = (if (rowHeightDpFloat >= 16f) 8.5.sp else 7.sp).toPx()
                                val whiteTextArgb = computeContrastingOnAccent(clipColor).toArgb()
                                val lightTextArgb = Color(0xFFE5E7EB).toArgb()
                                val darkTextArgb = (if (p.isLight) p.textPrimary else Color(0xFF14161D)).toArgb()

                                keyAxisLabelPaint.textSize = labelSizePx

                                for (rowIdx in visiblePitches.indices) {
                                    val pitch = visiblePitches[rowIdx]
                                    val pc = ((pitch % 12) + 12) % 12
                                    val black = isBlackPitch(pitch)
                                    val isC = (pc == 0)
                                    val isRoot = clip.scaleEnabled && (pc == safeScaleRoot)
                                    val isPressed = (pressedPitch == pitch)
                                    val topY = rowIdx * rowPx

                                    drawRect(
                                        color = when {
                                            isPressed -> clipColor.copy(alpha = 0.88f)
                                            black -> if (p.isLight) Color(0xFF3A3C46) else Color(0xFF26262C)
                                            else -> if (p.isLight) p.bgElevated else Color(0xFFEAECEF)
                                        },
                                        topLeft = Offset(0f, topY),
                                        size = Size(w, rowPx)
                                    )

                                    if (!isPressed) {
                                        val (rowGlowAlpha, rowRootFrac) = foldedPcGlows[pc]
                                        if (rowGlowAlpha > 0.01f) {
                                            val widthFrac = 0.56f + (0.78f - 0.56f) * rowRootFrac
                                            val washW = (w * widthFrac).coerceAtLeast(1f)
                                            val startAlpha = (0.56f + (0.94f - 0.56f) * rowRootFrac) * rowGlowAlpha
                                            val midAlpha = (0.20f + (0.46f - 0.20f) * rowRootFrac) * rowGlowAlpha
                                            val bandW = (5.5f + (9f - 5.5f) * rowRootFrac).dp.toPx()
                                            val bandAlpha = (0.68f + (0.98f - 0.68f) * rowRootFrac) * rowGlowAlpha
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(
                                                        clipColor.copy(alpha = startAlpha),
                                                        clipColor.copy(alpha = midAlpha),
                                                        Color.Transparent
                                                    ),
                                                    startX = 0f,
                                                    endX = washW
                                                ),
                                                topLeft = Offset(0f, topY),
                                                size = Size(washW, rowPx)
                                            )
                                            drawRect(
                                                color = clipColor.copy(alpha = bandAlpha),
                                                topLeft = Offset(0f, topY),
                                                size = Size(bandW, rowPx)
                                            )
                                        }
                                    }

                                    drawLine(
                                        color = borderCol,
                                        start = Offset(0f, topY),
                                        end = Offset(w, topY),
                                        strokeWidth = borderStroke
                                    )

                                    keyAxisLabelPaint.typeface = if (isC || isRoot) keyAxisBoldTypeface else keyAxisNormalTypeface
                                    keyAxisLabelPaint.color = when {
                                        isPressed -> whiteTextArgb
                                        black -> lightTextArgb
                                        else -> darkTextArgb
                                    }
                                    val fm = keyAxisLabelPaint.fontMetrics
                                    val baselineY = topY + rowPx * 0.5f - (fm.ascent + fm.descent) * 0.5f
                                    drawContext.canvas.nativeCanvas.drawText(
                                        pitchLabel(pitch),
                                        labelX,
                                        baselineY,
                                        keyAxisLabelPaint
                                    )
                                }

                                drawLine(
                                    color = borderCol,
                                    start = Offset(w - borderStroke * 0.5f, 0f),
                                    end = Offset(w - borderStroke * 0.5f, h),
                                    strokeWidth = borderStroke
                                )
                            }
                        }
                    }

                    // Interactive Infinite Note Grid + Envelope Curve Overlay!
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .onSizeChanged { gridViewportWidthPx = it.width }
                    ) {
                        val viewportWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                        val viewportHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                        var lastTapTimeMs by remember(clip.id) { mutableLongStateOf(0L) }
                        var lastTapNoteId by remember(clip.id) { mutableStateOf<Long?>(null) }
                        var lastEmptyTapMs by remember(clip.id) { mutableLongStateOf(0L) }
                        var lastEmptyTapPos by remember(clip.id) { mutableStateOf(Offset.Zero) }
                        var lastEnvTapMs by remember(clip.id) { mutableLongStateOf(0L) }
                        LaunchedEffect(mode) {
                            lastEmptyTapMs = 0L
                            marqueeRect = null
                            activeVelocityHud = null
                            activeEnvHud = null
                            drawingNoteRel = null
                            noteContextMenuNote = null
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(verticalScroll, enabled = false)
                                .horizontalScroll(horizontalScroll, enabled = false)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .width(gridWidthDp)
                                    .height(gridHeightDp)
                                    // Mouse Right-Click to Delete Note
                                    .pointerInput(clip.id, beatPx, rowPx, visiblePitches) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                if (currentMode == PianoRollMode.HAND) continue
                                                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                                    val pos = event.changes.firstOrNull()?.position ?: continue
                                                    val c = latestClip
                                                    val clickedRow = floor(pos.y / rowPx).toInt().coerceIn(0, latestVisiblePitches.lastIndex)
                                                    val pitch = latestVisiblePitches[clickedRow]
                                                    val relBeat = (pos.x / beatPx).toDouble() - c.startBeat
                                                    val hit = c.notes.firstOrNull { n ->
                                                        n.pitch == pitch && relBeat >= n.startBeat && relBeat <= (n.startBeat + n.durationBeats)
                                                    }
                                                    if (hit != null) {
                                                        event.changes.forEach { it.consume() }
                                                        editStartCb()
                                                        selectedNoteIds = selectedNoteIds - hit.id
                                                        notesCallback(c.notes.filterNot { it.id == hit.id })
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    // Unified Multi-Touch Gesture Engine (HAND / EDIT / PENCIL / VELOCITY / ENVELOPE + 2-Finger Pan)
                                    .pointerInput(clip.id, beatPx, rowPx, visiblePitches, viewportWidthPx, viewportHeightPx) {
                                        awaitEachGesture {
                                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                                            val downPos = firstDown.position
                                            firstDown.consume()

                                            val modeNow = currentMode

                                            // ================= HAND / PAN MODE GESTURE =================
                                            if (modeNow == PianoRollMode.HAND) {
                                                isPianoTwoFingerPanning = true
                                                var remX = 0f
                                                var remY = 0f
                                                try {
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val pressed = event.changes.filter { it.pressed }
                                                        if (pressed.isEmpty()) {
                                                            event.changes.forEach { it.consume() }
                                                            break
                                                        }
                                                        var sumDx = 0f
                                                        var sumDy = 0f
                                                        var movedCount = 0
                                                        for (ch in pressed) {
                                                            if (ch.previousPressed) {
                                                                val d = ch.positionChange()
                                                                sumDx += d.x
                                                                sumDy += d.y
                                                                movedCount++
                                                            }
                                                            ch.consume()
                                                        }
                                                        if (movedCount > 0) {
                                                            remX += sumDx / movedCount
                                                            remY += sumDy / movedCount
                                                            val stepX = remX.toInt()
                                                            val stepY = remY.toInt()
                                                            if (stepX != 0 || stepY != 0) {
                                                                remX -= stepX
                                                                remY -= stepY
                                                                scope.launch {
                                                                    if (stepX != 0) {
                                                                        isProgrammaticPianoScroll = true
                                                                        try {
                                                                            horizontalScroll.scrollTo((horizontalScroll.value - stepX).coerceIn(0, horizontalScroll.maxValue))
                                                                        } finally {
                                                                            isProgrammaticPianoScroll = false
                                                                        }
                                                                    }
                                                                    if (stepY != 0) {
                                                                        verticalScroll.scrollTo((verticalScroll.value - stepY).coerceIn(0, verticalScroll.maxValue))
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                } finally {
                                                    isPianoTwoFingerPanning = false
                                                }
                                                return@awaitEachGesture
                                            }

                                            val c0 = latestClip
                                            val pitches = latestVisiblePitches
                                            val pToRow = latestPitchToRow
                                            val clipLen = c0.loopLengthBeats.coerceAtLeast(c0.lengthBeats).coerceAtLeast(1.0)
                                            val startRow = floor(downPos.y / rowPx).toInt().coerceIn(0, pitches.lastIndex)
                                            val startPitch = pitches[startRow]
                                            val startSongBeat = (downPos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                            val startRelBeat = startSongBeat - c0.startBeat
                                            val insideActiveClip = startSongBeat >= c0.startBeat && startSongBeat <= c0.startBeat + clipLen

                                            // Viewport-relative OR Pitch-aligned Y helpers for Envelope Mode
                                            val envPad = 14.dp.toPx()
                                            fun yToEnvValForParam(param: EnvelopeParamType, relBeat: Double, canvasY: Float): Float {
                                                if (param == EnvelopeParamType.PITCH_BEND) {
                                                    val targetPitch = canvasYToPitchFloat(canvasY, pitches, rowPx)
                                                    val baseP = basePitchAtBeat(c0.notes, relBeat)
                                                    val bendSemis = (targetPitch - baseP).coerceIn(-12f, 12f)
                                                    return (bendSemis / 24f + 0.5f).coerceIn(0f, 1f)
                                                }
                                                val topY = verticalScroll.value.toFloat() + envPad
                                                val usableH = (viewportHeightPx - envPad * 2f).coerceAtLeast(24f)
                                                return (1f - (canvasY - topY) / usableH).coerceIn(0f, 1f)
                                            }
                                            fun envValToYForParam(param: EnvelopeParamType, relBeat: Double, v: Float): Float {
                                                if (param == EnvelopeParamType.PITCH_BEND) {
                                                    val baseP = basePitchAtBeat(c0.notes, relBeat)
                                                    val actualP = baseP + (v.coerceIn(0f, 1f) - 0.5f) * 24f
                                                    return pitchFloatToCanvasY(actualP, pitches, rowPx)
                                                }
                                                val topY = verticalScroll.value.toFloat() + envPad
                                                val usableH = (viewportHeightPx - envPad * 2f).coerceAtLeast(24f)
                                                return topY + (1f - v.coerceIn(0f, 1f)) * usableH
                                            }

                                            // ================= ENVELOPE MODE GESTURE =================
                                            if (modeNow == PianoRollMode.ENVELOPE) {
                                                val envParam = latestEnvParam
                                                val subMode = latestEnvSubMode
                                                val drawStep = freehandStepBeats(currentGridSnap)
                                                val downUptimeMs = SystemClock.uptimeMillis()
                                                val multiTouchDisambiguationMs = 150L
                                                val envTouchSlop = viewConfiguration.touchSlop
                                                val inMultiTouchCooldown = (downUptimeMs - lastEnvMultiTouchEndMs) < 380L
                                                val envDefaultVal = defaultEnvValue(envParam)
                                                val pointsSnapshotBeforeGesture: List<EnvelopePoint> = latestActiveEnvPoints.sortedBy { it.beat }.toList()
                                                var workingPoints = pointsSnapshotBeforeGesture.toMutableList()
                                                val strokeSamples = mutableMapOf<Int, Float>()
                                                var hadGestureCommitted = false
                                                var isTwoFingerPan = currentEvent.changes.count { it.pressed } >= 2
                                                val initiallySuppressed = isTwoFingerPan || inMultiTouchCooldown || multiTouchSuppressedCb()
                                                if (isTwoFingerPan) {
                                                    isPianoTwoFingerPanning = true
                                                    lastEnvMultiTouchEndMs = downUptimeMs
                                                } else if (multiTouchSuppressedCb()) {
                                                    isTwoFingerPan = true
                                                    lastEnvMultiTouchEndMs = downUptimeMs
                                                }
                                                var moved = false
                                                var drawStarted = false
                                                var checkpointPushed = false
                                                var draggedPtIndex = -1
                                                var maxTravelPx = 0f
                                                var lastDrawnBeat = startRelBeat.coerceIn(0.0, clipLen)
                                                var lastDrawnVal = yToEnvValForParam(envParam, lastDrawnBeat, downPos.y)

                                                if (subMode == EnvelopeSubMode.POINTS && !initiallySuppressed) {
                                                    val hitRadiusPx = 22.dp.toPx()
                                                    draggedPtIndex = workingPoints.indexOfFirst { pt ->
                                                        val px = ((c0.startBeat + pt.beat) * beatPx).toFloat()
                                                        val py = envValToYForParam(envParam, pt.beat, pt.value)
                                                        Offset(px - downPos.x, py - downPos.y).getDistance() <= hitRadiusPx
                                                    }
                                                }

                                                try {
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val pressed = event.changes.filter { it.pressed }
                                                        if (pressed.isEmpty()) {
                                                            event.changes.forEach { chUp ->
                                                                val d = (chUp.position - downPos).getDistance()
                                                                if (d > maxTravelPx) maxTravelPx = d
                                                            }
                                                            if (isTwoFingerPan) {
                                                                isPianoTwoFingerPanning = false
                                                                lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                            } else if (!initiallySuppressed && !inMultiTouchCooldown && !multiTouchSuppressedCb() && insideActiveClip) {
                                                                if (subMode == EnvelopeSubMode.POINTS && !moved) {
                                                                    val tapDurationMs = SystemClock.uptimeMillis() - downUptimeMs
                                                                    if (draggedPtIndex >= 0 && maxTravelPx <= envTouchSlop) {
                                                                        val now = System.currentTimeMillis()
                                                                        if (now - lastEnvTapMs < 320L) {
                                                                            // Double-tap existing point -> Delete!
                                                                            lastEnvTapMs = 0L
                                                                            editStartCb()
                                                                            workingPoints.removeAt(draggedPtIndex)
                                                                            updateEnvelopePoints(envParam, workingPoints)
                                                                        } else {
                                                                            lastEnvTapMs = now
                                                                        }
                                                                    } else if (draggedPtIndex < 0 && tapDurationMs in 25L..450L && maxTravelPx <= envTouchSlop) {
                                                                        // Tap empty -> Add new breakpoint node!
                                                                        editStartCb()
                                                                        val snappedB = snapRelBeat(startRelBeat, clipLen)
                                                                        val nv = yToEnvValForParam(envParam, snappedB, downPos.y)
                                                                        workingPoints.add(EnvelopePoint(snappedB, nv))
                                                                        updateEnvelopePoints(envParam, workingPoints)
                                                                    }
                                                                }
                                                            }
                                                            activeEnvHud = null
                                                            break
                                                        }

                                                        if (pressed.size >= 2 || multiTouchSuppressedCb()) {
                                                            if (!isTwoFingerPan) {
                                                                isTwoFingerPan = true
                                                                if (pressed.size >= 2) {
                                                                    isPianoTwoFingerPanning = true
                                                                }
                                                                lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                                // Cancel any in-flight point creation/drag/freehand stroke and rollback
                                                                if (hadGestureCommitted) {
                                                                    workingPoints = pointsSnapshotBeforeGesture.toMutableList()
                                                                    updateEnvelopePoints(envParam, pointsSnapshotBeforeGesture)
                                                                    hadGestureCommitted = false
                                                                }
                                                                strokeSamples.clear()
                                                                draggedPtIndex = -1
                                                                moved = false
                                                                drawStarted = false
                                                                activeEnvHud = null
                                                            } else {
                                                                lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                            }
                                                            if (pressed.size >= 2) {
                                                                isPianoTwoFingerPanning = true
                                                                var sumDx = 0f; var sumDy = 0f
                                                                for (ch in pressed) {
                                                                    val d = ch.positionChange()
                                                                    sumDx += d.x; sumDy += d.y
                                                                    ch.consume()
                                                                }
                                                                val avgDx = sumDx / pressed.size
                                                                val avgDy = sumDy / pressed.size
                                                                if (abs(avgDx) > 0.2f || abs(avgDy) > 0.2f) {
                                                                    scope.launch {
                                                                        isProgrammaticPianoScroll = true
                                                                        try {
                                                                            horizontalScroll.scrollTo((horizontalScroll.value - avgDx.toInt()).coerceIn(0, horizontalScroll.maxValue))
                                                                        } finally {
                                                                            isProgrammaticPianoScroll = false
                                                                        }
                                                                        verticalScroll.scrollTo((verticalScroll.value - avgDy.toInt()).coerceIn(0, verticalScroll.maxValue))
                                                                    }
                                                                }
                                                            } else {
                                                                pressed.forEach { it.consume() }
                                                            }
                                                            continue
                                                        }
                                                        if (isTwoFingerPan || initiallySuppressed || inMultiTouchCooldown) {
                                                            pressed.forEach { it.consume() }
                                                            continue
                                                        }

                                                        val ch = pressed.first()
                                                        val curPos = ch.position
                                                        val elapsedMs = SystemClock.uptimeMillis() - downUptimeMs
                                                        val travelPx = (curPos - downPos).getDistance()
                                                        if (travelPx > maxTravelPx) maxTravelPx = travelPx
                                                        val disambiguated = (elapsedMs >= multiTouchDisambiguationMs && travelPx > 6f) ||
                                                            (elapsedMs >= 75L && travelPx > envTouchSlop * 1.45f)

                                                        if (subMode == EnvelopeSubMode.POINTS) {
                                                            if (!moved && disambiguated) {
                                                                if (draggedPtIndex >= 0 || insideActiveClip) {
                                                                    moved = true
                                                                    if (!checkpointPushed) {
                                                                        editStartCb()
                                                                        checkpointPushed = true
                                                                    }
                                                                    if (draggedPtIndex < 0 && insideActiveClip) {
                                                                        val snappedB = snapRelBeat(startRelBeat, clipLen)
                                                                        workingPoints.add(EnvelopePoint(snappedB, yToEnvValForParam(envParam, snappedB, downPos.y)))
                                                                        draggedPtIndex = workingPoints.lastIndex
                                                                    }
                                                                }
                                                            }
                                                            if (moved && draggedPtIndex in workingPoints.indices) {
                                                                ch.consume()
                                                                val relB = ((curPos.x / beatPx).toDouble() - c0.startBeat).coerceIn(0.0, clipLen)
                                                                val snappedB = snapRelBeat(relB, clipLen)
                                                                val nv = yToEnvValForParam(envParam, snappedB, curPos.y)
                                                                activeEnvHud = nv
                                                                workingPoints[draggedPtIndex] = EnvelopePoint(snappedB, nv)
                                                                hadGestureCommitted = true
                                                                updateEnvelopePoints(envParam, workingPoints)
                                                            }
                                                        } else if (subMode == EnvelopeSubMode.DRAW && insideActiveClip) {
                                                            if (!drawStarted && disambiguated) {
                                                                drawStarted = true
                                                                moved = true
                                                                if (!checkpointPushed) {
                                                                    editStartCb()
                                                                    checkpointPushed = true
                                                                }
                                                                val qB0 = (round(startRelBeat.coerceIn(0.0, clipLen) / drawStep) * drawStep).coerceIn(0.0, clipLen)
                                                                val v0 = yToEnvValForParam(envParam, qB0, downPos.y)
                                                                lastDrawnBeat = qB0
                                                                lastDrawnVal = v0
                                                                recordFreehandSegment(strokeSamples, qB0, v0, qB0, v0, drawStep, clipLen)
                                                            }
                                                            if (drawStarted) {
                                                                ch.consume()
                                                                val relB = ((curPos.x / beatPx).toDouble() - c0.startBeat).coerceIn(0.0, clipLen)
                                                                val qRelB = (round(relB / drawStep) * drawStep).coerceIn(0.0, clipLen)
                                                                val nv = yToEnvValForParam(envParam, qRelB, curPos.y)
                                                                activeEnvHud = nv
                                                                recordFreehandSegment(
                                                                    strokeSamples = strokeSamples,
                                                                    fromBeat = lastDrawnBeat,
                                                                    fromVal = lastDrawnVal,
                                                                    toBeat = qRelB,
                                                                    toVal = nv,
                                                                    stepBeats = drawStep,
                                                                    maxBeat = clipLen
                                                                )
                                                                workingPoints = applyFreehandStrokePreservingPrior(
                                                                    pointsSnapshotBeforeGesture = pointsSnapshotBeforeGesture,
                                                                    strokeSamples = strokeSamples,
                                                                    stepBeats = drawStep,
                                                                    maxBeat = clipLen,
                                                                    defaultVal = envDefaultVal
                                                                )
                                                                lastDrawnBeat = qRelB
                                                                lastDrawnVal = nv
                                                                hadGestureCommitted = true
                                                                updateEnvelopePoints(envParam, workingPoints)
                                                            }
                                                        }
                                                    }
                                                } finally {
                                                    if (isTwoFingerPan) {
                                                        isPianoTwoFingerPanning = false
                                                        lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                    }
                                                    activeEnvHud = null
                                                }
                                                return@awaitEachGesture
                                            }

                                            // ================= NOTE MODES (EDIT / PENCIL / VELOCITY) =================
                                            val downUptimeMs = SystemClock.uptimeMillis()
                                            val hitNote = if (startRelBeat >= 0.0) {
                                                c0.notes.firstOrNull { n ->
                                                    n.pitch == startPitch && startRelBeat >= n.startBeat && startRelBeat <= (n.startBeat + n.durationBeats)
                                                }
                                            } else null
                                            val otherClipAtDown = if (hitNote == null && !insideActiveClip) {
                                                latestOtherClips.firstOrNull { startSongBeat >= it.startBeat && startSongBeat <= it.endBeat }
                                            } else null
                                            val canCreateNoteAtDown = hitNote == null &&
                                                startRelBeat >= 0.0 &&
                                                startRelBeat < 512.0 &&
                                                otherClipAtDown == null

                                            val isSelectEmptyDoubleTapDown = modeNow == PianoRollMode.EDIT &&
                                                canCreateNoteAtDown &&
                                                lastEmptyTapMs > 0L &&
                                                (downUptimeMs - lastEmptyTapMs) <= 340L &&
                                                hypot(
                                                    (downPos.x - lastEmptyTapPos.x).toDouble(),
                                                    (downPos.y - lastEmptyTapPos.y).toDouble()
                                                ) <= 32.dp.toPx()

                                            var isTwoFingerPan = false
                                            var moved = false
                                            var longPressTriggered = false
                                            var checkpointPushed = false
                                            var dragMode = 0
                                            var origNotesMap: Map<Long, MidiNoteModel> = emptyMap()
                                            var targetIds: Set<Long> = emptySet()
                                            var pencilAnchorRel = 0.0
                                            var pencilPitch = startPitch
                                            var drawDraggedHorizontally = false
                                            var lastResizedDur = 0.0
                                            var accumX = 0f
                                            var accumY = 0f
                                            var lastNoteViewportX = downPos.x - horizontalScroll.value.toFloat()
                                            var lastNoteViewportY = downPos.y - verticalScroll.value.toFloat()
                                            val edgeZonePx = 44.dp.toPx()
                                            val minSpeedPx = 170.dp.toPx()
                                            val maxSpeedPx = 920.dp.toPx()
                                            var noteAutoScrollJob: Job? = null

                                            fun applyActiveNoteDrag(curPos: Offset) {
                                                when (dragMode) {
                                                    1 -> {
                                                        val rect = Rect(
                                                            left = min(downPos.x, curPos.x),
                                                            top = min(downPos.y, curPos.y),
                                                            right = max(downPos.x, curPos.x),
                                                            bottom = max(downPos.y, curPos.y)
                                                        )
                                                        marqueeRect = rect
                                                        val boxStartRel = (rect.left / beatPx).toDouble() - c0.startBeat
                                                        val boxEndRel = (rect.right / beatPx).toDouble() - c0.startBeat
                                                        val topRow = floor(rect.top / rowPx).toInt().coerceIn(0, pitches.lastIndex)
                                                        val botRow = floor(rect.bottom / rowPx).toInt().coerceIn(0, pitches.lastIndex)
                                                        selectedNoteIds = latestClip.notes.filter { n ->
                                                            val r = pToRow[n.pitch]
                                                            r != null && r in topRow..botRow &&
                                                                (n.startBeat + n.durationBeats) >= boxStartRel &&
                                                                n.startBeat <= boxEndRel
                                                        }.map { it.id }.toSet()
                                                    }
                                                    2 -> {
                                                        val deltaBeats = (accumX / beatPx).toDouble()
                                                        val deltaRows = round(accumY / rowPx).toInt()
                                                        val updated = latestClip.notes.map { n ->
                                                            val orig = origNotesMap[n.id] ?: return@map n
                                                            val origRow = pToRow[orig.pitch]
                                                            val newPitch = if (origRow != null) {
                                                                pitches[(origRow + deltaRows).coerceIn(0, pitches.lastIndex)]
                                                            } else {
                                                                (orig.pitch - deltaRows).coerceIn(minPitch, maxPitch)
                                                            }
                                                            val newStart = snapRelBeat(
                                                                orig.startBeat + deltaBeats,
                                                                (512.0 - orig.durationBeats).coerceAtLeast(0.0)
                                                            )
                                                            n.copy(pitch = newPitch, startBeat = newStart)
                                                        }
                                                        commitNotesWithAutoExpand(updated.sortedBy { it.startBeat }, latestClip)
                                                    }
                                                    3 -> {
                                                        val deltaBeats = (accumX / beatPx).toDouble()
                                                        val updated = latestClip.notes.map { n ->
                                                            val orig = origNotesMap[n.id] ?: return@map n
                                                            val newDur = snapDuration(
                                                                orig.durationBeats + deltaBeats,
                                                                (512.0 - orig.startBeat).coerceAtLeast(0.0625)
                                                            )
                                                            lastResizedDur = newDur
                                                            n.copy(durationBeats = newDur)
                                                        }
                                                        commitNotesWithAutoExpand(updated, latestClip)
                                                    }
                                                    4 -> {
                                                        val curRow = floor(curPos.y / rowPx).toInt().coerceIn(0, pitches.lastIndex)
                                                        val curPitch = pitches[curRow]
                                                        if (curPitch != pencilPitch && currentAudition) auditionCb(curPitch, 0.85f)
                                                        pencilPitch = curPitch
                                                        if (abs(accumX) > 6f) {
                                                            drawDraggedHorizontally = true
                                                        }
                                                        if (drawDraggedHorizontally) {
                                                            val curRel = ((curPos.x / beatPx).toDouble() - c0.startBeat).coerceIn(0.0, 512.0)
                                                            val minGridDur = if (currentSnapEnabled && currentGridSnap.beats > 0.0) currentGridSnap.beats else 0.0625
                                                            val startB: Double
                                                            val durB: Double
                                                            if (curRel >= pencilAnchorRel) {
                                                                startB = pencilAnchorRel
                                                                durB = snapDuration(
                                                                    curRel - pencilAnchorRel,
                                                                    (512.0 - pencilAnchorRel).coerceAtLeast(0.0625)
                                                                )
                                                            } else {
                                                                startB = snapRelBeat(curRel, pencilAnchorRel)
                                                                val endB = (pencilAnchorRel + minGridDur).coerceAtMost(512.0)
                                                                durB = (endB - startB).coerceIn(minGridDur, (512.0 - startB).coerceAtLeast(0.0625))
                                                            }
                                                            lastCreatedNoteDurationBeats = durB.coerceAtLeast(0.0625)
                                                            drawingNoteRel = drawingNoteRel?.copy(
                                                                pitch = curPitch,
                                                                startBeat = startB,
                                                                durationBeats = durB
                                                            )
                                                        } else {
                                                            drawingNoteRel = drawingNoteRel?.copy(pitch = curPitch)
                                                        }
                                                    }
                                                    5 -> {
                                                        val deltaVel = (-accumY / 150f)
                                                        var previewVel = 0.85f
                                                        val updated = latestClip.notes.map { n ->
                                                            val orig = origNotesMap[n.id] ?: return@map n
                                                            val nv = (orig.velocity + deltaVel).coerceIn(0.05f, 1.0f)
                                                            previewVel = nv
                                                            n.copy(velocity = nv)
                                                        }
                                                        activeVelocityHud = curPos to previewVel
                                                        notesCallback(updated)
                                                    }
                                                    6 -> {
                                                        val deltaBeats = (accumX / beatPx).toDouble()
                                                        val updated = latestClip.notes.map { n ->
                                                            val orig = origNotesMap[n.id] ?: return@map n
                                                            val origEnd = orig.startBeat + orig.durationBeats
                                                            val minDur = if (currentSnapEnabled && currentGridSnap.beats > 0.0) {
                                                                min(currentGridSnap.beats, origEnd.coerceAtLeast(0.0625))
                                                            } else {
                                                                0.0625
                                                            }.coerceAtLeast(0.0625)
                                                            val maxStart = (origEnd - minDur).coerceAtLeast(0.0)
                                                            val rawStart = (orig.startBeat + deltaBeats).coerceIn(0.0, maxStart)
                                                            val newStart = snapRelBeat(rawStart, maxStart).coerceIn(0.0, maxStart)
                                                            val newDur = (origEnd - newStart).coerceAtLeast(0.0625)
                                                            lastResizedDur = newDur
                                                            n.copy(startBeat = newStart, durationBeats = newDur)
                                                        }
                                                        commitNotesWithAutoExpand(updated.sortedBy { it.startBeat }, latestClip)
                                                    }
                                                }
                                            }

                                            fun ensureNoteAutoScrollRunning() {
                                                if (noteAutoScrollJob != null) return
                                                noteAutoScrollJob = scope.launch {
                                                    runEdgeAutoScrollLoop(
                                                        horizontalScroll = horizontalScroll,
                                                        viewportWidthProvider = { viewportWidthPx },
                                                        pointerViewportXProvider = {
                                                            if (moved && !isTwoFingerPan && (dragMode in 1..4 || dragMode == 6)) lastNoteViewportX else Float.NaN
                                                        },
                                                        edgeZonePx = edgeZonePx,
                                                        minSpeedPxPerSec = minSpeedPx,
                                                        maxSpeedPxPerSec = maxSpeedPx,
                                                        verticalScroll = verticalScroll,
                                                        viewportHeightProvider = { viewportHeightPx },
                                                        pointerViewportYProvider = {
                                                            if (moved && !isTwoFingerPan && (dragMode == 1 || dragMode == 2 || dragMode == 4)) {
                                                                lastNoteViewportY
                                                            } else Float.NaN
                                                        },
                                                        onProgrammaticScroll = { isProgrammaticPianoScroll = it },
                                                        onNearRightEnd = { extraBars = visibleBars + 16 },
                                                        onScrolled = { dx, dy ->
                                                            if (moved && !isTwoFingerPan && (dragMode in 1..4 || dragMode == 6)) {
                                                                accumX += dx
                                                                accumY += dy
                                                                val syntheticPos = Offset(
                                                                    (lastNoteViewportX + horizontalScroll.value.toFloat()).coerceAtLeast(0f),
                                                                    (lastNoteViewportY + verticalScroll.value.toFloat()).coerceAtLeast(0f)
                                                                )
                                                                applyActiveNoteDrag(syntheticPos)
                                                            }
                                                        }
                                                    )
                                                }
                                            }

                                            val startImmediateNoteDraw = (modeNow == PianoRollMode.PENCIL && canCreateNoteAtDown) || isSelectEmptyDoubleTapDown
                                            if (startImmediateNoteDraw) {
                                                lastEmptyTapMs = 0L
                                                lastTapNoteId = null
                                                dragMode = 4
                                                pencilAnchorRel = snapRelBeat(startRelBeat, 511.9375)
                                                pencilPitch = startPitch
                                                val initDur = lastCreatedNoteDurationBeats.coerceIn(
                                                    0.0625,
                                                    (512.0 - pencilAnchorRel).coerceAtLeast(0.0625)
                                                )
                                                val newId = MidiNoteIdGenerator.next()
                                                drawingNoteRel = MidiNoteModel(
                                                    id = newId,
                                                    pitch = startPitch,
                                                    startBeat = pencilAnchorRel,
                                                    durationBeats = initDur,
                                                    velocity = 0.85f
                                                )
                                                selectedNoteIds = setOf(newId)
                                                if (currentAudition) auditionCb(startPitch, 0.85f)
                                            }

                                            // Long-Press on any note (EDIT / PENCIL / VELOCITY) opens Single-Note Context Menu (Edit Lyric / Select / Cut / Copy / Paste / Duplicate / Delete)
                                            // instead of deleting the note!
                                            var longPressJob: Job? = if (hitNote != null) {
                                                scope.launch {
                                                    delay(420L)
                                                    if (!moved && !isTwoFingerPan) {
                                                        longPressTriggered = true
                                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                        selectedNoteIds = setOf(hitNote.id)
                                                        noteContextMenuNote = hitNote
                                                        val noteStartPx = ((c0.startBeat + hitNote.startBeat) * beatPx).toFloat()
                                                        val noteRowIdx = pToRow[hitNote.pitch] ?: startRow
                                                        val noteBottomPx = (noteRowIdx + 1) * rowPx
                                                        val minPadPx = 8.dp.toPx()
                                                        val maxAnchorXPx = (viewportWidthPx - 180.dp.toPx()).coerceAtLeast(minPadPx)
                                                        val maxAnchorYPx = (viewportHeightPx - 180.dp.toPx()).coerceAtLeast(minPadPx)
                                                        noteContextMenuAnchorPx = Offset(
                                                            (noteStartPx - horizontalScroll.value).coerceIn(minPadPx, maxAnchorXPx),
                                                            (noteBottomPx - verticalScroll.value).coerceIn(minPadPx, maxAnchorYPx)
                                                        )
                                                    }
                                                }
                                            } else null

                                            try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val pressed = event.changes.filter { it.pressed }

                                                if (pressed.isEmpty()) {
                                                    longPressJob?.cancel()
                                                    longPressJob = null
                                                    if (longPressTriggered) {
                                                        lastEmptyTapMs = 0L
                                                        break
                                                    }
                                                    if (!isTwoFingerPan) {
                                                        if (dragMode == 4) {
                                                            drawingNoteRel?.let { draft ->
                                                                if (drawDraggedHorizontally) {
                                                                    lastCreatedNoteDurationBeats = draft.durationBeats.coerceAtLeast(0.0625)
                                                                }
                                                                editStartCb()
                                                                selectedNoteIds = setOf(draft.id)
                                                                commitNotesWithAutoExpand(
                                                                    (latestClip.notes + draft).sortedBy { it.startBeat },
                                                                    latestClip
                                                                )
                                                            }
                                                            drawingNoteRel = null
                                                        } else if (dragMode == 3 || dragMode == 6) {
                                                            if (lastResizedDur > 0.0) {
                                                                lastCreatedNoteDurationBeats = lastResizedDur.coerceAtLeast(0.0625)
                                                            }
                                                            lastEmptyTapMs = 0L
                                                        } else if (dragMode == 1) {
                                                            marqueeRect = null
                                                            lastEmptyTapMs = 0L
                                                        } else if (dragMode == 2 || dragMode == 5) {
                                                            lastEmptyTapMs = 0L
                                                        } else if (!moved) {
                                                            val now = System.currentTimeMillis()
                                                            val nowUp = SystemClock.uptimeMillis()
                                                            val ghostHit = if (hitNote == null && latestShowGhost) {
                                                                latestGhostNotes.firstOrNull { g ->
                                                                    g.trackIndex >= 0 && g.clipId.isNotEmpty() &&
                                                                        g.pitch == startPitch &&
                                                                        startSongBeat >= g.startBeat &&
                                                                        startSongBeat <= (g.startBeat + g.durationBeats)
                                                                }
                                                            } else null

                                                            val otherClipNoteHit = if (hitNote == null && !insideActiveClip) {
                                                                latestOtherClips.firstOrNull { oc ->
                                                                    ClipArrangementOps.unrollClipNotes(oc).any { n ->
                                                                        n.pitch == startPitch &&
                                                                            startSongBeat >= (oc.startBeat + n.startBeat) &&
                                                                            startSongBeat <= (oc.startBeat + n.startBeat + n.durationBeats)
                                                                    }
                                                                }
                                                            } else null
                                                            val otherClipSpanHit = if (hitNote == null && !insideActiveClip) {
                                                                latestOtherClips.firstOrNull {
                                                                    startSongBeat >= it.startBeat && startSongBeat <= it.endBeat
                                                                }
                                                            } else null

                                                            if (hitNote != null) {
                                                                lastEmptyTapMs = 0L
                                                                if (modeNow == PianoRollMode.PENCIL) {
                                                                    editStartCb()
                                                                    selectedNoteIds = selectedNoteIds - hitNote.id
                                                                    notesCallback(latestClip.notes.filterNot { it.id == hitNote.id })
                                                                } else {
                                                                    val isDbl = (lastTapNoteId == hitNote.id && (now - lastTapTimeMs) < 300L)
                                                                    lastTapNoteId = hitNote.id
                                                                    lastTapTimeMs = now
                                                                    if (isDbl && modeNow == PianoRollMode.EDIT) {
                                                                        editStartCb()
                                                                        selectedNoteIds = selectedNoteIds - hitNote.id
                                                                        notesCallback(latestClip.notes.filterNot { it.id == hitNote.id })
                                                                    } else {
                                                                        selectedNoteIds = setOf(hitNote.id)
                                                                        if (currentAudition) auditionCb(hitNote.pitch, hitNote.velocity)
                                                                    }
                                                                }
                                                            } else if (!insideActiveClip && (otherClipNoteHit != null || otherClipSpanHit != null || (ghostHit != null && startRelBeat < 0.0))) {
                                                                lastEmptyTapMs = 0L
                                                                when {
                                                                    otherClipNoteHit != null -> {
                                                                        suppressNextAutoScrollClipId = otherClipNoteHit.id
                                                                        switchTrackClipCb(latestActiveTrackIdx, otherClipNoteHit.id)
                                                                    }
                                                                    ghostHit != null -> {
                                                                        suppressNextAutoScrollClipId = ghostHit.clipId
                                                                        switchTrackClipCb(ghostHit.trackIndex, ghostHit.clipId)
                                                                    }
                                                                    otherClipSpanHit != null -> {
                                                                        suppressNextAutoScrollClipId = otherClipSpanHit.id
                                                                        switchTrackClipCb(latestActiveTrackIdx, otherClipSpanHit.id)
                                                                    }
                                                                }
                                                            } else if (ghostHit != null) {
                                                                lastEmptyTapMs = 0L
                                                                suppressNextAutoScrollClipId = ghostHit.clipId
                                                                switchTrackClipCb(ghostHit.trackIndex, ghostHit.clipId)
                                                            } else {
                                                                selectedNoteIds = emptySet()
                                                                lastTapNoteId = null
                                                                if (modeNow == PianoRollMode.EDIT && canCreateNoteAtDown) {
                                                                    lastEmptyTapMs = nowUp
                                                                    lastEmptyTapPos = downPos
                                                                } else {
                                                                    lastEmptyTapMs = 0L
                                                                }
                                                            }
                                                        }
                                                    }
                                                    noteAutoScrollJob?.cancel()
                                                    noteAutoScrollJob = null
                                                    if (isTwoFingerPan) {
                                                        isPianoTwoFingerPanning = false
                                                        lastEmptyTapMs = 0L
                                                    }
                                                    activeVelocityHud = null
                                                    marqueeRect = null
                                                    drawingNoteRel = null
                                                    break
                                                }

                                                if (longPressTriggered) {
                                                    noteAutoScrollJob?.cancel()
                                                    noteAutoScrollJob = null
                                                    pressed.forEach { it.consume() }
                                                    continue
                                                }

                                                if (pressed.size >= 2) {
                                                    longPressJob?.cancel()
                                                    longPressJob = null
                                                    noteAutoScrollJob?.cancel()
                                                    noteAutoScrollJob = null
                                                    if (!isTwoFingerPan) {
                                                        isTwoFingerPan = true
                                                        isPianoTwoFingerPanning = true
                                                        dragMode = 0
                                                        lastEmptyTapMs = 0L
                                                        drawingNoteRel = null
                                                        marqueeRect = null
                                                        activeVelocityHud = null
                                                    }
                                                    var sumDx = 0f
                                                    var sumDy = 0f
                                                    for (ch in pressed) {
                                                        val d = ch.positionChange()
                                                        sumDx += d.x
                                                        sumDy += d.y
                                                        ch.consume()
                                                    }
                                                    val avgDx = sumDx / pressed.size
                                                    val avgDy = sumDy / pressed.size
                                                    if (abs(avgDx) > 0.2f || abs(avgDy) > 0.2f) {
                                                        scope.launch {
                                                            isProgrammaticPianoScroll = true
                                                            try {
                                                                horizontalScroll.scrollTo((horizontalScroll.value - avgDx.toInt()).coerceIn(0, horizontalScroll.maxValue))
                                                            } finally {
                                                                isProgrammaticPianoScroll = false
                                                            }
                                                            verticalScroll.scrollTo((verticalScroll.value - avgDy.toInt()).coerceIn(0, verticalScroll.maxValue))
                                                        }
                                                    }
                                                    continue
                                                }

                                                if (isTwoFingerPan) {
                                                    pressed.forEach { it.consume() }
                                                    continue
                                                }

                                                val ch = pressed.first()
                                                val delta = ch.positionChange()
                                                accumX += delta.x
                                                accumY += delta.y
                                                if (!moved && (abs(accumX) > 6f || abs(accumY) > 6f)) {
                                                    longPressJob?.cancel()
                                                    longPressJob = null
                                                    moved = true
                                                    if (dragMode == 0) {
                                                        if (hitNote != null) {
                                                            targetIds = if (hitNote.id in selectedNoteIds) selectedNoteIds else setOf(hitNote.id)
                                                            selectedNoteIds = targetIds
                                                            origNotesMap = latestClip.notes.filter { it.id in targetIds }.associateBy { it.id }
                                                            val leftEdgePx = ((c0.startBeat + hitNote.startBeat) * beatPx).toFloat()
                                                            val rightEdgePx = ((c0.startBeat + hitNote.startBeat + hitNote.durationBeats) * beatPx).toFloat()
                                                            val noteWidthPx = (rightEdgePx - leftEdgePx).coerceAtLeast(1f)
                                                            val edgeHitPx = min(18.dp.toPx(), noteWidthPx * 0.34f)
                                                            // Edge drag resizes the whole selection, so the handle zone must be
                                                            // honoured for multi-note selections as well as a single note.
                                                            dragMode = when {
                                                                modeNow == PianoRollMode.VELOCITY -> 5
                                                                (rightEdgePx - downPos.x) <= edgeHitPx -> 3
                                                                (downPos.x - leftEdgePx) <= edgeHitPx -> 6
                                                                else -> 2
                                                            }
                                                            if (!checkpointPushed) {
                                                                editStartCb()
                                                                checkpointPushed = true
                                                            }
                                                        } else {
                                                            dragMode = 1
                                                        }
                                                    }
                                                }

                                                if (moved) {
                                                    ch.consume()
                                                    val curPos = ch.position
                                                    lastNoteViewportX = curPos.x - horizontalScroll.value.toFloat()
                                                    lastNoteViewportY = curPos.y - verticalScroll.value.toFloat()
                                                    if (dragMode in 1..4 || dragMode == 6) {
                                                        ensureNoteAutoScrollRunning()
                                                    }
                                                    applyActiveNoteDrag(curPos)
                                                }
                                            }
                                            } finally {
                                                noteAutoScrollJob?.cancel()
                                                noteAutoScrollJob = null
                                            }
                                        }
                                    }
                            ) {
                                val activeStartX = (clip.startBeat * beatPx).toFloat()
                                val activeEndX = ((clip.startBeat + clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats)) * beatPx).toFloat()

                                // 1. Pure Clean Black/White Pitch Rows (ZERO color tinting when Scale is enabled!)
                                for (r in visiblePitches.indices) {
                                    val pitch = visiblePitches[r]
                                    val y = r * rowPx
                                    val rowBg = if (isBlackPitch(pitch)) {
                                        if (p.isLight) Color.Black.copy(alpha = 0.045f) else Color.Black.copy(alpha = 0.20f)
                                    } else {
                                        Color.Transparent
                                    }
                                    drawRect(rowBg, Offset(0f, y), Size(size.width, rowPx))
                                    drawLine(p.gridSubLine, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.5f)
                                }

                                // 2. Dim Outside-of-Active-Clip Regions
                                val outsideShade = if (p.isLight) Color.Black.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.34f)
                                if (activeStartX > 0f) drawRect(outsideShade, Offset(0f, 0f), Size(activeStartX, size.height))
                                if (activeEndX < size.width) drawRect(outsideShade, Offset(activeEndX, 0f), Size(size.width - activeEndX, size.height))

                                // 3. Vertical Subdivision Grid honoring Clip-Local Time Signature!
                                val step = if (gridSnap.beats > 0.0) gridSnap.beats else 0.25
                                val totalSteps = ceil(totalSongBeats / step).toInt()
                                for (st in 0..totalSteps) {
                                    val beat = st * step
                                    val x = (beat * beatPx).toFloat()
                                    val modBar = beat % clipBeatsPerBar
                                    val isBar = modBar < 1e-3 || abs(modBar - clipBeatsPerBar) < 1e-3
                                    val modBeat = beat % clipBeatStep
                                    val isBeat = modBeat < 1e-3 || abs(modBeat - clipBeatStep) < 1e-3
                                    drawLine(
                                        color = when {
                                            isBar -> p.gridBarLine
                                            isBeat -> p.gridBeatLine
                                            else -> p.gridSubLine
                                        },
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height),
                                        strokeWidth = if (isBar) 1.dp.toPx() else 0.5.dp.toPx()
                                    )
                                }

                                drawLine(clipColor.copy(alpha = 0.7f), Offset(activeStartX, 0f), Offset(activeStartX, size.height), strokeWidth = 1.4.dp.toPx())
                                drawLine(clipColor.copy(alpha = 0.7f), Offset(activeEndX, 0f), Offset(activeEndX, size.height), strokeWidth = 1.4.dp.toPx())

                                // 4a. Same-Track Other Clips
                                for (oc in sameTrackOtherClips) {
                                    val oCol = Color(oc.colorHex)
                                    for (n in ClipArrangementOps.unrollClipNotes(oc)) {
                                        val row = pitchToRow[n.pitch] ?: continue
                                        val x = ((oc.startBeat + n.startBeat) * beatPx).toFloat()
                                        val w = (n.durationBeats * beatPx).toFloat().coerceAtLeast(4.dp.toPx())
                                        val y = row * rowPx + 1.5.dp.toPx()
                                        val h = (rowPx - 3.dp.toPx()).coerceAtLeast(3.dp.toPx())
                                        drawRoundRect(oCol.copy(alpha = 0.28f), Offset(x, y), Size(w, h), CornerRadius(3.5.dp.toPx()))
                                        drawRoundRect(oCol.copy(alpha = 0.55f), Offset(x, y), Size(w, h), CornerRadius(3.5.dp.toPx()), Stroke(0.8.dp.toPx()))
                                    }
                                }

                                // 4b. Other Tracks' Ghost Notes
                                if (showGhostNotes) {
                                    for (g in ghostNotesSongTimeline) {
                                        val row = pitchToRow[g.pitch] ?: continue
                                        val gCol = Color(g.colorHex)
                                        val x = (g.startBeat * beatPx).toFloat()
                                        val w = (g.durationBeats * beatPx).toFloat().coerceAtLeast(4.dp.toPx())
                                        val y = row * rowPx + 1.5.dp.toPx()
                                        val h = (rowPx - 3.dp.toPx()).coerceAtLeast(3.dp.toPx())
                                        drawRoundRect(gCol.copy(alpha = 0.22f), Offset(x, y), Size(w, h), CornerRadius(3.5.dp.toPx()))
                                        drawRoundRect(gCol.copy(alpha = 0.42f), Offset(x, y), Size(w, h), CornerRadius(3.5.dp.toPx()), Stroke(0.7.dp.toPx()))
                                    }
                                }

                                // 4c. Translucent Rendered Vocal Waveform Backdrop (Vocal Track + Wave+F0 enabled)
                                if (isVocalTrack && showVocalWaveform && vocalWaveformPeaks.isNotEmpty()) {
                                    val waveEndX = ((clip.startBeat + clip.lengthBeats.coerceAtLeast(0.25)) * beatPx).toFloat()
                                    val waveSpanW = (waveEndX - activeStartX).coerceAtLeast(1f)
                                    val waveCenterY = if (clip.notes.isNotEmpty()) {
                                        val avgPitch = (clip.notes.minOf { it.pitch } + clip.notes.maxOf { it.pitch }) * 0.5f
                                        pitchFloatToCanvasY(avgPitch, visiblePitches, rowPx)
                                    } else {
                                        verticalScroll.value.toFloat() + viewportHeightPx * 0.5f
                                    }
                                    val waveHalfH = (rowPx * 4.5f)
                                        .coerceIn(32.dp.toPx(), (viewportHeightPx * 0.30f).coerceAtLeast(44.dp.toPx()))
                                    val maxBuckets = min(vocalWaveformPeaks.size, 240).coerceAtLeast(2)
                                    val upperPath = Path()
                                    val fillPath = Path()
                                    val lowerXs = FloatArray(maxBuckets)
                                    val lowerYs = FloatArray(maxBuckets)
                                    val peakCount = vocalWaveformPeaks.size
                                    for (i in 0 until maxBuckets) {
                                        val idxStart = (i.toLong() * peakCount / maxBuckets).toInt().coerceIn(0, peakCount - 1)
                                        val idxEnd = (((i + 1).toLong() * peakCount) / maxBuckets).toInt().coerceIn(idxStart + 1, peakCount)
                                        var pk = 0f
                                        for (j in idxStart until idxEnd) {
                                            val v = abs(vocalWaveformPeaks[j])
                                            if (v > pk) pk = v
                                        }
                                        val amp = pk.coerceIn(0f, 1f) * waveHalfH
                                        val frac = i.toFloat() / (maxBuckets - 1).coerceAtLeast(1)
                                        val wx = activeStartX + frac * waveSpanW
                                        val topY = waveCenterY - amp
                                        val botY = waveCenterY + amp
                                        lowerXs[i] = wx
                                        lowerYs[i] = botY
                                        if (i == 0) {
                                            upperPath.moveTo(wx, topY)
                                            fillPath.moveTo(wx, topY)
                                        } else {
                                            upperPath.lineTo(wx, topY)
                                            fillPath.lineTo(wx, topY)
                                        }
                                    }
                                    val lowerPath = Path()
                                    for (i in (maxBuckets - 1) downTo 0) {
                                        fillPath.lineTo(lowerXs[i], lowerYs[i])
                                        if (i == maxBuckets - 1) lowerPath.moveTo(lowerXs[i], lowerYs[i])
                                        else lowerPath.lineTo(lowerXs[i], lowerYs[i])
                                    }
                                    fillPath.close()

                                    val waveTint = p.accentVocal
                                    drawLine(
                                        color = waveTint.copy(alpha = 0.14f),
                                        start = Offset(activeStartX, waveCenterY),
                                        end = Offset(waveEndX, waveCenterY),
                                        strokeWidth = 0.8.dp.toPx()
                                    )
                                    drawPath(
                                        path = fillPath,
                                        color = waveTint.copy(alpha = if (p.isLight) 0.16f else 0.14f)
                                    )
                                    drawPath(
                                        path = upperPath,
                                        color = waveTint.copy(alpha = if (p.isLight) 0.34f else 0.30f),
                                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    drawPath(
                                        path = lowerPath,
                                        color = waveTint.copy(alpha = if (p.isLight) 0.34f else 0.30f),
                                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }

                                // 5. Active Clip Notes (slightly dimmed when editing Envelope overlay above them!)
                                val noteDimFactor = if (mode == PianoRollMode.ENVELOPE) 0.48f else 1.0f
                                fun drawActiveNote(n: MidiNoteModel, isDraft: Boolean) {
                                    val row = pitchToRow[n.pitch] ?: return
                                    val x = ((clip.startBeat + n.startBeat) * beatPx).toFloat()
                                    val w = (n.durationBeats * beatPx).toFloat().coerceAtLeast(6.dp.toPx())
                                    val y = row * rowPx + 1.2.dp.toPx()
                                    val h = (rowPx - 2.4.dp.toPx()).coerceAtLeast(4.dp.toPx())
                                    val isSel = (n.id in selectedNoteIds) || isDraft
                                    val velOpacity = (0.16f + n.velocity.coerceIn(0f, 1f) * 0.84f) * noteDimFactor

                                    drawRoundRect(
                                        color = if (isDraft) p.accentSecondary.copy(alpha = 0.90f) else clipColor.copy(alpha = velOpacity),
                                        topLeft = Offset(x, y),
                                        size = Size(w, h),
                                        cornerRadius = CornerRadius(4.dp.toPx())
                                    )
                                    drawRoundRect(
                                        color = if (isSel && mode != PianoRollMode.ENVELOPE) Color.White else clipColor.copy(alpha = (velOpacity + 0.18f).coerceAtMost(1f)),
                                        topLeft = Offset(x, y),
                                        size = Size(w, h),
                                        cornerRadius = CornerRadius(4.dp.toPx()),
                                        style = Stroke(width = if (isSel && mode != PianoRollMode.ENVELOPE) 1.6.dp.toPx() else 0.9.dp.toPx())
                                    )
                                    if (n.lyric.isNotEmpty() && w >= 12.dp.toPx()) {
                                        lyricPaint.textSize = (h * 0.66f).coerceIn(9.dp.toPx(), 13.dp.toPx())
                                        lyricPaint.color = Color.White.copy(alpha = 0.96f).toArgb()
                                        val baseline = y + (h + lyricPaint.textSize * 0.72f) * 0.5f
                                        drawContext.canvas.nativeCanvas.drawText(
                                            n.lyric.take(6),
                                            x + 4.dp.toPx(),
                                            baseline,
                                            lyricPaint
                                        )
                                    }
                                }

                                for (n in clip.notes) drawActiveNote(n, false)
                                drawingNoteRel?.let { drawActiveNote(it, true) }

                                // 5b. Continuous Vocal F0 Pitch Contour Trace (visible even outside Envelope Mode!)
                                if (
                                    isVocalTrack &&
                                    showVocalWaveform &&
                                    clip.notes.isNotEmpty() &&
                                    !(mode == PianoRollMode.ENVELOPE && selectedEnvParam == EnvelopeParamType.PITCH_BEND)
                                ) {
                                    val clipLenLocal = clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats).coerceAtLeast(1.0)
                                    val minNoteBeat = clip.notes.minOf { it.startBeat }.coerceIn(0.0, clipLenLocal)
                                    val maxNoteBeat = clip.notes.maxOf { it.startBeat + it.durationBeats }.coerceIn(minNoteBeat, clipLenLocal)
                                    val pitchBendPts = clip.envelopes
                                        .firstOrNull { it.param == EnvelopeParamType.PITCH_BEND }
                                        ?.points
                                        ?.sortedBy { it.beat }
                                        .orEmpty()

                                    val traceBeats = sortedSetOf<Double>()
                                    val traceStep = 0.08
                                    var bCur = minNoteBeat
                                    while (bCur <= maxNoteBeat + 1e-6) {
                                        traceBeats.add(bCur.coerceAtMost(maxNoteBeat))
                                        bCur += traceStep
                                    }
                                    traceBeats.add(maxNoteBeat)
                                    for (n in clip.notes) {
                                        traceBeats.add(n.startBeat.coerceIn(minNoteBeat, maxNoteBeat))
                                        traceBeats.add((n.startBeat + n.durationBeats).coerceIn(minNoteBeat, maxNoteBeat))
                                    }
                                    if (pitchBendPts.isNotEmpty() && pitchBendPts.first().beat > 0.002) {
                                        val preFirst = (pitchBendPts.first().beat - 0.002).coerceAtLeast(0.0)
                                        if (preFirst in minNoteBeat..maxNoteBeat) {
                                            traceBeats.add(preFirst)
                                        }
                                    }
                                    for (i in pitchBendPts.indices) {
                                        val pt = pitchBendPts[i]
                                        if (pt.beat in minNoteBeat..maxNoteBeat) {
                                            traceBeats.add(pt.beat)
                                        }
                                        if (i > 0 && abs(pt.beat - pitchBendPts[i - 1].beat) < 0.005) {
                                            val preStep = (pitchBendPts[i - 1].beat - 0.002).coerceAtLeast(0.0)
                                            if (preStep in minNoteBeat..maxNoteBeat) {
                                                traceBeats.add(preStep)
                                            }
                                        }
                                    }

                                    val f0Path = Path()
                                    var firstF0 = true
                                    for (rb in traceBeats) {
                                        val px = ((clip.startBeat + rb) * beatPx).toFloat()
                                        val bendVal = sampleEnvPointsLinear(pitchBendPts, rb, 0.5f)
                                        val actualP = basePitchAtBeat(clip.notes, rb) + (bendVal - 0.5f) * 24f
                                        val py = pitchFloatToCanvasY(actualP, visiblePitches, rowPx)
                                        if (firstF0) {
                                            f0Path.moveTo(px, py)
                                            firstF0 = false
                                        } else {
                                            f0Path.lineTo(px, py)
                                        }
                                    }
                                    drawPath(
                                        path = f0Path,
                                        color = p.accentPlay.copy(alpha = 0.24f),
                                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    drawPath(
                                        path = f0Path,
                                        color = p.accentPlay.copy(alpha = 0.88f),
                                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }

                                // 6. AUTOMATION ENVELOPE OVERLAY DIRECTLY ABOVE NOTES!
                                if (mode == PianoRollMode.ENVELOPE) {
                                    if (selectedEnvParam == EnvelopeParamType.PITCH_BEND) {
                                        // 1:1 Piano-Roll-Aligned Pitch Contour Curve (OpenUtau / SynthV style!)
                                        val clipLenLocal = clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats).coerceAtLeast(1.0)
                                        val sortedEnvPts = activeEnvPoints.sortedBy { it.beat }

                                        // Sample dense beat grid + note boundaries + envelope breakpoints for accurate pitch curve
                                        val sampleBeats = sortedSetOf<Double>()
                                        val stepB = 0.08
                                        var bCur = 0.0
                                        while (bCur <= clipLenLocal + 1e-6) {
                                            sampleBeats.add(bCur.coerceAtMost(clipLenLocal))
                                            bCur += stepB
                                        }
                                        sampleBeats.add(clipLenLocal)
                                        for (n in clip.notes) {
                                            sampleBeats.add(n.startBeat.coerceIn(0.0, clipLenLocal))
                                            sampleBeats.add((n.startBeat + n.durationBeats).coerceIn(0.0, clipLenLocal))
                                        }
                                        if (sortedEnvPts.isNotEmpty() && sortedEnvPts.first().beat > 0.002) {
                                            sampleBeats.add((sortedEnvPts.first().beat - 0.002).coerceIn(0.0, clipLenLocal))
                                        }
                                        for (i in sortedEnvPts.indices) {
                                            val pt = sortedEnvPts[i]
                                            sampleBeats.add(pt.beat.coerceIn(0.0, clipLenLocal))
                                            if (i > 0 && abs(pt.beat - sortedEnvPts[i - 1].beat) < 0.005) {
                                                sampleBeats.add((sortedEnvPts[i - 1].beat - 0.002).coerceIn(0.0, clipLenLocal))
                                            }
                                        }

                                        // 6a. Subtle dashed unbent reference pitch contour running through note centers
                                        val basePath = Path()
                                        var firstBase = true
                                        for (rb in sampleBeats) {
                                            val px = ((clip.startBeat + rb) * beatPx).toFloat()
                                            val py = pitchFloatToCanvasY(basePitchAtBeat(clip.notes, rb), visiblePitches, rowPx)
                                            if (firstBase) {
                                                basePath.moveTo(px, py)
                                                firstBase = false
                                            } else {
                                                basePath.lineTo(px, py)
                                            }
                                        }
                                        drawPath(
                                            path = basePath,
                                            color = Color.White.copy(alpha = 0.30f),
                                            style = Stroke(
                                                width = 1.2.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                                            )
                                        )

                                        // 6b. Active bent pitch curve aligned 1:1 to piano keys!
                                        val pitchPath = Path()
                                        var firstPitch = true
                                        for (rb in sampleBeats) {
                                            val px = ((clip.startBeat + rb) * beatPx).toFloat()
                                            val bendVal = sampleEnvPointsLinear(sortedEnvPts, rb, 0.5f)
                                            val actualP = basePitchAtBeat(clip.notes, rb) + (bendVal - 0.5f) * 24f
                                            val py = pitchFloatToCanvasY(actualP, visiblePitches, rowPx)
                                            if (firstPitch) {
                                                pitchPath.moveTo(px, py)
                                                firstPitch = false
                                            } else {
                                                pitchPath.lineTo(px, py)
                                            }
                                        }
                                        drawPath(
                                            path = pitchPath,
                                            color = p.accentPlay,
                                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                        )

                                        // 6c. Breakpoint nodes right on the pitch curve
                                        val nodeR = if (envSubMode == EnvelopeSubMode.POINTS) 5.5.dp.toPx() else 2.6.dp.toPx()
                                        for (pt in sortedEnvPts) {
                                            val px = ((clip.startBeat + pt.beat) * beatPx).toFloat()
                                            val actualP = basePitchAtBeat(clip.notes, pt.beat) + (pt.value - 0.5f) * 24f
                                            val py = pitchFloatToCanvasY(actualP, visiblePitches, rowPx)
                                            drawCircle(p.bgCanvas, radius = nodeR + 1.4.dp.toPx(), center = Offset(px, py))
                                            drawCircle(p.accentPlay, radius = nodeR, center = Offset(px, py))
                                            if (envSubMode == EnvelopeSubMode.POINTS) {
                                                drawCircle(Color.White, radius = nodeR * 0.42f, center = Offset(px, py))
                                            }
                                        }
                                    } else {
                                        val envPad = 14.dp.toPx()
                                        val topY = verticalScroll.value.toFloat() + envPad
                                        val usableH = (viewportHeightPx - envPad * 2f).coerceAtLeast(24f)
                                        val bottomY = topY + usableH
                                        fun valToY(v: Float) = topY + (1f - v.coerceIn(0f, 1f)) * usableH
                                        val curveCol = if (selectedEnvParam in vocalOnlyEnvParams) p.accentVocal else p.accentPlay

                                        // Reference 0%, 50%, 100% dashed/hairline guides across active clip
                                        for (ref in listOf(0f, 0.5f, 1f)) {
                                            val ry = valToY(ref)
                                            drawLine(
                                                color = curveCol.copy(alpha = if (ref == 0.5f) 0.24f else 0.14f),
                                                start = Offset(activeStartX, ry),
                                                end = Offset(activeEndX, ry),
                                                strokeWidth = 1.dp.toPx()
                                            )
                                        }

                                        if (activeEnvPoints.isNotEmpty()) {
                                            val sortedPts = activeEnvPoints.sortedBy { it.beat }
                                            val baseLineY = valToY(defaultEnvValue(selectedEnvParam))
                                            val firstPtX = ((clip.startBeat + sortedPts.first().beat) * beatPx).toFloat().coerceIn(activeStartX, activeEndX)
                                            val firstPtY = valToY(sortedPts.first().value)

                                            if (firstPtX > activeStartX + 0.5f) {
                                                drawLine(
                                                    color = curveCol.copy(alpha = 0.42f),
                                                    start = Offset(activeStartX, baseLineY),
                                                    end = Offset(firstPtX, baseLineY),
                                                    strokeWidth = 1.5.dp.toPx(),
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                                                )
                                            }

                                            val linePath = Path()
                                            val fillPath = Path()
                                            if (firstPtX > activeStartX + 0.5f) {
                                                linePath.moveTo(firstPtX, baseLineY)
                                                linePath.lineTo(firstPtX, firstPtY)
                                            } else {
                                                linePath.moveTo(firstPtX, firstPtY)
                                            }
                                            fillPath.moveTo(firstPtX, bottomY)
                                            fillPath.lineTo(firstPtX, firstPtY)

                                            for (pt in sortedPts) {
                                                val px = ((clip.startBeat + pt.beat) * beatPx).toFloat()
                                                val py = valToY(pt.value)
                                                linePath.lineTo(px, py)
                                                fillPath.lineTo(px, py)
                                            }
                                            val lastY = valToY(sortedPts.last().value)
                                            linePath.lineTo(activeEndX, lastY)
                                            fillPath.lineTo(activeEndX, lastY)
                                            fillPath.lineTo(activeEndX, bottomY)
                                            fillPath.close()

                                            drawPath(
                                                path = fillPath,
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(curveCol.copy(alpha = 0.24f), curveCol.copy(alpha = 0.03f)),
                                                    startY = topY,
                                                    endY = bottomY
                                                )
                                            )
                                            drawPath(
                                                path = linePath,
                                                color = curveCol,
                                                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )

                                            // Breakpoint nodes (larger & prominent in Points mode)
                                            val nodeR = if (envSubMode == EnvelopeSubMode.POINTS) 5.5.dp.toPx() else 2.5.dp.toPx()
                                            for (pt in sortedPts) {
                                                val px = ((clip.startBeat + pt.beat) * beatPx).toFloat()
                                                val py = valToY(pt.value)
                                                drawCircle(p.bgCanvas, radius = nodeR + 1.4.dp.toPx(), center = Offset(px, py))
                                                drawCircle(curveCol, radius = nodeR, center = Offset(px, py))
                                                if (envSubMode == EnvelopeSubMode.POINTS) {
                                                    drawCircle(Color.White, radius = nodeR * 0.42f, center = Offset(px, py))
                                                }
                                            }
                                        } else {
                                            // Default flat 50% baseline hint when empty
                                            val midY = valToY(0.5f)
                                            drawLine(
                                                color = curveCol.copy(alpha = 0.45f),
                                                start = Offset(activeStartX, midY),
                                                end = Offset(activeEndX, midY),
                                                strokeWidth = 1.6.dp.toPx()
                                            )
                                        }
                                    }
                                }

                                // 7. Marquee Selection Box
                                if (mode != PianoRollMode.HAND && mode != PianoRollMode.ENVELOPE) {
                                    marqueeRect?.let { r ->
                                        val marqueeCorner = CornerRadius(p.scaledRadius(4.dp).toPx())
                                        drawRoundRect(p.accentPrimary.copy(alpha = 0.16f), Offset(r.left, r.top), Size(r.width, r.height), marqueeCorner)
                                        drawRoundRect(p.accentPrimary.copy(alpha = 0.90f), Offset(r.left, r.top), Size(r.width, r.height), marqueeCorner, Stroke(1.2.dp.toPx()))
                                    }
                                }
                            }

                            // 8. Dedicated 120fps Playhead Overlay Canvas (isolated from heavy grid/notes/vocal waveform Canvas!)
                            Canvas(
                                modifier = Modifier
                                    .width(gridWidthDp)
                                    .height(gridHeightDp)
                            ) {
                                val playX = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
                                drawLine(p.playheadLine, Offset(playX, 0f), Offset(playX, size.height), strokeWidth = 1.6.dp.toPx())
                            }
                        }

                        // Velocity drag HUD badge (viewport-aligned)
                        if (mode != PianoRollMode.HAND) {
                            activeVelocityHud?.let { (_, vel) ->
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .clip(StudioRoundedShape(10.dp))
                                        .background(p.bgElevated.copy(alpha = 0.94f))
                                        .glassBorder(StudioRoundedShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "VEL ${(vel * 127).toInt()} (${(vel * 100).toInt()}%)",
                                        color = p.accentAmber,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Envelope drag HUD badge (viewport-aligned)
                        activeEnvHud?.let { v ->
                            val hudValText = if (selectedDevice != null) "${(v * 100).toInt()}%" else formatEnvValueLabel(selectedEnvParam, v)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .clip(StudioRoundedShape(10.dp))
                                    .background(p.bgElevated.copy(alpha = 0.94f))
                                    .glassBorder(StudioRoundedShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${selectedDevice?.let { d -> deviceParamChoices.firstOrNull { it.id == "dev:${d.first}:${d.second}" }?.label } ?: s.envParamName(selectedEnvParam)} $hudValText",
                                    color = p.accentPlay,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Long-Press Single-Note Context Menu (viewport-anchored right next to pressed note!)
                        noteContextMenuNote?.let { targetNote ->
                            val minPadDp = 8.dp
                            val maxAnchorXDp = with(density) { (viewportWidthPx.toDp() - 180.dp).coerceAtLeast(minPadDp) }
                            val maxAnchorYDp = with(density) { (viewportHeightPx.toDp() - 180.dp).coerceAtLeast(minPadDp) }
                            val anchorX = with(density) { noteContextMenuAnchorPx.x.toDp().coerceIn(minPadDp, maxAnchorXDp) }
                            val anchorY = with(density) { noteContextMenuAnchorPx.y.toDp().coerceIn(minPadDp, maxAnchorYDp) }
                            Box(modifier = Modifier.offset(x = anchorX, y = anchorY)) {
                                StudioDropdownMenu(
                                    expanded = true,
                                    onDismissRequest = { noteContextMenuNote = null }
                                ) {
                                    val pitchLbl = "${PITCH_NAMES[targetNote.pitch % 12]}${targetNote.pitch / 12 - 1}"
                                    val noteTitle = "$pitchLbl${if (targetNote.lyric.isNotBlank()) " · ${targetNote.lyric}" else ""}"
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isZhUi) "编辑单音符歌词 ($noteTitle)" else "Edit Note Lyric ($noteTitle)",
                                                color = p.accentVocal,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            selectedNoteIds = setOf(targetNote.id)
                                            lyricDialogSingleNoteId = targetNote.id
                                            lyricInputText = targetNote.lyric
                                            showLyricDialog = true
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isZhUi) "单独选中此音符" else "Select Only This Note",
                                                color = p.textPrimary,
                                                fontSize = 12.sp
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            selectedNoteIds = setOf(targetNote.id)
                                            if (currentAudition) auditionCb(targetNote.pitch, targetNote.velocity)
                                        }
                                    )
                                    HorizontalDivider(color = p.borderHairline)
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Default.ContentCut, null, tint = p.accentPrimary, modifier = Modifier.size(15.dp))
                                        },
                                        text = {
                                            Text(
                                                text = if (isZhUi) "剪切" else "Cut",
                                                color = p.textPrimary,
                                                fontSize = 12.sp
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            cutSelectedNotes(explicitTarget = targetNote)
                                        }
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Default.ContentCopy, null, tint = p.accentSecondary, modifier = Modifier.size(15.dp))
                                        },
                                        text = {
                                            Text(
                                                text = if (isZhUi) "复制" else "Copy",
                                                color = p.textPrimary,
                                                fontSize = 12.sp
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            copySelectedNotes(explicitTarget = targetNote)
                                        }
                                    )
                                    DropdownMenuItem(
                                        enabled = activeClipboard.isNotEmpty(),
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.ContentPaste,
                                                null,
                                                tint = if (activeClipboard.isNotEmpty()) p.accentPlay else p.textMuted.copy(alpha = 0.45f),
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = if (isZhUi) "粘贴" else "Paste",
                                                color = if (activeClipboard.isNotEmpty()) p.textPrimary else p.textMuted.copy(alpha = 0.5f),
                                                fontSize = 12.sp
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            pasteNotesAtPlayhead()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isZhUi) "创建副本" else "Duplicate Note",
                                                color = p.textPrimary,
                                                fontSize = 12.sp
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            val dupStart = (targetNote.startBeat + targetNote.durationBeats).coerceAtMost(511.9375)
                                            val dupDur = targetNote.durationBeats.coerceIn(0.0625, (512.0 - dupStart).coerceAtLeast(0.0625))
                                            val dup = targetNote.copy(
                                                id = MidiNoteIdGenerator.next(),
                                                startBeat = dupStart,
                                                durationBeats = dupDur
                                            )
                                            editStartCb()
                                            selectedNoteIds = setOf(dup.id)
                                            commitNotesWithAutoExpand((latestClip.notes + dup).sortedBy { it.startBeat }, latestClip)
                                        }
                                    )
                                    HorizontalDivider(color = p.borderHairline)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isZhUi) "删除此音符" else "Delete Note",
                                                color = p.accentArm,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        },
                                        onClick = {
                                            noteContextMenuNote = null
                                            editStartCb()
                                            selectedNoteIds = selectedNoteIds - targetNote.id
                                            notesCallback(latestClip.notes.filterNot { it.id == targetNote.id })
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (mode == PianoRollMode.ENVELOPE) {
                    val orderedEnvParams = if (isVocalTrack) {
                        listOf(
                            EnvelopeParamType.VOCAL_DYNAMICS,
                            EnvelopeParamType.VOCAL_BREATH,
                            EnvelopeParamType.VOCAL_GENDER,
                            EnvelopeParamType.VOCAL_TENSION,
                            EnvelopeParamType.VOCAL_VIBRATO,
                            EnvelopeParamType.VOCAL_VIB_RATE,
                            EnvelopeParamType.PITCH_BEND
                        ) + envelopeAllowedParams.filterNot { it == EnvelopeParamType.PITCH_BEND || it in vocalOnlyEnvParams }
                    } else {
                        envelopeAllowedParams.filterNot { it in vocalOnlyEnvParams }
                    }
                    EnvelopeParamBar(
                        paramLabel = s.envParamName(selectedEnvParam),
                        choices = orderedEnvParams.map { param ->
                            val isVocalParam = param in vocalOnlyEnvParams
                            EnvParamChoice(
                                id = param.name,
                                label = s.envParamName(param),
                                section = if (isVocalParam) (if (isZhUi) "歌声参数" else "Vocal")
                                else (if (isZhUi) "片段包络" else "Clip envelope"),
                                hasPoints = clip.envelopes.any { it.param == param && it.points.isNotEmpty() },
                                accent = if (isVocalParam) p.accentVocal else p.accentPlay
                            )
                        } + deviceParamChoices,
                        onPickParam = { c ->
                            if (c.id.startsWith("dev:")) {
                                val parts = c.id.removePrefix("dev:").split(":")
                                val slot = parts.getOrNull(0)?.toIntOrNull()
                                val pid = parts.getOrNull(1)?.toIntOrNull()
                                if (slot != null && pid != null) {
                                    selectedEnvParam = EnvelopeParamType.CLIP_GAIN
                                    selectedDevice = slot to pid
                                }
                            } else {
                                runCatching { EnvelopeParamType.valueOf(c.id) }.getOrNull()?.let {
                                    selectedDevice = null
                                    selectedEnvParam = it
                                }
                            }
                        },
                        pointCount = activeEnvPoints.size,
                        freehand = envSubMode == EnvelopeSubMode.DRAW,
                        onFreehandChange = { fh -> envSubMode = if (fh) EnvelopeSubMode.DRAW else EnvelopeSubMode.POINTS },
                        gridLabel = gridSnap.label,
                        onClear = {
                            editStartCb()
                            updateEnvelopePoints(selectedEnvParam, emptyList())
                        },
                        onInfoHint = onInfoHint,
                        iconLeadingWidth = keyAxisWidth
                    )
                } else {
                    // Draggable Splitter above Velocity Lane (only in Velocity/Edit/Pencil modes!)
                    HorizontalResizeSplitter(
                        onDragStart = {
                            draggingVelHeightDp = currentVelHeight
                        },
                        onDragDeltaPx = { deltaPx ->
                            val deltaDp = with(density) { (-deltaPx).toDp().value }
                            val base = draggingVelHeightDp ?: currentVelHeight
                            draggingVelHeightDp = (base + deltaDp).coerceIn(0f, 180f)
                        },
                        onDragEnd = {
                            val finalH = draggingVelHeightDp
                            if (finalH != null) {
                                velResizeCb(finalH.coerceIn(0f, 180f))
                            }
                            draggingVelHeightDp = null
                        }
                    )

                    // Resizable Velocity & Vocal Expression Lane (VEL + Vocal Dynamics/Breath/Gender/Tension/Vibrato/VibRate/Pitch)
                    val bottomEnvParamNow by rememberUpdatedState(bottomLaneEnvParam)
                    val bottomEnvPoints = remember(clip.envelopes, bottomLaneEnvParam, bottomDevice, deviceLanes) {
                        val dev = bottomDevice
                        if (dev != null && bottomLaneEnvParam != null) {
                            deviceLanes.firstOrNull { it.slotIndex == dev.first && it.paramId == dev.second }?.points.orEmpty()
                                .filter { it.beat >= clip.startBeat - 1e-6 && it.beat <= clip.endBeat + 1e-6 }
                                .map { EnvelopePoint(it.beat - clip.startBeat, it.value) }
                        } else bottomLaneEnvParam?.let { pType ->
                            clip.envelopes.firstOrNull { it.param == pType }?.points?.sortedBy { it.beat }.orEmpty()
                        }.orEmpty()
                    }
                    val latestBottomEnvPoints by rememberUpdatedState(bottomEnvPoints)
                    val bottomDeviceLabel = bottomDevice?.let { d -> deviceParamChoices.firstOrNull { it.id == "dev:${d.first}:${d.second}" }?.label }
                    val vocalLaneColor = p.accentVocal
                    val laneAccentColor = when {
                        bottomLaneEnvParam == null -> clipColor
                        bottomLaneEnvParam in vocalOnlyEnvParams -> vocalLaneColor
                        else -> p.accentPlay
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(safeVelHeightDp.dp)
                            .background(p.bgPanel)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(keyAxisWidth)
                                .fillMaxHeight()
                                .background(p.bgCanvasAlt)
                                .clickable { bottomLaneMenuOpen = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = bottomDeviceLabel ?: shortBottomLaneLabel(bottomLaneEnvParam),
                                    color = if (bottomLaneEnvParam != null) laneAccentColor else p.textSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = if (bottomLaneEnvParam != null) laneAccentColor else p.textMuted,
                                    modifier = Modifier.size(12.dp)
                                )
                            }

                            StudioDropdownMenu(
                                expanded = bottomLaneMenuOpen,
                                onDismissRequest = { bottomLaneMenuOpen = false }
                            ) {
                                val laneOptions: List<EnvelopeParamType?> = if (isVocalTrack) {
            listOf(
                null,
                EnvelopeParamType.VOCAL_DYNAMICS,
                EnvelopeParamType.VOCAL_BREATH,
                EnvelopeParamType.VOCAL_GENDER,
                EnvelopeParamType.VOCAL_TENSION,
                EnvelopeParamType.VOCAL_VIBRATO,
                EnvelopeParamType.VOCAL_VIB_RATE,
                EnvelopeParamType.PITCH_BEND
            ) + envelopeAllowedParams.filterNot { it == EnvelopeParamType.PITCH_BEND || it in vocalOnlyEnvParams }
        } else {
            listOf<EnvelopeParamType?>(null) + envelopeAllowedParams.filterNot { it in vocalOnlyEnvParams }
        }
        laneOptions.forEach { opt ->
                                    val sel = bottomLaneEnvParam == opt
                                    val hasCurve = opt != null && clip.envelopes.any { it.param == opt && it.points.isNotEmpty() }
                                    val optColor = when {
                                        opt == null -> p.accentAmber
                                        opt in vocalOnlyEnvParams -> vocalLaneColor
                                        else -> p.accentPlay
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = if (opt == null) s.velocityLane else s.envParamName(opt),
                                                    color = if (sel) optColor else p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                                )
                                                if (hasCurve) {
                                                    Text("●", color = optColor, fontSize = 8.sp)
                                                }
                                            }
                                        },
                                        onClick = {
                                            bottomLaneEnvParam = opt
            if (opt != null) bottomDevice = null
                                            bottomLaneMenuOpen = false
                                            onInfoHint(if (opt == null) s.velocityLane else s.envParamName(opt))
                                        }
                                    )
                                }
                                // Device parameter lanes (same deviceLanes data the arrangement edits).
                                deviceParamChoices.forEach { dc ->
                                    val sel = bottomLaneEnvParam != null && bottomDevice?.let { "dev:${it.first}:${it.second}" } == dc.id
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(
                                                    text = dc.label,
                                                    color = if (sel) p.accentPlay else p.textPrimary,
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                                )
                                                if (dc.hasPoints) Text("●", color = p.accentPlay, fontSize = 8.sp)
                                            }
                                        },
                                        onClick = {
                                            val parts = dc.id.removePrefix("dev:").split(":")
                                            val slot = parts.getOrNull(0)?.toIntOrNull()
                                            val pid = parts.getOrNull(1)?.toIntOrNull()
                                            if (slot != null && pid != null) {
                                                bottomLaneEnvParam = EnvelopeParamType.CLIP_GAIN
                                                bottomDevice = slot to pid
                                            }
                                            bottomLaneMenuOpen = false
                                            onInfoHint(dc.label)
                                        }
                                    )
                                }
                                if (bottomLaneEnvParam != null && bottomEnvPoints.isNotEmpty()) {
                                    HorizontalDivider(color = p.borderHairline)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = s.envClear,
                                                color = p.accentArm,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        },
                                        onClick = {
                                            bottomLaneEnvParam?.let { param ->
                                                editStartCb()
                                                updateEnvelopePoints(param, emptyList(), bottomDevice)
                                            }
                                            bottomLaneMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(horizontalScroll)
                            ) {
                                Canvas(
                                    modifier = Modifier
                                        .width(gridWidthDp)
                                        .fillMaxHeight()
                                        .pointerInput(clip.id, beatPx) {
                                            awaitEachGesture {
                                                val down = awaitFirstDown(requireUnconsumed = false)
                                                val param = bottomEnvParamNow
                                                val downPos = down.position
                                                val downUptimeMs = SystemClock.uptimeMillis()
                                                val multiTouchDisambiguationMs = 150L
                                                val laneTouchSlop = viewConfiguration.touchSlop
                                                val inMultiTouchCooldown = (downUptimeMs - lastEnvMultiTouchEndMs) < 380L
                                                var isMultiTouch = currentEvent.changes.count { it.pressed } >= 2 || multiTouchSuppressedCb()
                                                val initiallySuppressed = isMultiTouch || inMultiTouchCooldown
                                                if (isMultiTouch) {
                                                    lastEnvMultiTouchEndMs = downUptimeMs
                                                }

                                                if (param != null) {
                                                    val c0 = latestClip
                                                    val envDefaultVal = defaultEnvValue(param)
                                                    val pointsSnapshotBeforeGesture: List<EnvelopePoint> = latestBottomEnvPoints.sortedBy { it.beat }.toList()
                                                    val strokeSamples = mutableMapOf<Int, Float>()
                                                    var drawStarted = false
                                                    var hadGestureCommitted = false
                                                    var checkpointPushed = false
                                                    var lastBottomBeat = 0.0
                                                    var lastBottomVal = envDefaultVal

                                                    try {
                                                        while (true) {
                                                            val event = awaitPointerEvent()
                                                            val pressed = event.changes.filter { it.pressed }
                                                            if (pressed.isEmpty()) {
                                                                if (isMultiTouch) {
                                                                    lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                                }
                                                                activeBottomEnvHud = null
                                                                break
                                                            }

                                                            if (pressed.size >= 2 || multiTouchSuppressedCb()) {
                                                                if (!isMultiTouch) {
                                                                    isMultiTouch = true
                                                                    if (hadGestureCommitted) {
                                                                        updateEnvelopePoints(param, pointsSnapshotBeforeGesture, bottomDevice)
                                                                        hadGestureCommitted = false
                                                                    }
                                                                    strokeSamples.clear()
                                                                    drawStarted = false
                                                                    activeBottomEnvHud = null
                                                                }
                                                                lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                                pressed.forEach { it.consume() }
                                                                continue
                                                            }
                                                            if (isMultiTouch || initiallySuppressed || inMultiTouchCooldown) {
                                                                pressed.forEach { it.consume() }
                                                                continue
                                                            }

                                                            val ch = pressed.first()
                                                            val curPos = ch.position
                                                            val elapsedMs = SystemClock.uptimeMillis() - downUptimeMs
                                                            val travelPx = (curPos - downPos).getDistance()
                                                            val disambiguated = (elapsedMs >= multiTouchDisambiguationMs && travelPx > 6f) ||
                                                                (elapsedMs >= 75L && travelPx > laneTouchSlop * 1.45f)

                                                            val c = latestClip
                                                            val maxBeat = c.lengthBeats.coerceAtLeast(0.25)
                                                            val step = freehandStepBeats(currentGridSnap)

                                                            if (!drawStarted && disambiguated) {
                                                                drawStarted = true
                                                                if (!checkpointPushed) {
                                                                    editStartCb()
                                                                    checkpointPushed = true
                                                                }
                                                                val rawBeat0 = ((downPos.x / beatPx).toDouble() - c.startBeat).coerceIn(0.0, maxBeat)
                                                                val qBeat0 = (round(rawBeat0 / step) * step).coerceIn(0.0, maxBeat)
                                                                val nv0 = (1f - (downPos.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                                                                lastBottomBeat = qBeat0
                                                                lastBottomVal = nv0
                                                                recordFreehandSegment(strokeSamples, qBeat0, nv0, qBeat0, nv0, step, maxBeat)
                                                            }

                                                            if (drawStarted) {
                                                                ch.consume()
                                                                val rawBeat = ((curPos.x / beatPx).toDouble() - c.startBeat).coerceIn(0.0, maxBeat)
                                                                val qBeat = (round(rawBeat / step) * step).coerceIn(0.0, maxBeat)
                                                                val nv = (1f - (curPos.y / size.height.coerceAtLeast(1))).coerceIn(0f, 1f)
                                                                recordFreehandSegment(strokeSamples, lastBottomBeat, lastBottomVal, qBeat, nv, step, maxBeat)
                                                                val bottomWorking = applyFreehandStrokePreservingPrior(
                                                                    pointsSnapshotBeforeGesture = pointsSnapshotBeforeGesture,
                                                                    strokeSamples = strokeSamples,
                                                                    stepBeats = step,
                                                                    maxBeat = maxBeat,
                                                                    defaultVal = envDefaultVal
                                                                )
                                                                lastBottomBeat = qBeat
                                                                lastBottomVal = nv
                                                                hadGestureCommitted = true
                                                                updateEnvelopePoints(param, bottomWorking, bottomDevice)
                                                                activeBottomEnvHud = nv
                                                            }
                                                        }
                                                    } finally {
                                                        if (isMultiTouch) {
                                                            lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                        }
                                                        activeBottomEnvHud = null
                                                    }
                                                } else {
                                                    val notesSnapshotBeforeGesture = latestClip.notes
                                                    var checkpointPushed = false
                                                    var velDragStarted = false
                                                    var hadVelCommitted = false
                                                    try {
                                                        while (true) {
                                                            val event = awaitPointerEvent()
                                                            val pressed = event.changes.filter { it.pressed }
                                                            if (pressed.isEmpty()) {
                                                                if (isMultiTouch) {
                                                                    lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                                }
                                                                break
                                                            }
                                                            if (pressed.size >= 2 || multiTouchSuppressedCb()) {
                                                                if (!isMultiTouch) {
                                                                    isMultiTouch = true
                                                                    if (hadVelCommitted) {
                                                                        notesCallback(notesSnapshotBeforeGesture)
                                                                        hadVelCommitted = false
                                                                    }
                                                                }
                                                                lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                                pressed.forEach { it.consume() }
                                                                continue
                                                            }
                                                            if (isMultiTouch || initiallySuppressed || inMultiTouchCooldown) {
                                                                pressed.forEach { it.consume() }
                                                                continue
                                                            }
                                                            val ch = pressed.first()
                                                            val curPos = ch.position
                                                            val travelPx = (curPos - downPos).getDistance()
                                                            if (!velDragStarted && travelPx > laneTouchSlop * 0.45f) {
                                                                velDragStarted = true
                                                            }
                                                            if (velDragStarted) {
                                                                ch.consume()
                                                                val c = latestClip
                                                                val relBeat = (curPos.x / beatPx).toDouble() - c.startBeat
                                                                val newVel = (1f - (curPos.y / size.height.coerceAtLeast(1))).coerceIn(0.05f, 1.0f)
                                                                val nearest = c.notes.minByOrNull { abs(it.startBeat - relBeat) }
                                                                if (nearest != null && abs(nearest.startBeat - relBeat) <= 0.6) {
                                                                    if (!checkpointPushed) {
                                                                        editStartCb()
                                                                        checkpointPushed = true
                                                                    }
                                                                    hadVelCommitted = true
                                                                    notesCallback(c.notes.map { if (it.id == nearest.id) it.copy(velocity = newVel) else it })
                                                                }
                                                            }
                                                        }
                                                    } finally {
                                                        if (isMultiTouch) {
                                                            lastEnvMultiTouchEndMs = SystemClock.uptimeMillis()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                ) {
                                    val totalSteps = ceil(totalSongBeats / clipBeatStep).toInt()
                                    for (st in 0..totalSteps) {
                                        val beat = st * clipBeatStep
                                        val x = (beat * beatPx).toFloat()
                                        val modBar = beat % clipBeatsPerBar
                                        val isBar = modBar < 1e-3 || abs(modBar - clipBeatsPerBar) < 1e-3
                                        drawLine(
                                            color = if (isBar) p.gridBarLine else p.gridSubLine,
                                            start = Offset(x, 0f),
                                            end = Offset(x, size.height),
                                            strokeWidth = 0.6.dp.toPx()
                                        )
                                    }

                                    val activeParam = bottomLaneEnvParam
                                    if (activeParam == null) {
                                        // Classic Note Velocity Stems
                                        for (n in clip.notes) {
                                            val x = ((clip.startBeat + n.startBeat) * beatPx).toFloat() + 3.dp.toPx()
                                            val barH = (size.height - 6.dp.toPx()) * n.velocity.coerceIn(0.05f, 1f)
                                            val topY = size.height - barH - 2.dp.toPx()
                                            val isSel = n.id in selectedNoteIds
                                            val col = if (isSel) Color.White else clipColor
                                            drawLine(col.copy(alpha = 0.85f), Offset(x, size.height - 2.dp.toPx()), Offset(x, topY), strokeWidth = 2.6.dp.toPx())
                                            drawCircle(col, radius = if (isSel) 4.dp.toPx() else 3.dp.toPx(), center = Offset(x, topY))
                                        }
                                    } else {
                                        // Vocal Expression / Pitch Bend Automation Curve in Bottom Lane
                                        val padY = 4.dp.toPx()
                                        val usableH = (size.height - padY * 2f).coerceAtLeast(8f)
                                        val activeStartX = (clip.startBeat * beatPx).toFloat()
                                        val activeEndX = (clip.endBeat * beatPx).toFloat()
                                        fun valToY(v: Float) = padY + (1f - v.coerceIn(0f, 1f)) * usableH

                                        // Subtle note onset reference ticks
                                        for (n in clip.notes) {
                                            val nx = ((clip.startBeat + n.startBeat) * beatPx).toFloat()
                                            drawLine(
                                                color = p.textMuted.copy(alpha = 0.18f),
                                                start = Offset(nx, 0f),
                                                end = Offset(nx, size.height),
                                                strokeWidth = 0.8.dp.toPx()
                                            )
                                        }

                                        // 50% center guide (crucial for bipolar Gender & Pitch Bend)
                                        val midY = valToY(0.5f)
                                        drawLine(
                                            color = laneAccentColor.copy(alpha = 0.25f),
                                            start = Offset(activeStartX, midY),
                                            end = Offset(activeEndX, midY),
                                            strokeWidth = 0.9.dp.toPx()
                                        )

                                        if (bottomEnvPoints.isNotEmpty()) {
                                            val baseLineY = valToY(defaultEnvValue(activeParam))
                                            val firstPtX = ((clip.startBeat + bottomEnvPoints.first().beat) * beatPx).toFloat().coerceIn(activeStartX, activeEndX)
                                            val firstPtY = valToY(bottomEnvPoints.first().value)

                                            if (firstPtX > activeStartX + 0.5f) {
                                                drawLine(
                                                    color = laneAccentColor.copy(alpha = 0.42f),
                                                    start = Offset(activeStartX, baseLineY),
                                                    end = Offset(firstPtX, baseLineY),
                                                    strokeWidth = 1.3.dp.toPx(),
                                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                                                )
                                            }

                                            val linePath = Path()
                                            val fillPath = Path()
                                            val baseY = if (activeParam == EnvelopeParamType.VOCAL_GENDER || activeParam == EnvelopeParamType.PITCH_BEND || activeParam == EnvelopeParamType.PAN) midY else (size.height - padY)
                                            if (firstPtX > activeStartX + 0.5f) {
                                                linePath.moveTo(firstPtX, baseLineY)
                                                linePath.lineTo(firstPtX, firstPtY)
                                            } else {
                                                linePath.moveTo(firstPtX, firstPtY)
                                            }
                                            fillPath.moveTo(firstPtX, baseY)
                                            fillPath.lineTo(firstPtX, firstPtY)

                                            for (pt in bottomEnvPoints) {
                                                val px = ((clip.startBeat + pt.beat) * beatPx).toFloat()
                                                val py = valToY(pt.value)
                                                linePath.lineTo(px, py)
                                                fillPath.lineTo(px, py)
                                            }
                                            val lastY = valToY(bottomEnvPoints.last().value)
                                            linePath.lineTo(activeEndX, lastY)
                                            fillPath.lineTo(activeEndX, lastY)
                                            fillPath.lineTo(activeEndX, baseY)
                                            fillPath.close()

                                            drawPath(
                                                path = fillPath,
                                                color = laneAccentColor.copy(alpha = 0.20f)
                                            )
                                            drawPath(
                                                path = linePath,
                                                color = laneAccentColor,
                                                style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                            )
                                            for (pt in bottomEnvPoints) {
                                                val px = ((clip.startBeat + pt.beat) * beatPx).toFloat()
                                                val py = valToY(pt.value)
                                                drawCircle(laneAccentColor, radius = 2.6.dp.toPx(), center = Offset(px, py))
                                            }
                                        }
                                    }

                                    // Continuous playhead needle through bottom Velocity / Expression lane
                                    val playX = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
                                    drawLine(
                                        color = p.playheadLine.copy(alpha = 0.85f),
                                        start = Offset(playX, 0f),
                                        end = Offset(playX, size.height),
                                        strokeWidth = 1.4.dp.toPx()
                                    )
                                }
                            }

                            activeBottomEnvHud?.let { v ->
                                bottomLaneEnvParam?.let { param ->
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .clip(StudioRoundedShape(8.dp))
                                            .background(p.bgElevated.copy(alpha = 0.92f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "${bottomDeviceLabel ?: s.envParamName(param)} ${if (bottomDevice != null) "${(v * 100).toInt()}%" else formatEnvValueLabel(param, v)}",
                                            color = laneAccentColor,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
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
        }
    }

    if (showQuantizeDialog) {
        val targetCount = if (selectedNoteIds.isNotEmpty()) selectedNoteIds.size else clip.notes.size
        AlertDialog(
            onDismissRequest = { showQuantizeDialog = false },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = {
                Text(
                    text = s.quantizeTitle,
                    color = p.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = s.quantizeGrid,
                        color = p.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        QuantizeGrid.entries.forEach { g ->
                            val active = quantizeOptions.grid == g
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                                    .clip(StudioRoundedShape(8.dp))
                                    .background(if (active) p.accentPrimary else p.bgSurface)
                                    .clickable { quantizeOptions = quantizeOptions.copy(grid = g) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = g.label,
                                    color = if (active) p.onAccent else p.textPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.quantizeStrength, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${(quantizeOptions.strength * 100f).roundToInt()}%",
                            color = p.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StudioHorizontalSlider(
                        value = quantizeOptions.strength,
                        onValueChange = { quantizeOptions = quantizeOptions.copy(strength = it.coerceIn(0f, 1f)) },
                        valueRange = 0f..1f,
                        accentColor = p.accentPrimary,
                        modifier = Modifier.fillMaxWidth().height(26.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.quantizeSwing, color = p.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${(quantizeOptions.swing * 100f).roundToInt()}%",
                            color = p.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    StudioHorizontalSlider(
                        value = quantizeOptions.swing.coerceIn(0f, 0.75f),
                        onValueChange = { quantizeOptions = quantizeOptions.copy(swing = it.coerceIn(0f, 0.75f)) },
                        valueRange = 0f..0.75f,
                        accentColor = p.accentAmber,
                        modifier = Modifier.fillMaxWidth().height(26.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(StudioRoundedShape(10.dp))
                            .background(p.bgSurface)
                            .clickable {
                                quantizeOptions = quantizeOptions.copy(quantizeDuration = !quantizeOptions.quantizeDuration)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(s.quantizeDurationToggle, color = p.textPrimary, fontSize = 11.5.sp)
                        StudioCheckBadge(
                            checked = quantizeOptions.quantizeDuration,
                            accentColor = p.accentPrimary,
                            size = 16.dp,
                            onToggle = {
                                quantizeOptions = quantizeOptions.copy(quantizeDuration = !quantizeOptions.quantizeDuration)
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showQuantizeDialog = false
                        if (clip.notes.isNotEmpty()) {
                            editStartCb()
                            val opts = quantizeOptions.copy(selectedOnly = selectedNoteIds.isNotEmpty())
                            val quantized = MidiNoteQuantizer.quantize(
                                notes = clip.notes,
                                options = opts,
                                selectedNoteIds = selectedNoteIds,
                                clipLengthBeats = clip.loopLengthBeats.coerceAtLeast(clip.lengthBeats)
                            )
                            notesCallback(quantized)
                            onInfoHint(s.quantizeAppliedToast(targetCount, opts.grid.label))
                        }
                    }
                ) {
                    Text(s.quantizeApply, color = p.accentPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuantizeDialog = false }) {
                    Text(s.cancel, color = p.textSecondary)
                }
            }
        )
    }

    if (showLyricDialog) {
        val singleId = lyricDialogSingleNoteId
        AlertDialog(
            onDismissRequest = {
                showLyricDialog = false
                lyricDialogSingleNoteId = null
            },
            containerColor = p.bgElevated,
            shape = StudioRoundedShape(20.dp),
            title = {
                Text(
                    text = when {
                        singleId != null && isVocalTrack && isZhUi -> "编辑单音符歌词 (OpenUtau)"
                        singleId != null && isVocalTrack -> "Edit Note Lyric (OpenUtau)"
                        singleId != null && isZhUi -> "编辑音符歌词（旋律草稿）"
                        singleId != null -> "Edit Note Lyric"
                        isVocalTrack && isZhUi -> "批量编辑歌词 (OpenUtau)"
                        isVocalTrack -> "Batch Edit Vocal Lyrics (OpenUtau)"
                        isZhUi -> "批量编辑歌词（旋律草稿）"
                        else -> "Batch Edit Note Lyrics"
                    },
                    color = p.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when {
                            singleId != null && isZhUi -> "输入单个音节（支持中文/拼音/假名/英文，如：晶 或 jing），仅修改当前选中的这一个音符；留空可清除歌词。"
                            singleId != null -> "Enter a single syllable (ZH / Pinyin / JA / EN) to update only this note; leave blank to clear."
                            isZhUi -> "输入单字、连续中文或用空格分隔多个音节（如：一 闪 一 闪 亮 jing jing），将按顺序填入选中音符或整段音符。"
                            else -> "Enter one syllable or space-separated lyrics (ZH / Pinyin / JA / EN) to fill selected notes or the clip in order."
                        },
                        color = p.textSecondary,
                        fontSize = 11.5.sp
                    )
                    OutlinedTextField(
                        value = lyricInputText,
                        onValueChange = { lyricInputText = it },
                        singleLine = singleId != null,
                        maxLines = if (singleId != null) 1 else 3,
                        placeholder = {
                            Text(
                                text = when {
                                    singleId != null && isZhUi -> "例如：晶 / la / a"
                                    singleId != null -> "e.g. la / a / jing"
                                    isZhUi -> "例如：一 闪 一 闪 亮 晶 晶"
                                    else -> "e.g. twin kle twin kle lit tle star"
                                },
                                color = p.textMuted,
                                fontSize = 12.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = p.accentVocal,
                            unfocusedBorderColor = p.borderHairline,
                            focusedTextColor = p.textPrimary,
                            unfocusedTextColor = p.textPrimary
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLyricDialog = false
                    lyricDialogSingleNoteId = null
                }) {
                    Text(s.cancel, color = p.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val safeNotes = MidiNoteIdGenerator.ensureUnique(clip.notes)
                    if (singleId != null) {
                        val tok = lyricInputText.trim().take(16)
                        editStartCb()
                        val nextNotes = safeNotes.map { n ->
                            if (n.id == singleId) n.copy(lyric = tok) else n
                        }
                        notesCallback(nextNotes)
                    } else {
                        val rawTokens = lyricInputText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
                        val tokens = if (rawTokens.size == 1 && rawTokens[0].length > 1 && rawTokens[0].all { it.code >= 0x3040 }) {
                            rawTokens[0].map { it.toString() }
                        } else {
                            rawTokens
                        }
                        val sortedTargets = safeNotes.sortedBy { it.startBeat }.let { all ->
                            if (selectedNoteIds.isNotEmpty()) all.filter { it.id in selectedNoteIds } else all
                        }
                        if (sortedTargets.isNotEmpty() && tokens.isNotEmpty()) {
                            editStartCb()
                            val updatedById = HashMap<Long, String>(sortedTargets.size * 2)
                            sortedTargets.forEachIndexed { idx, note ->
                                val tok = tokens.getOrNull(idx) ?: if (tokens.size == 1) tokens[0] else note.lyric
                                updatedById[note.id] = tok.take(16)
                            }
                            val nextNotes = safeNotes.map { n ->
                                val newLyr = updatedById[n.id]
                                if (newLyr != null) n.copy(lyric = newLyr) else n
                            }
                            notesCallback(nextNotes)
                        }
                    }
                    showLyricDialog = false
                    lyricDialogSingleNoteId = null
                }) {
                    Text(s.confirm, color = p.accentVocal, fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }
}

/**
 * Ableton Live-inspired Left Clip Options Sidebar:
 *  - Clip Gain (-24 dB .. +12 dB) with quick preset chips & click-to-type numeric dialog
 *  - Local Time Signature (numerator 1..16 / denominator 2, 4, 8, 16) -> controls local Piano Roll grid!
 *  - Local Scale (ON/OFF + Root Letter Control + Scale Type) -> animates left key base glow with clip color!
 *  - Transpose (-12 / -1 / +1 / +12), Legato, ÷2 / ×2, Loop toggle
 */
@Composable
private fun ClipInspectorSidebar(
    clip: MidiClipModel,
    selectedNoteIds: Set<Long>,
    accentColor: Color,
    onUpdateClipMeta: (MidiClipModel) -> Unit,
    onNormalizeToScale: () -> Unit = {},
    onTranspose: (Int) -> Unit,
    onLegato: () -> Unit,
    onScaleTime: (Double) -> Unit,
    liveDetectedChord: DetectedChord? = null,
    lastDetectedChord: DetectedChord? = null,
    chordSuggestions: List<ChordSuggestion> = emptyList(),
    onAuditionChord: (List<Int>) -> Unit = {},
    onAuditionChordDown: ((List<Int>) -> Unit)? = null,
    onAuditionChordUp: ((List<Int>) -> Unit)? = null,
    onInsertChord: (ChordSuggestion) -> Unit = {}
) {
    val s = LocalStrings.current
    val isZhUi = s.cancel == "取消" || s.appName.contains("光波")
    val p = LocalStudioPalette.current
    var denMenuOpen by remember { mutableStateOf(false) }
    var showGainInput by remember { mutableStateOf(false) }
    var showCustomTransposeInput by remember { mutableStateOf(false) }

    val latestAuditionChordCb by rememberUpdatedState(onAuditionChord)
    val latestChordDownCb by rememberUpdatedState(onAuditionChordDown)
    val latestChordUpCb by rememberUpdatedState(onAuditionChordUp)

    val gainDb = (20.0 * log10(clip.clipGain.toDouble().coerceAtLeast(0.05))).toFloat().coerceIn(-24f, 12f)
    val gainLabel = if (abs(gainDb) < 0.05f) "0.0 dB" else if (gainDb > 0f) "+%.1f dB".format(gainDb) else "%.1f dB".format(gainDb)

    Column(
        modifier = Modifier
            .width(178.dp)
            .fillMaxHeight()
            .background(p.bgPanel.copy(alpha = 0.92f))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1. Clip Gain Control (-24 dB .. +12 dB) — First Position, unified with Audio Clip Gain!
        val gainCardShape = StudioRoundedShape(11.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(gainCardShape)
                .background(p.bgCanvas.copy(alpha = 0.75f))
                .glassBorder(gainCardShape)
                .padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioCompactSlider(
                icon = Icons.AutoMirrored.Filled.VolumeUp,
                label = s.clipGainLabel,
                value = gainDb,
                valueRange = -24f..12f,
                step = 0.5f,
                valueText = gainLabel,
                accentColor = accentColor,
                defaultValue = 0f,
                onValueChange = { db ->
                    val lin = 10.0.pow(db.toDouble() / 20.0).toFloat().coerceIn(0.05f, 4.0f)
                    onUpdateClipMeta(clip.copy(clipGain = lin))
                },
                onValueClick = { showGainInput = true },
                showSteppers = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(-6f to "-6dB", 0f to "0dB", 3f to "+3dB").forEach { (db, lbl) ->
                    val lin = 10.0.pow(db.toDouble() / 20.0).toFloat().coerceIn(0.05f, 4.0f)
                    val isActivePreset = abs(gainDb - db) < 0.25f
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(StudioRoundedShape(7.dp))
                            .background(if (isActivePreset) accentColor.copy(alpha = 0.20f) else p.bgSurface)
                            .clickable { onUpdateClipMeta(clip.copy(clipGain = lin)) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = lbl,
                            color = if (isActivePreset) accentColor else p.textSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 2. Local Time Signature Box (controls local Piano Roll grid independently!)
        InspectorSectionCard(title = s.clipTimeSigLabel, trailing = {
            Text(
                text = "${clip.timeSigNumerator}/${clip.timeSigDenominator}",
                color = p.accentPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
        }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SmallChipBtn("−", Modifier.width(24.dp)) {
                    onUpdateClipMeta(clip.copy(timeSigNumerator = (clip.timeSigNumerator - 1).coerceAtLeast(1)))
                }
                Text(
                    text = "${clip.timeSigNumerator}",
                    color = p.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                SmallChipBtn("+", Modifier.width(24.dp)) {
                    onUpdateClipMeta(clip.copy(timeSigNumerator = (clip.timeSigNumerator + 1).coerceAtMost(16)))
                }
                Text("/", color = p.textMuted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .clip(StudioRoundedShape(7.dp))
                            .background(p.bgSurface)
                            .clickable { denMenuOpen = true }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${clip.timeSigDenominator}",
                            color = p.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(Icons.Default.ArrowDropDown, null, tint = p.textMuted, modifier = Modifier.size(14.dp))
                    }
                    StudioDropdownMenu(expanded = denMenuOpen, onDismissRequest = { denMenuOpen = false }) {
                        listOf(2, 4, 8, 16).forEach { d ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$d",
                                        color = if (d == clip.timeSigDenominator) p.accentPrimary else p.textPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (d == clip.timeSigDenominator) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                onClick = { denMenuOpen = false; onUpdateClipMeta(clip.copy(timeSigDenominator = d)) }
                            )
                        }
                    }
                }
            }
        }

        // 3. Local Scale Box (compact Root Letter Showcase + Stepper + Categorized Scale Dropdown, no redundant piano!)
        InspectorSectionCard(title = s.clipScaleLabel, trailing = {
            Box(
                modifier = Modifier
                    .clip(StudioRoundedShape(7.dp))
                    .background(if (clip.scaleEnabled) p.accentSecondary else p.bgSurface)
                    .clickable { onUpdateClipMeta(clip.copy(scaleEnabled = !clip.scaleEnabled)) }
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (clip.scaleEnabled) "ON" else "OFF",
                    color = if (clip.scaleEnabled) p.onAccent else p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }) {
            ScaleRootLetterControl(
                enabled = clip.scaleEnabled,
                root = clip.scaleRoot,
                scaleType = clip.scaleType,
                accentColor = accentColor,
                onSelectRoot = { idx ->
                    onUpdateClipMeta(clip.copy(scaleRoot = idx, scaleEnabled = true))
                },
                onSelectScaleType = { st ->
                    onUpdateClipMeta(clip.copy(scaleType = st, scaleEnabled = true))
                },
                modifier = Modifier.fillMaxWidth()
            )

            // MIDI Scale Normalization Action (snaps selected or all notes to nearest in-scale pitch!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(25.dp)
                    .clip(StudioRoundedShape(8.dp))
                    .background(p.accentSecondary.copy(alpha = if (clip.notes.isNotEmpty()) 0.18f else 0.08f))
                    .clickable(enabled = clip.notes.isNotEmpty()) { onNormalizeToScale() }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Default.AutoFixHigh,
                    contentDescription = null,
                    tint = if (clip.notes.isNotEmpty()) p.accentSecondary else p.textMuted,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = s.clipScaleNormalize,
                    color = if (clip.notes.isNotEmpty()) p.accentSecondary else p.textMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 4. Pitch Transpose & Quick MIDI Transforms
        InspectorSectionCard(
            title = s.clipTransposeLabel,
            trailing = {
                if (selectedNoteIds.isNotEmpty()) {
                    Text(
                        text = "${selectedNoteIds.size}N",
                        color = p.accentPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallChipBtn("-12", Modifier.weight(1f)) { onTranspose(-12) }
                SmallChipBtn("-1", Modifier.weight(1f)) { onTranspose(-1) }
                SmallChipBtn("+1", Modifier.weight(1f)) { onTranspose(+1) }
                SmallChipBtn("+12", Modifier.weight(1f)) { onTranspose(+12) }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .clip(StudioRoundedShape(7.dp))
                    .background(p.accentPrimary.copy(alpha = 0.14f))
                    .border(0.6.dp, p.accentPrimary.copy(alpha = 0.36f), StudioRoundedShape(7.dp))
                    .clickable(enabled = clip.notes.isNotEmpty()) { showCustomTransposeInput = true }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Default.UnfoldMore,
                    contentDescription = null,
                    tint = if (clip.notes.isNotEmpty()) p.accentPrimary else p.textMuted,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (isZhUi) "±st 自定义移调" else "±st Custom Transpose",
                    color = if (clip.notes.isNotEmpty()) p.accentPrimary else p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallChipBtn(s.clipLegato, Modifier.weight(1.25f)) { onLegato() }
                SmallChipBtn("÷2", Modifier.weight(0.88f)) { onScaleTime(0.5) }
                SmallChipBtn("×2", Modifier.weight(0.88f)) { onScaleTime(2.0) }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(25.dp)
                    .clip(StudioRoundedShape(8.dp))
                    .background(if (clip.looping) p.accentAmber.copy(alpha = 0.20f) else p.bgSurface)
                    .border(
                        width = 0.6.dp,
                        color = if (clip.looping) p.accentAmber.copy(alpha = 0.48f) else p.borderHairline,
                        shape = StudioRoundedShape(8.dp)
                    )
                    .clickable { onUpdateClipMeta(clip.copy(looping = !clip.looping)) }
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.Default.Repeat,
                        contentDescription = null,
                        tint = if (clip.looping) p.accentAmber else p.textMuted,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = s.clipLoopLabel,
                        color = if (clip.looping) p.accentAmber else p.textSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${clip.loopLengthBeats.toInt()}B",
                        color = if (clip.looping) p.accentAmber else p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(5.dp))
                            .background(if (clip.looping) p.accentAmber else p.bgElevated)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = if (clip.looping) "ON" else "OFF",
                            color = if (clip.looping) p.onAccent else p.textMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 5. Real-Time Chord Recognition & Functional Harmony Progression Predictor (below Clip Options!)
        val shownChord = liveDetectedChord ?: lastDetectedChord
        val isLiveSounding = liveDetectedChord != null
        val shownChordVoicing = remember(shownChord) {
            shownChord?.let { ch ->
                ch.pitchClasses.sorted().mapIndexed { idx, pc ->
                    val base = 60 + pc
                    if (idx > 0 && base < 60 + ch.rootPc) base + 12 else base
                }
            }.orEmpty()
        }
        var isDetectedChordPressed by remember(shownChord?.symbol) { mutableStateOf(false) }
        InspectorSectionCard(
            title = s.chordSectionTitle,
            trailing = {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isLiveSounding) p.accentPlay else p.textMuted.copy(alpha = 0.35f))
                )
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(StudioRoundedShape(8.dp))
                    .background(
                        when {
                            isDetectedChordPressed -> accentColor.copy(alpha = 0.32f)
                            isLiveSounding -> accentColor.copy(alpha = 0.16f)
                            else -> p.bgSurface.copy(alpha = 0.72f)
                        }
                    )
                    .border(
                        width = if (isDetectedChordPressed) 0.9.dp else 0.5.dp,
                        color = if (isDetectedChordPressed) accentColor.copy(alpha = 0.75f) else Color.Transparent,
                        shape = StudioRoundedShape(8.dp)
                    )
                    .pointerInput(shownChord?.symbol, shownChordVoicing) {
                        if (shownChordVoicing.isEmpty()) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            isDetectedChordPressed = true
                            val downCb = latestChordDownCb
                            if (downCb != null) downCb(shownChordVoicing) else latestAuditionChordCb(shownChordVoicing)
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                isDetectedChordPressed = false
                                latestChordUpCb?.invoke(shownChordVoicing)
                            }
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = shownChord?.symbol ?: s.chordListening,
                    color = if (shownChord != null) p.textPrimary else p.textMuted,
                    fontFamily = if (shownChord != null) FontFamily.Monospace else FontFamily.Default,
                    fontSize = if (shownChord != null) 13.sp else 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (shownChord != null && shownChord.quality.intervals.isNotEmpty()) {
                    Text(
                        text = if (isLiveSounding) "LIVE" else "LAST",
                        color = if (isLiveSounding) p.accentPlay else p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (chordSuggestions.isNotEmpty()) {
                Text(
                    text = s.chordNextSuggestions,
                    color = p.textMuted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    chordSuggestions.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            pair.forEachIndexed { colIdx, sug ->
                                key(colIdx, sug.symbol, sug.romanNumeral) {
                                    val voicing = remember(sug) { sug.midiVoicing(60) }
                                    var isPressed by remember { mutableStateOf(false) }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(26.dp)
                                            .clip(StudioRoundedShape(8.dp))
                                            .background(if (isPressed) p.accentSecondary.copy(alpha = 0.28f) else p.bgSurface)
                                            .border(
                                                width = if (isPressed) 0.9.dp else 0.5.dp,
                                                color = if (isPressed) p.accentSecondary.copy(alpha = 0.72f) else Color.Transparent,
                                                shape = StudioRoundedShape(8.dp)
                                            )
                                            .padding(start = 6.dp, end = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .pointerInput(sug.symbol, sug.romanNumeral, voicing) {
                                                    awaitEachGesture {
                                                        val down = awaitFirstDown(requireUnconsumed = false)
                                                        down.consume()
                                                        isPressed = true
                                                        val downCb = latestChordDownCb
                                                        if (downCb != null) downCb(voicing) else latestAuditionChordCb(voicing)
                                                        try {
                                                            waitForUpOrCancellation()
                                                        } finally {
                                                            isPressed = false
                                                            latestChordUpCb?.invoke(voicing)
                                                        }
                                                    }
                                                },
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(
                                                text = sug.symbol,
                                                color = if (isPressed) p.accentSecondary else p.textPrimary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = sug.romanNumeral,
                                                color = p.accentSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 7.5.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .clip(CircleShape)
                                                .background(p.accentPrimary.copy(alpha = 0.20f))
                                                .clickable { onInsertChord(sug) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Add,
                                                contentDescription = null,
                                                tint = p.accentPrimary,
                                                modifier = Modifier.size(11.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    if (showGainInput) {
        NumericInputDialog(
            title = s.clipGainLabel,
            initialText = "%.1f".format(gainDb),
            unit = "dB (-24 .. +12)",
            onConfirm = { db ->
                val lin = 10.0.pow(db.coerceIn(-24.0, 12.0) / 20.0).toFloat().coerceIn(0.05f, 4.0f)
                onUpdateClipMeta(clip.copy(clipGain = lin))
            },
            onDismiss = { showGainInput = false }
        )
    }

    if (showCustomTransposeInput) {
        NumericInputDialog(
            title = if (isZhUi) "自定义移调 (半音)" else "Custom Transpose (st)",
            initialText = "0",
            unit = "st",
            onConfirm = { v ->
                val semis = v.roundToInt().coerceIn(-24, 24)
                if (semis != 0) onTranspose(semis)
            },
            onDismiss = { showCustomTransposeInput = false }
        )
    }
}

@Composable
private fun InspectorSectionCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(11.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.bgCanvas.copy(alpha = 0.75f))
            .glassBorder(shape)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = p.textSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun SmallChipBtn(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalStudioPalette.current
    Box(
        modifier = modifier
            .height(24.dp)
            .clip(StudioRoundedShape(7.dp))
            .background(p.bgSurface)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
