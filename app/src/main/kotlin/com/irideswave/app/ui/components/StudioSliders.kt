package com.irideswave.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Clean, classic slim horizontal slider ("滑条") with Label + Value cleanly positioned above the bar.
 *
 * Standard 2-row layout (used whenever vertical space >= 40.dp):
 *  - Top Row: subtle 13dp tinted icon + concise label on the left, clean monospace value readout on the right.
 *  - Bottom Row: pure slim 4dp horizontal track bar + crisp 12dp circular thumb, optionally flanked by
 *    compact tactile Morandi `-` / `+` stepper buttons when [showSteppers] is true. Supports tap-anywhere-to-seek,
 *    smooth drag, and double-tap reset to `defaultValue`.
 *
 * Compact single-row fallback (when parent constrains `maxHeight <= 42.dp`, e.g., 40dp top toolbars):
 *  - `[Icon] [-?] [Pure Slim Slider Bar] [+?] [Value Readout]` — zero text overlap on track.
 */
@Composable
fun StudioCompactSlider(
    icon: ImageVector,
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    valueText: String,
    accentColor: Color,
    defaultValue: Float = valueRange.start,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    onValueClick: (() -> Unit)? = null,
    showSteppers: Boolean = false
) {
    val p = LocalStudioPalette.current
    val minVal = valueRange.start
    val maxVal = valueRange.endInclusive
    val span = (maxVal - minVal).coerceAtLeast(1e-6f)
    val safeStep = if (step > 0f) step else (span / 100f).coerceAtLeast(1e-4f)
    val clampedVal = value.coerceIn(minVal, maxVal)
    val fraction = ((clampedVal - minVal) / span).coerceIn(0f, 1f)

    var isDragging by remember { mutableStateOf(false) }

    val latestRange by rememberUpdatedState(valueRange)
    val latestStep by rememberUpdatedState(safeStep)
    val latestDefault by rememberUpdatedState(defaultValue.coerceIn(minVal, maxVal))
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)

    val canDec = clampedVal > minVal + 1e-5f
    val canInc = clampedVal < maxVal - 1e-5f
    fun stepBy(delta: Float) {
        val raw = (value + delta).coerceIn(minVal, maxVal)
        val cleaned = if (abs(raw) < safeStep * 1e-4f && minVal <= 0f && maxVal >= 0f) 0f else raw
        latestOnChange(cleaned)
        latestOnFinished()
    }

    BoxWithConstraints(modifier = modifier) {
        val compactSingleRow = maxHeight <= 42.dp

        if (compactSingleRow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (showSteppers) 4.dp else 6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accentColor,
                    modifier = Modifier
                        .size(13.dp)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    latestOnChange(latestDefault)
                                    latestOnFinished()
                                }
                            )
                        }
                )
                if (showSteppers) {
                    SliderStepperButton(
                        icon = Icons.Default.Remove,
                        contentDescription = "-",
                        enabled = canDec,
                        sizeDp = 20.dp,
                        cornerDp = 6.dp,
                        iconSizeDp = 11.dp,
                        onClick = { stepBy(-safeStep) }
                    )
                }
                StudioSlimSliderTrack(
                    fraction = fraction,
                    accentColor = accentColor,
                    isDragging = isDragging,
                    onDraggingChange = { isDragging = it },
                    onSeekFraction = { frac ->
                        val r = latestRange
                        val raw = r.start + frac.coerceIn(0f, 1f) * (r.endInclusive - r.start)
                        latestOnChange(snapSliderStep(raw, r, latestStep))
                    },
                    onSeekFinished = { latestOnFinished() },
                    onReset = {
                        latestOnChange(latestDefault)
                        latestOnFinished()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                )
                if (showSteppers) {
                    SliderStepperButton(
                        icon = Icons.Default.Add,
                        contentDescription = "+",
                        enabled = canInc,
                        sizeDp = 20.dp,
                        cornerDp = 6.dp,
                        iconSizeDp = 11.dp,
                        onClick = { stepBy(safeStep) }
                    )
                }
                SliderValueReadout(
                    valueText = valueText,
                    accentColor = accentColor,
                    isDragging = isDragging,
                    onValueClick = onValueClick,
                    onReset = {
                        latestOnChange(latestDefault)
                        latestOnFinished()
                    }
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        latestOnChange(latestDefault)
                                        latestOnFinished()
                                    }
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor.copy(alpha = 0.88f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = label,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    SliderValueReadout(
                        valueText = valueText,
                        accentColor = accentColor,
                        isDragging = isDragging,
                        onValueClick = onValueClick,
                        onReset = {
                            latestOnChange(latestDefault)
                            latestOnFinished()
                        }
                    )
                }

                if (showSteppers) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        SliderStepperButton(
                            icon = Icons.Default.Remove,
                            contentDescription = "-",
                            enabled = canDec,
                            sizeDp = 22.dp,
                            cornerDp = 7.dp,
                            iconSizeDp = 12.dp,
                            onClick = { stepBy(-safeStep) }
                        )
                        StudioSlimSliderTrack(
                            fraction = fraction,
                            accentColor = accentColor,
                            isDragging = isDragging,
                            onDraggingChange = { isDragging = it },
                            onSeekFraction = { frac ->
                                val r = latestRange
                                val raw = r.start + frac.coerceIn(0f, 1f) * (r.endInclusive - r.start)
                                latestOnChange(snapSliderStep(raw, r, latestStep))
                            },
                            onSeekFinished = { latestOnFinished() },
                            onReset = {
                                latestOnChange(latestDefault)
                                latestOnFinished()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                        )
                        SliderStepperButton(
                            icon = Icons.Default.Add,
                            contentDescription = "+",
                            enabled = canInc,
                            sizeDp = 22.dp,
                            cornerDp = 7.dp,
                            iconSizeDp = 12.dp,
                            onClick = { stepBy(safeStep) }
                        )
                    }
                } else {
                    StudioSlimSliderTrack(
                        fraction = fraction,
                        accentColor = accentColor,
                        isDragging = isDragging,
                        onDraggingChange = { isDragging = it },
                        onSeekFraction = { frac ->
                            val r = latestRange
                            val raw = r.start + frac.coerceIn(0f, 1f) * (r.endInclusive - r.start)
                            latestOnChange(snapSliderStep(raw, r, latestStep))
                        },
                        onSeekFinished = { latestOnFinished() },
                        onReset = {
                            latestOnChange(latestDefault)
                            latestOnFinished()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderStepperButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    sizeDp: Dp,
    cornerDp: Dp,
    iconSizeDp: Dp,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(StudioRoundedShape(cornerDp))
            .background(p.bgSurface)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) p.textSecondary else p.textMuted.copy(alpha = 0.45f),
            modifier = Modifier.size(iconSizeDp)
        )
    }
}

/**
 * Convenience wrapper around [StudioCompactSlider] for integer ranges.
 */
@Composable
fun StudioIntStepperSlider(
    icon: ImageVector,
    label: String,
    value: Int,
    valueRange: IntRange,
    step: Int = 1,
    valueText: String = value.toString(),
    accentColor: Color,
    defaultValue: Int = valueRange.first,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val safeStep = step.coerceAtLeast(1)
    StudioCompactSlider(
        icon = icon,
        label = label,
        value = value.coerceIn(valueRange.first, valueRange.last).toFloat(),
        valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
        step = safeStep.toFloat(),
        valueText = valueText,
        accentColor = accentColor,
        defaultValue = defaultValue.coerceIn(valueRange.first, valueRange.last).toFloat(),
        onValueChange = { f ->
            onValueChange(f.roundToInt().coerceIn(valueRange.first, valueRange.last))
        },
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier
    )
}

@Composable
private fun SliderValueReadout(
    valueText: String,
    accentColor: Color,
    isDragging: Boolean,
    onValueClick: (() -> Unit)?,
    onReset: () -> Unit
) {
    val p = LocalStudioPalette.current
    val latestReset by rememberUpdatedState(onReset)
    val interactionMod = if (onValueClick != null) {
        Modifier
            .clip(StudioRoundedShape(5.dp))
            .clickable { onValueClick() }
            .padding(horizontal = 4.dp, vertical = 1.dp)
    } else {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { latestReset() })
            }
            .padding(horizontal = 2.dp, vertical = 1.dp)
    }
    Text(
        text = valueText,
        color = if (isDragging || onValueClick != null) accentColor else p.textSecondary,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        softWrap = false,
        modifier = interactionMod
    )
}

@Composable
private fun StudioSlimSliderTrack(
    fraction: Float,
    accentColor: Color,
    isDragging: Boolean,
    onDraggingChange: (Boolean) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    var trackWidthPx by remember { mutableIntStateOf(1) }
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.2f else 1.0f,
        animationSpec = tween(durationMillis = 100),
        label = "slimSliderThumb"
    )

    val latestOnSeek by rememberUpdatedState(onSeekFraction)
    val latestOnFinished by rememberUpdatedState(onSeekFinished)
    val latestOnReset by rememberUpdatedState(onReset)
    val latestOnDragChange by rememberUpdatedState(onDraggingChange)

    Canvas(
        modifier = modifier
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { pos ->
                        val pad = 7.dp.toPx()
                        val usable = (trackWidthPx.toFloat() - pad * 2f).coerceAtLeast(1f)
                        val frac = ((pos.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnSeek(frac)
                        latestOnFinished()
                    },
                    onDoubleTap = {
                        latestOnReset()
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startPos ->
                        latestOnDragChange(true)
                        val pad = 7.dp.toPx()
                        val usable = (trackWidthPx.toFloat() - pad * 2f).coerceAtLeast(1f)
                        val frac = ((startPos.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnSeek(frac)
                    },
                    onDragEnd = {
                        latestOnDragChange(false)
                        latestOnFinished()
                    },
                    onDragCancel = {
                        latestOnDragChange(false)
                        latestOnFinished()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val pad = 7.dp.toPx()
                        val usable = (trackWidthPx.toFloat() - pad * 2f).coerceAtLeast(1f)
                        val frac = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                        latestOnSeek(frac)
                    }
                )
            }
    ) {
        val padX = 7.dp.toPx().coerceAtMost(size.width * 0.25f)
        val railHeight = 4.dp.toPx()
        val railRadius = railHeight * 0.5f
        val centerY = size.height * 0.5f
        val railTop = centerY - railRadius
        val railWidth = (size.width - padX * 2f).coerceAtLeast(1f)
        val clampedFrac = fraction.coerceIn(0f, 1f)
        val thumbX = padX + railWidth * clampedFrac

        // Slim inactive rail
        drawRoundRect(
            color = p.borderSubtle.copy(alpha = if (p.isLight) 0.85f else 0.75f),
            topLeft = Offset(padX, railTop),
            size = Size(railWidth, railHeight),
            cornerRadius = CornerRadius(railRadius, railRadius)
        )

        // Slim active fill bar
        val activeW = (thumbX - padX).coerceIn(0f, railWidth)
        if (activeW > 0.5f) {
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(padX, railTop),
                size = Size(activeW, railHeight),
                cornerRadius = CornerRadius(railRadius, railRadius)
            )
        }

        // Crisp 12dp circular thumb (expands subtly with soft halo while dragging)
        val thumbRadius = 6.dp.toPx() * thumbScale
        if (isDragging) {
            drawCircle(
                color = accentColor.copy(alpha = 0.22f),
                radius = thumbRadius + 4.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
        }
        drawCircle(
            color = accentColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY)
        )
    }
}

private fun snapSliderStep(raw: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float {
    val clamped = raw.coerceIn(range.start, range.endInclusive)
    if (step <= 0f) return clamped
    val idx = ((clamped - range.start) / step).roundToInt()
    val snapped = range.start + idx * step
    // Clean tiny IEEE-754 residuals around zero
    val cleaned = if (abs(snapped) < step * 1e-4f && range.start <= 0f && range.endInclusive >= 0f) 0f else snapped
    return cleaned.coerceIn(range.start, range.endInclusive)
}
