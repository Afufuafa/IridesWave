package com.irideswave.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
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
import com.irideswave.model.AnimationSpeed
import com.irideswave.model.ScaleType
import kotlin.math.abs
import kotlin.math.roundToInt

private val SCALE_PITCH_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private val WHITE_KEY_SEMITONES = intArrayOf(0, 2, 4, 5, 7, 9, 11)
private val WHITE_KEY_LABELS = arrayOf("C", "D", "E", "F", "G", "A", "B")
private val BLACK_KEY_SEMITONES = intArrayOf(1, 3, 6, 8, 10)

private val DIATONIC_AND_MODES = listOf(
    ScaleType.MAJOR,
    ScaleType.MINOR,
    ScaleType.DORIAN,
    ScaleType.PHRYGIAN,
    ScaleType.LYDIAN,
    ScaleType.MIXOLYDIAN,
    ScaleType.LOCRIAN,
    ScaleType.HARMONIC_MINOR,
    ScaleType.MELODIC_MINOR,
    ScaleType.HARMONIC_MAJOR,
    ScaleType.PHRYGIAN_DOMINANT,
    ScaleType.DOUBLE_HARMONIC
)

private val PENTATONIC_AND_ETHNIC = listOf(
    ScaleType.PENTATONIC_MAJOR,
    ScaleType.PENTATONIC_MINOR,
    ScaleType.PENTATONIC_SHANG,
    ScaleType.PENTATONIC_JUE,
    ScaleType.PENTATONIC_ZHI,
    ScaleType.HIRAJOSHI,
    ScaleType.IN_SEN
)

private val BLUES_AND_SYMMETRIC = listOf(
    ScaleType.BLUES,
    ScaleType.WHOLE_TONE,
    ScaleType.DIMINISHED_HW,
    ScaleType.CHROMATIC
)

private const val CLOSED_OCTAVE_VIEW_WHITES = 8.0f
private const val INITIAL_SCALE_OCTAVE_C = 60 // C4
private const val HIGH_SCALE_OCTAVE_C = 72    // C5 -> wraps back to C4
private const val MIN_SCALE_BASE_MIDI = 48    // C3

private fun isBlackKey(pc: Int): Boolean {
    val m = ((pc % 12) + 12) % 12
    return m == 1 || m == 3 || m == 6 || m == 8 || m == 10
}

private fun pcCenterWhiteUnits(pc: Int): Float = when (((pc % 12) + 12) % 12) {
    0 -> 0.5f
    1 -> 1.0f
    2 -> 1.5f
    3 -> 2.0f
    4 -> 2.5f
    5 -> 3.5f
    6 -> 4.0f
    7 -> 4.5f
    8 -> 5.0f
    9 -> 5.5f
    10 -> 6.0f
    else -> 6.5f
}

private fun pcWhiteSlotIndex(pc: Int): Int = when (((pc % 12) + 12) % 12) {
    0 -> 0
    2 -> 1
    4 -> 2
    5 -> 3
    7 -> 4
    9 -> 5
    11 -> 6
    else -> -1
}

private fun midiCenterWhiteUnits(midi: Int): Float {
    val oct = Math.floorDiv(midi, 12)
    val pc = Math.floorMod(midi, 12)
    return oct * 7f + pcCenterWhiteUnits(pc)
}

private fun midiFloatCenterWhiteUnits(midiFloat: Float): Float {
    val low = kotlin.math.floor(midiFloat).toInt()
    val frac = (midiFloat - low).coerceIn(0f, 1f)
    val u0 = midiCenterWhiteUnits(low)
    val u1 = midiCenterWhiteUnits(low + 1)
    return u0 + (u1 - u0) * frac
}

private fun midiFloatBlackWeight(midiFloat: Float): Float {
    val low = kotlin.math.floor(midiFloat).toInt()
    val frac = (midiFloat - low).coerceIn(0f, 1f)
    val b0 = if (isBlackKey(low)) 1f else 0f
    val b1 = if (isBlackKey(low + 1)) 1f else 0f
    return b0 + (b1 - b0) * frac
}

private fun midiWhiteLeftUnits(midi: Int): Float {
    val oct = Math.floorDiv(midi, 12)
    val wIdx = pcWhiteSlotIndex(midi)
    return oct * 7f + wIdx.toFloat()
}

private fun midiNoteLabelWithOctave(midi: Int): String {
    val pc = Math.floorMod(midi, 12)
    val oct = Math.floorDiv(midi, 12) - 1
    return "${SCALE_PITCH_NAMES[pc]}$oct"
}

/**
 * Computes the next base MIDI register after sliding from [currentBaseMidi] to [targetMidi]:
 *  - Stepping leftward moves down cleanly (clamped to C3).
 *  - Sliding rightward up to or past C5 (72) wraps seamlessly back to the C4 octave (`C4..B4`)
 *    while preserving the chosen pitch class.
 */
internal fun resolveSlidingScaleNextBaseMidi(currentBaseMidi: Int, targetMidi: Int): Int {
    if (targetMidi <= currentBaseMidi) {
        return targetMidi.coerceAtLeast(MIN_SCALE_BASE_MIDI)
    }
    return if (targetMidi >= HIGH_SCALE_OCTAVE_C) {
        INITIAL_SCALE_OCTAVE_C + Math.floorMod(targetMidi, 12)
    } else {
        targetMidi
    }
}

/**
 * Exact chromatic center position on [0f..1f] for a 1-octave C..B strip (used by ScaleRootLetterControl).
 */
private fun keyCenterFrac(pc: Int): Float = pcCenterWhiteUnits(pc) / 7f

private fun nearestSemitoneForFrac(frac: Float): Int {
    val clamped = frac.coerceIn(0f, 1f)
    var bestPc = 0
    var bestDist = Float.MAX_VALUE
    for (pc in 0 until 12) {
        val d = abs(clamped - keyCenterFrac(pc))
        if (d < bestDist) {
            bestDist = d
            bestPc = pc
        }
    }
    return bestPc
}

private fun nearestMidiInClosedOctave(frac: Float, baseMidi: Int, cameraLeftWhite: Float): Int {
    val clamped = frac.coerceIn(0f, 1f)
    val targetWhite = cameraLeftWhite + clamped * CLOSED_OCTAVE_VIEW_WHITES
    var bestMidi = baseMidi
    var bestDist = Float.MAX_VALUE
    for (offset in 0..12) {
        val m = baseMidi + offset
        val d = abs(targetWhite - midiCenterWhiteUnits(m))
        if (d < bestDist) {
            bestDist = d
            bestMidi = m
        }
    }
    return bestMidi
}

private fun hitTestContinuousPianoKey(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    baseMidi: Int,
    cameraLeftWhite: Float
): Int {
    if (width <= 0f || height <= 0f) return baseMidi
    val whiteW = width / CLOSED_OCTAVE_VIEW_WHITES
    val blackW = whiteW * 0.60f
    val blackH = height * 0.58f
    if (y <= blackH) {
        val halfHit = blackW * 0.54f
        for (m in (baseMidi - 2)..(baseMidi + 14)) {
            if (!isBlackKey(m)) continue
            val cx = (midiCenterWhiteUnits(m) - cameraLeftWhite) * whiteW
            if (abs(x - cx) <= halfHit) return m
        }
    }
    val clickWhite = cameraLeftWhite + (x / whiteW)
    var bestMidi = baseMidi
    var bestDist = Float.MAX_VALUE
    for (m in (baseMidi - 2)..(baseMidi + 14)) {
        if (isBlackKey(m)) continue
        val left = midiWhiteLeftUnits(m)
        if (clickWhite >= left && clickWhite <= left + 1f) return m
        val dist = abs(clickWhite - (left + 0.5f))
        if (dist < bestDist) {
            bestDist = dist
            bestMidi = m
        }
    }
    return bestMidi
}

/**
 * Shared Morandi Liquid-Glass Closed-Octave (13-semitone) Sliding Scale Piano:
 *  - Shows a full closed octave `[root .. root + 12]` (+1 semitone tonic at top right).
 *  - Auditioning keys honors optional in-key snap (`snapToScale`) matching Piano Overlay behavior.
 *  - Dragging the root slider moves the thumb to the target root key; on release, BOTH slider thumb
 *    and piano keyboard glide smoothly leftward together so the new root lands cleanly on the left.
 *  - Repeated rightward shifts climb smoothly in pitch/octave; after reaching high range (`C6`),
 *    sliding from C further right wraps seamlessly back to the initial octave (`C4`).
 */
@Composable
fun ScalePianoControl(
    enabled: Boolean,
    root: Int,
    scaleType: ScaleType,
    snapToScale: Boolean = false,
    compact: Boolean = false,
    glowColor: Color? = null,
    onSelectRoot: (Int) -> Unit,
    onSelectScaleType: (ScaleType) -> Unit,
    onPlayKeyDown: ((midiPitch: Int) -> Unit)? = null,
    onPlayKeyUp: ((midiPitch: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onScaleMenuExpandedChange: ((Boolean) -> Unit)? = null
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val scope = rememberCoroutineScope()
    val safeRoot = ((root % 12) + 12) % 12

    val latestOnSelectRoot by rememberUpdatedState(onSelectRoot)
    val latestKeyDownCb by rememberUpdatedState(onPlayKeyDown)
    val latestKeyUpCb by rememberUpdatedState(onPlayKeyUp)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestSnapToScale by rememberUpdatedState(snapToScale)
    val latestScaleType by rememberUpdatedState(scaleType)

    var baseMidi by remember { mutableIntStateOf(INITIAL_SCALE_OCTAVE_C + safeRoot) }
    val cameraLeftWhite = remember {
        Animatable(midiCenterWhiteUnits(INITIAL_SCALE_OCTAVE_C + safeRoot) - 0.5f)
    }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var activeThumbMidi by remember { mutableIntStateOf(baseMidi) }
    var slideAnimJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    val latestBaseMidi by rememberUpdatedState(baseMidi)

    val slideSpec: AnimationSpec<Float> = remember(animSpeed) {
        when (animSpeed) {
            AnimationSpeed.OFF -> snap()
            AnimationSpeed.SLOW -> spring(dampingRatio = 0.86f, stiffness = 200f)
            AnimationSpeed.NORMAL -> spring(dampingRatio = 0.84f, stiffness = 340f)
            AnimationSpeed.FAST -> spring(dampingRatio = 0.84f, stiffness = 580f)
        }
    }

    // Keep baseMidi aligned if external root changes (e.g. Undo/Redo or project switch)
    LaunchedEffect(safeRoot) {
        if (!isDraggingSlider && Math.floorMod(activeThumbMidi, 12) != safeRoot) {
            val curOctBase = Math.floorDiv(baseMidi, 12) * 12
            val synced = (curOctBase + safeRoot).coerceIn(MIN_SCALE_BASE_MIDI, HIGH_SCALE_OCTAVE_C + 11)
            baseMidi = synced
            activeThumbMidi = synced
            cameraLeftWhite.animateTo(midiCenterWhiteUnits(synced) - 0.5f, animationSpec = slideSpec)
        }
    }

    fun commitSlideToTargetMidi(targetMidi: Int, pauseBeforeSlideMs: Long = 0L) {
        val currentBase = latestBaseMidi
        val nextPc = Math.floorMod(targetMidi, 12)
        val wrappedFinalMidi = resolveSlidingScaleNextBaseMidi(currentBase, targetMidi)
        activeThumbMidi = targetMidi
        latestOnSelectRoot(nextPc)
        slideAnimJob?.cancel()
        slideAnimJob = scope.launch {
            if (pauseBeforeSlideMs > 0L) {
                delay(pauseBeforeSlideMs)
            }
            val visualDestCamera = midiCenterWhiteUnits(targetMidi) - 0.5f
            cameraLeftWhite.animateTo(visualDestCamera, animationSpec = slideSpec)
            baseMidi = wrappedFinalMidi
            activeThumbMidi = wrappedFinalMidi
            if (wrappedFinalMidi != targetMidi) {
                cameraLeftWhite.snapTo(midiCenterWhiteUnits(wrappedFinalMidi) - 0.5f)
            }
        }
    }

    var pressedRawMidi by remember { mutableIntStateOf(-1) }
    var pressedSoundingMidi by remember { mutableIntStateOf(-1) }
    DisposableEffect(Unit) {
        onDispose {
            if (pressedSoundingMidi >= 0) {
                latestKeyUpCb?.invoke(pressedSoundingMidi)
                pressedSoundingMidi = -1
                pressedRawMidi = -1
            }
        }
    }

    fun resolvePlayableMidi(rawMidi: Int): Int {
        val rootPc = Math.floorMod(activeThumbMidi, 12)
        return if (latestEnabled && latestSnapToScale) {
            latestScaleType.snapToNearestInScale(rawMidi, rootPc)
        } else {
            rawMidi
        }
    }

    val baseGlow = glowColor ?: p.accentSecondary
    val rootGlow = glowColor ?: p.accentPrimary
    val pressedAccent = glowColor ?: p.accentPrimary
    val activeRootPc = if (isDraggingSlider) Math.floorMod(activeThumbMidi, 12) else safeRoot

    val glowGlideSpec: AnimationSpec<Float> = remember(animSpeed) {
        when (animSpeed) {
            AnimationSpeed.OFF -> snap()
            AnimationSpeed.SLOW -> spring(dampingRatio = 0.84f, stiffness = 210f)
            AnimationSpeed.NORMAL -> spring(dampingRatio = 0.82f, stiffness = 380f)
            AnimationSpeed.FAST -> spring(dampingRatio = 0.82f, stiffness = 680f)
        }
    }
    val glowAlphaSpec: AnimationSpec<Float> = remember(animSpeed) {
        if (animSpeed == AnimationSpeed.OFF) snap()
        else tween(StudioMotion.durationMs(200, animSpeed), easing = FastOutSlowInEasing)
    }
    val scaleIntervals = scaleType.orderedIntervals
    // 12 persistent spring-animated degree slots matching PianoRollEditor's smooth gliding scale glow
    val scaleGlowSlots = List(12) { slot ->
        val isActive = enabled && slot < scaleIntervals.size
        val initPc = if (slot < scaleIntervals.size) (activeRootPc + scaleIntervals[slot]) % 12 else activeRootPc
        val targetHolder = remember { floatArrayOf(initPc.toFloat()) }
        if (isActive) {
            val pc = (activeRootPc + scaleIntervals[slot]) % 12
            val prevMod = ((targetHolder[0].roundToInt() % 12) + 12) % 12
            var delta = pc - prevMod
            if (delta > 6) delta -= 12 else if (delta < -6) delta += 12
            targetHolder[0] += delta.toFloat()
        }
        val animPcFloat by animateFloatAsState(
            targetValue = targetHolder[0],
            animationSpec = glowGlideSpec,
            label = "globalScalePianoSlotPc_$slot"
        )
        val animAlpha by animateFloatAsState(
            targetValue = if (isActive) 1f else 0f,
            animationSpec = glowAlphaSpec,
            label = "globalScalePianoSlotAlpha_$slot"
        )
        animPcFloat to animAlpha
    }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
        }
    }

    val pianoHeight = if (compact) 46.dp else 66.dp
    val stepBtnW = if (compact) 20.dp else 24.dp
    val stepBtnH = if (compact) 20.dp else 24.dp
    val stepGap = 4.dp
    val pianoSideInset = stepBtnW + stepGap
    val pianoShape = StudioRoundedShape(if (compact) 7.dp else 9.dp)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        // 1. Playable Closed-Octave Sliding Piano ([baseMidi .. baseMidi + 12], 13 semitones)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = pianoSideInset)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pianoHeight)
                    .clip(pianoShape)
                    .border(
                        width = 0.75.dp,
                        color = if (p.isLight) Color(0xFF1A1D24).copy(alpha = 0.16f) else p.borderSubtle,
                        shape = pianoShape
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            var curRaw = hitTestContinuousPianoKey(
                                x = down.position.x,
                                y = down.position.y,
                                width = size.width.toFloat(),
                                height = size.height.toFloat(),
                                baseMidi = latestBaseMidi,
                                cameraLeftWhite = cameraLeftWhite.value
                            )
                            var curSounding = resolvePlayableMidi(curRaw)
                            pressedRawMidi = curRaw
                            pressedSoundingMidi = curSounding
                            latestKeyDownCb?.invoke(curSounding)
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    val newRaw = hitTestContinuousPianoKey(
                                        x = change.position.x,
                                        y = change.position.y,
                                        width = size.width.toFloat(),
                                        height = size.height.toFloat(),
                                        baseMidi = latestBaseMidi,
                                        cameraLeftWhite = cameraLeftWhite.value
                                    )
                                    if (newRaw != curRaw) {
                                        curRaw = newRaw
                                        pressedRawMidi = curRaw
                                        val newSounding = resolvePlayableMidi(newRaw)
                                        if (newSounding != curSounding) {
                                            latestKeyUpCb?.invoke(curSounding)
                                            curSounding = newSounding
                                            pressedSoundingMidi = curSounding
                                            latestKeyDownCb?.invoke(curSounding)
                                        }
                                    }
                                }
                            } finally {
                                if (pressedSoundingMidi >= 0) {
                                    latestKeyUpCb?.invoke(pressedSoundingMidi)
                                    pressedSoundingMidi = -1
                                    pressedRawMidi = -1
                                }
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val camLeft = cameraLeftWhite.value
                val whiteW = w / CLOSED_OCTAVE_VIEW_WHITES
                val blackW = whiteW * 0.60f
                val blackH = h * 0.58f
                val blackCorner = (if (compact) 2.5.dp else 3.5.dp).toPx()

                val minOct = Math.floorDiv(camLeft.toInt() - 2, 7)
                val maxOct = Math.floorDiv((camLeft + CLOSED_OCTAVE_VIEW_WHITES).toInt() + 2, 7)
                val minMidiDraw = (minOct * 12).coerceAtLeast(12)
                val maxMidiDraw = ((maxOct + 1) * 12 + 11).coerceAtMost(120)

                // Pass 1: White key bodies
                val whiteTop = if (p.isLight) Color(0xFFFCFCFE) else Color(0xFFECEEF3)
                val whiteBottom = if (p.isLight) Color(0xFFF0F2F6) else Color(0xFFDFE3EB)
                drawRect(
                    brush = Brush.verticalGradient(colors = listOf(whiteTop, whiteBottom)),
                    size = Size(w, h)
                )

                fun drawKeyTopAnchoredGlow(
                    left: Float,
                    keyW: Float,
                    keyLen: Float,
                    isRootKey: Boolean,
                    isBlack: Boolean,
                    alphaScale: Float = 1f
                ) {
                    val a = alphaScale.coerceIn(0f, 1f)
                    if (a <= 0.01f) return
                    val glowCol = if (isRootKey) rootGlow else baseGlow
                    val washEndY = (keyLen * (if (isRootKey) 0.80f else 0.60f)).coerceAtLeast(1f)
                    val baseBandH = if (isRootKey) {
                        if (isBlack) 4.5.dp.toPx() else 6.dp.toPx()
                    } else {
                        if (isBlack) 3.2.dp.toPx() else 4.dp.toPx()
                    }
                    val topAlpha = (if (isRootKey) 0.94f else 0.58f) * a
                    val midAlpha = (if (isRootKey) 0.46f else 0.22f) * a
                    val solidAlpha = (if (isRootKey) 0.98f else 0.72f) * a
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                glowCol.copy(alpha = topAlpha),
                                glowCol.copy(alpha = midAlpha),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = washEndY
                        ),
                        topLeft = Offset(left, 0f),
                        size = Size(keyW, washEndY)
                    )
                    drawRect(
                        color = glowCol.copy(alpha = solidAlpha),
                        topLeft = Offset(left, 0f),
                        size = Size(keyW, baseBandH)
                    )
                }

                // Pass 2a: Smooth gliding top-anchored scale glow on white keys (non-root first, root on top)
                clipRect(0f, 0f, w, h) {
                    fun drawWhiteGlidingSlot(slot: Int) {
                        val (animPcFloat, slotAlpha) = scaleGlowSlots[slot]
                        if (slotAlpha <= 0.01f) return
                        val isRootSlot = (slot == 0)
                        val wrappedPc = ((animPcFloat % 12f) + 12f) % 12f
                        val bw = midiFloatBlackWeight(wrappedPc)
                        val whiteAlpha = slotAlpha * (1f - bw * 0.72f)
                        if (whiteAlpha <= 0.01f) return
                        for (oct in minOct..maxOct) {
                            val cx = (midiFloatCenterWhiteUnits(oct * 12f + wrappedPc) - camLeft) * whiteW
                            val left = cx - whiteW * 0.5f
                            if (left + whiteW < -2f || left > w + 2f) continue
                            drawKeyTopAnchoredGlow(left, whiteW, h, isRootKey = isRootSlot, isBlack = false, alphaScale = whiteAlpha)
                        }
                    }
                    for (slot in 1 until 12) drawWhiteGlidingSlot(slot)
                    drawWhiteGlidingSlot(0)
                }

                // Pass 2b: White key pressed fill and dividers
                val dividerColor = Color(0xFF1A1D24).copy(alpha = if (p.isLight) 0.16f else 0.30f)
                val dividerStroke = 0.8.dp.toPx()
                for (m in minMidiDraw..maxMidiDraw) {
                    if (isBlackKey(m)) continue
                    val left = (midiWhiteLeftUnits(m) - camLeft) * whiteW
                    if (left + whiteW < -2f || left > w + 2f) continue
                    val isThisPressed = (pressedSoundingMidi == m || (pressedRawMidi == m && !snapToScale))
                    if (isThisPressed) {
                        drawRect(
                            color = pressedAccent.copy(alpha = 0.85f),
                            topLeft = Offset(left, 0f),
                            size = Size(whiteW, h)
                        )
                    }
                    drawLine(
                        color = dividerColor,
                        start = Offset(left, 0f),
                        end = Offset(left, h),
                        strokeWidth = dividerStroke
                    )
                }

                // Pass 3: Black keys + smooth gliding top-anchored scale glow + pressed highlight
                val blackTopColor = Color(0xFF2E323C)
                val blackBottomColor = Color(0xFF1C1F26)
                for (m in minMidiDraw..maxMidiDraw) {
                    if (!isBlackKey(m)) continue
                    val cx = (midiCenterWhiteUnits(m) - camLeft) * whiteW
                    val left = cx - blackW * 0.5f
                    if (left + blackW < -2f || left > w + 2f) continue
                    val isThisPressed = (pressedSoundingMidi == m || (pressedRawMidi == m && !snapToScale))

                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.22f),
                        topLeft = Offset(left + 0.5.dp.toPx(), 0f),
                        size = Size(blackW, blackH + 1.2.dp.toPx()),
                        cornerRadius = CornerRadius(blackCorner, blackCorner)
                    )
                    if (isThisPressed) {
                        drawRoundRect(
                            color = pressedAccent.copy(alpha = 0.85f),
                            topLeft = Offset(left, -blackCorner),
                            size = Size(blackW, blackH + blackCorner),
                            cornerRadius = CornerRadius(blackCorner, blackCorner)
                        )
                    } else {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(blackTopColor, blackBottomColor),
                                startY = 0f,
                                endY = blackH
                            ),
                            topLeft = Offset(left, -blackCorner),
                            size = Size(blackW, blackH + blackCorner),
                            cornerRadius = CornerRadius(blackCorner, blackCorner)
                        )
                    }
                    // Clipped smooth gliding glow inside each black key silhouette (non-root first, root on top)
                    val keyRight = left + blackW
                    clipRect(left, 0f, keyRight, blackH) {
                        fun drawBlackKeyOverlapSlot(slot: Int) {
                            val (animPcFloat, slotAlpha) = scaleGlowSlots[slot]
                            if (slotAlpha <= 0.01f) return
                            val isRootSlot = (slot == 0)
                            val wrappedPc = ((animPcFloat % 12f) + 12f) % 12f
                            val bw = midiFloatBlackWeight(wrappedPc)
                            val blackAlpha = slotAlpha * bw
                            if (blackAlpha <= 0.01f) return
                            val keyOct = Math.floorDiv(m, 12)
                            for (oct in (keyOct - 1)..(keyOct + 1)) {
                                val slotCx = (midiFloatCenterWhiteUnits(oct * 12f + wrappedPc) - camLeft) * whiteW
                                val slotLeft = slotCx - blackW * 0.5f
                                if (slotLeft + blackW < left || slotLeft > keyRight) continue
                                drawKeyTopAnchoredGlow(slotLeft, blackW, blackH, isRootKey = isRootSlot, isBlack = true, alphaScale = blackAlpha)
                            }
                        }
                        for (slot in 1 until 12) drawBlackKeyOverlapSlot(slot)
                        drawBlackKeyOverlapSlot(0)
                    }
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (isThisPressed) 0.34f else 0.10f),
                        topLeft = Offset(left + 0.6.dp.toPx(), -blackCorner),
                        size = Size((blackW - 1.2.dp.toPx()).coerceAtLeast(1f), blackH + blackCorner - 0.6.dp.toPx()),
                        cornerRadius = CornerRadius(blackCorner, blackCorner),
                        style = Stroke(width = 0.6.dp.toPx())
                    )
                }

                // Pass 4: Crisp note names along bottom (showing octave on C and root keys!)
                if (!compact) {
                    labelPaint.textSize = 7.8.sp.toPx()
                    val labelY = h - 5.dp.toPx()
                    for (m in minMidiDraw..maxMidiDraw) {
                        if (isBlackKey(m)) continue
                        val left = (midiWhiteLeftUnits(m) - camLeft) * whiteW
                        val cx = left + whiteW * 0.5f
                        if (cx < -whiteW * 0.3f || cx > w + whiteW * 0.3f) continue
                        val pc = Math.floorMod(m, 12)
                        val isThisPressed = (pressedSoundingMidi == m || (pressedRawMidi == m && !snapToScale))
                        val isRootKey = enabled && pc == activeRootPc
                        val inScale = enabled && scaleType.containsPitch(pc, activeRootPc)
                        val showOctave = (pc == 0 || m == activeThumbMidi || m == activeThumbMidi + 12)
                        val label = if (showOctave) midiNoteLabelWithOctave(m) else SCALE_PITCH_NAMES[pc]
                        labelPaint.typeface = Typeface.create(
                            Typeface.MONOSPACE,
                            if (isRootKey || inScale || isThisPressed) Typeface.BOLD else Typeface.NORMAL
                        )
                        labelPaint.color = when {
                            isThisPressed -> p.onAccent
                            isRootKey -> rootGlow
                            inScale -> Color(0xFF14161D).copy(alpha = 0.86f)
                            else -> Color(0xFF4B5563).copy(alpha = 0.52f)
                        }.toArgb()
                        drawContext.canvas.nativeCanvas.drawText(label, cx, labelY, labelPaint)
                    }
                }
            }
        }

        // 2. Sliding Root Stepper Slider Directly Beneath the Closed-Octave Piano
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(stepGap)
        ) {
            Box(
                modifier = Modifier
                    .size(width = stepBtnW, height = stepBtnH)
                    .clip(StudioRoundedShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(6.dp))
                    .clickable {
                        val target = (latestBaseMidi - 1).coerceAtLeast(MIN_SCALE_BASE_MIDI)
                        commitSlideToTargetMidi(target)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "-1",
                    tint = p.textPrimary,
                    modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                )
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 22.dp else 26.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat()
                            if (w > 0f) {
                                val target = nearestMidiInClosedOctave(offset.x / w, latestBaseMidi, cameraLeftWhite.value)
                                if (target != latestBaseMidi) {
                                    commitSlideToTargetMidi(target, pauseBeforeSlideMs = 80L)
                                } else {
                                    latestOnSelectRoot(Math.floorMod(target, 12))
                                }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                slideAnimJob?.cancel()
                                isDraggingSlider = true
                                val w = size.width.toFloat()
                                if (w > 0f) {
                                    val target = nearestMidiInClosedOctave(offset.x / w, latestBaseMidi, cameraLeftWhite.value)
                                    activeThumbMidi = target
                                }
                            },
                            onDragEnd = {
                                isDraggingSlider = false
                                commitSlideToTargetMidi(activeThumbMidi)
                            },
                            onDragCancel = {
                                isDraggingSlider = false
                                activeThumbMidi = latestBaseMidi
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val w = size.width.toFloat()
                                if (w > 0f) {
                                    val target = nearestMidiInClosedOctave(change.position.x / w, latestBaseMidi, cameraLeftWhite.value)
                                    if (target != activeThumbMidi) {
                                        activeThumbMidi = target
                                    }
                                }
                            }
                        )
                    }
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val camLeft = cameraLeftWhite.value
                val trackY = h * 0.58f
                val trackH = (if (compact) 2.6.dp else 3.2.dp).toPx()
                val thumbXFrac = ((midiCenterWhiteUnits(activeThumbMidi) - camLeft) / CLOSED_OCTAVE_VIEW_WHITES)
                    .coerceIn(0.02f, 0.98f)
                val thumbX = thumbXFrac * w
                val thumbR = (if (compact) 5.2.dp else 6.4.dp).toPx()

                // Base slider rail
                drawRoundRect(
                    color = p.bgDeepest.copy(alpha = if (p.isLight) 0.22f else 0.78f),
                    topLeft = Offset(0f, trackY - trackH * 0.5f),
                    size = Size(w, trackH),
                    cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f)
                )

                // Chromatic key-aligned ticks across visible sliding window (including incoming keys during glide!)
                val tickMinMidi = (baseMidi - 2).coerceAtLeast(12)
                val tickMaxMidi = (maxOf(baseMidi, activeThumbMidi) + 14).coerceAtMost(120)
                for (m in tickMinMidi..tickMaxMidi) {
                    val txFrac = (midiCenterWhiteUnits(m) - camLeft) / CLOSED_OCTAVE_VIEW_WHITES
                    if (txFrac < 0.01f || txFrac > 0.99f) continue
                    val tx = txFrac * w
                    val black = isBlackKey(m)
                    val isCurrent = (m == activeThumbMidi)
                    val tickTop = if (black) trackY - (if (compact) 5.dp else 6.dp).toPx() else trackY - (if (compact) 3.dp else 3.5.dp).toPx()
                    val tickBottom = if (black) trackY + (if (compact) 2.2.dp else 2.8.dp).toPx() else trackY + (if (compact) 4.5.dp else 5.5.dp).toPx()
                    val tickColor = when {
                        isCurrent -> rootGlow
                        black -> p.textMuted.copy(alpha = 0.52f)
                        else -> p.textMuted.copy(alpha = 0.36f)
                    }
                    drawLine(
                        color = tickColor,
                        start = Offset(tx, tickTop),
                        end = Offset(tx, tickBottom),
                        strokeWidth = (if (isCurrent) 1.6.dp else 1.dp).toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Vertical dashed alignment indicator pointing up to the exact root key on the piano above
                val activeThumbColor = if (enabled) rootGlow else p.textSecondary
                val dashLen = 2.dp.toPx()
                val gapLen = 1.6.dp.toPx()
                drawLine(
                    color = activeThumbColor.copy(alpha = if (enabled) 0.78f else 0.40f),
                    start = Offset(thumbX, 0f),
                    end = Offset(thumbX, (trackY - thumbR).coerceAtLeast(0f)),
                    strokeWidth = 1.3.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashLen, gapLen), 0f)
                )

                // Soft glowing halo behind thumb
                drawCircle(
                    color = activeThumbColor.copy(alpha = if (enabled) 0.28f else 0.14f),
                    radius = thumbR * 1.42f,
                    center = Offset(thumbX, trackY)
                )

                // Crisp tactile thumb
                drawCircle(
                    color = activeThumbColor,
                    radius = thumbR,
                    center = Offset(thumbX, trackY)
                )
                drawCircle(
                    color = Color.White.copy(alpha = if (p.isLight) 0.90f else 0.75f),
                    radius = thumbR,
                    center = Offset(thumbX, trackY),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                drawCircle(
                    color = p.onAccent.copy(alpha = 0.92f),
                    radius = thumbR * 0.32f,
                    center = Offset(thumbX, trackY)
                )
            }

            Box(
                modifier = Modifier
                    .size(width = stepBtnW, height = stepBtnH)
                    .clip(StudioRoundedShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(6.dp))
                    .clickable {
                        commitSlideToTargetMidi(latestBaseMidi + 1)
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "+1",
                    tint = p.textPrimary,
                    modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                )
            }
        }

        // 3. Collapsible Categorized Scale Dropdown Selector (23 ScaleTypes)
        // Uses inline accordion dropdown when inside global scale Popup so menu always opens
        // directly beneath the button instead of snapping to the left edge of the screen.
        ScaleTypeDropdownSelector(
            enabled = enabled,
            safeRoot = safeRoot,
            scaleType = scaleType,
            compact = compact,
            accentColor = rootGlow,
            secondaryColor = baseGlow,
            onSelectScaleType = onSelectScaleType,
            onScaleMenuExpandedChange = onScaleMenuExpandedChange,
            inlineExpandable = true,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Compact Clip-Inspector Scale Control (NO redundant piano graphic):
 *  - Large monospace Root Letter Badge with animated horizontal slide/fade + flanking `-` / `+` steppers
 *  - Compact horizontal 12-step chromatic root slider directly beneath
 *  - Shared categorized 23-scale collapsible dropdown selector
 */
@Composable
fun ScaleRootLetterControl(
    enabled: Boolean,
    root: Int,
    scaleType: ScaleType,
    accentColor: Color,
    onSelectRoot: (Int) -> Unit,
    onSelectScaleType: (ScaleType) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val safeRoot = ((root % 12) + 12) % 12
    val latestOnSelectRoot by rememberUpdatedState(onSelectRoot)

    val glideSpec: AnimationSpec<Float> = remember(animSpeed) {
        when (animSpeed) {
            AnimationSpeed.OFF -> snap()
            AnimationSpeed.SLOW -> spring(dampingRatio = 0.84f, stiffness = 210f)
            AnimationSpeed.NORMAL -> spring(dampingRatio = 0.82f, stiffness = 380f)
            AnimationSpeed.FAST -> spring(dampingRatio = 0.82f, stiffness = 680f)
        }
    }
    val animRootStep by animateFloatAsState(
        targetValue = safeRoot.toFloat(),
        animationSpec = glideSpec,
        label = "clipRootLetterSliderPos"
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 1. Compact Root Letter Showcase + Stepper Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(StudioRoundedShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(6.dp))
                    .clickable { latestOnSelectRoot((safeRoot + 11) % 12) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "-1",
                    tint = p.textPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }

            // Center large crisp monospace Root Letter Badge with directional horizontal slide/fade
            val badgeShape = StudioRoundedShape(8.dp)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .clip(badgeShape)
                    .background(
                        if (enabled) accentColor.copy(alpha = 0.16f)
                        else p.bgSurface.copy(alpha = 0.85f)
                    )
                    .border(
                        width = 0.7.dp,
                        color = if (enabled) accentColor.copy(alpha = 0.45f) else p.borderHairline,
                        shape = badgeShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = safeRoot,
                    transitionSpec = {
                        if (animSpeed == AnimationSpeed.OFF) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val dur = StudioMotion.durationMs(150, animSpeed)
                            val forward = ((targetState - initialState + 12) % 12) in 1..6
                            val enterOffset = { fullW: Int -> if (forward) fullW / 2 else -fullW / 2 }
                            val exitOffset = { fullW: Int -> if (forward) -fullW / 2 else fullW / 2 }
                            (slideInHorizontally(tween(dur, easing = FastOutSlowInEasing), enterOffset) +
                                fadeIn(tween(dur))) togetherWith
                                (slideOutHorizontally(tween(dur, easing = FastOutSlowInEasing), exitOffset) +
                                    fadeOut(tween(dur)))
                        }
                    },
                    label = "rootLetterBadge"
                ) { shownRoot ->
                    Text(
                        text = SCALE_PITCH_NAMES[shownRoot.coerceIn(0, 11)],
                        color = if (enabled) accentColor else p.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(StudioRoundedShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, StudioRoundedShape(6.dp))
                    .clickable { latestOnSelectRoot((safeRoot + 1) % 12) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "+1",
                    tint = p.textPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // 2. Compact Horizontal 12-Step Root Slider Bar (tap or slide smoothly across C..B)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .padding(horizontal = 2.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat()
                        if (w > 0f) {
                            val pad = 6.dp.toPx()
                            val usable = (w - pad * 2f).coerceAtLeast(1f)
                            val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                            latestOnSelectRoot((frac * 11f).roundToInt().coerceIn(0, 11))
                        }
                    }
                }
                .pointerInput(Unit) {
                    var lastPc = -1
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat()
                            if (w > 0f) {
                                val pad = 6.dp.toPx()
                                val usable = (w - pad * 2f).coerceAtLeast(1f)
                                val frac = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                                val pc = (frac * 11f).roundToInt().coerceIn(0, 11)
                                lastPc = pc
                                latestOnSelectRoot(pc)
                            }
                        },
                        onDragEnd = { lastPc = -1 },
                        onDragCancel = { lastPc = -1 },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat()
                            if (w > 0f) {
                                val pad = 6.dp.toPx()
                                val usable = (w - pad * 2f).coerceAtLeast(1f)
                                val frac = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                                val pc = (frac * 11f).roundToInt().coerceIn(0, 11)
                                if (pc != lastPc) {
                                    lastPc = pc
                                    latestOnSelectRoot(pc)
                                }
                            }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val pad = 6.dp.toPx()
            val usable = (w - pad * 2f).coerceAtLeast(1f)
            val cy = h * 0.5f
            val trackH = 2.6.dp.toPx()
            val thumbX = pad + (animRootStep / 11f) * usable
            val thumbR = 5.dp.toPx()
            val activeCol = if (enabled) accentColor else p.textSecondary

            // Rail background
            drawRoundRect(
                color = p.bgDeepest.copy(alpha = if (p.isLight) 0.22f else 0.78f),
                topLeft = Offset(pad, cy - trackH * 0.5f),
                size = Size(usable, trackH),
                cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f)
            )
            // Active fill up to thumb
            val fillW = (thumbX - pad).coerceAtLeast(0f)
            if (fillW > 0.5f) {
                drawRoundRect(
                    color = activeCol.copy(alpha = if (enabled) 0.45f else 0.22f),
                    topLeft = Offset(pad, cy - trackH * 0.5f),
                    size = Size(fillW, trackH),
                    cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f)
                )
            }
            // 12 chromatic ticks (sharp notes taller upward, natural notes downward)
            for (pc in 0 until 12) {
                val tx = pad + (pc / 11f) * usable
                val black = isBlackKey(pc)
                val isCurrent = (pc == safeRoot)
                val tickTop = cy - (if (black) 4.4.dp else 2.6.dp).toPx()
                val tickBot = cy + (if (black) 2.2.dp else 3.8.dp).toPx()
                drawLine(
                    color = when {
                        isCurrent -> activeCol
                        black -> p.textMuted.copy(alpha = 0.52f)
                        else -> p.textMuted.copy(alpha = 0.34f)
                    },
                    start = Offset(tx, tickTop),
                    end = Offset(tx, tickBot),
                    strokeWidth = (if (isCurrent) 1.5.dp else 0.9.dp).toPx(),
                    cap = StrokeCap.Round
                )
            }
            // Soft halo + tactile thumb
            drawCircle(
                color = activeCol.copy(alpha = if (enabled) 0.26f else 0.12f),
                radius = thumbR * 1.4f,
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = activeCol,
                radius = thumbR,
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = Color.White.copy(alpha = if (p.isLight) 0.90f else 0.72f),
                radius = thumbR,
                center = Offset(thumbX, cy),
                style = Stroke(width = 1.1.dp.toPx())
            )
        }

        // 3. Shared Categorized 23-Scale Collapsible Dropdown Selector
        ScaleTypeDropdownSelector(
            enabled = enabled,
            safeRoot = safeRoot,
            scaleType = scaleType,
            compact = true,
            accentColor = accentColor,
            secondaryColor = accentColor,
            onSelectScaleType = onSelectScaleType,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ScaleTypeDropdownSelector(
    enabled: Boolean,
    safeRoot: Int,
    scaleType: ScaleType,
    compact: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    onSelectScaleType: (ScaleType) -> Unit,
    onScaleMenuExpandedChange: ((Boolean) -> Unit)? = null,
    inlineExpandable: Boolean = false,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val isZh = s.cancel == "取消"

    var scaleMenuOpen by remember { mutableStateOf(false) }
    val latestMenuExpandedCb by rememberUpdatedState(onScaleMenuExpandedChange)
    LaunchedEffect(scaleMenuOpen) {
        latestMenuExpandedCb?.invoke(scaleMenuOpen)
    }
    DisposableEffect(Unit) {
        onDispose { latestMenuExpandedCb?.invoke(false) }
    }

    val groups = remember(isZh) {
        listOf(
            (if (isZh) "七声与中古调式" else "Diatonic & Modes") to DIATONIC_AND_MODES,
            (if (isZh) "五声与民族调式" else "Pentatonic & Ethnic") to PENTATONIC_AND_ETHNIC,
            (if (isZh) "布鲁斯与对称" else "Blues & Symmetric") to BLUES_AND_SYMMETRIC
        )
    }

    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth()) {
            val triggerShape = StudioRoundedShape(if (compact) 8.dp else 10.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 26.dp else 32.dp)
                    .clip(triggerShape)
                    .background(p.bgSurface)
                    .border(
                        width = if (scaleMenuOpen && inlineExpandable) 1.dp else 0.7.dp,
                        color = if (scaleMenuOpen && inlineExpandable) secondaryColor.copy(alpha = 0.7f) else p.borderHairline,
                        shape = triggerShape
                    )
                    .clickable { scaleMenuOpen = !scaleMenuOpen }
                    .padding(horizontal = if (compact) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
            ) {
                // Root badge pill
                Box(
                    modifier = Modifier
                        .clip(StudioRoundedShape(5.dp))
                        .background(
                            if (enabled) accentColor.copy(alpha = 0.20f)
                            else p.bgElevated.copy(alpha = 0.75f)
                        )
                        .padding(horizontal = if (compact) 4.dp else 6.dp, vertical = 1.5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = SCALE_PITCH_NAMES[safeRoot],
                        color = if (enabled) accentColor else p.textSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = if (compact) 9.5.sp else 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Current scale name
                Text(
                    text = s.scaleTypeName(scaleType),
                    color = if (enabled) p.textPrimary else p.textSecondary,
                    fontSize = if (compact) 10.sp else 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Note count badge ("7N", "5N", etc.)
                Text(
                    text = "${scaleType.noteCount}N",
                    color = if (enabled) secondaryColor else p.textMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = if (compact) 8.5.sp else 9.5.sp,
                    fontWeight = FontWeight.Bold
                )

                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = if (scaleMenuOpen && inlineExpandable) secondaryColor else p.textMuted,
                    modifier = Modifier.size(if (compact) 14.dp else 16.dp)
                )
            }

            if (!inlineExpandable) {
                StudioDropdownMenu(
                    expanded = scaleMenuOpen,
                    onDismissRequest = { scaleMenuOpen = false },
                    modifier = Modifier.heightIn(max = 320.dp)
                ) {
                    groups.forEachIndexed { groupIdx, (headerTitle, items) ->
                        if (groupIdx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 3.dp, horizontal = 10.dp),
                                thickness = 0.6.dp,
                                color = p.borderHairline
                            )
                        }
                        Text(
                            text = headerTitle,
                            color = p.textMuted,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                        items.forEach { st ->
                            val selected = (st == scaleType)
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = s.scaleTypeName(st),
                                            color = if (selected) secondaryColor else p.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "${st.noteCount}N",
                                                color = if (selected) secondaryColor else p.textMuted,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = secondaryColor,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                },
                                onClick = {
                                    scaleMenuOpen = false
                                    onSelectScaleType(st)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (inlineExpandable) {
            val animMs = StudioMotion.durationMs(180, animSpeed)
            AnimatedVisibility(
                visible = scaleMenuOpen,
                enter = if (animMs <= 0) EnterTransition.None else expandVertically(tween(animMs, easing = FastOutSlowInEasing)) + fadeIn(tween(animMs)),
                exit = if (animMs <= 0) ExitTransition.None else shrinkVertically(tween(animMs, easing = FastOutSlowInEasing)) + fadeOut(tween(animMs))
            ) {
                val listShape = StudioRoundedShape(12.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .heightIn(max = 236.dp)
                        .clip(listShape)
                        .background(p.bgSurface.copy(alpha = 0.96f))
                        .border(0.75.dp, p.borderHairline, listShape)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                ) {
                    groups.forEachIndexed { groupIdx, (headerTitle, items) ->
                        if (groupIdx > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 3.dp, horizontal = 10.dp),
                                thickness = 0.6.dp,
                                color = p.borderHairline
                            )
                        }
                        Text(
                            text = headerTitle,
                            color = p.textMuted,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                        items.forEach { st ->
                            val selected = (st == scaleType)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (selected) secondaryColor.copy(alpha = 0.14f) else Color.Transparent)
                                    .clickable {
                                        scaleMenuOpen = false
                                        onSelectScaleType(st)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = s.scaleTypeName(st),
                                    color = if (selected) secondaryColor else p.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${st.noteCount}N",
                                        color = if (selected) secondaryColor else p.textMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = secondaryColor,
                                            modifier = Modifier.size(13.dp)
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
