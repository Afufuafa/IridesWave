package com.irideswave.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import com.irideswave.model.FlexMarker
import com.irideswave.model.WaveformDetail
import com.irideswave.model.WaveformStyle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Shared IridesWave ("光波") Signature Waveform Renderer used in Arrangement Clips,
 * Audio Clip Editor, and Settings Appearance Preview.
 * Supports 4 distinct visual styles (Iridescent Glow, Classic Solid, Pulse Bars, Luminous Outline),
 * 4 resolution detail tiers (LOW / MEDIUM / HIGH / ULTRA), and real-time FlexSync elastic warping.
 */
fun DrawScope.drawStudioWaveform(
    peaks: List<Float>,
    startFrac: Double = 0.0,
    endFrac: Double = 1.0,
    originX: Float = 0f,
    drawWidth: Float = size.width,
    drawHeight: Float = size.height,
    clipColor: Color,
    accentPrimary: Color,
    accentSecondary: Color,
    isLight: Boolean,
    gainVisual: Float = 1.0f,
    style: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    detail: WaveformDetail = WaveformDetail.HIGH,
    flexEnabled: Boolean = false,
    bpm: Double = 120.0,
    flexOriginalBpm: Double = 120.0,
    audioOffsetSec: Double = 0.0,
    audioDurationSec: Double = 0.0,
    clipLengthBeats: Double = 0.0,
    flexMarkers: List<FlexMarker> = emptyList()
) {
    if (peaks.isEmpty() || drawWidth <= 4f || drawHeight <= 4f) return

    // Resample peak slice to match both chosen WaveformDetail tier and physical pixel density
    val maxForWidth = when (style) {
        WaveformStyle.BARS -> (drawWidth / 4.2.dp.toPx()).toInt().coerceAtLeast(12)
        else -> (drawWidth / 1.5.dp.toPx()).toInt().coerceAtLeast(16)
    }
    val targetPts = min(detail.maxPoints, maxForWidth).coerceIn(12, 1280)

    val useFlexMapping = flexEnabled && audioDurationSec > 1e-4 && clipLengthBeats > 1e-4
    val sampled = if (useFlexMapping) {
        val origBpm = flexOriginalBpm.coerceIn(40.0, 240.0)
        val secPerBeatOrig = 60.0 / origBpm
        val sortedMarkers = if (flexMarkers.isNotEmpty()) flexMarkers.sortedBy { it.targetBeat } else emptyList()

        // Precompute piecewise-linear control anchors for zero-allocation per-column sampling
        val ctrlBeats: DoubleArray
        val ctrlSecs: DoubleArray
        val ctrlCount: Int
        if (sortedMarkers.isEmpty()) {
            ctrlBeats = DoubleArray(0)
            ctrlSecs = DoubleArray(0)
            ctrlCount = 0
        } else {
            val maxAnchors = sortedMarkers.size + 1
            ctrlBeats = DoubleArray(maxAnchors)
            ctrlSecs = DoubleArray(maxAnchors)
            var count = 0
            if (sortedMarkers.first().targetBeat > 1e-4) {
                ctrlBeats[count] = 0.0
                ctrlSecs[count] = audioOffsetSec
                count++
            }
            for (m in sortedMarkers) {
                if (count == 0 || m.targetBeat > ctrlBeats[count - 1] + 1e-6) {
                    ctrlBeats[count] = m.targetBeat
                    ctrlSecs[count] = m.sourceSec
                    count++
                }
            }
            ctrlCount = count
        }

        fun mapClipBeatToSourceSec(beat: Double): Double {
            if (ctrlCount == 0) {
                return audioOffsetSec + beat * secPerBeatOrig
            }
            if (beat <= ctrlBeats[0]) {
                return ctrlSecs[0] + (beat - ctrlBeats[0]) * secPerBeatOrig
            }
            var k = 0
            while (k < ctrlCount - 1) {
                val b1 = ctrlBeats[k + 1]
                if (beat <= b1) {
                    val b0 = ctrlBeats[k]
                    val s0 = ctrlSecs[k]
                    val s1 = ctrlSecs[k + 1]
                    val denom = (b1 - b0).coerceAtLeast(1e-6)
                    return s0 + ((beat - b0) / denom) * (s1 - s0)
                }
                k++
            }
            val lastIdx = ctrlCount - 1
            return ctrlSecs[lastIdx] + (beat - ctrlBeats[lastIdx]) * secPerBeatOrig
        }

        val lastPeakIdx = peaks.lastIndex
        val peakSpan = (peaks.size - 1).toDouble()
        FloatArray(targetPts) { i ->
            val beat0 = (i.toDouble() / targetPts.toDouble()) * clipLengthBeats
            val beat1 = ((i + 1).toDouble() / targetPts.toDouble()) * clipLengthBeats
            val s0 = mapClipBeatToSourceSec(beat0)
            val s1 = mapClipBeatToSourceSec(beat1)
            val f0 = s0 / audioDurationSec
            val f1 = s1 / audioDurationSec
            val lo = min(f0, f1)
            val hi = max(f0, f1)
            if (hi < 0.0 || lo > 1.0) {
                0f
            } else {
                val clampedLo = lo.coerceIn(0.0, 1.0)
                val clampedHi = hi.coerceIn(clampedLo, 1.0)
                val r0 = floor(clampedLo * peakSpan).toInt().coerceIn(0, lastPeakIdx)
                val r1 = ceil(clampedHi * peakSpan).toInt().coerceIn(r0, lastPeakIdx)
                var peak = 0f
                var idx = r0
                while (idx <= r1) {
                    val v = peaks[idx]
                    if (v > peak) peak = v
                    idx++
                }
                (peak * gainVisual).coerceIn(0.02f, 1.0f)
            }
        }
    } else {
        val safeStart = startFrac.coerceIn(0.0, 0.995)
        val safeEnd = endFrac.coerceIn(safeStart + 0.002, 1.0)
        val startIdx = floor(safeStart * (peaks.size - 1)).toInt().coerceIn(0, peaks.lastIndex)
        val endIdx = ceil(safeEnd * (peaks.size - 1)).toInt().coerceIn(startIdx, peaks.lastIndex)
        val rawCount = (endIdx - startIdx + 1).coerceAtLeast(1)
        FloatArray(targetPts) { i ->
            val frac0 = i.toFloat() / targetPts.toFloat()
            val frac1 = (i + 1).toFloat() / targetPts.toFloat()
            val r0 = startIdx + floor(frac0 * rawCount).toInt().coerceIn(0, rawCount - 1)
            val r1 = startIdx + ceil(frac1 * rawCount).toInt().coerceIn(r0 - startIdx + 1, rawCount) - 1
            var peak = 0f
            var idx = r0
            while (idx <= r1 && idx <= endIdx) {
                val v = peaks[idx]
                if (v > peak) peak = v
                idx++
            }
            (peak * gainVisual).coerceIn(0.02f, 1.0f)
        }
    }

    val midY = drawHeight * 0.5f
    val maxHalfH = drawHeight * 0.45f
    val fgCol = if (isLight) Color(0xFF1F2229) else Color.White

    // Subtle center zero-crossing baseline
    drawLine(
        color = fgCol.copy(alpha = 0.20f),
        start = Offset(originX, midY),
        end = Offset(originX + drawWidth, midY),
        strokeWidth = 0.7.dp.toPx()
    )

    when (style) {
        WaveformStyle.BARS -> {
            val stepX = drawWidth / targetPts.toFloat()
            val barW = (stepX * 0.64f).coerceIn(1.5.dp.toPx(), 6.dp.toPx())
            val barBrush = Brush.verticalGradient(
                colors = listOf(accentPrimary, clipColor, accentSecondary),
                startY = midY - maxHalfH,
                endY = midY + maxHalfH
            )
            for (i in 0 until targetPts) {
                val s = sampled[i]
                if (s <= 0f) continue
                val halfH = (s * maxHalfH).coerceAtLeast(1.4.dp.toPx())
                val x = originX + i * stepX + (stepX - barW) * 0.5f
                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(x, midY - halfH),
                    size = Size(barW, halfH * 2f),
                    cornerRadius = CornerRadius(barW * 0.45f)
                )
            }
        }

        WaveformStyle.CLASSIC_FILL -> {
            val stepX = drawWidth / (targetPts - 1).coerceAtLeast(1).toFloat()
            val fillPath = Path().apply {
                moveTo(originX, midY)
                for (i in 0 until targetPts) lineTo(originX + i * stepX, midY - sampled[i] * maxHalfH)
                for (i in (targetPts - 1) downTo 0) lineTo(originX + i * stepX, midY + sampled[i] * maxHalfH)
                close()
            }
            drawPath(path = fillPath, color = fgCol.copy(alpha = 0.76f))
        }

        WaveformStyle.HOLLOW_LINE -> {
            val stepX = drawWidth / (targetPts - 1).coerceAtLeast(1).toFloat()
            val topPath = Path()
            val botPath = Path()
            val fillPath = Path().apply { moveTo(originX, midY) }
            for (i in 0 until targetPts) {
                val x = originX + i * stepX
                val dy = sampled[i] * maxHalfH
                if (i == 0) {
                    topPath.moveTo(x, midY - dy)
                    botPath.moveTo(x, midY + dy)
                } else {
                    topPath.lineTo(x, midY - dy)
                    botPath.lineTo(x, midY + dy)
                }
                fillPath.lineTo(x, midY - dy)
            }
            for (i in (targetPts - 1) downTo 0) {
                fillPath.lineTo(originX + i * stepX, midY + sampled[i] * maxHalfH)
            }
            fillPath.close()

            drawPath(path = fillPath, color = clipColor.copy(alpha = 0.16f))
            val strokeBrush = Brush.horizontalGradient(
                colors = listOf(accentPrimary, fgCol.copy(alpha = 0.92f), accentSecondary),
                startX = originX,
                endX = originX + drawWidth
            )
            val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(path = topPath, brush = strokeBrush, style = stroke)
            drawPath(path = botPath, brush = strokeBrush, style = stroke)
        }

        WaveformStyle.IRIDES_GLOW -> {
            val stepX = drawWidth / (targetPts - 1).coerceAtLeast(1).toFloat()
            val outerPath = Path().apply {
                moveTo(originX, midY)
                for (i in 0 until targetPts) lineTo(originX + i * stepX, midY - sampled[i] * maxHalfH)
                for (i in (targetPts - 1) downTo 0) lineTo(originX + i * stepX, midY + sampled[i] * maxHalfH)
                close()
            }
            val corePath = Path().apply {
                moveTo(originX, midY)
                for (i in 0 until targetPts) lineTo(originX + i * stepX, midY - sampled[i] * maxHalfH * 0.48f)
                for (i in (targetPts - 1) downTo 0) lineTo(originX + i * stepX, midY + sampled[i] * maxHalfH * 0.48f)
                close()
            }
            // Signature Iridescent Horizontal + Luminous Core Beam ("光波")
            val iridesBrush = Brush.horizontalGradient(
                colors = listOf(
                    accentPrimary.copy(alpha = 0.88f),
                    clipColor.copy(alpha = 0.92f),
                    accentSecondary.copy(alpha = 0.88f),
                    accentPrimary.copy(alpha = 0.88f)
                ),
                startX = originX,
                endX = originX + drawWidth
            )
            drawPath(path = outerPath, brush = iridesBrush)
            drawPath(
                path = corePath,
                color = if (isLight) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.34f)
            )
            // Crisp upper edge light rim
            val rimPath = Path()
            for (i in 0 until targetPts) {
                val x = originX + i * stepX
                val y = midY - sampled[i] * maxHalfH
                if (i == 0) rimPath.moveTo(x, y) else rimPath.lineTo(x, y)
            }
            drawPath(
                path = rimPath,
                color = Color.White.copy(alpha = if (isLight) 0.55f else 0.48f),
                style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/**
 * Pixel-locked fixed-grid waveform renderer for real-time audio recording.
 * Every column k is permanently anchored to x = k * stepPx and samples the fixed
 * peak bucket range corresponding to [k * secPerCol, (k + 1) * secPerCol].
 * Previously drawn columns NEVER shift or change height as new audio arrives.
 */
fun DrawScope.drawLiveLockedWaveform(
    peaks: List<Float>,
    bucketSec: Double,
    bpm: Double,
    pxPerBeat: Float,
    originX: Float = 0f,
    drawWidth: Float = size.width,
    drawHeight: Float = size.height,
    clipColor: Color,
    accentPrimary: Color,
    accentSecondary: Color,
    isLight: Boolean,
    gainVisual: Float = 1.0f,
    style: WaveformStyle = WaveformStyle.IRIDES_GLOW
) {
    if (peaks.isEmpty() || drawWidth <= 4f || drawHeight <= 4f || bucketSec <= 1e-6 || pxPerBeat <= 0.1f) return

    val safeBpm = bpm.coerceIn(20.0, 400.0)
    val secPerBeat = 60.0 / safeBpm
    val stepPx = when (style) {
        WaveformStyle.BARS -> 4.2.dp.toPx()
        else -> 2.0.dp.toPx()
    }.coerceAtLeast(1.5f)

    val secPerCol = (stepPx / pxPerBeat) * secPerBeat
    if (secPerCol <= 1e-6) return

    val capturedSec = peaks.size * bucketSec
    val completedCols = floor((capturedSec - 1e-9) / secPerCol).toInt().coerceAtLeast(0)
    val maxVisibleCols = ceil(drawWidth / stepPx).toInt().coerceAtLeast(0)
    val colCount = min(completedCols, maxVisibleCols)
    if (colCount <= 0) return

    val lastPeakIdx = peaks.lastIndex
    val sampled = FloatArray(colCount) { k ->
        val t0 = k * secPerCol
        val t1 = (k + 1) * secPerCol
        val r0 = floor((t0 + 1e-9) / bucketSec).toInt().coerceIn(0, lastPeakIdx)
        val r1 = (ceil((t1 - 1e-9) / bucketSec).toInt() - 1).coerceIn(r0, lastPeakIdx)
        var peak = 0f
        var idx = r0
        while (idx <= r1) {
            val v = peaks[idx]
            if (v > peak) peak = v
            idx++
        }
        (peak * gainVisual).coerceIn(0.02f, 1.0f)
    }

    val midY = drawHeight * 0.5f
    val maxHalfH = drawHeight * 0.45f
    val fgCol = if (isLight) Color(0xFF1F2229) else Color.White
    val fixedGradSpanW = max(pxPerBeat * 8f, stepPx * 24f)

    clipRect(left = originX, top = 0f, right = originX + drawWidth, bottom = drawHeight) {
        // Subtle center zero-crossing baseline
        drawLine(
            color = fgCol.copy(alpha = 0.20f),
            start = Offset(originX, midY),
            end = Offset(originX + drawWidth, midY),
            strokeWidth = 0.7.dp.toPx()
        )

        when (style) {
            WaveformStyle.BARS -> {
                val barW = (stepPx * 0.64f).coerceIn(1.5.dp.toPx(), 6.dp.toPx())
                val barBrush = Brush.verticalGradient(
                    colors = listOf(accentPrimary, clipColor, accentSecondary),
                    startY = midY - maxHalfH,
                    endY = midY + maxHalfH
                )
                for (i in 0 until colCount) {
                    val s = sampled[i]
                    val halfH = (s * maxHalfH).coerceAtLeast(1.4.dp.toPx())
                    val x = originX + i * stepPx + (stepPx - barW) * 0.5f
                    drawRoundRect(
                        brush = barBrush,
                        topLeft = Offset(x, midY - halfH),
                        size = Size(barW, halfH * 2f),
                        cornerRadius = CornerRadius(barW * 0.45f)
                    )
                }
            }

            WaveformStyle.CLASSIC_FILL -> {
                val fillPath = Path().apply {
                    moveTo(originX, midY)
                    for (i in 0 until colCount) lineTo(originX + i * stepPx, midY - sampled[i] * maxHalfH)
                    for (i in (colCount - 1) downTo 0) lineTo(originX + i * stepPx, midY + sampled[i] * maxHalfH)
                    close()
                }
                drawPath(path = fillPath, color = fgCol.copy(alpha = 0.76f))
            }

            WaveformStyle.HOLLOW_LINE -> {
                val topPath = Path()
                val botPath = Path()
                val fillPath = Path().apply { moveTo(originX, midY) }
                for (i in 0 until colCount) {
                    val x = originX + i * stepPx
                    val dy = sampled[i] * maxHalfH
                    if (i == 0) {
                        topPath.moveTo(x, midY - dy)
                        botPath.moveTo(x, midY + dy)
                    } else {
                        topPath.lineTo(x, midY - dy)
                        botPath.lineTo(x, midY + dy)
                    }
                    fillPath.lineTo(x, midY - dy)
                }
                for (i in (colCount - 1) downTo 0) {
                    fillPath.lineTo(originX + i * stepPx, midY + sampled[i] * maxHalfH)
                }
                fillPath.close()

                drawPath(path = fillPath, color = clipColor.copy(alpha = 0.16f))
                val strokeBrush = Brush.horizontalGradient(
                    colors = listOf(accentPrimary, fgCol.copy(alpha = 0.92f), accentSecondary),
                    startX = originX,
                    endX = originX + fixedGradSpanW,
                    tileMode = TileMode.Mirror
                )
                val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(path = topPath, brush = strokeBrush, style = stroke)
                drawPath(path = botPath, brush = strokeBrush, style = stroke)
            }

            WaveformStyle.IRIDES_GLOW -> {
                val outerPath = Path().apply {
                    moveTo(originX, midY)
                    for (i in 0 until colCount) lineTo(originX + i * stepPx, midY - sampled[i] * maxHalfH)
                    for (i in (colCount - 1) downTo 0) lineTo(originX + i * stepPx, midY + sampled[i] * maxHalfH)
                    close()
                }
                val corePath = Path().apply {
                    moveTo(originX, midY)
                    for (i in 0 until colCount) lineTo(originX + i * stepPx, midY - sampled[i] * maxHalfH * 0.48f)
                    for (i in (colCount - 1) downTo 0) lineTo(originX + i * stepPx, midY + sampled[i] * maxHalfH * 0.48f)
                    close()
                }
                val iridesBrush = Brush.horizontalGradient(
                    colors = listOf(
                        accentPrimary.copy(alpha = 0.88f),
                        clipColor.copy(alpha = 0.92f),
                        accentSecondary.copy(alpha = 0.88f),
                        accentPrimary.copy(alpha = 0.88f)
                    ),
                    startX = originX,
                    endX = originX + fixedGradSpanW,
                    tileMode = TileMode.Mirror
                )
                drawPath(path = outerPath, brush = iridesBrush)
                drawPath(
                    path = corePath,
                    color = if (isLight) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.34f)
                )
                val rimPath = Path()
                for (i in 0 until colCount) {
                    val x = originX + i * stepPx
                    val y = midY - sampled[i] * maxHalfH
                    if (i == 0) rimPath.moveTo(x, y) else rimPath.lineTo(x, y)
                }
                drawPath(
                    path = rimPath,
                    color = Color.White.copy(alpha = if (isLight) 0.55f else 0.48f),
                    style = Stroke(width = 1.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }
}
