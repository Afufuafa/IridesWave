package com.irideswave.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.engine.AapHostManager
import com.irideswave.model.AppLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.androidaudioplugin.hosting.AudioPluginHostHelper
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Normalized active UI bounding box detected inside an AAP SurfaceView frame,
 * excluding both edge content insets and large uniform/flat-color padding slabs
 * (e.g. DEX/JUCE plugins that pad with solid color after upscaling).
 */
internal data class AapDetectedContentBounds(
    val leftFrac: Float,
    val topFrac: Float,
    val rightFrac: Float,
    val bottomFrac: Float
) {
    val widthFrac: Float get() = (rightFrac - leftFrac).coerceIn(0.05f, 1f)
    val heightFrac: Float get() = (bottomFrac - topFrac).coerceIn(0.05f, 1f)
    val hasSignificantPadding: Boolean
        get() = leftFrac > 0.035f || topFrac > 0.035f || (1f - rightFrac) > 0.035f || (1f - bottomFrac) > 0.035f
}

/**
 * Analyzes a downsampled ARGB pixel buffer captured from an AAP plugin SurfaceView to detect:
 *  1. Edge content insets (black/dark/colored margins on any side).
 *  2. Large contiguous flat-color padding slabs (e.g. DEX plugins that fill excess area with a solid color
 *     even behind a 1-2px outer border frame).
 *
 * Returns `null` if the frame appears blank/unrendered or already fills the surface tightly.
 */
internal fun detectAapSurfaceContentBounds(
    pixels: IntArray,
    width: Int,
    height: Int
): AapDetectedContentBounds? {
    if (width < 24 || height < 24 || pixels.size < width * height) return null

    fun rgbDist(c1: Int, c2: Int): Int {
        val dr = abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
        val dg = abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
        val db = abs((c1 and 0xFF) - (c2 and 0xFF))
        return dr + dg + db
    }

    // Check whether the entire surface is still a single flat/blank frame (plugin not yet painted)
    val probeRef = pixels[(height / 2) * width + (width / 2)]
    var nonUniformTotal = 0
    var sampledTotal = 0
    val stepY = max(1, height / 36)
    val stepX = max(1, width / 48)
    var py = 0
    while (py < height) {
        val rowOff = py * width
        var px = 0
        while (px < width) {
            sampledTotal++
            if (rgbDist(pixels[rowOff + px], probeRef) > 18) nonUniformTotal++
            px += stepX
        }
        py += stepY
    }
    if (sampledTotal == 0 || nonUniformTotal.toFloat() / sampledTotal.toFloat() < 0.015f) {
        return null
    }

    fun dominantColorInLine(isRow: Boolean, idx: Int, start: Int, end: Int): Int {
        val len = (end - start).coerceAtLeast(1)
        val stride = max(1, len / 24)
        val samples = IntArray(min(28, (len + stride - 1) / stride))
        var count = 0
        var i = start
        while (i < end && count < samples.size) {
            samples[count++] = if (isRow) pixels[idx * width + i] else pixels[i * width + idx]
            i += stride
        }
        if (count == 0) return probeRef
        var bestColor = samples[0]
        var bestVotes = -1
        for (a in 0 until count) {
            var votes = 0
            val ca = samples[a]
            for (b in 0 until count) {
                if (rgbDist(ca, samples[b]) <= 18) votes++
            }
            if (votes > bestVotes) {
                bestVotes = votes
                bestColor = ca
            }
        }
        return bestColor
    }

    fun isLineFlatAgainst(isRow: Boolean, idx: Int, start: Int, end: Int, refColor: Int, tol: Int = 18): Boolean {
        val len = end - start
        if (len <= 0) return true
        var diffCount = 0
        var curRun = 0
        var maxRun = 0
        val maxAllowedRun = max(3, (len * 0.045f).roundToInt())
        for (i in start until end) {
            val c = if (isRow) pixels[idx * width + i] else pixels[i * width + idx]
            if (rgbDist(c, refColor) > tol) {
                diffCount++
                curRun++
                if (curRun > maxRun) maxRun = curRun
            } else {
                curRun = 0
            }
        }
        val diffFrac = diffCount.toFloat() / len.toFloat()
        return diffFrac <= 0.03f && maxRun < maxAllowedRun
    }

    // Pass 1: Inward edge-inset scan against each edge's dominant background color
    var top = 0
    var bottom = height - 1
    var left = 0
    var right = width - 1

    val topBg = dominantColorInLine(isRow = true, idx = 0, start = 0, end = width)
    if (isLineFlatAgainst(isRow = true, idx = 0, start = 0, end = width, refColor = topBg)) {
        while (top < height - 1 && isLineFlatAgainst(isRow = true, idx = top, start = 0, end = width, refColor = topBg)) {
            top++
        }
    }
    val botBg = dominantColorInLine(isRow = true, idx = height - 1, start = 0, end = width)
    if (isLineFlatAgainst(isRow = true, idx = height - 1, start = 0, end = width, refColor = botBg)) {
        while (bottom > top && isLineFlatAgainst(isRow = true, idx = bottom, start = 0, end = width, refColor = botBg)) {
            bottom--
        }
    }
    val leftBg = dominantColorInLine(isRow = false, idx = 0, start = top, end = bottom + 1)
    if (isLineFlatAgainst(isRow = false, idx = 0, start = top, end = bottom + 1, refColor = leftBg)) {
        while (left < width - 1 && isLineFlatAgainst(isRow = false, idx = left, start = top, end = bottom + 1, refColor = leftBg)) {
            left++
        }
    }
    val rightBg = dominantColorInLine(isRow = false, idx = width - 1, start = top, end = bottom + 1)
    if (isLineFlatAgainst(isRow = false, idx = width - 1, start = top, end = bottom + 1, refColor = rightBg)) {
        while (right > left && isLineFlatAgainst(isRow = false, idx = right, start = top, end = bottom + 1, refColor = rightBg)) {
            right--
        }
    }

    // Pass 2: Large flat-color slab detection (even when a 1-3px outer border/frame hides the slab from Pass 1,
    // which is common on DEX / JUCE plugins after upscaling).
    val borderSkipX = min(3, max(1, width / 40))
    val borderSkipY = min(3, max(1, height / 40))
    val minSlabW = max(8, (width * 0.10f).roundToInt())
    val minSlabH = max(8, (height * 0.10f).roundToInt())

    // Right flat-color slab
    run {
        val probeX = (right - borderSkipX).coerceIn(left, right)
        val slabBg = dominantColorInLine(isRow = false, idx = probeX, start = top + borderSkipY, end = (bottom - borderSkipY + 1).coerceAtLeast(top + borderSkipY + 1))
        var x = probeX
        while (x > left && isLineFlatAgainst(isRow = false, idx = x, start = top + borderSkipY, end = (bottom - borderSkipY + 1).coerceAtLeast(top + borderSkipY + 1), refColor = slabBg, tol = 16)) {
            x--
        }
        val slabWidth = probeX - x
        if (slabWidth >= minSlabW) {
            right = (x + 1).coerceIn(left, right)
        }
    }
    // Bottom flat-color slab
    run {
        val probeY = (bottom - borderSkipY).coerceIn(top, bottom)
        val slabBg = dominantColorInLine(isRow = true, idx = probeY, start = left + borderSkipX, end = (right - borderSkipX + 1).coerceAtLeast(left + borderSkipX + 1))
        var y = probeY
        while (y > top && isLineFlatAgainst(isRow = true, idx = y, start = left + borderSkipX, end = (right - borderSkipX + 1).coerceAtLeast(left + borderSkipX + 1), refColor = slabBg, tol = 16)) {
            y--
        }
        val slabHeight = probeY - y
        if (slabHeight >= minSlabH) {
            bottom = (y + 1).coerceIn(top, bottom)
        }
    }
    // Left flat-color slab
    run {
        val probeX = (left + borderSkipX).coerceIn(left, right)
        val slabBg = dominantColorInLine(isRow = false, idx = probeX, start = top + borderSkipY, end = (bottom - borderSkipY + 1).coerceAtLeast(top + borderSkipY + 1))
        var x = probeX
        while (x < right && isLineFlatAgainst(isRow = false, idx = x, start = top + borderSkipY, end = (bottom - borderSkipY + 1).coerceAtLeast(top + borderSkipY + 1), refColor = slabBg, tol = 16)) {
            x++
        }
        val slabWidth = x - probeX
        if (slabWidth >= minSlabW) {
            left = (x - 1).coerceIn(left, right)
        }
    }
    // Top flat-color slab
    run {
        val probeY = (top + borderSkipY).coerceIn(top, bottom)
        val slabBg = dominantColorInLine(isRow = true, idx = probeY, start = left + borderSkipX, end = (right - borderSkipX + 1).coerceAtLeast(left + borderSkipX + 1))
        var y = probeY
        while (y < bottom && isLineFlatAgainst(isRow = true, idx = y, start = left + borderSkipX, end = (right - borderSkipX + 1).coerceAtLeast(left + borderSkipX + 1), refColor = slabBg, tol = 16)) {
            y++
        }
        val slabHeight = y - probeY
        if (slabHeight >= minSlabH) {
            top = (y - 1).coerceIn(top, bottom)
        }
    }

    val contentW = right - left + 1
    val contentH = bottom - top + 1
    // Guard against degenerate/unpainted frames (< 22% of surface on either axis)
    if (contentW < width * 0.22f || contentH < height * 0.22f) return null

    // Add tiny 1.5% breathing margin so rounded frames / drop shadows are never clipped
    val padX = max(1, (width * 0.012f).roundToInt())
    val padY = max(1, (height * 0.012f).roundToInt())
    val lFrac = ((left - padX).coerceAtLeast(0)).toFloat() / width.toFloat()
    val tFrac = ((top - padY).coerceAtLeast(0)).toFloat() / height.toFloat()
    val rFrac = ((right + 1 + padX).coerceAtMost(width)).toFloat() / width.toFloat()
    val bFrac = ((bottom + 1 + padY).coerceAtMost(height)).toFloat() / height.toFloat()

    val bounds = AapDetectedContentBounds(lFrac, tFrac, rFrac, bFrac)
    return if (bounds.hasSignificantPadding) bounds else null
}

private suspend fun captureAapSurfaceContentBounds(view: View): AapDetectedContentBounds? {
    val surfaceView = view as? SurfaceView ?: return null
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    if (!surfaceView.isAttachedToWindow) return null
    val svW = surfaceView.width
    val svH = surfaceView.height
    if (svW < 64 || svH < 64) return null
    val surface = surfaceView.holder?.surface ?: return null
    if (!surface.isValid) return null

    val maxDim = 160
    val scale = min(1f, maxDim.toFloat() / max(svW, svH).toFloat())
    val bmpW = (svW * scale).roundToInt().coerceIn(32, maxDim)
    val bmpH = (svH * scale).roundToInt().coerceIn(32, maxDim)
    val bitmap = runCatching { Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null

    val copyOk = withTimeoutOrNull(800L) {
        suspendCancellableCoroutine<Boolean> { cont ->
            try {
                PixelCopy.request(
                    surfaceView,
                    bitmap,
                    { result ->
                        if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                    },
                    Handler(Looper.getMainLooper())
                )
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(false)
            }
        }
    } ?: false

    if (!copyOk) {
        bitmap.recycle()
        return null
    }
    return try {
        val pixels = IntArray(bmpW * bmpH)
        bitmap.getPixels(pixels, 0, bmpW, 0, 0, bmpW, bmpH)
        withContext(Dispatchers.Default) {
            detectAapSurfaceContentBounds(pixels, bmpW, bmpH)
        }
    } finally {
        bitmap.recycle()
    }
}

/**
 * Custom clipping host container for embedded AAP SurfaceView that leaves single-finger touches
 * untouched (so plugin knobs/buttons work normally) while intercepting two-finger gestures for
 * smooth pinch-to-zoom (1x..3x) and two-finger panning with strict SurfaceView clipBounds.
 */
private class AapZoomableSurfaceHostView(context: Context) : FrameLayout(context) {
    private data class TwoFingerMetrics(val span: Float, val focusX: Float, val focusY: Float)

    private var surfaceChild: View? = null
    private var attachedSurfaceHolder: SurfaceHolder? = null
    private var baseWidthPx: Int = 0
    private var baseHeightPx: Int = 0
    private var panX: Float = 0f
    private var panY: Float = 0f
    private var isTwoFingerGesture: Boolean = false
    private var lastSpan: Float = 0f
    private var lastFocusX: Float = 0f
    private var lastFocusY: Float = 0f
    private var externalViewportClipInWindow: Rect? = null
    private var contentFitBounds: RectF? = null
    private var composeWindowOriginX: Int = Int.MIN_VALUE
    private var composeWindowOriginY: Int = Int.MIN_VALUE
    private var surfaceForceHidden: Boolean = false
    private val hostWindowLoc = IntArray(2)
    private var drawListenersAttached = false
    private val lastHardwareCrop = Rect(-1, -1, -1, -1)
    private var lastHardwareVisible: Boolean? = null

    private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
        if (surfaceChild != null) {
            applySurfaceTransform()
        }
        true
    }

    // Runs AFTER SurfaceView's own OnPreDrawListener so our hardware SurfaceControl crop
    // is committed last for the current VSync frame and never overwritten by SurfaceView.
    private val postPreDrawListener = ViewTreeObserver.OnDrawListener {
        if (surfaceChild != null) {
            applyHardwareSurfaceCrop(force = true)
        }
    }

    private val surfaceHolderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            applySurfaceTransform()
            post { applyHardwareSurfaceCrop(force = true) }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            applySurfaceTransform()
            post { applyHardwareSurfaceCrop(force = true) }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            lastHardwareVisible = null
        }
    }

    var twoFingerZoomEnabled: Boolean = true
    var currentScale: Float = 1f
        private set

    var onZoomChanged: ((Float) -> Unit)? = null
    var onSurfaceTouchDown: (() -> Unit)? = null

    init {
        clipChildren = true
        clipToPadding = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!drawListenersAttached && viewTreeObserver.isAlive) {
            viewTreeObserver.addOnPreDrawListener(preDrawListener)
            viewTreeObserver.addOnDrawListener(postPreDrawListener)
            drawListenersAttached = true
        }
        post { applySurfaceTransform() }
    }

    override fun onDetachedFromWindow() {
        if (drawListenersAttached && viewTreeObserver.isAlive) {
            viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            viewTreeObserver.removeOnDrawListener(postPreDrawListener)
            drawListenersAttached = false
        }
        attachedSurfaceHolder?.removeCallback(surfaceHolderCallback)
        attachedSurfaceHolder = null
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            onSurfaceTouchDown?.invoke()
        }
        return super.dispatchTouchEvent(ev)
    }

    fun setExternalViewportClip(rect: Rect?) {
        val changed = externalViewportClipInWindow != rect
        externalViewportClipInWindow = rect?.let { Rect(it) }
        if (changed) {
            applySurfaceTransform()
        }
    }

    fun setContentFitBounds(bounds: AapDetectedContentBounds?) {
        val nextRect = bounds?.let { RectF(it.leftFrac, it.topFrac, it.rightFrac, it.bottomFrac) }
        if (contentFitBounds != nextRect) {
            contentFitBounds = nextRect
            applySurfaceTransform()
        }
    }

    fun setComposeWindowOrigin(x: Int, y: Int) {
        if (composeWindowOriginX != x || composeWindowOriginY != y) {
            composeWindowOriginX = x
            composeWindowOriginY = y
            applySurfaceTransform()
        }
    }

    fun setSurfaceHidden(hidden: Boolean) {
        if (surfaceForceHidden != hidden) {
            surfaceForceHidden = hidden
            applySurfaceTransform()
        }
    }

    fun forceReapplyHardwareCrop() {
        applySurfaceTransform()
        applyHardwareSurfaceCrop(force = true)
    }

    fun attachSurface(view: View, baseW: Int, baseH: Int) {
        if (surfaceChild !== view) {
            attachedSurfaceHolder?.removeCallback(surfaceHolderCallback)
            attachedSurfaceHolder = null
            removeAllViews()
            (view.parent as? ViewGroup)?.removeView(view)
            surfaceChild = view
            if (view is SurfaceView) {
                attachedSurfaceHolder = view.holder
                view.holder.addCallback(surfaceHolderCallback)
            }
            baseWidthPx = baseW.coerceAtLeast(1)
            baseHeightPx = baseH.coerceAtLeast(1)
            val lp = LayoutParams(baseWidthPx, baseHeightPx, Gravity.TOP or Gravity.START)
            addView(view, lp)
            applySurfaceTransform()
        } else {
            updateBaseSize(baseW, baseH)
        }
    }

    fun updateBaseSize(baseW: Int, baseH: Int) {
        val safeW = baseW.coerceAtLeast(1)
        val safeH = baseH.coerceAtLeast(1)
        if (baseWidthPx != safeW || baseHeightPx != safeH) {
            baseWidthPx = safeW
            baseHeightPx = safeH
            applySurfaceTransform()
        }
    }

    fun resetZoom() {
        val changed = currentScale != 1f || panX != 0f || panY != 0f
        currentScale = 1f
        panX = 0f
        panY = 0f
        applySurfaceTransform()
        if (changed) {
            onZoomChanged?.invoke(1f)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applySurfaceTransform()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!twoFingerZoomEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isTwoFingerGesture = false
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount >= 2) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    isTwoFingerGesture = true
                    val m = computeTwoFingerMetrics(ev)
                    lastSpan = m.span
                    lastFocusX = m.focusX
                    lastFocusY = m.focusY
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount >= 2) {
                    if (!isTwoFingerGesture) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                        isTwoFingerGesture = true
                        val m = computeTwoFingerMetrics(ev)
                        lastSpan = m.span
                        lastFocusX = m.focusX
                        lastFocusY = m.focusY
                    }
                    return true
                }
                return isTwoFingerGesture
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasTwoFinger = isTwoFingerGesture
                isTwoFingerGesture = false
                lastSpan = 0f
                parent?.requestDisallowInterceptTouchEvent(false)
                return wasTwoFinger
            }
        }
        return isTwoFingerGesture
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount >= 2) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    isTwoFingerGesture = true
                    val m = computeTwoFingerMetrics(ev)
                    lastSpan = m.span
                    lastFocusX = m.focusX
                    lastFocusY = m.focusY
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (isTwoFingerGesture && ev.pointerCount >= 2) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val m = computeTwoFingerMetrics(ev)
                    if (lastSpan > 8f && m.span > 8f) {
                        val ratio = (m.span / lastSpan).coerceIn(0.75f, 1.35f)
                        currentScale = (currentScale * ratio).coerceIn(1f, 3f)
                    }
                    panX += (m.focusX - lastFocusX)
                    panY += (m.focusY - lastFocusY)
                    lastSpan = m.span
                    lastFocusX = m.focusX
                    lastFocusY = m.focusY
                    applySurfaceTransform()
                    onZoomChanged?.invoke(currentScale)
                    return true
                }
                return isTwoFingerGesture
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (ev.pointerCount - 1 >= 2) {
                    val m = computeTwoFingerMetrics(ev, skipIndex = ev.actionIndex)
                    lastSpan = m.span
                    lastFocusX = m.focusX
                    lastFocusY = m.focusY
                } else {
                    lastSpan = 0f
                }
                return isTwoFingerGesture
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTwoFingerGesture = false
                lastSpan = 0f
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return isTwoFingerGesture || super.onTouchEvent(ev)
    }

    private fun computeTwoFingerMetrics(ev: MotionEvent, skipIndex: Int = -1): TwoFingerMetrics {
        var i0 = -1
        var i1 = -1
        for (i in 0 until ev.pointerCount) {
            if (i == skipIndex) continue
            if (i0 < 0) i0 = i else {
                i1 = i
                break
            }
        }
        if (i0 < 0 || i1 < 0) return TwoFingerMetrics(0f, lastFocusX, lastFocusY)
        val x0 = ev.getX(i0)
        val y0 = ev.getY(i0)
        val x1 = ev.getX(i1)
        val y1 = ev.getY(i1)
        val span = hypot(x1 - x0, y1 - y0)
        return TwoFingerMetrics(span, (x0 + x1) * 0.5f, (y0 + y1) * 0.5f)
    }

    private var pendingCropL: Int = 0
    private var pendingCropT: Int = 0
    private var pendingCropR: Int = 0
    private var pendingCropB: Int = 0
    private var pendingVisible: Boolean = true

    private fun applySurfaceTransform() {
        val child = surfaceChild ?: return
        val safeBaseW = baseWidthPx.coerceAtLeast(1)
        val safeBaseH = baseHeightPx.coerceAtLeast(1)
        val hostW = if (width > 0) width else safeBaseW
        val hostH = if (height > 0) height else safeBaseH

        val effScale = if (twoFingerZoomEnabled) currentScale else 1f
        val fitRect = contentFitBounds
        val fitScale = if (fitRect != null) {
            val cw = (fitRect.right - fitRect.left).coerceIn(0.25f, 1f)
            val ch = (fitRect.bottom - fitRect.top).coerceIn(0.25f, 1f)
            min(hostW.toFloat() / (safeBaseW * cw), hostH.toFloat() / (safeBaseH * ch)).coerceIn(1f, 2.25f)
        } else {
            1f
        }
        val totalScale = effScale * fitScale
        val scaledW = (safeBaseW * totalScale).roundToInt().coerceAtLeast(1)
        val scaledH = (safeBaseH * totalScale).roundToInt().coerceAtLeast(1)

        val maxPanX = ((scaledW - hostW) * 0.5f).coerceAtLeast(0f)
        val maxPanY = ((scaledH - hostH) * 0.5f).coerceAtLeast(0f)
        if (twoFingerZoomEnabled) {
            panX = panX.coerceIn(-maxPanX, maxPanX)
            panY = panY.coerceIn(-maxPanY, maxPanY)
        } else {
            panX = 0f
            panY = 0f
        }

        val existingLp = child.layoutParams as? LayoutParams
        if (existingLp == null || existingLp.width != scaledW || existingLp.height != scaledH) {
            child.layoutParams = LayoutParams(scaledW, scaledH, Gravity.TOP or Gravity.START)
            child.requestLayout()
        }

        val fitCenterX = if (fitRect != null) ((fitRect.left + fitRect.right) * 0.5f) * scaledW else scaledW * 0.5f
        val fitCenterY = if (fitRect != null) ((fitRect.top + fitRect.bottom) * 0.5f) * scaledH else scaledH * 0.5f
        val tx = (hostW * 0.5f - fitCenterX) + panX
        val ty = (hostH * 0.5f - fitCenterY) + panY
        child.translationX = tx
        child.translationY = ty

        var clipL = (-tx).roundToInt().coerceIn(0, scaledW)
        var clipT = (-ty).roundToInt().coerceIn(0, scaledH)
        var clipR = (hostW - tx).roundToInt().coerceIn(clipL, scaledW)
        var clipB = (hostH - ty).roundToInt().coerceIn(clipT, scaledH)

        val extClip = externalViewportClipInWindow
        if (extClip != null && isAttachedToWindow) {
            getLocationInWindow(hostWindowLoc)
            val winX = if (composeWindowOriginX != Int.MIN_VALUE) composeWindowOriginX else hostWindowLoc[0]
            val winY = if (composeWindowOriginY != Int.MIN_VALUE) composeWindowOriginY else hostWindowLoc[1]
            val childWinLeft = winX + tx
            val childWinTop = winY + ty
            val vpL = (extClip.left - childWinLeft).roundToInt()
            val vpT = (extClip.top - childWinTop).roundToInt()
            val vpR = (extClip.right - childWinLeft).roundToInt()
            val vpB = (extClip.bottom - childWinTop).roundToInt()
            clipL = maxOf(clipL, vpL).coerceIn(0, scaledW)
            clipT = maxOf(clipT, vpT).coerceIn(0, scaledH)
            clipR = minOf(clipR, vpR).coerceIn(clipL, scaledW)
            clipB = minOf(clipB, vpB).coerceIn(clipT, scaledH)
        }

        val visible = !surfaceForceHidden && (clipR - clipL > 2) && (clipB - clipT > 2)
        pendingCropL = if (visible) clipL else 0
        pendingCropT = if (visible) clipT else 0
        pendingCropR = if (visible) clipR else 0
        pendingCropB = if (visible) clipB else 0
        pendingVisible = visible

        if (!visible) {
            if (child.visibility != View.INVISIBLE) {
                child.visibility = View.INVISIBLE
            }
            child.clipBounds = Rect(0, 0, 0, 0)
        } else {
            if (child.visibility != View.VISIBLE) {
                child.visibility = View.VISIBLE
            }
            child.clipBounds = Rect(clipL, clipT, clipR, clipB)
        }
        applyHardwareSurfaceCrop(force = false)
    }

    private fun applyHardwareSurfaceCrop(force: Boolean) {
        val sv = surfaceChild as? SurfaceView ?: return
        if (!sv.isAttachedToWindow) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return

        val cropRect = Rect(pendingCropL, pendingCropT, pendingCropR, pendingCropB)
        if (!force && lastHardwareVisible == pendingVisible && lastHardwareCrop == cropRect) {
            return
        }
        lastHardwareVisible = pendingVisible
        lastHardwareCrop.set(cropRect)

        runCatching {
            val svSc = sv.surfaceControl
            val pkgSc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                sv.childSurfacePackage?.surfaceControl
            } else {
                null
            }
            val hasSvSc = svSc != null && svSc.isValid
            val hasPkgSc = pkgSc != null && pkgSc.isValid
            if (!hasSvSc && !hasPkgSc) return

            val tx = SurfaceControl.Transaction()
            try {
                if (hasSvSc) {
                    tx.setVisibility(svSc, pendingVisible)
                    tx.setCrop(svSc, cropRect)
                }
                if (hasPkgSc) {
                    tx.setVisibility(pkgSc, pendingVisible)
                    tx.setCrop(pkgSc, cropRect)
                }
                val rootSc = sv.rootSurfaceControl
                if (rootSc != null) {
                    rootSc.applyTransactionOnDraw(tx)
                } else {
                    tx.apply()
                }
            } finally {
                tx.close()
            }
        }
    }
}

/**
 * Reusable embedded surface host pane for AAP v0.12.2 native plugin GUIs rendered out-of-process
 * via `AudioPluginViewService` + `SurfaceControlViewHost` (`AudioPluginSurfaceControlClient`).
 *
 * NOTE: Because `AudioPluginSurfaceView` calls `setZOrderOnTop(true)`, callers MUST keep chrome
 * outside this pane and unmount `AapEmbeddedSurfacePane` whenever overlays/modals/sheets cover it.
 */
@Composable
fun AapEmbeddedSurfacePane(
    target: AapHostManager.AapGuiTarget,
    language: AppLanguage,
    compactMode: Boolean = false,
    enableTwoFingerZoomPan: Boolean = false,
    externalViewportClipInWindow: Rect? = null,
    surfaceHidden: Boolean = false,
    autoFitEpoch: Int = 0,
    zoomScale: Float = 1f,
    onZoomScaleChange: (Float) -> Unit = {},
    onSurfaceTouchDown: () -> Unit = {},
    onPreferredSizeResolved: (widthPx: Int, heightPx: Int) -> Unit = { _, _ -> },
    onConnectionStateChange: (connected: Boolean, error: String?) -> Unit = { _, _ -> },
    onLaunchExternalActivity: () -> Boolean = { false },
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val context = LocalContext.current
    val density = LocalDensity.current
    val canEmbedSurface = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    val latestOnPreferredSizeResolved by rememberUpdatedState(onPreferredSizeResolved)
    val latestOnConnectionStateChange by rememberUpdatedState(onConnectionStateChange)
    val latestOnLaunchExternal by rememberUpdatedState(onLaunchExternalActivity)
    val latestOnZoomScaleChange by rememberUpdatedState(onZoomScaleChange)
    val latestOnSurfaceTouchDown by rememberUpdatedState(onSurfaceTouchDown)

    var hostWinX by remember(target) { mutableIntStateOf(Int.MIN_VALUE) }
    var hostWinY by remember(target) { mutableIntStateOf(Int.MIN_VALUE) }

    var isConnected by remember(target) { mutableStateOf(false) }
    var isConnecting by remember(target) { mutableStateOf(canEmbedSurface) }
    var errorMessage by remember(target) { mutableStateOf<String?>(null) }
    var preferredW by remember(target) { mutableIntStateOf(0) }
    var preferredH by remember(target) { mutableIntStateOf(0) }
    var intrinsicPreferredLocked by remember(target) { mutableStateOf(false) }
    var lastRequestedW by remember(target) { mutableIntStateOf(0) }
    var lastRequestedH by remember(target) { mutableIntStateOf(0) }
    var prevExternalZoomScale by remember(target) { mutableFloatStateOf(zoomScale) }
    var detectedContentBounds by remember(target) { mutableStateOf<AapDetectedContentBounds?>(null) }

    val surfaceClient = remember(target, canEmbedSurface) {
        if (canEmbedSurface) {
            runCatching { AudioPluginHostHelper.createSurfaceControl(context) }.getOrNull()
        } else {
            null
        }
    }
    val surfaceView = remember(surfaceClient) {
        surfaceClient?.surfaceView
    }

    var surfaceViewAttached by remember(surfaceClient, target) { mutableStateOf(false) }
    var surfaceAttachEpoch by remember(surfaceClient, target) { mutableIntStateOf(0) }

    LaunchedEffect(target, isConnected, errorMessage) {
        latestOnConnectionStateChange(isConnected, errorMessage)
    }

    DisposableEffect(surfaceClient, target) {
        val attachListener = if (surfaceView != null) {
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    surfaceViewAttached = true
                    surfaceAttachEpoch++
                }

                override fun onViewDetachedFromWindow(v: View) {
                    surfaceViewAttached = false
                    // Moving the plugin pane between floating and docked states temporarily
                    // detaches AudioPluginSurfaceView, which makes AAP release its SurfacePackage
                    // and disconnectRemoteUI(). Reset connection flags so re-attach reconnects cleanly.
                    isConnected = false
                    isConnecting = true
                    errorMessage = null
                    lastRequestedW = 0
                    lastRequestedH = 0
                }
            }
        } else null
        if (surfaceClient != null && surfaceView != null) {
            surfaceViewAttached = surfaceView.isAttachedToWindow && surfaceView.display != null
            if (attachListener != null) {
                surfaceView.addOnAttachStateChangeListener(attachListener)
            }
            val onConnected: () -> Unit = {
                isConnected = true
                isConnecting = false
                errorMessage = null
            }
            val onContentSize: (Int, Int) -> Unit = { w, h ->
                if (w > 0 && h > 0 && !intrinsicPreferredLocked) {
                    intrinsicPreferredLocked = true
                    preferredW = w
                    preferredH = h
                    latestOnPreferredSizeResolved(w, h)
                }
            }
            surfaceClient.connectedListeners.add(onConnected)
            surfaceClient.contentSizeChangedListeners.add(onContentSize)
        }
        onDispose {
            if (surfaceView != null && attachListener != null) {
                surfaceView.removeOnAttachStateChangeListener(attachListener)
            }
            runCatching { surfaceClient?.close() }
            latestOnConnectionStateChange(false, null)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .background(Color(0xFF0C0E13))
            .padding(0.dp),
        contentAlignment = Alignment.Center
    ) {
        val availW = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val availH = with(density) { maxHeight.roundToPx() }.coerceAtLeast(1)
        val latestAvailW by rememberUpdatedState(availW)
        val latestAvailH by rememberUpdatedState(availH)

        val minTargetW = (if (compactMode) 120 else 200).coerceAtMost(availW)
        val minTargetH = (if (compactMode) 90 else 160).coerceAtMost(availH)

        val (targetW, targetH) = remember(availW, availH, preferredW, preferredH, minTargetW, minTargetH) {
            if (preferredW > 0 && preferredH > 0) {
                val scale = min(availW.toFloat() / preferredW.toFloat(), availH.toFloat() / preferredH.toFloat())
                val w = (preferredW * scale).roundToInt().coerceIn(minTargetW, availW)
                val h = (preferredH * scale).roundToInt().coerceIn(minTargetH, availH)
                w to h
            } else {
                availW to availH
            }
        }

        if (!canEmbedSurface || surfaceClient == null || surfaceView == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(if (compactMode) 10.dp else 20.dp)
            ) {
                Text(
                    text = if (isZh) "当前系统版本不支持内嵌 AAP 原生界面（需 Android 11+）"
                    else "Embedded AAP native GUI requires Android 11+ (API 30+)",
                    color = p.textSecondary,
                    fontSize = if (compactMode) 10.sp else 12.sp
                )
            }
        } else {
            val widthDp = with(density) { targetW.toDp() }
            val heightDp = with(density) { targetH.toDp() }

            LaunchedEffect(surfaceClient, target, surfaceAttachEpoch) {
                isConnecting = true
                errorMessage = null

                // Wait until the SurfaceView is attached to the host window with a valid Display
                var waited = 0
                while (waited < 80 && (!surfaceView.isAttachedToWindow || surfaceView.display == null)) {
                    delay(20L)
                    waited++
                }
                if (!surfaceView.isAttachedToWindow || surfaceView.display == null) {
                    isConnecting = false
                    errorMessage = if (isZh) {
                        "插件视图挂载超时，请重试或点击“外部窗口”"
                    } else {
                        "Timed out attaching plugin surface; retry or tap External"
                    }
                    return@LaunchedEffect
                }
                // Let the newly attached SurfaceView complete its first layout/frame before binding
                // SurfaceControlViewHost, avoiding a race with previous reparent detach cleanup.
                delay(16L)
                if (!surfaceView.isAttachedToWindow || surfaceView.display == null) return@LaunchedEffect

                // Query plugin's preferred GUI dimensions (non-fatal if plugin doesn't report one)
                val pref = runCatching {
                    withTimeoutOrNull(2500L) {
                        surfaceClient.getPreferredSizeNoHandler(
                            target.packageName,
                            target.pluginId,
                            target.instanceId
                        )
                    }
                }.getOrNull()
                if (pref != null && pref.size >= 2 && pref[0] > 0 && pref[1] > 0) {
                    preferredW = pref[0]
                    preferredH = pref[1]
                    intrinsicPreferredLocked = true
                    latestOnPreferredSizeResolved(pref[0], pref[1])
                    // Allow one frame for auto-fitting container to apply preferred dimensions
                    delay(32L)
                }

                val curAvailW = latestAvailW.coerceAtLeast(1)
                val curAvailH = latestAvailH.coerceAtLeast(1)
                val curMinW = (if (compactMode) 120 else 200).coerceAtMost(curAvailW)
                val curMinH = (if (compactMode) 90 else 160).coerceAtMost(curAvailH)

                val initW = if (preferredW > 0 && preferredH > 0) {
                    val s = min(curAvailW.toFloat() / preferredW.toFloat(), curAvailH.toFloat() / preferredH.toFloat())
                    (preferredW * s).roundToInt().coerceIn(curMinW, curAvailW)
                } else curAvailW
                val initH = if (preferredW > 0 && preferredH > 0) {
                    val s = min(curAvailW.toFloat() / preferredW.toFloat(), curAvailH.toFloat() / preferredH.toFloat())
                    (preferredH * s).roundToInt().coerceIn(curMinH, curAvailH)
                } else curAvailH

                lastRequestedW = initW
                lastRequestedH = initH

                val connectRes = runCatching {
                    withTimeoutOrNull(6000L) {
                        surfaceClient.connectUI(
                            target.packageName,
                            target.pluginId,
                            target.instanceId,
                            initW,
                            initH
                        )
                        true
                    } ?: false
                }
                if (connectRes.isFailure) {
                    isConnecting = false
                    val msg = connectRes.exceptionOrNull()?.message ?: "unknown error"
                    errorMessage = if (isZh) {
                        "无法连接 AAP 插件原生界面：$msg"
                    } else {
                        "Could not connect to AAP native GUI: $msg"
                    }
                } else if (connectRes.getOrNull() == false && !isConnected) {
                    isConnecting = false
                    errorMessage = if (isZh) {
                        "AAP 插件界面服务未响应，可尝试点击“外部窗口”"
                    } else {
                        "AAP plugin view service did not respond; try External"
                    }
                } else {
                    // Give SurfacePackage callback a brief grace period to arrive
                    var grace = 0
                    while (grace < 50 && !isConnected) {
                        delay(100L)
                        grace++
                    }
                    if (!isConnected) {
                        isConnecting = false
                        errorMessage = if (isZh) {
                            "插件未返回原生画面（可能未实现 AudioPluginViewFactory），可尝试“外部窗口”或机架旋钮"
                        } else {
                            "Plugin did not return a native surface; try External or rack knobs"
                        }
                    }
                }
            }

            // Dynamically resize remote SurfaceControlViewHost once bounds or preferred size settle (4px hysteresis)
            LaunchedEffect(isConnected, targetW, targetH) {
                if (isConnected && (abs(targetW - lastRequestedW) > 4 || abs(targetH - lastRequestedH) > 4) && targetW > 64 && targetH > 64) {
                    delay(48L)
                    lastRequestedW = targetW
                    lastRequestedH = targetH
                    runCatching {
                        surfaceClient.resizeUI(target.instanceId, targetW, targetH)
                    }
                }
            }

            // Upgraded Auto-Fit: PixelCopy probe detects both edge content insets and large flat-color
            // padding slabs (e.g. DEX plugins that pad with solid color after upscaling).
            // Stage 1 refines preferredW/preferredH to tighten the container; Stage 2 applies hardware-cropped
            // smart zoom-fit if flat-color padding persists after the plugin resizes.
            LaunchedEffect(target, isConnected, surfaceHidden, autoFitEpoch) {
                if (!isConnected || surfaceHidden) return@LaunchedEffect
                detectedContentBounds = null
                delay(420L)
                var firstBounds: AapDetectedContentBounds? = null
                for (attempt in 0 until 3) {
                    val b = captureAapSurfaceContentBounds(surfaceView)
                    if (b != null) {
                        firstBounds = b
                        break
                    }
                    delay(320L)
                }
                if (firstBounds != null) {
                    val svW = surfaceView.width.coerceAtLeast(64)
                    val svH = surfaceView.height.coerceAtLeast(64)
                    val contentW = (svW * firstBounds.widthFrac).roundToInt().coerceAtLeast(160)
                    val contentH = (svH * firstBounds.heightFrac).roundToInt().coerceAtLeast(120)
                    val sizeChanged = abs(contentW - preferredW) > 12 || abs(contentH - preferredH) > 12
                    if (sizeChanged) {
                        preferredW = contentW
                        preferredH = contentH
                        intrinsicPreferredLocked = true
                        latestOnPreferredSizeResolved(contentW, contentH)
                        // Wait for container & remote surface resize to settle, then verify if padding remains
                        delay(520L)
                        val residual = captureAapSurfaceContentBounds(surfaceView)
                        if (residual != null && residual.hasSignificantPadding) {
                            detectedContentBounds = residual
                        }
                    } else {
                        detectedContentBounds = firstBounds
                    }
                }
            }

            if (errorMessage == null) {
                val hostModifier = if (enableTwoFingerZoomPan || detectedContentBounds != null) {
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            val bw = coords.boundsInWindow()
                            hostWinX = bw.left.roundToInt()
                            hostWinY = bw.top.roundToInt()
                        }
                } else {
                    Modifier
                        .size(widthDp, heightDp)
                        .onGloballyPositioned { coords ->
                            val bw = coords.boundsInWindow()
                            hostWinX = bw.left.roundToInt()
                            hostWinY = bw.top.roundToInt()
                        }
                }
                AndroidView(
                    factory = { ctx ->
                        AapZoomableSurfaceHostView(ctx).apply {
                            twoFingerZoomEnabled = enableTwoFingerZoomPan
                            onZoomChanged = { sc -> latestOnZoomScaleChange(sc) }
                            this.onSurfaceTouchDown = { latestOnSurfaceTouchDown() }
                            setExternalViewportClip(externalViewportClipInWindow)
                            setContentFitBounds(detectedContentBounds)
                            if (hostWinX != Int.MIN_VALUE && hostWinY != Int.MIN_VALUE) {
                                setComposeWindowOrigin(hostWinX, hostWinY)
                            }
                            setSurfaceHidden(surfaceHidden)
                            attachSurface(surfaceView, targetW, targetH)
                        }
                    },
                    update = { host ->
                        host.twoFingerZoomEnabled = enableTwoFingerZoomPan
                        host.onZoomChanged = { sc -> latestOnZoomScaleChange(sc) }
                        host.onSurfaceTouchDown = { latestOnSurfaceTouchDown() }
                        host.setExternalViewportClip(externalViewportClipInWindow)
                        host.setContentFitBounds(detectedContentBounds)
                        if (hostWinX != Int.MIN_VALUE && hostWinY != Int.MIN_VALUE) {
                            host.setComposeWindowOrigin(hostWinX, hostWinY)
                        }
                        host.setSurfaceHidden(surfaceHidden)
                        host.attachSurface(surfaceView, targetW, targetH)
                        if (isConnected) {
                            host.forceReapplyHardwareCrop()
                        }
                        if (enableTwoFingerZoomPan && zoomScale <= 1.001f && prevExternalZoomScale > 1.001f && host.currentScale > 1.001f) {
                            host.resetZoom()
                        }
                        prevExternalZoomScale = zoomScale
                    },
                    modifier = hostModifier
                )
            }

            if (isConnecting && !isConnected && errorMessage == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 10.dp)
                ) {
                    CircularProgressIndicator(
                        color = p.accentPrimary,
                        strokeWidth = if (compactMode) 2.dp else 2.5.dp,
                        modifier = Modifier.size(if (compactMode) 20.dp else 28.dp)
                    )
                    Text(
                        text = if (isZh) "正在连接 ${target.displayName} 原生界面…" else "Connecting to ${target.displayName} GUI…",
                        color = p.textSecondary,
                        fontSize = if (compactMode) 10.sp else 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            errorMessage?.let { err ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compactMode) 8.dp else 12.dp),
                    modifier = Modifier.padding(if (compactMode) 10.dp else 20.dp)
                ) {
                    Text(
                        text = err,
                        color = p.textSecondary,
                        fontSize = if (compactMode) 10.sp else 12.sp,
                        maxLines = if (compactMode) 3 else 5,
                        overflow = TextOverflow.Ellipsis
                    )
                    Box(
                        modifier = Modifier
                            .clip(StudioRoundedShape(8.dp))
                            .background(p.accentPrimary)
                            .clickable {
                                latestOnLaunchExternal()
                            }
                            .padding(
                                horizontal = if (compactMode) 10.dp else 14.dp,
                                vertical = if (compactMode) 5.dp else 8.dp
                            )
                    ) {
                        Text(
                            text = if (isZh) "外部窗口打开" else "Open External",
                            color = p.onAccent,
                            fontSize = if (compactMode) 10.sp else 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

/**
 * Auto-fitting, draggable & freely resizable in-app floating window for AAP v0.12.2 native plugin GUIs.
 *
 * Supports both non-blocking Free Floating mode (`allowOutsideTouch = true`, default) where outside
 * touches pass directly to the DAW workspace, and Modal mode (`allowOutsideTouch = false`) wrapped in
 * a dimmed `Dialog`. Keeps chrome strictly outside the SurfaceView region so `setZOrderOnTop(true)`
 * never interferes with window controls, dragging, resizing, or preset switching.
 */
@Composable
fun AapPluginGuiDialog(
    target: AapHostManager.AapGuiTarget,
    language: AppLanguage,
    allowOutsideTouch: Boolean = true,
    useIndependentPopup: Boolean = false,
    initialOffsetXPx: Float = 0f,
    initialOffsetYPx: Float = 0f,
    isFocusedWindow: Boolean = true,
    focusEpoch: Int = 0,
    onRequestFocus: () -> Unit = {},
    suspendSurface: Boolean = false,
    onToggleAllowOutsideTouch: (Boolean) -> Unit = {},
    presets: List<AapHostManager.AapPresetInfo> = emptyList(),
    currentPresetIndex: Int = -1,
    currentPresetName: String = "",
    onSelectPreset: (Int) -> Unit = {},
    onReloadKeepParams: () -> Unit = {},
    onLiveSyncParameters: () -> Unit = {},
    onLaunchExternalActivity: () -> Boolean,
    onSyncParametersAfterClose: () -> Unit,
    onDismiss: () -> Unit
) {
    val isZh = language == AppLanguage.ZH_CN

    val latestOnSyncAfterClose by rememberUpdatedState(onSyncParametersAfterClose)
    val latestOnLiveSync by rememberUpdatedState(onLiveSyncParameters)

    var isConnected by remember(target) { mutableStateOf(false) }
    var errorMessage by remember(target) { mutableStateOf<String?>(null) }
    var preferredW by remember(target) { mutableIntStateOf(0) }
    var preferredH by remember(target) { mutableIntStateOf(0) }

    var isMaximized by remember(target) { mutableStateOf(false) }
    var hasManualResize by remember(target) { mutableStateOf(false) }
    var userWidthDp by remember(target) { mutableFloatStateOf(0f) }
    var userHeightDp by remember(target) { mutableFloatStateOf(0f) }
    var offsetX by remember(target) { mutableFloatStateOf(initialOffsetXPx) }
    var offsetY by remember(target) { mutableFloatStateOf(initialOffsetYPx) }
    var presetMenuOpen by remember(target) { mutableStateOf(false) }
    var autoFitEpoch by remember(target) { mutableIntStateOf(0) }

    // Sync parameters back when dialog closes
    DisposableEffect(target) {
        onDispose {
            latestOnSyncAfterClose()
        }
    }

    // Real-time parameter polling while native AAP GUI is open and connected (throttled to 600ms)
    LaunchedEffect(target, isConnected, suspendSurface) {
        if (!isConnected || suspendSurface) return@LaunchedEffect
        while (isActive) {
            delay(600L)
            latestOnLiveSync()
        }
    }

    val resolvedPresetLabel = remember(presets, currentPresetIndex, currentPresetName, isZh) {
        currentPresetName.takeIf { it.isNotBlank() }
            ?: presets.firstOrNull { it.index == currentPresetIndex }?.name
            ?: if (isZh) "预设 (${presets.size})" else "Presets (${presets.size})"
    }

    val renderContent: @Composable () -> Unit = {
        AapFloatingWindowContent(
            target = target,
            language = language,
            allowOutsideTouch = allowOutsideTouch,
            useIndependentPopup = allowOutsideTouch && useIndependentPopup,
            isFocusedWindow = isFocusedWindow,
            focusEpoch = focusEpoch,
            onRequestFocus = onRequestFocus,
            suspendSurface = suspendSurface,
            onToggleAllowOutsideTouch = onToggleAllowOutsideTouch,
            presets = presets,
            currentPresetIndex = currentPresetIndex,
            resolvedPresetLabel = resolvedPresetLabel,
            isConnected = isConnected,
            errorMessage = errorMessage,
            preferredW = preferredW,
            preferredH = preferredH,
            isMaximized = isMaximized,
            hasManualResize = hasManualResize,
            userWidthDp = userWidthDp,
            userHeightDp = userHeightDp,
            offsetX = offsetX,
            offsetY = offsetY,
            presetMenuOpen = presetMenuOpen,
            autoFitEpoch = autoFitEpoch,
            onPreferredSizeResolved = { w, h ->
                if (w > 0 && h > 0) {
                    preferredW = w
                    preferredH = h
                }
            },
            onConnectionStateChange = { connected, err ->
                isConnected = connected
                errorMessage = err
            },
            onErrorMessage = { err -> errorMessage = err },
            onPresetMenuOpenChange = { presetMenuOpen = it },
            onToggleMaximized = { isMaximized = !isMaximized },
            onResetAutoFit = {
                isMaximized = false
                hasManualResize = false
                userWidthDp = 0f
                userHeightDp = 0f
                offsetX = 0f
                offsetY = 0f
                autoFitEpoch++
            },
            onOffsetChange = { nx, ny ->
                offsetX = nx
                offsetY = ny
            },
            onBeginManualResize = { startW, startH, resetOffset ->
                if (resetOffset) {
                    offsetX = 0f
                    offsetY = 0f
                }
                userWidthDp = startW
                userHeightDp = startH
                isMaximized = false
                hasManualResize = true
            },
            onManualResizeStep = { nextW, nextH, nextOffX, nextOffY ->
                userWidthDp = nextW
                userHeightDp = nextH
                offsetX = nextOffX
                offsetY = nextOffY
            },
            onSelectPreset = onSelectPreset,
            onReloadKeepParams = onReloadKeepParams,
            onLaunchExternalActivity = onLaunchExternalActivity,
            onDismiss = onDismiss
        )
    }

    // When suspended due to an active overlay/modal/popover, hide the ENTIRE floating window
    // frame, background, and Popup so nothing floats above overlays, while keeping this composable
    // alive in the tree to preserve window position, size, and open state.
    if (suspendSurface) {
        return
    }

    if (allowOutsideTouch) {
        // Free Floating Window mode: no Dialog wrapper and no outer touch-blocking modifier so
        // taps outside the floating window pass freely to Transport, Arrangement, Piano, DeviceRack, etc.
        Box(modifier = Modifier.fillMaxSize()) {
            renderContent()
        }
    } else {
        // Modal mode: wrapped in Dialog with subtle dimmed scrim blocking outside touches.
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.25f))
            ) {
                renderContent()
            }
        }
    }
}

@Composable
private fun AapFloatingWindowContent(
    target: AapHostManager.AapGuiTarget,
    language: AppLanguage,
    allowOutsideTouch: Boolean,
    useIndependentPopup: Boolean = false,
    isFocusedWindow: Boolean = true,
    focusEpoch: Int = 0,
    onRequestFocus: () -> Unit = {},
    suspendSurface: Boolean,
    onToggleAllowOutsideTouch: (Boolean) -> Unit,
    presets: List<AapHostManager.AapPresetInfo>,
    currentPresetIndex: Int,
    resolvedPresetLabel: String,
    isConnected: Boolean,
    errorMessage: String?,
    preferredW: Int,
    preferredH: Int,
    isMaximized: Boolean,
    hasManualResize: Boolean,
    userWidthDp: Float,
    userHeightDp: Float,
    offsetX: Float,
    offsetY: Float,
    presetMenuOpen: Boolean,
    autoFitEpoch: Int = 0,
    onPreferredSizeResolved: (Int, Int) -> Unit,
    onConnectionStateChange: (Boolean, String?) -> Unit,
    onErrorMessage: (String) -> Unit,
    onPresetMenuOpenChange: (Boolean) -> Unit,
    onToggleMaximized: () -> Unit,
    onResetAutoFit: () -> Unit,
    onOffsetChange: (Float, Float) -> Unit,
    onBeginManualResize: (startW: Float, startH: Float, resetOffset: Boolean) -> Unit,
    onManualResizeStep: (nextW: Float, nextH: Float, nextOffX: Float, nextOffY: Float) -> Unit,
    onSelectPreset: (Int) -> Unit,
    onReloadKeepParams: () -> Unit,
    onLaunchExternalActivity: () -> Boolean,
    onDismiss: () -> Unit
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val screenWPx = with(density) { maxWidth.toPx() }
        val screenHPx = with(density) { maxHeight.toPx() }

        val headerHeightDp = 42f
        val footerHeightDp = 0f
        val borderInsetDp = 2.dp
        val borderChromePx = with(density) { (borderInsetDp * 2).toPx() }
        val chromeHPx = borderChromePx
        val chromeVPx = with(density) { (headerHeightDp + footerHeightDp).dp.toPx() } + borderChromePx

        val outerMarginPx = with(density) { 24.dp.toPx() }
        val maxWinWPx = (screenWPx - outerMarginPx).coerceAtLeast(with(density) { 240.dp.toPx() })
        val maxWinHPx = (screenHPx - outerMarginPx).coerceAtLeast(with(density) { 200.dp.toPx() })
        val maxWinWDp = with(density) { maxWinWPx.toDp().value }
        val maxWinHDp = with(density) { maxWinHPx.toDp().value }
        val minDragWDp = 340f.coerceAtMost(maxWinWDp)
        val minDragHDp = 240f.coerceAtMost(maxWinHDp)
        val minAutoWDp = 360f.coerceAtMost(maxWinWDp)
        val minAutoHDp = 260f.coerceAtMost(maxWinHDp)
        val minAutoWPx = with(density) { minAutoWDp.dp.toPx() }
        val minAutoHPx = with(density) { minAutoHDp.dp.toPx() }

        // Auto-fit window size computed strictly in pixels and converted once to dp
        val (autoFitWDp, autoFitHDp) = remember(
            preferredW,
            preferredH,
            screenWPx,
            screenHPx,
            chromeHPx,
            chromeVPx,
            maxWinWPx,
            maxWinHPx,
            minAutoWPx,
            minAutoHPx,
            density
        ) {
            if (preferredW > 0 && preferredH > 0) {
                val maxContentWPx = (maxWinWPx - chromeHPx).coerceAtLeast(with(density) { 180.dp.toPx() })
                val maxContentHPx = (maxWinHPx - chromeVPx).coerceAtLeast(with(density) { 140.dp.toPx() })
                val fitScale = min(1f, min(maxContentWPx / preferredW.toFloat(), maxContentHPx / preferredH.toFloat()))
                val targetWPx = (preferredW.toFloat() * fitScale + chromeHPx).coerceIn(minAutoWPx, maxWinWPx)
                val targetHPx = (preferredH.toFloat() * fitScale + chromeVPx).coerceIn(minAutoHPx, maxWinHPx)
                with(density) { targetWPx.toDp().value to targetHPx.toDp().value }
            } else {
                val defaultWPx = (screenWPx * 0.78f).coerceIn(minAutoWPx, maxWinWPx)
                val defaultHPx = (screenHPx * 0.78f).coerceIn(minAutoHPx, maxWinHPx)
                with(density) { defaultWPx.toDp().value to defaultHPx.toDp().value }
            }
        }

        val winWDp = when {
            isMaximized -> maxWinWDp
            hasManualResize && userWidthDp > 0f -> userWidthDp.coerceIn(minDragWDp, maxWinWDp)
            else -> autoFitWDp
        }
        val winHDp = when {
            isMaximized -> maxWinHDp
            hasManualResize && userHeightDp > 0f -> userHeightDp.coerceIn(minDragHDp, maxWinHDp)
            else -> autoFitHDp
        }

        val winWPx = with(density) { winWDp.dp.toPx() }
        val winHPx = with(density) { winHDp.dp.toPx() }
        val minVisibleHeaderPx = with(density) { 120.dp.toPx() }.coerceAtMost(winWPx)
        val topMarginPx = with(density) { 8.dp.toPx() }
        val minBottomHeaderClearancePx = with(density) { 54.dp.toPx() }

        // Clamp offsets so the title bar can never be dragged off-screen
        val baseLeftPx = (screenWPx - winWPx) / 2f
        val baseTopPx = (screenHPx - winHPx) / 2f
        val minOffX = (-winWPx + minVisibleHeaderPx) - baseLeftPx
        val maxOffX = (screenWPx - minVisibleHeaderPx) - baseLeftPx
        val minOffY = topMarginPx - baseTopPx
        val maxOffY = (screenHPx - minBottomHeaderClearancePx) - baseTopPx

        val clampedOffX = if (isMaximized) 0f else offsetX.coerceIn(min(minOffX, maxOffX), maxOf(minOffX, maxOffX))
        val clampedOffY = if (isMaximized) 0f else offsetY.coerceIn(min(minOffY, maxOffY), maxOf(minOffY, maxOffY))

        val latestWinWDp by rememberUpdatedState(winWDp)
        val latestWinHDp by rememberUpdatedState(winHDp)
        val latestOffsetX by rememberUpdatedState(offsetX)
        val latestOffsetY by rememberUpdatedState(offsetY)
        val latestUserWidthDp by rememberUpdatedState(userWidthDp)
        val latestUserHeightDp by rememberUpdatedState(userHeightDp)
        val latestHasManualResize by rememberUpdatedState(hasManualResize)
        val latestIsMaximized by rememberUpdatedState(isMaximized)
        val latestMinOffX by rememberUpdatedState(min(minOffX, maxOffX))
        val latestMaxOffX by rememberUpdatedState(maxOf(minOffX, maxOffX))
        val latestMinOffY by rememberUpdatedState(min(minOffY, maxOffY))
        val latestMaxOffY by rememberUpdatedState(maxOf(minOffY, maxOffY))

        val dialogShape = StudioRoundedShape(16.dp)
        val latestOnRequestFocus by rememberUpdatedState(onRequestFocus)
        val windowCardContent: @Composable (Modifier) -> Unit = { posMod ->
        Box(
            modifier = posMod
                .width(winWDp.dp)
                .height(winHDp.dp)
                .shadow(if (isFocusedWindow) 24.dp else 14.dp, dialogShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(dialogShape)
                .background(p.bgElevated)
                .border(
                    width = if (isFocusedWindow) 1.5.dp else 0.9.dp,
                    color = if (isFocusedWindow) p.accentPrimary.copy(alpha = 0.78f) else p.borderHairline,
                    shape = dialogShape
                )
                .glassBorder(dialogShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { latestOnRequestFocus() }
                )
        ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Draggable Title Bar (strictly above SurfaceView)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeightDp.dp)
                    .background(p.bgPanel)
                    .pointerInput(target, isMaximized) {
                        detectDragGestures(
                            onDragStart = { latestOnRequestFocus() }
                        ) { change, dragAmount ->
                            change.consume()
                            if (latestIsMaximized) return@detectDragGestures
                            val nextX = (latestOffsetX + dragAmount.x).coerceIn(latestMinOffX, latestMaxOffX)
                            val nextY = (latestOffsetY + dragAmount.y).coerceIn(latestMinOffY, latestMaxOffY)
                            onOffsetChange(nextX, nextY)
                        }
                    }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier.size(14.dp)
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                suspendSurface -> p.textMuted
                                isConnected -> p.accentPlay
                                errorMessage != null -> p.accentArm
                                else -> p.accentAmber
                            }
                        )
                )
                Text(
                    text = target.displayName,
                    color = p.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Optional Native AAP Preset Dropdown Pill (opens in-window picker so multi-window Popup never hits BadTokenException)
                if (presets.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .height(25.dp)
                            .clip(StudioRoundedShape(8.dp))
                            .background(if (presetMenuOpen) p.accentPrimary.copy(alpha = 0.28f) else p.accentPrimary.copy(alpha = 0.14f))
                            .border(0.75.dp, p.accentPrimary.copy(alpha = 0.45f), StudioRoundedShape(8.dp))
                            .clickable {
                                latestOnRequestFocus()
                                onPresetMenuOpenChange(!presetMenuOpen)
                            }
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = resolvedPresetLabel,
                            color = p.textPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 120.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                // Auto-Fit / Center Snap Icon Button (unified 25dp icon-only style)
                IconToolButton(
                    width = 25.dp,
                    height = 25.dp,
                    cornerRadius = 8.dp,
                    onClick = {
                        latestOnRequestFocus()
                        onResetAutoFit()
                    }
                ) { fg ->
                    Icon(
                        imageVector = Icons.Default.AspectRatio,
                        contentDescription = if (isZh) "自适应" else "Auto-Fit",
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Free Floating vs Modal Lock Toggle
                IconToolButton(
                    active = !allowOutsideTouch,
                    width = 25.dp,
                    height = 25.dp,
                    cornerRadius = 8.dp,
                    onClick = {
                        latestOnRequestFocus()
                        onToggleAllowOutsideTouch(!allowOutsideTouch)
                    }
                ) { fg ->
                    Icon(
                        imageVector = if (allowOutsideTouch) Icons.Default.LockOpen else Icons.Default.Lock,
                        contentDescription = if (allowOutsideTouch) {
                            if (isZh) "自由浮窗（点击锁定模态）" else "Free Floating (tap for Modal)"
                        } else {
                            if (isZh) "模态锁定（点击切回自由浮窗）" else "Modal Locked (tap for Free Floating)"
                        },
                        tint = fg,
                        modifier = Modifier.size(13.dp)
                    )
                }

                // Maximize / Restore Toggle
                IconToolButton(
                    active = isMaximized,
                    width = 25.dp,
                    height = 25.dp,
                    cornerRadius = 8.dp,
                    onClick = {
                        latestOnRequestFocus()
                        onToggleMaximized()
                    }
                ) { fg ->
                    Icon(
                        imageVector = if (isMaximized) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (isZh) "最大化" else "Maximize",
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Reload Keeping Params Button
                IconToolButton(
                    width = 25.dp,
                    height = 25.dp,
                    cornerRadius = 8.dp,
                    onClick = {
                        latestOnRequestFocus()
                        onReloadKeepParams()
                    }
                ) { fg ->
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = if (isZh) "重载保参" else "Reload",
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // External Activity Window Icon Button (unified 25dp icon-only style)
                IconToolButton(
                    width = 25.dp,
                    height = 25.dp,
                    cornerRadius = 8.dp,
                    onClick = {
                        latestOnRequestFocus()
                        if (onLaunchExternalActivity()) {
                            onDismiss()
                        } else {
                            onErrorMessage(
                                if (isZh) {
                                    "该插件未提供独立 Activity 窗口"
                                } else {
                                    "Plugin provides no standalone Activity window"
                                }
                            )
                        }
                    }
                ) { fg ->
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = if (isZh) "外部窗口" else "External Window",
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // Close Button
                IconToolButton(width = 25.dp, height = 25.dp, cornerRadius = 8.dp, onClick = onDismiss) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
                }
            }

            // 2. Embedded AAP Native Surface Viewport (inset inside card border so left/right/bottom focus edges are never occluded)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = borderInsetDp, end = borderInsetDp)
                    .background(Color(0xFF0C0E13))
            ) {
            if (suspendSurface) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VisibilityOff,
                            contentDescription = null,
                            tint = p.textMuted,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = if (isZh) "插件画面已暂挂（浮层开启中）" else "Plugin surface paused while overlay is open",
                            color = p.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                AapEmbeddedSurfacePane(
                    target = target,
                    language = language,
                    compactMode = false,
                    surfaceHidden = presetMenuOpen,
                    autoFitEpoch = autoFitEpoch,
                    onSurfaceTouchDown = { latestOnRequestFocus() },
                    onPreferredSizeResolved = onPreferredSizeResolved,
                    onConnectionStateChange = onConnectionStateChange,
                    onLaunchExternalActivity = {
                        val launched = onLaunchExternalActivity()
                        if (launched) {
                            onDismiss()
                        } else {
                            onErrorMessage(
                                if (isZh) {
                                    "该插件未提供独立 Activity 窗口"
                                } else {
                                    "Plugin provides no standalone Activity window"
                                }
                            )
                        }
                        launched
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // In-window preset overlay (works cleanly inside multi-window Popup without child-Popup BadTokenException)
            if (presetMenuOpen && presets.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onPresetMenuOpenChange(false) }
                        )
                        .padding(10.dp),
                    contentAlignment = Alignment.TopEnd
                ) {
                    val pickerShape = StudioRoundedShape(12.dp)
                    Column(
                        modifier = Modifier
                            .widthIn(min = 190.dp, max = 280.dp)
                            .heightIn(max = 280.dp)
                            .clip(pickerShape)
                            .background(p.bgElevated)
                            .border(1.dp, p.borderHairline, pickerShape)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 4.dp)
                    ) {
                        presets.forEach { preset ->
                            val isSelected = preset.index == currentPresetIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onPresetMenuOpenChange(false)
                                        onSelectPreset(preset.index)
                                    }
                                    .background(if (isSelected) p.accentPrimary.copy(alpha = 0.14f) else Color.Transparent)
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = preset.name.ifBlank { "Preset ${preset.index + 1}" },
                                    color = if (isSelected) p.accentPrimary else p.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = p.accentPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        // Bottom Footer Strip strictly OUTSIDE the SurfaceView region so `setZOrderOnTop(true)` never occludes the resize grip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .background(p.bgPanel),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(width = 28.dp, height = 18.dp)
                    .pointerInput(target, minDragWDp, maxWinWDp, minDragHDp, maxWinHDp) {
                        detectDragGestures(
                            onDragStart = {
                                latestOnRequestFocus()
                                if (!latestHasManualResize || latestIsMaximized) {
                                    onBeginManualResize(
                                        latestWinWDp,
                                        latestWinHDp,
                                        latestIsMaximized
                                    )
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val deltaWDp = with(density) { dragAmount.x.toDp().value }
                                val deltaHDp = with(density) { dragAmount.y.toDp().value }
                                val prevW = if (latestUserWidthDp > 0f) latestUserWidthDp else latestWinWDp
                                val prevH = if (latestUserHeightDp > 0f) latestUserHeightDp else latestWinHDp
                                val nextW = (prevW + deltaWDp).coerceIn(minDragWDp, maxWinWDp)
                                val nextH = (prevH + deltaHDp).coerceIn(minDragHDp, maxWinHDp)
                                // Keep top-left corner anchored as bottom-right expands/contracts
                                val appliedDxPx = with(density) { (nextW - prevW).dp.toPx() }
                                val appliedDyPx = with(density) { (nextH - prevH).dp.toPx() }
                                val nextOffX = (latestOffsetX + appliedDxPx / 2f).coerceIn(latestMinOffX, latestMaxOffX)
                                val nextOffY = (latestOffsetY + appliedDyPx / 2f).coerceIn(latestMinOffY, latestMaxOffY)
                                onManualResizeStep(nextW, nextH, nextOffX, nextOffY)
                            }
                        )
                    },
                contentAlignment = Alignment.BottomEnd
            ) {
                val gripColor = p.textMuted.copy(alpha = 0.85f)
                Canvas(
                    modifier = Modifier
                        .padding(end = 5.dp, bottom = 3.dp)
                        .size(11.dp)
                ) {
                    val strokeW = 1.6.dp.toPx()
                    drawLine(
                        color = gripColor,
                        start = Offset(size.width * 0.20f, size.height),
                        end = Offset(size.width, size.height * 0.20f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = gripColor,
                        start = Offset(size.width * 0.56f, size.height),
                        end = Offset(size.width, size.height * 0.56f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        }
        }

        if (useIndependentPopup) {
            val popupX = (baseLeftPx + clampedOffX).roundToInt()
            val popupY = (baseTopPx + clampedOffY).roundToInt()
            val positionProvider = remember(popupX, popupY) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize
                    ): IntOffset = IntOffset(anchorBounds.left + popupX, anchorBounds.top + popupY)
                }
            }
            // Keying Popup on focusEpoch promotes the newly focused window to the physical top
            // of Android WindowManager's sub-window Z-order stack (both frame and SurfaceView).
            key(focusEpoch) {
                Popup(
                    popupPositionProvider = positionProvider,
                    properties = PopupProperties(
                        focusable = false,
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        clippingEnabled = false
                    )
                ) {
                    windowCardContent(Modifier)
                }
            }
        } else {
            windowCardContent(Modifier.offset { IntOffset(clampedOffX.roundToInt(), clampedOffY.roundToInt()) })
        }
    }
}

/**
 * AAP plugin native GUI rendered as a first-class workspace panel.
 *
 * All header controls (preset selector, reload-keep-params, external activity) now live directly inside
 * the unified single-row tab bar of the surrounding dock window; this composable renders only the
 * embedded native SurfaceView viewport (plus any fallback status message).
 */
@Composable
fun DockPluginGuiPanel(
    target: AapHostManager.AapGuiTarget?,
    language: AppLanguage,
    surfaceHidden: Boolean = false,
    onLaunchExternalActivity: () -> Boolean,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val isZh = language == AppLanguage.ZH_CN
    var errorMessage by remember(target) { mutableStateOf<String?>(null) }

    if (target == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = if (isZh) "插件界面已关闭" else "Plugin GUI closed",
                color = p.textMuted,
                fontSize = 11.sp
            )
        }
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        AapEmbeddedSurfacePane(
            target = target,
            language = language,
            compactMode = false,
            surfaceHidden = surfaceHidden,
            onConnectionStateChange = { _, err -> errorMessage = err },
            onLaunchExternalActivity = { onLaunchExternalActivity() },
            modifier = Modifier.fillMaxSize()
        )
        errorMessage?.let { err ->
            Text(
                text = err,
                color = p.textMuted,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(6.dp)
            )
        }
    }
}