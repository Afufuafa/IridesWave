package com.irideswave.model

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Smart Playhead Auto-Follow / Page-Turn Guard:
 *  - While the user is scrolling/dragging horizontally -> NEVER pulls the viewport back.
 *  - After the user finishes scrolling -> holds a grace cooldown (default 2000ms) where it still
 *    NEVER pulls the viewport back.
 *  - When the grace period expires:
 *      - If the playhead is STILL outside the visible viewport -> enters detached state and NEVER
 *        pulls back until the playhead later re-enters the visible viewport.
 *      - If the playhead IS inside the visible viewport -> resumes PAGE_TURN or SMOOTH_FOLLOW cleanly.
 *  - In SMOOTH_FOLLOW, when playhead re-enters from the left edge, lets playhead walk smoothly up to
 *    the 35% anchor line instead of yanking the viewport backward.
 */
class PlayheadFollowGuard(
    val gracePeriodMs: Long = 2000L
) {
    private var userScrolling: Boolean = false
    private var graceUntilMs: Long = 0L
    private var pendingGraceEvaluation: Boolean = false
    private var detached: Boolean = false
    private var awaitingSmoothAnchor: Boolean = false
    private var lastPlayheadX: Float? = null

    val isDetached: Boolean
        get() = detached

    val isUserScrolling: Boolean
        get() = userScrolling

    fun isInGracePeriod(nowMs: Long): Boolean = userScrolling || nowMs < graceUntilMs

    fun onUserScrollActive(nowMs: Long) {
        userScrolling = true
        graceUntilMs = nowMs + gracePeriodMs
        pendingGraceEvaluation = true
    }

    fun onUserScrollEnded(nowMs: Long) {
        userScrolling = false
        graceUntilMs = nowMs + gracePeriodMs
        pendingGraceEvaluation = true
    }

    fun onPlaybackStopped() {
        userScrolling = false
        graceUntilMs = 0L
        pendingGraceEvaluation = false
        detached = false
        awaitingSmoothAnchor = false
        lastPlayheadX = null
    }

    /**
     * Evaluates whether the timeline should auto-scroll and returns the target horizontal scrollX (px),
     * or `null` if the viewport must NOT be moved.
     */
    fun computeTargetScrollPx(
        isPlaying: Boolean,
        mode: PlayheadFollowMode,
        playheadX: Float,
        scrollX: Float,
        viewportWidth: Float,
        maxScroll: Int,
        nowMs: Long
    ): Int? {
        if (!isPlaying || mode == PlayheadFollowMode.OFF || viewportWidth <= 0f || maxScroll <= 0) {
            if (!isPlaying) onPlaybackStopped()
            return null
        }

        val prevX = lastPlayheadX
        lastPlayheadX = playheadX
        val playheadJumpedBack = prevX != null && playheadX < prevX - 4f

        // 1. User is actively scrolling/dragging -> NEVER pull back
        if (userScrolling) return null

        // 2. Post-scroll grace cooldown active -> NEVER pull back
        if (nowMs < graceUntilMs) return null

        val isPlayheadVisible = playheadX >= scrollX && playheadX <= scrollX + viewportWidth

        // 3. Grace period just finished -> evaluate whether playhead is on screen
        if (pendingGraceEvaluation) {
            pendingGraceEvaluation = false
            if (!isPlayheadVisible) {
                detached = true
                awaitingSmoothAnchor = false
                return null
            } else {
                detached = false
                if (mode == PlayheadFollowMode.SMOOTH_FOLLOW && playheadX < scrollX + viewportWidth * 0.35f) {
                    awaitingSmoothAnchor = true
                }
            }
        }

        // 4. Detached state -> wait silently until playhead re-enters the visible viewport
        if (detached) {
            if (!isPlayheadVisible) return null
            detached = false
            if (mode == PlayheadFollowMode.SMOOTH_FOLLOW && playheadX < scrollX + viewportWidth * 0.35f) {
                awaitingSmoothAnchor = true
            }
        }

        // 5. Armed auto-follow behavior
        return when (mode) {
            PlayheadFollowMode.PAGE_TURN -> {
                val margin = (viewportWidth * 0.08f).coerceAtLeast(16f)
                if (playheadX > scrollX + viewportWidth - margin || playheadX < scrollX) {
                    val target = (playheadX - margin).roundToInt().coerceIn(0, maxScroll)
                    if (abs(target - scrollX.roundToInt()) >= 2) target else null
                } else {
                    null
                }
            }

            PlayheadFollowMode.SMOOTH_FOLLOW -> {
                val anchorX = viewportWidth * 0.35f
                if (awaitingSmoothAnchor) {
                    if (playheadJumpedBack) {
                        awaitingSmoothAnchor = false
                    } else if (playheadX < scrollX + anchorX) {
                        return null
                    } else {
                        awaitingSmoothAnchor = false
                    }
                }
                val target = (playheadX - anchorX).roundToInt().coerceIn(0, maxScroll)
                val diff = target - scrollX.roundToInt()
                if (diff == 0) {
                    null
                } else if (!playheadJumpedBack && abs(diff) > 24) {
                    val step = (diff * 0.20f).roundToInt().let { s ->
                        if (s == 0) (if (diff > 0) 1 else -1) else s
                    }
                    (scrollX.roundToInt() + step).coerceIn(0, maxScroll)
                } else {
                    target
                }
            }

            PlayheadFollowMode.OFF -> null
        }
    }
}
