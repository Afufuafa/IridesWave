package com.irideswave.app.ui.theme

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewParent
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.setOutline
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.max
import kotlin.math.min

/**
 * Shared backdrop capture handle backing real-time optical Liquid Glass surfaces.
 *
 * SAFETY INVARIANT: A composable that renders glass using [state] must NEVER live
 * inside the subtree decorated with `Modifier.captureStudioBackdrop(state)`.
 * Keep strict Layer 0 (recorded leaf or content tree) -> Layer 1 (sibling glass overlays).
 */
@Stable
class StudioBackdropState(
    val graphicsLayer: GraphicsLayer
) {
    /** Top-left origin of the captured region in root coordinates (updated in layout phase). */
    var originInRoot: Offset by mutableStateOf(Offset.Zero)

    /** Pixel dimensions of the captured region (updated in layout phase). */
    var contentSize: IntSize by mutableStateOf(IntSize.Zero)

    /** True once [graphicsLayer] has recorded at least one valid frame. */
    @Volatile
    var recorded: Boolean = false

    /**
     * Checks whether the captured backdrop overlaps a consumer box in root coordinates.
     * Prevents sampling clamped edge pixels when a floating bar sits outside a sibling capture box.
     */
    fun overlapsRootBounds(origin: Offset, size: IntSize): Boolean {
        if (!recorded || contentSize.width < 2 || contentSize.height < 2) return false
        if (size.width < 2 || size.height < 2) return false
        val bLeft = originInRoot.x
        val bTop = originInRoot.y
        val bRight = bLeft + contentSize.width.toFloat()
        val bBottom = bTop + contentSize.height.toFloat()
        val left = origin.x
        val top = origin.y
        val right = left + size.width.toFloat()
        val bottom = top + size.height.toFloat()
        return right > bLeft + 1f && left < bRight - 1f && bottom > bTop + 1f && top < bBottom - 1f
    }
}

/**
 * Ambient light-field backdrop captured from a leaf background layer behind all panels.
 * Safe for every docked pane, default workspace pane, and floating bar to sample.
 */
val LocalStudioAmbientBackdrop = compositionLocalOf<StudioBackdropState?> { null }

/**
 * Live workspace content backdrop captured from the main Arrangement/Mixer/Dock container.
 * MUST only be provided to siblings strictly outside that captured container
 * (e.g., floating drawers, HUD pills, overlays) to guarantee zero GraphicsLayer recursion.
 */
val LocalStudioContentBackdrop = compositionLocalOf<StudioBackdropState?> { null }

@Composable
fun rememberStudioBackdropState(): StudioBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { StudioBackdropState(layer) }
}

/**
 * Records this node's drawn pixels into [state] while also drawing them normally.
 */
fun Modifier.captureStudioBackdrop(state: StudioBackdropState): Modifier = this
    .onGloballyPositioned { coords ->
        val nextOrigin = coords.positionInRoot()
        val nextSize = coords.size
        if (state.originInRoot != nextOrigin) state.originInRoot = nextOrigin
        if (state.contentSize != nextSize) state.contentSize = nextSize
    }
    .drawWithContent {
        if (size.width >= 1f && size.height >= 1f) {
            state.graphicsLayer.record(
                density = this,
                layoutDirection = layoutDirection,
                size = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
            ) {
                this@drawWithContent.drawContent()
            }
            state.recorded = true
            drawLayer(state.graphicsLayer)
        } else {
            drawContent()
        }
    }

/**
 * AGSL optical Liquid Glass shader tuned for thick, creamy frosted acoustic glass:
 *  - Exact rounded-box SDF distance and normal gradient (zero singularity).
 *  - Narrow convex bezel refraction bending background light along the curved rim only,
 *    keeping the broad interior calm, velvety, and high-contrast for typography.
 *  - Subtle, restrained chromatic prism dispersion on curved edges.
 *  - Balanced vibrancy boost so dark glass stays luminous and light glass stays airy.
 *  - Razor-fine 1.0-1.8px tinted angular Fresnel micro-rim (zero plastic white wash).
 *
 * Input [content] and output are both premultiplied alpha per AGSL contract.
 */
private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float cornerRadius;
uniform float bezelWidth;
uniform float refractionStrength;
uniform float dispersion;
uniform float vibrancy;
uniform float4 tintColor;
uniform float rimStrength;
uniform float isLight;
uniform float glowIntensity;
uniform float4 glowPrimary;
uniform float4 glowSecondary;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 sampleClamped(float2 coord) {
    float2 hi = max(size - float2(0.5, 0.5), float2(0.5, 0.5));
    float2 c = clamp(coord, float2(0.5, 0.5), hi);
    return content.eval(c);
}

float3 unpremul(half4 s) {
    float a = float(s.a);
    if (a <= 0.001) return float3(0.0, 0.0, 0.0);
    return clamp(float3(float(s.r), float(s.g), float(s.b)) / a, float3(0.0), float3(1.0));
}

float3 applyVibrancy(float3 rgb, float vib, float lightMode) {
    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
    float3 sat = mix(float3(luma, luma, luma), rgb, vib);
    float3 lifted = lightMode > 0.5
        ? mix(sat, float3(1.0, 1.0, 1.0), 0.065)
        : (sat * 1.08 + float3(0.014, 0.014, 0.020));
    return clamp(lifted, float3(0.0), float3(1.0));
}

half4 main(float2 fragCoord) {
    float2 safeSize = max(size, float2(2.0, 2.0));
    float2 halfSize = safeSize * 0.5;
    float r = clamp(cornerRadius, 0.0, min(halfSize.x, halfSize.y));
    float2 p = fragCoord - halfSize;

    float d = sdRoundedBox(p, halfSize, r);
    float edgeDist = max(0.0, -d);
    float bz = max(bezelWidth, 1.0);

    // Finite-difference SDF gradient pointing outward (invert for inward lens normal)
    float eps = 1.0;
    float gx = sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r);
    float gy = sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r);
    float2 grad = float2(gx, gy);
    float gradLen = max(length(grad), 1e-4);
    float2 outward = grad / gradLen;
    float2 inward = -outward;

    // Convex bezel lens profile (smoothstep falloff toward flat interior)
    float t = clamp(1.0 - edgeDist / bz, 0.0, 1.0);
    float lens = t * t * (3.0 - 2.0 * t);
    float rimProfile = t * t * t;

    // Inward refraction bends background pixels noticeably across the curved bezel
    float2 refractOffset = inward * (refractionStrength * lens);

    // Subtle RGB chromatic dispersion along the high-curvature rim
    float2 dispVec = inward * (dispersion * rimProfile);
    half4 sR = sampleClamped(fragCoord + refractOffset + dispVec);
    half4 sG = sampleClamped(fragCoord + refractOffset);
    half4 sB = sampleClamped(fragCoord + refractOffset - dispVec);

    float3 rgbR = unpremul(sR);
    float3 rgbG = unpremul(sG);
    float3 rgbB = unpremul(sB);
    float3 rawRgb = float3(rgbR.r, rgbG.g, rgbB.b);
    float srcAlpha = clamp(float(sG.a), 0.0, 1.0);

    // Vibrancy + translucent glass tint blend
    float3 vibRgb = applyVibrancy(rawRgb, vibrancy, isLight);
    float tintA = clamp(tintColor.a, 0.0, 1.0);
    float3 glassRgb = mix(vibRgb, tintColor.rgb, tintA);

    // Directional angular Fresnel micro-rim (top-left key + bottom-right caustic), strictly 1.0-1.8px
    float2 keyDir = normalize(float2(-0.72, -0.85));
    float2 causticDir = normalize(float2(0.68, 0.80));
    float keyDot = max(dot(outward, keyDir), 0.0);
    float causticDot = max(dot(outward, causticDir), 0.0);

    float microEdge = clamp(1.0 - edgeDist / 1.8, 0.0, 1.0);
    microEdge = microEdge * microEdge;
    float softEdge = clamp(1.0 - edgeDist / 3.0, 0.0, 1.0);

    float fresnelBase = isLight > 0.5 ? 0.085 : 0.045;
    float keySpec = pow(max(keyDot, 1e-4), 3.0) * (isLight > 0.5 ? 0.24 : 0.15);
    float causticSpec = pow(max(causticDot, 1e-4), 3.2) * (isLight > 0.5 ? 0.13 : 0.085);

    // Blend micro-rim gently toward the panel's own tint instead of harsh dead white
    float3 rimColor = mix(float3(0.86, 0.89, 0.94), clamp(tintColor.rgb * 1.35 + float3(0.28), float3(0.0), float3(1.0)), 0.40);
    float rimLight = ((fresnelBase * softEdge) + (keySpec + causticSpec) * microEdge) * rimStrength;
    glassRgb += rimColor * rimLight;

    // Subtle recessed inner thickness band just inside the rim
    float thicknessBand = clamp(1.0 - abs(edgeDist - 1.9) / 1.5, 0.0, 1.0);
    float thicknessShade = (isLight > 0.5 ? 0.025 : 0.040) * rimStrength * thicknessBand;
    glassRgb -= float3(thicknessShade);

    // Delicate chromatic prism glint on high-curvature specular edges
    float glint = microEdge * rimProfile * (keyDot * 0.62 + causticDot * 0.38) * (dispersion * 0.016) * rimStrength;
    glassRgb.r += glint;
    glassRgb.b += glint * 0.85;

    // Iridescent liquid-glass edge glow + soft inner caustic bloom
    float gInt = clamp(glowIntensity, 0.0, 1.0);
    if (gInt > 0.005) {
        // Seamless angular iridescent sweep around the rounded perimeter, aligned to key light
        float angle = atan(p.y, p.x);
        float sweepPhase = angle + 2.25;
        float wPrimary = 0.5 + 0.5 * cos(sweepPhase);
        float wPearl = pow(max(0.5 + 0.5 * cos(sweepPhase * 2.0 - 0.85), 1e-4), 3.0);
        float3 pearlColor = isLight > 0.5
            ? float3(0.98, 0.99, 1.00)
            : float3(0.93, 0.96, 1.00);
        float3 iridColor = mix(glowSecondary.rgb, glowPrimary.rgb, wPrimary);
        iridColor = mix(iridColor, pearlColor, wPearl * (isLight > 0.5 ? 0.36 : 0.24));

        float dirBoost = 0.72 + 0.42 * (keyDot * 0.65 + causticDot * 0.35);

        // Dual exponential falloff: razor-sharp crystal filament + velvety inner caustic bloom
        float edgeFilament = exp(-edgeDist / 2.2);
        float bloomWidth = max(bz * 1.45, 14.0);
        float innerCaustic = exp(-edgeDist / bloomWidth);
        float causticMask = innerCaustic * clamp(1.0 - edgeDist / (bloomWidth * 3.2), 0.0, 1.0);

        if (isLight > 0.5) {
            float filamentAmt = edgeFilament * dirBoost * gInt * 0.34;
            float causticAmt = causticMask * dirBoost * gInt * 0.11;
            float3 lightTint = mix(iridColor, pearlColor, 0.28);
            glassRgb = mix(glassRgb, clamp(lightTint, float3(0.0), float3(1.0)), clamp(filamentAmt + causticAmt, 0.0, 0.55));
            glassRgb += pearlColor * (edgeFilament * wPearl * gInt * 0.16);
        } else {
            float filamentAmt = edgeFilament * dirBoost * gInt * 0.52;
            float causticAmt = causticMask * dirBoost * gInt * 0.16;
            glassRgb += iridColor * (filamentAmt + causticAmt);
            glassRgb += mix(iridColor, pearlColor, 0.65) * (edgeFilament * edgeFilament * dirBoost * gInt * 0.18);
        }
    }

    float3 finalRgb = clamp(glassRgb, float3(0.0), float3(1.0));
    float outAlpha = clamp(max(srcAlpha, tintA), 0.0, 1.0);
    return half4(half3(finalRgb * outAlpha), half(outAlpha));
}
"""

@RequiresApi(Build.VERSION_CODES.S)
private object LiquidGlassBlurApi31 {
    fun buildBlurEffect(blurPx: Float): RenderEffect? {
        if (!blurPx.isFinite() || blurPx < 0.5f) return null
        return runCatching {
            AndroidRenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                .asComposeRenderEffect()
        }.getOrNull()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object LiquidGlassShaderApi33 {
    fun compileShaderOrNull(): RuntimeShader? =
        runCatching { RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull()

    fun buildOpticalEffect(
        shader: RuntimeShader,
        widthPx: Float,
        heightPx: Float,
        cornerRadiusPx: Float,
        bezelPx: Float,
        blurPx: Float,
        refractionPx: Float,
        dispersionPx: Float,
        vibrancy: Float,
        tint: Color,
        rimStrength: Float,
        isLight: Boolean,
        glowIntensity: Float = 0f,
        glowPrimary: Color = Color.White,
        glowSecondary: Color = Color.White
    ): RenderEffect? {
        if (!widthPx.isFinite() || !heightPx.isFinite() || widthPx < 2f || heightPx < 2f) return null
        if (!bezelPx.isFinite() || bezelPx < 1f) return null
        val safeBlur = blurPx.takeIf { it.isFinite() && it >= 0.5f } ?: 0f
        val safeCorner = cornerRadiusPx.takeIf { it.isFinite() }?.coerceIn(0f, min(widthPx, heightPx) * 0.5f) ?: 0f
        val safeRefract = refractionPx.takeIf { it.isFinite() }?.coerceIn(0f, 28f) ?: 0f
        val safeDisp = dispersionPx.takeIf { it.isFinite() }?.coerceIn(0f, 5f) ?: 0f
        val safeVib = vibrancy.takeIf { it.isFinite() }?.coerceIn(0.8f, 1.6f) ?: 1.15f
        val safeRim = rimStrength.takeIf { it.isFinite() }?.coerceIn(0f, 1.25f) ?: 0.65f
        val safeGlow = glowIntensity.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f

        return runCatching {
            shader.setFloatUniform("size", widthPx, heightPx)
            shader.setFloatUniform("cornerRadius", safeCorner)
            shader.setFloatUniform("bezelWidth", bezelPx)
            shader.setFloatUniform("refractionStrength", safeRefract)
            shader.setFloatUniform("dispersion", safeDisp)
            shader.setFloatUniform("vibrancy", safeVib)
            shader.setFloatUniform(
                "tintColor",
                tint.red.coerceIn(0f, 1f),
                tint.green.coerceIn(0f, 1f),
                tint.blue.coerceIn(0f, 1f),
                tint.alpha.coerceIn(0f, 1f)
            )
            shader.setFloatUniform("rimStrength", safeRim)
            shader.setFloatUniform("isLight", if (isLight) 1f else 0f)
            shader.setFloatUniform("glowIntensity", safeGlow)
            shader.setFloatUniform(
                "glowPrimary",
                glowPrimary.red.coerceIn(0f, 1f),
                glowPrimary.green.coerceIn(0f, 1f),
                glowPrimary.blue.coerceIn(0f, 1f),
                glowPrimary.alpha.coerceIn(0f, 1f)
            )
            shader.setFloatUniform(
                "glowSecondary",
                glowSecondary.red.coerceIn(0f, 1f),
                glowSecondary.green.coerceIn(0f, 1f),
                glowSecondary.blue.coerceIn(0f, 1f),
                glowSecondary.alpha.coerceIn(0f, 1f)
            )

            val refractionEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
            if (safeBlur >= 0.5f) {
                val blurEffect = AndroidRenderEffect.createBlurEffect(safeBlur, safeBlur, Shader.TileMode.CLAMP)
                AndroidRenderEffect.createChainEffect(refractionEffect, blurEffect).asComposeRenderEffect()
            } else {
                refractionEffect.asComposeRenderEffect()
            }
        }.getOrNull()
    }
}

private fun buildRimBrush(
    palette: StudioPalette,
    sheen: Float
): Brush {
    val contrast = palette.surfaceContrast.coerceIn(0.60f, 1.50f)
    return if (palette.isLight) {
        val topAlpha = ((0.45f + sheen * 0.18f) * contrast).coerceIn(0.24f, 0.68f)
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
        val topAlpha = ((0.10f + sheen * 0.09f) * contrast).coerceIn(0.08f, 0.22f)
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

private fun buildIridescentGlowBrush(
    palette: StudioPalette,
    glowIntensity: Float,
    alphaScale: Float = 1.0f
): Brush {
    val g = glowIntensity.coerceIn(0f, 1f)
    val baseAlpha = (if (palette.isLight) 0.42f else 0.56f) * g * alphaScale
    val pearl = if (palette.isLight) Color(0xFFFFFFFF) else Color(0xFFEAF2FF)
    val primary = palette.accentPrimary
    val secondary = palette.accentSecondary
    val softPrimary = androidx.compose.ui.graphics.lerp(primary, pearl, if (palette.isLight) 0.25f else 0.34f)
    val softSecondary = androidx.compose.ui.graphics.lerp(secondary, pearl, if (palette.isLight) 0.30f else 0.38f)
    val cStart = softPrimary.copy(alpha = (baseAlpha * 0.92f).coerceIn(0f, 0.95f))
    return Brush.sweepGradient(
        0.00f to cStart,
        0.18f to primary.copy(alpha = (baseAlpha * 0.72f).coerceIn(0f, 0.95f)),
        0.34f to pearl.copy(alpha = (baseAlpha * 0.50f).coerceIn(0f, 0.95f)),
        0.50f to softSecondary.copy(alpha = (baseAlpha * 0.88f).coerceIn(0f, 0.95f)),
        0.68f to secondary.copy(alpha = (baseAlpha * 0.66f).coerceIn(0f, 0.95f)),
        0.84f to pearl.copy(alpha = (baseAlpha * 0.62f).coerceIn(0f, 0.95f)),
        1.00f to cStart
    )
}

/**
 * Walks up the Android view hierarchy to locate a hosting [DialogWindowProvider], if any.
 */
private fun findDialogWindowProvider(view: View): DialogWindowProvider? {
    var current: ViewParent? = view.parent
    var depth = 0
    while (current != null && depth < 12) {
        if (current is DialogWindowProvider) return current
        current = current.parent
        depth++
    }
    return null
}

/**
 * API 31+ (Android 12+) native cross-window blur helper isolated in a `@RequiresApi`
 * object so strict Android Lint `NewApi` checks remain completely clean.
 */
@RequiresApi(Build.VERSION_CODES.S)
private object NativeWindowBlurApi31 {
    fun applyDialogBlur(window: android.view.Window, targetBlurPx: Int, dimAmount: Float?) {
        runCatching {
            val wm = window.windowManager
            val attrs = window.attributes
            if (targetBlurPx > 0) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attrs.blurBehindRadius = targetBlurPx
                window.attributes = attrs
                if (wm != null && wm.isCrossWindowBlurEnabled) {
                    window.setBackgroundBlurRadius(targetBlurPx)
                }
                if (dimAmount != null) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    window.setDimAmount(dimAmount.coerceIn(0f, 0.85f))
                }
            } else {
                attrs.blurBehindRadius = 0
                window.attributes = attrs
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.setBackgroundBlurRadius(0)
                if (dimAmount != null) {
                    window.setDimAmount(dimAmount.coerceIn(0f, 0.85f))
                }
            }
        }
    }

    fun clearDialogBlur(window: android.view.Window) {
        runCatching {
            val attrs = window.attributes
            attrs.blurBehindRadius = 0
            window.attributes = attrs
            window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.setBackgroundBlurRadius(0)
        }
    }

    fun applyPopupBlur(view: View, targetBlurPx: Int) {
        runCatching {
            val root = view.rootView
            val lp = root.layoutParams as? WindowManager.LayoutParams
            val isSubWindow = lp != null && lp.type >= WindowManager.LayoutParams.FIRST_SUB_WINDOW
            if (isSubWindow && root.isAttachedToWindow) {
                val wm = view.context.getSystemService(WindowManager::class.java)
                if (wm != null) {
                    if (targetBlurPx > 0 && wm.isCrossWindowBlurEnabled) {
                        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                        lp.blurBehindRadius = targetBlurPx
                        wm.updateViewLayout(root, lp)
                    } else {
                        lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                        lp.blurBehindRadius = 0
                        wm.updateViewLayout(root, lp)
                    }
                }
            }
        }
    }
}

/**
 * Applies real-time Android 12+ (API 31+) native cross-window blur behind a hosting
 * `Dialog` window (or attached `Popup` sub-window such as `DropdownMenu`).
 *
 * Completely safe & no-op on API < 31, non-dialog in-tree overlays, or devices where
 * cross-window blur is disabled by the system.
 */
@Composable
fun ApplyNativeDialogWindowBlur(
    blurRadiusDp: Dp = 24.dp,
    dimAmount: Float? = null
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    val density = LocalDensity.current
    val palette = LocalStudioPalette.current
    val sheen = palette.glassSheenStrength.coerceIn(0f, 1f)
    val targetBlurPx = if (sheen <= 0.02f) 0 else {
        with(density) { (blurRadiusDp * sheen).toPx() }.toInt().coerceIn(0, 120)
    }

    DisposableEffect(view, targetBlurPx, dimAmount) {
        val dialogProvider = findDialogWindowProvider(view)
        val dialogWindow = dialogProvider?.window
        if (dialogWindow != null) {
            NativeWindowBlurApi31.applyDialogBlur(dialogWindow, targetBlurPx, dimAmount)
        } else {
            // Safe best-effort blur for Popup sub-windows (e.g. StudioDropdownMenu)
            NativeWindowBlurApi31.applyPopupBlur(view, targetBlurPx)
        }

        onDispose {
            if (dialogWindow != null) {
                NativeWindowBlurApi31.clearDialogBlur(dialogWindow)
            }
        }
    }
}

/**
 * Optical Liquid Glass container that isolates the RenderEffect + backdrop sampling layer
 * strictly BEHIND [content] so foreground text, icons, and interactive controls remain 100% crisp.
 *
 * Automatically degrades cleanly:
 *  - `glassSheenStrength <= 0.01f` -> solid matte fill + crisp hairline border (zero shader/GPU cost)
 *  - API 33+ -> full AGSL SDF lens refraction + RGB dispersion + Gaussian blur + Vibrancy + Fresnel rim
 *  - API 31–32 -> hardware Gaussian blur + translucent tint + directional Fresnel rim
 *  - API 29–30 -> translucent glass tint + internal specular sheen + directional rim
 */
@Composable
fun LiquidGlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = StudioRoundedShape(StudioTokens.RadiusMd),
    cornerRadiusDp: Dp = StudioTokens.RadiusMd,
    backdrop: StudioBackdropState? = LocalStudioAmbientBackdrop.current,
    tintColor: Color? = null,
    blurRadiusDp: Dp = 18.dp,
    refractionDp: Dp = 7.dp,
    dispersionDp: Dp = 1.0.dp,
    strokeWidth: Dp = StudioTokens.BorderSubtle,
    borderColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalStudioPalette.current
    val density = LocalDensity.current
    val sheen = palette.glassSheenStrength.coerceIn(0f, 1f)
    val glowIntensity = palette.glassGlowIntensity.coerceIn(0f, 1f)
    val ambientFallback = LocalStudioAmbientBackdrop.current
    val scaledCornerDp = palette.scaledRadius(cornerRadiusDp)

    val resolvedTint = tintColor ?: palette.bgPanel.copy(
        alpha = palette.liquidGlassTintAlpha(isFloatingCapsule = false)
    )
    val hasTranslucentTint = tintColor != null && tintColor.alpha < 0.99f
    val useSolidMatte = sheen <= 0.01f && !hasTranslucentTint && glowIntensity <= 0.01f
    val needsBackdrop = sheen > 0.01f || hasTranslucentTint
    val solidBg = tintColor?.copy(alpha = 1f) ?: palette.bgPanel.copy(alpha = 1f)
    val fillTint = if (needsBackdrop) resolvedTint else solidBg

    var hostOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }

    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassShaderApi33.compileShaderOrNull()
        } else null
    }

    // Prefer caller's backdrop when it physically overlaps this box; otherwise fall back to ambient.
    val activeBackdrop = if (!needsBackdrop) null else when {
        backdrop != null && backdrop.overlapsRootBounds(hostOriginInRoot, hostSize) -> backdrop
        ambientFallback != null && ambientFallback.overlapsRootBounds(hostOriginInRoot, hostSize) -> ambientFallback
        else -> null
    }

    val blurPx = if (blurRadiusDp <= 0.01.dp) {
        0f
    } else {
        val blurScale = if (hasTranslucentTint) 1f else (0.28f + 0.72f * sheen)
        with(density) { (blurRadiusDp * blurScale).toPx() }.coerceAtLeast(0f)
    }
    val refractPx = with(density) { (refractionDp * sheen).toPx() }
    val dispPx = with(density) { (dispersionDp * sheen).toPx() }
    val cornerPx = with(density) { scaledCornerDp.toPx() }.coerceAtLeast(0f)
    val bezelPx = if (hostSize.width >= 2 && hostSize.height >= 2) {
        val minDim = min(hostSize.width, hostSize.height).toFloat()
        (minDim * 0.26f).coerceIn(with(density) { 9.dp.toPx() }, with(density) { 16.dp.toPx() })
    } else with(density) { 12.dp.toPx() }

    val hasLiveBackdrop = activeBackdrop != null && activeBackdrop.recorded && hostSize.width >= 2 && hostSize.height >= 2
    val useOpticalShader = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        shader != null &&
        needsBackdrop &&
        (sheen > 0.01f || refractPx > 0.01f || dispPx > 0.01f || glowIntensity > 0.01f)

    val composeEffect: RenderEffect? = if (hasLiveBackdrop) {
        when {
            useOpticalShader && shader != null -> {
                LiquidGlassShaderApi33.buildOpticalEffect(
                    shader = shader,
                    widthPx = hostSize.width.toFloat(),
                    heightPx = hostSize.height.toFloat(),
                    cornerRadiusPx = cornerPx,
                    bezelPx = bezelPx,
                    blurPx = blurPx,
                    refractionPx = refractPx,
                    dispersionPx = dispPx,
                    vibrancy = palette.liquidGlassVibrancy(),
                    tint = fillTint,
                    rimStrength = 0.28f + 0.72f * sheen,
                    isLight = palette.isLight,
                    glowIntensity = glowIntensity,
                    glowPrimary = palette.accentPrimary,
                    glowSecondary = palette.accentSecondary
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx >= 0.5f -> {
                LiquidGlassBlurApi31.buildBlurEffect(blurPx)
            }
            else -> null
        }
    } else null

    val usedShaderTint = useOpticalShader && composeEffect != null
    val rimBrush = remember(palette.isLight, palette.surfaceContrast, sheen) {
        buildRimBrush(palette, sheen)
    }
    val glowBrush = remember(palette.isLight, palette.accentPrimary, palette.accentSecondary, glowIntensity) {
        if (glowIntensity > 0.01f) buildIridescentGlowBrush(palette, glowIntensity) else null
    }

    // Single outer Box and single unconditional content() call site so crossing 100% opacity
    // never destroys/recreates the subtree or resets internal rememberScrollState() instances.
    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val nextOrigin = coords.positionInRoot()
                val nextSize = coords.size
                if (hostOriginInRoot != nextOrigin) hostOriginInRoot = nextOrigin
                if (hostSize != nextSize) hostSize = nextSize
            }
            .clip(shape)
    ) {
        // Layer A: Refracted & blurred live backdrop sibling (never blurs foreground content)
        if (needsBackdrop && hasLiveBackdrop && activeBackdrop != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        this.shape = shape
                        this.clip = true
                        if (composeEffect != null) {
                            this.renderEffect = composeEffect
                        }
                    }
                    .drawBehind {
                        val relX = hostOriginInRoot.x - activeBackdrop.originInRoot.x
                        val relY = hostOriginInRoot.y - activeBackdrop.originInRoot.y
                        translate(left = -relX, top = -relY) {
                            drawLayer(activeBackdrop.graphicsLayer)
                        }
                    }
            )
        }

        // Layer B: Tint + soft specular top sheen (skipped when AGSL shader already blended tint & sheen)
        if (!usedShaderTint) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(fillTint)
            )
        }

        // Layer C: Crisp foreground content (100% sharp text, icons, controls)
        content()

        // Layer D: Directional Fresnel rim, optional hairline border & iridescent liquid-glass glow
        if (strokeWidth > 0.dp || glowIntensity > 0.01f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        val px = strokeWidth.toPx().coerceAtLeast(1f)
                        if (useSolidMatte) {
                            if (strokeWidth > 0.dp) {
                                drawOutline(
                                    outline = outline,
                                    color = borderColor ?: palette.borderHairline,
                                    style = Stroke(width = px)
                                )
                            }
                        } else {
                            if (strokeWidth > 0.dp && borderColor != null) {
                                drawOutline(outline = outline, color = borderColor, style = Stroke(width = px))
                            }
                            if (strokeWidth > 0.dp && sheen > 0.01f && (!usedShaderTint || borderColor == null)) {
                                drawOutline(
                                    outline = outline,
                                    brush = rimBrush,
                                    style = Stroke(width = if (borderColor != null) (px * 0.75f).coerceAtLeast(0.75f) else px)
                                )
                            } else if (strokeWidth > 0.dp && borderColor == null && sheen <= 0.01f) {
                                drawOutline(outline = outline, color = palette.borderHairline, style = Stroke(width = px))
                            }
                            val activeGlowBrush = glowBrush
                            if (activeGlowBrush != null && glowIntensity > 0.01f) {
                                val minDim = min(size.width, size.height).coerceAtLeast(1f)
                                val haloWidth = min(minDim * 0.26f, (5.5.dp + 3.5.dp * glowIntensity).toPx())
                                val midWidth = min(minDim * 0.14f, (2.2.dp + 1.0.dp * glowIntensity).toPx())
                                val filamentWidth = max(px, 1.15.dp.toPx())
                                if (!usedShaderTint) {
                                    // API 29-32 / opaque glow path: full 3-layer optical caustic halo + filament
                                    drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.22f, style = Stroke(width = haloWidth))
                                    drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.40f, style = Stroke(width = midWidth))
                                    drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.84f, style = Stroke(width = filamentWidth))
                                } else {
                                    // API 33+ shader path: complement AGSL inner caustic bloom with crisp prism rim
                                    drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.18f, style = Stroke(width = min(minDim * 0.16f, 3.2.dp.toPx())))
                                    drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.56f, style = Stroke(width = filamentWidth))
                                }
                            }
                        }
                    }
            )
        }
    }
}

/**
 * Optical Liquid Glass surface modifier for leaf/lightweight shapes where wrapping in
 * [LiquidGlassBox] is inconvenient. Draws the refracted/blurred backdrop into a dedicated
 * offscreen [GraphicsLayer] BEFORE `drawContent()` so text/icons drawn inside remain sharp.
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    cornerRadiusDp: Dp = StudioTokens.RadiusMd,
    backdrop: StudioBackdropState? = null,
    tintColor: Color? = null,
    blurRadiusDp: Dp = 18.dp,
    refractionDp: Dp = 7.dp,
    dispersionDp: Dp = 1.0.dp,
    strokeWidth: Dp = StudioTokens.BorderSubtle
): Modifier = composed {
    val palette = LocalStudioPalette.current
    val density = LocalDensity.current
    val sheen = palette.glassSheenStrength.coerceIn(0f, 1f)
    val glowIntensity = palette.glassGlowIntensity.coerceIn(0f, 1f)
    val effectivePreferred = backdrop ?: LocalStudioAmbientBackdrop.current
    val ambientFallback = LocalStudioAmbientBackdrop.current
    val scaledCornerDp = palette.scaledRadius(cornerRadiusDp)
    val hasTranslucentTint = tintColor != null && tintColor.alpha < 0.99f
    val useSolidMatte = sheen <= 0.01f && !hasTranslucentTint && glowIntensity <= 0.01f
    val needsBackdrop = sheen > 0.01f || hasTranslucentTint
    val solidBg = tintColor?.copy(alpha = 1f) ?: palette.bgPanel.copy(alpha = 1f)
    val fillTint = if (needsBackdrop) {
        tintColor ?: palette.bgPanel.copy(
        alpha = palette.liquidGlassTintAlpha(isFloatingCapsule = false)
    )
    } else {
        solidBg
    }
    val glassLayer = rememberGraphicsLayer()
    val shader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LiquidGlassShaderApi33.compileShaderOrNull()
        } else null
    }
    var hostOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }

    val rimBrush = remember(palette.isLight, palette.surfaceContrast, sheen) {
        buildRimBrush(palette, sheen)
    }
    val glowBrush = remember(palette.isLight, palette.accentPrimary, palette.accentSecondary, glowIntensity) {
        if (glowIntensity > 0.01f) buildIridescentGlowBrush(palette, glowIntensity) else null
    }

    val activeBackdrop = if (!needsBackdrop) null else when {
        effectivePreferred != null && effectivePreferred.overlapsRootBounds(hostOriginInRoot, hostSize) -> effectivePreferred
        ambientFallback != null && ambientFallback.overlapsRootBounds(hostOriginInRoot, hostSize) -> ambientFallback
        else -> null
    }

    val blurPx = if (blurRadiusDp <= 0.01.dp) {
        0f
    } else {
        val blurScale = if (hasTranslucentTint) 1f else (0.28f + 0.72f * sheen)
        with(density) { (blurRadiusDp * blurScale).toPx() }.coerceAtLeast(0f)
    }
    val refractPx = with(density) { (refractionDp * sheen).toPx() }
    val dispPx = with(density) { (dispersionDp * sheen).toPx() }
    val cornerPx = with(density) { scaledCornerDp.toPx() }.coerceAtLeast(0f)
    val useOpticalShader = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        shader != null &&
        needsBackdrop &&
        (sheen > 0.01f || refractPx > 0.01f || dispPx > 0.01f || glowIntensity > 0.01f)

    this
        .onGloballyPositioned { coords ->
            val nextOrigin = coords.positionInRoot()
            val nextSize = coords.size
            if (hostOriginInRoot != nextOrigin) hostOriginInRoot = nextOrigin
            if (hostSize != nextSize) hostSize = nextSize
        }
        .clip(shape)
        .drawWithContent {
            val w = size.width
            val h = size.height
            val outline = shape.createOutline(size, layoutDirection, this)
            val bezelPx = (min(w, h) * 0.26f).coerceIn(9.dp.toPx(), 16.dp.toPx())
            var drewShaderGlass = false

            if (needsBackdrop && activeBackdrop != null && activeBackdrop.recorded && w >= 2f && h >= 2f) {
                val effect: RenderEffect? = when {
                    useOpticalShader && shader != null -> {
                        LiquidGlassShaderApi33.buildOpticalEffect(
                            shader = shader,
                            widthPx = w,
                            heightPx = h,
                            cornerRadiusPx = cornerPx,
                            bezelPx = bezelPx,
                            blurPx = blurPx,
                            refractionPx = refractPx,
                            dispersionPx = dispPx,
                            vibrancy = palette.liquidGlassVibrancy(),
                            tint = fillTint,
                            rimStrength = 0.28f + 0.72f * sheen,
                            isLight = palette.isLight,
                            glowIntensity = glowIntensity,
                            glowPrimary = palette.accentPrimary,
                            glowSecondary = palette.accentSecondary
                        )
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx >= 0.5f -> {
                        LiquidGlassBlurApi31.buildBlurEffect(blurPx)
                    }
                    else -> null
                }

                if (effect != null) {
                    val relX = hostOriginInRoot.x - activeBackdrop.originInRoot.x
                    val relY = hostOriginInRoot.y - activeBackdrop.originInRoot.y
                    glassLayer.renderEffect = effect
                    glassLayer.clip = true
                    glassLayer.setOutline(outline)
                    glassLayer.record(
                        density = this,
                        layoutDirection = layoutDirection,
                        size = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
                    ) {
                        translate(left = -relX, top = -relY) {
                            drawLayer(activeBackdrop.graphicsLayer)
                        }
                    }
                    drawLayer(glassLayer)
                    drewShaderGlass = useOpticalShader
                } else {
                    val relX = hostOriginInRoot.x - activeBackdrop.originInRoot.x
                    val relY = hostOriginInRoot.y - activeBackdrop.originInRoot.y
                    val clipOutlinePath = when (outline) {
                        is Outline.Rectangle -> Path().apply { addRect(outline.rect) }
                        is Outline.Rounded -> Path().apply { addRoundRect(outline.roundRect) }
                        is Outline.Generic -> outline.path
                    }
                    clipPath(clipOutlinePath) {
                        translate(left = -relX, top = -relY) {
                            drawLayer(activeBackdrop.graphicsLayer)
                        }
                    }
                }
            }

            if (!drewShaderGlass) {
                drawOutline(outline = outline, color = fillTint)
            }

            // Crisp foreground content drawn strictly above the blurred/refracted backdrop layer
            drawContent()

            if (strokeWidth > 0.dp || glowIntensity > 0.01f) {
                val px = strokeWidth.toPx().coerceAtLeast(1f)
                if (useSolidMatte) {
                    if (strokeWidth > 0.dp) {
                        drawOutline(outline = outline, color = palette.borderHairline, style = Stroke(width = px))
                    }
                } else {
                    if (strokeWidth > 0.dp) {
                        if (sheen > 0.01f) {
                            drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = px))
                        } else {
                            drawOutline(outline = outline, color = palette.borderHairline, style = Stroke(width = px))
                        }
                    }
                    val activeGlowBrush = glowBrush
                    if (activeGlowBrush != null && glowIntensity > 0.01f) {
                        val minDim = min(w, h).coerceAtLeast(1f)
                        val filamentWidth = max(px, 1.15.dp.toPx())
                        if (!drewShaderGlass) {
                            val haloWidth = min(minDim * 0.26f, (5.0.dp + 3.0.dp * glowIntensity).toPx())
                            val midWidth = min(minDim * 0.14f, (2.0.dp + 1.0.dp * glowIntensity).toPx())
                            drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.20f, style = Stroke(width = haloWidth))
                            drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.38f, style = Stroke(width = midWidth))
                            drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.80f, style = Stroke(width = filamentWidth))
                        } else {
                            drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.16f, style = Stroke(width = min(minDim * 0.16f, 3.0.dp.toPx())))
                            drawOutline(outline = outline, brush = activeGlowBrush, alpha = 0.54f, style = Stroke(width = filamentWidth))
                        }
                    }
                }
            }
        }
}
