package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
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
import kotlin.math.abs
import kotlin.math.roundToInt

/** Value range of one automation lane. Matches MixLane.valid(). */
private fun laneRange(parameter: MixParameter): ClosedFloatingPointRange<Float> = when (parameter) {
    MixParameter.FADER -> 0f..1.5f
    MixParameter.PAN -> -1f..1f
    MixParameter.SEND -> 0f..1f
}

/** Timeline length used by the editor: the longest clip/loop end, at least 16 beats, rounded to a bar. */
private fun automationEndBeat(project: DawProjectModel): Double {
    var end = maxOf(16.0, project.loopEndBeat)
    project.tracks.forEach { t ->
        t.clips.forEach { c -> end = maxOf(end, c.startBeat + c.lengthBeats) }
    }
    val beatUnit = 4.0
    return ((end / beatUnit).toInt() + 1).toDouble().coerceAtMost(256.0) * beatUnit
}

private fun MixParameter.label(isZh: Boolean): String = when (this) {
    MixParameter.FADER -> if (isZh) "推子" else "Fader"
    MixParameter.PAN -> if (isZh) "声像" else "Pan"
    MixParameter.SEND -> if (isZh) "发送" else "Send"
}

private fun formatLaneValue(parameter: MixParameter, value: Float): String = when (parameter) {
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

/**
 * Compact visual editor for the mix automation lanes of one channel (fader / pan / per-send level).
 * Tap empty space to add a point, drag a point to move it, long-press a point to remove it.
 * Edits are handed back as a whole MixRoute so the caller can run the same validation it uses
 * for every other mixer edit (MixerRouting.orderedBuses).
 */
@Composable
internal fun MixAutomationPanel(
    project: DawProjectModel,
    route: MixRoute,
    accent: Color,
    onChange: (MixRoute) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val endBeat = remember(project.tracks, project.loopEndBeat) { automationEndBeat(project) }
    val sends: List<MixSend> = route.sends
    var param by remember(route) { mutableStateOf(if (route.lanes.isNotEmpty()) route.lanes.first().parameter else MixParameter.FADER) }
    var sendId by remember(route) { mutableStateOf(route.lanes.firstOrNull { it.parameter == MixParameter.SEND }?.sendBusId ?: sends.firstOrNull()?.busId) }
    if (param == MixParameter.SEND && sendId != null && sends.none { it.busId == sendId }) {
        sendId = sends.firstOrNull()?.busId
    }
    val activeSendId = if (param == MixParameter.SEND) sendId else null
    val lane: MixLane? = route.lanes.firstOrNull { it.parameter == param && it.sendBusId == activeSendId }
    val points: List<MixPoint> = lane?.points.orEmpty()
    val range = laneRange(param)
    var selectedIndex by remember(param, activeSendId, lane?.points) { mutableStateOf(-1) }
    var dragIndex by remember(param, activeSendId) { mutableStateOf(-1) }

    fun commit(newPoints: List<MixPoint>, enabled: Boolean = lane?.enabled ?: true) {
        val clean = newPoints.sortedBy { it.beat }.distinctBy { it.beat }
        val others = route.lanes.filterNot { it.parameter == param && it.sendBusId == activeSendId }
        val newLanes = if (clean.isEmpty()) others else others + MixLane(param, activeSendId, clean, enabled)
        onChange(route.copy(lanes = newLanes))
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MixParameter.entries.forEach { candidate ->
                MixPill(candidate.label(isZh), active = candidate == param) { param = candidate }
            }
        }
        if (param == MixParameter.SEND) {
            if (sends.isEmpty()) {
                Text(
                    if (isZh) "先为该通道添加一条发送，再编辑发送自动化" else "Add a send to this channel before editing send automation",
                    color = p.textMuted, fontSize = 9.5.sp
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sends.forEach { send ->
                        val busName = project.mixBuses.firstOrNull { it.id == send.busId }?.name ?: send.busId
                        MixPill(busName, active = send.busId == sendId) { sendId = send.busId }
                    }
                }
            }
        }
        if (lane != null || param != MixParameter.SEND || sends.isNotEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgDeepest.copy(alpha = 0.55f))
            ) {
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .pointerInput(param, activeSendId, points, endBeat) {
                            detectTapGestures(
                                onTap = { pos ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val beat = (pos.x / w * endBeat).coerceIn(0.0, endBeat)
                                    val value = valueAt(pos.y, h, range)
                                    val nearest = points.indexOfFirst { abs(xOf(it.beat, w, endBeat) - pos.x) <= 22.dp.toPx() && abs(yOf(it.value, h, range) - pos.y) <= 22.dp.toPx() }
                                    if (nearest >= 0) {
                                        selectedIndex = nearest
                                    } else {
                                        val roundedBeat = (beat * 4.0).roundToInt() / 4.0
                                        commit((points.filterNot { abs(it.beat - roundedBeat) < 0.01 } + MixPoint(roundedBeat, value)).sortedBy { it.beat }, enabled = true)
                                    }
                                },
                                onLongPress = { pos ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nearest = points.indices.minByOrNull { abs(xOf(points[it].beat, w, endBeat) - pos.x) + abs(yOf(points[it].value, h, range) - pos.y) }
                                    if (nearest != null && abs(xOf(points[nearest].beat, w, endBeat) - pos.x) <= 28.dp.toPx() && abs(yOf(points[nearest].value, h, range) - pos.y) <= 28.dp.toPx()) {
                                        selectedIndex = -1
                                        commit(points.filterIndexed { idx, _ -> idx != nearest })
                                    }
                                }
                            )
                        }
                        .pointerInput(param, activeSendId, points, endBeat) {
                            fun hitIndex(pos: Offset): Int {
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                return points.indices.minByOrNull {
                                    abs(xOf(points[it].beat, w, endBeat) - pos.x) + abs(yOf(points[it].value, h, range) - pos.y)
                                }?.takeIf {
                                    abs(xOf(points[it].beat, w, endBeat) - pos.x) <= 28.dp.toPx() && abs(yOf(points[it].value, h, range) - pos.y) <= 28.dp.toPx()
                                } ?: -1
                            }
                            detectDragGestures(
                                onDragStart = { pos -> dragIndex = hitIndex(pos); if (dragIndex >= 0) selectedIndex = dragIndex },
                                onDragEnd = { dragIndex = -1 },
                                onDragCancel = { dragIndex = -1 },
                                onDrag = { change, _ ->
                                    if (dragIndex in points.indices) {
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val lo = if (dragIndex > 0) points[dragIndex - 1].beat + 0.0625 else 0.0
                                        val hi = if (dragIndex < points.lastIndex) points[dragIndex + 1].beat - 0.0625 else endBeat
                                        val beat = (change.position.x / w * endBeat).coerceIn(lo, hi)
                                        val value = valueAt(change.position.y, h, range)
                                        val next = points.toMutableList()
                                        next[dragIndex] = next[dragIndex].copy(beat = beat, value = value)
                                        commit(next)
                                    } else {
                                        change.consume()
                                    }
                                }
                            )
                        }
                ) {
                    val w = size.width
                    val h = size.height
                    val grid = p.borderHairline
                    var b = 0.0
                    while (b <= endBeat + 0.001) {
                        val x = xOf(b, w, endBeat)
                        drawLine(grid, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                        b += 4.0
                    }
                    drawLine(grid, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
                    val color = if (lane?.enabled == false) p.textMuted else accent
                    if (points.isNotEmpty()) {
                        val path = Path()
                        // Before the first point the manual value wins: extend flat at the first value.
                        path.moveTo(0f, yOf(points.first().value, h, range))
                        points.forEach { pt -> path.lineTo(xOf(pt.beat, w, endBeat), yOf(pt.value, h, range)) }
                        path.lineTo(w, yOf(points.last().value, h, range))
                        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
                        points.forEachIndexed { idx, pt ->
                            val c = Offset(xOf(pt.beat, w, endBeat), yOf(pt.value, h, range))
                            if (idx == selectedIndex) drawCircle(color, 7.dp.toPx(), c)
                            drawCircle(if (idx == selectedIndex) p.bgElevated else color, 4.5.dp.toPx(), c)
                            if (idx == selectedIndex) drawCircle(color, 4.5.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                        }
                    } else {
                        val mid = yOf(range.start + (range.endInclusive - range.start) / 2f, h, range)
                        drawLine(
                            color.copy(alpha = 0.5f), Offset(0f, mid), Offset(w, mid),
                            strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MixPill(
                    if (isZh) (if (lane?.enabled == false) "已停用" else "已启用") else (if (lane?.enabled == false) "Off" else "On"),
                    active = lane?.enabled != false
                ) {
                    if (lane != null) commit(lane.points, enabled = !lane.enabled)
                }
                if (lane != null) {
                    MixPill(if (isZh) "清除此参数" else "Clear") { commit(emptyList()) }
                }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                Text(
                    if (isZh) "点空白加点 · 拖动移动 · 长按删除" else "Tap to add · drag to move · long-press to delete",
                    color = p.textMuted, fontSize = 9.sp
                )
            }
            if (points.isNotEmpty()) {
                val selected = points.getOrNull(selectedIndex)
                Text(
                    text = if (selected != null) {
                        if (isZh) "已选点：第 ${"%.2f".format(selected.beat)} 拍 · ${formatLaneValue(param, selected.value)}"
                        else "Selected: beat ${"%.2f".format(selected.beat)} · ${formatLaneValue(param, selected.value)}"
                    } else {
                        if (isZh) "${points.size} 个点 · 范围 ${range.start}..${range.endInclusive}" else "${points.size} points · range ${range.start}..${range.endInclusive}"
                    },
                    color = p.textMuted, fontSize = 9.sp, maxLines = 1
                )
            }
        }
    }
}

private fun xOf(beat: Double, width: Float, endBeat: Double): Float =
    if (width <= 0f || endBeat <= 0.0) 0f else ((beat / endBeat) * width).toFloat().coerceIn(0f, width)

private fun yOf(value: Float, height: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4f)
    val t = ((value - range.start) / span).coerceIn(0f, 1f)
    return (1f - t) * height
}

private fun valueAt(y: Float, height: Float, range: ClosedFloatingPointRange<Float>): Float {
    val t = (1f - (y / height.coerceAtLeast(1f))).coerceIn(0f, 1f)
    return range.start + t * (range.endInclusive - range.start)
}
