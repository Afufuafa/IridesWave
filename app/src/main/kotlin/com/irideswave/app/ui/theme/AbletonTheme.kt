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

/**
 * ReveriePaint-inspired Morandi Liquid-Glass Studio Design Tokens.
 * Supports 7 studio skins, Android 12+ Material You Monet dynamic wallpaper color,
 * custom accent colors, liquid-glass opacity, corner roundness scaling, and surface contrast.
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
    val glassOpacity: Float = 0.88f,
    val cornerRadiusScale: Float = 1.0f,
    val surfaceContrast: Float = 1.0f,
    val bgFloating: Color = bgElevated.copy(alpha = glassOpacity),
    val glassBorder: Color = borderSubtle,
    val isMonetActive: Boolean = false
)

/**
 * Scales a base corner radius by the user's configured [StudioPalette.cornerRadiusScale].
 */
fun StudioPalette.scaledRadius(baseDp: Dp): Dp =
    (baseDp.value * cornerRadiusScale.coerceIn(0.40f, 1.40f)).dp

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
 * Computes a contrast-adjusted specular highlight alpha for directional glass rims.
 */
fun StudioPalette.glassBorderHighlightAlpha(): Float {
    val base = if (isLight) 0.72f else 0.22f
    return (base * surfaceContrast.coerceIn(0.80f, 1.25f)).coerceIn(0.08f, 0.96f)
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

private fun computeContrastingOnAccent(accent: Color): Color =
    if (accent.luminance() > 0.48f) Color(0xFF14161D) else Color(0xFFFDFDFF)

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
    contrast: Float
): Color {
    val delta = contrast - 1.0f
    if (kotlin.math.abs(delta) < 0.005f) return color
    return if (delta > 0f) {
        // Increase separation away from canvas backdrop
        val target = if (isLight) Color.White else Color(0xFF454754)
        lerp(color, target, (delta * 0.28f).coerceIn(0f, 0.14f))
    } else {
        // Soften contrast slightly toward canvas backdrop
        lerp(color, anchor, (-delta * 0.45f).coerceIn(0f, 0.16f))
    }
}

private fun applySurfaceTuning(
    base: StudioPalette,
    glassOpacity: Float,
    cornerRadiusScale: Float,
    surfaceContrast: Float
): StudioPalette {
    val glass = glassOpacity.coerceIn(0.55f, 1.0f)
    val radius = cornerRadiusScale.coerceIn(0.40f, 1.40f)
    val contrast = surfaceContrast.coerceIn(0.80f, 1.25f)

    val borderMul = if (contrast >= 1.0f) {
        1.0f + (contrast - 1.0f) * 2.2f
    } else {
        (1.0f - (1.0f - contrast) * 1.8f).coerceAtLeast(0.42f)
    }

    val glassNorm = ((glass - 0.55f) / 0.45f).coerceIn(0f, 1f)
    val panelAlpha = (0.82f + glassNorm * 0.18f).coerceIn(0.82f, 1.0f)
    val surfaceAlpha = (0.78f + glassNorm * 0.22f).coerceIn(0.78f, 1.0f)

    val tunedPanel = adjustTonalSeparation(base.bgPanel, base.bgCanvas, base.isLight, contrast)
        .copy(alpha = panelAlpha)
    val tunedElevated = adjustTonalSeparation(base.bgElevated, base.bgCanvas, base.isLight, contrast)
    val tunedSurface = adjustTonalSeparation(base.bgSurface, base.bgCanvas, base.isLight, contrast)
        .copy(alpha = surfaceAlpha)
    val tunedSurfaceHover = adjustTonalSeparation(base.bgSurfaceHover, base.bgCanvas, base.isLight, contrast)
    val tunedFloating = tunedElevated.copy(alpha = glass)

    val tunedHairline = base.borderHairline.copy(
        alpha = (base.borderHairline.alpha * borderMul).coerceIn(0.02f, 0.50f)
    )
    val tunedSubtle = base.borderSubtle.copy(
        alpha = (base.borderSubtle.alpha * borderMul).coerceIn(0.04f, 0.65f)
    )
    val tunedActive = base.borderActive.copy(
        alpha = (base.borderActive.alpha * borderMul).coerceIn(0.10f, 0.85f)
    )

    return base.copy(
        bgPanel = tunedPanel,
        bgElevated = tunedElevated,
        bgSurface = tunedSurface,
        bgSurfaceHover = tunedSurfaceHover,
        borderHairline = tunedHairline,
        borderSubtle = tunedSubtle,
        borderActive = tunedActive,
        glassOpacity = glass,
        cornerRadiusScale = radius,
        surfaceContrast = contrast,
        bgFloating = tunedFloating,
        glassBorder = tunedSubtle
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
        onAccent = monet.onPrimary,
        accentAmber = lerp(Color(0xFFD9A85B), monet.tertiary, 0.24f),
        accentPlay = Color(0xFF69B592),
        accentArm = Color(0xFFD96B75),
        accentSolo = lerp(Color(0xFF7DA9D8), monet.secondary, 0.30f),
        playheadLine = accentPrimary,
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
        onAccent = monet.onPrimary,
        accentAmber = lerp(Color(0xFFC88B32), monet.tertiary, 0.22f),
        accentPlay = Color(0xFF459672),
        accentArm = Color(0xFFD0525E),
        accentSolo = lerp(Color(0xFF5684B8), monet.secondary, 0.28f),
        playheadLine = accentPrimary,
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
    monetLightScheme: ColorScheme? = null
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
            onAccent = Color(0xFF14161D),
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
            onAccent = Color.White,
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
            onAccent = Color(0xFF0B0D12),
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
            onAccent = Color(0xFF161311),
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
            onAccent = Color(0xFFFFFCF7),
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

    return applySurfaceTuning(
        base = withCustomAccent,
        glassOpacity = glassOpacity,
        cornerRadiusScale = cornerRadiusScale,
        surfaceContrast = surfaceContrast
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
        cornerRadiusScale = settings.cornerRadiusScale,
        surfaceContrast = settings.surfaceContrast,
        uiScale = settings.uiScale,
        uiButtonScale = settings.uiButtonScale,
        uiSpacingScale = settings.uiSpacingScale,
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
        cornerRadiusScale,
        surfaceContrast,
        monetDark,
        monetLight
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
            monetLightScheme = monetLight
        )
    }

    val scheme = if (palette.isLight) {
        lightColorScheme(
            primary = palette.accentPrimary,
            secondary = palette.accentSecondary,
            background = palette.bgCanvas,
            surface = palette.bgPanel,
            surfaceVariant = palette.bgSurface,
            onPrimary = palette.onAccent,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
        )
    } else {
        darkColorScheme(
            primary = palette.accentPrimary,
            secondary = palette.accentSecondary,
            background = palette.bgCanvas,
            surface = palette.bgPanel,
            surfaceVariant = palette.bgSurface,
            onPrimary = palette.onAccent,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary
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
