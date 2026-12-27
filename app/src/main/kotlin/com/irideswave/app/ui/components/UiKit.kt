package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.theme.ApplyNativeDialogWindowBlur
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.computeContrastingOnAccent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pinned entry banner used at the top of an expanded library folder (SoundFont library hub,
 * DiffSinger hub, ...). One implementation so every folder entry shares the same spacing,
 * radius, tint (accent @ 20%) and typography.
 */
@Composable
internal fun PinnedEntryBanner(
    title: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 4.dp)
            .clip(StudioRoundedShape(10.dp))
            .background(accent.copy(alpha = 0.20f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = accent,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = p.textMuted,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
    }
}

/**
 * Shared modal frame for resource managers (SoundFont library, voicebank manager, neural model
 * manager): 520 dp max width, 620 dp max height, icon + title + subtitle + close, 0.5 dp divider.
 * Content is a ColumnScope so the body can use weight(1f) for the scrolling list.
 */
@Composable
internal fun ManagerDialogFrame(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(20.dp)
    val dialogBg = p.bgElevated.copy(
        alpha = (0.86f + (1f - p.glassSheenStrength) * 0.12f).coerceIn(0.86f, 0.98f)
    )
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ApplyNativeDialogWindowBlur(
            blurRadiusDp = (26f * p.glassSheenStrength).dp,
            dimAmount = if (p.isLight) 0.24f else 0.42f
        )
        Column(
            modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.9f)
                .heightIn(max = 620.dp)
                .clip(shape)
                .background(dialogBg)
                .glassBorder(shape)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        subtitle, color = p.textMuted, fontSize = 9.5.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier.size(30.dp).clip(StudioRoundedShape(15.dp)).clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Close, null, tint = p.textMuted, modifier = Modifier.size(17.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            content()
        }
    }
}

/**
 * Shared settings row inside a settings panel: label (+ optional caption) on the left, control on
 * the right. New settings entries should use this instead of hand-rolling a Row so label size,
 * caption size, spacing and truncation stay identical across panels.
 */
@Composable
internal fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    control: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (caption != null) {
                Text(caption, color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        control()
    }
}

/**
 * Default curated studio accent swatches displayed below [StudioHsvColorPicker].
 */
val DefaultQuickPickerSwatches: List<Color> = listOf(
    Color(0xFF879ED1), // Morandi Blue
    Color(0xFF86A89B), // Mist Sage
    Color(0xFFC9909A), // Dusty Rose
    Color(0xFF4BB8AC), // Iridescent Teal
    Color(0xFFE8A44A), // Ableton Amber
    Color(0xFFA78BFA), // Cyber Violet
    Color(0xFFE582B5), // Vocal Pink
    Color(0xFF56A8F5)  // Studio Sky
)

private fun colorToHsv(color: Color): FloatArray {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val h = when {
        delta <= 1e-5f -> 0f
        cMax == r -> (((g - b) / delta) % 6f) * 60f
        cMax == g -> (((b - r) / delta) + 2f) * 60f
        else -> (((r - g) / delta) + 4f) * 60f
    }.let { ((it % 360f) + 360f) % 360f }
    val s = if (cMax <= 1e-5f) 0f else (delta / cMax).coerceIn(0f, 1f)
    return floatArrayOf(h, s, cMax)
}

private fun hsvToComposeColor(h: Float, s: Float, v: Float, alpha: Float = 1f): Color {
    val hh = ((h % 360f) + 360f) % 360f
    val ss = s.coerceIn(0f, 1f)
    val vv = v.coerceIn(0f, 1f)
    val c = vv * ss
    val x = c * (1f - abs(((hh / 60f) % 2f) - 1f))
    val m = vv - c
    val (r1, g1, b1) = when {
        hh < 60f -> Triple(c, x, 0f)
        hh < 120f -> Triple(x, c, 0f)
        hh < 180f -> Triple(0f, c, x)
        hh < 240f -> Triple(0f, x, c)
        hh < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = alpha.coerceIn(0f, 1f)
    )
}

private fun formatColorHex(color: Color): String {
    val rgb = color.toArgb() and 0x00FFFFFF
    return "#%06X".format(rgb)
}

private fun parseHexColor(raw: String): Color? {
    val cleaned = raw.trim().removePrefix("#").trim()
    return when (cleaned.length) {
        6 -> cleaned.toLongOrNull(16)?.let { Color(0xFF000000L or it) }
        8 -> cleaned.toLongOrNull(16)?.let { Color(it) }
        else -> null
    }
}

/**
 * Inline mobile-friendly HSV color picker with:
 * - 2D Saturation / Value touch canvas
 * - 360° Hue rainbow bar with draggable thumb
 * - Live preview swatch, editable `#RRGGBB` hex input, and optional one-tap Reset
 * - Optional row of curated quick swatches
 */
@Composable
fun StudioHsvColorPicker(
    color: Color,
    onColorChange: (Color) -> Unit,
    modifier: Modifier = Modifier,
    onReset: (() -> Unit)? = null,
    resetLabel: String = "Reset",
    quickSwatches: List<Color> = DefaultQuickPickerSwatches,
    showQuickSwatches: Boolean = true,
    svCanvasHeight: Dp = 148.dp
) {
    val p = LocalStudioPalette.current
    val cb by rememberUpdatedState(onColorChange)
    val initialHsv = remember { colorToHsv(color) }
    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }
    var hexText by remember { mutableStateOf(formatColorHex(color)) }
    var hexInvalid by remember { mutableStateOf(false) }

    // Sync internal HSV state only when external color actually differs (preserves hue on white/black edges).
    LaunchedEffect(color.toArgb()) {
        val currentRgb = hsvToComposeColor(hue, sat, value).toArgb() and 0x00FFFFFF
        val targetRgb = color.toArgb() and 0x00FFFFFF
        if (currentRgb != targetRgb) {
            val next = colorToHsv(color)
            if (next[1] > 0.005f && next[2] > 0.005f) {
                hue = next[0]
            }
            sat = next[1]
            value = next[2]
        }
        val formatted = formatColorHex(color)
        if (!hexText.equals(formatted, ignoreCase = true)) {
            hexText = formatted
            hexInvalid = false
        }
    }

    fun emitHsv(nextH: Float, nextS: Float, nextV: Float) {
        hue = ((nextH % 360f) + 360f) % 360f
        sat = nextS.coerceIn(0f, 1f)
        value = nextV.coerceIn(0f, 1f)
        val emitted = hsvToComposeColor(hue, sat, value)
        hexText = formatColorHex(emitted)
        hexInvalid = false
        cb(emitted)
    }

    fun applyHexInput(input: String, commitFallback: Boolean) {
        val normalized = input.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(9)
        hexText = normalized
        val parsed = parseHexColor(normalized)
        if (parsed != null) {
            hexInvalid = false
            val next = colorToHsv(parsed)
            if (next[1] > 0.005f && next[2] > 0.005f) {
                hue = next[0]
            }
            sat = next[1]
            value = next[2]
            cb(parsed.copy(alpha = 1f))
        } else {
            hexInvalid = normalized.removePrefix("#").isNotEmpty()
            if (commitFallback) {
                hexText = formatColorHex(hsvToComposeColor(hue, sat, value))
                hexInvalid = false
            }
        }
    }

    val huePureColor = remember(hue) { hsvToComposeColor(hue, 1f, 1f) }
    val currentPreviewColor = remember(hue, sat, value) { hsvToComposeColor(hue, sat, value) }
    val hueStops = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }
    val svShape = StudioRoundedShape(StudioTokens.RadiusMd)
    val hueShape = StudioRoundedShape(StudioTokens.RadiusSm)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceMd)
    ) {
        // 2D Saturation / Value touch plane
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(svCanvasHeight)
                .clip(svShape)
                .glassBorder(svShape, strokeWidth = StudioTokens.BorderSubtle)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val s = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = 1f - (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val s = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = 1f - (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.White, huePureColor)
                    )
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black)
                    )
                )
                val cx = (sat * size.width).coerceIn(0f, size.width)
                val cy = ((1f - value) * size.height).coerceIn(0f, size.height)
                val r = 8.dp.toPx()
                drawCircle(
                    color = Color.Black.copy(alpha = 0.40f),
                    radius = r + 1.5.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = currentPreviewColor,
                    radius = r - 1.dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color.White,
                    radius = r,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        // 360° Hue rainbow slider bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .clip(hueShape)
                .glassBorder(hueShape, strokeWidth = StudioTokens.BorderHairline)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val h = ((offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                        emitHsv(h, sat, value)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val h = ((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) * 360f
                        emitHsv(h, sat, value)
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cr = CornerRadius(4.dp.toPx())
                drawRoundRect(
                    brush = Brush.horizontalGradient(colors = hueStops),
                    cornerRadius = cr
                )
                val thumbW = 8.dp.toPx()
                val usableW = (size.width - thumbW).coerceAtLeast(1f)
                val x = (hue / 360f).coerceIn(0f, 1f) * usableW
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.35f),
                    topLeft = Offset(x - 1.dp.toPx(), 1.dp.toPx()),
                    size = Size(thumbW + 2.dp.toPx(), size.height - 2.dp.toPx()),
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = huePureColor,
                    topLeft = Offset(x + 1.dp.toPx(), 2.dp.toPx()),
                    size = Size((thumbW - 2.dp.toPx()).coerceAtLeast(2f), (size.height - 4.dp.toPx()).coerceAtLeast(2f)),
                    cornerRadius = cr
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(x, 1.dp.toPx()),
                    size = Size(thumbW, (size.height - 2.dp.toPx()).coerceAtLeast(2f)),
                    cornerRadius = cr,
                    style = Stroke(width = 1.8.dp.toPx())
                )
            }
        }

        // Preview swatch + editable HEX input + optional reset button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm)
        ) {
            val previewShape = StudioRoundedShape(StudioTokens.RadiusSm)
            Box(
                modifier = Modifier
                    .size(StudioTokens.MinTouchHeight)
                    .clip(previewShape)
                    .background(currentPreviewColor)
                    .border(
                        width = StudioTokens.BorderSubtle,
                        color = p.borderActive,
                        shape = previewShape
                    )
            )

            val inputShape = StudioRoundedShape(StudioTokens.RadiusSm)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(StudioTokens.MinTouchHeight)
                    .clip(inputShape)
                    .background(p.bgSurface)
                    .border(
                        width = StudioTokens.BorderSubtle,
                        color = if (hexInvalid) p.accentArm else p.borderSubtle,
                        shape = inputShape
                    )
                    .padding(horizontal = StudioTokens.SpaceMd),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HEX",
                    color = p.textMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.width(StudioTokens.SpaceSm))
                BasicTextField(
                    value = hexText,
                    onValueChange = { applyHexInput(it, commitFallback = false) },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = p.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Monospace
                    ),
                    cursorBrush = SolidColor(p.accentPrimary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { applyHexInput(hexText, commitFallback = true) }
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            if (onReset != null) {
                val btnShape = StudioRoundedShape(StudioTokens.RadiusSm)
                Row(
                    modifier = Modifier
                        .height(StudioTokens.MinTouchHeight)
                        .clip(btnShape)
                        .background(p.bgSurface)
                        .border(StudioTokens.BorderHairline, p.borderSubtle, btnShape)
                        .clickable { onReset() }
                        .padding(horizontal = StudioTokens.SpaceMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = resetLabel,
                        tint = p.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = resetLabel,
                        color = p.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }

        // Optional curated quick swatch row
        if (showQuickSwatches && quickSwatches.isNotEmpty()) {
            val currentRgb = currentPreviewColor.toArgb() and 0x00FFFFFF
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceSm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                quickSwatches.forEach { swatch ->
                    val isSelected = (swatch.toArgb() and 0x00FFFFFF) == currentRgb
                    val ringColor = computeContrastingOnAccent(swatch)
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (isSelected) 1.5.dp else StudioTokens.BorderHairline,
                                color = if (isSelected) p.textPrimary else p.borderSubtle,
                                shape = CircleShape
                            )
                            .clickable {
                                val hsv = colorToHsv(swatch)
                                emitHsv(hsv[0], hsv[1], hsv[2])
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(ringColor)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Draws soft left/right edge fades on horizontally scrollable rows so overflow stays discoverable.
 * When [color] is null, an offscreen alpha mask (`BlendMode.DstIn`) fades cleanly to transparency
 * over any glass or tinted background. When [color] is provided, solid gradient overlays are used.
 */
fun Modifier.horizontalEdgeFade(
    scrollState: ScrollState,
    fadeWidth: Dp = 20.dp,
    color: Color? = null
): Modifier = if (color == null) {
    this
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val w = size.width
            val fw = fadeWidth.toPx().coerceAtMost(w * 0.45f)
            if (fw <= 1f || scrollState.maxValue <= 0) return@drawWithContent

            val leftFrac = (scrollState.value / fw).coerceIn(0f, 1f)
            if (leftFrac > 0.01f) {
                val edgeW = fw * leftFrac
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, Color.Black),
                        startX = 0f,
                        endX = edgeW
                    ),
                    topLeft = Offset.Zero,
                    size = Size(edgeW, size.height),
                    blendMode = BlendMode.DstIn
                )
            }

            val rightRemaining = (scrollState.maxValue - scrollState.value).coerceAtLeast(0)
            val rightFrac = (rightRemaining / fw).coerceIn(0f, 1f)
            if (rightFrac > 0.01f) {
                val edgeW = fw * rightFrac
                val startX = (w - edgeW).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Black, Color.Transparent),
                        startX = startX,
                        endX = w
                    ),
                    topLeft = Offset(startX, 0f),
                    size = Size(edgeW, size.height),
                    blendMode = BlendMode.DstIn
                )
            }
        }
} else {
    this.drawWithContent {
        drawContent()
        val w = size.width
        val fw = fadeWidth.toPx().coerceAtMost(w * 0.45f)
        if (fw <= 1f || scrollState.maxValue <= 0) return@drawWithContent

        val leftFrac = (scrollState.value / fw).coerceIn(0f, 1f)
        if (leftFrac > 0.01f) {
            val edgeW = fw * leftFrac
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(color, color.copy(alpha = 0f)),
                    startX = 0f,
                    endX = edgeW
                ),
                topLeft = Offset.Zero,
                size = Size(edgeW, size.height)
            )
        }

        val rightRemaining = (scrollState.maxValue - scrollState.value).coerceAtLeast(0)
        val rightFrac = (rightRemaining / fw).coerceIn(0f, 1f)
        if (rightFrac > 0.01f) {
            val edgeW = fw * rightFrac
            val startX = (w - edgeW).coerceAtLeast(0f)
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(color.copy(alpha = 0f), color),
                    startX = startX,
                    endX = w
                ),
                topLeft = Offset(startX, 0f),
                size = Size(edgeW, size.height)
            )
        }
    }
}

/**
 * Lightweight container that applies [horizontalEdgeFade] around a horizontally scrollable toolbar.
 */
@Composable
fun HorizontalScrollFadeBox(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    fadeWidth: Dp = 20.dp,
    fadeColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier.horizontalEdgeFade(
            scrollState = scrollState,
            fadeWidth = fadeWidth,
            color = fadeColor
        ),
        content = content
    )
}
