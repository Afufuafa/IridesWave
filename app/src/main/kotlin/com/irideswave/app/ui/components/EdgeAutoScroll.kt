package com.irideswave.app.ui.components

import androidx.compose.foundation.ScrollState
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Computes signed edge auto-scroll velocity (px/sec) when a dragged pointer approaches or crosses
 * either edge of a scrollable viewport.
 *
 * Returns:
 * - Negative velocity (scroll left/up) when [pointerInViewportPx] < [edgeZonePx]
 * - Positive velocity (scroll right/down) when [pointerInViewportPx] > [viewportSpanPx] - [edgeZonePx]
 * - `0f` when inside the safe interior zone or when [viewportSpanPx] <= 0.
 */
internal fun computeEdgeAutoScrollVelocityPxPerSec(
    pointerInViewportPx: Float,
    viewportSpanPx: Float,
    edgeZonePx: Float,
    minSpeedPxPerSec: Float,
    maxSpeedPxPerSec: Float
): Float {
    if (!pointerInViewportPx.isFinite() || viewportSpanPx <= 2f || edgeZonePx <= 1f) return 0f
    val clampedZone = edgeZonePx.coerceAtMost(viewportSpanPx * 0.35f).coerceAtLeast(1f)
    return when {
        pointerInViewportPx < clampedZone -> {
            val t = ((clampedZone - pointerInViewportPx) / clampedZone).coerceIn(0f, 1f)
            -(minSpeedPxPerSec + (maxSpeedPxPerSec - minSpeedPxPerSec) * t * t)
        }
        pointerInViewportPx > viewportSpanPx - clampedZone -> {
            val t = ((pointerInViewportPx - (viewportSpanPx - clampedZone)) / clampedZone).coerceIn(0f, 1f)
            +(minSpeedPxPerSec + (maxSpeedPxPerSec - minSpeedPxPerSec) * t * t)
        }
        else -> 0f
    }
}

/**
 * Reusable 60fps edge auto-scroll loop for horizontal (and optional vertical) dragging/resizing.
 *
 * Calls [onScrolled] with the exact pixel deltas actually scrolled (`actualDx`, `actualDy`) so the
 * active gesture (playhead scrub, loop resize, clip drag/trim, note drag/resize, marquee) stays
 * locked to the finger even while the finger is held motionless near a viewport edge.
 */
internal suspend fun runEdgeAutoScrollLoop(
    horizontalScroll: ScrollState,
    viewportWidthProvider: () -> Float,
    pointerViewportXProvider: () -> Float,
    edgeZonePx: Float,
    minSpeedPxPerSec: Float,
    maxSpeedPxPerSec: Float,
    verticalScroll: ScrollState? = null,
    viewportHeightProvider: (() -> Float)? = null,
    pointerViewportYProvider: (() -> Float)? = null,
    onProgrammaticScroll: (Boolean) -> Unit = {},
    onNearRightEnd: () -> Unit = {},
    onScrolled: (actualDx: Float, actualDy: Float) -> Unit
) {
    val frameDelayMs = 16L
    val dtSec = frameDelayMs / 1000f
    while (true) {
        delay(frameDelayMs)
        val vpW = viewportWidthProvider()
        val vx = computeEdgeAutoScrollVelocityPxPerSec(
            pointerInViewportPx = pointerViewportXProvider(),
            viewportSpanPx = vpW,
            edgeZonePx = edgeZonePx,
            minSpeedPxPerSec = minSpeedPxPerSec,
            maxSpeedPxPerSec = maxSpeedPxPerSec
        )
        val vy = if (verticalScroll != null && viewportHeightProvider != null && pointerViewportYProvider != null) {
            computeEdgeAutoScrollVelocityPxPerSec(
                pointerInViewportPx = pointerViewportYProvider(),
                viewportSpanPx = viewportHeightProvider(),
                edgeZonePx = edgeZonePx,
                minSpeedPxPerSec = minSpeedPxPerSec * 0.85f,
                maxSpeedPxPerSec = maxSpeedPxPerSec * 0.80f
            )
        } else {
            0f
        }

        if (vx == 0f && vy == 0f) continue

        if (vx > 0f && horizontalScroll.maxValue > 0 && horizontalScroll.value >= horizontalScroll.maxValue - 280) {
            onNearRightEnd()
        }

        var actualDx = 0f
        var actualDy = 0f

        if (vx != 0f) {
            val stepX = (vx * dtSec).roundToInt().let { s ->
                if (s == 0) if (vx > 0f) 1 else -1 else s
            }
            val oldX = horizontalScroll.value
            val targetX = (oldX + stepX).coerceIn(0, horizontalScroll.maxValue)
            if (targetX != oldX) {
                onProgrammaticScroll(true)
                try {
                    horizontalScroll.scrollTo(targetX)
                } finally {
                    onProgrammaticScroll(false)
                }
                actualDx = (horizontalScroll.value - oldX).toFloat()
            }
        }

        if (vy != 0f && verticalScroll != null) {
            val stepY = (vy * dtSec).roundToInt().let { s ->
                if (s == 0) if (vy > 0f) 1 else -1 else s
            }
            val oldY = verticalScroll.value
            val targetY = (oldY + stepY).coerceIn(0, verticalScroll.maxValue)
            if (targetY != oldY) {
                verticalScroll.scrollTo(targetY)
                actualDy = (verticalScroll.value - oldY).toFloat()
            }
        }

        if (actualDx != 0f || actualDy != 0f) {
            onScrolled(actualDx, actualDy)
        }
    }
}
