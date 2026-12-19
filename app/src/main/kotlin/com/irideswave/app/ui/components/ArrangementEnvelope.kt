package com.irideswave.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.ClipEnvelopeLane
import com.irideswave.model.DawProjectModel
import com.irideswave.model.EnvelopeParamType
import com.irideswave.model.EnvelopePoint
import com.irideswave.model.MidiClipModel
import com.irideswave.model.MixLane
import com.irideswave.model.MixParameter
import com.irideswave.model.MixPoint
import com.irideswave.model.TrackModel
import kotlin.math.abs
import kotlin.math.roundToInt

/** Scope of the arrangement envelope edit mode. */
enum class ArrEnvelopeScope { CHANNEL, CLIP }

/** UI state of the arrangement "包络模式" (envelope overlay over the track clips). */
data class ArrEnvelopeUi(
    val enabled: Boolean = false,
    val scope: ArrEnvelopeScope = ArrEnvelopeScope.CHANNEL,
    val mixParam: MixParameter = MixParameter.FADER,
    val sendBusId: String? = null,
    val clipParam: EnvelopeParamType = EnvelopeParamType.CLIP_GAIN,
    val freehand: Boolean = false
)

private val vocalOnlyClipParams = setOf(
    EnvelopeParamType.VOCAL_DYNAMICS,
    EnvelopeParamType.VOCAL_BREATH,
    EnvelopeParamType.VOCAL_GENDER,
    EnvelopeParamType.VOCAL_TENSION,
    EnvelopeParamType.VOCAL_VIBRATO,
    EnvelopeParamType.VOCAL_VIB_RATE
)

private fun arrMixRange(parameter: MixParameter): ClosedFloatingPointRange<Float> = when (parameter) {
    MixParameter.FADER -> 0f..1.5f
    MixParameter.PAN -> -1f..1f
    MixParameter.SEND -> 0f..1f
}

private fun arrMixLabel(parameter: MixParameter, isZh: Boolean): String = when (parameter) {
    MixParameter.FADER -> if (isZh) "推子" else "Fader"
    MixParameter.PAN -> if (isZh) "声像" else "Pan"
    MixParameter.SEND -> if (isZh) "发送" else "Send"
}

private fun arrSnap(beat: Double, step: Double = 0.125): Double = (beat / step).roundToInt() * step

private fun withChannelLane(track: TrackModel, param: MixParameter, sendId: String?, points: List<MixPoint>): List<MixLane> {
    val others = track.mixRoute.lanes.filterNot { it.parameter == param && it.sendBusId == (if (param == MixParameter.SEND) sendId else null) }
    return if (points.isEmpty()) others
    else others + MixLane(param, if (param == MixParameter.SEND) sendId else null, points.sortedBy { it.beat }.distinctBy { it.beat }, true)
}

private fun withClipLane(clip: MidiClipModel, param: EnvelopeParamType, points: List<EnvelopePoint>): List<ClipEnvelopeLane> {
    val others = clip.envelopes.filterNot { it.param == param }
    return if (points.isEmpty()) others
    else others + ClipEnvelopeLane(param, points.sortedBy { it.beat }.distinctBy { it.beat })
}

/**
 * Transparent overlay drawn over the arrangement track lanes while "包络模式" is on. It maps a
 * pointer position to the track row (and clip) under it and edits channel automation lanes
 * (fader / pan / send) or clip envelopes (CLIP_GAIN / PITCH_BEND / ...) with the same interaction
 * as the piano roll envelope editor: tap to add, drag to move, long-press to delete, freehand draw.
 */
@Composable
internal fun ArrangementEnvelopeOverlay(
    project: DawProjectModel,
    visibleTracks: List<TrackModel>,
    listState: LazyListState,
    beatPx: Float,
    rowPx: Float,
    ui: ArrEnvelopeUi,
    onChannelLanes: (Int, List<MixLane>) -> Unit,
    onClipEnvelopes: (Int, String, List<ClipEnvelopeLane>) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    if (!ui.enabled || beatPx <= 0f || rowPx <= 0f) return
    val padPx = with(density) { 7.dp.toPx() }
    val hitPx = with(density) { 26.dp.toPx() }
    val firstIndex = listState.firstVisibleItemIndex
    val firstOffset = listState.firstVisibleItemScrollOffset
    val originY = (firstIndex * rowPx + firstOffset).toFloat()

    // Draft while a drag/freehand stroke is in flight; null otherwise. Points live in the lane's
    // own coordinate space (channel lanes: absolute beats, clip envelopes: clip-relative beats).
    var draftTrack by remember { mutableStateOf(-1) }
    var draftClip by remember { mutableStateOf<String?>(null) }
    var draftPoints by remember { mutableStateOf<List<MixPoint>>(emptyList()) }

    val mixRange = arrMixRange(ui.mixParam)
    val sendKey = if (ui.mixParam == MixParameter.SEND) ui.sendBusId else null
    val trackByIndex = remember(visibleTracks, project) { visibleTracks.associateBy { it.index } }
    val trackByIndexLatest by rememberUpdatedState(trackByIndex)
    val uiLatest by rememberUpdatedState(ui)
    val onChannelLatest by rememberUpdatedState(onChannelLanes)
    val onClipLatest by rememberUpdatedState(onClipEnvelopes)

    Canvas(
        modifier
            .pointerInput(ui, beatPx, rowPx, originY, visibleTracks) {
                detectTapGestures(
                    onTap = { pos ->
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val rowIdx = ((pos.y + originY) / rowPx).toInt()
                        val trk = visibleTracks.getOrNull(rowIdx) ?: return@detectTapGestures
                        val rowTop = rowIdx * rowPx - originY
                        val bandTop = rowTop + padPx
                        val bandBottom = rowTop + rowPx - padPx
                        val t = ((bandBottom - pos.y) / (bandBottom - bandTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                        if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                            val lane = trk.mixRoute.lanes.firstOrNull { it.parameter == ui.mixParam && it.sendBusId == sendKey }
                            val current = lane?.points.orEmpty()
                            val hit = current.indexOfFirst { pt ->
                                abs(pt.beat * beatPx - pos.x) <= hitPx &&
                                    abs(yOfArrValue(pt.value, bandTop, bandBottom, mixRange) - pos.y) <= hitPx
                            }
                            if (hit >= 0) return@detectTapGestures
                            val value = arrValueAt(t, mixRange)
                            val snapped = arrSnap(beat)
                            val next = (current.filterNot { abs(it.beat - snapped) < 1e-6 } + MixPoint(snapped, value)).sortedBy { it.beat }
                            if (next.size <= 4096) onChannelLatest(trk.index, withChannelLane(trk, ui.mixParam, sendKey, next))
                        } else {
                            val clip = trk.clips.firstOrNull { beat >= it.startBeat && beat <= it.endBeat } ?: return@detectTapGestures
                            val rel = beat - clip.startBeat
                            val lane = clip.envelopes.firstOrNull { it.param == ui.clipParam }
                            val current = lane?.points.orEmpty()
                            val hit = current.indexOfFirst { pt ->
                                abs((clip.startBeat + pt.beat) * beatPx - pos.x) <= hitPx &&
                                    abs(yOfArrValue(pt.value, bandTop, bandBottom, 0f..1f) - pos.y) <= hitPx
                            }
                            if (hit >= 0) return@detectTapGestures
                            val value = arrValueAt(t, 0f..1f)
                            val snapped = arrSnap(rel).coerceIn(0.0, clip.lengthBeats)
                            val next = (current.filterNot { abs(it.beat - snapped) < 1e-6 } + EnvelopePoint(snapped, value)).sortedBy { it.beat }
                            if (next.size <= 4096) onClipLatest(trk.index, clip.id, withClipLane(clip, ui.clipParam, next))
                        }
                    },
                    onLongPress = { pos ->
                        val rowIdx = ((pos.y + originY) / rowPx).toInt()
                        val trk = visibleTracks.getOrNull(rowIdx) ?: return@detectTapGestures
                        val rowTop = rowIdx * rowPx - originY
                        val bandTop = rowTop + padPx
                        val bandBottom = rowTop + rowPx - padPx
                        val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                        if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                            val lane = trk.mixRoute.lanes.firstOrNull { it.parameter == ui.mixParam && it.sendBusId == sendKey } ?: return@detectTapGestures
                            val hit = lane.points.indices.minByOrNull { i ->
                                abs(lane.points[i].beat * beatPx - pos.x) + abs(yOfArrValue(lane.points[i].value, bandTop, bandBottom, mixRange) - pos.y)
                            }?.takeIf { i ->
                                abs(lane.points[i].beat * beatPx - pos.x) <= hitPx && abs(yOfArrValue(lane.points[i].value, bandTop, bandBottom, mixRange) - pos.y) <= hitPx
                            } ?: return@detectTapGestures
                            val next = lane.points.filterIndexed { i, _ -> i != hit }
                            onChannelLatest(trk.index, withChannelLane(trk, ui.mixParam, sendKey, next))
                        } else {
                            val clip = trk.clips.firstOrNull { beat >= it.startBeat && beat <= it.endBeat } ?: return@detectTapGestures
                            val lane = clip.envelopes.firstOrNull { it.param == ui.clipParam } ?: return@detectTapGestures
                            val hit = lane.points.indices.minByOrNull { i ->
                                abs((clip.startBeat + lane.points[i].beat) * beatPx - pos.x) + abs(yOfArrValue(lane.points[i].value, bandTop, bandBottom, 0f..1f) - pos.y)
                            }?.takeIf { i ->
                                abs((clip.startBeat + lane.points[i].beat) * beatPx - pos.x) <= hitPx && abs(yOfArrValue(lane.points[i].value, bandTop, bandBottom, 0f..1f) - pos.y) <= hitPx
                            } ?: return@detectTapGestures
                            val next = lane.points.filterIndexed { i, _ -> i != hit }
                            onClipLatest(trk.index, clip.id, withClipLane(clip, ui.clipParam, next))
                        }
                    }
                )
            }
            .pointerInput(ui, beatPx, rowPx, originY, visibleTracks) {
                var dragKind = 0 // 1 = channel point, 2 = clip point, 3 = freehand channel, 4 = freehand clip
                var dragIndex = -1
                var dragTrackIdx = -1
                var dragClipId: String? = null
                var strokeStart = 0.0
                var strokeSamples = emptyList<MixPoint>()
                var strokeBase = emptyList<MixPoint>()
                detectDragGestures(
                    onDragStart = { pos ->
                        val rowIdx = ((pos.y + originY) / rowPx).toInt()
                        val trk = visibleTracks.getOrNull(rowIdx) ?: return@detectDragGestures
                        val rowTop = rowIdx * rowPx - originY
                        val bandTop = rowTop + padPx
                        val bandBottom = rowTop + rowPx - padPx
                        val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                        val t = ((bandBottom - pos.y) / (bandBottom - bandTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                            val lane = trk.mixRoute.lanes.firstOrNull { it.parameter == ui.mixParam && it.sendBusId == sendKey }
                            val pts = lane?.points.orEmpty()
                            if (ui.freehand) {
                                val snapped = arrSnap(beat)
                                dragKind = 3
                                dragTrackIdx = trk.index
                                draftTrack = trk.index; draftClip = null
                                strokeBase = pts
                                strokeStart = snapped
                                strokeSamples = listOf(MixPoint(snapped, arrValueAt(t, mixRange)))
                                draftPoints = (pts.filterNot { abs(it.beat - snapped) < 1e-6 } + strokeSamples).sortedBy { it.beat }
                            } else {
                                dragIndex = pts.indices.minByOrNull { i ->
                                    abs(pts[i].beat * beatPx - pos.x) + abs(yOfArrValue(pts[i].value, bandTop, bandBottom, mixRange) - pos.y)
                                }?.takeIf { i ->
                                    abs(pts[i].beat * beatPx - pos.x) <= hitPx && abs(yOfArrValue(pts[i].value, bandTop, bandBottom, mixRange) - pos.y) <= hitPx
                                } ?: -1
                                if (dragIndex >= 0) {
                                    dragKind = 1; dragTrackIdx = trk.index
                                    draftTrack = trk.index; draftClip = null; draftPoints = pts
                                }
                            }
                        } else {
                            val clip = trk.clips.firstOrNull { beat >= it.startBeat && beat <= it.endBeat } ?: return@detectDragGestures
                            val lane = clip.envelopes.firstOrNull { it.param == ui.clipParam }
                            val pts = lane?.points.orEmpty().map { MixPoint(it.beat, it.value) }
                            if (ui.freehand) {
                                val rel = arrSnap((beat - clip.startBeat).coerceIn(0.0, clip.lengthBeats))
                                dragKind = 4; dragTrackIdx = trk.index; dragClipId = clip.id
                                draftTrack = trk.index; draftClip = clip.id
                                strokeBase = pts
                                strokeStart = rel
                                strokeSamples = listOf(MixPoint(rel, arrValueAt(t, 0f..1f)))
                                draftPoints = (pts.filterNot { abs(it.beat - rel) < 1e-6 } + strokeSamples).sortedBy { it.beat }
                            } else {
                                dragIndex = pts.indices.minByOrNull { i ->
                                    abs((clip.startBeat + pts[i].beat) * beatPx - pos.x) + abs(yOfArrValue(pts[i].value, bandTop, bandBottom, 0f..1f) - pos.y)
                                }?.takeIf { i ->
                                    abs((clip.startBeat + pts[i].beat) * beatPx - pos.x) <= hitPx && abs(yOfArrValue(pts[i].value, bandTop, bandBottom, 0f..1f) - pos.y) <= hitPx
                                } ?: -1
                                if (dragIndex >= 0) {
                                    dragKind = 2; dragTrackIdx = trk.index; dragClipId = clip.id
                                    draftTrack = trk.index; draftClip = clip.id; draftPoints = pts
                                }
                            }
                        }
                    },
                    onDrag = { change, _ ->
                        if (dragKind == 0) return@detectDragGestures
                        change.consume()
                        val pos = change.position
                        val rowIdx = ((pos.y + originY) / rowPx).toInt()
                        val trk = visibleTracks.getOrNull(rowIdx) ?: return@detectDragGestures
                        val rowTop = rowIdx * rowPx - originY
                        val bandTop = rowTop + padPx
                        val bandBottom = rowTop + rowPx - padPx
                        val beat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                        val t = ((bandBottom - pos.y) / (bandBottom - bandTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        if (dragKind == 1 || dragKind == 3) {
                            if (trk.index != dragTrackIdx) return@detectDragGestures
                            if (dragKind == 1) {
                                val pts = draftPoints.toMutableList()
                                if (dragIndex in pts.indices) {
                                    val lo = if (dragIndex > 0) pts[dragIndex - 1].beat + 0.0625 else 0.0
                                    val hi = if (dragIndex < pts.lastIndex) pts[dragIndex + 1].beat - 0.0625 else (size.width / beatPx).toDouble().coerceAtLeast(lo)
                                    pts[dragIndex] = pts[dragIndex].copy(beat = beat.coerceIn(lo, hi), value = arrValueAt(t, mixRange))
                                    draftPoints = pts
                                }
                            } else {
                                val snapped = arrSnap(beat)
                                val last = strokeSamples.lastOrNull()
                                if (last == null || snapped > last.beat + 1e-6) strokeSamples = strokeSamples + MixPoint(snapped, arrValueAt(t, mixRange))
                                else if (last.beat == snapped) strokeSamples = strokeSamples.dropLast(1) + MixPoint(snapped, arrValueAt(t, mixRange))
                                val end = strokeSamples.last().beat
                                draftPoints = (strokeBase.filter { it.beat < strokeStart - 1e-6 || it.beat > end + 1e-6 } + strokeSamples).sortedBy { it.beat }
                            }
                        } else {
                            if (trk.index != dragTrackIdx) return@detectDragGestures
                            val clip = trk.clips.firstOrNull { it.id == dragClipId } ?: return@detectDragGestures
                            val rel = (beat - clip.startBeat).coerceIn(0.0, clip.lengthBeats)
                            if (dragKind == 2) {
                                val pts = draftPoints.toMutableList()
                                if (dragIndex in pts.indices) {
                                    val lo = if (dragIndex > 0) pts[dragIndex - 1].beat + 0.0625 else 0.0
                                    val hi = if (dragIndex < pts.lastIndex) pts[dragIndex + 1].beat - 0.0625 else clip.lengthBeats
                                    pts[dragIndex] = pts[dragIndex].copy(beat = rel.coerceIn(lo, hi), value = arrValueAt(t, 0f..1f))
                                    draftPoints = pts
                                }
                            } else {
                                val snapped = arrSnap(rel).coerceIn(0.0, clip.lengthBeats)
                                val last = strokeSamples.lastOrNull()
                                if (last == null || snapped > last.beat + 1e-6) strokeSamples = strokeSamples + MixPoint(snapped, arrValueAt(t, 0f..1f))
                                else if (last.beat == snapped) strokeSamples = strokeSamples.dropLast(1) + MixPoint(snapped, arrValueAt(t, 0f..1f))
                                val end = strokeSamples.last().beat
                                draftPoints = (strokeBase.filter { it.beat < strokeStart - 1e-6 || it.beat > end + 1e-6 } + strokeSamples).sortedBy { it.beat }
                            }
                        }
                    },
                    onDragEnd = {
                        val trk = trackByIndexLatest[dragTrackIdx]
                        if (dragKind != 0 && trk != null) {
                            val finalPts = draftPoints
                            if (dragKind == 1 || dragKind == 3) {
                                onChannelLatest(trk.index, withChannelLane(trk, ui.mixParam, sendKey, finalPts))
                            } else {
                                val clipId = dragClipId
                                val clip = trk.clips.firstOrNull { it.id == clipId }
                                if (clip != null && clipId != null) {
                                    onClipLatest(trk.index, clipId, withClipLane(clip, ui.clipParam, finalPts.map { EnvelopePoint(it.beat, it.value) }))
                                }
                            }
                        }
                        draftTrack = -1; draftClip = null; draftPoints = emptyList()
                        dragKind = 0; dragIndex = -1
                    },
                    onDragCancel = {
                        draftTrack = -1; draftClip = null; draftPoints = emptyList()
                        dragKind = 0; dragIndex = -1
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height
        val grid = p.borderHairline
        val totalRows = visibleTracks.size
        for (i in 0 until totalRows) {
            val rowTop = i * rowPx - originY
            if (rowTop + rowPx < -4f || rowTop > h + 4f) continue
            val trk = visibleTracks[i]
            val bandTop = rowTop + padPx
            val bandBottom = rowTop + rowPx - padPx
            if (bandBottom <= bandTop) continue
            val color = Color(trk.colorHex.toInt())
            if (trk.index == trk.index && false) { /* placeholder to keep structure clear */ }
            if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                val lane = trk.mixRoute.lanes.firstOrNull { it.parameter == ui.mixParam && it.sendBusId == sendKey }
                val pts: List<MixPoint> = if (draftTrack == trk.index && draftClip == null) draftPoints else lane?.points.orEmpty()
                val laneColor = if (lane?.enabled == false) p.textMuted else color
                // a thin band along the row so the user sees which track the curve belongs to
                drawRoundRect(color.copy(alpha = 0.06f), Offset(0f, bandTop), Size(w, bandBottom - bandTop), CornerRadius(3.dp.toPx()))
                if (pts.isEmpty()) {
                    val mid = (bandTop + bandBottom) / 2f
                    drawLine(laneColor.copy(alpha = 0.5f), Offset(0f, mid), Offset(w, mid), strokeWidth = 1.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                } else {
                    val path = Path()
                    path.moveTo(0f, yOfArrValue(pts.first().value, bandTop, bandBottom, mixRange))
                    pts.forEach { pt -> path.lineTo(pt.beat.toFloat() * beatPx, yOfArrValue(pt.value, bandTop, bandBottom, mixRange)) }
                    path.lineTo(w, yOfArrValue(pts.last().value, bandTop, bandBottom, mixRange))
                    drawPath(path, laneColor, style = Stroke(width = 2.dp.toPx()))
                    pts.forEach { pt ->
                        val c = Offset(pt.beat.toFloat() * beatPx, yOfArrValue(pt.value, bandTop, bandBottom, mixRange))
                        drawCircle(laneColor, 4.dp.toPx(), c)
                        drawCircle(p.bgCanvas, 2.dp.toPx(), c)
                    }
                }
            } else {
                trk.clips.forEach { clip ->
                    val x1 = clip.startBeat.toFloat() * beatPx
                    val x2 = clip.endBeat.toFloat() * beatPx
                    if (x2 <= 0f || x1 >= w) return@forEach
                    val lane = clip.envelopes.firstOrNull { it.param == ui.clipParam }
                    val rawPts: List<MixPoint> =
                        if (draftTrack == trk.index && draftClip == clip.id) draftPoints
                        else lane?.points.orEmpty().map { MixPoint(clip.startBeat + it.beat, it.value) }
                    val drawColor = color.copy(alpha = 0.9f)
                    drawRoundRect(color.copy(alpha = 0.07f), Offset(x1, bandTop), Size(x2 - x1, bandBottom - bandTop), CornerRadius(3.dp.toPx()))
                    if (rawPts.isEmpty()) continue
                    val pts = rawPts.map { MixPoint(it.beat + if (draftTrack == trk.index && draftClip == clip.id) clip.startBeat else 0.0, it.value) }
                    val path = Path()
                    path.moveTo(x1, yOfArrValue(pts.first().value, bandTop, bandBottom, 0f..1f))
                    pts.forEach { pt -> path.lineTo(pt.beat.toFloat() * beatPx, yOfArrValue(pt.value, bandTop, bandBottom, 0f..1f)) }
                    path.lineTo(x2, yOfArrValue(pts.last().value, bandTop, bandBottom, 0f..1f))
                    drawPath(path, drawColor, style = Stroke(width = 2.dp.toPx()))
                    pts.forEach { pt ->
                        val c = Offset(pt.beat.toFloat() * beatPx, yOfArrValue(pt.value, bandTop, bandBottom, 0f..1f))
                        drawCircle(drawColor, 4.dp.toPx(), c)
                        drawCircle(p.bgCanvas, 2.dp.toPx(), c)
                    }
                }
            }
        }
        // faint vertical beat grid so points snap visibly
        var b = 0.0
        val step = 4.0
        while (b * beatPx <= w) {
            val x = (b * beatPx).toFloat()
            drawLine(grid.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            b += step
        }
    }
}

private fun yOfArrValue(value: Float, bandTop: Float, bandBottom: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = (range.endInclusive - range.start).coerceAtLeast(1e-4f)
    val t = ((value - range.start) / span).coerceIn(0f, 1f)
    return bandBottom - t * (bandBottom - bandTop)
}

private fun arrValueAt(t: Float, range: ClosedFloatingPointRange<Float>): Float =
    range.start + t * (range.endInclusive - range.start)

/**
 * Parameter bar for the arrangement envelope mode: scope (channel / clip), parameter selector and
 * the same control-point / freehand toggle as the piano roll envelope bar.
 */
@Composable
internal fun ArrangementEnvelopeBar(
    project: DawProjectModel,
    selectedTrack: TrackModel?,
    ui: ArrEnvelopeUi,
    onUiChange: (ArrEnvelopeUi) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    var paramMenu by remember { mutableStateOf(false) }
    val sends = selectedTrack?.mixRoute?.sends.orEmpty()
    val buses = project.mixBuses
    val isVocal = selectedTrack?.isVocalTrack == true
    val clipParams = remember(isVocal) {
        EnvelopeParamType.entries.filter { isVocal || it !in vocalOnlyClipParams }
    }
    val mixParamLabel = when {
        ui.mixParam == MixParameter.SEND -> {
            val busName = buses.firstOrNull { it.id == ui.sendBusId }?.name ?: ui.sendBusId ?: "?"
            (if (isZh) "发送→" else "Send→") + busName
        }
        else -> arrMixLabel(ui.mixParam, isZh)
    }
    Row(
        modifier.fillMaxWidth().height(34.dp).background(p.bgPanel).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MixPill(if (isZh) "包络模式" else "Envelope", active = ui.enabled) { onUiChange(ui.copy(enabled = !ui.enabled)) }
        if (!ui.enabled) {
            Text(
                if (isZh) "在轨道片段上直接绘制推子/声像/发送或片段包络曲线" else "Draw fader / pan / send or clip-envelope curves directly on the track clips",
                color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            return@Row
        }
        // scope
        MixPill(if (isZh) "通道" else "Channel", active = ui.scope == ArrEnvelopeScope.CHANNEL) {
            onUiChange(ui.copy(scope = ArrEnvelopeScope.CHANNEL))
        }
        MixPill(if (isZh) "片段" else "Clip", active = ui.scope == ArrEnvelopeScope.CLIP) {
            onUiChange(ui.copy(scope = ArrEnvelopeScope.CLIP))
        }
        // parameter selector
        Box {
            Row(
                modifier = Modifier.height(24.dp).clip(StudioRoundedShape(10.dp)).background(p.bgSurface)
                    .clickable { paramMenu = true }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    if (ui.scope == ArrEnvelopeScope.CHANNEL) mixParamLabel else s.envParamName(ui.clipParam),
                    color = p.accentPlay, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                Icon(Icons.Default.ArrowDropDown, null, tint = p.textSecondary, modifier = Modifier.size(15.dp))
            }
            StudioDropdownMenu(expanded = paramMenu, onDismissRequest = { paramMenu = false }) {
                if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                    listOf(MixParameter.FADER, MixParameter.PAN).forEach { mp ->
                        DropdownMenuItem(
                            text = { Text(arrMixLabel(mp, isZh), color = if (ui.mixParam == mp) p.accentPlay else p.textPrimary, fontSize = 12.sp) },
                            onClick = { paramMenu = false; onUiChange(ui.copy(mixParam = mp, sendBusId = null)) }
                        )
                    }
                    sends.forEach { send ->
                        val busName = buses.firstOrNull { it.id == send.busId }?.name ?: send.busId
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (isZh) "发送→" else "Send→") + busName,
                                    color = if (ui.mixParam == MixParameter.SEND && ui.sendBusId == send.busId) p.accentPlay else p.textPrimary,
                                    fontSize = 12.sp
                                )
                            },
                            onClick = { paramMenu = false; onUiChange(ui.copy(mixParam = MixParameter.SEND, sendBusId = send.busId)) }
                        )
                    }
                } else {
                    clipParams.forEach { cp ->
                        val hasPts = selectedTrack?.clips?.any { c -> c.envelopes.any { it.param == cp && it.points.isNotEmpty() } } == true
                        DropdownMenuItem(
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(s.envParamName(cp), color = if (ui.clipParam == cp) p.accentPlay else p.textPrimary, fontSize = 12.sp)
                                    if (hasPts) Text("●", color = p.accentPlay, fontSize = 8.sp)
                                }
                            },
                            onClick = { paramMenu = false; onUiChange(ui.copy(clipParam = cp)) }
                        )
                    }
                }
            }
        }
        // sub-mode: control points / freehand
        Row(
            modifier = Modifier.height(24.dp).clip(StudioRoundedShape(12.dp)).background(p.bgSurface).padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            listOf(false to s.envSubPoints, true to s.envSubDraw).forEach { (fh, lbl) ->
                val sel = ui.freehand == fh
                Box(
                    modifier = Modifier.height(20.dp).clip(StudioRoundedShape(10.dp))
                        .background(if (sel) p.accentPlay else Color.Transparent)
                        .clickable { onUiChange(ui.copy(freehand = fh)) }.padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(lbl, color = if (sel) p.bgCanvas else p.textSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            if (ui.freehand) (if (isZh) "按住拖动连续写入 · 松手提交" else "Drag to draw · release to commit")
            else (if (isZh) "点空白加点 · 拖动移动 · 长按删除" else "Tap to add · drag to move · long-press delete"),
            color = p.textMuted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}
