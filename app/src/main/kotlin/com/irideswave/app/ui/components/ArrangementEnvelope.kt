package com.irideswave.app.ui.components

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin

import android.os.SystemClock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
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
import com.irideswave.model.DeviceModel
import com.irideswave.model.DeviceParamLane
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
enum class ArrEnvelopeScope { CHANNEL, CLIP, DEVICE }

/** The automation target (parameter) selected for one track. */
data class ArrEnvelopeTarget(
    val scope: ArrEnvelopeScope = ArrEnvelopeScope.CHANNEL,
    val mixParam: MixParameter = MixParameter.FADER,
    val sendBusId: String? = null,
    val clipParam: EnvelopeParamType = EnvelopeParamType.CLIP_GAIN,
    val deviceSlot: Int = -1,
    val deviceParamId: Int = -1
)

/**
 * UI state of the arrangement automation mode. Parameter selection is per track ([perTrack]) so
 * different tracks can show different parameters at the same time; the top-level scope/param
 * fields mirror the selected track (they are what the parameter bar edits).
 */
data class ArrEnvelopeUi(
    val enabled: Boolean = false,
    val scope: ArrEnvelopeScope = ArrEnvelopeScope.CHANNEL,
    val mixParam: MixParameter = MixParameter.FADER,
    val sendBusId: String? = null,
    val clipParam: EnvelopeParamType = EnvelopeParamType.CLIP_GAIN,
    val freehand: Boolean = false,
    /** Device parameter target when scope == DEVICE (slotIndex + paramId of the track device chain). */
    val deviceSlot: Int = -1,
    val deviceParamId: Int = -1,
    /** Per-track parameter targets (track index -> target). */
    val perTrack: Map<Int, ArrEnvelopeTarget> = emptyMap()
) {
    fun targetFor(trackIndex: Int): ArrEnvelopeTarget =
        perTrack[trackIndex] ?: ArrEnvelopeTarget(scope, mixParam, sendBusId, clipParam, deviceSlot, deviceParamId)

    /** Folds the top-level (bar-edited) fields into perTrack for [trackIndex]. */
    fun syncedFor(trackIndex: Int): ArrEnvelopeUi =
        copy(perTrack = perTrack + (trackIndex to ArrEnvelopeTarget(scope, mixParam, sendBusId, clipParam, deviceSlot, deviceParamId)))

    /** Loads [trackIndex]'s stored target into the top-level fields. */
    fun selecting(trackIndex: Int): ArrEnvelopeUi {
        val t = perTrack[trackIndex] ?: ArrEnvelopeTarget()
        return copy(scope = t.scope, mixParam = t.mixParam, sendBusId = t.sendBusId, clipParam = t.clipParam,
            deviceSlot = t.deviceSlot, deviceParamId = t.deviceParamId)
    }
}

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
    MixParameter.FADER -> if (isZh) "音量" else "Volume"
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

/** Identity of a device instance for automation lanes: plugin + package + local path. */
internal fun DeviceModel.laneDeviceKey(): String = "$pluginId|$packageName|$sourcePath"

/** True when this lane belongs to the device currently loaded in its slot (a legacy lane without a
 *  key falls back to plain slot+param matching). Dormant lanes are kept but not evaluated. */
internal fun DeviceParamLane.matchesDevice(track: TrackModel): Boolean {
    if (deviceKey.isEmpty()) return false
    return track.devices.any { it.slotIndex == slotIndex && it.laneDeviceKey() == deviceKey }
}

private fun withDeviceLane(track: TrackModel, slot: Int, paramId: Int, points: List<MixPoint>): List<DeviceParamLane> {
    val others = track.mixRoute.deviceLanes.filterNot { it.slotIndex == slot && it.paramId == paramId && it.matchesDevice(track) }
    if (points.isEmpty()) return others
    val dev = track.devices.firstOrNull { it.slotIndex == slot }
    val pm = dev?.parameters?.firstOrNull { it.id == paramId }
    return others + DeviceParamLane(
        slot, paramId,
        points.sortedBy { it.beat }.distinctBy { it.beat }.map { MixPoint(it.beat, it.value.coerceIn(0f, 1f)) },
        true, dev?.laneDeviceKey().orEmpty(), pm?.name.orEmpty(), dev?.displayName.orEmpty()
    )
}

/** Clip envelope parameters that are clip-intrinsic. Device parameters (filter/morph) moved to track automation. */
private val clipBaseEnvelopeParams: List<EnvelopeParamType> = listOf(
    EnvelopeParamType.PITCH_BEND, EnvelopeParamType.CLIP_GAIN, EnvelopeParamType.PAN,
    EnvelopeParamType.SEND_DELAY, EnvelopeParamType.SEND_REVERB
)
private val legacyDeviceEnvelopeParams: Set<EnvelopeParamType> = setOf(
    EnvelopeParamType.FILTER_CUTOFF, EnvelopeParamType.FILTER_RESO, EnvelopeParamType.WAVETABLE_MORPH
)

/**
 * Clip-envelope parameters that make sense for [track]:
 *  - clip-intrinsic ones always;
 *  - filter cutoff/resonance and wavetable morph only when the track has a wavetable synth
 *    (its device exposes Cutoff / OSC1 Morph) — a sampled SF2 track has no wavetable morph;
 *  - any legacy lane that already exists on the track's clips stays listed (visible/deletable)
 *    even when the current instrument would not offer it.
 *  - vocal parameters are added for vocal tracks.
 */
internal fun clipEnvelopeParamsFor(track: TrackModel?): List<EnvelopeParamType> {
    val hasWavetable = track?.devices?.any { d ->
        d.parameters.any { it.name.equals("OSC1 Morph", true) || it.name.equals("Cutoff", true) }
    } == true
    val legacy = track?.clips?.flatMap { c -> c.envelopes.map { it.param } }?.toSet().orEmpty()
    val result = ArrayList<EnvelopeParamType>()
    if (track?.isVocalTrack == true) result += vocalOnlyClipParams
    result += clipBaseEnvelopeParams
    if (hasWavetable) result += listOf(EnvelopeParamType.FILTER_CUTOFF, EnvelopeParamType.FILTER_RESO, EnvelopeParamType.WAVETABLE_MORPH)
    legacy.filter { it !in result }.forEach { result += it }
    return result
}

internal val clipIntrinsicEnvelopeParams: List<EnvelopeParamType> = listOf(
    EnvelopeParamType.PITCH_BEND, EnvelopeParamType.CLIP_GAIN, EnvelopeParamType.PAN,
    EnvelopeParamType.FILTER_CUTOFF, EnvelopeParamType.FILTER_RESO, EnvelopeParamType.WAVETABLE_MORPH,
    EnvelopeParamType.SEND_DELAY, EnvelopeParamType.SEND_REVERB
)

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
    onDeviceLanes: (Int, List<DeviceParamLane>) -> Unit = { _, _ -> },
    isSuppressed: () -> Boolean = { false },
    /** Horizontal scroll offset and viewport width of the timeline (for the viewport-anchored HUD). */
    viewportScrollXPx: Float = 0f,
    viewportWidthPx: Float = 0f,
    /** Called when the user taps a clip's title bar in automation mode (selects that clip). */
    onSelectClip: (Int, String) -> Unit = { _, _ -> },
    /** Track row height in dp, used to exclude the clip title bar from the automation band. */
    trackHeightDp: Float = 64f,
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
    // The automation band lives in the clip body below the 19dp title bar: the title bar stays
    // reserved for selecting the clip. Micro rows show only a title strip, so they are not editable.
    val isMicroRow = trackHeightDp <= 38f
    val clipVertPadPx = with(density) { (if (isMicroRow) 2.dp else 5.dp).toPx() }
    val titleBandPx = with(density) { 19.dp.toPx() }
    fun bandTopOf(rowTop: Float): Float = rowTop + clipVertPadPx + titleBandPx + 1f
    fun bandBottomOf(rowTop: Float): Float = rowTop + rowPx - clipVertPadPx - 1f
    val originYLatest by rememberUpdatedState(originY)
    val visibleTracksLatest by rememberUpdatedState(visibleTracks)
    val suppressedLatest by rememberUpdatedState(isSuppressed)
    val onSelectClipLatest by rememberUpdatedState(onSelectClip)
    val hudStrings = LocalStrings.current
    val isZhHud = hudStrings.cancel == "取消"
    fun hudFor(tgt: ArrEnvelopeTarget, v: Float): String = when (tgt.scope) {
        ArrEnvelopeScope.CHANNEL -> {
            val lbl = if (tgt.mixParam == MixParameter.SEND) (if (isZhHud) "发送" else "Send") else arrMixLabel(tgt.mixParam, isZhHud)
            "$lbl ${formatMixValue(tgt.mixParam, v)}"
        }
        ArrEnvelopeScope.CLIP -> "${hudStrings.envParamName(tgt.clipParam)} ${arrClipValueText(tgt.clipParam, v)}"
        ArrEnvelopeScope.DEVICE -> "${(v * 100).toInt()}%"
    }

    // Draft while a drag/freehand stroke is in flight; null otherwise. Points live in the lane's
    // own coordinate space (channel lanes: absolute beats, clip envelopes: clip-relative beats).
    var draftTrack by remember { mutableStateOf(-1) }
    var draftClip by remember { mutableStateOf<String?>(null) }
    var draftPoints by remember { mutableStateOf<List<MixPoint>>(emptyList()) }
    // Two-finger / shortcut suppression window (mirrors the piano roll envelope gesture) and the
    // double-tap delete tracking.
    var lastMultiTouchEndMs by remember { mutableStateOf(0L) }
    var lastPointTapIndex by remember { mutableStateOf(-1) }
    var lastPointTapMs by remember { mutableStateOf(0L) }
    // Value HUD while dragging a point (same look as the clip-automation hint in the piano roll).
    var hudText by remember { mutableStateOf<String?>(null) }
    var hudAt by remember { mutableStateOf(Offset.Zero) }
    var badgeW by remember { mutableStateOf(0) }
    val padPxHud = with(density) { 10.dp.toPx() }

    val trackByIndex = remember(visibleTracks, project) { visibleTracks.associateBy { it.index } }
    val trackByIndexLatest by rememberUpdatedState(trackByIndex)
    val uiLatest by rememberUpdatedState(ui)
    val onChannelLatest by rememberUpdatedState(onChannelLanes)
    val onClipLatest by rememberUpdatedState(onClipEnvelopes)
    val onDeviceLatest by rememberUpdatedState(onDeviceLanes)

    // Clip the overlay to the lane viewport: otherwise rows outside the visible area (and the
    // guide/theme background drawn for them) spill over the timeline ruler and the arrangement
    // toolbar above it.
    Box(modifier.clipToBounds()) {
    Canvas(
        Modifier.matchParentSize()
            .pointerInput(ui, beatPx, rowPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downMs = SystemClock.uptimeMillis()
                    var suppressedGesture = (lastMultiTouchEndMs > 0 && downMs - lastMultiTouchEndMs < 380L) || suppressedLatest()
                    val rowIdx0 = ((downPos.y + originYLatest) / rowPx).toInt()
                    val trk0 = visibleTracksLatest.getOrNull(rowIdx0) ?: return@awaitEachGesture
                    val tgt0 = ui.targetFor(trk0.index)
                    val mixRange = arrMixRange(tgt0.mixParam)
                    val sendKey = if (tgt0.mixParam == MixParameter.SEND) tgt0.sendBusId else null
                    val rowTop0 = rowIdx0 * rowPx - originYLatest
                    val bandTop0 = bandTopOf(rowTop0)
                    val bandBottom0 = bandBottomOf(rowTop0)
                    val t0 = ((bandBottom0 - downPos.y) / (bandBottom0 - bandTop0).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val beat0 = (downPos.x / beatPx).toDouble().coerceAtLeast(0.0)
                    val titleClip = trk0.clips.firstOrNull { c ->
                        beat0 >= c.startBeat && beat0 <= c.endBeat &&
                            downPos.y >= rowTop0 + clipVertPadPx &&
                            downPos.y <= rowTop0 + clipVertPadPx + (if (isMicroRow) (rowPx - clipVertPadPx * 2f).coerceAtLeast(1f) else titleBandPx)
                    }
                    val clipTarget: MidiClipModel? = if (tgt0.scope == ArrEnvelopeScope.CLIP)
                        trk0.clips.firstOrNull { beat0 >= it.startBeat && beat0 <= it.endBeat } else null
                    if (tgt0.scope == ArrEnvelopeScope.CLIP && clipTarget == null) return@awaitEachGesture
                    val xOffset = if (clipTarget != null) clipTarget.startBeat else 0.0
                    val laneRange = when (tgt0.scope) {
                        ArrEnvelopeScope.CHANNEL -> mixRange
                        else -> 0f..1f
                    }
                    val basePoints: List<MixPoint> = when (tgt0.scope) {
                        ArrEnvelopeScope.CHANNEL -> trk0.mixRoute.lanes.firstOrNull { it.parameter == tgt0.mixParam && it.sendBusId == sendKey }?.points.orEmpty()
                        ArrEnvelopeScope.CLIP -> clipTarget?.envelopes?.firstOrNull { it.param == tgt0.clipParam }?.points.orEmpty().map { MixPoint(it.beat, it.value) }
                        ArrEnvelopeScope.DEVICE -> trk0.mixRoute.deviceLanes.firstOrNull { it.slotIndex == tgt0.deviceSlot && it.paramId == tgt0.deviceParamId && it.matchesDevice(trk0) }?.points.orEmpty()
                    }
                    fun hitIndexOf(pos: Offset): Int = basePoints.indices.minByOrNull { i ->
                        abs((xOffset + basePoints[i].beat) * beatPx - pos.x) + abs(yOfArrValue(basePoints[i].value, bandTop0, bandBottom0, laneRange) - pos.y)
                    }?.takeIf { i ->
                        abs((xOffset + basePoints[i].beat) * beatPx - pos.x) <= hitPx && abs(yOfArrValue(basePoints[i].value, bandTop0, bandBottom0, laneRange) - pos.y) <= hitPx
                    } ?: -1
                    fun commitPoints(points: List<MixPoint>) {
                        val clean = points.sortedBy { it.beat }.distinctBy { it.beat }
                        when (tgt0.scope) {
                            ArrEnvelopeScope.CHANNEL -> onChannelLatest(trk0.index, withChannelLane(trk0, tgt0.mixParam, sendKey, clean))
                            ArrEnvelopeScope.CLIP -> clipTarget?.let { onClipLatest(trk0.index, it.id, withClipLane(it, tgt0.clipParam, clean.map { pt -> EnvelopePoint(pt.beat, pt.value) })) }
                            ArrEnvelopeScope.DEVICE -> onDeviceLatest(trk0.index, withDeviceLane(trk0, tgt0.deviceSlot, tgt0.deviceParamId, clean))
                        }
                    }
                    val hitIdx = if (ui.freehand) -1 else hitIndexOf(downPos)
                    var moved = false
                    var working: List<MixPoint> = basePoints
                    var startedStroke = false
                    var strokeBase: List<MixPoint> = basePoints
                    var strokeStartBeat = 0.0
                    var strokeSamples: List<MixPoint> = emptyList()
                    var hadTwoFinger = false
                    val touchSlop = 6.dp.toPx()
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            hudText = null
                            if (!hadTwoFinger && !suppressedGesture) {
                                if (!moved) {
                                    val dur = SystemClock.uptimeMillis() - downMs
                                    if (titleClip != null) {
                                        onSelectClipLatest(trk0.index, titleClip.id)
                                    } else if (hitIdx >= 0) {
                                        val now = System.currentTimeMillis()
                                        if (lastPointTapIndex == hitIdx && now - lastPointTapMs < 320L) {
                                            commitPoints(basePoints.filterIndexed { i, _ -> i != hitIdx })
                                            lastPointTapIndex = -1; lastPointTapMs = 0L
                                        } else {
                                            lastPointTapIndex = hitIdx; lastPointTapMs = now
                                        }
                                    } else if (!ui.freehand && dur in 25L..450L) {
                                        val relBeat = if (tgt0.scope == ArrEnvelopeScope.CLIP) beat0 - xOffset else beat0
                                        val snapped = arrSnap(relBeat).let { if (tgt0.scope == ArrEnvelopeScope.CLIP) it.coerceIn(0.0, clipTarget!!.lengthBeats) else it }
                                        val nv = arrValueAt(t0, laneRange)
                                        val next = (basePoints.filterNot { abs(it.beat - snapped) < 1e-6 } + MixPoint(snapped, nv)).sortedBy { it.beat }
                                        if (next.size <= 4096) commitPoints(next)
                                    }
                                } else if (titleClip == null && moved && (startedStroke || hitIdx >= 0)) {
                                    commitPoints(working)
                                }
                            }
                            draftTrack = -1; draftClip = null; draftPoints = emptyList()
                            break
                        }
                        if (pressed.size >= 2 || suppressedLatest()) {
                            if (!hadTwoFinger) {
                                hadTwoFinger = true
                                lastMultiTouchEndMs = SystemClock.uptimeMillis()
                                hudText = null
                                draftTrack = -1; draftClip = null; draftPoints = emptyList()
                            }
                            // Two-finger drag scrolls the track list vertically; the timeline's own
                            // horizontal scroll is an ancestor and keeps working because we do not
                            // consume these events.
                            if (pressed.size >= 2) {
                                var sumDy = 0f
                                for (ch2 in pressed) sumDy += ch2.positionChange().y
                                val avgDy = sumDy / pressed.size
                                if (avgDy != 0f) listState.dispatchRawDelta(-avgDy)
                            }
                            continue
                        }
                        if (hadTwoFinger || suppressedGesture) {
                            pressed.forEach { it.consume() }
                            continue
                        }
                        val ch = pressed.first()
                        val pos = ch.position
                        if (!moved && (pos - downPos).getDistance() > touchSlop) moved = true
                        if (!moved) continue
                        ch.consume()
                        // Title bar: dragging it does nothing here (selection is handled on tap).
                        if (titleClip != null) continue
                        // Clamp against the row where the gesture started. Re-measuring the band
                        // from whichever row is under the finger made the point wrap to the other
                        // end when the finger left the track vertically; now it sticks to the limit.
                        val t = ((bandBottom0 - pos.y) / (bandBottom0 - bandTop0).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val beat = (pos.x / beatPx).toDouble()
                        if (ui.freehand) {
                            if (!startedStroke) {
                                startedStroke = true
                                strokeBase = basePoints
                                strokeStartBeat = arrSnap(if (tgt0.scope == ArrEnvelopeScope.CLIP) beat0 - xOffset else beat0)
                                strokeSamples = emptyList()
                            }
                            val relBeat = if (tgt0.scope == ArrEnvelopeScope.CLIP) beat - xOffset else beat
                            val snapped = arrSnap(relBeat).let { if (tgt0.scope == ArrEnvelopeScope.CLIP) it.coerceIn(0.0, clipTarget!!.lengthBeats) else it }
                            val last = strokeSamples.lastOrNull()
                            if (last == null) {
                                strokeSamples = listOf(MixPoint(maxOf(snapped, strokeStartBeat), arrValueAt(t, laneRange)))
                            } else if (snapped > last.beat + 1e-6) {
                                strokeSamples = strokeSamples + MixPoint(snapped, arrValueAt(t, laneRange))
                            } else if (snapped == last.beat) {
                                strokeSamples = strokeSamples.dropLast(1) + MixPoint(snapped, arrValueAt(t, laneRange))
                            }
                            val endBeat = strokeSamples.last().beat
                            val lo = minOf(strokeStartBeat, strokeSamples.first().beat)
                            working = (strokeBase.filter { it.beat < lo - 1e-6 || it.beat > endBeat + 1e-6 } + strokeSamples).sortedBy { it.beat }
                        } else if (hitIdx >= 0 && hitIdx < working.size) {
                            val relBeat = if (tgt0.scope == ArrEnvelopeScope.CLIP) beat - xOffset else beat
                            val lo = if (hitIdx > 0) basePoints[hitIdx - 1].beat + 0.0625 else 0.0
                            val hi = if (hitIdx < basePoints.lastIndex) basePoints[hitIdx + 1].beat - 0.0625
                            else if (tgt0.scope == ArrEnvelopeScope.CLIP) clipTarget!!.lengthBeats else (pos.x / beatPx).toDouble().coerceAtLeast(lo) + 16.0
                            val nb = relBeat.coerceIn(lo, maxOf(lo, hi))
                            working = basePoints.toMutableList().also { it[hitIdx] = MixPoint(nb, arrValueAt(t, laneRange)) }
                        }
                        hudText = hudFor(tgt0, arrValueAt(t, laneRange))
                        hudAt = Offset(pos.x, pos.y)
                        draftTrack = trk0.index
                        draftClip = clipTarget?.id
                        draftPoints = working
                    }
                    draftTrack = -1; draftClip = null; draftPoints = emptyList()
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val grid = p.borderHairline
        val totalRows = visibleTracks.size
        // Reference 0/50/100 % hairlines, a dashed manual-value guide before the first point and a
        // solid continuation after the last point — the same look as clip automation in the piano roll.
        for (i in 0 until totalRows) {
            val rowTop = i * rowPx - originY
            if (rowTop + rowPx < -4f || rowTop > h + 4f) continue
            val trk = visibleTracks[i]
            val tgt = ui.targetFor(trk.index)
            val mixRange = arrMixRange(tgt.mixParam)
            val sendKey = if (tgt.mixParam == MixParameter.SEND) tgt.sendBusId else null
            val bandTop = bandTopOf(rowTop)
            val bandBottom = bandBottomOf(rowTop)
            if (bandBottom <= bandTop) continue
            val curveCol = if (tgt.scope == ArrEnvelopeScope.CLIP && tgt.clipParam in vocalOnlyClipParams) Color(0xFFD492B4L) else p.accentPlay
            val valueRange = if (tgt.scope == ArrEnvelopeScope.CHANNEL) mixRange else 0f..1f
            fun vy(v: Float) = yOfArrValue(v, bandTop, bandBottom, valueRange)
            for (ref in listOf(0f, 0.5f, 1f)) {
                drawLine(curveCol.copy(alpha = if (ref == 0.5f) 0.24f else 0.14f), Offset(0f, vy(ref)), Offset(w, vy(ref)), strokeWidth = 1.dp.toPx())
            }
            fun drawLane(ptsIn: List<MixPoint>, base: Float, x0: Float, x1: Float, col: Color) {
                if (x1 <= x0) return
                val pts = ptsIn.sortedBy { it.beat }
                val baseY = vy(base)
                if (pts.isEmpty()) {
                    drawLine(col.copy(alpha = 0.42f), Offset(x0, baseY), Offset(x1, baseY), strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                    return
                }
                val firstX = (pts.first().beat.toFloat() * beatPx).coerceIn(x0, x1)
                if (firstX > x0 + 0.5f) {
                    drawLine(col.copy(alpha = 0.42f), Offset(x0, baseY), Offset(firstX, baseY), strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                }
                val path = Path()
                if (firstX > x0 + 0.5f) {
                    path.moveTo(firstX, baseY)
                    path.lineTo(firstX, vy(pts.first().value))
                } else {
                    path.moveTo(firstX, vy(pts.first().value))
                }
                pts.forEach { pt -> path.lineTo((pt.beat.toFloat() * beatPx).coerceIn(x0, x1), vy(pt.value)) }
                path.lineTo(x1, vy(pts.last().value))
                drawPath(path, col, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                pts.forEach { pt ->
                    val c = Offset((pt.beat.toFloat() * beatPx).coerceIn(x0, x1), vy(pt.value))
                    drawCircle(Color(0xFF14161D), 5.5.dp.toPx(), c)
                    drawCircle(col, 4.dp.toPx(), c)
                    drawCircle(Color.White, 1.6.dp.toPx(), c)
                }
            }
            when (tgt.scope) {
                ArrEnvelopeScope.CHANNEL -> {
                    val lane = trk.mixRoute.lanes.firstOrNull { it.parameter == tgt.mixParam && it.sendBusId == sendKey }
                    val pts = if (draftTrack == trk.index && draftClip == null) draftPoints else lane?.points.orEmpty()
                    val base = when (tgt.mixParam) {
                        MixParameter.FADER -> trk.volume
                        MixParameter.PAN -> trk.pan
                        MixParameter.SEND -> trk.mixRoute.sends.firstOrNull { it.busId == sendKey }?.level ?: 0f
                    }
                    drawRoundRect(curveCol.copy(alpha = 0.06f), Offset(0f, bandTop), Size(w, bandBottom - bandTop), CornerRadius(3.dp.toPx()))
                    drawLane(pts, base, 0f, w, if (lane?.enabled == false) p.textMuted else curveCol)
                }
                ArrEnvelopeScope.DEVICE -> {
                    val lane = trk.mixRoute.deviceLanes.firstOrNull { it.slotIndex == tgt.deviceSlot && it.paramId == tgt.deviceParamId && it.matchesDevice(trk) }
                    val pts = if (draftTrack == trk.index && draftClip == null) draftPoints else lane?.points.orEmpty()
                    val dev = trk.devices.firstOrNull { it.slotIndex == tgt.deviceSlot }
                    val base = dev?.parameters?.firstOrNull { it.id == tgt.deviceParamId }?.normalized() ?: 0.5f
                    drawRoundRect(curveCol.copy(alpha = 0.06f), Offset(0f, bandTop), Size(w, bandBottom - bandTop), CornerRadius(3.dp.toPx()))
                    drawLane(pts, base, 0f, w, if (lane?.enabled == false) p.textMuted else curveCol)
                }
                ArrEnvelopeScope.CLIP -> {
                    trk.clips.forEach { clip ->
                        val x0 = (clip.startBeat * beatPx).toFloat()
                        val x1 = (clip.endBeat * beatPx).toFloat()
                        if (x1 <= 0f || x0 >= w) return@forEach
                        val lane = clip.envelopes.firstOrNull { it.param == tgt.clipParam }
                        val pts: List<MixPoint> = if (draftTrack == trk.index && draftClip == clip.id) {
                            draftPoints.map { MixPoint(clip.startBeat + it.beat, it.value) }
                        } else {
                            lane?.points.orEmpty().map { MixPoint(clip.startBeat + it.beat, it.value) }
                        }
                        drawRoundRect(curveCol.copy(alpha = 0.07f), Offset(x0, bandTop), Size(x1 - x0, bandBottom - bandTop), CornerRadius(3.dp.toPx()))
                        drawLane(pts, 0.5f, x0, x1, curveCol.copy(alpha = 0.9f))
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
        hudText?.let { text ->
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset((viewportScrollXPx + viewportWidthPx - badgeW - padPxHud).toInt().coerceAtLeast(padPxHud.toInt()), padPxHud.toInt()) }
                    .onSizeChanged { badgeW = it.width }
                    .clip(StudioRoundedShape(10.dp))
                    .background(p.bgElevated.copy(alpha = 0.94f))
                    .glassBorder(StudioRoundedShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(text, color = p.accentPlay, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun arrClipValueText(param: EnvelopeParamType, v: Float): String = when (param) {
    EnvelopeParamType.PITCH_BEND -> {
        val st = (v - 0.5f) * 24f
        if (st >= 0f) "+%.1f st".format(st) else "%.1f st".format(st)
    }
    EnvelopeParamType.CLIP_GAIN -> "${(v * 200f).toInt()}%"
    EnvelopeParamType.PAN -> {
        val p100 = ((v * 2f - 1f) * 100f).toInt()
        when {
            p100 < -1 -> "L${-p100}"
            p100 > 1 -> "R$p100"
            else -> "C"
        }
    }
    EnvelopeParamType.VOCAL_VIB_RATE -> "%.1f Hz".format(3.5f + v * 4.0f)
    EnvelopeParamType.VOCAL_DYNAMICS -> "${((0.15f + 1.5f * v) * 100f).toInt()}%"
    else -> "${(v * 100).toInt()}%"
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
    onChannelLanes: (Int, List<MixLane>) -> Unit = { _, _ -> },
    onClipEnvelopes: (Int, String, List<ClipEnvelopeLane>) -> Unit = { _, _, _ -> },
    onDeviceLanes: (Int, List<DeviceParamLane>) -> Unit = { _, _ -> },
    onInfoHint: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!ui.enabled) return
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val isZh = s.cancel == "取消"
    val sends = selectedTrack?.mixRoute?.sends.orEmpty()
    val buses = project.mixBuses
    val isVocal = selectedTrack?.isVocalTrack == true
    val channelTitle = if (isZh) "轨道 · 自动化" else "Track · Automation"
    val clipTitle = if (isZh) "片段 · 自动化" else "Clip · Automation"
    fun channelHas(mp: MixParameter) = selectedTrack?.mixRoute?.lanes?.any { it.parameter == mp && it.points.isNotEmpty() } == true
    val choices = buildList {
        add(EnvParamChoice("mix:FADER", arrMixLabel(MixParameter.FADER, isZh), channelTitle, channelHas(MixParameter.FADER)))
        add(EnvParamChoice("mix:PAN", arrMixLabel(MixParameter.PAN, isZh), channelTitle, channelHas(MixParameter.PAN)))
        sends.forEach { send ->
            val busName = buses.firstOrNull { it.id == send.busId }?.name ?: send.busId
            add(EnvParamChoice(
                "mix:SEND:${send.busId}", (if (isZh) "发送→" else "Send→") + busName, channelTitle,
                selectedTrack?.mixRoute?.lanes?.any { it.parameter == MixParameter.SEND && it.sendBusId == send.busId && it.points.isNotEmpty() } == true
            ))
        }
        clipEnvelopeParamsFor(selectedTrack).forEach { cp ->
            add(EnvParamChoice(
                "clip:${cp.name}", s.envParamName(cp), clipTitle,
                hasPoints = selectedTrack?.clips?.any { c -> c.envelopes.any { it.param == cp && it.points.isNotEmpty() } } == true,
                accent = if (cp in vocalOnlyClipParams) Color(0xFFD492B4L) else p.accentPlay
            ))
        }
        // Device parameters (built-in synth / SF2 / plugins): track-level absolute automation,
        // shared with the piano roll clip-window view of the same lane.
        selectedTrack?.devices.orEmpty().forEach { dev ->
            if (dev.parameters.isEmpty()) return@forEach
            val section = if (isZh) "设备 · ${dev.displayName}" else "Device · ${dev.displayName}"
            dev.parameters.take(64).forEach { pm ->
                add(EnvParamChoice(
                    "dev:${dev.slotIndex}:${pm.id}", pm.name, section,
                    hasPoints = selectedTrack?.mixRoute?.deviceLanes?.any { it.slotIndex == dev.slotIndex && it.paramId == pm.id && it.points.isNotEmpty() && it.matchesDevice(selectedTrack) } == true
                ))
            }
        }
        val st = selectedTrack
        if (st != null) {
            st.mixRoute.deviceLanes.filter { !it.matchesDevice(st) }.forEach { dl ->
                val name = dl.deviceName.ifBlank { if (isZh) "未知设备" else "Unknown device" }
                val pn = dl.paramName.ifBlank { "#${dl.paramId}" }
                add(EnvParamChoice(
                    "dormant:${dl.slotIndex}:${dl.paramId}:${dl.deviceKey}",
                    if (isZh) "未连接 · $name · $pn（点按删除）" else "Offline · $name · $pn (tap to delete)",
                    if (isZh) "未连接的自动化" else "Offline automation",
                    hasPoints = dl.points.isNotEmpty()
                ))
            }
        }
    }
    val currentId = when (ui.scope) {
        ArrEnvelopeScope.CHANNEL -> if (ui.mixParam == MixParameter.SEND) "mix:SEND:${ui.sendBusId}" else "mix:${ui.mixParam.name}"
        ArrEnvelopeScope.CLIP -> "clip:${ui.clipParam.name}"
        ArrEnvelopeScope.DEVICE -> "dev:${ui.deviceSlot}:${ui.deviceParamId}"
    }
    val currentLabel = choices.firstOrNull { it.id == currentId }?.label ?: "?"
    val sendKey = if (ui.mixParam == MixParameter.SEND) ui.sendBusId else null
    val activeLane = selectedTrack?.mixRoute?.lanes?.firstOrNull { it.parameter == ui.mixParam && it.sendBusId == sendKey }
    val clipLaneCount = selectedTrack?.clips?.sumOf { c -> c.envelopes.firstOrNull { it.param == ui.clipParam }?.points?.size ?: 0 } ?: 0
    val pointCount = when (ui.scope) {
        ArrEnvelopeScope.CHANNEL -> activeLane?.points?.size ?: 0
        ArrEnvelopeScope.CLIP -> clipLaneCount
        ArrEnvelopeScope.DEVICE -> selectedTrack?.mixRoute?.deviceLanes?.firstOrNull { it.slotIndex == ui.deviceSlot && it.paramId == ui.deviceParamId && it.matchesDevice(selectedTrack) }?.points?.size ?: 0
    }

    val toggleLane = if (ui.scope == ArrEnvelopeScope.DEVICE) {
        selectedTrack?.mixRoute?.deviceLanes?.firstOrNull {
            it.slotIndex == ui.deviceSlot && it.paramId == ui.deviceParamId && it.matchesDevice(selectedTrack) && it.points.isNotEmpty()
        }
    } else null
    EnvelopeParamBar(
        paramLabel = currentLabel,
        choices = choices,
        onPickParam = { c ->
            if (c.id.startsWith("mix:")) {
                val rest = c.id.removePrefix("mix:")
                when {
                    rest == "FADER" -> onUiChange(ui.copy(scope = ArrEnvelopeScope.CHANNEL, mixParam = MixParameter.FADER, sendBusId = null))
                    rest == "PAN" -> onUiChange(ui.copy(scope = ArrEnvelopeScope.CHANNEL, mixParam = MixParameter.PAN, sendBusId = null))
                    rest.startsWith("SEND:") -> onUiChange(ui.copy(scope = ArrEnvelopeScope.CHANNEL, mixParam = MixParameter.SEND, sendBusId = rest.removePrefix("SEND:")))
                }
            } else if (c.id.startsWith("dormant:")) {
                val rest = c.id.removePrefix("dormant:")
                val slot = rest.substringBefore(":").toIntOrNull()
                val afterSlot = rest.substringAfter(":", "")
                val pid = afterSlot.substringBefore(":").toIntOrNull()
                val key = afterSlot.substringAfter(":", "")
                val st = selectedTrack
                if (st != null && slot != null && pid != null) {
                    onDeviceLanes(st.index, st.mixRoute.deviceLanes.filterNot { it.slotIndex == slot && it.paramId == pid && it.deviceKey == key })
                }
            } else if (c.id.startsWith("dev:")) {
                val parts = c.id.removePrefix("dev:").split(":")
                val slot = parts.getOrNull(0)?.toIntOrNull()
                val pid = parts.getOrNull(1)?.toIntOrNull()
                if (slot != null && pid != null) onUiChange(ui.copy(scope = ArrEnvelopeScope.DEVICE, deviceSlot = slot, deviceParamId = pid))
            } else {
                runCatching { EnvelopeParamType.valueOf(c.id.removePrefix("clip:")) }.getOrNull()
                    ?.let { onUiChange(ui.copy(scope = ArrEnvelopeScope.CLIP, clipParam = it)) }
            }
        },
        freehand = ui.freehand,
        onFreehandChange = { onUiChange(ui.copy(freehand = it)) },
        gridLabel = "1/8",
        pointCount = pointCount,
        toggle = toggleLane?.let { lane ->
            EnvelopeBarToggle(
                enabled = lane.enabled,
                contentDescription = if (lane.enabled) (if (isZh) "停用此设备自动化" else "Disable this device automation") else (if (isZh) "启用此设备自动化" else "Enable this device automation"),
                onToggle = {
                    val st = selectedTrack
                    if (st != null) {
                        onDeviceLanes(st.index, st.mixRoute.deviceLanes.map { l ->
                            if (l.slotIndex == ui.deviceSlot && l.paramId == ui.deviceParamId && l.matchesDevice(st)) l.copy(enabled = !l.enabled) else l
                        })
                    }
                }
            )
        },
        onClear = {
            val trk = selectedTrack ?: return@EnvelopeParamBar
            if (ui.scope == ArrEnvelopeScope.CHANNEL) {
                if ((activeLane?.points?.size ?: 0) > 0) {
                    onChannelLanes(trk.index, withChannelLane(trk, ui.mixParam, sendKey, emptyList()))
                }
            } else if (ui.scope == ArrEnvelopeScope.DEVICE) {
                if (trk.mixRoute.deviceLanes.any { it.slotIndex == ui.deviceSlot && it.paramId == ui.deviceParamId && it.points.isNotEmpty() }) {
                    onDeviceLanes(trk.index, withDeviceLane(trk, ui.deviceSlot, ui.deviceParamId, emptyList()))
                }
            } else {
                trk.clips.forEach { c ->
                    if (c.envelopes.any { it.param == ui.clipParam && it.points.isNotEmpty() }) {
                        onClipEnvelopes(trk.index, c.id, withClipLane(c, ui.clipParam, emptyList()))
                    }
                }
            }
        },
        onInfoHint = onInfoHint,
        iconLeadingWidth = 46.dp
    )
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
