package com.irideswave.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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

private fun isBlackKey(pc: Int): Boolean {
    val m = ((pc % 12) + 12) % 12
    return m == 1 || m == 3 || m == 6 || m == 8 || m == 10
}

/**
 * Exact chromatic center position on [0f..1f] for a 1-octave C..B piano:
 *  - 7 white keys: equal 1/7 width, centered at (wIdx + 0.5) / 7
 *  - 5 black keys: centered at white-key boundaries 1/7, 2/7, 4/7, 5/7, 6/7
 */
private fun keyCenterFrac(pc: Int): Float = when (((pc % 12) + 12) % 12) {
    0 -> 0.5f / 7f
    1 -> 1.0f / 7f
    2 -> 1.5f / 7f
    3 -> 2.0f / 7f
    4 -> 2.5f / 7f
    5 -> 3.5f / 7f
    6 -> 4.0f / 7f
    7 -> 4.5f / 7f
    8 -> 5.0f / 7f
    9 -> 5.5f / 7f
    10 -> 6.0f / 7f
    else -> 6.5f / 7f
}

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

private fun hitTestPianoKey(x: Float, y: Float, width: Float, height: Float): Int {
    if (width <= 0f || height <= 0f) return 0
    val whiteW = width / 7f
    val blackW = whiteW * 0.60f
    val blackH = height * 0.58f
    if (y <= blackH) {
        val halfHit = blackW * 0.54f
        for (pc in BLACK_KEY_SEMITONES) {
            val cx = keyCenterFrac(pc) * width
            if (abs(x - cx) <= halfHit) return pc
        }
    }
    val wIdx = (x / whiteW).toInt().coerceIn(0, 6)
    return WHITE_KEY_SEMITONES[wIdx]
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private data class DegreeSlotAnimState(
    val xFrac: Float,
    val isBlack: Float,
    val alpha: Float
)

/**
 * Shared Morandi Liquid-Glass 1-Octave Playable Scale Piano (audition-only keys, zero root switch)
 * + Piano-Roll-Matching Base-Anchored Gradient Glow with Silky Degree-Wise Gliding
 * + Pixel-Aligned Root Stepper Slider + Categorized Collapsible 23-Scale Selector.
 */
@Composable
fun ScalePianoControl(
    enabled: Boolean,
    root: Int,
    scaleType: ScaleType,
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
    val safeRoot = ((root % 12) + 12) % 12
    val intervals = scaleType.orderedIntervals

    val latestOnSelectRoot by rememberUpdatedState(onSelectRoot)
    val latestKeyDownCb by rememberUpdatedState(onPlayKeyDown)
    val latestKeyUpCb by rememberUpdatedState(onPlayKeyUp)

    var pressedPc by remember { mutableIntStateOf(-1) }
    DisposableEffect(Unit) {
        onDispose {
            if (pressedPc >= 0) {
                latestKeyUpCb?.invoke(60 + pressedPc)
                pressedPc = -1
            }
        }
    }

    val baseGlow = glowColor ?: p.accentSecondary
    val rootGlow = glowColor ?: p.accentPrimary
    val pressedAccent = glowColor ?: p.accentPrimary

    val glideSpec: AnimationSpec<Float> = remember(animSpeed) {
        when (animSpeed) {
            AnimationSpeed.OFF -> snap()
            AnimationSpeed.SLOW -> spring(dampingRatio = 0.84f, stiffness = 210f)
            AnimationSpeed.NORMAL -> spring(dampingRatio = 0.82f, stiffness = 380f)
            AnimationSpeed.FAST -> spring(dampingRatio = 0.82f, stiffness = 680f)
        }
    }
    val alphaSpec: AnimationSpec<Float> = remember(animSpeed) {
        if (animSpeed == AnimationSpeed.OFF) snap()
        else tween(StudioMotion.durationMs(200, animSpeed), easing = FastOutSlowInEasing)
    }

    // 12 persistent animated degree highlight slots so changing root or switching between
    // scales of the same cardinality (e.g. any 7-note mode or any 5-note pentatonic) glides 1-to-1!
    val slotStates = List(12) { slot ->
        val isActive = enabled && slot < intervals.size
        val initialPc = if (slot < intervals.size) (safeRoot + intervals[slot]) % 12 else safeRoot
        // Non-snapshot cache so inactive slots hold their last key position without state writes during composition
        val lastPos = remember {
            floatArrayOf(keyCenterFrac(initialPc), if (isBlackKey(initialPc)) 1f else 0f)
        }

        if (isActive) {
            val pc = (safeRoot + intervals[slot]) % 12
            lastPos[0] = keyCenterFrac(pc)
            lastPos[1] = if (isBlackKey(pc)) 1f else 0f
        }

        val animX by animateFloatAsState(
            targetValue = lastPos[0],
            animationSpec = glideSpec,
            label = "scaleSlotX_$slot"
        )
        val animBlack by animateFloatAsState(
            targetValue = lastPos[1],
            animationSpec = glideSpec,
            label = "scaleSlotBlack_$slot"
        )
        val animAlpha by animateFloatAsState(
            targetValue = if (isActive) 1f else 0f,
            animationSpec = alphaSpec,
            label = "scaleSlotAlpha_$slot"
        )
        DegreeSlotAnimState(xFrac = animX, isBlack = animBlack, alpha = animAlpha)
    }

    val animThumbXFrac by animateFloatAsState(
        targetValue = keyCenterFrac(safeRoot),
        animationSpec = glideSpec,
        label = "scaleRootThumbX"
    )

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
    val pianoShape = RoundedCornerShape(if (compact) 7.dp else 9.dp)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
    ) {
        // 1. Playable 1-Octave Piano Graphic (C4=60..B4=71, audition & glissando only; NO root switch!)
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
                            var curPc = hitTestPianoKey(
                                x = down.position.x,
                                y = down.position.y,
                                width = size.width.toFloat(),
                                height = size.height.toFloat()
                            )
                            pressedPc = curPc
                            latestKeyDownCb?.invoke(60 + curPc)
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
                                    val newPc = hitTestPianoKey(
                                        x = change.position.x,
                                        y = change.position.y,
                                        width = size.width.toFloat(),
                                        height = size.height.toFloat()
                                    )
                                    if (newPc != curPc) {
                                        latestKeyUpCb?.invoke(60 + curPc)
                                        curPc = newPc
                                        pressedPc = curPc
                                        latestKeyDownCb?.invoke(60 + curPc)
                                    }
                                }
                            } finally {
                                if (pressedPc >= 0) {
                                    latestKeyUpCb?.invoke(60 + pressedPc)
                                    pressedPc = -1
                                }
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val whiteW = w / 7f
                val blackW = whiteW * 0.60f
                val blackH = h * 0.58f
                val blackCorner = (if (compact) 2.5.dp else 3.5.dp).toPx()

                // Pass 1: White key bodies & subtle Morandi sheen
                val whiteTop = if (p.isLight) Color(0xFFFCFCFE) else Color(0xFFECEEF3)
                val whiteBottom = if (p.isLight) Color(0xFFF0F2F6) else Color(0xFFDFE3EB)
                drawRect(
                    brush = Brush.verticalGradient(colors = listOf(whiteTop, whiteBottom)),
                    size = Size(w, h)
                )

                // Helper to render Piano-Roll-matching top-edge base-anchored gradient glow for a slot
                fun drawTopAnchoredGlowSlot(slot: Int, layerWeight: Float) {
                    val st = slotStates[slot]
                    val effAlpha = st.alpha * layerWeight
                    if (effAlpha <= 0.01f) return
                    val isRootSlot = (slot == 0)
                    val glowCol = if (isRootSlot) rootGlow else baseGlow
                    val cx = st.xFrac * w
                    val slotW = lerpF(whiteW * 0.96f, blackW, st.isBlack)
                    val keyLen = lerpF(h, blackH, st.isBlack)
                    val washEndY = (keyLen * (if (isRootSlot) 0.80f else 0.60f)).coerceAtLeast(1f)
                    val baseBandH = if (isRootSlot) {
                        lerpF(6.dp.toPx(), 4.5.dp.toPx(), st.isBlack)
                    } else {
                        lerpF(4.dp.toPx(), 3.2.dp.toPx(), st.isBlack)
                    }
                    val left = cx - slotW * 0.5f

                    val topAlpha = (if (isRootSlot) 0.94f else 0.58f) * effAlpha
                    val midAlpha = (if (isRootSlot) 0.46f else 0.22f) * effAlpha
                    val solidAlpha = (if (isRootSlot) 0.98f else 0.72f) * effAlpha

                    // 1. Rich vertical gradient wash from top root edge fading smoothly to transparent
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
                        size = Size(slotW, washEndY)
                    )
                    // 2. Solid base band anchored flush along the top key-root edge
                    drawRect(
                        color = glowCol.copy(alpha = solidAlpha),
                        topLeft = Offset(left, 0f),
                        size = Size(slotW, baseBandH)
                    )
                }

                // Pass 2: White-key gliding base-anchored gradient glow (sits naturally beneath black keys!)
                for (slot in 11 downTo 1) {
                    val whiteWeight = (1f - slotStates[slot].isBlack).coerceIn(0f, 1f)
                    drawTopAnchoredGlowSlot(slot, whiteWeight)
                }
                drawTopAnchoredGlowSlot(0, (1f - slotStates[0].isBlack).coerceIn(0f, 1f))

                // Pressed white-key crisp feedback (underneath black keys)
                if (pressedPc >= 0 && !isBlackKey(pressedPc)) {
                    val wIdx = WHITE_KEY_SEMITONES.indexOf(pressedPc)
                    if (wIdx >= 0) {
                        drawRect(
                            color = pressedAccent.copy(alpha = 0.85f),
                            topLeft = Offset(wIdx * whiteW, 0f),
                            size = Size(whiteW, h)
                        )
                    }
                }

                // White key vertical dividers
                val dividerColor = Color(0xFF1A1D24).copy(alpha = if (p.isLight) 0.16f else 0.30f)
                val dividerStroke = 0.8.dp.toPx()
                for (i in 1 until 7) {
                    val x = i * whiteW
                    drawLine(
                        color = dividerColor,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = dividerStroke
                    )
                }

                // Pass 3: Black keys (C#, D#, F#, G#, A#)
                val blackTopColor = Color(0xFF2E323C)
                val blackBottomColor = Color(0xFF1C1F26)
                for (pc in BLACK_KEY_SEMITONES) {
                    val cx = keyCenterFrac(pc) * w
                    val left = cx - blackW * 0.5f
                    val isThisBlackPressed = (pressedPc == pc)
                    // Subtle drop shadow under black key
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.22f),
                        topLeft = Offset(left + 0.5.dp.toPx(), 0f),
                        size = Size(blackW, blackH + 1.2.dp.toPx()),
                        cornerRadius = CornerRadius(blackCorner, blackCorner)
                    )
                    // Main charcoal black key body (flush top edge)
                    if (isThisBlackPressed) {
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
                    // Subtle rim sheen on black key
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (isThisBlackPressed) 0.34f else 0.10f),
                        topLeft = Offset(left + 0.6.dp.toPx(), -blackCorner),
                        size = Size((blackW - 1.2.dp.toPx()).coerceAtLeast(1f), blackH + blackCorner - 0.6.dp.toPx()),
                        cornerRadius = CornerRadius(blackCorner, blackCorner),
                        style = Stroke(width = 0.6.dp.toPx())
                    )
                }

                // Pass 4: Black-key gliding base-anchored gradient glow (on top of black keys!)
                for (slot in 11 downTo 1) {
                    val blackWeight = slotStates[slot].isBlack.coerceIn(0f, 1f)
                    drawTopAnchoredGlowSlot(slot, blackWeight)
                }
                drawTopAnchoredGlowSlot(0, slotStates[0].isBlack.coerceIn(0f, 1f))

                // Pass 5: Crisp white-key note names along bottom when !compact
                if (!compact) {
                    labelPaint.textSize = 8.sp.toPx()
                    val labelY = h - 5.dp.toPx()
                    for (wIdx in 0 until 7) {
                        val pc = WHITE_KEY_SEMITONES[wIdx]
                        val isThisPressed = (pressedPc == pc)
                        val isRootKey = enabled && pc == safeRoot
                        val inScale = enabled && scaleType.containsPitch(pc, safeRoot)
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
                        val cx = (wIdx + 0.5f) * whiteW
                        drawContext.canvas.nativeCanvas.drawText(WHITE_KEY_LABELS[wIdx], cx, labelY, labelPaint)
                    }
                }
            }
        }

        // 2. Pixel-Aligned Root Stepper Slider Directly Beneath the 1-Octave Piano
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(stepGap)
        ) {
            Box(
                modifier = Modifier
                    .size(width = stepBtnW, height = stepBtnH)
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, RoundedCornerShape(6.dp))
                    .clickable { latestOnSelectRoot((safeRoot + 11) % 12) },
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
                                latestOnSelectRoot(nearestSemitoneForFrac(offset.x / w))
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        var lastPc = -1
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val w = size.width.toFloat()
                                if (w > 0f) {
                                    val pc = nearestSemitoneForFrac(offset.x / w)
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
                                    val pc = nearestSemitoneForFrac(change.position.x / w)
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

                val trackY = h * 0.58f
                val trackH = (if (compact) 2.6.dp else 3.2.dp).toPx()
                val thumbX = animThumbXFrac * w
                val thumbR = (if (compact) 5.2.dp else 6.4.dp).toPx()

                // Base slider rail
                drawRoundRect(
                    color = p.bgDeepest.copy(alpha = if (p.isLight) 0.22f else 0.78f),
                    topLeft = Offset(0f, trackY - trackH * 0.5f),
                    size = Size(w, trackH),
                    cornerRadius = CornerRadius(trackH * 0.5f, trackH * 0.5f)
                )

                // 12 exact chromatic key-aligned ticks
                for (pc in 0 until 12) {
                    val tx = keyCenterFrac(pc) * w
                    val black = isBlackKey(pc)
                    val isCurrent = (pc == safeRoot)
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
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, RoundedCornerShape(6.dp))
                    .clickable { latestOnSelectRoot((safeRoot + 1) % 12) },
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
        ScaleTypeDropdownSelector(
            enabled = enabled,
            safeRoot = safeRoot,
            scaleType = scaleType,
            compact = compact,
            accentColor = rootGlow,
            secondaryColor = baseGlow,
            onSelectScaleType = onSelectScaleType,
            onScaleMenuExpandedChange = onScaleMenuExpandedChange,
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
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, RoundedCornerShape(6.dp))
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
            val badgeShape = RoundedCornerShape(8.dp)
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
                    .clip(RoundedCornerShape(6.dp))
                    .background(p.bgSurface)
                    .border(0.6.dp, p.borderHairline, RoundedCornerShape(6.dp))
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
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"

    var scaleMenuOpen by remember { mutableStateOf(false) }
    val latestMenuExpandedCb by rememberUpdatedState(onScaleMenuExpandedChange)
    LaunchedEffect(scaleMenuOpen) {
        latestMenuExpandedCb?.invoke(scaleMenuOpen)
    }
    DisposableEffect(Unit) {
        onDispose { latestMenuExpandedCb?.invoke(false) }
    }

    Box(modifier = modifier) {
        val triggerShape = RoundedCornerShape(if (compact) 8.dp else 10.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 26.dp else 32.dp)
                .clip(triggerShape)
                .background(p.bgSurface)
                .border(0.7.dp, p.borderHairline, triggerShape)
                .clickable { scaleMenuOpen = true }
                .padding(horizontal = if (compact) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp)
        ) {
            // Root badge pill
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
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
                tint = p.textMuted,
                modifier = Modifier.size(if (compact) 14.dp else 16.dp)
            )
        }

        StudioDropdownMenu(
            expanded = scaleMenuOpen,
            onDismissRequest = { scaleMenuOpen = false },
            modifier = Modifier.heightIn(max = 320.dp)
        ) {
            val groups = listOf(
                (if (isZh) "七声与中古调式" else "Diatonic & Modes") to DIATONIC_AND_MODES,
                (if (isZh) "五声与民族调式" else "Pentatonic & Ethnic") to PENTATONIC_AND_ETHNIC,
                (if (isZh) "布鲁斯与对称" else "Blues & Symmetric") to BLUES_AND_SYMMETRIC
            )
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
