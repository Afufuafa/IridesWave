package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.DawProjectModel
import com.irideswave.model.MixLane
import com.irideswave.model.MixParameter
import com.irideswave.model.MixPoint
import com.irideswave.model.MixRoute
import com.irideswave.model.MixSend
import com.irideswave.model.TrackModel
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private fun mixLaneRange(parameter: MixParameter): ClosedFloatingPointRange<Float> = when (parameter) {
    MixParameter.FADER -> 0f..1.5f
    MixParameter.PAN -> -1f..1f
    MixParameter.SEND -> 0f..1f
}

private fun mixParamLabel(parameter: MixParameter, isZh: Boolean): String = when (parameter) {
    MixParameter.FADER -> if (isZh) "推子" else "Fader"
    MixParameter.PAN -> if (isZh) "声像" else "Pan"
    MixParameter.SEND -> if (isZh) "发送" else "Send"
}

private fun formatMixValue(parameter: MixParameter, value: Float): String = when (parameter) {
    MixParameter.FADER -> {
        val db = if (value <= 0.001f) null else 20.0 * kotlin.math.log10(value.toDouble())
        if (db == null) "-∞" else "%+.1f dB".format(db)
    }
    MixParameter.PAN -> {
        val v = (value * 100).roundToInt()
        when {
            v == 0 -> "C"
            v < 0 -> "L${-v}"
            else -> "R$v"
        }
    }
    MixParameter.SEND -> "${(value * 100).roundToInt()}%"
}

private fun automationTimelineEnd(project: DawProjectModel, track: TrackModel): Double {
    var end = maxOf(16.0, project.loopEndBeat)
    project.tracks.forEach { t -> t.clips.forEach { c -> end = maxOf(end, c.startBeat + c.lengthBeats) } }
    track.clips.forEach { c -> end = maxOf(end, c.startBeat + c.lengthBeats) }
    return ((end / 4.0).toInt() + 1).toDouble().coerceAtMost(256.0) * 4.0
}

private fun xOfBeat(beat: Double, width: Float, endBeat: Double): Float =
    if (width <= 0f || endBeat <= 0.0) 0f else ((beat / endBeat) * width).toFloat().coerceIn(0f, width)

private fun yOfValue(value: Float, height: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4f)
    val t = ((value - range.start) / span).coerceIn(0f, 1f)
    return (1f - t) * height
}

private fun valueAtY(y: Float, height: Float, range: ClosedFloatingPointRange<Float>): Float {
    val t = (1f - (y / height.coerceAtLeast(1f))).coerceIn(0f, 1f)
    return range.start + t * (range.endInclusive - range.start)
}

/**
 * Channel automation editor shown in the bottom dock "自动化" tab. It shares the clip-envelope
 * interaction model (control points + freehand draw, grid snap, tap-add / drag-move / long-press
 * delete) but its time axis is the absolute song timeline, so a lane spans every clip of the track.
 * The master channel has no MixRoute and is therefore not offered here.
 */
@Composable
internal fun AutomationTimelinePanel(
    project: DawProjectModel,
    track: TrackModel,
    playheadBeat: () -> Double,
    onEdit: (DawProjectModel, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val accent = Color(track.colorHex.toInt())
    val route: MixRoute = track.mixRoute
    val sends: List<MixSend> = route.sends
    val endBeat = remember(project.tracks, project.loopEndBeat, track.trackUid) { automationTimelineEnd(project, track) }
    val density = LocalDensity.current
    val beatPx = with(density) { 26.dp.toPx() }
    val contentWidth = with(density) { (endBeat * beatPx).toFloat().toDp() }
    val scroll = rememberScrollState()

    var param by remember(track.trackUid) {
        mutableStateOf(route.lanes.firstOrNull()?.parameter ?: MixParameter.FADER)
    }
    var sendId by remember(track.trackUid) {
        mutableStateOf(route.lanes.firstOrNull { it.parameter == MixParameter.SEND }?.sendBusId ?: sends.firstOrNull()?.busId)
    }
    if (param == MixParameter.SEND && sendId != null && sends.none { it.busId == sendId }) {
        sendId = sends.firstOrNull()?.busId
    }
    if (param == MixParameter.SEND && sends.isEmpty()) param = MixParameter.FADER
    val activeSendId = if (param == MixParameter.SEND) sendId else null
    val laneKey = param to activeSendId
    val lane: MixLane? = route.lanes.firstOrNull { it.parameter == param && it.sendBusId == activeSendId }
    var localPoints by remember(track.trackUid, laneKey) { mutableStateOf(lane?.points.orEmpty()) }
    LaunchedEffect(lane?.points, laneKey) { localPoints = lane?.points.orEmpty() }
    var freehand by remember { mutableStateOf(false) }
    var playhead by remember { mutableStateOf(0.0) }
    val playheadProvider by rememberUpdatedState(playheadBeat)
    LaunchedEffect(Unit) {
        while (true) {
            playhead = playheadProvider()
            delay(40)
        }
    }
    val range = mixLaneRange(param)
    val clipSpans = remember(track.clips) { track.clips.map { it.startBeat to (it.startBeat + it.lengthBeats) } }

    fun writePoints(points: List<MixPoint>, enable: Boolean = lane?.enabled ?: true, commit: Boolean) {
        val clean = points.sortedBy { it.beat }.distinctBy { it.beat }
        localPoints = clean
        if (!commit) return
        val others = route.lanes.filterNot { it.parameter == param && it.sendBusId == activeSendId }
        val newLanes = if (clean.isEmpty()) others else others + MixLane(param, activeSendId, clean, enable)
        if (newLanes == route.lanes) return
        onEdit(
            project.copy(tracks = project.tracks.map { t -> if (t.index == track.index) t.copy(mixRoute = t.mixRoute.copy(lanes = newLanes)) else t }),
            if (isZh) "自动化 ${track.name}" else "Automation ${track.name}"
        )
    }

    Column(modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (isZh) "自动化 · ${track.name}" else "Automation · ${track.name}",
                color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            MixPill(if (isZh) "点模式" else "Points", active = !freehand) { freehand = false }
            MixPill(if (isZh) "手绘" else "Freehand", active = freehand) { freehand = true }
            if (lane != null) {
                MixPill(
                    if (isZh) (if (lane.enabled) "启用" else "停用") else (if (lane.enabled) "Active" else "Off"),
                    active = lane.enabled
                ) { writePoints(lane.points, enable = !lane.enabled, commit = true) }
                MixPill(if (isZh) "清除" else "Clear") { writePoints(emptyList(), commit = true) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MixPill(mixParamLabel(MixParameter.FADER, isZh), active = param == MixParameter.FADER) { param = MixParameter.FADER }
            MixPill(mixParamLabel(MixParameter.PAN, isZh), active = param == MixParameter.PAN) { param = MixParameter.PAN }
            if (sends.isNotEmpty()) {
                MixPill(mixParamLabel(MixParameter.SEND, isZh), active = param == MixParameter.SEND) {
                    param = MixParameter.SEND
                    if (sendId == null) sendId = sends.firstOrNull()?.busId
                }
                if (param == MixParameter.SEND) {
                    sends.forEach { send ->
                        val busName = project.mixBuses.firstOrNull { it.id == send.busId }?.name ?: send.busId
                        MixPill(busName, active = send.busId == sendId) { sendId = send.busId }
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(min = 110.dp)
                .clip(StudioRoundedShape(12.dp))
                .background(p.bgDeepest.copy(alpha = 0.55f))
        ) {
            Box(Modifier.fillMaxSize().horizontalScroll(scroll)) {
                AutomationLaneCanvas(
                    points = localPoints,
                    range = range,
                    endBeat = endBeat,
                    accent = accent,
                    enabled = lane?.enabled != false,
                    freehand = freehand,
                    loopEnabled = project.loopEnabled,
                    loopStart = project.loopStartBeat,
                    loopEnd = project.loopEndBeat,
                    clipSpans = clipSpans,
                    playheadBeat = playhead,
                    snapBeats = 0.125,
                    gridBeats = 4.0,
                    modifier = Modifier.width(contentWidth).fillMaxHeight()
                ) { next, commit -> writePoints(next, commit = commit) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (isZh) {
                    if (freehand) "按住拖动连续写入曲线，松手完成"
                    else "点空白加点 · 拖动移动点 · 长按删除点（吸附 1/8 拍）"
                } else {
                    if (freehand) "Drag to draw the curve continuously; release to commit"
                    else "Tap to add · drag to move · long-press to delete (1/8 beat snap)"
                },
                color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            if (localPoints.isNotEmpty()) {
                Text(
                    if (isZh) "${localPoints.size} 点 · ${range.start}..${range.endInclusive}" else "${localPoints.size} pts · ${range.start}..${range.endInclusive}",
                    color = p.textMuted, fontSize = 9.sp, maxLines = 1
                )
            }
        }
    }
}

/**
 * Reusable lane canvas: breakpoint nodes + optional freehand drawing. It is deliberately
 * parameter-agnostic — the caller decides what the (beat, value) points mean — so clip envelopes
 * and channel automation can share the same interaction.
 */
@Composable
private fun AutomationLaneCanvas(
    points: List<MixPoint>,
    range: ClosedFloatingPointRange<Float>,
    endBeat: Double,
    accent: Color,
    enabled: Boolean,
    freehand: Boolean,
    loopEnabled: Boolean,
    loopStart: Double,
    loopEnd: Double,
    clipSpans: List<Pair<Double, Double>>,
    playheadBeat: Double,
    snapBeats: Double,
    gridBeats: Double,
    modifier: Modifier = Modifier,
    onChange: (List<MixPoint>, Boolean) -> Unit
) {
    val p = LocalStudioPalette.current
    val hitPx = with(LocalDensity.current) { 26.dp.toPx() }
    val pts by rememberUpdatedState(points)
    val onChangeLatest by rememberUpdatedState(onChange)
    val freehandNow by rememberUpdatedState(freehand)
    val snapNow by rememberUpdatedState(snapBeats)
    var selectedIndex by remember { mutableStateOf(-1) }
    var dragIndex by remember { mutableStateOf(-1) }
    var strokeStartBeat by remember { mutableStateOf(0.0) }
    var strokeSamples by remember { mutableStateOf<List<MixPoint>>(emptyList()) }
    var strokeBase by remember { mutableStateOf<List<MixPoint>>(emptyList()) }

    fun nearestIndex(pos: Offset, w: Float, h: Float): Int = pts.indices.minByOrNull { i ->
        abs(xOfBeat(pts[i].beat, w, endBeat) - pos.x) + abs(yOfValue(pts[i].value, h, range) - pos.y)
    }?.takeIf { i ->
        abs(xOfBeat(pts[i].beat, w, endBeat) - pos.x) <= hitPx && abs(yOfValue(pts[i].value, h, range) - pos.y) <= hitPx
    } ?: -1

    Canvas(
        modifier
            .pointerInput(endBeat, range, freehand, gridBeats) {
                detectTapGestures(
                    onTap = { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val hit = nearestIndex(pos, w, h)
                        if (hit >= 0) {
                            selectedIndex = hit
                        } else {
                            val beat = snapTo((pos.x / w).toDouble() * endBeat, snapNow)
                            val value = valueAtY(pos.y, h, range)
                            selectedIndex = -1
                            onChangeLatest((pts.filterNot { abs(it.beat - beat) < 1e-6 } + MixPoint(beat, value)).sortedBy { it.beat }, true)
                        }
                    },
                    onLongPress = { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val hit = nearestIndex(pos, w, h)
                        if (hit >= 0) {
                            selectedIndex = -1
                            onChangeLatest(pts.filterIndexed { i, _ -> i != hit }, true)
                        }
                    }
                )
            }
            .pointerInput(endBeat, range, freehand, gridBeats) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        if (freehandNow) {
                            val beat = snapTo((pos.x / w).toDouble() * endBeat, snapNow)
                            val value = valueAtY(pos.y, h, range)
                            strokeStartBeat = beat
                            strokeBase = pts
                            strokeSamples = listOf(MixPoint(beat, value))
                            onChangeLatest((pts.filterNot { abs(it.beat - beat) < 1e-6 } + MixPoint(beat, value)).sortedBy { it.beat }, false)
                        } else {
                            dragIndex = nearestIndex(pos, w, h)
                            selectedIndex = dragIndex
                        }
                    },
                    onDragEnd = {
                        if (freehandNow) {
                            val end = strokeSamples.lastOrNull()?.beat ?: strokeStartBeat
                            val merged = (strokeBase.filter { it.beat < strokeStartBeat - 1e-6 || it.beat > end + 1e-6 } + strokeSamples).sortedBy { it.beat }
                            strokeSamples = emptyList()
                            onChangeLatest(merged, true)
                        }
                        dragIndex = -1
                    },
                    onDragCancel = {
                        if (freehandNow) {
                            strokeSamples = emptyList()
                            onChangeLatest(strokeBase, false)
                        }
                        dragIndex = -1
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        if (freehandNow) {
                            val beat = snapTo((change.position.x / w).toDouble() * endBeat, snapNow)
                            val value = valueAtY(change.position.y, h, range)
                            val last = strokeSamples.lastOrNull()
                            if (last == null || beat > last.beat + 1e-6) {
                                strokeSamples = strokeSamples + MixPoint(beat, value)
                            } else if (last.beat == beat) {
                                strokeSamples = strokeSamples.dropLast(1) + MixPoint(beat, value)
                            }
                            val end = strokeSamples.lastOrNull()?.beat ?: strokeStartBeat
                            val merged = (strokeBase.filter { it.beat < strokeStartBeat - 1e-6 || it.beat > end + 1e-6 } + strokeSamples).sortedBy { it.beat }
                            onChangeLatest(merged, false)
                        } else if (dragIndex in pts.indices) {
                            val lo = if (dragIndex > 0) pts[dragIndex - 1].beat + 0.0625 else 0.0
                            val hi = if (dragIndex < pts.lastIndex) pts[dragIndex + 1].beat - 0.0625 else endBeat
                            val beat = ((change.position.x / w).toDouble() * endBeat).coerceIn(lo, hi)
                            val value = valueAtY(change.position.y, h, range)
                            val next = pts.toMutableList()
                            next[dragIndex] = next[dragIndex].copy(beat = beat, value = value)
                            onChangeLatest(next, false)
                        }
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val grid = p.borderHairline
        // clip spans of this track, so an absolute-beat lane still shows where the clips are
        clipSpans.forEach { (a, b) ->
            val x1 = xOfBeat(a, w, endBeat)
            val x2 = xOfBeat(b, w, endBeat)
            if (x2 > x1) drawRect(accent.copy(alpha = 0.10f), Offset(x1, 0f), Size(x2 - x1, h))
        }
        if (loopEnabled) {
            val x1 = xOfBeat(loopStart, w, endBeat)
            val x2 = xOfBeat(loopEnd, w, endBeat)
            if (x2 > x1) drawRect(p.accentPrimary.copy(alpha = 0.06f), Offset(x1, 0f), Size(x2 - x1, h))
        }
        var b = 0.0
        while (b <= endBeat + 0.001) {
            val x = xOfBeat(b, w, endBeat)
            drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = if (b % 4.0 == 0.0) 1.5f else 1f)
            b += gridBeats
        }
        drawLine(grid, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
        if (playheadBeat > 0.0) {
            val x = xOfBeat(playheadBeat, w, endBeat)
            drawLine(p.accentPrimary.copy(alpha = 0.8f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f)
        }
        val color = if (enabled) accent else p.textMuted
        if (points.isNotEmpty()) {
            val path = Path()
            path.moveTo(0f, yOfValue(points.first().value, h, range))
            points.forEach { pt -> path.lineTo(xOfBeat(pt.beat, w, endBeat), yOfValue(pt.value, h, range)) }
            path.lineTo(w, yOfValue(points.last().value, h, range))
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
            points.forEachIndexed { idx, pt ->
                val c = Offset(xOfBeat(pt.beat, w, endBeat), yOfValue(pt.value, h, range))
                if (idx == selectedIndex) drawCircle(color, 7.dp.toPx(), c)
                drawCircle(if (idx == selectedIndex) p.bgElevated else color, 4.5.dp.toPx(), c)
                if (idx == selectedIndex) drawCircle(color, 4.5.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
            }
        } else {
            val mid = yOfValue(range.start + (range.endInclusive - range.start) / 2f, h, range)
            drawLine(
                color.copy(alpha = 0.5f), Offset(0f, mid), Offset(w, mid),
                strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
            )
        }
    }
}

private fun snapTo(beat: Double, step: Double): Double {
    if (step <= 0.0) return beat
    return (beat / step).roundToInt() * step
}
