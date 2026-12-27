package com.irideswave.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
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
import com.irideswave.app.ui.theme.ApplyNativeDialogWindowBlur
import com.irideswave.app.ui.theme.LiquidGlassBox
import com.irideswave.app.ui.theme.LocalStudioAmbientBackdrop
import com.irideswave.app.ui.theme.LocalStudioContentBackdrop
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.ScaledUiOverlay
import com.irideswave.app.ui.theme.StudioBackdropState
import com.irideswave.app.ui.theme.StudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.computeContrastingOnAccent
import com.irideswave.app.ui.theme.liquidGlassTintAlpha
import com.irideswave.app.ui.theme.uiButton
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.model.WorkspaceBackdropPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Decodes a local image file downsampled so its longest edge fits within [maxEdgePx],
 * preventing OOM when rendering full-bleed custom workspace wallpapers.
 */
private fun decodeSampledBackdropBitmap(path: String, maxEdgePx: Int = 1920): androidx.compose.ui.graphics.ImageBitmap? {
    if (path.isBlank()) return null
    val file = File(path)
    if (!file.exists() || !file.isFile) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null
        var sample = 1
        while (max(rawW / sample, rawH / sample) > maxEdgePx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample.coerceAtLeast(1)
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        bmp.asImageBitmap()
    }.getOrNull()
}

/**
 * Full-bleed continuous studio backdrop spanning edge-to-edge behind status bar, transport bar,
 * workspace panes, and info bar. Eliminates top-bar cutoff seams and gives optical Liquid Glass
 * surfaces smooth, tasteful depth to blur and refract.
 */
private fun Color.withBackdropSaturation(saturation: Float): Color {
    if (abs(saturation - 1f) < 0.005f) return this
    val luma = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    return Color(
        red = (luma + (red - luma) * saturation).coerceIn(0f, 1f),
        green = (luma + (green - luma) * saturation).coerceIn(0f, 1f),
        blue = (luma + (blue - luma) * saturation).coerceIn(0f, 1f),
        alpha = alpha
    )
}

@Composable
fun StudioWorkspaceBackdrop(
    preset: WorkspaceBackdropPreset,
    customColor1Hex: Long = 0xFF1D2842L,
    customColor2Hex: Long = 0xFF13151FL,
    customImagePath: String = "",
    dimOpacity: Float = 0.45f,
    palette: StudioPalette = LocalStudioPalette.current,
    modifier: Modifier = Modifier,
    blurDp: Float = 0f,
    saturation: Float = 1.0f,
    scale: Float = 1.0f
) {
    val isLight = palette.isLight
    val baseBg = palette.bgDeepest
    val clampedDim = dimOpacity.coerceIn(0f, 0.85f)
    val clampedBlur = blurDp.coerceIn(0f, 36f)
    val clampedSat = saturation.coerceIn(0f, 1.6f)
    val clampedScale = scale.coerceIn(1.0f, 1.4f)
    val blurOverscan = if (clampedBlur > 0.5f) 1.0f + (clampedBlur / 36f) * 0.08f else 1.0f
    val effectiveScale = max(clampedScale, blurOverscan)
    val imageColorFilter = remember(clampedSat) {
        if (abs(clampedSat - 1f) < 0.005f) null
        else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(clampedSat) })
    }
    val customBitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = preset,
        key2 = customImagePath
    ) {
        value = if (preset == WorkspaceBackdropPreset.CUSTOM_IMAGE && customImagePath.isNotBlank()) {
            withContext(Dispatchers.IO) {
                decodeSampledBackdropBitmap(customImagePath, maxEdgePx = 1920)
            }
        } else {
            null
        }
    }

    Box(modifier = modifier.clipToBounds().background(baseBg)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = effectiveScale
                    scaleY = effectiveScale
                }
                .then(
                    if (clampedBlur > 0.5f) {
                        Modifier.blur(
                            radius = clampedBlur.dp,
                            edgeTreatment = BlurredEdgeTreatment.Unbounded
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
        when (preset) {
            WorkspaceBackdropPreset.NONE -> Unit
            WorkspaceBackdropPreset.AURORA_SOFT -> {
                val primaryGlow = palette.accentPrimary.withBackdropSaturation(clampedSat)
                val secondaryGlow = palette.accentSecondary.withBackdropSaturation(clampedSat)
                val midBlend = remember(isLight, palette.accentNeural, palette.accentSynth, clampedSat) {
                    lerp(palette.accentNeural, palette.accentSynth, 0.45f).withBackdropSaturation(clampedSat)
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val maxDim = max(w, h).coerceAtLeast(1f)
                    // Even, full-bleed diagonal gradient spanning edge-to-edge from top to bottom
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                lerp(baseBg, primaryGlow, if (isLight) 0.16f else 0.22f),
                                lerp(baseBg, midBlend, if (isLight) 0.08f else 0.12f),
                                lerp(baseBg, secondaryGlow, if (isLight) 0.15f else 0.20f)
                            ),
                            start = Offset.Zero,
                            end = Offset(w, h)
                        )
                    )
                    // Broad, velvety radial washes anchored well inside the full viewport
                    val wash1 = Offset(w * 0.20f, h * 0.30f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to primaryGlow.copy(alpha = if (isLight) 0.20f else 0.24f),
                            0.55f to primaryGlow.copy(alpha = if (isLight) 0.07f else 0.09f),
                            1.0f to Color.Transparent,
                            center = wash1,
                            radius = maxDim * 0.68f
                        ),
                        radius = maxDim * 0.68f,
                        center = wash1
                    )
                    val wash2 = Offset(w * 0.80f, h * 0.72f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to secondaryGlow.copy(alpha = if (isLight) 0.18f else 0.22f),
                            0.55f to secondaryGlow.copy(alpha = if (isLight) 0.06f else 0.08f),
                            1.0f to Color.Transparent,
                            center = wash2,
                            radius = maxDim * 0.72f
                        ),
                        radius = maxDim * 0.72f,
                        center = wash2
                    )
                }
            }
            WorkspaceBackdropPreset.STUDIO_MESH -> {
                val dotColor = (if (isLight) Color(0xFF283042) else Color(0xFFC4CCD8)).withBackdropSaturation(clampedSat)
                val accentWash = palette.accentPrimary.withBackdropSaturation(clampedSat)
                val secondaryWash = palette.accentSecondary.withBackdropSaturation(clampedSat)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    // Subtle tonal base gradient so the grid breathes
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                lerp(baseBg, accentWash, if (isLight) 0.07f else 0.10f),
                                baseBg,
                                lerp(baseBg, secondaryWash, if (isLight) 0.06f else 0.08f)
                            )
                        )
                    )
                    // Fine acoustic micro-grid + subtle intersection dots
                    val stepPx = 24.dp.toPx().coerceAtLeast(16f)
                    val lineAlpha = if (isLight) 0.055f else 0.045f
                    val dotAlpha = if (isLight) 0.11f else 0.085f
                    val dotR = 1.dp.toPx()
                    var x = stepPx * 0.5f
                    while (x < w) {
                        drawLine(
                            color = dotColor.copy(alpha = lineAlpha),
                            start = Offset(x, 0f),
                            end = Offset(x, h),
                            strokeWidth = 0.6.dp.toPx()
                        )
                        x += stepPx
                    }
                    var y = stepPx * 0.5f
                    while (y < h) {
                        drawLine(
                            color = dotColor.copy(alpha = lineAlpha),
                            start = Offset(0f, y),
                            end = Offset(w, y),
                            strokeWidth = 0.6.dp.toPx()
                        )
                        y += stepPx
                    }
                    x = stepPx * 0.5f
                    while (x < w) {
                        y = stepPx * 0.5f
                        while (y < h) {
                            drawCircle(
                                color = dotColor.copy(alpha = dotAlpha),
                                radius = dotR,
                                center = Offset(x, y)
                            )
                            y += stepPx
                        }
                        x += stepPx
                    }
                }
            }
            WorkspaceBackdropPreset.MIDNIGHT_SILK -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cTop = (if (isLight) Color(0xFFD5DFEE) else Color(0xFF0E182B)).withBackdropSaturation(clampedSat)
                    val cMid = (if (isLight) Color(0xFFDFE4F2) else Color(0xFF141B31)).withBackdropSaturation(clampedSat)
                    val cBot = (if (isLight) Color(0xFFCAD4E8) else Color(0xFF0A0F1D)).withBackdropSaturation(clampedSat)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(cTop, cMid, cBot),
                            start = Offset.Zero,
                            end = Offset(w * 0.9f, h)
                        )
                    )
                    val silkGlow = (if (isLight) Color(0xFF7B9CD6) else Color(0xFF3E6199)).withBackdropSaturation(clampedSat)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to silkGlow.copy(alpha = if (isLight) 0.22f else 0.28f),
                            0.60f to silkGlow.copy(alpha = if (isLight) 0.06f else 0.08f),
                            1.0f to Color.Transparent,
                            center = Offset(w * 0.72f, h * 0.34f),
                            radius = max(w, h) * 0.65f
                        ),
                        radius = max(w, h) * 0.65f,
                        center = Offset(w * 0.72f, h * 0.34f)
                    )
                }
            }
            WorkspaceBackdropPreset.WARM_DUSK -> {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cTop = (if (isLight) Color(0xFFF0E0D4) else Color(0xFF281A24)).withBackdropSaturation(clampedSat)
                    val cMid = (if (isLight) Color(0xFFEAD9DA) else Color(0xFF211722)).withBackdropSaturation(clampedSat)
                    val cBot = (if (isLight) Color(0xFFE2D3C8) else Color(0xFF171116)).withBackdropSaturation(clampedSat)
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(cTop, cMid, cBot),
                            start = Offset(0f, 0f),
                            end = Offset(w, h)
                        )
                    )
                    val amberGlow = (if (isLight) Color(0xFFE0A068) else Color(0xFFC27A48)).withBackdropSaturation(clampedSat)
                    val plumGlow = (if (isLight) Color(0xFFB580A8) else Color(0xFF764878)).withBackdropSaturation(clampedSat)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to amberGlow.copy(alpha = if (isLight) 0.24f else 0.25f),
                            0.55f to amberGlow.copy(alpha = if (isLight) 0.08f else 0.08f),
                            1.0f to Color.Transparent,
                            center = Offset(w * 0.22f, h * 0.28f),
                            radius = max(w, h) * 0.60f
                        ),
                        radius = max(w, h) * 0.60f,
                        center = Offset(w * 0.22f, h * 0.28f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to plumGlow.copy(alpha = if (isLight) 0.20f else 0.26f),
                            0.55f to plumGlow.copy(alpha = if (isLight) 0.06f else 0.08f),
                            1.0f to Color.Transparent,
                            center = Offset(w * 0.80f, h * 0.78f),
                            radius = max(w, h) * 0.65f
                        ),
                        radius = max(w, h) * 0.65f,
                        center = Offset(w * 0.80f, h * 0.78f)
                    )
                }
            }
            WorkspaceBackdropPreset.CUSTOM_GRADIENT -> {
                val c1 = Color(customColor1Hex).withBackdropSaturation(clampedSat)
                val c2 = Color(customColor2Hex).withBackdropSaturation(clampedSat)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(c1, lerp(c1, c2, 0.5f), c2),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        )
                    )
                }
            }
            WorkspaceBackdropPreset.CUSTOM_IMAGE -> {
                val bmp = customBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = imageColorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Clean fallback while image loads or when no image is chosen yet
                    val fallbackPrimary = palette.accentPrimary.withBackdropSaturation(clampedSat)
                    val fallbackSecondary = palette.accentSecondary.withBackdropSaturation(clampedSat)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    lerp(baseBg, fallbackPrimary, if (isLight) 0.10f else 0.14f),
                                    baseBg,
                                    lerp(baseBg, fallbackSecondary, if (isLight) 0.08f else 0.12f)
                                ),
                                start = Offset.Zero,
                                end = Offset(size.width, size.height)
                            )
                        )
                    }
                }
            }
        }
        }
        // Unified dimming veil keeping workspace panels calm and effortlessly readable
        if (preset != WorkspaceBackdropPreset.NONE && clampedDim > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(baseBg.copy(alpha = clampedDim))
            )
        }
    }
}

/**
 * Clean full-bleed ambient glow modifier kept for backward compatibility.
 * Completely fades out to solid [StudioPalette.bgDeepest] when glass opacity is 100%.
 */
@Composable
fun Modifier.studioAmbientGlassBackdrop(
    palette: StudioPalette = LocalStudioPalette.current
): Modifier {
    val sheen = palette.glassSheenStrength.coerceIn(0f, 1f)
    val isLight = palette.isLight
    val baseBg = palette.bgDeepest
    val primaryGlow = palette.accentPrimary
    val secondaryGlow = palette.accentSecondary
    val midBlend = remember(isLight, palette.accentNeural, palette.accentSynth) {
        lerp(palette.accentNeural, palette.accentSynth, 0.45f)
    }
    return this
        .background(baseBg)
        .drawBehind {
            if (sheen <= 0.01f) return@drawBehind
            val w = size.width
            val h = size.height
            val maxDim = max(w, h).coerceAtLeast(1f)
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lerp(baseBg, primaryGlow, (if (isLight) 0.14f else 0.18f) * sheen),
                        lerp(baseBg, midBlend, (if (isLight) 0.06f else 0.09f) * sheen),
                        lerp(baseBg, secondaryGlow, (if (isLight) 0.13f else 0.17f) * sheen)
                    ),
                    start = Offset.Zero,
                    end = Offset(w, h)
                )
            )
            val wash1 = Offset(w * 0.22f, h * 0.32f)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to primaryGlow.copy(alpha = (if (isLight) 0.16f else 0.20f) * sheen),
                    0.55f to primaryGlow.copy(alpha = (if (isLight) 0.05f else 0.07f) * sheen),
                    1.0f to Color.Transparent,
                    center = wash1,
                    radius = maxDim * 0.65f
                ),
                radius = maxDim * 0.65f,
                center = wash1
            )
            val wash2 = Offset(w * 0.78f, h * 0.72f)
            drawCircle(
                brush = Brush.radialGradient(
                    0.0f to secondaryGlow.copy(alpha = (if (isLight) 0.14f else 0.18f) * sheen),
                    0.55f to secondaryGlow.copy(alpha = (if (isLight) 0.05f else 0.06f) * sheen),
                    1.0f to Color.Transparent,
                    center = wash2,
                    radius = maxDim * 0.68f
                ),
                radius = maxDim * 0.68f,
                center = wash2
            )
        }
}

/**
 * Precision optical hairline border with restrained directional shading (zero plastic white wash).
 */
@Composable
fun Modifier.glassBorder(
    shape: Shape,
    strokeWidth: Dp = 0.75.dp,
    highlightAlpha: Float? = null
): Modifier {
    val palette = LocalStudioPalette.current
    val isLight = palette.isLight
    val contrast = palette.surfaceContrast.coerceIn(0.60f, 1.50f)
    val sheen = palette.glassSheenStrength.coerceIn(0f, 1f)
    val glow = palette.glassGlowIntensity.coerceIn(0f, 1f)
    val rimBrush = remember(isLight, contrast, sheen, highlightAlpha) {
        if (isLight) {
            val topAlpha = (highlightAlpha ?: ((0.45f + sheen * 0.18f) * contrast)).coerceIn(0.24f, 0.68f)
            val sideAlpha = (0.055f * contrast).coerceIn(0.03f, 0.10f)
            val botAlpha = ((0.06f + sheen * 0.06f) * contrast).coerceIn(0.05f, 0.14f)
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = topAlpha),
                    Color.Black.copy(alpha = sideAlpha),
                    Color.Black.copy(alpha = botAlpha)
                )
            )
        } else {
            val neutralEdge = Color(0xFFC4CCD8)
            val topAlpha = (highlightAlpha ?: ((0.10f + sheen * 0.09f) * contrast)).coerceIn(0.08f, 0.22f)
            val sideAlpha = ((0.04f + sheen * 0.03f) * contrast).coerceIn(0.03f, 0.08f)
            val botAlpha = ((0.06f + sheen * 0.04f) * contrast).coerceIn(0.04f, 0.12f)
            Brush.linearGradient(
                colors = listOf(
                    neutralEdge.copy(alpha = topAlpha),
                    neutralEdge.copy(alpha = sideAlpha),
                    neutralEdge.copy(alpha = botAlpha)
                )
            )
        }
    }
    val glowBrush = remember(isLight, palette.accentPrimary, palette.accentSecondary, glow) {
        if (glow <= 0.01f) null else {
            val baseAlpha = (if (isLight) 0.34f else 0.48f) * glow
            val pearl = if (isLight) Color(0xFFFFFFFF) else Color(0xFFEAF2FF)
            val softPrimary = lerp(palette.accentPrimary, pearl, if (isLight) 0.25f else 0.34f)
            val softSecondary = lerp(palette.accentSecondary, pearl, if (isLight) 0.30f else 0.38f)
            val cStart = softPrimary.copy(alpha = (baseAlpha * 0.90f).coerceIn(0f, 0.85f))
            Brush.sweepGradient(
                0.00f to cStart,
                0.22f to palette.accentPrimary.copy(alpha = (baseAlpha * 0.68f).coerceIn(0f, 0.85f)),
                0.38f to pearl.copy(alpha = (baseAlpha * 0.46f).coerceIn(0f, 0.85f)),
                0.54f to softSecondary.copy(alpha = (baseAlpha * 0.84f).coerceIn(0f, 0.85f)),
                0.76f to palette.accentSecondary.copy(alpha = (baseAlpha * 0.60f).coerceIn(0f, 0.85f)),
                1.00f to cStart
            )
        }
    }
    return this.drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        val px = strokeWidth.toPx().coerceAtLeast(1f)
        drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = px))
        val activeGlow = glowBrush
        if (activeGlow != null && glow > 0.01f) {
            val clipOutlinePath = when (outline) {
                is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
                is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                is Outline.Generic -> outline.path
            }
            val minDim = min(size.width, size.height).coerceAtLeast(1f)
            val haloWidth = min(minDim * 0.22f, (2.6.dp + 2.2.dp * glow).toPx())
            clipPath(clipOutlinePath) {
                drawOutline(outline = outline, brush = activeGlow, alpha = 0.28f, style = Stroke(width = haloWidth))
            }
            drawOutline(outline = outline, brush = activeGlow, alpha = 0.68f, style = Stroke(width = max(px, 0.9.dp.toPx())))
        }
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
    height: Dp = 32.dp,
    cornerRadius: Dp = 14.dp,
    content: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(cornerRadius)
    val preferredBackdrop = LocalStudioContentBackdrop.current ?: LocalStudioAmbientBackdrop.current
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
    LiquidGlassBox(
        modifier = modifier
            .height(height)
            .shadow(if (p.isLight) 3.dp else 6.dp, shape, ambientColor = Color.Black.copy(alpha = 0.22f)),
        shape = shape,
        cornerRadiusDp = cornerRadius,
        backdrop = preferredBackdrop,
        tintColor = p.bgPanel.copy(alpha = p.liquidGlassTintAlpha(isFloatingCapsule = true)),
        blurRadiusDp = 18.dp,
        refractionDp = 7.dp,
        dispersionDp = 1.0.dp,
        strokeWidth = StudioTokens.BorderHairline,
        borderColor = p.glassBorder
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = uiSpacing(3.dp))
                .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(uiSpacing(2.dp)),
            content = content
        )
    }
}

/**
 * Unified Studio workspace pane container used by the default (non-docking) workspace so every
 * pane matches `DockTabGroupView` visually: `StudioTokens.RadiusMd` corners, optical Liquid Glass
 * backing over the ambient light field, and a crisp single-layer `BorderHairline` + Fresnel rim.
 */
@Composable
fun StudioWorkspacePane(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = StudioTokens.RadiusMd,
    backdrop: StudioBackdropState? = LocalStudioAmbientBackdrop.current,
    tintColor: Color? = null,
    blurRadiusDp: Dp? = null,
    refractionDp: Dp? = null,
    dispersionDp: Dp? = null,
    strokeWidth: Dp = StudioTokens.BorderHairline,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(cornerRadius)
    val resolvedTint = tintColor ?: p.bgCanvas.copy(alpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f))
    val resolvedBlur = blurRadiusDp ?: p.paneGlassBlurDp.coerceIn(0f, 32f).dp
    val resolvedRefraction = refractionDp ?: if (p.glassSheenStrength > 0.02f) 6.dp else 0.dp
    val resolvedDispersion = dispersionDp ?: if (p.glassSheenStrength > 0.02f) 0.9.dp else 0.dp
    LiquidGlassBox(
        modifier = modifier,
        shape = shape,
        cornerRadiusDp = cornerRadius,
        backdrop = backdrop,
        tintColor = resolvedTint,
        blurRadiusDp = resolvedBlur,
        refractionDp = resolvedRefraction,
        dispersionDp = resolvedDispersion,
        strokeWidth = strokeWidth,
        borderColor = p.borderHairline,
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
    val onAct = activeContentColor ?: if (activeColor != null) computeContrastingOnAccent(activeColor) else p.onAccent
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
        active -> if (activeColor != null) computeContrastingOnAccent(activeColor) else p.onAccent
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
                detectHorizontalDragGestures(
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
                color = if (p.isLight) Color.White else p.textPrimary,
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
    activeTextColor: Color? = null,
    width: Dp = 23.dp,
    height: Dp = 21.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val resolvedActiveTextColor = activeTextColor ?: computeContrastingOnAccent(activeColor)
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
            color = if (active) resolvedActiveTextColor else p.textSecondary,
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
                detectHorizontalDragGestures(
                    onDragStart = { startCb() },
                    onHorizontalDrag = { change, _ ->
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
                color = if (p.isLight) Color.White else p.textPrimary,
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
                detectHorizontalDragGestures(
                    onDragStart = { startCb() },
                    onHorizontalDrag = { change, _ ->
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
    var isDragging by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(StudioTokens.DockSplitterGap)
            .background(if (isDragging) p.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        startCb()
                    },
                    onDragEnd = {
                        isDragging = false
                        endCb()
                    },
                    onDragCancel = {
                        isDragging = false
                        endCb()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        cb(dragAmount.y)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (isDragging) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(p.accentPrimary.copy(alpha = 0.55f))
            )
        }
        Box(
            modifier = Modifier
                .width(if (isDragging) 34.dp else 24.dp)
                .height(2.dp)
                .clip(CircleShape)
                .background(if (isDragging) p.accentPrimary else p.textMuted.copy(alpha = 0.34f))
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
    var isDragging by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(StudioTokens.DockSplitterGap)
            .fillMaxHeight()
            .background(if (isDragging) p.accentPrimary.copy(alpha = 0.16f) else Color.Transparent)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        startCb()
                    },
                    onDragEnd = {
                        isDragging = false
                        endCb()
                    },
                    onDragCancel = {
                        isDragging = false
                        endCb()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        cb(dragAmount.x)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (isDragging) {
            Box(
                modifier = Modifier
                    .width(0.5.dp)
                    .fillMaxHeight()
                    .background(p.accentPrimary.copy(alpha = 0.55f))
            )
        }
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(if (isDragging) 34.dp else 24.dp)
                .clip(CircleShape)
                .background(if (isDragging) p.accentPrimary else p.textMuted.copy(alpha = 0.34f))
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
    val maxMenuHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.82f).coerceAtLeast(140.dp)
    val menuBg = p.bgElevated.copy(
        alpha = (0.90f + (1f - p.glassSheenStrength) * 0.09f).coerceIn(0.90f, 0.99f)
    )
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = menuBg,
        tonalElevation = 0.dp,
        shadowElevation = 18.dp,
        modifier = modifier
            .widthIn(min = 180.dp)
            .heightIn(max = maxMenuHeight)
            .glassBorder(shape),
        content = {
            ApplyNativeDialogWindowBlur(
                blurRadiusDp = (22f * p.glassSheenStrength).dp
            )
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
