package com.irideswave.app.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import com.irideswave.model.AnimationSpeed
import kotlin.math.roundToInt

val LocalAnimationSpeed = compositionLocalOf { AnimationSpeed.NORMAL }

/**
 * Unified ReveriePaint-style motion system across Piano Sheet, Bottom Dock (Piano Roll / Device Chain),
 * Resource Browser, File/Export Popover, Settings Dialog, and Home Folder Overlay.
 * Scales smoothly with user-selected AnimationSpeed; AnimationSpeed.OFF disables all animations cleanly.
 */
object StudioMotion {

    fun durationMs(baseMs: Int, speed: AnimationSpeed): Int {
        if (speed == AnimationSpeed.OFF) return 0
        return (baseMs * speed.durationScale).roundToInt().coerceAtLeast(16)
    }

    fun bottomSheetEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(260, speed)
        val fadeMs = durationMs(200, speed)
        return slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun bottomSheetExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(210, speed)
        val fadeMs = durationMs(160, speed)
        return slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun bottomDockEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(260, speed)
        val fadeMs = durationMs(200, speed)
        return expandVertically(
            expandFrom = Alignment.Bottom,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideInVertically(
            initialOffsetY = { it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun bottomDockExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(210, speed)
        val fadeMs = durationMs(160, speed)
        return shrinkVertically(
            shrinkTowards = Alignment.Bottom,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideOutVertically(
            targetOffsetY = { it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun leftPanelEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(250, speed)
        val fadeMs = durationMs(190, speed)
        return expandHorizontally(
            expandFrom = Alignment.Start,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideInHorizontally(
            initialOffsetX = { -it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun leftPanelExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(200, speed)
        val fadeMs = durationMs(150, speed)
        return shrinkHorizontally(
            shrinkTowards = Alignment.Start,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideOutHorizontally(
            targetOffsetX = { -it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun rightPanelEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(250, speed)
        val fadeMs = durationMs(190, speed)
        return expandHorizontally(
            expandFrom = Alignment.End,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideInHorizontally(
            initialOffsetX = { it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun rightPanelExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(200, speed)
        val fadeMs = durationMs(150, speed)
        return shrinkHorizontally(
            shrinkTowards = Alignment.End,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideOutHorizontally(
            targetOffsetX = { it / 4 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(fadeMs, easing = FastOutSlowInEasing))
    }

    fun topRightPopoverEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(230, speed)
        return scaleIn(
            initialScale = 0.90f,
            transformOrigin = TransformOrigin(0.92f, 0.05f),
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideInVertically(
            initialOffsetY = { -it / 10 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(ms, easing = FastOutSlowInEasing))
    }

    fun topRightPopoverExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(180, speed)
        return scaleOut(
            targetScale = 0.92f,
            transformOrigin = TransformOrigin(0.92f, 0.05f),
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideOutVertically(
            targetOffsetY = { -it / 12 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(fadeMsOr(ms, 150), easing = FastOutSlowInEasing))
    }

    private fun fadeMsOr(ms: Int, cap: Int): Int = ms.coerceAtMost(cap)

    fun topAnchoredPopoverEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(210, speed)
        return scaleIn(
            initialScale = 0.92f,
            transformOrigin = TransformOrigin(0.30f, 0.0f),
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideInVertically(
            initialOffsetY = { -it / 10 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(durationMs(160, speed), easing = FastOutSlowInEasing))
    }

    fun topAnchoredPopoverExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(160, speed)
        return scaleOut(
            targetScale = 0.94f,
            transformOrigin = TransformOrigin(0.30f, 0.0f),
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + slideOutVertically(
            targetOffsetY = { -it / 12 },
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(durationMs(130, speed), easing = FastOutSlowInEasing))
    }

    fun modalEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        val ms = durationMs(240, speed)
        return scaleIn(
            initialScale = 0.93f,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(ms, easing = FastOutSlowInEasing))
    }

    fun modalExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        val ms = durationMs(190, speed)
        return scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(ms, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(ms, easing = FastOutSlowInEasing))
    }

    fun scrimEnter(speed: AnimationSpeed): EnterTransition {
        if (speed == AnimationSpeed.OFF) return EnterTransition.None
        return fadeIn(animationSpec = tween(durationMs(200, speed)))
    }

    fun scrimExit(speed: AnimationSpeed): ExitTransition {
        if (speed == AnimationSpeed.OFF) return ExitTransition.None
        return fadeOut(animationSpec = tween(durationMs(160, speed)))
    }
}
