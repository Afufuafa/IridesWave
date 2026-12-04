package com.irideswave.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs

/**
 * Display-vsync (60/90/120 Hz) interpolated playhead beat clock phase-locked to native C++ telemetry.
 * Eliminates 30 Hz polling judder and avoids triggering full-screen Compose recomposition on every frame
 * when consumers read `.value` inside Draw-phase Canvases and vsync follow-scroll loops.
 */
@Composable
fun rememberSmoothPlayheadState(
    telemetryBeat: Double,
    bpm: Double,
    isPlaying: Boolean,
    loopEnabled: Boolean,
    loopStartBeat: Double,
    loopEndBeat: Double
): State<Double> {
    val smoothState = remember { mutableDoubleStateOf(telemetryBeat) }
    val latestBpm by rememberUpdatedState(bpm)
    val latestLoopEnabled by rememberUpdatedState(loopEnabled)
    val latestLoopStart by rememberUpdatedState(loopStartBeat)
    val latestLoopEnd by rememberUpdatedState(loopEndBeat)
    val latestPlaying by rememberUpdatedState(isPlaying)

    // Anchor updated whenever native telemetry delivers a new audio-clock sample
    val clockAnchor = remember {
        object {
            var beat: Double = telemetryBeat
            var nanos: Long = System.nanoTime()
        }
    }

    LaunchedEffect(telemetryBeat, isPlaying) {
        val now = System.nanoTime()
        if (!isPlaying) {
            clockAnchor.beat = telemetryBeat
            clockAnchor.nanos = now
            smoothState.doubleValue = telemetryBeat
        } else {
            val dtSec = ((now - clockAnchor.nanos).coerceIn(0L, 250_000_000L)) / 1_000_000_000.0
            val predicted = clockAnchor.beat + dtSec * (latestBpm.coerceIn(20.0, 300.0) / 60.0)
            val err = telemetryBeat - predicted
            if (abs(err) > 0.22) {
                // Seek or loop wrap -> snap cleanly to exact audio clock
                clockAnchor.beat = telemetryBeat
                smoothState.doubleValue = telemetryBeat
            } else {
                // Gentle PLL phase-lock removes audio-buffer callback jitter while preventing drift
                clockAnchor.beat = predicted + err * 0.30
            }
            clockAnchor.nanos = now
        }
    }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (latestPlaying) {
            withFrameNanos { frameNanos ->
                val elapsedSec = ((frameNanos - clockAnchor.nanos).coerceIn(0L, 120_000_000L)) / 1_000_000_000.0
                var est = clockAnchor.beat + elapsedSec * (latestBpm.coerceIn(20.0, 300.0) / 60.0)
                val lStart = latestLoopStart
                val lEnd = latestLoopEnd
                if (latestLoopEnabled && lEnd > lStart + 0.1 && est >= lEnd) {
                    val span = lEnd - lStart
                    est = lStart + ((est - lStart) % span)
                }
                smoothState.doubleValue = est.coerceAtLeast(0.0)
            }
        }
    }

    return smoothState
}
