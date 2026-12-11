package com.irideswave.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp

/**
 * Global studio UI zoom factor, live from `DawSettingsModel.uiScale` (0.60..1.25).
 *
 * The studio body already multiplies [LocalDensity] by this factor, but `Popup` / `Dialog`
 * windows compose against their own window density, so every floating overlay reads this local
 * and rebuilds its density from [LocalBaseUiDensity] (see [scaledUiDensity] / [ScaledUiOverlay]).
 */
val LocalUiScale = compositionLocalOf { 1.0f }

/** Button size coefficient, live from `DawSettingsModel.uiButtonScale` (0.70..1.20). */
val LocalUiButtonScale = compositionLocalOf { 1.0f }

/** Spacing / padding coefficient, live from `DawSettingsModel.uiSpacingScale` (0.60..1.20). */
val LocalUiSpacingScale = compositionLocalOf { 1.0f }

/**
 * Unscaled (platform) density captured once at the theme root, *before* the studio body applies its
 * own `uiScale`-multiplied [LocalDensity]. Overlay roots use it so re-applying the scale gives
 * `base * uiScale` exactly once, even when a floating window happens to inherit an already scaled
 * density from its parent composition.
 */
val LocalBaseUiDensity = compositionLocalOf<Density?> { null }

private const val UiScaleMin = 0.60f
private const val UiScaleMax = 1.25f
private const val UiButtonScaleMin = 0.70f
private const val UiButtonScaleMax = 1.20f
private const val UiSpacingScaleMin = 0.60f
private const val UiSpacingScaleMax = 1.20f

/**
 * Builds a [Density] that is [LocalDensity] (or the theme's unscaled base density when available)
 * multiplied by [scale], keeping the platform font scale untouched.
 */
@Composable
fun scaledUiDensity(scale: Float = LocalUiScale.current): Density {
    val base = LocalBaseUiDensity.current ?: LocalDensity.current
    val clamped = scale.coerceIn(UiScaleMin, UiScaleMax)
    return Density(base.density * clamped, base.fontScale)
}

/**
 * Root wrapper for floating overlay bodies (`Popup`, `Dialog`, dropdown menus, anchored popovers
 * and full-screen in-composition overlays). Re-provides [LocalDensity] scaled by the user's global
 * UI zoom so the overlay follows the same `uiScale` as the studio body instead of the raw window
 * density. dp constants inside the overlay keep working — they simply scale with the density.
 */
@Composable
fun ScaledUiOverlay(
    scale: Float = LocalUiScale.current,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalDensity provides scaledUiDensity(scale)) {
        content()
    }
}

/** Scales a button size / icon size by the user's button coefficient (identity at `1.0f`). */
@Composable
fun uiButton(size: Dp): Dp = size * LocalUiButtonScale.current.coerceIn(UiButtonScaleMin, UiButtonScaleMax)

/** Scales a spacing / padding by the user's spacing coefficient (identity at `1.0f`). */
@Composable
fun uiSpacing(size: Dp): Dp = size * LocalUiSpacingScale.current.coerceIn(UiSpacingScaleMin, UiSpacingScaleMax)
