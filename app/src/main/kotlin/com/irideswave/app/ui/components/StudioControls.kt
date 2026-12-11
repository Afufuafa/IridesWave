package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.uiButton
import com.irideswave.app.ui.theme.uiSpacing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * ReveriePaint-inspired directional specular glass rim.
 */
@Composable
fun Modifier.glassBorder(
    shape: Shape,
    strokeWidth: Dp = 0.75.dp,
    highlightAlpha: Float? = null
): Modifier {
    val palette = LocalStudioPalette.current
    val isLight = palette.isLight
    val contrast = palette.surfaceContrast
    val rimBrush = remember(isLight, contrast, highlightAlpha) {
        if (isLight) {
            val topAlpha = (highlightAlpha ?: (0.72f * contrast)).coerceIn(0.25f, 0.96f)
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = topAlpha),
                    Color.Black.copy(alpha = (0.06f * contrast).coerceIn(0.03f, 0.22f)),
                    Color.Black.copy(alpha = (0.11f * contrast).coerceIn(0.05f, 0.30f))
                )
            )
        } else {
            val topAlpha = (highlightAlpha ?: (0.22f * contrast)).coerceIn(0.08f, 0.45f)
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = topAlpha),
                    Color.White.copy(alpha = (0.04f * contrast).coerceIn(0.02f, 0.14f)),
                    Color.White.copy(alpha = (0.10f * contrast).coerceIn(0.04f, 0.24f))
                )
            )
        }
    }
    return this.drawWithContent {
        drawContent()
        val px = strokeWidth.toPx().coerceAtLeast(1f)
        val outline = shape.createOutline(size, layoutDirection, this)
        drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = px))
    }
}

/**
 * Unified Desktop + Tablet Context Menu Trigger (Mouse Right-Click + Touch Long-Press).
 */
fun Modifier.contextMenuPointer(
    key: Any? = Unit,
    onTap: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    onContextMenu: () -> Unit
): Modifier = composed {
    val tapCb by rememberUpdatedState(onTap)
    val dblCb by rememberUpdatedState(onDoubleTap)
    val ctxCb by rememberUpdatedState(onContextMenu)

    this
        .pointerInput(key) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        ctxCb()
                    }
                }
            }
        }
        .pointerInput(key, onDoubleTap != null) {
            detectTapGestures(
                onTap = { tapCb?.invoke() },
                onDoubleTap = if (onDoubleTap != null) {
                    { dblCb?.invoke() }
                } else null,
                onLongPress = { ctxCb() }
            )
        }
}

/**
 * Reusable Numeric Keyboard Input Modal for typing exact BPM, Level (dB), Pan, Master, and Synth Knobs!
 */
@Composable
fun NumericInputDialog(
    title: String,
    initialText: String,
    unit: String = "",
    onConfirm: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var text by remember(initialText) { mutableStateOf(initialText) }

    fun submit() {
        val parsed = text.trim().replace(',', '.').toDoubleOrNull()
        if (parsed != null) onConfirm(parsed)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.bgElevated,
        shape = StudioRoundedShape(20.dp),
        title = {
            Text(title, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                suffix = if (unit.isNotEmpty()) ({ Text(unit, color = p.textMuted, fontSize = 12.sp) }) else null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                shape = StudioRoundedShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = p.textPrimary,
                    unfocusedTextColor = p.textPrimary,
                    focusedBorderColor = p.accentPrimary,
                    unfocusedBorderColor = p.borderSubtle,
                    focusedContainerColor = p.bgPanel,
                    unfocusedContainerColor = p.bgPanel
                )
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel, color = p.textSecondary) }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold)
            }
        }
    )
}

/**
 * ReveriePaint-style floating translucent capsule grouping toolbar controls.
 */
@Composable
fun StudioPillGroup(
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    content: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(18.dp)
    // `height` is already spacing-scaled by the caller (`height = uiSpacing(36.dp)`), so it is
    // used verbatim: scaling it a second time (`uiButton(height)`) made the pill shrink below the
    // height of its own children, which then got clamped off-centre.
    //
    // Vertical centring is carried ONLY by `verticalAlignment` plus the unbounded
    // `wrapContentHeight` below — never by vertical padding. A `padding(vertical = …)` combined
    // with a fixed `.height()` subtracts its insets from the content area, so once the scaled
    // pill gets shorter than its contents the remaining space collapses asymmetrically and the
    // text drifts up/down. Removing the vertical inset keeps the content box centred and lets
    // the (rare) overflow be cropped evenly on both edges instead of clamping to one side.
    Row(
        modifier = modifier
            .height(height)
            .shadow(if (p.isLight) 4.dp else 8.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f))
            .clip(shape)
            .background(p.bgPanel.copy(alpha = if (p.isLight) 0.94f else 0.92f))
            .glassBorder(shape)
            .padding(horizontal = uiSpacing(4.dp))
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(uiSpacing(2.dp)),
        content = content
    )
}

/**
 * Clean circular / rounded-pill symbolic icon button with smooth active fill.
 */
@Composable
fun IconToolButton(
    active: Boolean = false,
    enabled: Boolean = true,
    activeColor: Color? = null,
    activeContentColor: Color? = null,
    width: Dp = 30.dp,
    height: Dp = 28.dp,
    cornerRadius: Dp = 14.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(contentColor: Color) -> Unit
) {
    val p = LocalStudioPalette.current
    val fillActive = activeColor ?: p.accentPrimary
    val onAct = activeContentColor ?: p.onAccent
    val shape = StudioRoundedShape(uiButton(cornerRadius))
    val bg = when {
        !enabled -> Color.Transparent
        active -> fillActive
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> p.textMuted.copy(alpha = 0.38f)
        active -> onAct
        else -> p.textSecondary
    }
    Box(
        modifier = modifier
            .size(width = uiButton(width), height = uiButton(height))
            .clip(shape)
            .background(bg)
            .clickable(enabled = enabled) { onClick() }
            // Symmetry guard: when a parent Row compresses this button, measure the glyph at its
            // natural height and centre it inside the (smaller) button box instead of letting the
            // height constraint clamp the content and push it visually up.
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        contentAlignment = Alignment.Center
    ) {
        content(fg)
    }
}

/**
 * Standalone raised glass pill icon button.
 */
@Composable
fun ElevatedIconToolButton(
    active: Boolean = false,
    enabled: Boolean = true,
    activeColor: Color? = null,
    width: Dp = 30.dp,
    height: Dp = 28.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(contentColor: Color) -> Unit
) {
    val p = LocalStudioPalette.current
    val fillActive = activeColor ?: p.accentPrimary
    val shape = StudioRoundedShape(uiButton(10.dp))
    val bg = when {
        !enabled -> p.bgSurface.copy(alpha = 0.4f)
        active -> fillActive
        else -> p.bgSurface.copy(alpha = 0.9f)
    }
    val fg = when {
        !enabled -> p.textMuted.copy(alpha = 0.4f)
        active -> p.onAccent
        else -> p.textPrimary
    }
    Box(
        modifier = modifier
            .size(width = uiButton(width), height = uiButton(height))
            .clip(shape)
            .background(bg)
            .glassBorder(shape)
            .clickable(enabled = enabled) { onClick() }
            // Same centre-on-overflow rule as `IconToolButton`.
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        contentAlignment = Alignment.Center
    ) {
        content(fg)
    }
}

/**
 * Modern tactile horizontal pill slider.
 */
@Composable
fun StudioHorizontalSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color = LocalStudioPalette.current.accentPrimary,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 6.dp
) {
    val p = LocalStudioPalette.current
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val norm = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val cb by rememberUpdatedState(onValueChange)
    val finishedCb by rememberUpdatedState(onValueChangeFinished)

    fun updateFromX(x: Float, widthPx: Int) {
        val ratio = (x / widthPx.coerceAtLeast(1)).coerceIn(0f, 1f)
        cb(valueRange.start + ratio * span)
    }

    Box(
        modifier = modifier
            .height(22.dp)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    updateFromX(offset.x, size.width)
                    finishedCb?.invoke()
                }
            }
            .pointerInput(valueRange) {
                detectDragGestures(
                    onDragEnd = { finishedCb?.invoke() },
                    onDragCancel = { finishedCb?.invoke() }
                ) { change, _ ->
                    change.consume()
                    updateFromX(change.position.x, size.width)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val th = trackHeight.toPx()
            val cy = size.height / 2f
            val thumbR = (th * 0.95f).coerceAtLeast(5.5.dp.toPx())
            val pad = thumbR
            val usableW = (size.width - pad * 2f).coerceAtLeast(1f)
            val fillW = usableW * norm

            drawRoundRect(
                color = p.bgSurface,
                topLeft = Offset(pad, cy - th / 2f),
                size = Size(usableW, th),
                cornerRadius = CornerRadius(th / 2f)
            )
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(pad, cy - th / 2f),
                size = Size(fillW, th),
                cornerRadius = CornerRadius(th / 2f)
            )
            val thumbX = pad + fillW
            drawCircle(
                color = Color.Black.copy(alpha = 0.25f),
                radius = thumbR + 1.dp.toPx(),
                center = Offset(thumbX, cy + 1.dp.toPx())
            )
            drawCircle(
                color = if (p.isLight) Color.White else Color(0xFFF5F5F7),
                radius = thumbR,
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.9f),
                radius = thumbR * 0.42f,
                center = Offset(thumbX, cy)
            )
        }
    }
}

/**
 * Refined Morandi-Glass Rotary Synth Knob — tapping the numeric readout opens exact keyboard input!
 */
@Composable
fun StudioKnob(
    label: String,
    value: Float,
    minValue: Float = 0f,
    maxValue: Float = 1f,
    defaultValue: Float = 0.5f,
    accentColor: Color = LocalStudioPalette.current.accentPrimary,
    valueText: String? = null,
    knobSize: Dp = 44.dp,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val span = (maxValue - minValue).coerceAtLeast(1e-5f)
    val norm = ((value - minValue) / span).coerceIn(0f, 1f)
    val currentValue by rememberUpdatedState(value)
    val currentCallback by rememberUpdatedState(onValueChange)
    var showNumericDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.widthIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = p.textSecondary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Box(
            modifier = Modifier
                .size(knobSize)
                .pointerInput(minValue, maxValue) {
                    detectTapGestures(
                        onDoubleTap = { currentCallback(defaultValue.coerceIn(minValue, maxValue)) }
                    )
                }
                .pointerInput(minValue, maxValue) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val deltaNorm = (-dragAmount.y + dragAmount.x * 0.35f) / 145f
                        val curNorm = ((currentValue - minValue) / span).coerceIn(0f, 1f)
                        val nextNorm = (curNorm + deltaNorm).coerceIn(0f, 1f)
                        currentCallback(minValue + nextNorm * span)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val pad = 4.dp.toPx()
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                val topLeft = Offset(pad, pad)
                val strokeW = 3.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = (size.minDimension / 2f) - pad

                drawCircle(
                    brush = Brush.verticalGradient(colors = listOf(p.bgElevated, p.bgSurface)),
                    radius = radius - 3.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = p.borderSubtle,
                    radius = radius - 3.dp.toPx(),
                    center = center,
                    style = Stroke(width = 0.8.dp.toPx())
                )
                drawArc(
                    color = p.textMuted.copy(alpha = 0.22f),
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accentColor.copy(alpha = 0.20f),
                    startAngle = 135f,
                    sweepAngle = 270f * norm,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW + 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = accentColor,
                    startAngle = 135f,
                    sweepAngle = 270f * norm,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
                val angleRad = ((135f + 270f * norm) * PI / 180.0)
                val innerR = radius * 0.22f
                val outerR = radius * 0.65f
                drawLine(
                    color = p.textPrimary,
                    start = Offset(
                        center.x + (cos(angleRad) * innerR).toFloat(),
                        center.y + (sin(angleRad) * innerR).toFloat()
                    ),
                    end = Offset(
                        center.x + (cos(angleRad) * outerR).toFloat(),
                        center.y + (sin(angleRad) * outerR).toFloat()
                    ),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Text(
            text = valueText ?: "%.0f%%".format(norm * 100f),
            color = p.textPrimary.copy(alpha = 0.90f),
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            maxLines = 1,
            modifier = Modifier
                .clip(StudioRoundedShape(4.dp))
                .clickable { showNumericDialog = true }
                .padding(horizontal = 3.dp, vertical = 1.dp)
        )
    }

    if (showNumericDialog) {
        val isPercent = (minValue == 0f && maxValue == 1f)
        NumericInputDialog(
            title = label,
            initialText = if (isPercent) "%.0f".format(value * 100f) else "%.2f".format(value),
            unit = if (isPercent) "%" else "",
            onConfirm = { num ->
                val v = if (isPercent) (num / 100.0).toFloat() else num.toFloat()
                currentCallback(v.coerceIn(minValue, maxValue))
            },
            onDismiss = { showNumericDialog = false }
        )
    }
}

/**
 * Clean pill micro toggle (M / S / ●).
 */
@Composable
fun StudioToggle(
    text: String,
    active: Boolean,
    activeColor: Color,
    activeTextColor: Color = Color(0xFF14161D),
    width: Dp = 23.dp,
    height: Dp = 21.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(uiButton(7.dp))
    Box(
        modifier = modifier
            .size(width = uiButton(width), height = uiButton(height))
            .clip(shape)
            .background(if (active) activeColor else p.bgSurface.copy(alpha = 0.85f))
            .clickable { onClick() }
            // M / S / ● labels are centred by the box alignment AND by measuring the text at its
            // natural height, so a shrunk toggle can never leave the glyph sitting high or low.
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) activeTextColor else p.textSecondary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Smooth pill Studio Level (Volume) Slider with double-tap 0 dB reset
 * AND clickable dB readout to open exact keyboard input!
 */
@Composable
fun StudioLevelSlider(
    volume: Float,
    accentColor: Color,
    dialogTitle: String? = null,
    onDragStart: () -> Unit = {},
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val maxVol = 1.25f
    val currentCb by rememberUpdatedState(onVolumeChange)
    val startCb by rememberUpdatedState(onDragStart)
    var showNumericDialog by remember { mutableStateOf(false) }
    val shape = StudioRoundedShape(9.dp)

    Box(
        modifier = modifier
            .height(20.dp)
            .clip(shape)
            .background(p.bgSurface.copy(alpha = 0.85f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { startCb(); currentCb(1.0f) },
                    onTap = { offset ->
                        startCb()
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        currentCb(ratio * maxVol)
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startCb() },
                    onDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        currentCb(ratio * maxVol)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val volFrac = (volume / maxVol).coerceIn(0f, 1f)
            val unityX = (1.0f / maxVol) * size.width
            val padY = minOf(4.dp.toPx(), size.height * 0.25f)

            drawLine(
                color = p.textMuted.copy(alpha = 0.30f),
                start = Offset(unityX, padY),
                end = Offset(unityX, (size.height - padY).coerceAtLeast(padY)),
                strokeWidth = 1.dp.toPx()
            )
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(accentColor.copy(alpha = 0.25f), accentColor.copy(alpha = 0.62f))
                ),
                size = Size(size.width * volFrac, size.height),
                cornerRadius = CornerRadius(8.dp.toPx())
            )
            val padX = minOf(3.dp.toPx(), size.width * 0.45f)
            val handleX = (size.width * volFrac).coerceIn(padX, (size.width - padX).coerceAtLeast(padX))
            val hPadY = minOf(3.dp.toPx(), size.height * 0.25f)
            drawLine(
                color = if (p.isLight) Color.White else Color(0xFFF5F5F7),
                start = Offset(handleX, hPadY),
                end = Offset(handleX, (size.height - hPadY).coerceAtLeast(hPadY)),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        val dbVal = if (volume <= 0.002f) -60.0 else 20.0 * log10(volume.toDouble())
        val dbText = if (volume <= 0.002f) "-∞" else "%+.1f".format(dbVal)
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .clip(StudioRoundedShape(4.dp))
                .clickable { showNumericDialog = true }
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = dbText,
                color = p.textPrimary.copy(alpha = 0.92f),
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                )
            )
        }
    }

    if (showNumericDialog) {
        val initDb = if (volume <= 0.002f) "-60.0" else "%.1f".format(20.0 * log10(volume.toDouble()))
        NumericInputDialog(
            title = dialogTitle ?: s.numericLevelTitle,
            initialText = initDb,
            unit = "dB",
            onConfirm = { db ->
                startCb()
                val lin = if (db <= -59.5) 0f else 10.0.pow(db / 20.0).toFloat().coerceIn(0f, maxVol)
                currentCb(lin)
            },
            onDismiss = { showNumericDialog = false }
        )
    }
}

/**
 * Smooth Bipolar Studio Pan Slider (-1.0 L .. 0.0 C .. +1.0 R) with clickable numeric input!
 */
@Composable
fun StudioPanSlider(
    pan: Float,
    accentColor: Color,
    onDragStart: () -> Unit = {},
    onPanChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val currentCb by rememberUpdatedState(onPanChange)
    val startCb by rememberUpdatedState(onDragStart)
    var showNumericDialog by remember { mutableStateOf(false) }
    val shape = StudioRoundedShape(7.dp)

    Box(
        modifier = modifier
            .height(15.dp)
            .clip(shape)
            .background(p.bgSurface.copy(alpha = 0.72f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { startCb(); currentCb(0f) },
                    onTap = { offset ->
                        startCb()
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (ratio * 2f - 1f)
                        currentCb(if (abs(v) < 0.06f) 0f else v)
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startCb() },
                    onDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (ratio * 2f - 1f)
                        currentCb(if (abs(v) < 0.06f) 0f else v)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val midX = size.width * 0.5f
            val valX = ((pan.coerceIn(-1f, 1f) + 1f) * 0.5f) * size.width
            val padY = minOf(2.dp.toPx(), size.height * 0.25f)
            drawLine(
                color = p.textMuted.copy(alpha = 0.30f),
                start = Offset(midX, padY),
                end = Offset(midX, (size.height - padY).coerceAtLeast(padY)),
                strokeWidth = 1.dp.toPx()
            )
            val left = minOf(midX, valX)
            val w = abs(valX - midX)
            if (w > 1f) {
                val barPadY = minOf(1.5.dp.toPx(), size.height * 0.2f)
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.55f),
                    topLeft = Offset(left, barPadY),
                    size = Size(w, (size.height - barPadY * 2f).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )
            }
            val padX = minOf(3.dp.toPx(), size.width * 0.45f)
            drawCircle(
                color = p.textPrimary.copy(alpha = 0.90f),
                radius = 2.5.dp.toPx(),
                center = Offset(valX.coerceIn(padX, (size.width - padX).coerceAtLeast(padX)), size.height * 0.5f)
            )
        }
        val panLabel = when {
            abs(pan) < 0.05f -> "C"
            pan < 0f -> "${(-pan * 50).roundToInt()}L"
            else -> "${(pan * 50).roundToInt()}R"
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .clip(StudioRoundedShape(4.dp))
                .clickable { showNumericDialog = true }
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = panLabel,
                color = p.textSecondary,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.sp,
                    lineHeight = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                )
            )
        }
    }

    if (showNumericDialog) {
        NumericInputDialog(
            title = s.numericPanTitle,
            initialText = "${(pan * 50).roundToInt()}",
            onConfirm = { v ->
                startCb()
                currentCb((v / 50.0).toFloat().coerceIn(-1f, 1f))
            },
            onDismiss = { showNumericDialog = false }
        )
    }
}

/**
 * Vertical Dual-Channel Stereo Peak Meter with Peak Hold.
 */
@Composable
fun VerticalStereoMeter(
    peakL: Float,
    peakR: Float,
    modifier: Modifier = Modifier
) {
    VerticalStereoMeter(
        peaksProvider = { peakL to peakR },
        modifier = modifier
    )
}

@Composable
fun VerticalStereoMeter(
    peaksProvider: () -> Pair<Float, Float>,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val holdState = remember { FloatArray(2) }

    Canvas(modifier = modifier.width(10.dp).fillMaxHeight()) {
        val (peakL, peakR) = peaksProvider()
        holdState[0] = if (peakL >= holdState[0]) peakL else (holdState[0] - 0.03f).coerceAtLeast(0f)
        holdState[1] = if (peakR >= holdState[1]) peakR else (holdState[1] - 0.03f).coerceAtLeast(0f)

        val gap = 1.6.dp.toPx()
        val chW = (size.width - gap) / 2f
        val segs = 14
        val segGap = 1.2.dp.toPx()
        val segH = ((size.height - segGap * (segs - 1)) / segs).coerceAtLeast(1.5f)

        fun drawChannel(x: Float, level: Float, hold: Float) {
            val lit = (level.coerceIn(0f, 1f) * segs).toInt()
            val holdIdx = ((hold.coerceIn(0f, 1f) * segs).toInt() - 1).coerceIn(0, segs - 1)
            for (i in 0 until segs) {
                val y = size.height - (i + 1) * segH - i * segGap
                val segColor = when {
                    i >= segs - 2 -> p.accentArm
                    i >= segs - 4 -> p.accentAmber
                    else -> p.accentPlay
                }
                val isLit = i < lit || (hold > 0.04f && i == holdIdx)
                drawRoundRect(
                    color = if (isLit) segColor else p.textMuted.copy(alpha = 0.14f),
                    topLeft = Offset(x, y),
                    size = Size(chW, segH),
                    cornerRadius = CornerRadius(1.2.dp.toPx())
                )
            }
        }
        drawChannel(0f, peakL, holdState[0])
        drawChannel(chW + gap, peakR, holdState[1])
    }
}

/**
 * Horizontal Segmented Stereo LED Master Peak Meter with Peak Hold.
 */
@Composable
fun SegmentedLedMeter(
    peakL: Float,
    peakR: Float,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    var holdL by remember { mutableFloatStateOf(0f) }
    var holdR by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(peakL, peakR) {
        holdL = if (peakL >= holdL) peakL else (holdL - 0.025f).coerceAtLeast(0f)
        holdR = if (peakR >= holdR) peakR else (holdR - 0.025f).coerceAtLeast(0f)
    }

    Canvas(modifier = modifier.width(74.dp).height(14.dp)) {
        val segments = 16
        val gap = 1.4.dp.toPx()
        val segW = (size.width - gap * (segments - 1)) / segments
        val rowH = (size.height - gap) / 2f

        fun drawRow(y: Float, level: Float, hold: Float) {
            val lit = (level.coerceIn(0f, 1f) * segments).toInt()
            val holdIdx = ((hold.coerceIn(0f, 1f) * segments).toInt() - 1).coerceIn(0, segments - 1)
            for (i in 0 until segments) {
                val activeColor = when {
                    i >= segments - 2 -> p.accentArm
                    i >= segments - 5 -> p.accentAmber
                    else -> p.accentPlay
                }
                val on = i < lit || (hold > 0.04f && i == holdIdx)
                drawRoundRect(
                    color = if (on) activeColor else p.textMuted.copy(alpha = 0.14f),
                    topLeft = Offset(i * (segW + gap), y),
                    size = Size(segW, rowH),
                    cornerRadius = CornerRadius(1.5.dp.toPx())
                )
            }
        }
        drawRow(0f, peakL, holdL)
        drawRow(rowH + gap, peakR, holdR)
    }
}

/**
 * Borderless minimal floating drag splitter handles.
 */
@Composable
fun HorizontalResizeSplitter(
    onDragDeltaPx: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {}
) {
    val p = LocalStudioPalette.current
    val cb by rememberUpdatedState(onDragDeltaPx)
    val startCb by rememberUpdatedState(onDragStart)
    val endCb by rememberUpdatedState(onDragEnd)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(9.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startCb() },
                    onDragEnd = { endCb() },
                    onDragCancel = { endCb() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        cb(dragAmount.y)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(3.5.dp)
                .clip(CircleShape)
                .background(p.textMuted.copy(alpha = 0.35f))
        )
    }
}

@Composable
fun VerticalResizeSplitter(
    onDragDeltaPx: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {}
) {
    val p = LocalStudioPalette.current
    val cb by rememberUpdatedState(onDragDeltaPx)
    val startCb by rememberUpdatedState(onDragStart)
    val endCb by rememberUpdatedState(onDragEnd)
    Box(
        modifier = modifier
            .width(8.dp)
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startCb() },
                    onDragEnd = { endCb() },
                    onDragCancel = { endCb() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        cb(dragAmount.x)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(32.dp)
                .clip(CircleShape)
                .background(p.textMuted.copy(alpha = 0.35f))
        )
    }
}

/**
 * ReveriePaint-styled Liquid-Glass Context / Secondary Menu.
 */
@Composable
fun StudioDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(16.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = p.bgElevated,
        tonalElevation = 0.dp,
        shadowElevation = 18.dp,
        modifier = modifier
            .widthIn(min = 180.dp)
            .glassBorder(shape),
        content = {
            // Long-press / context menus open inside their own popup window, which does not inherit
            // the studio body's scaled density — rebuild it here so the menu follows `uiScale`.
            ScaledUiOverlay {
                content()
            }
        }
    )
}

/**
 * Minimal circular dot selection badge for multi-selecting Tracks, Clips, and Home Cards.
 */
@Composable
fun StudioCheckBadge(
    checked: Boolean,
    accentColor: Color = LocalStudioPalette.current.accentPrimary,
    size: Dp = 15.dp,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (checked) accentColor else p.bgDeepest.copy(alpha = 0.45f))
            .border(
                width = 1.2.dp,
                color = if (checked) accentColor else p.textSecondary.copy(alpha = 0.55f),
                shape = CircleShape
            )
            .clickable { onToggle() },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = p.onAccent,
                modifier = Modifier.size((size.value * 0.68f).dp)
            )
        }
    }
}

/**
 * Distinct "Split Clip" icon: a rounded clip rectangle bisected vertically by a dashed cut line,
 * visually distinct from the scissors "Cut" (`Icons.Default.ContentCut`) icon.
 */
@Composable
fun SplitClipIcon(
    tint: Color,
    modifier: Modifier = Modifier.size(14.dp)
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = (minOf(w, h) * 0.11f).coerceIn(1.1f, 2.2f)
        val padX = w * 0.10f
        val padY = h * 0.22f
        val rectW = (w - padX * 2f).coerceAtLeast(2f)
        val rectH = (h - padY * 2f).coerceAtLeast(2f)
        val cr = minOf(rectW, rectH) * 0.22f

        // Subtle split clip body tint + crisp outer rounded rectangle
        drawRoundRect(
            color = tint.copy(alpha = 0.14f),
            topLeft = Offset(padX, padY),
            size = Size(rectW, rectH),
            cornerRadius = CornerRadius(cr, cr)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(padX, padY),
            size = Size(rectW, rectH),
            cornerRadius = CornerRadius(cr, cr),
            style = Stroke(width = strokeW)
        )

        // Vertical dashed bisection line extending slightly past top & bottom edges
        val cx = w * 0.5f
        val dash = (h * 0.16f).coerceAtLeast(2f)
        val gap = (h * 0.11f).coerceAtLeast(1.5f)
        drawLine(
            color = tint,
            start = Offset(cx, h * 0.06f),
            end = Offset(cx, h * 0.94f),
            strokeWidth = (strokeW * 1.15f),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), 0f)
        )
    }
}
