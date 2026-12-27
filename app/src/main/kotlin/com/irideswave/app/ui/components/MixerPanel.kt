package com.irideswave.app.ui.components

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.roundedShape
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.uiButton
import com.irideswave.app.ui.theme.uiSpacing
import com.irideswave.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

/** Root-space geometry of one mixer strip, so the workspace can hit-test a library drop onto it. */
data class MixerStripHit(val id: String, val isTrack: Boolean, val trackIndex: Int, val bounds: Rect)

// Travel is logarithmic (-60 dB .. +3.5 dB) so the usable mix range is not squeezed into the top quarter.
private const val FaderMinDb = -60f
private const val FaderMaxDb = 3.52f
private const val DoubleTapMs = 300L

/** Position (0 bottom .. 1 top) of a dB value on the fader travel. */
private fun faderPosDb(db: Float): Float = ((db - FaderMinDb) / (FaderMaxDb - FaderMinDb)).coerceIn(0f, 1f)

private fun faderPos(v: Float): Float = if (v <= 0.001f) 0f else faderPosDb(20f * log10(v))

/** dB value -> label; null draws a tick without a number. */
private val FaderScale = listOf(
    3f to "+3", 0f to "0", -6f to null, -12f to "-12", -18f to null,
    -24f to "-24", -36f to null, -48f to "-48", -60f to null
)

private fun faderValue(pos: Float): Float =
    if (pos <= 0.004f) 0f else 10f.pow((pos * (FaderMaxDb - FaderMinDb) + FaderMinDb) / 20f).coerceIn(0f, 1.5f)

private fun dbLabel(v: Float): String = if (v <= 0.001f) "-∞" else "%+.1f".format(20f * log10(v))
private fun dbToLinear(db: Double): Float = if (db <= -59.5) 0f else 10.0.pow(db / 20.0).toFloat().coerceIn(0f, 1.5f)
private fun panLabel(v: Float): String = when {
    abs(v) < 0.05f -> "C"
    v < 0f -> "${(-v * 50).toInt()}L"
    else -> "${(v * 50).toInt()}R"
}

/** False while a docking workspace keeps this panel composed but hidden; the mixer then stops polling. */
val LocalDockPanelActive = staticCompositionLocalOf { true }

private enum class StripKind { TRACK, GROUP, RETURN, MASTER }

private data class Strip(
    val id: String, val name: String, val color: Color, val kind: StripKind, val route: MixRoute,
    val volume: Float, val pan: Float, val muted: Boolean, val solo: Boolean,
    val inserts: List<DeviceModel>, val meter: Int,
    val icon: ImageVector, val iconTint: Color, val badge: String
)

private fun isTrackId(p: DawProjectModel, id: String) = p.tracks.any { it.trackUid == id }

private fun withTrack(p: DawProjectModel, id: String, f: (TrackModel) -> TrackModel) =
    p.copy(tracks = p.tracks.map { if (it.trackUid == id) f(it) else it })

private fun withBus(p: DawProjectModel, id: String, f: (MixBus) -> MixBus) =
    p.copy(mixBuses = p.mixBuses.map { if (it.id == id) f(it) else it })

private fun withRoute(p: DawProjectModel, id: String, f: (MixRoute) -> MixRoute) =
    if (isTrackId(p, id)) withTrack(p, id) { it.copy(mixRoute = f(it.mixRoute)) }
    else withBus(p, id) { it.copy(route = f(it.route)) }

private fun withVolume(p: DawProjectModel, id: String, v: Float) =
    if (isTrackId(p, id)) withTrack(p, id) { it.copy(volume = v) } else withBus(p, id) { it.copy(volume = v) }

private fun withPan(p: DawProjectModel, id: String, v: Float) =
    if (isTrackId(p, id)) withTrack(p, id) { it.copy(pan = v) } else withBus(p, id) { it.copy(pan = v) }

private fun routeIsValid(p: DawProjectModel, id: String, f: (MixRoute) -> MixRoute): Boolean {
    val next = withRoute(p, id, f)
    return MixerRouting.orderedBuses(next.mixBuses, next.tracks.map { it.mixRoute }) != null
}

/** FX occupy only slots left free by the track's instrument / plugin devices. */
private fun freeFxSlots(t: TrackModel): List<Int> =
    (0..7).filter { slot -> t.devices.none { it.slotIndex == slot } && (t.isAudioTrack || slot != 0) }

private fun withTrackFx(t: TrackModel, fx: List<DeviceModel>): TrackModel {
    val fixed = t.devices.filter { it.backend != DeviceBackend.BUILTIN_FX }
    val slots = freeFxSlots(t)
    if (slots.isEmpty()) return t
    return t.copy(devices = (fixed + fx.take(slots.size).mapIndexed { i, d -> d.copy(slotIndex = slots[i]) }).sortedBy { it.slotIndex })
}

private fun withInserts(p: DawProjectModel, strip: Strip, chain: List<DeviceModel>): DawProjectModel = when (strip.kind) {
    StripKind.MASTER -> p.copy(masterInserts = chain.mapIndexed { i, d -> d.copy(slotIndex = i) })
    StripKind.TRACK -> withTrack(p, strip.id) { withTrackFx(it, chain) }
    else -> withBus(p, strip.id) { it.copy(devices = chain.mapIndexed { i, d -> d.copy(slotIndex = i) }) }
}

private fun insertRoom(p: DawProjectModel, strip: Strip): Int = when (strip.kind) {
    StripKind.TRACK -> p.tracks.firstOrNull { it.trackUid == strip.id }?.let { freeFxSlots(it).size - strip.inserts.size } ?: 0
    else -> 8 - strip.inserts.size
}

private val builtinFx: List<String> = with(DemoProjectFactory) {
    listOf(BUILTIN_COMP_PLUGIN_ID, BUILTIN_EQ3_PLUGIN_ID, BUILTIN_REVERB_PLUGIN_ID, BUILTIN_DELAY_PLUGIN_ID,
        BUILTIN_FILTER_PLUGIN_ID, BUILTIN_CHORUS_PLUGIN_ID, BUILTIN_DRIVE_PLUGIN_ID)
}

private val MixerCompactTextStyle = TextStyle(
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)

@Composable
internal fun MixPill(text: String, active: Boolean = false, onClick: () -> Unit) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(13.dp)
    Box(
        modifier = Modifier
            .height(uiButton(26.dp))
            .clip(shape)
            .background(if (active) p.accentPrimary.copy(alpha = 0.22f) else p.bgSurface.copy(alpha = 0.85f))
            .glassBorder(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = uiSpacing(9.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) p.textPrimary else p.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            style = MixerCompactTextStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MixMenu(label: String, active: Boolean = false, choices: List<Pair<String, () -> Unit>>) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    var opened by remember { mutableStateOf(false) }
    Box {
        MixPill(label, active) { opened = true }
        StudioDropdownMenu(expanded = opened, onDismissRequest = { opened = false }) {
            if (choices.isEmpty()) {
                DropdownMenuItem(text = { Text(s.mixerNoTarget, color = p.textMuted, fontSize = 12.sp) }, onClick = { opened = false })
            }
            choices.forEach { (name, run) ->
                DropdownMenuItem(text = { Text(name, color = p.textPrimary, fontSize = 12.sp) }, onClick = { opened = false; run() })
            }
        }
    }
}

/**
 * Rotary control for strip values. Drag up/down to turn, double-tap for [default], tap the
 * readout to type an exact value. [onLive] follows the gesture, [onCommit] fires once per gesture.
 */
@Composable
private fun MixKnob(
    caption: String,
    value: Float,
    min: Float,
    max: Float,
    default: Float,
    accent: Color,
    bipolar: Boolean,
    valueText: (Float) -> String,
    onLive: ((Float) -> Unit)?,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    knobSize: Dp = 34.dp
) {
    val p = LocalStudioPalette.current
    val span = (max - min).coerceAtLeast(1e-5f)
    var draft by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var lastUpMs by remember { mutableLongStateOf(0L) }
    val latestLive by rememberUpdatedState(onLive)
    val latestCommit by rememberUpdatedState(onCommit)
    val latestValue by rememberUpdatedState(value)
    LaunchedEffect(value) { if (!dragging) draft = value }
    val shown = if (dragging) draft else value
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(caption, color = p.textMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, letterSpacing = 0.2.sp)
        Box(
            modifier = Modifier
                .size(knobSize)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        if (SystemClock.uptimeMillis() - lastUpMs < DoubleTapMs) {
                            lastUpMs = 0L
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                            val reset = default.coerceIn(min, max)
                            draft = reset
                            latestLive?.invoke(reset)
                            latestCommit(reset)
                            return@awaitEachGesture
                        }
                        dragging = true
                        var norm = ((draft - min) / span).coerceIn(0f, 1f)
                        var lastY = down.position.y
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            if (abs(lastY - change.position.y) > 3.dp.toPx()) moved = true
                            norm = (norm + (lastY - change.position.y) / 140f).coerceIn(0f, 1f)
                            lastY = change.position.y
                            draft = min + norm * span
                            latestLive?.invoke(draft)
                        }
                        dragging = false
                        lastUpMs = if (moved) 0L else SystemClock.uptimeMillis()
                        if (draft != latestValue) latestCommit(draft)
                    }
                }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val pad = 2.dp.toPx()
                val stroke = 3.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension / 2f - pad
                val bodyRadius = radius - stroke - 1.5.dp.toPx()
                drawCircle(p.bgDeepest.copy(alpha = 0.7f), bodyRadius, center)
                drawCircle(p.textMuted.copy(alpha = 0.2f), bodyRadius, center, style = Stroke(1.dp.toPx()))
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                fun arc(color: Color, start: Float, sweep: Float) = drawArc(
                    color = color, startAngle = start, sweepAngle = sweep, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(width = stroke, cap = StrokeCap.Round)
                )
                arc(p.textMuted.copy(alpha = 0.25f), 135f, 270f)
                val norm = ((shown - min) / span).coerceIn(0f, 1f)
                val angleDeg = if (bipolar) {
                    val sweep = 135f * ((shown - default) / (span / 2f)).coerceIn(-1f, 1f)
                    if (abs(sweep) > 0.5f) arc(accent, 270f, sweep)
                    270f + sweep
                } else {
                    if (norm > 0.001f) arc(accent, 135f, 270f * norm)
                    135f + 270f * norm
                }
                val angle = angleDeg * PI / 180.0
                drawLine(
                    if (dragging) accent else p.textPrimary.copy(alpha = 0.85f),
                    Offset(center.x + (cos(angle) * bodyRadius * 0.30f).toFloat(), center.y + (sin(angle) * bodyRadius * 0.30f).toFloat()),
                    Offset(center.x + (cos(angle) * bodyRadius * 0.88f).toFloat(), center.y + (sin(angle) * bodyRadius * 0.88f).toFloat()),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                )
            }
        }
        Text(
            valueText(shown), color = if (dragging) p.textPrimary else p.textSecondary,
            fontFamily = FontFamily.Monospace, fontSize = 8.5.sp, maxLines = 1,
            modifier = Modifier.clip(StudioRoundedShape(4.dp)).clickable { typing = true }.padding(horizontal = 2.dp, vertical = 1.dp)
        )
    }
    if (typing) NumericInputDialog(
        title = if (bipolar) LocalStrings.current.mixerPan else LocalStrings.current.mixerSendLevel,
        initialText = if (bipolar) "${(value * 50).toInt()}" else "%.1f".format(20f * log10(value.coerceAtLeast(1e-4f))),
        unit = if (bipolar) "" else "dB",
        onConfirm = { v ->
            val next = if (bipolar) (v / 50.0).toFloat().coerceIn(min, max) else dbToLinear(v).coerceIn(min, max)
            onLive?.invoke(next)
            onCommit(next)
        },
        onDismiss = { typing = false }
    )
}

/**
 * Channel fader. Drag to ride the level, tap to jump, double-tap for 0 dB.
 * The scale column on the left and the groove in the strip centre share one dB mapping.
 */
@Composable
private fun MixerFader(
    value: Float, accent: Color, onLive: (Float) -> Unit, onRelease: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    // Draft state is NOT keyed on `value`: the engine call inside the gesture updates the committed
    // value on every pointer event, and `remember(value)` would then recreate the state mid-drag.
    var draft by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    var lastUpMs by remember { mutableLongStateOf(0L) }
    var tapJob by remember { mutableStateOf<Job?>(null) }
    var pendingTap by remember { mutableStateOf<Float?>(null) }
    val scope = rememberCoroutineScope()
    val latestLive by rememberUpdatedState(onLive)
    val latestRelease by rememberUpdatedState(onRelease)
    val latestValue by rememberUpdatedState(value)
    LaunchedEffect(value) { if (!dragging) draft = value }
    val shown = if (dragging) draft else value
    val labelPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.RIGHT } }
    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                val secondTap = SystemClock.uptimeMillis() - lastUpMs < DoubleTapMs
                tapJob?.cancel()
                tapJob = null
                if (secondTap) {
                    // Discard the first tap's pending commit so the reset is a single edit.
                    pendingTap = null
                    lastUpMs = 0L
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    latestRelease(1f)
                    return@awaitEachGesture
                }
                pendingTap?.let { v ->
                    pendingTap = null
                    if (v != latestValue) latestRelease(v)
                }
                dragging = true
                val startY = down.position.y
                var moved = false
                // Same insets as the drawing below: the cap never leaves the fader box.
                val inset = (9.dp + 2.dp).toPx()
                val usable = (size.height - inset * 2f).coerceAtLeast(1f)
                fun apply(y: Float) {
                    draft = faderValue((1f - ((y - inset) / usable)).coerceIn(0f, 1f))
                    latestLive(draft)
                }
                apply(down.position.y)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    if (abs(change.position.y - startY) > 6.dp.toPx()) moved = true
                    apply(change.position.y)
                }
                dragging = false
                if (moved) {
                    lastUpMs = 0L
                    if (draft != latestValue) latestRelease(draft)
                } else {
                    // A stationary tap waits out the double-tap window before committing.
                    lastUpMs = SystemClock.uptimeMillis()
                    val v = draft
                    pendingTap = v
                    tapJob = scope.launch {
                        delay(DoubleTapMs)
                        pendingTap = null
                        if (v != latestValue) latestRelease(v)
                    }
                }
            }
        }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val capH = 18.dp.toPx()
            val capW = 22.dp.toPx()
            val trackW = 6.dp.toPx()
            val cx = size.width / 2f
            val grooveLeft = cx - trackW / 2f
            val inset = capH / 2f + 2.dp.toPx()
            val usable = (size.height - inset * 2f).coerceAtLeast(1f)
            val bottom = inset + usable
            fun yOf(v: Float) = inset + (1f - faderPos(v)) * usable
            fun yOfDb(db: Float) = inset + (1f - faderPosDb(db)) * usable
            // Recessed groove with a hairline rim.
            drawRoundRect(p.bgDeepest, Offset(grooveLeft, inset - 3.dp.toPx()), Size(trackW, usable + 6.dp.toPx()), CornerRadius(trackW / 2f))
            drawRoundRect(p.textMuted.copy(alpha = 0.16f), Offset(grooveLeft, inset - 3.dp.toPx()), Size(trackW, usable + 6.dp.toPx()), CornerRadius(trackW / 2f), style = Stroke(1.dp.toPx()))
            val capY = yOf(shown)
            if (bottom - capY > 0.5f) {
                drawRoundRect(accent.copy(alpha = if (dragging) 0.95f else 0.6f),
                    Offset(grooveLeft, capY), Size(trackW, bottom - capY), CornerRadius(trackW / 2f))
            }
            // Scale: ticks hug the groove, numbers sit left of them, 0 dB is the bright reference.
            labelPaint.textSize = 8.5.sp.toPx()
            val tickRight = grooveLeft - 5.dp.toPx()
            val labelRight = tickRight - 12.dp.toPx()
            val unityY = yOfDb(0f)
            drawLine(p.accentPrimary.copy(alpha = 0.35f), Offset(tickRight - 9.dp.toPx(), unityY), Offset(grooveLeft, unityY), strokeWidth = 1.dp.toPx())
            FaderScale.forEach { (db, label) ->
                val ty = yOfDb(db)
                val unity = db == 0f
                val len = if (unity) 9.dp.toPx() else if (label != null) 6.dp.toPx() else 3.5.dp.toPx()
                drawLine(
                    when {
                        unity -> p.accentPrimary
                        label != null -> p.textSecondary.copy(alpha = 0.62f)
                        else -> p.textSecondary.copy(alpha = 0.40f)
                    },
                    Offset(tickRight - len, ty), Offset(tickRight, ty),
                    strokeWidth = if (unity) 1.6.dp.toPx() else 1.1.dp.toPx()
                )
                if (label != null) {
                    labelPaint.color = (if (unity) p.accentPrimary else p.textSecondary.copy(alpha = 0.8f)).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(label, labelRight, ty + labelPaint.textSize / 3f, labelPaint)
                }
            }
            // Cap: shadow, body, top sheen and a grip line; tinted while dragging.
            val capLeft = cx - capW / 2f
            drawRoundRect(p.bgCanvas.copy(alpha = 0.6f),
                Offset(capLeft, capY - capH / 2f + 2.dp.toPx()), Size(capW, capH), CornerRadius(5.dp.toPx()))
            drawRoundRect(if (dragging) accent.copy(alpha = 0.95f) else p.bgSurfaceHover,
                Offset(capLeft, capY - capH / 2f), Size(capW, capH), CornerRadius(5.dp.toPx()))
            drawRoundRect(p.textPrimary.copy(alpha = 0.12f),
                Offset(capLeft + 2.dp.toPx(), capY - capH / 2f + 2.dp.toPx()), Size(capW - 4.dp.toPx(), 2.dp.toPx()), CornerRadius(1.dp.toPx()))
            drawRoundRect(p.textPrimary.copy(alpha = if (dragging) 0.95f else 0.6f),
                Offset(capLeft + 5.dp.toPx(), capY - 0.75.dp.toPx()), Size(capW - 10.dp.toPx(), 1.5.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
    }
}

@Composable
private fun MixerMeter(meters: State<FloatArray>, channel: Int, modifier: Modifier = Modifier) {
    val p = LocalStudioPalette.current
    val hold = remember { floatArrayOf(0f, 0f) }
    var clipped by remember(channel) { mutableStateOf(false) }
    Canvas(modifier.clickable { clipped = false }) {
        // Read in the draw phase only: the 25 Hz poll then invalidates this canvas instead of
        // recomposing every strip in the panel.
        val v = meters.value
        val base = channel * 4
        if (!clipped && ((v.getOrNull(base) ?: 0f) >= 1f || (v.getOrNull(base + 1) ?: 0f) >= 1f)) clipped = true
        val led = 4.dp.toPx()
        val body = (size.height - led - 2.dp.toPx()).coerceAtLeast(1f)
        val gap = 2.dp.toPx()
        val lane = ((size.width - gap) / 2f).coerceAtLeast(1f)
        fun y(db: Float): Float = led + 2.dp.toPx() + body * (1f - ((db + 60f) / 66f).coerceIn(0f, 1f))
        val bands = listOf(Triple(-60f, -12f, p.accentPlay), Triple(-12f, -3f, p.accentAmber), Triple(-3f, 6f, p.accentArm))
        listOf(0f to 0, lane + gap to 1).forEach { (x, i) ->
            val peak = v.getOrNull(base + i) ?: 0f
            val rms = v.getOrNull(base + 2 + i) ?: 0f
            hold[i] = if (peak >= hold[i]) peak else (hold[i] - 0.02f).coerceAtLeast(0f)
            drawRoundRect(p.bgDeepest, Offset(x, led + 2.dp.toPx()), Size(lane, body), CornerRadius(2.dp.toPx()))
            val peakDb = 20f * log10(peak.coerceAtLeast(1e-4f))
            val rmsDb = 20f * log10(rms.coerceAtLeast(1e-4f))
            bands.forEach { (lo, hi, color) ->
                if (peakDb <= lo) return@forEach
                val top = y(minOf(peakDb, hi))
                val bottom = y(lo)
                if (bottom > top) drawRect(color.copy(alpha = 0.45f), Offset(x, top), Size(lane, bottom - top))
                if (rmsDb > lo) {
                    val rmsTop = y(minOf(rmsDb, hi))
                    if (bottom > rmsTop) drawRect(color, Offset(x, rmsTop), Size(lane, bottom - rmsTop))
                }
            }
            if (hold[i] > 1e-3f) {
                val hy = y(20f * log10(hold[i]))
                drawRect(p.textPrimary.copy(alpha = 0.85f), Offset(x, hy - 0.75.dp.toPx()), Size(lane, 1.5.dp.toPx()))
            }
        }
        drawRoundRect(if (clipped) p.accentArm else p.bgDeepest, Offset(0f, 0f), Size(size.width, led), CornerRadius(2.dp.toPx()))
    }
}

@Composable
private fun StripSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(StudioTokens.RadiusSm)
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(p.bgDeepest.copy(alpha = 0.32f)).padding(StudioTokens.SpaceXs),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, color = p.textMuted, fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        content()
    }
}

@Composable
private fun ChannelStrip(
    project: DawProjectModel, strip: Strip, meters: State<FloatArray>, stripHeight: Dp,
    selected: Boolean, previewGain: (String?, Float) -> Unit, previewPan: (String?, Float) -> Unit,
    previewSend: (String, String, Float, Float) -> Unit,
    onEdit: (DawProjectModel, String) -> Unit,
    onBusParam: (String, Int, Int, Float) -> Unit,
    pollGainReduction: (String, Int) -> Float?,
    onDetectorListen: (String, Int, Boolean) -> Unit,
    onSelect: () -> Unit, onOpenSettings: () -> Unit,
    dropHighlighted: Boolean = false, onBounds: (Rect) -> Unit = {}
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val id = strip.id
    val isMaster = strip.kind == StripKind.MASTER
    val label = "Mix: ${strip.name}"
    val buses = project.mixBuses
    val shape = StudioRoundedShape(12.dp)
    // Fixed chrome: padding 12 + accent line 2 + header 24 + gap 4 + deck (padding 10 + knobs 57 + 3 +
    // M/S 28 + 4 + fader + 2 + readout 24). The routing block keeps the rest.
    val faderHeight = (stripHeight - 172.dp - 36.dp).coerceIn(72.dp, 168.dp)
    var liveGain by remember(id) { mutableStateOf<Float?>(null) }
    // A strip shows an SC badge when it drives a compressor (as a source) or its own compressor is
    // driven by other channels; the badge turns amber while that compressor is actually reducing gain.
    val drivenSlot = remember(strip.inserts) {
        strip.inserts.firstOrNull { it.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID }?.slotIndex
    }
    // Only claim "driven" when another channel really feeds a detector into this strip's compressor.
    val scDriven = remember(drivenSlot, project.tracks, project.mixBuses) {
        drivenSlot != null && (project.tracks.map { it.mixRoute } + project.mixBuses.map { it.route })
            .any { r -> r.detectors.any { it.busId == id && it.slot == drivenSlot } }
    }
    val scBadge = strip.route.detectors.isNotEmpty() || scDriven
    var scGr by remember(id) { mutableFloatStateOf(0f) }
    LaunchedEffect(id, drivenSlot) {
        if (drivenSlot != null) {
            if (scDriven) while (true) { scGr = pollGainReduction(id, drivenSlot) ?: 0f; delay(90) }
        }
    }
    LaunchedEffect(strip.volume) { liveGain = null }
    Column(
        modifier = Modifier
            .width(if (isMaster) 142.dp else 134.dp)
            .height(stripHeight)
            .clip(shape)
            .background(
                if (selected) strip.color.copy(alpha = if (p.isLight) 0.14f else 0.13f)
                else p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.62f).coerceIn(0.32f, 0.94f))
            )
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .border(
                width = when {
                    dropHighlighted -> 1.6.dp
                    selected -> 0.9.dp
                    else -> 0.dp
                },
                color = when {
                    dropHighlighted -> p.accentPrimary
                    selected -> strip.color.copy(alpha = 0.55f)
                    else -> Color.Transparent
                },
                shape = shape
            )
            .padding(horizontal = StudioTokens.SpaceSm, vertical = StudioTokens.SpaceXs)
    ) {
        // Buses and Master are marked by a thin accent line, never by a filled card, so tapping the
        // header again really clears the selection highlight.
        if (strip.kind != StripKind.TRACK) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(strip.color.copy(alpha = 0.6f)))
        }
        Row(Modifier.fillMaxWidth().height(24.dp).clickable { onSelect() }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 4.dp, height = 16.dp).clip(StudioRoundedShape(2.dp)).background(strip.color))
            Spacer(Modifier.width(4.dp))
            Icon(strip.icon, strip.name, tint = if (selected) strip.color else strip.iconTint, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text(strip.name, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (scBadge) {
                Text("SC", color = if (scGr < -0.15f) p.accentAmber else p.textMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(3.dp))
            }
            if (strip.badge.isNotEmpty()) Text(strip.badge, color = if (strip.kind == StripKind.TRACK) p.textMuted else strip.color, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Box(Modifier.size(28.dp).clickable { onOpenSettings() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Tune, s.mixerInserts, tint = p.textMuted, modifier = Modifier.size(15.dp))
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StripSection(s.mixerInserts) {
                strip.inserts.forEachIndexed { i, dev ->
                    MixMenu((if (dev.bypassed) "○ " else "● ") + dev.displayName, active = !dev.bypassed, choices = buildList {
                        add((if (dev.bypassed) s.mixerEnable else s.mixerBypass) to {
                            onEdit(withInserts(project, strip, strip.inserts.mapIndexed { j, d -> if (j == i) d.copy(bypassed = !d.bypassed) else d }), label)
                        })
                        if (i > 0) add(s.mixerMoveUp to {
                            onEdit(withInserts(project, strip, strip.inserts.toMutableList().apply { add(i - 1, removeAt(i)) }), label)
                        })
                        add(s.mixerRemove to { onEdit(withInserts(project, strip, strip.inserts.filterIndexed { j, _ -> j != i }), label) })
                    })
                }
                if (insertRoom(project, strip) > 0) MixMenu(s.mixerAddInsert, choices = builtinFx.map { pid ->
                    val dev = DemoProjectFactory.createBuiltinFxDevice(strip.inserts.size, pid)
                    dev.displayName to { onEdit(withInserts(project, strip, strip.inserts + dev), label) }
                })
            }
            if (!isMaster) {
                StripSection(s.mixerSends) {
                    val outputs = listOf<Pair<String, () -> Unit>>(s.mixerMaster to { onEdit(withRoute(project, id) { it.copy(output = null) }, label) }) +
                        buses.filter { target -> routeIsValid(project, id) { r -> r.copy(output = target.id) } }
                            .map { target -> target.name to { onEdit(withRoute(project, id) { r -> r.copy(output = target.id) }, label) } }
                    MixMenu("→ " + (buses.firstOrNull { it.id == strip.route.output }?.name ?: s.mixerMaster), active = strip.route.output != null, choices = outputs)
                    strip.route.sends.forEachIndexed { i, send ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            MixMenu(buses.firstOrNull { it.id == send.busId }?.name ?: "?", active = send.level > 0f, choices = listOf(
                                (if (send.preFader) s.mixerPost else s.mixerPre) to {
                                    onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(preFader = !x.preFader) else x }) }, label)
                                },
                                s.mixerRemove to { onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends - send) }, label) }
                            ))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                                MixKnob(
                                    caption = s.mixerSendLevel,
                                    value = send.level, min = 0f, max = 1f, default = 0f, accent = strip.color, bipolar = false,
                                    valueText = { dbLabel(it) },
                                    onLive = { v -> previewSend(id, send.busId, v, send.pan) },
                                    onCommit = { v -> onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(level = v) else x }) }, label) }
                                )
                                MixKnob(
                                    caption = s.mixerSendPan,
                                    value = send.pan, min = -1f, max = 1f, default = 0f, accent = strip.color, bipolar = true,
                                    valueText = { panLabel(it) },
                                    onLive = { v -> previewSend(id, send.busId, send.level, v) },
                                    onCommit = { v -> onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(pan = v) else x }) }, label) }
                                )
                            }
                        }
                    }
                    MixMenu(s.mixerAddSend, choices = buses.filter { t -> t.id != id && strip.route.sends.none { it.busId == t.id } && routeIsValid(project, id) { r -> r.copy(sends = r.sends + MixSend(t.id, .5f)) } }
                        .map { t -> t.name to { onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends + MixSend(t.id, .5f)) }, label) } })
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // One deck surface for the whole control block, matching the insert / send panels above.
        Column(
            Modifier.fillMaxWidth().clip(StudioRoundedShape(8.dp)).background(p.bgDeepest.copy(alpha = 0.32f)).padding(5.dp)
        ) {
            if (!isMaster) {
                Row(
                    Modifier.fillMaxWidth().wrapContentHeight(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top
                ) {
                    MixKnob(
                        caption = s.mixerTrim,
                        value = strip.route.trim, min = 0f, max = 4f, default = 1f, accent = p.textSecondary, bipolar = false,
                        valueText = { dbLabel(it) }, onLive = null,
                        onCommit = { v -> onEdit(withRoute(project, id) { r -> r.copy(trim = v) }, label) }
                    )
                    MixKnob(
                        caption = s.mixerPan,
                        value = strip.pan, min = -1f, max = 1f, default = 0f, accent = strip.color, bipolar = true,
                        valueText = { panLabel(it) },
                        onLive = { v -> previewPan(id, v) },
                        onCommit = { v -> onEdit(withPan(project, id, v), label) }
                    )
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    Modifier.fillMaxWidth().height(28.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StudioToggle("M", strip.muted, p.accentArm, width = 28.dp, height = 28.dp, onClick = {
                        if (strip.kind == StripKind.TRACK) onEdit(withTrack(project, id) { it.copy(muted = !it.muted) }, label)
                        else onEdit(withBus(project, id) { it.copy(muted = !it.muted) }, label)
                    })
                    StudioToggle("S", strip.solo, p.accentSolo, width = 28.dp, height = 28.dp, onClick = {
                        if (strip.kind == StripKind.TRACK) onEdit(withTrack(project, id) { it.copy(solo = !it.solo) }, label)
                        else onEdit(withBus(project, id) { it.copy(solo = !it.solo) }, label)
                    })
                }
                Spacer(Modifier.height(4.dp))
            }
            Box(Modifier.fillMaxWidth().height(faderHeight)) {
                // The fader fills the deck width and keeps its groove on the centre line; the meter
                // overlays the right edge so it can never push the fader off-centre.
                MixerFader(
                    value = strip.volume, accent = strip.color,
                    onLive = { v -> liveGain = v; previewGain(if (isMaster) null else id, v) },
                    onRelease = { v -> onEdit(if (isMaster) project.copy(masterVolume = v) else withVolume(project, id, v), label) },
                    modifier = Modifier.fillMaxSize()
                )
                MixerMeter(meters, strip.meter, Modifier.align(Alignment.CenterEnd).width(22.dp).fillMaxHeight())
            }
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
                var typing by remember { mutableStateOf(false) }
                val shownGain = liveGain ?: strip.volume
                Text(dbLabel(shownGain), color = p.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(StudioRoundedShape(5.dp))
                        .background(p.bgDeepest.copy(alpha = 0.45f)).clickable { typing = true }.padding(vertical = 2.dp))
                if (typing) NumericInputDialog(
                    title = s.mixerFaderGain, initialText = if (strip.volume <= 0.001f) "-60.0" else "%.1f".format(20f * log10(strip.volume)), unit = "dB",
                    onConfirm = { onEdit(if (isMaster) project.copy(masterVolume = dbToLinear(it)) else withVolume(project, id, dbToLinear(it)), label) },
                    onDismiss = { typing = false }
                )
            }
        }
    }
}

/**
 * Grouped card used by the channel settings dialog: one panel per kind of setting, so the window
 * reads as a structure (channel / routing / inserts / sidechain / devices / danger) rather than as
 * one long list of sliders.
 */
/** Static compressor transfer curve: input dB (left to right) against output dB (bottom to top). */
@Composable
private fun ScTransferCurve(thresholdDb: Float, ratio: Float, makeupDb: Float, modifier: Modifier = Modifier) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(9.dp)
    Box(modifier.clip(shape).background(p.bgDeepest.copy(alpha = 0.45f)).border(0.9.dp, p.borderHairline, shape)) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val w = size.width
            val h = size.height
            fun xOf(db: Float) = ((db + 60f) / 60f).coerceIn(0f, 1f) * w
            fun yOf(db: Float) = h - ((db + 60f) / 60f).coerceIn(0f, 1f) * h
            // unity reference
            drawLine(p.textMuted.copy(alpha = 0.28f), Offset(0f, h), Offset(w, 0f), strokeWidth = 1.dp.toPx())
            val r = ratio.coerceIn(1f, 12f)
            val th = thresholdDb.coerceIn(-60f, 0f)
            val path = Path()
            var first = true
            var db = -60f
            while (db <= 0.01f) {
                val out = if (db <= th) db else th + (db - th) / r
                val y = yOf((out + makeupDb).coerceIn(-60f, 6f))
                if (first) { path.moveTo(xOf(db), y); first = false } else path.lineTo(xOf(db), y)
                db += 1f
            }
            drawPath(path, p.accentAmber, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
            // threshold marker
            drawLine(p.borderHairline, Offset(xOf(th), 0f), Offset(xOf(th), h), strokeWidth = 1.dp.toPx())
        }
    }
}

/** Rolling gain-reduction trace: right edge is "now", height is GR down from 0 dB. */
@Composable
private fun ScGrHistory(history: List<Float>, modifier: Modifier = Modifier) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(9.dp)
    Box(modifier.clip(shape).background(p.bgDeepest.copy(alpha = 0.45f)).border(0.9.dp, p.borderHairline, shape)) {
        Canvas(Modifier.fillMaxSize().padding(5.dp)) {
            val w = size.width
            val h = size.height
            drawLine(p.borderHairline, Offset(0f, h), Offset(w, h), strokeWidth = 1.dp.toPx())
            if (history.size >= 2) {
                val step = w / 60f
                val path = Path()
                history.forEachIndexed { i, g ->
                    val x = w - (history.size - 1 - i) * step
                    val y = h - ((-g / 24f).coerceIn(0f, 1f)) * h
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, p.accentAmber, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun SettingsPanel(
    title: String,
    accent: Color,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(p.bgDeepest.copy(alpha = 0.30f))
            .border(0.9.dp, p.borderHairline, shape)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.size(width = 3.dp, height = 12.dp).clip(StudioRoundedShape(2.dp)).background(accent))
            Text(title, color = p.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            trailing?.invoke()
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) { content() }
    }
}

@Composable
private fun SettingsSubHeader(text: String) {
    val p = LocalStudioPalette.current
    Text(text, color = p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp, maxLines = 1)
}

@Composable
private fun SettingsCaption(text: String) {
    val p = LocalStudioPalette.current
    Text(text, color = p.textMuted, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SettingsItemDivider() {
    // `copy(alpha = 0.6f)` would *replace* the hairline's own 0.086 alpha and paint a near-solid
    // light line, so the divider keeps the palette alpha and fades out at both ends instead.
    val p = LocalStudioPalette.current
    Box(
        Modifier.fillMaxWidth().height(1.dp).background(
            Brush.horizontalGradient(listOf(Color.Transparent, p.borderHairline, Color.Transparent))
        )
    )
}

@Composable
private fun ChannelSettingsDialog(
    project: DawProjectModel, strip: Strip, onDismiss: () -> Unit, onEdit: (DawProjectModel, String) -> Unit,
    onBusParam: (String, Int, Int, Float) -> Unit,
    pollGainReduction: (String, Int) -> Float?,
    onDetectorListen: (String, Int, Boolean) -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val id = strip.id
    val label = "Mix: ${strip.name}"
    val buses = project.mixBuses
    val isMaster = strip.kind == StripKind.MASTER
    val isBus = strip.kind == StripKind.GROUP || strip.kind == StripKind.RETURN
    var name by remember(id) { mutableStateOf(strip.name) }
    var paramsFor by remember(id) { mutableStateOf<Int?>(null) }
    fun commitName() {
        val trimmed = name.trim()
        if (isBus && trimmed.isNotEmpty() && trimmed != strip.name) onEdit(withBus(project, id) { it.copy(name = trimmed) }, label)
    }
    fun close() {
        commitName()
        onDismiss()
    }
    fun setSend(i: Int, v: Float) = onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(level = v) else x }) }, label)
    fun setSendPan(i: Int, v: Float) = onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(pan = v) else x }) }, label)
    fun toggleSend(i: Int) = onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends.mapIndexed { j, x -> if (j == i) x.copy(preFader = !x.preFader) else x }) }, label)
    fun setDetector(i: Int, v: Float) = onEdit(withRoute(project, id) { r -> r.copy(detectors = r.detectors.mapIndexed { j, x -> if (j == i) x.copy(gain = v) else x }) }, label)
    fun toggleDetector(i: Int) = onEdit(withRoute(project, id) { r -> r.copy(detectors = r.detectors.mapIndexed { j, x -> if (j == i) x.copy(preFader = !x.preFader) else x }) }, label)

    val containerShape = StudioRoundedShape(20.dp)
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth(0.9f).heightIn(max = 720.dp)
                .clip(containerShape).background(p.bgElevated).glassBorder(containerShape)
        ) {
            // ---- header: which channel this window belongs to ----
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(width = 4.dp, height = 26.dp).clip(StudioRoundedShape(2.dp)).background(strip.color))
                Column(Modifier.weight(1f)) {
                    Text(strip.name, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(strip.badge, color = strip.color, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Box(
                    Modifier.size(30.dp).clip(StudioRoundedShape(15.dp)).clickable { close() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Close, s.close, tint = p.textMuted, modifier = Modifier.size(17.dp)) }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

            // ---- body: grouped panels ----
            val bodyScroll = rememberScrollState()
            Box(Modifier.weight(1f, fill = false)) {
                Column(
                    Modifier.verticalScroll(bodyScroll).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 1) channel: name and input trim
                    if (!isMaster) {
                        SettingsPanel(s.mixerSectionChannel, strip.color) {
                            if (isBus) {
                                SettingsCaption(s.mixerName)
                                OutlinedTextField(
                                    value = name, onValueChange = { name = it }, singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { commitName() }),
                                    shape = StudioRoundedShape(10.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = p.textPrimary, unfocusedTextColor = p.textPrimary,
                                        focusedBorderColor = p.accentPrimary, unfocusedBorderColor = p.borderSubtle,
                                        focusedContainerColor = p.bgPanel, unfocusedContainerColor = p.bgPanel
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            SettingsCaption("${s.mixerTrim}  ${dbLabel(strip.route.trim)}")
                            var trim by remember(strip.route.trim) { mutableFloatStateOf(strip.route.trim) }
                            StudioHorizontalSlider(trim, 0f..4f, strip.color, { trim = it },
                                { if (trim != strip.route.trim) onEdit(withRoute(project, id) { r -> r.copy(trim = trim) }, label) },
                                Modifier.fillMaxWidth())
                        }
                    }

                    // 2) routing: output target and sends
                    if (!isMaster) {
                        val outputs = listOf<Pair<String, () -> Unit>>(s.mixerMaster to { onEdit(withRoute(project, id) { it.copy(output = null) }, label) }) +
                            buses.filter { target -> routeIsValid(project, id) { r -> r.copy(output = target.id) } }
                                .map { target -> target.name to { onEdit(withRoute(project, id) { r -> r.copy(output = target.id) }, label) } }
                        SettingsPanel(
                            s.mixerSectionRouting, strip.color,
                            trailing = {
                                MixMenu(s.mixerAddSend, choices = buses
                                    .filter { t -> t.id != id && strip.route.sends.none { it.busId == t.id } && routeIsValid(project, id) { r -> r.copy(sends = r.sends + MixSend(t.id, .5f)) } }
                                    .map { t -> t.name to { onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends + MixSend(t.id, .5f)) }, label) } })
                            }
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsCaption(s.mixerOutput)
                                Spacer(Modifier.weight(1f))
                                MixMenu("→ " + (buses.firstOrNull { it.id == strip.route.output }?.name ?: s.mixerMaster), active = strip.route.output != null, choices = outputs)
                            }
                            if (strip.route.sends.isEmpty()) SettingsCaption(s.mixerEmptyList)
                            strip.route.sends.forEachIndexed { i, send ->
                                if (i > 0) SettingsItemDivider()
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(buses.firstOrNull { it.id == send.busId }?.name ?: "?", color = p.textPrimary, fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    MixPill(if (send.preFader) s.mixerPre else s.mixerPost) { toggleSend(i) }
                                    Icon(Icons.Default.Close, s.mixerRemove, tint = p.textMuted,
                                        modifier = Modifier.size(18.dp).clickable { onEdit(withRoute(project, id) { r -> r.copy(sends = r.sends - send) }, label) })
                                }
                                SettingsCaption("${s.mixerSendLevel}  ${dbLabel(send.level)}")
                                var level by remember(send.level) { mutableFloatStateOf(send.level) }
                                StudioHorizontalSlider(level, 0f..1f, strip.color, { level = it }, { if (level != send.level) setSend(i, level) }, Modifier.fillMaxWidth())
                                SettingsCaption("${s.mixerSendPan}  ${panLabel(send.pan)}")
                                var sendPan by remember(send.pan) { mutableFloatStateOf(send.pan) }
                                StudioHorizontalSlider(sendPan, -1f..1f, strip.color, { sendPan = it }, { if (sendPan != send.pan) setSendPan(i, sendPan) }, Modifier.fillMaxWidth())
                            }
                        }
                    }

                    // 2b) automation summary: curves are edited on the timeline Automation tab
                    if (!isMaster) {
                        val isZhDlg = s.cancel == "取消"
                        SettingsPanel(
                            if (isZhDlg) "自动化" else "Automation", strip.color
                        ) {
                            val lanes = strip.route.lanes
                            if (lanes.isEmpty()) {
                                SettingsCaption(if (isZhDlg) "还没有自动化曲线；在编曲窗开启「包络模式」后直接在轨道片段上绘制（音量/声像/发送）" else "No automation yet; turn on Envelope mode in the arrangement and draw directly on the track clips")
                            } else {
                                lanes.forEach { lane ->
                                    val laneName = when (lane.parameter) {
                                        MixParameter.FADER -> if (isZhDlg) "音量" else "Volume"
                                        MixParameter.PAN -> if (isZhDlg) "声像" else "Pan"
                                        MixParameter.SEND -> (if (isZhDlg) "发送 → " else "Send → ") +
                                            (buses.firstOrNull { it.id == lane.sendBusId }?.name ?: "?")
                                    }
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(laneName, color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        MixPill(if (lane.enabled) (if (isZhDlg) "启用" else "On") else (if (isZhDlg) "停用" else "Off"), active = lane.enabled) {
                                            onEdit(withRoute(project, id) { r -> r.copy(lanes = r.lanes.map { l -> if (l == lane) l.copy(enabled = !l.enabled) else l }) }, label)
                                        }
                                        Icon(Icons.Default.Close, s.mixerRemove, tint = p.textMuted,
                                            modifier = Modifier.size(18.dp).clickable {
                                                onEdit(withRoute(project, id) { r -> r.copy(lanes = r.lanes.filterNot { it == lane }) }, label)
                                            })
                                    }
                                }
                            }
                        }
                    }

                    // 3) inserts
                    SettingsPanel(
                        s.mixerInserts, strip.color,
                        trailing = {
                            if (insertRoom(project, strip) > 0) {
                                MixMenu(s.mixerAddInsert, choices = builtinFx.map { pid ->
                                    val dev = DemoProjectFactory.createBuiltinFxDevice(strip.inserts.size, pid)
                                    dev.displayName to { onEdit(withInserts(project, strip, strip.inserts + dev), label) }
                                })
                            }
                        }
                    ) {
                        if (strip.inserts.isEmpty()) SettingsCaption(s.mixerEmptyList)
                        strip.inserts.forEachIndexed { i, dev ->
                            if (i > 0) SettingsItemDivider()
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(dev.displayName, color = if (dev.bypassed) p.textMuted else p.textPrimary, fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                MixPill(if (dev.bypassed) s.mixerEnable else s.mixerBypass, active = dev.bypassed) {
                                    onEdit(withInserts(project, strip, strip.inserts.mapIndexed { j, d -> if (j == i) d.copy(bypassed = !d.bypassed) else d }), label)
                                }
                                if (isBus) MixPill(s.mixerParams, active = paramsFor == dev.slotIndex) {
                                    paramsFor = if (paramsFor == dev.slotIndex) null else dev.slotIndex
                                }
                                if (i > 0) MixPill("↑") { onEdit(withInserts(project, strip, strip.inserts.toMutableList().apply { add(i - 1, removeAt(i)) }), label) }
                                Icon(Icons.Default.Close, s.mixerRemove, tint = p.textMuted,
                                    modifier = Modifier.size(18.dp).clickable { onEdit(withInserts(project, strip, strip.inserts.filterIndexed { j, _ -> j != i }), label) })
                            }
                            if (isBus && paramsFor == dev.slotIndex) {
                                dev.parameters.forEach { pm ->
                                    var pv by remember(dev.slotIndex, pm.id, pm.value) { mutableFloatStateOf(pm.value) }
                                    SettingsCaption(pm.name + if (pm.unit.isBlank()) "" else " · ${pm.unit}")
                                    StudioHorizontalSlider(pv, pm.minValue..pm.maxValue, strip.color, { v ->
                                        pv = v
                                        onBusParam(id, dev.slotIndex, pm.id, v)
                                    }, {
                                        if (pv != pm.value) onEdit(withBus(project, id) { b ->
                                            b.copy(devices = b.devices.map { d ->
                                                if (d.slotIndex == dev.slotIndex) d.copy(parameters = d.parameters.map { q -> if (q.id == pm.id) q.copy(value = pv) else q }) else d
                                            })
                                        }, label)
                                    }, Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }

                    // 4) sidechain: detectors that drive this channel, and (buses) compressors driven from others
                    if (!isMaster) {
                        SettingsPanel(s.mixerSectionSidechain, p.accentAmber) {
                            SettingsSubHeader(s.mixerSidechain)
                            if (strip.route.detectors.isEmpty()) SettingsCaption(s.mixerEmptyList)
                            strip.route.detectors.forEachIndexed { i, det ->
                                val target = buses.firstOrNull { it.id == det.busId }
                                if (i > 0) SettingsItemDivider()
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${target?.name ?: "?"} · ${target?.devices?.firstOrNull { it.slotIndex == det.slot }?.displayName ?: "?"}",
                                        color = p.textPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    MixPill(if (det.preFader) s.mixerPre else s.mixerPost) { toggleDetector(i) }
                                    Icon(Icons.Default.Close, s.mixerRemove, tint = p.textMuted,
                                        modifier = Modifier.size(18.dp).clickable { onEdit(withRoute(project, id) { r -> r.copy(detectors = r.detectors - det) }, label) })
                                }
                                SettingsCaption("${s.mixerSendLevel}  ${dbLabel(det.gain)}")
                                var detGain by remember(det.gain) { mutableFloatStateOf(det.gain) }
                                StudioHorizontalSlider(detGain, 0f..4f, strip.color, { detGain = it },
                                    { if (detGain != det.gain) setDetector(i, detGain) }, Modifier.fillMaxWidth())
                            }
                            MixMenu(s.mixerAddDetector, choices = buses
                                .flatMap { b -> b.devices.filter { it.backend == DeviceBackend.BUILTIN_FX && it.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID }.map { b to it } }
                                .filter { (b, d) -> b.id != id && strip.route.detectors.none { it.busId == b.id && it.slot == d.slotIndex } }
                                .map { (b, d) ->
                                    val add = DetectorSend(b.id, d.slotIndex)
                                    "${b.name} · ${d.displayName}" to {
                                        if (routeIsValid(project, id) { r -> r.copy(detectors = r.detectors + add) }) onEdit(withRoute(project, id) { r -> r.copy(detectors = r.detectors + add) }, label)
                                    }
                                })
                            if (isBus) {
                                SettingsItemDivider()
                                SettingsSubHeader(s.mixerSidechainDrives)
                                val allChannels = project.tracks.map { Triple(it.trackUid, it.name, it.mixRoute) } +
                                    project.mixBuses.map { Triple(it.id, it.name, it.route) }
                                val busComps = strip.inserts.filter { it.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID }
                                if (busComps.isEmpty()) SettingsCaption(s.mixerNoChannels)
                                busComps.forEach { comp ->
                                    val slot = comp.slotIndex
                                    var listening by remember(slot) { mutableStateOf(false) }
                                    var gr by remember(slot) { mutableFloatStateOf(0f) }
                                    val history = remember(slot) { mutableStateListOf<Float>() }
                                    LaunchedEffect(slot) {
                                        while (true) {
                                            val next = pollGainReduction(id, slot) ?: 0f
                                            gr = next
                                            history.add(next)
                                            while (history.size > 60) history.removeAt(0)
                                            delay(60)
                                        }
                                    }
                                    val threshold = comp.parameters.firstOrNull { it.id == 0 }?.value ?: -14f
                                    val ratio = comp.parameters.firstOrNull { it.id == 1 }?.value ?: 4f
                                    val makeup = comp.parameters.firstOrNull { it.id == 4 }?.value ?: 0f
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(comp.displayName, color = p.textPrimary, fontSize = 11.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                        Text("%.1f dB".format(gr), color = if (gr < -0.15f) p.accentAmber else p.textMuted,
                                            fontFamily = FontFamily.Monospace, fontSize = 9.sp, modifier = Modifier.width(52.dp), textAlign = TextAlign.End)
                                        MixPill(s.mixerListen, active = listening) {
                                            listening = !listening
                                            onDetectorListen(id, slot, listening)
                                        }
                                    }
                                    Box(Modifier.fillMaxWidth().height(6.dp).clip(StudioRoundedShape(3.dp)).background(p.bgDeepest)) {
                                        Box(Modifier.fillMaxHeight().fillMaxWidth((-gr / 24f).coerceIn(0f, 1f)).background(p.accentAmber))
                                    }
                                    SettingsCaption(s.mixerScListenHint)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            SettingsCaption(s.mixerScCurve)
                                            ScTransferCurve(threshold, ratio, makeup, Modifier.fillMaxWidth().height(72.dp))
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            SettingsCaption(s.mixerScHistory)
                                            ScGrHistory(history, Modifier.fillMaxWidth().height(72.dp))
                                        }
                                    }
                                    allChannels.filter { (_, _, r) -> r.detectors.any { it.busId == id && it.slot == slot } }
                                        .forEach { (srcId, srcName, route) ->
                                            val det = route.detectors.first { it.busId == id && it.slot == slot }
                                            Column(
                                                Modifier.fillMaxWidth().clip(StudioRoundedShape(9.dp))
                                                    .background(p.bgPanel.copy(alpha = 0.55f)).padding(7.dp),
                                                verticalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Text(srcName, color = p.textPrimary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                    MixPill(if (det.preFader) s.mixerPre else s.mixerPost) {
                                                        onEdit(withRoute(project, srcId) { r ->
                                                            r.copy(detectors = r.detectors.map { d -> if (d.busId == id && d.slot == slot) d.copy(preFader = !d.preFader) else d })
                                                        }, label)
                                                    }
                                                    Icon(Icons.Default.Close, s.mixerRemove, tint = p.textMuted, modifier = Modifier.size(18.dp).clickable {
                                                        onEdit(withRoute(project, srcId) { r -> r.copy(detectors = r.detectors.filterNot { it.busId == id && it.slot == slot }) }, label)
                                                    })
                                                }
                                                SettingsCaption("${s.mixerSendLevel}  ${dbLabel(det.gain)}")
                                                var gain by remember(det.gain) { mutableFloatStateOf(det.gain) }
                                                StudioHorizontalSlider(gain, 0f..4f, strip.color, { gain = it }, {
                                                    if (gain != det.gain) onEdit(withRoute(project, srcId) { r ->
                                                        r.copy(detectors = r.detectors.map { d -> if (d.busId == id && d.slot == slot) d.copy(gain = gain) else d })
                                                    }, label)
                                                }, Modifier.fillMaxWidth())
                                            }
                                        }
                                    MixMenu(s.mixerAddDetector, choices = allChannels
                                        .filter { (srcId, _, r) -> srcId != id && r.detectors.none { it.busId == id && it.slot == slot } && routeIsValid(project, srcId) { r -> r.copy(detectors = r.detectors + DetectorSend(id, slot)) } }
                                        .map { (srcId, srcName, _) -> srcName to {
                                            onEdit(withRoute(project, srcId) { r -> r.copy(detectors = r.detectors + DetectorSend(id, slot)) }, label)
                                        } })
                                }
                            }
                        }
                    }

                    // 5) fixed instruments and plugins (read only here)
                    if (strip.kind == StripKind.TRACK) {
                        val fixed = project.tracks.firstOrNull { it.trackUid == id }?.devices.orEmpty().filter { it.backend != DeviceBackend.BUILTIN_FX }
                        if (fixed.isNotEmpty()) {
                            SettingsPanel(s.mixerFixedDevices, p.textSecondary) {
                                fixed.forEachIndexed { i, dev ->
                                    if (i > 0) SettingsItemDivider()
                                    Text(dev.displayName, color = p.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // 6) danger zone: remove the bus
                    if (isBus) {
                        SettingsPanel(s.mixerSectionDanger, p.accentArm) {
                            MixPill(s.mixerRemoveBus) {
                                onEdit(project.copy(
                                    mixBuses = buses.filterNot { it.id == id }.map { it.copy(route = MixerRouting.withoutTarget(it.route, id)) },
                                    tracks = project.tracks.map { it.copy(mixRoute = MixerRouting.withoutTarget(it.mixRoute, id)) }
                                ), "Remove ${strip.name}")
                                onDismiss()
                            }
                        }
                    }
                }

                // Fade the clipped edge so a half-visible panel reads as "more below" instead of broken.
                if (bodyScroll.value < bodyScroll.maxValue) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(26.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, p.bgElevated)))
                    )
                }
            }

            // ---- footer ----
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                MixPill(s.mixerDone, active = true) { close() }
            }
        }
    }
}

@Composable
internal fun MixerPanel(
    project: DawProjectModel,
    pollMeters: () -> FloatArray,
    previewGain: (String?, Float) -> Unit,
    previewPan: (String?, Float) -> Unit,
    previewSend: (String, String, Float, Float) -> Unit,
    onEdit: (DawProjectModel, String) -> Unit,
    onBusParam: (String, Int, Int, Float) -> Unit = { _, _, _, _ -> },
    pollGainReduction: (String, Int) -> Float? = { _, _ -> null },
    onDetectorListen: (String, Int, Boolean) -> Unit = { _, _, _ -> },
    /** Hoisted so the workspace can mirror the mixer selection (e.g. into the device rack). */
    selectedStripId: String? = null,
    onSelectStrip: (String?) -> Unit = {},
    /** Reports each strip's root-space bounds so a library drag can be dropped on a channel. */
    onStripHit: (MixerStripHit) -> Unit = {},
    /** Strip that shows the drop highlight while a library item hovers it. */
    dropStripId: String? = null,
    modifier: Modifier = Modifier,
    headerActions: @Composable RowScope.() -> Unit = {}
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val meters = remember { mutableStateOf(FloatArray(0)) }
    val latestPoll by rememberUpdatedState(pollMeters)
    val panelActive = LocalDockPanelActive.current
    LaunchedEffect(panelActive) {
        while (panelActive) { meters.value = latestPoll(); delay(40) }
        meters.value = FloatArray(0)
    }
    var settingsFor by remember { mutableStateOf<String?>(null) }
    var compactBusMenuOpen by remember { mutableStateOf(false) }
    val isZh = s.cancel == "取消"

    // Native meter slots follow the same topological order the engine compiled from this snapshot.
    val ordered = remember(project.mixBuses, project.tracks) {
        MixerRouting.orderedBuses(project.mixBuses, project.tracks.map { it.mixRoute }).orEmpty()
    }
    val busIndex = remember(ordered) { ordered.mapIndexed { i, b -> b.id to i }.toMap() }
    val tracks = project.tracks.filterNot { it.isGroupTrack }
    val strips = tracks.map { t ->
        val color = Color(t.colorHex.toInt())
        val icon = when {
            t.isGroupTrack -> Icons.Default.FolderCopy
            t.isAudioTrack -> Icons.Default.GraphicEq
            t.isVocalTrack -> Icons.Default.RecordVoiceOver
            else -> Icons.Default.Piano
        }
        val tint = when {
            t.isGroupTrack -> color
            t.isAudioTrack -> p.accentSecondary
            t.isVocalTrack -> p.accentPrimary
            else -> p.textSecondary
        }
        val tag = when {
            t.isVocalTrack -> s.mixerTagVocal
            t.isAudioTrack -> s.mixerTagAudio
            else -> s.mixerTagMidi
        }
        Strip(t.trackUid, t.name, color, StripKind.TRACK, t.mixRoute, t.volume, t.pan, t.muted, t.solo,
            t.devices.filter { it.backend == DeviceBackend.BUILTIN_FX }.sortedBy { it.slotIndex }, t.index, icon, tint, tag)
    } + project.mixBuses.map { b ->
        val group = b.kind == MixBusKind.GROUP
        val color = if (group) Color(b.colorHex.toInt()) else p.accentAmber
        Strip(b.id, b.name, color, if (group) StripKind.GROUP else StripKind.RETURN, b.route, b.volume, b.pan, b.muted, b.solo,
            b.devices.sortedBy { it.slotIndex }, project.tracks.size + busIndex.getOrElse(b.id) { 0 },
            if (group) Icons.Default.FolderCopy else Icons.Default.Tune, color, if (group) s.mixerKindGroup else s.mixerKindReturn)
    }
    val master = Strip("master", s.mixerMaster, p.accentPrimary, StripKind.MASTER, MixRoute(), project.masterVolume, 0f, false, false,
        project.masterInserts.sortedBy { it.slotIndex }, project.tracks.size + project.mixBuses.size,
        Icons.Default.GraphicEq, p.accentPrimary, s.mixerKindMaster)
    val defaultGroupColors = listOf(0xFFA296D4L, 0xFF5FA8D3L, 0xFF6BC9A3L, 0xFFE5A461L, 0xFFD97C98L, 0xFF7D9ADBL)
    fun addBus(kind: MixBusKind) {
        val base = if (kind == MixBusKind.GROUP) s.mixerKindGroup else s.mixerKindReturn
        val existingCount = project.mixBuses.count { it.kind == kind }
        val bus = MixBus(
            id = UUID.randomUUID().toString(),
            name = "$base ${existingCount + 1}",
            kind = kind,
            colorHex = if (kind == MixBusKind.GROUP) defaultGroupColors[existingCount % defaultGroupColors.size] else 0xFFD9A05BL,
            collapsed = false
        )
        onEdit(project.copy(mixBuses = project.mixBuses + bus), "Add $base")
        onSelectStrip(bus.id)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Transparent)) {
        val availW = maxWidth
        val isCompactHeader = availW < 540.dp
        val isTinyHeader = availW < 340.dp
        val hasAnySolo = project.tracks.any { it.solo } || project.mixBuses.any { it.solo }
        val channelBadgeLabel = if (isZh) "${strips.size} 轨" else "${strips.size} CH"
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.72f).coerceIn(0.32f, 0.90f)))
                    .padding(
                        horizontal = uiSpacing(if (isCompactHeader) StudioTokens.SpaceXs else StudioTokens.SpaceSm),
                        vertical = uiSpacing(StudioTokens.SpaceXs)
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(uiSpacing(if (isCompactHeader) StudioTokens.SpaceXs else StudioTokens.SpaceSm))
            ) {
                // High-priority left channel count badge
                Box(
                    modifier = Modifier
                        .height(uiButton(24.dp))
                        .clip(StudioRoundedShape(12.dp))
                        .background(p.bgSurface.copy(alpha = 0.65f))
                        .padding(horizontal = uiSpacing(if (isTinyHeader) 6.dp else 8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isTinyHeader) "${strips.size}" else channelBadgeLabel,
                        color = p.textMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = MixerCompactTextStyle,
                        maxLines = 1
                    )
                }
                if (!isCompactHeader) {
                    MixPill(s.mixerAddGroup) { addBus(MixBusKind.GROUP) }
                    MixPill(s.mixerAddReturn) { addBus(MixBusKind.RETURN) }
                } else {
                    Box {
                        val pillShape = StudioRoundedShape(13.dp)
                        Row(
                            modifier = Modifier
                                .height(uiButton(26.dp))
                                .clip(pillShape)
                                .background(
                                    if (compactBusMenuOpen) p.accentPrimary.copy(alpha = 0.22f)
                                    else p.bgSurface.copy(alpha = 0.85f)
                                )
                                .glassBorder(pillShape)
                                .clickable { compactBusMenuOpen = true }
                                .padding(horizontal = uiSpacing(if (isTinyHeader) 6.dp else 8.dp)),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = if (isTinyHeader) Icons.Default.MoreHoriz else Icons.Default.Add,
                                contentDescription = if (isZh) "添加总线" else "Add Bus",
                                tint = if (compactBusMenuOpen) p.accentPrimary else p.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                            if (!isTinyHeader) {
                                Text(
                                    text = if (isZh) "总线" else "Bus",
                                    color = if (compactBusMenuOpen) p.textPrimary else p.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    style = MixerCompactTextStyle,
                                    maxLines = 1
                                )
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = if (compactBusMenuOpen) p.accentPrimary else p.textMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        StudioDropdownMenu(
                            expanded = compactBusMenuOpen,
                            onDismissRequest = { compactBusMenuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.mixerAddGroup,
                                        color = p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = MixerCompactTextStyle,
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.FolderCopy, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp))
                                },
                                onClick = { compactBusMenuOpen = false; addBus(MixBusKind.GROUP) }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        s.mixerAddReturn,
                                        color = p.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        style = MixerCompactTextStyle,
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Tune, null, tint = p.accentAmber, modifier = Modifier.size(16.dp))
                                },
                                onClick = { compactBusMenuOpen = false; addBus(MixBusKind.RETURN) }
                            )
                            if (hasAnySolo && availW < 400.dp) {
                                HorizontalDivider(color = p.borderHairline)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            s.mixerClearSolo,
                                            color = p.accentPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MixerCompactTextStyle,
                                            maxLines = 1
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.ClearAll, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        compactBusMenuOpen = false
                                        onEdit(
                                            project.copy(
                                                tracks = project.tracks.map { it.copy(solo = false) },
                                                mixBuses = project.mixBuses.map { it.copy(solo = false) }
                                            ),
                                            "Clear solo"
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                headerActions()
                if (hasAnySolo && availW >= 400.dp) {
                    MixPill(s.mixerClearSolo, active = true) {
                        onEdit(project.copy(tracks = project.tracks.map { it.copy(solo = false) }, mixBuses = project.mixBuses.map { it.copy(solo = false) }), "Clear solo")
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(StudioTokens.BorderHairline).background(p.borderHairline))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val stripHeight = (maxHeight - 4.dp).coerceAtLeast(236.dp)
            Row(Modifier.fillMaxSize()) {
                if (strips.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Text(s.mixerNoChannels, color = p.textMuted, fontSize = 12.sp)
                    }
                } else {
                    LazyRow(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = uiSpacing(StudioTokens.SpaceSm)),
                        horizontalArrangement = Arrangement.spacedBy(uiSpacing(StudioTokens.SpaceXs))
                    ) {
                        items(strips, key = { it.id }) { strip ->
                            ChannelStrip(project, strip, meters, stripHeight, selectedStripId == strip.id, previewGain, previewPan, previewSend, onEdit,
                                onBusParam, pollGainReduction, onDetectorListen,
                                dropHighlighted = dropStripId == strip.id,
                                onBounds = { rect -> onStripHit(MixerStripHit(strip.id, strip.kind == StripKind.TRACK, strip.meter, rect)) },
                                onSelect = { onSelectStrip(if (selectedStripId == strip.id) null else strip.id) },
                                onOpenSettings = { settingsFor = strip.id })
                        }
                    }
                }
                Spacer(Modifier.width(uiSpacing(StudioTokens.SpaceXs)))
                ChannelStrip(project, master, meters, stripHeight, selectedStripId == master.id, previewGain, previewPan, previewSend, onEdit,
                    onBusParam, pollGainReduction, onDetectorListen,
                    dropHighlighted = dropStripId == master.id,
                    onBounds = { rect -> onStripHit(MixerStripHit(master.id, false, -1, rect)) },
                    onSelect = { onSelectStrip(if (selectedStripId == master.id) null else master.id) },
                    onOpenSettings = { settingsFor = master.id })
                Spacer(Modifier.width(uiSpacing(StudioTokens.SpaceSm)))
            }
            }
        }
    }
    settingsFor?.let { id ->
        (strips + master).firstOrNull { it.id == id }?.let {
            ChannelSettingsDialog(project, it, { settingsFor = null }, onEdit, onBusParam, pollGainReduction, onDetectorListen)
        }
    }
}
