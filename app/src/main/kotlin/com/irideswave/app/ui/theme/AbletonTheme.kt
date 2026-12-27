package com.irideswave.app.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.irideswave.model.AccentPreset
import com.irideswave.model.DawSettingsModel
import com.irideswave.model.SurfaceSkin
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Global IridesWave Studio design tokens for consistent borders, corner radii,
 * compact spacing, dockable workspace chrome, and touch targets.
 */
object StudioTokens {
    // Border thicknesses
    val BorderHairline: Dp = 0.5.dp
    val BorderSubtle: Dp = 0.75.dp
    val BorderFocus: Dp = 1.dp

    // 4-step corner radius scale
    val RadiusXs: Dp = 4.dp
    val RadiusSm: Dp = 6.dp
    val RadiusMd: Dp = 10.dp
    val RadiusLg: Dp = 16.dp

    // Compact studio spacing scale
    val SpaceXxs: Dp = 2.dp
    val SpaceXs: Dp = 4.dp
    val SpaceSm: Dp = 6.dp
    val SpaceMd: Dp = 8.dp
    val SpaceLg: Dp = 12.dp

    // Dockable workspace & top toolbar geometry
    val DockHeaderHeight: Dp = 26.dp
    val DockTabHeight: Dp = 20.dp
    val DockRailWidth: Dp = 30.dp
    val DockSplitterGap: Dp = 5.dp
    val TopBarHeight: Dp = 32.dp
    val SubToolbarHeight: Dp = 28.dp
    val MinTouchHeight: Dp = 28.dp
}

/**
 * ReveriePaint-inspired Morandi Liquid-Glass Studio Design Tokens.
 * Supports 7 studio skins, Android 12+ Material You Monet dynamic wallpaper color,
 * custom primary/secondary accent colors, free surface tint hue/strength/warmth/brightness,
 * accent saturation, liquid-glass opacity, corner roundness scaling, and surface contrast.
 */
@Immutable
data class StudioPalette(
    val isLight: Boolean,
    val bgDeepest: Color,         // Deepest backdrop / pill wells
    val bgCanvas: Color,          // Main timeline / piano roll canvas
    val bgCanvasAlt: Color,       // Subtle alternate lane tint
    val bgPanel: Color,           // Floating chrome, headers, cards
    val bgElevated: Color,        // Raised modals, popovers, floating piano
    val bgSurface: Color,         // Interactive pill controls & slider tracks
    val bgSurfaceHover: Color,    // Active raised controls
    val borderHairline: Color,    // Ultra-subtle tonal separator
    val borderSubtle: Color,      // Soft glass rim base
    val borderActive: Color,      // Focused rim highlight
    val gridBarLine: Color,
    val gridBeatLine: Color,
    val gridSubLine: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val onAccent: Color,
    val accentAmber: Color,
    val accentPlay: Color,
    val accentArm: Color,
    val accentSolo: Color,
    val playheadLine: Color,
    val accentVocal: Color = if (isLight) Color(0xFFB85678) else Color(0xFFD684A2),
    val accentFavorite: Color = if (isLight) Color(0xFFC48B28) else Color(0xFFE5B567),
    val accentPluginClap: Color = if (isLight) Color(0xFF3E7E9C) else Color(0xFF69A8C4),
    val accentPluginAap: Color = if (isLight) Color(0xFF5A6CB0) else Color(0xFF8C9BD6),
    val accentLanBridge: Color = if (isLight) Color(0xFFB87930) else Color(0xFFDCA05C),
    val accentNeural: Color = if (isLight) Color(0xFF745EB0) else Color(0xFFA892DC),
    val accentSynth: Color = if (isLight) Color(0xFF3A8B80) else Color(0xFF68B6AB),
    val accentFx: Color = if (isLight) Color(0xFF4C72AA) else Color(0xFF7FA2D4),
    val surfaceOverlay: Color = if (isLight) bgDeepest.copy(alpha = 0.90f) else Color(0xE00C0E13),
    val glassOpacity: Float = 0.88f,
    val paneGlassOpacity: Float = 0.84f,
    val paneGlassBlurDp: Float = 16f,
    val cornerRadiusScale: Float = 1.0f,
    val surfaceContrast: Float = 1.0f,
    val bgFloating: Color = bgElevated.copy(alpha = glassOpacity),
    val glassBorder: Color = borderSubtle,
    val isMonetActive: Boolean = false,
    val glassSheenStrength: Float = ((1.0f - glassOpacity.coerceIn(0.55f, 1.0f)) / 0.45f).coerceIn(0f, 1f),
    val glassGlowIntensity: Float = 0.38f
)

/**
 * Scales a base corner radius by the user's configured [StudioPalette.cornerRadiusScale].
 */
fun StudioPalette.scaledRadius(baseDp: Dp): Dp =
    (baseDp.value * cornerRadiusScale.coerceIn(0.0f, 1.50f)).dp

fun StudioPalette.roundedShape(baseDp: Dp): RoundedCornerShape =
    RoundedCornerShape(scaledRadius(baseDp))

fun StudioPalette.roundedShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp
): RoundedCornerShape = RoundedCornerShape(
    topStart = scaledRadius(topStart),
    topEnd = scaledRadius(topEnd),
    bottomEnd = scaledRadius(bottomEnd),
    bottomStart = scaledRadius(bottomStart)
)

@Composable
fun StudioRoundedShape(size: Dp): RoundedCornerShape =
    LocalStudioPalette.current.roundedShape(size)

@Composable
fun StudioRoundedShape(
    topStart: Dp = 0.dp,
    topEnd: Dp = 0.dp,
    bottomEnd: Dp = 0.dp,
    bottomStart: Dp = 0.dp
): RoundedCornerShape = LocalStudioPalette.current.roundedShape(topStart, topEnd, bottomEnd, bottomStart)

/**
 * Computes a contrast- and sheen-adjusted specular highlight alpha for directional glass rims.
 */
fun StudioPalette.glassBorderHighlightAlpha(): Float {
    val contrast = surfaceContrast.coerceIn(0.60f, 1.50f)
    val sheenBoost = 0.85f + glassSheenStrength.coerceIn(0f, 1f) * 0.25f
    return if (isLight) {
        (0.50f * contrast * sheenBoost).coerceIn(0.24f, 0.68f)
    } else {
        (0.14f * contrast * sheenBoost).coerceIn(0.08f, 0.22f)
    }
}

/**
 * Optical tint alpha used by the AGSL Liquid Glass shader and its API 29-32 fallbacks.
 * Tuned for creamy high-readability frosted glass: every surface stays opaque enough
 * that foreground text/controls remain effortlessly legible even at 55% glass opacity.
 */
fun StudioPalette.liquidGlassTintAlpha(isFloatingCapsule: Boolean = false): Float {
    val sheen = glassSheenStrength.coerceIn(0f, 1f)
    if (sheen <= 0.01f) return 1.0f
    return if (isFloatingCapsule) {
        if (isLight) (0.62f + (1f - sheen) * 0.34f).coerceIn(0.58f, 0.96f)
        else (0.58f + (1f - sheen) * 0.36f).coerceIn(0.54f, 0.94f)
    } else {
        if (isLight) (0.72f + (1f - sheen) * 0.26f).coerceIn(0.68f, 1.00f)
        else (0.68f + (1f - sheen) * 0.30f).coerceIn(0.64f, 1.00f)
    }
}

/**
 * Vibrancy saturation boost applied to pixels sampled behind Liquid Glass surfaces.
 */
fun StudioPalette.liquidGlassVibrancy(): Float {
    val sheen = glassSheenStrength.coerceIn(0f, 1f)
    return 1.0f + (if (isLight) 0.26f else 0.34f) * sheen
}

/**
 * True on Android 12+ (API 31+) where Material You wallpaper Monet extraction is available.
 */
fun isMonetDynamicColorSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Reads the live Android 12+ Material You Monet [ColorScheme] from the current wallpaper,
 * or returns null on Android < 12.
 */
@Composable
fun rememberMonetColorScheme(isLight: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val context = LocalContext.current
    return if (isLight) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
}

/**
 * Extracts a curated 5-dot preview strip from a live Monet [ColorScheme].
 */
fun extractMonetPreviewSwatches(scheme: ColorScheme): List<Color> = listOf(
    scheme.primary,
    scheme.secondary,
    scheme.tertiary,
    scheme.primaryContainer,
    scheme.surfaceContainerHigh
)

/**
 * Computes the highest-contrast foreground ink color for any accent or active toggle surface
 * using WCAG relative luminance contrast comparison.
 */
fun computeContrastingOnAccent(bg: Color): Color {
    val bgLum = bg.luminance()
    val darkFg = Color(0xFF14161D)
    val lightFg = Color(0xFFFDFDFF)
    val darkLum = darkFg.luminance()
    val lightLum = lightFg.luminance()
    val darkContrast = (max(bgLum, darkLum) + 0.05f) / (min(bgLum, darkLum) + 0.05f)
    val lightContrast = (max(bgLum, lightLum) + 0.05f) / (min(bgLum, lightLum) + 0.05f)
    return if (darkContrast >= lightContrast) darkFg else lightFg
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
}

/**
 * Pure Kotlin HSL representation for artifact-free surface tinting, warmth, brightness,
 * and accent saturation scaling.
 */
private data class HslColor(val h: Float, val s: Float, val l: Float, val a: Float = 1f)

private fun normalizeHue(h: Float): Float = ((h % 360f) + 360f) % 360f

private fun Color.toHsl(): HslColor {
    val r = red.coerceIn(0f, 1f)
    val g = green.coerceIn(0f, 1f)
    val b = blue.coerceIn(0f, 1f)
    val cMax = max(r, max(g, b))
    val cMin = min(r, min(g, b))
    val delta = cMax - cMin
    val l = (cMax + cMin) * 0.5f
    if (delta <= 1e-5f) {
        return HslColor(h = 0f, s = 0f, l = l, a = alpha)
    }
    val s = (delta / (1f - abs(2f * l - 1f))).coerceIn(0f, 1f)
    val hRaw = when (cMax) {
        r -> ((g - b) / delta) % 6f
        g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    return HslColor(h = normalizeHue(hRaw * 60f), s = s, l = l, a = alpha)
}

private fun hslToColor(h: Float, s: Float, l: Float, a: Float = 1f): Color {
    val hh = normalizeHue(h)
    val ss = s.coerceIn(0f, 1f)
    val ll = l.coerceIn(0f, 1f)
    val c = (1f - abs(2f * ll - 1f)) * ss
    val x = c * (1f - abs(((hh / 60f) % 2f) - 1f))
    val m = ll - c * 0.5f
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
        alpha = a.coerceIn(0f, 1f)
    )
}

private fun scaleSaturation(color: Color, factor: Float): Color {
    if (abs(factor - 1.0f) < 0.005f) return color
    val hsl = color.toHsl()
    return hslToColor(hsl.h, (hsl.s * factor).coerceIn(0f, 1f), hsl.l, hsl.a)
}

private fun shiftSurfaceLightness(
    color: Color,
    isLight: Boolean,
    brightness: Float,
    negScale: Float,
    posScale: Float,
    minL: Float,
    maxL: Float
): Color {
    if (abs(brightness) < 0.002f) return color
    val hsl = color.toHsl()
    val delta = if (brightness < 0f) brightness * negScale else brightness * posScale
    val targetL = (hsl.l + delta).coerceIn(minL, maxL)
    return hslToColor(hsl.h, hsl.s, targetL, hsl.a)
}

private fun applyWarmthCast(
    color: Color,
    isLight: Boolean,
    warmth: Float,
    strengthScale: Float = 1.0f
): Color {
    val w = warmth.coerceIn(-1f, 1f)
    val mag = abs(w)
    if (mag < 0.005f) return color
    val hsl = color.toHsl()
    val hue = if (w < 0f) {
        if (isLight) 214f else 216f
    } else {
        if (isLight) 36f else 30f
    }
    val targetSat = if (isLight) {
        if (w < 0f) 0.16f else 0.20f
    } else {
        0.22f
    }
    val blend = (mag * strengthScale * (if (isLight) 0.62f else 0.68f)).coerceIn(0f, 0.85f)
    val cast = hslToColor(hue, targetSat.coerceAtLeast(hsl.s * 0.65f), hsl.l, hsl.a)
    return lerp(color, cast, blend)
}

private fun applyHueTint(
    color: Color,
    tintHue: Float,
    tintStrength: Float,
    maxSat: Float
): Color {
    if (tintHue < 0f || tintStrength <= 0.001f) return color
    val t = tintStrength.coerceIn(0f, 1f)
    val hsl = color.toHsl()
    val tinted = hslToColor(tintHue, maxSat.coerceIn(0f, 1f), hsl.l, hsl.a)
    return lerp(color, tinted, t)
}

private fun tintBorderPreservingAlpha(
    border: Color,
    isLight: Boolean,
    warmth: Float,
    tintHue: Float,
    tintStrength: Float
): Color {
    val origAlpha = border.alpha
    var rgb = if (isLight) {
        if (abs(warmth) >= 0.005f) {
            applyWarmthCast(border.copy(alpha = 1f), isLight = true, warmth = warmth, strengthScale = 0.8f)
        } else border.copy(alpha = 1f)
    } else {
        if (abs(warmth) >= 0.005f) {
            applyWarmthCast(border.copy(alpha = 1f), isLight = false, warmth = warmth, strengthScale = 0.8f)
        } else border.copy(alpha = 1f)
    }
    if (tintHue >= 0f && tintStrength > 0.001f) {
        val l = if (isLight) 0.25f else 0.82f
        val maxSat = if (isLight) 0.34f else 0.42f
        rgb = lerp(rgb, hslToColor(tintHue, maxSat, l, 1f), (tintStrength * 0.72f).coerceIn(0f, 0.85f))
    }
    return rgb.copy(alpha = origAlpha)
}

private fun ensureTextContrast(
    text: Color,
    bgCanvas: Color,
    bgPanel: Color,
    isLight: Boolean,
    minRatio: Float
): Color {
    val worst = min(contrastRatio(text, bgCanvas), contrastRatio(text, bgPanel))
    if (worst >= minRatio) return text
    val anchor = if (isLight) Color(0xFF14161D) else Color(0xFFFDFDFF)
    for (step in 1..10) {
        val candidate = lerp(text, anchor, step * 0.1f)
        if (min(contrastRatio(candidate, bgCanvas), contrastRatio(candidate, bgPanel)) >= minRatio) {
            return candidate
        }
    }
    return anchor
}

private fun deriveHarmoniousSecondaryAccent(primary: Color, isLight: Boolean): Color {
    return if (isLight) {
        val lum = primary.luminance()
        if (lum > 0.55f) lerp(primary, Color(0xFF2B3040), 0.26f)
        else lerp(primary, Color(0xFFF4F6FB), 0.28f)
    } else {
        val lum = primary.luminance()
        if (lum > 0.65f) lerp(primary, Color(0xFF1B1E28), 0.24f)
        else lerp(primary, Color(0xFFF2F5FF), 0.30f)
    }
}

private fun adjustTonalSeparation(
    color: Color,
    anchor: Color,
    isLight: Boolean,
    contrast: Float,
    boostCap: Float = 0.22f
): Color {
    val delta = contrast - 1.0f
    if (abs(delta) < 0.005f) return color
    return if (delta > 0f) {
        val step = (delta * (boostCap / 0.50f)).coerceIn(0f, boostCap)
        if (isLight) {
            lerp(color, Color.White, step)
        } else {
            val hsl = color.toHsl()
            val liftedL = (hsl.l + step * 0.62f).coerceIn(0f, 0.42f)
            hslToColor(hsl.h, (hsl.s * 0.96f).coerceIn(0f, 1f), liftedL, hsl.a)
        }
    } else {
        // Soften contrast gently toward canvas backdrop for a calm minimal look
        lerp(color, anchor, (-delta * 0.95f).coerceIn(0f, 0.38f))
    }
}

private fun applySurfaceTuning(
    base: StudioPalette,
    glassOpacity: Float,
    cornerRadiusScale: Float,
    surfaceContrast: Float,
    surfaceTintHue: Float = -1f,
    surfaceTintStrength: Float = 0.0f,
    surfaceWarmth: Float = 0.0f,
    surfaceBrightness: Float = 0.0f,
    accentSaturation: Float = 1.0f,
    paneGlassOpacity: Float = 0.84f,
    paneGlassBlurDp: Float = 16f,
    glassGlowIntensity: Float = 0.38f
): StudioPalette {
    val glass = glassOpacity.coerceIn(0.55f, 1.0f)
    val paneOpacity = paneGlassOpacity.coerceIn(0.25f, 1.0f)
    val paneBlur = paneGlassBlurDp.coerceIn(0f, 32f)
    val glow = glassGlowIntensity.coerceIn(0.0f, 1.0f)
    val radius = cornerRadiusScale.coerceIn(0.0f, 1.50f)
    val contrast = surfaceContrast.coerceIn(0.60f, 1.50f)
    val tintHue = if (!surfaceTintHue.isFinite() || surfaceTintHue < 0f) -1f else normalizeHue(surfaceTintHue)
    val tintStrength = surfaceTintStrength.coerceIn(0f, 1.0f)
    val warmth = surfaceWarmth.coerceIn(-1.0f, 1.0f)
    val brightness = surfaceBrightness.coerceIn(-0.25f, 0.25f)
    val satScale = accentSaturation.coerceIn(0.35f, 1.45f)
    val isLight = base.isLight

    fun tuneSurfaceColor(
        c: Color,
        negScale: Float,
        posScale: Float,
        minL: Float,
        maxL: Float,
        tintMaxSat: Float
    ): Color {
        var out = shiftSurfaceLightness(c, isLight, brightness, negScale, posScale, minL, maxL)
        out = applyWarmthCast(out, isLight, warmth)
        out = applyHueTint(out, tintHue, tintStrength, tintMaxSat)
        return out
    }

    val deepMaxSat = if (isLight) 0.26f else 0.30f
    val canvasMaxSat = if (isLight) 0.24f else 0.34f
    val panelMaxSat = if (isLight) 0.16f else 0.35f
    val elevatedMaxSat = if (isLight) 0.12f else 0.36f
    val surfaceMaxSat = if (isLight) 0.26f else 0.38f

    val baseDeepest = if (isLight) {
        tuneSurfaceColor(base.bgDeepest, negScale = 0.42f, posScale = 0.26f, minL = 0.56f, maxL = 0.93f, tintMaxSat = deepMaxSat)
    } else {
        tuneSurfaceColor(base.bgDeepest, negScale = 0.44f, posScale = 0.34f, minL = 0.00f, maxL = 0.85f, tintMaxSat = deepMaxSat)
    }
    val baseCanvas = if (isLight) {
        tuneSurfaceColor(base.bgCanvas, negScale = 0.42f, posScale = 0.28f, minL = 0.60f, maxL = 0.96f, tintMaxSat = canvasMaxSat)
    } else {
        tuneSurfaceColor(base.bgCanvas, negScale = 0.40f, posScale = 0.34f, minL = 0.004f, maxL = 0.86f, tintMaxSat = canvasMaxSat)
    }
    val baseCanvasAlt = if (isLight) {
        tuneSurfaceColor(base.bgCanvasAlt, negScale = 0.42f, posScale = 0.26f, minL = 0.57f, maxL = 0.94f, tintMaxSat = canvasMaxSat)
    } else {
        tuneSurfaceColor(base.bgCanvasAlt, negScale = 0.36f, posScale = 0.34f, minL = 0.022f, maxL = 0.87f, tintMaxSat = canvasMaxSat)
    }
    val basePanel = if (isLight) {
        tuneSurfaceColor(base.bgPanel, negScale = 0.40f, posScale = 0.28f, minL = 0.66f, maxL = 0.99f, tintMaxSat = panelMaxSat)
    } else {
        tuneSurfaceColor(base.bgPanel, negScale = 0.32f, posScale = 0.34f, minL = 0.042f, maxL = 0.88f, tintMaxSat = panelMaxSat)
    }
    val baseElevated = if (isLight) {
        tuneSurfaceColor(base.bgElevated, negScale = 0.38f, posScale = 0.28f, minL = 0.72f, maxL = 0.996f, tintMaxSat = elevatedMaxSat)
    } else {
        tuneSurfaceColor(base.bgElevated, negScale = 0.28f, posScale = 0.34f, minL = 0.072f, maxL = 0.90f, tintMaxSat = elevatedMaxSat)
    }
    val baseSurface = if (isLight) {
        tuneSurfaceColor(base.bgSurface, negScale = 0.42f, posScale = 0.26f, minL = 0.58f, maxL = 0.95f, tintMaxSat = surfaceMaxSat)
    } else {
        tuneSurfaceColor(base.bgSurface, negScale = 0.24f, posScale = 0.34f, minL = 0.105f, maxL = 0.91f, tintMaxSat = surfaceMaxSat)
    }
    val baseSurfaceHover = if (isLight) {
        tuneSurfaceColor(base.bgSurfaceHover, negScale = 0.42f, posScale = 0.24f, minL = 0.53f, maxL = 0.91f, tintMaxSat = surfaceMaxSat)
    } else {
        tuneSurfaceColor(base.bgSurfaceHover, negScale = 0.22f, posScale = 0.34f, minL = 0.145f, maxL = 0.93f, tintMaxSat = surfaceMaxSat)
    }

    val tunedGridBar = tuneSurfaceColor(base.gridBarLine, negScale = 0.26f, posScale = 0.30f, minL = if (isLight) 0.45f else 0.14f, maxL = if (isLight) 0.90f else 0.88f, tintMaxSat = if (isLight) 0.20f else 0.30f)
    val tunedGridBeat = tuneSurfaceColor(base.gridBeatLine, negScale = 0.30f, posScale = 0.30f, minL = if (isLight) 0.52f else 0.08f, maxL = if (isLight) 0.94f else 0.85f, tintMaxSat = if (isLight) 0.20f else 0.30f)
    val tunedGridSub = tuneSurfaceColor(base.gridSubLine, negScale = 0.34f, posScale = 0.30f, minL = if (isLight) 0.56f else 0.045f, maxL = if (isLight) 0.96f else 0.84f, tintMaxSat = if (isLight) 0.20f else 0.30f)

    val rawTextPrimary = applyHueTint(
        applyWarmthCast(base.textPrimary, isLight, warmth, strengthScale = 0.24f),
        tintHue, tintStrength * 0.14f, maxSat = 0.14f
    )
    val rawTextSecondary = applyHueTint(
        applyWarmthCast(base.textSecondary, isLight, warmth, strengthScale = 0.32f),
        tintHue, tintStrength * 0.30f, maxSat = 0.18f
    )
    val rawTextMuted = applyHueTint(
        applyWarmthCast(base.textMuted, isLight, warmth, strengthScale = 0.32f),
        tintHue, tintStrength * 0.32f, maxSat = 0.18f
    )

    fun tuneGridContrast(grid: Color): Color {
        val delta = contrast - 1.0f
        if (abs(delta) < 0.005f) return grid
        return if (delta > 0f) {
            val hsl = grid.toHsl()
            val shift = (delta * 0.24f).coerceIn(0f, 0.14f)
            val targetL = if (isLight) {
                (hsl.l - shift).coerceIn(0.25f, 0.96f)
            } else {
                (hsl.l + shift).coerceIn(0.05f, 0.52f)
            }
            hslToColor(hsl.h, hsl.s, targetL, hsl.a)
        } else {
            lerp(grid, baseCanvas, (-delta * 0.90f).coerceIn(0f, 0.40f))
        }
    }

    val borderMul = if (contrast >= 1.0f) {
        1.0f + (contrast - 1.0f) * 4.4f
    } else {
        (1.0f - (1.0f - contrast) * 1.75f).coerceIn(0.28f, 1.0f)
    }

    val glassNorm = ((glass - 0.55f) / 0.45f).coerceIn(0f, 1f)
    val sheenStrength = (1.0f - glassNorm).coerceIn(0f, 1f)
    val panelAlpha = (0.68f + glassNorm * 0.32f).coerceIn(0.68f, 1.00f)
    val canvasAlpha = (0.78f + glassNorm * 0.22f).coerceIn(0.78f, 1.00f)
    val canvasAltAlpha = (0.76f + glassNorm * 0.24f).coerceIn(0.76f, 1.00f)
    val surfaceAlpha = (0.64f + glassNorm * 0.36f).coerceIn(0.64f, 1.00f)
    val elevatedAlpha = (0.84f + glassNorm * 0.16f).coerceIn(0.84f, 1.00f)
    val floatingAlpha = (0.82f + glassNorm * 0.16f).coerceIn(0.82f, 0.98f)

    val tunedDeepest = if (contrast >= 1.0f) {
        val step = ((contrast - 1.0f) * 0.42f).coerceIn(0f, 0.22f)
        val hsl = baseDeepest.toHsl()
        val drop = if (isLight) step * 0.45f else step * 0.32f
        hslToColor(hsl.h, hsl.s, (hsl.l - drop).coerceIn(0f, 1f), hsl.a)
    } else {
        lerp(baseDeepest, baseCanvas, ((1.0f - contrast) * 0.85f).coerceIn(0f, 0.34f))
    }
    val tunedCanvas = baseCanvas.copy(alpha = canvasAlpha)
    val tunedCanvasAlt = baseCanvasAlt.copy(alpha = canvasAltAlpha)
    val tunedPanelOpaque = adjustTonalSeparation(basePanel, baseCanvas, isLight, contrast, boostCap = 0.18f)
    val tunedPanel = tunedPanelOpaque.copy(alpha = panelAlpha)
    val tunedElevatedOpaque = adjustTonalSeparation(baseElevated, baseCanvas, isLight, contrast, boostCap = 0.20f)
    val tunedElevated = tunedElevatedOpaque.copy(alpha = elevatedAlpha)
    val tunedSurface = adjustTonalSeparation(baseSurface, baseCanvas, isLight, contrast, boostCap = 0.22f)
        .copy(alpha = surfaceAlpha)
    val tunedSurfaceHover = adjustTonalSeparation(baseSurfaceHover, baseCanvas, isLight, contrast, boostCap = 0.22f)
        .copy(alpha = (surfaceAlpha + 0.10f).coerceIn(0.58f, 1.00f))
    val tunedFloating = tunedElevatedOpaque.copy(alpha = floatingAlpha)
    val tunedOverlay = if (isLight) {
        lerp(tunedElevatedOpaque, tunedDeepest, 0.42f).copy(alpha = (0.86f + glassNorm * 0.10f).coerceIn(0.84f, 0.96f))
    } else {
        lerp(tunedDeepest, Color(0xFF08090C), 0.35f).copy(alpha = (0.84f + glassNorm * 0.12f).coerceIn(0.82f, 0.96f))
    }

    val tunedTextPrimary = ensureTextContrast(rawTextPrimary, baseCanvas, tunedPanelOpaque, isLight, minRatio = 4.5f)
    val tunedTextSecondary = ensureTextContrast(rawTextSecondary, baseCanvas, tunedPanelOpaque, isLight, minRatio = 3.0f)

    val tunedHairline = tintBorderPreservingAlpha(base.borderHairline, isLight, warmth, tintHue, tintStrength).copy(
        alpha = (base.borderHairline.alpha * borderMul).coerceIn(0.02f, if (isLight) 0.34f else 0.32f)
    )
    val tunedSubtle = tintBorderPreservingAlpha(base.borderSubtle, isLight, warmth, tintHue, tintStrength).copy(
        alpha = (base.borderSubtle.alpha * borderMul).coerceIn(0.03f, if (isLight) 0.50f else 0.48f)
    )
    val tunedActive = tintBorderPreservingAlpha(base.borderActive, isLight, warmth, tintHue, tintStrength).copy(
        alpha = (base.borderActive.alpha * borderMul).coerceIn(0.06f, 0.72f)
    )

    val tunedPrimary = scaleSaturation(base.accentPrimary, satScale)
    val tunedSecondary = scaleSaturation(base.accentSecondary, satScale)
    val tunedPlayhead = scaleSaturation(base.playheadLine, satScale)
    val tunedAmber = scaleSaturation(base.accentAmber, satScale)
    val tunedPlay = scaleSaturation(base.accentPlay, satScale)
    val tunedArm = scaleSaturation(base.accentArm, satScale)
    val tunedSolo = scaleSaturation(base.accentSolo, satScale)
    val tunedVocal = scaleSaturation(base.accentVocal, satScale)
    val tunedFavorite = scaleSaturation(base.accentFavorite, satScale)
    val tunedClap = scaleSaturation(base.accentPluginClap, satScale)
    val tunedAap = scaleSaturation(base.accentPluginAap, satScale)
    val tunedLan = scaleSaturation(base.accentLanBridge, satScale)
    val tunedNeural = scaleSaturation(base.accentNeural, satScale)
    val tunedSynth = scaleSaturation(base.accentSynth, satScale)
    val tunedFx = scaleSaturation(base.accentFx, satScale)

    return base.copy(
        bgDeepest = tunedDeepest,
        bgCanvas = tunedCanvas,
        bgCanvasAlt = tunedCanvasAlt,
        bgPanel = tunedPanel,
        bgElevated = tunedElevated,
        bgSurface = tunedSurface,
        bgSurfaceHover = tunedSurfaceHover,
        borderHairline = tunedHairline,
        borderSubtle = tunedSubtle,
        borderActive = tunedActive,
        gridBarLine = tuneGridContrast(tunedGridBar),
        gridBeatLine = tuneGridContrast(tunedGridBeat),
        gridSubLine = tuneGridContrast(tunedGridSub),
        textPrimary = tunedTextPrimary,
        textSecondary = tunedTextSecondary,
        textMuted = rawTextMuted,
        accentPrimary = tunedPrimary,
        accentSecondary = tunedSecondary,
        onAccent = computeContrastingOnAccent(tunedPrimary),
        accentAmber = tunedAmber,
        accentPlay = tunedPlay,
        accentArm = tunedArm,
        accentSolo = tunedSolo,
        playheadLine = tunedPlayhead,
        accentVocal = tunedVocal,
        accentFavorite = tunedFavorite,
        accentPluginClap = tunedClap,
        accentPluginAap = tunedAap,
        accentLanBridge = tunedLan,
        accentNeural = tunedNeural,
        accentSynth = tunedSynth,
        accentFx = tunedFx,
        surfaceOverlay = tunedOverlay,
        glassOpacity = glass,
        paneGlassOpacity = paneOpacity,
        paneGlassBlurDp = paneBlur,
        cornerRadiusScale = radius,
        surfaceContrast = contrast,
        bgFloating = tunedFloating,
        glassBorder = tunedSubtle,
        glassSheenStrength = sheenStrength,
        glassGlowIntensity = glow
    )
}

private fun buildMonetDarkPalette(
    monet: ColorScheme?,
    fallbackPrimary: Color,
    fallbackSecondary: Color
): StudioPalette {
    if (monet == null) {
        // Morandi-calibrated soft indigo-graphite fallback on Android < 12
        return StudioPalette(
            isLight = false,
            bgDeepest = Color(0xFF12141A),
            bgCanvas = Color(0xFF171A21),
            bgCanvasAlt = Color(0xFF1C2029),
            bgPanel = Color(0xFF1E222C),
            bgElevated = Color(0xFF252A36),
            bgSurface = Color(0xFF2D3342),
            bgSurfaceHover = Color(0xFF373E4F),
            borderHairline = Color(0x16B8C4E0),
            borderSubtle = Color(0x24B8C4E0),
            borderActive = Color(0x40B8C4E0),
            gridBarLine = Color(0xFF333A4A),
            gridBeatLine = Color(0xFF222733),
            gridSubLine = Color(0xFF1C202A),
            textPrimary = Color(0xFFF3F5FA),
            textSecondary = Color(0xFF9AA3B5),
            textMuted = Color(0xFF697285),
            accentPrimary = fallbackPrimary,
            accentSecondary = fallbackSecondary,
            onAccent = computeContrastingOnAccent(fallbackPrimary),
            accentAmber = Color(0xFFD9A85B),
            accentPlay = Color(0xFF69B592),
            accentArm = Color(0xFFD96B75),
            accentSolo = Color(0xFF7DA9D8),
            playheadLine = fallbackPrimary,
            isMonetActive = false
        )
    }

    val bgDeepest = lerp(Color(0xFF101114), monet.background, 0.72f)
    val bgCanvas = lerp(Color(0xFF16171B), monet.surface, 0.76f)
    val bgCanvasAlt = lerp(bgCanvas, monet.surfaceContainerLow, 0.70f)
    val bgPanel = lerp(Color(0xFF1C1E23), monet.surfaceContainer, 0.80f)
    val bgElevated = lerp(Color(0xFF23252C), monet.surfaceContainerHigh, 0.82f)
    val bgSurface = lerp(Color(0xFF2B2E36), monet.surfaceContainerHighest, 0.78f)
    val bgSurfaceHover = lerp(bgSurface, monet.surfaceVariant, 0.50f)
    val accentPrimary = monet.primary
    val accentSecondary = lerp(monet.secondary, monet.tertiary, 0.30f)

    return StudioPalette(
        isLight = false,
        bgDeepest = bgDeepest,
        bgCanvas = bgCanvas,
        bgCanvasAlt = bgCanvasAlt,
        bgPanel = bgPanel,
        bgElevated = bgElevated,
        bgSurface = bgSurface,
        bgSurfaceHover = bgSurfaceHover,
        borderHairline = monet.outline.copy(alpha = 0.14f),
        borderSubtle = monet.outline.copy(alpha = 0.24f),
        borderActive = accentPrimary.copy(alpha = 0.44f),
        gridBarLine = lerp(bgCanvas, monet.outline, 0.34f),
        gridBeatLine = lerp(bgCanvas, monet.outline, 0.18f),
        gridSubLine = lerp(bgCanvas, monet.outline, 0.09f),
        textPrimary = lerp(Color(0xFFF5F5F8), monet.onSurface, 0.75f),
        textSecondary = lerp(Color(0xFF9C9DA6), monet.onSurfaceVariant, 0.75f),
        textMuted = lerp(Color(0xFF6B6D76), monet.outline, 0.70f),
        accentPrimary = accentPrimary,
        accentSecondary = accentSecondary,
        onAccent = computeContrastingOnAccent(accentPrimary),
        accentAmber = lerp(Color(0xFFD9A85B), monet.tertiary, 0.24f),
        accentPlay = Color(0xFF69B592),
        accentArm = Color(0xFFD96B75),
        accentSolo = lerp(Color(0xFF7DA9D8), monet.secondary, 0.30f),
        playheadLine = accentPrimary,
        accentVocal = lerp(Color(0xFFD684A2), monet.tertiary, 0.24f),
        accentFavorite = lerp(Color(0xFFE5B567), monet.tertiary, 0.16f),
        accentPluginClap = lerp(Color(0xFF69A8C4), monet.secondary, 0.22f),
        accentPluginAap = lerp(Color(0xFF8C9BD6), monet.primary, 0.20f),
        accentLanBridge = lerp(Color(0xFFDCA05C), monet.tertiary, 0.18f),
        accentNeural = lerp(Color(0xFFA892DC), monet.tertiary, 0.28f),
        accentSynth = lerp(Color(0xFF68B6AB), monet.secondary, 0.20f),
        accentFx = lerp(Color(0xFF7FA2D4), monet.primary, 0.22f),
        isMonetActive = true
    )
}

private fun buildMonetLightPalette(
    monet: ColorScheme?,
    fallbackPrimary: Color,
    fallbackSecondary: Color
): StudioPalette {
    if (monet == null) {
        // Morandi-calibrated soft mist-lavender fallback on Android < 12
        return StudioPalette(
            isLight = true,
            bgDeepest = Color(0xFFE3E6EE),
            bgCanvas = Color(0xFFEBEEF5),
            bgCanvasAlt = Color(0xFFE2E6F0),
            bgPanel = Color(0xFFF6F8FC),
            bgElevated = Color(0xFFFFFFFF),
            bgSurface = Color(0xFFE8ECF4),
            bgSurfaceHover = Color(0xFFDCE2EE),
            borderHairline = Color(0x142A3248),
            borderSubtle = Color(0x1F2A3248),
            borderActive = Color(0x362A3248),
            gridBarLine = Color(0xFFC5CCD9),
            gridBeatLine = Color(0xFFD9DFE9),
            gridSubLine = Color(0xFFE4E8F0),
            textPrimary = Color(0xFF21242C),
            textSecondary = Color(0xFF5D6373),
            textMuted = Color(0xFF8A91A3),
            accentPrimary = fallbackPrimary,
            accentSecondary = fallbackSecondary,
            onAccent = computeContrastingOnAccent(fallbackPrimary),
            accentAmber = Color(0xFFC88B32),
            accentPlay = Color(0xFF459672),
            accentArm = Color(0xFFD0525E),
            accentSolo = Color(0xFF5684B8),
            playheadLine = fallbackPrimary,
            isMonetActive = false
        )
    }

    val bgDeepest = lerp(Color(0xFFE3E4EA), monet.surfaceContainerHigh, 0.78f)
    val bgCanvas = lerp(Color(0xFFECEEF3), monet.surfaceContainerLow, 0.80f)
    val bgCanvasAlt = lerp(bgCanvas, monet.surfaceContainer, 0.65f)
    val bgPanel = lerp(Color(0xFFF8F8FB), monet.surface, 0.82f)
    val bgElevated = lerp(Color(0xFFFFFFFF), monet.background, 0.55f)
    val bgSurface = lerp(Color(0xFFEAEBF0), monet.surfaceVariant, 0.65f)
    val bgSurfaceHover = lerp(bgSurface, monet.secondaryContainer, 0.45f)
    val accentPrimary = monet.primary
    val accentSecondary = lerp(monet.secondary, monet.tertiary, 0.28f)

    return StudioPalette(
        isLight = true,
        bgDeepest = bgDeepest,
        bgCanvas = bgCanvas,
        bgCanvasAlt = bgCanvasAlt,
        bgPanel = bgPanel,
        bgElevated = bgElevated,
        bgSurface = bgSurface,
        bgSurfaceHover = bgSurfaceHover,
        borderHairline = monet.outline.copy(alpha = 0.14f),
        borderSubtle = monet.outline.copy(alpha = 0.24f),
        borderActive = accentPrimary.copy(alpha = 0.42f),
        gridBarLine = lerp(bgCanvas, monet.outline, 0.32f),
        gridBeatLine = lerp(bgCanvas, monet.outline, 0.16f),
        gridSubLine = lerp(bgCanvas, monet.outline, 0.08f),
        textPrimary = lerp(Color(0xFF222327), monet.onSurface, 0.75f),
        textSecondary = lerp(Color(0xFF5E6068), monet.onSurfaceVariant, 0.75f),
        textMuted = lerp(Color(0xFF8C8F98), monet.outline, 0.70f),
        accentPrimary = accentPrimary,
        accentSecondary = accentSecondary,
        onAccent = computeContrastingOnAccent(accentPrimary),
        accentAmber = lerp(Color(0xFFC88B32), monet.tertiary, 0.22f),
        accentPlay = Color(0xFF459672),
        accentArm = Color(0xFFD0525E),
        accentSolo = lerp(Color(0xFF5684B8), monet.secondary, 0.28f),
        playheadLine = accentPrimary,
        accentVocal = lerp(Color(0xFFB85678), monet.tertiary, 0.22f),
        accentFavorite = lerp(Color(0xFFC48B28), monet.tertiary, 0.16f),
        accentPluginClap = lerp(Color(0xFF3E7E9C), monet.secondary, 0.22f),
        accentPluginAap = lerp(Color(0xFF5A6CB0), monet.primary, 0.20f),
        accentLanBridge = lerp(Color(0xFFB87930), monet.tertiary, 0.18f),
        accentNeural = lerp(Color(0xFF745EB0), monet.tertiary, 0.26f),
        accentSynth = lerp(Color(0xFF3A8B80), monet.secondary, 0.20f),
        accentFx = lerp(Color(0xFF4C72AA), monet.primary, 0.22f),
        isMonetActive = true
    )
}

fun buildStudioPalette(
    skin: SurfaceSkin,
    accent: AccentPreset,
    useDynamicMonetColor: Boolean = false,
    customAccentColorHex: Long? = null,
    glassOpacity: Float = 0.88f,
    cornerRadiusScale: Float = 1.0f,
    surfaceContrast: Float = 1.0f,
    monetDarkScheme: ColorScheme? = null,
    monetLightScheme: ColorScheme? = null,
    surfaceTintHue: Float = -1f,
    surfaceTintStrength: Float = 0.0f,
    surfaceWarmth: Float = 0.0f,
    surfaceBrightness: Float = 0.0f,
    accentSaturation: Float = 1.0f,
    customSecondaryAccentHex: Long? = null,
    paneGlassOpacity: Float = 0.84f,
    paneGlassBlurDp: Float = 16f,
    glassGlowIntensity: Float = 0.38f
): StudioPalette {
    val presetPrimary = Color(accent.primaryHex)
    val presetSecondary = Color(accent.secondaryHex)

    val base = when (skin) {
        SurfaceSkin.MORANDI_DARK -> StudioPalette(
            isLight = false,
            bgDeepest = Color(0xFF141416),      // ReveriePaint deep graphite backdrop
            bgCanvas = Color(0xFF19191C),       // Calm neutral studio workspace
            bgCanvasAlt = Color(0xFF1D1D21),
            bgPanel = Color(0xFF1E1E22),        // iPadOS / ReveriePaint sleek graphite panel
            bgElevated = Color(0xFF25252A),     // Elevated floating island / popover
            bgSurface = Color(0xFF2C2C32),      // Raised control & slider track
            bgSurfaceHover = Color(0xFF36363E),
            borderHairline = Color.White.copy(alpha = 0.055f),
            borderSubtle = Color.White.copy(alpha = 0.095f),
            borderActive = Color.White.copy(alpha = 0.20f),
            gridBarLine = Color(0xFF35353C),
            gridBeatLine = Color(0xFF24242A),
            gridSubLine = Color(0xFF1E1E23),
            textPrimary = Color(0xFFF5F5F7),    // Crisp Apple off-white
            textSecondary = Color(0xFF98989D),  // Neutral silver secondary
            textMuted = Color(0xFF68686E),
            accentPrimary = presetPrimary,
            accentSecondary = presetSecondary,
            onAccent = computeContrastingOnAccent(presetPrimary),
            accentAmber = Color(0xFFD9A85B),    // Muted Morandi amber
            accentPlay = Color(0xFF69B592),     // Calm studio sage-emerald
            accentArm = Color(0xFFD96B75),      // Refined coral-rose red
            accentSolo = Color(0xFF7DA9D8),     // Mist sky blue
            playheadLine = presetPrimary
        )

        SurfaceSkin.MORANDI_LIGHT -> StudioPalette(
            isLight = true,
            bgDeepest = Color(0xFFE5E5EA),      // Soft grouped recess
            bgCanvas = Color(0xFFECECF1),       // Clean light studio workspace
            bgCanvasAlt = Color(0xFFE4E4EA),
            bgPanel = Color(0xFFF7F7F9),        // ReveriePaint warm off-white panel
            bgElevated = Color(0xFFFFFFFF),     // Crisp floating glass card
            bgSurface = Color(0xFFEAEAEF),      // Raised pill control
            bgSurfaceHover = Color(0xFFDCDCE4),
            borderHairline = Color.Black.copy(alpha = 0.06f),
            borderSubtle = Color.Black.copy(alpha = 0.09f),
            borderActive = Color.Black.copy(alpha = 0.18f),
            gridBarLine = Color(0xFFC8C8D2),
            gridBeatLine = Color(0xFFDDDDE5),
            gridSubLine = Color(0xFFE6E6EC),
            textPrimary = Color(0xFF242426),    // Deep warm graphite text
            textSecondary = Color(0xFF636368),
            textMuted = Color(0xFF8E8E95),
            accentPrimary = presetPrimary,
            accentSecondary = presetSecondary,
            onAccent = computeContrastingOnAccent(presetPrimary),
            accentAmber = Color(0xFFC88B32),
            accentPlay = Color(0xFF459672),
            accentArm = Color(0xFFD0525E),
            accentSolo = Color(0xFF5684B8),
            playheadLine = presetPrimary
        )

        SurfaceSkin.MONET_DARK -> buildMonetDarkPalette(
            monet = monetDarkScheme,
            fallbackPrimary = presetPrimary,
            fallbackSecondary = presetSecondary
        )

        SurfaceSkin.MONET_LIGHT -> buildMonetLightPalette(
            monet = monetLightScheme,
            fallbackPrimary = presetPrimary,
            fallbackSecondary = presetSecondary
        )

        SurfaceSkin.MIDNIGHT_OBSIDIAN -> StudioPalette(
            isLight = false,
            bgDeepest = Color(0xFF070709),
            bgCanvas = Color(0xFF0D0D10),
            bgCanvasAlt = Color(0xFF121216),
            bgPanel = Color(0xFF141418),
            bgElevated = Color(0xFF1B1B21),
            bgSurface = Color(0xFF23232B),
            bgSurfaceHover = Color(0xFF2E2E38),
            borderHairline = Color.White.copy(alpha = 0.05f),
            borderSubtle = Color.White.copy(alpha = 0.10f),
            borderActive = Color.White.copy(alpha = 0.22f),
            gridBarLine = Color(0xFF2A2A34),
            gridBeatLine = Color(0xFF191920),
            gridSubLine = Color(0xFF121218),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFF9498A6),
            textMuted = Color(0xFF5F6370),
            accentPrimary = presetPrimary,
            accentSecondary = presetSecondary,
            onAccent = computeContrastingOnAccent(presetPrimary),
            accentAmber = Color(0xFFE2A84B),
            accentPlay = Color(0xFF52BD8E),
            accentArm = Color(0xFFE25D6D),
            accentSolo = Color(0xFF6DA6E2),
            playheadLine = presetPrimary
        )

        SurfaceSkin.WARM_ANALOG -> StudioPalette(
            isLight = false,
            bgDeepest = Color(0xFF141210),
            bgCanvas = Color(0xFF1B1816),
            bgCanvasAlt = Color(0xFF211D1A),
            bgPanel = Color(0xFF231F1C),
            bgElevated = Color(0xFF2C2723),
            bgSurface = Color(0xFF352F2A),
            bgSurfaceHover = Color(0xFF423B35),
            borderHairline = Color(0x16FDE68A),
            borderSubtle = Color(0x22FDE68A),
            borderActive = Color(0x3CFDE68A),
            gridBarLine = Color(0xFF453D36),
            gridBeatLine = Color(0xFF2D2722),
            gridSubLine = Color(0xFF221E1A),
            textPrimary = Color(0xFFF5EFE6),
            textSecondary = Color(0xFFB5A99D),
            textMuted = Color(0xFF7D7267),
            accentPrimary = presetPrimary,
            accentSecondary = presetSecondary,
            onAccent = computeContrastingOnAccent(presetPrimary),
            accentAmber = Color(0xFFE5A54B),
            accentPlay = Color(0xFF6CB98B),
            accentArm = Color(0xFFDE666B),
            accentSolo = Color(0xFF7EA9D1),
            playheadLine = presetPrimary
        )

        SurfaceSkin.WARM_PAPER -> StudioPalette(
            isLight = true,
            bgDeepest = Color(0xFFE6DFD3),      // Warm linen atelier recess
            bgCanvas = Color(0xFFEEE8DC),       // Soft archival paper canvas
            bgCanvasAlt = Color(0xFFE7E0D3),
            bgPanel = Color(0xFFF8F4EC),        // Cream studio paper panel
            bgElevated = Color(0xFFFFFDF8),     // Crisp warm ivory sheet
            bgSurface = Color(0xFFEBE4D7),      // Tactile parchment control well
            bgSurfaceHover = Color(0xFFDFD6C6),
            borderHairline = Color(0x143D3022),
            borderSubtle = Color(0x203D3022),
            borderActive = Color(0x3A3D3022),
            gridBarLine = Color(0xFFCBC1B1),
            gridBeatLine = Color(0xFFDDD5C7),
            gridSubLine = Color(0xFFE7E0D4),
            textPrimary = Color(0xFF2B251F),    // Deep espresso ink
            textSecondary = Color(0xFF6B6054),
            textMuted = Color(0xFF968A7C),
            accentPrimary = presetPrimary,
            accentSecondary = presetSecondary,
            onAccent = computeContrastingOnAccent(presetPrimary),
            accentAmber = Color(0xFFC6842B),
            accentPlay = Color(0xFF478F6B),
            accentArm = Color(0xFFC9515A),
            accentSolo = Color(0xFF5681B0),
            playheadLine = presetPrimary
        )
    }

    // Accent-sync mode: blend Android 12+ Monet wallpaper primary/secondary onto any chosen skin
    val monetAccentScheme = if (base.isLight) monetLightScheme else monetDarkScheme
    val withMonetSync = if (
        useDynamicMonetColor &&
        monetAccentScheme != null &&
        skin != SurfaceSkin.MONET_DARK &&
        skin != SurfaceSkin.MONET_LIGHT
    ) {
        val syncedPrimary = lerp(base.accentPrimary, monetAccentScheme.primary, 0.88f)
        val syncedSecondary = lerp(base.accentSecondary, monetAccentScheme.secondary, 0.85f)
        base.copy(
            bgPanel = lerp(base.bgPanel, monetAccentScheme.surfaceContainer, 0.06f),
            bgElevated = lerp(base.bgElevated, monetAccentScheme.surfaceContainerHigh, 0.06f),
            accentPrimary = syncedPrimary,
            accentSecondary = syncedSecondary,
            onAccent = computeContrastingOnAccent(syncedPrimary),
            playheadLine = syncedPrimary,
            isMonetActive = true
        )
    } else {
        base
    }

    // Custom accent override (computes a harmonious secondary accent & contrasting onAccent)
    val withCustomAccent = if (customAccentColorHex != null) {
        val customPrimary = Color(customAccentColorHex)
        val customSecondary = deriveHarmoniousSecondaryAccent(customPrimary, withMonetSync.isLight)
        withMonetSync.copy(
            accentPrimary = customPrimary,
            accentSecondary = customSecondary,
            onAccent = computeContrastingOnAccent(customPrimary),
            playheadLine = customPrimary
        )
    } else {
        withMonetSync
    }

    // Optional explicit secondary accent override
    val withCustomSecondary = if (customSecondaryAccentHex != null) {
        withCustomAccent.copy(accentSecondary = Color(customSecondaryAccentHex))
    } else {
        withCustomAccent
    }

    return applySurfaceTuning(
        base = withCustomSecondary,
        glassOpacity = glassOpacity,
        cornerRadiusScale = cornerRadiusScale,
        surfaceContrast = surfaceContrast,
        surfaceTintHue = surfaceTintHue,
        surfaceTintStrength = surfaceTintStrength,
        surfaceWarmth = surfaceWarmth,
        surfaceBrightness = surfaceBrightness,
        accentSaturation = accentSaturation,
        paneGlassOpacity = paneGlassOpacity,
        paneGlassBlurDp = paneGlassBlurDp,
        glassGlowIntensity = glassGlowIntensity
    )
}

val LocalStudioPalette = compositionLocalOf {
    buildStudioPalette(SurfaceSkin.MORANDI_DARK, AccentPreset.MORANDI_BLUE)
}

@Composable
fun IridesStudioTheme(
    settings: DawSettingsModel,
    content: @Composable () -> Unit
) {
    IridesStudioTheme(
        surfaceSkin = settings.surfaceSkin,
        accentPreset = settings.accentPreset,
        useDynamicMonetColor = settings.useDynamicMonetColor,
        customAccentColorHex = settings.customAccentColorHex,
        glassOpacity = settings.glassOpacity,
        paneGlassOpacity = settings.paneGlassOpacity,
        paneGlassBlurDp = settings.paneGlassBlurDp,
        glassGlowIntensity = settings.glassGlowIntensity,
        cornerRadiusScale = settings.cornerRadiusScale,
        surfaceContrast = settings.surfaceContrast,
        uiScale = settings.uiScale,
        uiButtonScale = settings.uiButtonScale,
        uiSpacingScale = settings.uiSpacingScale,
        surfaceTintHue = settings.surfaceTintHue,
        surfaceTintStrength = settings.surfaceTintStrength,
        surfaceWarmth = settings.surfaceWarmth,
        surfaceBrightness = settings.surfaceBrightness,
        accentSaturation = settings.accentSaturation,
        customSecondaryAccentHex = settings.customSecondaryAccentHex,
        content = content
    )
}

@Composable
fun IridesStudioTheme(
    surfaceSkin: SurfaceSkin = SurfaceSkin.MORANDI_DARK,
    accentPreset: AccentPreset = AccentPreset.MORANDI_BLUE,
    useDynamicMonetColor: Boolean = false,
    customAccentColorHex: Long? = null,
    glassOpacity: Float = 0.88f,
    cornerRadiusScale: Float = 1.0f,
    surfaceContrast: Float = 1.0f,
    uiScale: Float = 1.0f,
    uiButtonScale: Float = 1.0f,
    uiSpacingScale: Float = 1.0f,
    surfaceTintHue: Float = -1f,
    surfaceTintStrength: Float = 0.0f,
    surfaceWarmth: Float = 0.0f,
    surfaceBrightness: Float = 0.0f,
    accentSaturation: Float = 1.0f,
    customSecondaryAccentHex: Long? = null,
    paneGlassOpacity: Float = 0.84f,
    paneGlassBlurDp: Float = 16f,
    glassGlowIntensity: Float = 0.38f,
    content: @Composable () -> Unit
) {
    // Capture the platform (unscaled) density at the theme root so floating overlays can rebuild
    // exactly `base * uiScale` instead of compounding the studio body's already scaled density.
    val baseUiDensity = LocalDensity.current
    val wantsMonet = useDynamicMonetColor ||
        surfaceSkin == SurfaceSkin.MONET_DARK ||
        surfaceSkin == SurfaceSkin.MONET_LIGHT
    val monetDark = if (wantsMonet) rememberMonetColorScheme(isLight = false) else null
    val monetLight = if (wantsMonet) rememberMonetColorScheme(isLight = true) else null

    val palette = remember(
        surfaceSkin,
        accentPreset,
        useDynamicMonetColor,
        customAccentColorHex,
        glassOpacity,
        paneGlassOpacity,
        paneGlassBlurDp,
        glassGlowIntensity,
        cornerRadiusScale,
        surfaceContrast,
        monetDark,
        monetLight,
        surfaceTintHue,
        surfaceTintStrength,
        surfaceWarmth,
        surfaceBrightness,
        accentSaturation,
        customSecondaryAccentHex
    ) {
        buildStudioPalette(
            skin = surfaceSkin,
            accent = accentPreset,
            useDynamicMonetColor = useDynamicMonetColor,
            customAccentColorHex = customAccentColorHex,
            glassOpacity = glassOpacity,
            cornerRadiusScale = cornerRadiusScale,
            surfaceContrast = surfaceContrast,
            monetDarkScheme = monetDark,
            monetLightScheme = monetLight,
            surfaceTintHue = surfaceTintHue,
            surfaceTintStrength = surfaceTintStrength,
            surfaceWarmth = surfaceWarmth,
            surfaceBrightness = surfaceBrightness,
            accentSaturation = accentSaturation,
            customSecondaryAccentHex = customSecondaryAccentHex,
            paneGlassOpacity = paneGlassOpacity,
            paneGlassBlurDp = paneGlassBlurDp,
            glassGlowIntensity = glassGlowIntensity
        )
    }

    val scheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentSecondary,
            onSecondary = computeContrastingOnAccent(palette.accentSecondary),
            tertiary = palette.accentNeural,
            onTertiary = computeContrastingOnAccent(palette.accentNeural),
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgPanel,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgSurface,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.bgDeepest,
            surfaceContainerLow = palette.bgCanvasAlt,
            surfaceContainer = palette.bgPanel,
            surfaceContainerHigh = palette.bgElevated,
            surfaceContainerHighest = palette.bgSurfaceHover,
            outline = palette.borderActive,
            outlineVariant = palette.borderHairline,
            error = palette.accentArm,
            onError = computeContrastingOnAccent(palette.accentArm)
        )
    } else {
        darkColorScheme(
            primary = palette.accentPrimary,
            onPrimary = palette.onAccent,
            secondary = palette.accentSecondary,
            onSecondary = computeContrastingOnAccent(palette.accentSecondary),
            tertiary = palette.accentNeural,
            onTertiary = computeContrastingOnAccent(palette.accentNeural),
            background = palette.bgCanvas,
            onBackground = palette.textPrimary,
            surface = palette.bgPanel,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.bgSurface,
            onSurfaceVariant = palette.textSecondary,
            surfaceContainerLowest = palette.bgDeepest,
            surfaceContainerLow = palette.bgCanvasAlt,
            surfaceContainer = palette.bgPanel,
            surfaceContainerHigh = palette.bgElevated,
            surfaceContainerHighest = palette.bgSurfaceHover,
            outline = palette.borderActive,
            outlineVariant = palette.borderHairline,
            error = palette.accentArm,
            onError = computeContrastingOnAccent(palette.accentArm)
        )
    }
    val shapes = remember(palette.cornerRadiusScale) {
        Shapes(
            extraSmall = palette.roundedShape(4.dp),
            small = palette.roundedShape(8.dp),
            medium = palette.roundedShape(12.dp),
            large = palette.roundedShape(16.dp),
            extraLarge = palette.roundedShape(24.dp)
        )
    }
    CompositionLocalProvider(
        LocalStudioPalette provides palette,
        LocalBaseUiDensity provides baseUiDensity,
        LocalUiScale provides uiScale.coerceIn(0.60f, 1.25f),
        LocalUiButtonScale provides uiButtonScale.coerceIn(0.70f, 1.20f),
        LocalUiSpacingScale provides uiSpacingScale.coerceIn(0.60f, 1.20f)
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = shapes,
            content = content
        )
    }
}
