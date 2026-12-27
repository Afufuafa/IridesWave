package com.irideswave.app.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.*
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import com.irideswave.app.ui.i18n.LocalStrings
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.computeContrastingOnAccent
import com.irideswave.app.ui.theme.roundedShape
import com.irideswave.app.ui.theme.scaledRadius
import com.irideswave.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

val STUDIO_COLOR_SWATCHES = TrackColorPalette.MORANDI.swatches

private data class DragClipEntry(
    val sourceTrackIndex: Int,
    val sourceTrackType: TrackType,
    val clip: MidiClipModel
)

private data class DraggingClipsState(
    val anchorTrackIndex: Int,
    val anchorClipId: String,
    val entries: List<DragClipEntry>,
    val grabOffsetXPx: Float,
    val grabOffsetYPx: Float,
    val deltaX: Float,
    val deltaY: Float,
    val totalDragDist: Float,
    val deltaBeats: Double,
    val deltaTracks: Int
)

private data class FixedClipMenuState(
    val trackIndex: Int,
    val clipId: String,
    val anchorViewportXPx: Float,
    val anchorViewportYPx: Float
)

private data class FixedLoopMenuState(
    val barIdx: Int,
    val anchorViewportXPx: Float
)

private data class FixedEmptyLaneMenuState(
    val trackIndex: Int,
    val beat: Double,
    val anchorViewportXPx: Float,
    val anchorViewportYPx: Float
)

private enum class LoopDragMode {
    NONE,
    LEFT_EDGE,
    RIGHT_EDGE,
    MOVE_BODY
}

/**
 * ReveriePaint-styled Infinite-Timeline Desktop Arrangement View:
 *  - Circular dot multi-select checkbox perfectly inline-aligned with Track Name!
 *  - Instant 0ms clip selection on touch-down (zero double-tap timeout lag!)
 *  - Rock-solid Left & Right Clip Edge Resizing (eager gesture capture locks horizontalScroll!)
 *  - Resource Browser Drop Target highlight per track row!
 *  - Excel-like auto-expanding infinite bars, mutually exclusive clips, track reorder, multi-clip sync drag.
 */
@Composable
fun ArrangementView(
    project: DawProjectModel,
    playheadBeat: Double = 0.0,
    playheadBeatProvider: () -> Double = { playheadBeat },
    scrollToBeatEvent: Pair<Long, Double>? = null,
    isPlaying: Boolean = false,
    playheadFollowMode: PlayheadFollowMode = PlayheadFollowMode.PAGE_TURN,
    smoothReturnAndLoopScrollAnimation: Boolean = true,
    trackMeters: List<TrackPeakStereo> = emptyList(),
    trackMetersProvider: () -> List<TrackPeakStereo> = { trackMeters },
    recordingPreviews: List<ActiveRecordingPreview> = emptyList(),
    vocalClipRenderProgress: Map<Pair<Int, String>, Float> = emptyMap(),
    clipLoadingProgress: Map<Pair<Int, String>, Float> = emptyMap(),
    missingAudioClipKeys: Set<Pair<Int, String>> = emptySet(),
    onClearAllBrokenClips: () -> Unit = {},
    trackHeightMode: TrackHeightMode,
    trackHeightDp: Float = trackHeightMode.rowDp.toFloat(),
    layout: WorkspaceLayoutConfig,
    clipGridSnap: ClipGridSnap,
    clipSnapEnabled: Boolean,
    snapSensitivity: Float,
    clipDoubleTapAction: ClipDoubleTapAction,
    trackDoubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    selectedTrackIndex: Int,
    selectedClipId: String?,
    checkedTrackIndices: Set<Int>,
    checkedClipKeys: Set<Pair<Int, String>>,
    resourceDropTrackIndex: Int?,
    resourceHeaderInsertTrackIndex: Int? = null,
    isDropEmptyCreateTrack: Boolean = false,
    externalDragRootPos: Offset? = null,
    onHeaderRightXInRoot: (Float) -> Unit = {},
    onTrackRowBoundsInRoot: (trackIndex: Int, bounds: Rect) -> Unit,
    onToggleTrackChecked: (Int) -> Unit,
    onSetTrackCheckedBatch: (Set<Int>, Boolean) -> Unit = { _, _ -> },
    onToggleClipChecked: (Int, String) -> Unit,
    onSetClipCheckedBatch: (Set<Pair<Int, String>>, Boolean) -> Unit = { _, _ -> },
    isMultiTouchSuppressed: () -> Boolean = { false },
    onClearSelections: () -> Unit,
    onChangeClipGridSnap: (ClipGridSnap) -> Unit,
    onToggleClipSnap: (Boolean) -> Unit,
    onResizeTrackHeaderDp: (Float) -> Unit,
    onToggleTrackHeaderCollapsed: () -> Unit = {},
    onChangeTrackHeightDp: (Float) -> Unit = {},
    onSelectTrack: (Int) -> Unit,
    onSelectClip: (trackIndex: Int, clipId: String) -> Unit,
    onOpenPianoRoll: (trackIndex: Int, clipId: String) -> Unit,
    onCreateClipAt: (trackIndex: Int, startBeat: Double) -> Unit,
    onDuplicateClips: (Set<Pair<Int, String>>) -> Unit,
    onSplitClipsAtPlayhead: (Set<Pair<Int, String>>) -> Unit = {},
    onDeleteClips: (Set<Pair<Int, String>>) -> Unit,
    onToggleClipsMuted: (Set<Pair<Int, String>>) -> Unit,
    onMergeClips: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToMidi: (Set<Pair<Int, String>>) -> Unit = {},
    onProcessAudioClips: (Set<Pair<Int, String>>) -> Unit = {},
    onRenderMidiClipsToAudio: (Set<Pair<Int, String>>) -> Unit = {},
    clipNotePreviewColorMode: ClipNotePreviewColorMode = ClipNotePreviewColorMode.FOLLOW_CLIP,
    onConvertMidiClipsToVocal: (Set<Pair<Int, String>>) -> Unit = {},
    onConvertAudioClipsToVocal: (Set<Pair<Int, String>>) -> Unit = {},
    onExportVocalClipsToMidi: (Set<Pair<Int, String>>) -> Unit = {},
    onExportVocalClipsToAudio: (Set<Pair<Int, String>>) -> Unit = {},
    onChangeClipsColor: (Set<Pair<Int, String>>, Long) -> Unit,
    onRequestRenameClip: (trackIndex: Int, clipId: String) -> Unit,
    onChangeClipLength: (trackIndex: Int, clipId: String, newLengthBeats: Double) -> Unit,
    onResizeClipBounds: (trackIndex: Int, clipId: String, newStartBeat: Double, newLengthBeats: Double, commit: Boolean) -> Unit,
    onChangeClipFades: (trackIndex: Int, clipId: String, fadeInBeats: Double, fadeOutBeats: Double, commit: Boolean) -> Unit = { _, _, _, _, _ -> },
    onMoveClipsBatch: (keys: Set<Pair<Int, String>>, deltaBeats: Double, deltaTracks: Int) -> Unit,
    onReorderTrack: (fromIndex: Int, toIndex: Int) -> Unit,
    onReorderTracksBatch: (movingIndices: Set<Int>, targetIndex: Int) -> Unit = { _, _ -> },
    onAssignTrackGroup: (trackIndex: Int, groupUid: String?) -> Unit,
    onAssignTracksGroupBatch: (trackIndices: Set<Int>, groupUid: String?) -> Unit = { _, _ -> },
    onToggleGroupCollapsed: (trackIndex: Int) -> Unit,
    onLoopDragStart: () -> Unit,
    onLoopRangeChange: (startBeat: Double, endBeat: Double) -> Unit,
    onAddTrack: (TrackType) -> Unit,
    onImportAudioToTrack: (trackIndex: Int) -> Unit,
    onDuplicateTrack: (Int) -> Unit,
    onDeleteTrack: (Int) -> Unit,
    onDeleteTracksBatch: (Set<Int>) -> Unit = {},
    onRequestRenameTrack: (Int) -> Unit,
    onChangeTrackColor: (Int, Long) -> Unit,
    onChangeTracksColorBatch: (Set<Int>, Long) -> Unit = { _, _ -> },
    onExportTrack: (Int) -> Unit,
    onExportTrackMidi: (Int) -> Unit = {},
    onExportTracksBatch: (Set<Int>) -> Unit = {},
    onToggleMuteTracksBatch: (Set<Int>) -> Unit = {},
    onResetTrackMixer: (Int) -> Unit,
    onSeekBeat: (Double) -> Unit,
    onMixerDragStart: () -> Unit,
    onTrackVolumeChange: (Int, Float) -> Unit,
    onTrackPanChange: (Int, Float) -> Unit,
    onToggleMute: (Int) -> Unit,
    onToggleSolo: (Int) -> Unit,
    onToggleArm: (Int) -> Unit,
    showLyricsOnMidiClips: Boolean = true,
    hasClipClipboard: Boolean = false,
    toolbarTrailing: @Composable () -> Unit = {},
    onCutClips: (Set<Pair<Int, String>>) -> Unit = {},
    onCopyClips: (Set<Pair<Int, String>>) -> Unit = {},
    onPasteClipsAt: (trackIndex: Int, beat: Double) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    /** Arrangement envelope mode: commit channel automation lanes of one track. */
    onChangeTrackLanes: (trackIndex: Int, lanes: List<MixLane>) -> Unit = { _, _ -> },
    /** Arrangement envelope mode: commit clip envelopes of one clip. */
    onChangeClipEnvelopes: (trackIndex: Int, clipId: String, envelopes: List<ClipEnvelopeLane>) -> Unit = { _, _, _ -> },
    /** Arrangement envelope mode: commit a track's device-parameter automation lanes (absolute beats). */
    onChangeDeviceLanes: (trackIndex: Int, lanes: List<DeviceParamLane>) -> Unit = { _, _ -> },
    selectedGroupBusId: String? = null,
    onSelectGroupBus: (busId: String) -> Unit = {},
    onToggleGroupBusMute: (busId: String) -> Unit = {},
    onToggleGroupBusSolo: (busId: String) -> Unit = {},
    onChangeGroupBusVolume: (busId: String, volume: Float, commit: Boolean) -> Unit = { _, _, _ -> },
    onChangeGroupBusPan: (busId: String, pan: Float, commit: Boolean) -> Unit = { _, _, _ -> },
    onRenameGroupBus: (busId: String, name: String) -> Unit = { _, _ -> },
    onChangeGroupBusColor: (busId: String, colorHex: Long) -> Unit = { _, _ -> },
    onDeleteGroupBus: (busId: String) -> Unit = {},
    onToggleGroupBusCollapsed: (busId: String) -> Unit = {}
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val view = LocalView.current
    val horizontalScroll = rememberScrollState()
    var timelineViewportWidthPx by remember { mutableIntStateOf(0) }

    var beatWidthDp by remember { mutableFloatStateOf(40f) }
    // Arrangement "包络模式": draw fader/pan/send or clip envelopes directly on the track clips.
    var arrEnvUi by remember { mutableStateOf(ArrEnvelopeUi()) }
    // Per-track automation targets: when the selected track changes, the parameter bar shows that
    // track's stored target (each track keeps its own parameter choice).
    LaunchedEffect(selectedTrackIndex) {
        arrEnvUi = arrEnvUi.selecting(selectedTrackIndex)
    }

    val beatsPerBar = project.beatsPerBar
    val beatStep = (4.0 / project.timeSigDenominator.coerceIn(2, 16)).coerceAtLeast(0.25)

    val contentMaxBeat = remember(project.tracks, project.loopEndBeat) {
        val clipEnd = project.tracks.flatMap { it.clips }.maxOfOrNull { it.endBeat } ?: 0.0
        maxOf(clipEnd, project.loopEndBeat)
    }
    var extraBars by remember { mutableIntStateOf(16) }
    val minBarsFromContent = ceil(contentMaxBeat / beatsPerBar).toInt() + 12
    val beatPxEst = with(density) { beatWidthDp.dp.toPx() }.coerceAtLeast(1f)
    // Keep total horizontal timeline width <= 48,000 px so Compose Constraints never overflow 16-bit/infinity limit
    val maxSafeBars = ((48_000f / beatPxEst) / beatsPerBar.toFloat()).toInt().coerceAtLeast(24)
    val visibleBars = max(extraBars, max(project.totalBars, minBarsFromContent)).coerceIn(24, maxSafeBars)

    LaunchedEffect(horizontalScroll.value, horizontalScroll.maxValue, visibleBars, maxSafeBars) {
        if (horizontalScroll.maxValue > 0 && horizontalScroll.value >= horizontalScroll.maxValue - 260) {
            extraBars = (visibleBars + 16).coerceAtMost(maxSafeBars)
        }
    }

    val totalBeats = visibleBars * beatsPerBar
    // Clamp in DP, not raw pixels: Compose packs width/height into one Int, so the max representable
    // side shrinks as the other grows. A fixed DP cap multiplied by a high density (e.g. 2.75x tablet)
    // could still exceed ~65535px and throw "Can't represent a width of 123200 ...".
    val maxSafeTimelineWidthDp = (44_000f / density.density.coerceAtLeast(1f)).coerceAtLeast(320f)
    val timelineWidthDp = (totalBeats * beatWidthDp).toFloat().coerceAtMost(maxSafeTimelineWidthDp).dp
    val rulerHeight = 32.dp
    val clampedTrackHeightDp = trackHeightDp.coerceIn(24f, 150f)
    val rowHeight = clampedTrackHeightDp.dp
    val isMicroRow = clampedTrackHeightDp <= 38f
    val isHeaderCollapsed = layout.trackHeaderCollapsed
    val beatPx = with(density) { beatWidthDp.dp.toPx() }
    val rowPx = with(density) { rowHeight.toPx() }

    val selectedTrack = project.tracks.getOrNull(selectedTrackIndex)
    val selectedClip = selectedTrack?.clips?.firstOrNull { it.id == selectedClipId }
    val checkedClipEntries = remember(project.tracks, checkedClipKeys) {
        checkedClipKeys.mapNotNull { (ti, cid) ->
            val t = project.tracks.getOrNull(ti)
            val c = t?.clips?.firstOrNull { it.id == cid }
            if (t != null && c != null) t to c else null
        }
    }
    val hasCheckedAudioClips = checkedClipEntries.any { (t, c) -> t.isAudioTrack || c.isAudioClip }
    val hasCheckedMidiClips = checkedClipEntries.any { (t, c) -> t.isMidiTrack && !c.isAudioClip }
    val hasCheckedVocalClips = checkedClipEntries.any { (t, c) -> t.isVocalTrack && !c.isAudioClip }
    val hasCheckedNoteClips = hasCheckedMidiClips || hasCheckedVocalClips

    val regularTracks = remember(project.tracks) { project.tracks.filterNot { it.isGroupTrack } }
    val groupBuses = remember(project.mixBuses) { project.mixBuses.filter { it.kind == MixBusKind.GROUP } }
    val groupBusIds = remember(groupBuses) { groupBuses.map { it.id }.toSet() }
    val groupTracks = remember(groupBuses) {
        groupBuses.mapIndexed { busIdx, bus ->
            TrackModel(
                index = -(busIdx + 1),
                name = bus.name,
                colorHex = bus.colorHex,
                trackUid = bus.id,
                trackType = TrackType.GROUP,
                groupId = null,
                groupCollapsed = bus.collapsed,
                volume = bus.volume,
                pan = bus.pan,
                muted = bus.muted,
                solo = bus.solo,
                armed = false,
                devices = bus.devices,
                mixRoute = bus.route
            )
        }
    }
    val groupByUid = remember(groupTracks) { groupTracks.associateBy { it.trackUid } }
    val collapsedGroupUids = remember(groupBuses) {
        groupBuses.filter { it.collapsed }.map { it.id }.toSet()
    }
    val memberTracksByGroupUid = remember(regularTracks, groupBusIds) {
        val map = LinkedHashMap<String, MutableList<TrackModel>>()
        for (t in regularTracks) {
            val gid = t.mixRoute.output?.takeIf { it in groupBusIds }
                ?: t.groupId?.takeIf { it in groupBusIds }
            if (gid != null) {
                map.getOrPut(gid) { mutableListOf() }.add(t)
            }
        }
        map
    }
    val memberCountByGroupUid = remember(memberTracksByGroupUid) {
        memberTracksByGroupUid.mapValues { it.value.size }
    }
    val visibleTracks = remember(regularTracks, groupTracks, groupBusIds, collapsedGroupUids, memberTracksByGroupUid) {
        val placedGroups = HashSet<String>()
        val result = ArrayList<TrackModel>(regularTracks.size + groupTracks.size)
        for (t in regularTracks) {
            val gid = t.mixRoute.output?.takeIf { it in groupBusIds }
                ?: t.groupId?.takeIf { it in groupBusIds }
            if (gid == null) {
                result.add(t)
            } else if (placedGroups.add(gid)) {
                groupByUid[gid]?.let { result.add(it) }
                if (gid !in collapsedGroupUids) {
                    memberTracksByGroupUid[gid]?.forEach { member ->
                        result.add(member)
                    }
                }
            }
        }
        for (proxy in groupTracks) {
            if (proxy.trackUid !in placedGroups) {
                result.add(proxy)
            }
        }
        result
    }
    var renameGroupBusTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var addTrackMenuOpen by remember { mutableStateOf(false) }

    var draggingClips by remember { mutableStateOf<DraggingClipsState?>(null) }
    var isResizingClip by remember { mutableStateOf(false) }
    var fixedClipMenu by remember { mutableStateOf<FixedClipMenuState?>(null) }
    var fixedLoopMenu by remember { mutableStateOf<FixedLoopMenuState?>(null) }
    var fixedEmptyLaneMenu by remember { mutableStateOf<FixedEmptyLaneMenuState?>(null) }
    val contextMenuClipKey = fixedClipMenu?.let { it.trackIndex to it.clipId }

    var draggingTrackFrom by remember { mutableStateOf<Int?>(null) }
    var draggingTrackOffsetY by remember { mutableFloatStateOf(0f) }
    var draggingTrackTarget by remember { mutableStateOf<Int?>(null) }
    var tracksViewportBounds by remember { mutableStateOf<Rect?>(null) }
    val listStateHeaders = rememberLazyListState()
    val listStateLanes = rememberLazyListState()
    // Vertical swipe multi-select state over track checkboxes (double-tap + hold & slide)
    var trackSwipeSelecting by remember { mutableStateOf(false) }
    var trackSwipeTargetState by remember { mutableStateOf(true) }
    var trackSwipeAnchorVisIdx by remember { mutableStateOf<Int?>(null) }
    var trackSwipeBaselineChecked by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var trackSwipeDyPx by remember { mutableFloatStateOf(0f) }
    // Empty-lane long-press marquee selection box for clips (matching PianoRollEditor)
    var clipMarqueeOrigin by remember { mutableStateOf<Offset?>(null) }
    var clipMarqueeRect by remember { mutableStateOf<Rect?>(null) }
    var clipMarqueeBaseline by remember { mutableStateOf<Set<Pair<Int, String>>>(emptySet()) }
    val canUserScrollTracks = draggingClips == null && draggingTrackFrom == null && !isResizingClip && !trackSwipeSelecting && clipMarqueeRect == null
    // Keep track scroll position as exact pixel offset derived from LazyListState
    val lazyScrollY by remember(rowPx) {
        derivedStateOf {
            (listStateLanes.firstVisibleItemIndex * rowPx + listStateLanes.firstVisibleItemScrollOffset).coerceAtLeast(0f)
        }
    }
    var syncingLazyLists by remember { mutableStateOf(false) }
    LaunchedEffect(listStateLanes.firstVisibleItemIndex, listStateLanes.firstVisibleItemScrollOffset) {
        if (syncingLazyLists) return@LaunchedEffect
        syncingLazyLists = true
        try {
            val idx = listStateLanes.firstVisibleItemIndex
            val off = listStateLanes.firstVisibleItemScrollOffset
            if (listStateHeaders.firstVisibleItemIndex != idx || abs(listStateHeaders.firstVisibleItemScrollOffset - off) > 1) {
                listStateHeaders.scrollToItem(idx, off)
            }
        } finally {
            syncingLazyLists = false
        }
    }
    LaunchedEffect(listStateHeaders.firstVisibleItemIndex, listStateHeaders.firstVisibleItemScrollOffset) {
        if (syncingLazyLists) return@LaunchedEffect
        syncingLazyLists = true
        try {
            val idx = listStateHeaders.firstVisibleItemIndex
            val off = listStateHeaders.firstVisibleItemScrollOffset
            if (listStateLanes.firstVisibleItemIndex != idx || abs(listStateLanes.firstVisibleItemScrollOffset - off) > 1) {
                listStateLanes.scrollToItem(idx, off)
            }
        } finally {
            syncingLazyLists = false
        }
    }
    suspend fun scrollTracksByPx(deltaPx: Float): Float {
        if (abs(deltaPx) < 0.5f || visibleTracks.isEmpty() || rowPx <= 1f) return 0f
        val before = listStateLanes.firstVisibleItemIndex * rowPx + listStateLanes.firstVisibleItemScrollOffset
        val maxScroll = (visibleTracks.size * rowPx - (tracksViewportBounds?.height ?: 0f)).coerceAtLeast(0f)
        val target = (before + deltaPx).coerceIn(0f, maxScroll)
        val actual = target - before
        if (abs(actual) >= 0.5f) {
            val idx = (target / rowPx).toInt().coerceIn(0, (visibleTracks.size - 1).coerceAtLeast(0))
            val off = (target - idx * rowPx).roundToInt().coerceAtLeast(0)
            syncingLazyLists = true
            try {
                listStateLanes.scrollToItem(idx, off)
                listStateHeaders.scrollToItem(idx, off)
            } finally {
                syncingLazyLists = false
            }
        }
        return actual
    }
    // While swiping track checkboxes, auto-scroll the track list when the finger nears an edge so
    // continuous multi-select can run past the visible range.
    LaunchedEffect(trackSwipeSelecting) {
        if (!trackSwipeSelecting) return@LaunchedEffect
        val edgePx = with(density) { 52.dp.toPx() }
        val maxSpeedPx = with(density) { 11.dp.toPx() }
        while (trackSwipeSelecting) {
            val vp = tracksViewportBounds
            val anchor = trackSwipeAnchorVisIdx
            if (vp != null && anchor != null && rowPx > 1f) {
                val fingerContentY = (anchor + trackSwipeDyPx / rowPx) * rowPx + rowPx * 0.5f
                val fingerViewportY = fingerContentY - lazyScrollY + vp.top
                val delta = when {
                    fingerViewportY < vp.top + edgePx -> {
                        val t = ((vp.top + edgePx - fingerViewportY) / edgePx).coerceIn(0f, 1f)
                        -maxSpeedPx * t
                    }
                    fingerViewportY > vp.bottom - edgePx -> {
                        val t = ((fingerViewportY - (vp.bottom - edgePx)) / edgePx).coerceIn(0f, 1f)
                        maxSpeedPx * t
                    }
                    else -> 0f
                }
                if (abs(delta) > 0.5f) {
                    // Header list follows automatically through the existing lanes->headers sync effect.
                    listStateLanes.dispatchRawDelta(delta)
                }
            }
            delay(16L)
        }
    }
    var trackSelectionMode by remember { mutableStateOf(false) }
    // Clip interaction mode (independent of track multi-select): DRAG = current behaviour,
    // SELECT = single-finger marquee on empty lanes + two-finger view pan (piano-roll style).
    var clipSelectMode by remember { mutableStateOf(false) }
    val validCheckedTrackIndices = remember(project.tracks, checkedTrackIndices) {
        checkedTrackIndices.filter { it in project.tracks.indices }.toSet()
    }
    LaunchedEffect(validCheckedTrackIndices.isNotEmpty()) {
        if (validCheckedTrackIndices.isNotEmpty()) {
            trackSelectionMode = true
        }
    }
    val showTrackCheckboxes = trackSelectionMode || validCheckedTrackIndices.isNotEmpty()
    val latestSetTrackCheckedBatch by rememberUpdatedState(onSetTrackCheckedBatch)
    val latestSetClipCheckedBatch by rememberUpdatedState(onSetClipCheckedBatch)
    val latestMultiTouchSuppressed by rememberUpdatedState(isMultiTouchSuppressed)
    // Selection mode is its own toolbar toggle (independent of track multi-select) so swiping
    // outside the checkbox still scrolls tracks vertically.
    val latestMarqueeModeActive by rememberUpdatedState(clipSelectMode)
    val latestExternalDragPos by rememberUpdatedState(externalDragRootPos)
    val latestProject by rememberUpdatedState(project)
    val latestVisibleTracks by rememberUpdatedState(visibleTracks)

    // Smooth 60Hz Edge Auto-Scroll whenever dragging Tracks, Clips, or Resource Browser items near viewport edges!
    LaunchedEffect(draggingTrackFrom, draggingClips != null, externalDragRootPos != null) {
        val edgePx = with(density) { 46.dp.toPx() }
        val maxSpeedPx = with(density) { 14.dp.toPx() }
        while (draggingTrackFrom != null || draggingClips != null || latestExternalDragPos != null) {
            val vp = tracksViewportBounds
            if (vp != null && vp.height > 40f) {
                var vDelta = 0f
                val ext = latestExternalDragPos
                if (ext != null && ext.x >= vp.left) {
                    if (ext.y < vp.top + edgePx) {
                        val t = ((vp.top + edgePx - ext.y) / edgePx).coerceIn(0f, 1.5f)
                        vDelta = -maxSpeedPx * t
                    } else if (ext.y > vp.bottom - edgePx) {
                        val t = ((ext.y - (vp.bottom - edgePx)) / edgePx).coerceIn(0f, 1.5f)
                        vDelta = maxSpeedPx * t
                    }
                } else if (draggingTrackFrom != null) {
                    val vis = latestVisibleTracks
                    val fromVis = vis.indexOfFirst { it.index == draggingTrackFrom }
                    if (fromVis >= 0) {
                        val itemCenterY = fromVis * rowPx + rowPx * 0.5f + draggingTrackOffsetY - lazyScrollY
                        if (itemCenterY < edgePx) {
                            vDelta = -maxSpeedPx * ((edgePx - itemCenterY) / edgePx).coerceIn(0.2f, 1.5f)
                        } else if (itemCenterY > vp.height - edgePx) {
                            vDelta = maxSpeedPx * ((itemCenterY - (vp.height - edgePx)) / edgePx).coerceIn(0.2f, 1.5f)
                        }
                    }
                } else if (draggingClips != null) {
                    val cur = draggingClips!!
                    val vis = latestVisibleTracks
                    val srcVis = vis.indexOfFirst { it.index == cur.anchorTrackIndex }.coerceAtLeast(0)
                    val clipCenterY = srcVis * rowPx + rowPx * 0.5f + cur.deltaY - lazyScrollY
                    if (clipCenterY < edgePx) {
                        vDelta = -maxSpeedPx * ((edgePx - clipCenterY) / edgePx).coerceIn(0.2f, 1.5f)
                    } else if (clipCenterY > vp.height - edgePx) {
                        vDelta = maxSpeedPx * ((clipCenterY - (vp.height - edgePx)) / edgePx).coerceIn(0.2f, 1.5f)
                    }
                }

                if (abs(vDelta) >= 1f) {
                    val actualDelta = scrollTracksByPx(vDelta)
                    if (actualDelta != 0f) {
                        if (draggingTrackFrom != null) {
                            draggingTrackOffsetY += actualDelta
                            val vis = latestVisibleTracks
                            val fromVis = vis.indexOfFirst { it.index == draggingTrackFrom }
                            if (fromVis >= 0) {
                                val dstVis = (fromVis + (draggingTrackOffsetY / rowPx).roundToInt())
                                    .coerceIn(0, (vis.size - 1).coerceAtLeast(0))
                                draggingTrackTarget = vis[dstVis].index
                            }
                        }
                        draggingClips?.let { cur ->
                            val ndy = cur.deltaY + actualDelta
                            val rawDeltaTracks = (ndy / rowPx).roundToInt()
                            val minTrack = cur.entries.minOf { it.sourceTrackIndex }
                            val maxTrack = cur.entries.maxOf { it.sourceTrackIndex }
                            val maxTrackIdx = (latestProject.tracks.size - 1).coerceAtLeast(0)
                            draggingClips = cur.copy(
                                deltaY = ndy,
                                deltaTracks = rawDeltaTracks.coerceIn(-minTrack, maxTrackIdx - maxTrack)
                            )
                        }
                    }
                }
            }
            delay(16L)
        }
    }

    val latestCheckedTracks by rememberUpdatedState(checkedTrackIndices)
    val latestCheckedClips by rememberUpdatedState(checkedClipKeys)
    val latestClipGrid by rememberUpdatedState(clipGridSnap)
    val latestClipSnapOn by rememberUpdatedState(clipSnapEnabled)
    val latestSnapSens by rememberUpdatedState(snapSensitivity)
    val latestMoveBatchCb by rememberUpdatedState(onMoveClipsBatch)
    val latestReorderTrackCb by rememberUpdatedState(onReorderTrack)
    val latestReorderTracksBatchCb by rememberUpdatedState(onReorderTracksBatch)
    val latestAssignGroupCb by rememberUpdatedState(onAssignTrackGroup)
    val latestAssignGroupBatchCb by rememberUpdatedState(onAssignTracksGroupBatch)

    fun snapClipBeat(rawBeat: Double): Double {
        return ClipArrangementOps.magneticSnap(
            rawBeat = rawBeat,
            gridBeats = latestClipGrid.beats,
            snapEnabled = latestClipSnapOn,
            sensitivity = latestSnapSens,
            minBeat = 0.0
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Transparent)
    ) {
        val isCompactPortrait = maxWidth < 580.dp
        val maxHeaderForScreen = if (isCompactPortrait) (maxWidth.value * 0.43f).coerceAtLeast(116f) else 420f
        var draggingHeaderWidthDp by remember { mutableStateOf<Float?>(null) }
        var settledHeaderWidthDp by remember { mutableFloatStateOf(layout.trackHeaderWidthDp) }
        // Follow external layout updates only when no drag is in flight. On release, onDragEnd commits
        // the final width locally first, so the header never flashes back to the pre-drag width while
        // waiting for the parent's layout.trackHeaderWidthDp to catch up.
        LaunchedEffect(layout.trackHeaderWidthDp) {
            if (draggingHeaderWidthDp == null) settledHeaderWidthDp = layout.trackHeaderWidthDp
        }
        val activeExpandedHeaderWidth = (draggingHeaderWidthDp ?: settledHeaderWidthDp)
            .coerceIn(116f, maxHeaderForScreen.coerceAtLeast(116f)).dp
        val headerCollapseMs = StudioMotion.durationMs(220, animSpeed)
        // Width resizing must be instant (dragging the splitter changes it in real time with zero
        // animation). Only the collapsed <-> expanded switch is animated, via this 0..1 fraction.
        val collapseFraction by animateFloatAsState(
            targetValue = if (isHeaderCollapsed) 0f else 1f,
            animationSpec = if (headerCollapseMs <= 0) snap() else tween(durationMillis = headerCollapseMs, easing = FastOutSlowInEasing),
            label = "TrackHeaderCollapseFraction"
        )
        val headerWidth = lerpDp(40.dp, activeExpandedHeaderWidth, collapseFraction)

        Column(modifier = Modifier.fillMaxSize()) {
        // ================= SLEEK SUB-TOOLBAR (34dp, SCROLLABLE ON PHONES!) =================
        ArrangementSubToolbar(
            projectName = project.name,
            validCheckedTrackIndices = validCheckedTrackIndices,
            checkedClipKeys = checkedClipKeys,
            hasCheckedNoteClips = hasCheckedNoteClips,
            hasCheckedMidiClips = hasCheckedMidiClips,
            hasCheckedVocalClips = hasCheckedVocalClips,
            hasCheckedAudioClips = hasCheckedAudioClips,
            hasClipClipboard = hasClipClipboard,
            selectedTrackIndex = selectedTrackIndex,
            selectedTrack = selectedTrack,
            selectedClip = selectedClip,
            playheadBeatProvider = playheadBeatProvider,
            clipSnapEnabled = clipSnapEnabled,
            clipGridSnap = clipGridSnap,
            clipSelectMode = clipSelectMode,
            onToggleClipSelectMode = { on ->
                clipSelectMode = on
                if (arrEnvUi.enabled) arrEnvUi = arrEnvUi.copy(enabled = false)
                if (!on) {
                    clipMarqueeOrigin = null
                    clipMarqueeRect = null
                }
            },
            envelopeMode = arrEnvUi.enabled,
            onToggleEnvelopeMode = {
                val next = !arrEnvUi.enabled
                arrEnvUi = arrEnvUi.copy(enabled = next)
                if (next) clipSelectMode = false
            },
            beatWidthDp = beatWidthDp,
            onBeatWidthDpChange = { beatWidthDp = it },
            clampedTrackHeightDp = clampedTrackHeightDp,
            isMicroRow = isMicroRow,
            onToggleMuteTracksBatch = onToggleMuteTracksBatch,
            onExportTracksBatch = onExportTracksBatch,
            onDeleteTracksBatch = onDeleteTracksBatch,
            onClearSelections = onClearSelections,
            onMergeClips = onMergeClips,
            onRenderMidiClipsToAudio = onRenderMidiClipsToAudio,
            onConvertMidiClipsToVocal = onConvertMidiClipsToVocal,
            onExportVocalClipsToAudio = onExportVocalClipsToAudio,
            onExportVocalClipsToMidi = onExportVocalClipsToMidi,
            onConvertAudioClipsToMidi = onConvertAudioClipsToMidi,
            onConvertAudioClipsToVocal = onConvertAudioClipsToVocal,
            onProcessAudioClips = onProcessAudioClips,
            onCutClips = onCutClips,
            onCopyClips = onCopyClips,
            onPasteClipsAt = onPasteClipsAt,
            onSplitClipsAtPlayhead = onSplitClipsAtPlayhead,
            onToggleClipsMuted = onToggleClipsMuted,
            onDeleteClips = onDeleteClips,
            onOpenPianoRoll = onOpenPianoRoll,
            onToggleClipSnap = onToggleClipSnap,
            onChangeClipGridSnap = onChangeClipGridSnap,
            onImportAudioToTrack = onImportAudioToTrack,
            onCreateClipAt = onCreateClipAt,
            onChangeTrackHeightDp = onChangeTrackHeightDp,
            onFitTimeline = {
                val targetBeats = contentMaxBeat.coerceAtLeast(beatsPerBar * 4.0)
                val availWidthDp = if (timelineViewportWidthPx > 0) {
                    with(density) { timelineViewportWidthPx.toDp().value }
                } else 360f
                beatWidthDp = ((availWidthDp - 16f) / targetBeats.toFloat()).coerceIn(18f, 88f)
                scope.launch { horizontalScroll.scrollTo(0) }
            },
            toolbarTrailing = toolbarTrailing
        )

        Box(modifier = Modifier.fillMaxWidth().height(0.5.dp).background(p.borderHairline))

        // Main Resizable Split: [Left Track Headers] | [Splitter] | [Right Timeline]
        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // ================= LEFT COLUMN: PINNED REORDERABLE TRACK HEADERS =================
            Column(
                modifier = Modifier
                    .width(headerWidth)
                    .fillMaxHeight()
                    .background(p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.72f).coerceIn(0.32f, 0.90f)))
                    .onGloballyPositioned { coords ->
                        onHeaderRightXInRoot(coords.boundsInRoot().right)
                    }
            ) {
                // Opposite-End Header Corner:
                //  - Expanded: [Collapse Rail (<<)] <--- [Track/Bar Count] ---> [Add Track (+)]
                //  - Collapsed: [Expand Rail (>>)] centered alone (Add Track hidden!)
                val latestToggleHeaderCollapsed by rememberUpdatedState(onToggleTrackHeaderCollapsed)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rulerHeight)
                        .background(p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.72f).coerceIn(0.32f, 0.90f)))
                        .padding(
                            start = 0.dp,
                            end = if (isHeaderCollapsed) 0.dp else 8.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (isHeaderCollapsed) Arrangement.Center else Arrangement.SpaceBetween
                ) {
                    if (isHeaderCollapsed) {
                        val miniShape = StudioRoundedShape(6.dp)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { latestToggleHeaderCollapsed() },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 28.dp, height = 24.dp)
                                    .clip(miniShape)
                                    .background(p.accentPrimary.copy(alpha = 0.16f))
                                    .border(0.75.dp, p.accentPrimary.copy(alpha = 0.45f), miniShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.KeyboardDoubleArrowRight,
                                    contentDescription = "Expand track headers",
                                    tint = p.accentPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    } else {
                        val collapsePillShape = StudioRoundedShape(10.dp)
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { latestToggleHeaderCollapsed() },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 26.dp, height = 22.dp)
                                    .clip(collapsePillShape)
                                    .background(p.bgSurface.copy(alpha = 0.9f))
                                    .glassBorder(collapsePillShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.KeyboardDoubleArrowLeft,
                                    contentDescription = "Collapse track headers",
                                    tint = p.textPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }

                        if (headerWidth >= 112.dp) {
                            Box(
                                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${regularTracks.size + groupTracks.size} · ${visibleBars}B",
                                    color = p.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ElevatedIconToolButton(
                                width = 24.dp,
                                height = 22.dp,
                                active = trackSelectionMode || validCheckedTrackIndices.isNotEmpty(),
                                onClick = {
                                    if (trackSelectionMode || validCheckedTrackIndices.isNotEmpty()) {
                                        trackSelectionMode = false
                                        if (validCheckedTrackIndices.isNotEmpty()) {
                                            latestSetTrackCheckedBatch(validCheckedTrackIndices, false)
                                        }
                                    } else {
                                        trackSelectionMode = true
                                    }
                                }
                            ) { fg ->
                                Icon(
                                    Icons.Default.Checklist,
                                    contentDescription = s.homeSelect,
                                    tint = fg,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Box {
                                ElevatedIconToolButton(width = 24.dp, height = 22.dp, onClick = { addTrackMenuOpen = true }) { _ ->
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = s.newMidiTrack,
                                        tint = p.accentPrimary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                StudioDropdownMenu(
                                    expanded = addTrackMenuOpen,
                                    onDismissRequest = { addTrackMenuOpen = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(s.newMidiTrack, color = p.textPrimary, fontSize = 12.sp) },
                                        leadingIcon = { Icon(Icons.Default.Piano, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                                        onClick = { addTrackMenuOpen = false; onAddTrack(TrackType.MIDI) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(s.newAudioTrack, color = p.textPrimary, fontSize = 12.sp) },
                                        leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                                        onClick = { addTrackMenuOpen = false; onAddTrack(TrackType.AUDIO) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(s.newVocalTrack, color = p.textPrimary, fontSize = 12.sp) },
                                        leadingIcon = { Icon(Icons.Default.RecordVoiceOver, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                                        onClick = { addTrackMenuOpen = false; onAddTrack(TrackType.VOCAL) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(s.newGroupTrack, color = p.textPrimary, fontSize = 12.sp) },
                                        leadingIcon = { Icon(Icons.Default.FolderCopy, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                                        onClick = { addTrackMenuOpen = false; onAddTrack(TrackType.GROUP) }
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { coords ->
                            tracksViewportBounds = coords.boundsInRoot()
                        }
                ) {
                    val draggingBatchSet: Set<Int> = draggingTrackFrom?.let { fromIdx ->
                        if (fromIdx in validCheckedTrackIndices && validCheckedTrackIndices.size > 1) validCheckedTrackIndices
                        else setOf(fromIdx)
                    } ?: emptySet()
                    LazyColumn(
                        state = listStateHeaders,
                        userScrollEnabled = canUserScrollTracks,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        itemsIndexed(
                            items = visibleTracks,
                            key = { _, t -> if (t.isGroupTrack) "grpbus:${t.trackUid}" else t.trackUid }
                        ) { currentVisIdx, track ->
                            val isBeingReordered = !track.isGroupTrack && track.index in draggingBatchSet
                            val draggedTrackObj = draggingTrackFrom?.takeIf { it >= 0 }?.let { idx -> project.tracks.getOrNull(idx) }
                            val isGroupDropHover = draggingTrackTarget == track.index &&
                                draggingTrackFrom != null &&
                                !isBeingReordered &&
                                draggedTrackObj != null &&
                                !draggedTrackObj.isGroupTrack &&
                                track.isGroupTrack
                            val isReorderDropLine = draggingTrackTarget == track.index &&
                                draggingTrackFrom != null &&
                                !isBeingReordered &&
                                !isGroupDropHover
                            val parentGroup = if (track.isGroupTrack) null else {
                                (track.mixRoute.output?.takeIf { it in groupBusIds }
                                    ?: track.groupId?.takeIf { it in groupBusIds })?.let { groupByUid[it] }
                            }
                            val isMultiTrackMenuMode = !track.isGroupTrack && (track.index in validCheckedTrackIndices) && validCheckedTrackIndices.size > 1

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { coords ->
                                        if (!track.isGroupTrack && track.index >= 0) {
                                            onTrackRowBoundsInRoot(track.index, coords.boundsInRoot())
                                        }
                                    }
                            ) {
                                TrackHeaderRow(
                                    track = track,
                                    parentGroupColor = parentGroup?.colorHex?.let { Color(it) },
                                    groupMemberCount = if (track.isGroupTrack) (memberCountByGroupUid[track.trackUid] ?: 0) else 0,
                                    availableGroups = groupTracks,
                                    meterProvider = {
                                        if (track.isGroupTrack || track.index < 0) TrackPeakStereo()
                                        else trackMetersProvider().getOrElse(track.index) { TrackPeakStereo() }
                                    },
                                    isSelected = if (track.isGroupTrack) {
                                        track.trackUid == selectedGroupBusId
                                    } else {
                                        track.index == selectedTrackIndex && selectedGroupBusId == null
                                    },
                                    isChecked = !track.isGroupTrack && track.index in validCheckedTrackIndices,
                                    showCheckbox = showTrackCheckboxes,
                                    multiSelectCount = if (isMultiTrackMenuMode) validCheckedTrackIndices.size else 1,
                                    isDropTarget = isGroupDropHover || (!track.isGroupTrack && resourceDropTrackIndex == track.index) || (draggingClips?.let { dc ->
                                        !track.isGroupTrack && dc.entries.any { e ->
                                            val compatible = (e.sourceTrackType == track.trackType)
                                            val sv = visibleTracks.indexOfFirst { it.index == e.sourceTrackIndex }
                                            compatible && sv >= 0 && (sv + dc.deltaTracks).coerceIn(0, visibleTracks.lastIndex) == currentVisIdx
                                        }
                                    } ?: false),
                                    isDraggingReorder = isBeingReordered,
                                    dragOffsetY = if (isBeingReordered) draggingTrackOffsetY else 0f,
                                    rowHeight = rowHeight,
                                    isCollapsed = isHeaderCollapsed,
                                    showPan = layout.showMixerPanSliders,
                                    showMeters = layout.showStereoMeters,
                                    canDelete = when {
                                        track.isGroupTrack -> true
                                        isMultiTrackMenuMode -> validCheckedTrackIndices.isNotEmpty()
                                        else -> regularTracks.size > 1
                                    },
                                    onSelect = {
                                        if (track.isGroupTrack) onSelectGroupBus(track.trackUid)
                                        else onSelectTrack(track.index)
                                    },
                                    onToggleChecked = {
                                        if (!track.isGroupTrack) onToggleTrackChecked(track.index)
                                    },
                                    onCheckSwipeStart = { targetChecked ->
                                        if (track.isGroupTrack) return@TrackHeaderRow
                                        trackSwipeSelecting = true
                                        trackSwipeTargetState = targetChecked
                                        trackSwipeAnchorVisIdx = currentVisIdx
                                        trackSwipeBaselineChecked = validCheckedTrackIndices
                                        latestSetTrackCheckedBatch(setOf(track.index), targetChecked)
                                    },
                                    onCheckSwipeMoveY = { dyFromStartPx ->
                                        trackSwipeDyPx = dyFromStartPx
                                        val anchor = trackSwipeAnchorVisIdx ?: return@TrackHeaderRow
                                        val vis = latestVisibleTracks
                                        if (vis.isEmpty() || rowPx <= 1f) return@TrackHeaderRow
                                        val endVis = (anchor + (dyFromStartPx / rowPx).roundToInt()).coerceIn(0, vis.lastIndex)
                                        val lo = minOf(anchor, endVis)
                                        val hi = maxOf(anchor, endVis)
                                        val sweptIndices = (lo..hi).mapNotNull { i ->
                                            vis.getOrNull(i)?.takeUnless { it.isGroupTrack }?.index
                                        }.toSet()
                                        val desired = if (trackSwipeTargetState) {
                                            trackSwipeBaselineChecked + sweptIndices
                                        } else {
                                            trackSwipeBaselineChecked - sweptIndices
                                        }
                                        val toCheck = desired - validCheckedTrackIndices
                                        val toUncheck = validCheckedTrackIndices - desired
                                        if (toCheck.isNotEmpty()) latestSetTrackCheckedBatch(toCheck, true)
                                        if (toUncheck.isNotEmpty()) latestSetTrackCheckedBatch(toUncheck, false)
                                    },
                                    onCheckSwipeEnd = {
                                        trackSwipeSelecting = false
                                        trackSwipeAnchorVisIdx = null
                                        trackSwipeDyPx = 0f
                                    },
                                    onToggleGroupCollapsed = {
                                        if (track.isGroupTrack) onToggleGroupBusCollapsed(track.trackUid)
                                    },
                                    onAssignGroup = { grpUid ->
                                        if (!track.isGroupTrack) {
                                            if (isMultiTrackMenuMode) onAssignTracksGroupBatch(validCheckedTrackIndices, grpUid)
                                            else onAssignTrackGroup(track.index, grpUid)
                                        }
                                    },
                                    onReorderDragStart = {
                                        if (track.isGroupTrack || track.index < 0) return@TrackHeaderRow
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        draggingTrackFrom = track.index
                                        draggingTrackTarget = track.index
                                        draggingTrackOffsetY = 0f
                                    },
                                    onReorderDragDelta = { dy ->
                                        val from = draggingTrackFrom ?: return@TrackHeaderRow
                                        draggingTrackOffsetY += dy
                                        val vis = latestVisibleTracks
                                        val fromVis = vis.indexOfFirst { it.index == from }
                                        if (fromVis >= 0) {
                                            val deltaSlots = (draggingTrackOffsetY / rowPx).roundToInt()
                                            val dstVis = (fromVis + deltaSlots).coerceIn(0, (vis.size - 1).coerceAtLeast(0))
                                            draggingTrackTarget = vis[dstVis].index
                                        }
                                    },
                                    onReorderDragEnd = {
                                        val from = draggingTrackFrom
                                        val to = draggingTrackTarget
                                        draggingTrackFrom = null
                                        draggingTrackTarget = null
                                        draggingTrackOffsetY = 0f
                                        if (from != null && to != null && from != to) {
                                            val checked = latestCheckedTracks
                                            val batchMoving = (from in checked && checked.size > 1)
                                            val vis = latestVisibleTracks
                                            val dstTrk = vis.firstOrNull { it.index == to }
                                                ?: if (to >= 0) latestProject.tracks.getOrNull(to) else null
                                            if (batchMoving) {
                                                if (dstTrk != null && dstTrk.isGroupTrack && to !in checked) {
                                                    latestAssignGroupBatchCb(checked, dstTrk.trackUid)
                                                } else if (to !in checked && dstTrk != null && !dstTrk.isGroupTrack && to >= 0) {
                                                    latestReorderTracksBatchCb(checked, to)
                                                }
                                            } else {
                                                val srcTrk = vis.firstOrNull { it.index == from }
                                                    ?: if (from >= 0) latestProject.tracks.getOrNull(from) else null
                                                if (srcTrk != null && !srcTrk.isGroupTrack && dstTrk != null && dstTrk.isGroupTrack) {
                                                    latestAssignGroupCb(from, dstTrk.trackUid)
                                                } else if (srcTrk != null && !srcTrk.isGroupTrack && dstTrk != null && !dstTrk.isGroupTrack && from >= 0 && to >= 0) {
                                                    latestReorderTrackCb(from, to)
                                                }
                                            }
                                        }
                                    },
                                    onMixerDragStart = onMixerDragStart,
                                    doubleTapAction = trackDoubleTapAction,
                                    onVolumeChange = {
                                        if (track.isGroupTrack) onChangeGroupBusVolume(track.trackUid, it, false)
                                        else onTrackVolumeChange(track.index, it)
                                    },
                                    onPanChange = {
                                        if (track.isGroupTrack) onChangeGroupBusPan(track.trackUid, it, false)
                                        else onTrackPanChange(track.index, it)
                                    },
                                    onToggleMute = {
                                        if (track.isGroupTrack) onToggleGroupBusMute(track.trackUid)
                                        else onToggleMute(track.index)
                                    },
                                    onToggleSolo = {
                                        if (track.isGroupTrack) onToggleGroupBusSolo(track.trackUid)
                                        else onToggleSolo(track.index)
                                    },
                                    onToggleArm = {
                                        if (!track.isGroupTrack) onToggleArm(track.index)
                                    },
                                    onToggleMuteBatch = { onToggleMuteTracksBatch(validCheckedTrackIndices) },
                                    onRename = {
                                        if (track.isGroupTrack) renameGroupBusTarget = track.trackUid to track.name
                                        else onRequestRenameTrack(track.index)
                                    },
                                    onColorChange = { c ->
                                        if (track.isGroupTrack) onChangeGroupBusColor(track.trackUid, c)
                                        else if (isMultiTrackMenuMode) onChangeTracksColorBatch(validCheckedTrackIndices, c)
                                        else onChangeTrackColor(track.index, c)
                                    },
                                    onDuplicate = {
                                        if (!track.isGroupTrack) onDuplicateTrack(track.index)
                                    },
                                    onAddClipAtPlayhead = {
                                        if (track.isGroupTrack) return@TrackHeaderRow
                                        if (track.isAudioTrack) {
                                            onImportAudioToTrack(track.index)
                                        } else {
                                            val snappedBar = floor(playheadBeatProvider() / 4.0) * 4.0
                                            onCreateClipAt(track.index, snappedBar.coerceAtLeast(0.0))
                                        }
                                    },
                                    onExportTrack = {
                                        if (track.isGroupTrack) return@TrackHeaderRow
                                        if (isMultiTrackMenuMode) onExportTracksBatch(validCheckedTrackIndices)
                                        else onExportTrack(track.index)
                                    },
                                    onExportTrackMidi = {
                                        if (!track.isGroupTrack) onExportTrackMidi(track.index)
                                    },
                                    onResetMixer = {
                                        if (track.isGroupTrack) {
                                            onChangeGroupBusVolume(track.trackUid, 1f, true)
                                            onChangeGroupBusPan(track.trackUid, 0f, true)
                                        } else {
                                            onResetTrackMixer(track.index)
                                        }
                                    },
                                    onDelete = {
                                        if (track.isGroupTrack) onDeleteGroupBus(track.trackUid)
                                        else if (isMultiTrackMenuMode) onDeleteTracksBatch(validCheckedTrackIndices)
                                        else onDeleteTrack(track.index)
                                    }
                                )

                                if (isReorderDropLine) {
                                    Box(
                                        modifier = Modifier
                                            .align(
                                                if ((draggingTrackFrom ?: 0) < track.index) Alignment.BottomCenter
                                                else Alignment.TopCenter
                                            )
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp)
                                            .height(3.dp)
                                            .clip(CircleShape)
                                            .background(p.accentPrimary)
                                    )
                                }
                                if (resourceHeaderInsertTrackIndex == track.index) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp)
                                            .height(3.dp)
                                            .clip(CircleShape)
                                            .background(p.accentPlay)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 4.dp)
                                            .clip(p.roundedShape(8.dp))
                                            .background(p.accentPlay.copy(alpha = 0.94f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = s.dropCreateAudioTrackHint,
                                            color = Color.White,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                        if (isDropEmptyCreateTrack) {
                            item(key = "__drop_create_header__") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = if (isHeaderCollapsed) 3.dp else 6.dp, vertical = 6.dp)
                                        .height(if (isMicroRow) 30.dp else 48.dp)
                                        .clip(StudioRoundedShape(if (isHeaderCollapsed) 8.dp else 12.dp))
                                        .background(p.accentPlay.copy(alpha = 0.18f))
                                        .border(1.4.dp, p.accentPlay, StudioRoundedShape(if (isHeaderCollapsed) 8.dp else 12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isHeaderCollapsed) {
                                        Icon(Icons.Default.Add, contentDescription = s.dropCreateNewTrackHint, tint = p.accentPlay, modifier = Modifier.size(16.dp))
                                    } else {
                                        Text(
                                            text = s.dropCreateNewTrackHint,
                                            color = p.accentPlay,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!isHeaderCollapsed) {
                VerticalResizeSplitter(
                    onDragStart = {
                        draggingHeaderWidthDp = layout.trackHeaderWidthDp.coerceIn(116f, maxHeaderForScreen.coerceAtLeast(116f))
                    },
                    onDragDeltaPx = { deltaPx ->
                        val deltaDp = with(density) { deltaPx.toDp().value }
                        val base = draggingHeaderWidthDp ?: layout.trackHeaderWidthDp
                        draggingHeaderWidthDp = (base + deltaDp).coerceIn(116f, maxHeaderForScreen.coerceAtLeast(140f))
                    },
                    onDragEnd = {
                        val finalW = draggingHeaderWidthDp
                        if (finalW != null) {
                            settledHeaderWidthDp = finalW
                        }
                        draggingHeaderWidthDp = null
                        if (finalW != null) {
                            onResizeTrackHeaderDp(finalW.coerceIn(116f, 420f))
                        }
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .fillMaxHeight()
                        .background(p.borderHairline)
                )
            }

            // ================= RIGHT COLUMN: INFINITE ARRANGEMENT TIMELINE =================
            val playheadFollowGuard = remember { PlayheadFollowGuard(gracePeriodMs = 2000L) }
            var isProgrammaticTimelineScroll by remember { mutableStateOf(false) }
            var isSmoothAnimatingScroll by remember { mutableStateOf(false) }
            var smoothScrollJob by remember { mutableStateOf<Job?>(null) }
            var isTimelinePointerDragging by remember { mutableStateOf(false) }
            var isTimelineFlingOrScroll by remember { mutableStateOf(false) }
            val latestSmoothReturnAnim by rememberUpdatedState(smoothReturnAndLoopScrollAnimation)
            val latestAnimSpeed by rememberUpdatedState(animSpeed)

            fun launchTimelineJumpScroll(targetPx: Int) {
                val clamped = targetPx.coerceIn(0, horizontalScroll.maxValue)
                smoothScrollJob?.cancel()
                val shouldAnimate = latestSmoothReturnAnim &&
                    latestAnimSpeed != AnimationSpeed.OFF &&
                    abs(clamped - horizontalScroll.value) >= 8
                smoothScrollJob = scope.launch {
                    isProgrammaticTimelineScroll = true
                    isSmoothAnimatingScroll = shouldAnimate
                    try {
                        if (shouldAnimate) {
                            val durMs = StudioMotion.durationMs(340, latestAnimSpeed).coerceIn(110, 650)
                            horizontalScroll.animateScrollTo(
                                value = clamped,
                                animationSpec = tween(durationMillis = durMs, easing = FastOutSlowInEasing)
                            )
                        } else {
                            horizontalScroll.scrollTo(clamped)
                        }
                    } finally {
                        isSmoothAnimatingScroll = false
                        isProgrammaticTimelineScroll = false
                    }
                }
            }

            LaunchedEffect(horizontalScroll.interactionSource) {
                horizontalScroll.interactionSource.interactions.collect { interaction ->
                    when (interaction) {
                        is DragInteraction.Start -> {
                            isTimelinePointerDragging = true
                            smoothScrollJob?.cancel()
                        }
                        is DragInteraction.Stop, is DragInteraction.Cancel -> isTimelinePointerDragging = false
                    }
                }
            }

            LaunchedEffect(horizontalScroll) {
                snapshotFlow { horizontalScroll.isScrollInProgress }.collect { inProgress ->
                    if (!isProgrammaticTimelineScroll) {
                        isTimelineFlingOrScroll = inProgress
                    }
                }
            }

            val isUserTimelineInteracting = isTimelinePointerDragging || isTimelineFlingOrScroll || draggingClips != null || isResizingClip
            var hadTimelineUserInteraction by remember { mutableStateOf(false) }
            LaunchedEffect(isUserTimelineInteracting) {
                val now = SystemClock.uptimeMillis()
                if (isUserTimelineInteracting) {
                    hadTimelineUserInteraction = true
                    playheadFollowGuard.onUserScrollActive(now)
                } else if (hadTimelineUserInteraction) {
                    playheadFollowGuard.onUserScrollEnded(now)
                }
            }

            LaunchedEffect(isPlaying) {
                if (!isPlaying) playheadFollowGuard.onPlaybackStopped()
            }

            val latestBeatPx by rememberUpdatedState(beatPx)
            val latestIsPlaying by rememberUpdatedState(isPlaying)
            val latestFollowMode by rememberUpdatedState(playheadFollowMode)
            LaunchedEffect(scrollToBeatEvent) {
                val evt = scrollToBeatEvent ?: return@LaunchedEffect
                val targetBeat = evt.second.coerceAtLeast(0.0)
                val targetPx = if (targetBeat <= 1e-4) {
                    0
                } else if (latestIsPlaying && latestFollowMode == PlayheadFollowMode.SMOOTH_FOLLOW && timelineViewportWidthPx > 0) {
                    ((targetBeat * latestBeatPx) - timelineViewportWidthPx * 0.35f).roundToInt().coerceIn(0, horizontalScroll.maxValue)
                } else {
                    ((targetBeat * latestBeatPx) - 24f).roundToInt().coerceIn(0, horizontalScroll.maxValue)
                }
                playheadFollowGuard.onPlaybackStopped()
                launchTimelineJumpScroll(targetPx)
            }

            val latestPlayheadProvider by rememberUpdatedState(playheadBeatProvider)
            LaunchedEffect(isPlaying, playheadFollowMode, beatPx, timelineViewportWidthPx) {
                if (!isPlaying || playheadFollowMode == PlayheadFollowMode.OFF) return@LaunchedEffect
                var prevBeat = Double.NaN
                while (true) {
                    withFrameNanos {
                        val beatNow = latestPlayheadProvider()
                        if (isSmoothAnimatingScroll) {
                            prevBeat = beatNow
                            return@withFrameNanos
                        }
                        val wrappedBack = !prevBeat.isNaN() && beatNow < prevBeat - 0.25
                        prevBeat = beatNow
                        val target = playheadFollowGuard.computeTargetScrollPx(
                            isPlaying = true,
                            mode = playheadFollowMode,
                            playheadX = (beatNow * beatPx).toFloat(),
                            scrollX = horizontalScroll.value.toFloat(),
                            viewportWidth = timelineViewportWidthPx.toFloat(),
                            maxScroll = horizontalScroll.maxValue,
                            nowMs = SystemClock.uptimeMillis()
                        )
                        if (target != null && target != horizontalScroll.value) {
                            if (wrappedBack && latestSmoothReturnAnim && latestAnimSpeed != AnimationSpeed.OFF && abs(target - horizontalScroll.value) > 20) {
                                launchTimelineJumpScroll(target)
                            } else {
                                isProgrammaticTimelineScroll = true
                                try {
                                    horizontalScroll.dispatchRawDelta((target - horizontalScroll.value).toFloat())
                                } finally {
                                    isProgrammaticTimelineScroll = false
                                }
                            }
                        }
                    }
                }
            }

            val rulerPx = with(density) { rulerHeight.toPx() }
            fun openFixedClipMenu(trackIdx: Int, clipId: String) {
                val trk = latestProject.tracks.getOrNull(trackIdx) ?: return
                val clp = trk.clips.firstOrNull { it.id == clipId } ?: return
                val visIdx = latestVisibleTracks.indexOfFirst { it.index == trackIdx }.coerceAtLeast(0)
                val maxX = (timelineViewportWidthPx - 196f).coerceAtLeast(8f)
                val anchorX = ((clp.startBeat * beatPx).toFloat() - horizontalScroll.value).coerceIn(8f, maxX)
                val vpH = tracksViewportBounds?.height?.takeIf { it > 40f } ?: (rowPx * 6f)
                val anchorY = (rulerPx + visIdx * rowPx + rowPx * 0.45f - lazyScrollY).coerceIn(rulerPx, rulerPx + vpH)
                fixedLoopMenu = null
                fixedEmptyLaneMenu = null
                fixedClipMenu = FixedClipMenuState(trackIdx, clipId, anchorX, anchorY)
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color.Transparent)
                    .onSizeChanged { timelineViewportWidthPx = it.width }
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(horizontalScroll, enabled = draggingClips == null && !isResizingClip)
            ) {
                Column(modifier = Modifier.width(timelineWidthDp).fillMaxHeight()) {
                    TimelineRuler(
                        totalBars = visibleBars,
                        songTotalBeats = ClipArrangementOps.computeProjectLengthBeats(project),
                        beatsPerBar = beatsPerBar,
                        beatStep = beatStep,
                        beatWidthDp = beatWidthDp,
                        loopEnabled = project.loopEnabled,
                        loopStartBeat = project.loopStartBeat,
                        loopEndBeat = project.loopEndBeat,
                        playheadBeatProvider = playheadBeatProvider,
                        rulerHeight = rulerHeight,
                        horizontalScroll = horizontalScroll,
                        viewportWidthPx = timelineViewportWidthPx,
                        onExpandBars = { extraBars = visibleBars + 16 },
                        onSeekBeat = onSeekBeat,
                        onLoopDragStart = onLoopDragStart,
                        onLoopRangeChange = onLoopRangeChange,
                        onOpenLoopMenu = { barIdx, rawX ->
                            val maxX = (timelineViewportWidthPx - 196f).coerceAtLeast(8f)
                            val anchorX = (rawX - horizontalScroll.value).coerceIn(8f, maxX)
                            fixedClipMenu = null
                            fixedEmptyLaneMenu = null
                            fixedLoopMenu = FixedLoopMenuState(barIdx, anchorX)
                        }
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .width(timelineWidthDp)
                            .pointerInput(beatPx, rowPx) {
                                val slopPx = 6.dp.toPx()
                                awaitEachGesture {
                                    // Initial pass in select mode: the marquee must win over the ancestor
                                    // horizontal/vertical scroll, otherwise a one-finger swipe just scrolls.
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    // Never interfere with clip gestures or multi-touch
                                    if (down.isConsumed || currentEvent.changes.count { it.pressed } >= 2 || latestMultiTouchSuppressed()) {
                                        return@awaitEachGesture
                                    }
                                    val downPos = down.position
                                    val downVisIdx = ((downPos.y + lazyScrollY) / rowPx.coerceAtLeast(1f)).toInt()
                                    val downTrack = latestVisibleTracks.getOrNull(downVisIdx)
                                    val downBeat = (downPos.x / beatPx).toDouble().coerceAtLeast(0.0)
                                    val hitExistingClip = downTrack?.clips?.any { downBeat >= it.startBeat && downBeat <= it.endBeat } == true
                                    if (hitExistingClip) return@awaitEachGesture
                                    // Selection mode only: single-finger drag draws the marquee directly
                                    // (no long press). Drag mode leaves the gesture entirely to scrolling.
                                    if (!latestMarqueeModeActive) return@awaitEachGesture

                                    var marqueeActive = false
                                    var twoFinger = false
                                    var lastTwoFingerCentroid: Offset? = null

                                    while (true) {
                                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                                        val pressed = ev.changes.filter { it.pressed }
                                        if (pressed.size >= 2) {
                                            // Two fingers -> abandon the marquee and pan the view.
                                            if (marqueeActive) {
                                                marqueeActive = false
                                                clipMarqueeOrigin = null
                                                clipMarqueeRect = null
                                                clipMarqueeBaseline = emptySet()
                                            }
                                            twoFinger = true
                                            val centroid = Offset(
                                                pressed.map { it.position.x }.average().toFloat(),
                                                pressed.map { it.position.y }.average().toFloat()
                                            )
                                            val prev = lastTwoFingerCentroid
                                            lastTwoFingerCentroid = centroid
                                            if (prev != null) {
                                                val dx = centroid.x - prev.x
                                                val dy = centroid.y - prev.y
                                                if (abs(dx) > 0.01f || abs(dy) > 0.01f) {
                                                    // Non-suspend deltas: two-finger pan (horizontal timeline + vertical tracks)
                                                    horizontalScroll?.dispatchRawDelta(-dx)
                                                    listStateLanes.dispatchRawDelta(-dy)
                                                    pressed.forEach { it.consume() }
                                                }
                                            } else {
                                                pressed.forEach { it.consume() }
                                            }
                                            if (pressed.size < 2 && ev.changes.none { it.pressed }) break
                                            continue
                                        }
                                        lastTwoFingerCentroid = null
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!marqueeActive) {
                                            if ((ch.position - downPos).getDistance() > slopPx) {
                                                marqueeActive = true
                                                clipMarqueeOrigin = Offset(downPos.x, downPos.y + lazyScrollY)
                                                clipMarqueeBaseline = latestCheckedClips
                                                clipMarqueeRect = Rect(clipMarqueeOrigin!!, clipMarqueeOrigin!!)
                                                ch.consume()
                                            }
                                        }
                                        if (marqueeActive) {
                                            ch.consume()
                                            val curContent = Offset(ch.position.x.coerceAtLeast(0f), (ch.position.y + lazyScrollY).coerceAtLeast(0f))
                                            val orig = clipMarqueeOrigin ?: curContent
                                            val rect = Rect(
                                                left = minOf(orig.x, curContent.x),
                                                top = minOf(orig.y, curContent.y),
                                                right = maxOf(orig.x, curContent.x),
                                                bottom = maxOf(orig.y, curContent.y)
                                            )
                                            clipMarqueeRect = rect
                                            val boxStartBeat = (rect.left / beatPx).toDouble()
                                            val boxEndBeat = (rect.right / beatPx).toDouble()
                                            val vis = latestVisibleTracks
                                            val topVis = floor(rect.top / rowPx.coerceAtLeast(1f)).toInt().coerceIn(0, (vis.size - 1).coerceAtLeast(0))
                                            val botVis = floor(rect.bottom / rowPx.coerceAtLeast(1f)).toInt().coerceIn(0, (vis.size - 1).coerceAtLeast(0))
                                            val hitKeys = HashSet<Pair<Int, String>>()
                                            for (vi in topVis..botVis) {
                                                val trk = vis.getOrNull(vi) ?: continue
                                                for (c in trk.clips) {
                                                    if (c.endBeat >= boxStartBeat && c.startBeat <= boxEndBeat) {
                                                        hitKeys.add(trk.index to c.id)
                                                    }
                                                }
                                            }
                                            val desired = clipMarqueeBaseline + hitKeys
                                            val toCheck = desired - latestCheckedClips
                                            val toUncheck = latestCheckedClips - desired
                                            if (toCheck.isNotEmpty()) latestSetClipCheckedBatch(toCheck, true)
                                            if (toUncheck.isNotEmpty()) latestSetClipCheckedBatch(toUncheck, false)
                                        }
                                        if (!ch.pressed) {
                                            if (marqueeActive) {
                                                ch.consume()
                                                clipMarqueeOrigin = null
                                                clipMarqueeRect = null
                                            }
                                            break
                                        }
                                    }
                                    if (twoFinger || marqueeActive) {
                                        clipMarqueeOrigin = null
                                        clipMarqueeRect = null
                                    }
                                }
                            }
                    ) {
                        LazyColumn(
                            state = listStateLanes,
                            userScrollEnabled = canUserScrollTracks,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp)
                        ) {
                            itemsIndexed(
                                items = visibleTracks,
                                key = { _, t -> if (t.isGroupTrack) "grpbus:${t.trackUid}" else t.trackUid }
                            ) { _, track ->
                                TrackTimelineLane(
                                    track = track,
                                    groupMemberClips = if (track.isGroupTrack) {
                                        memberTracksByGroupUid[track.trackUid].orEmpty().flatMap { it.clips }
                                    } else emptyList(),
                                    totalBars = visibleBars,
                                    bpm = project.bpm,
                                    beatsPerBar = beatsPerBar,
                                    beatStep = beatStep,
                                    beatWidthDp = beatWidthDp,
                                    beatPx = beatPx,
                                    viewportScrollXPx = horizontalScroll.value.toFloat(),
                                    viewportWidthPx = timelineViewportWidthPx.toFloat(),
                                    horizontalScroll = horizontalScroll,
                                    onExpandBars = { extraBars = (visibleBars + 16).coerceAtMost(maxSafeBars) },
                                    rowHeight = rowHeight,
                                    isTrackSelected = if (track.isGroupTrack) {
                                        track.trackUid == selectedGroupBusId
                                    } else {
                                        track.index == selectedTrackIndex && selectedGroupBusId == null
                                    },
                                    isResourceDropLane = !track.isGroupTrack && resourceDropTrackIndex == track.index,
                                    isMarqueeSelecting = clipMarqueeRect != null,
                                    showClipCheckboxes = clipSelectMode || checkedClipKeys.isNotEmpty(),
                                    isMultiTouchSuppressed = isMultiTouchSuppressed,
                                    selectedClipId = selectedClipId,
                                    checkedClipKeys = checkedClipKeys,
                                    clipDoubleTapAction = clipDoubleTapAction,
                                    waveformStyle = waveformStyle,
                                    waveformDetail = waveformDetail,
                                    clipNotePreviewColorMode = clipNotePreviewColorMode,
                                    showLyricsOnMidiClips = showLyricsOnMidiClips,
                                    hasClipClipboard = hasClipClipboard,
                                    playheadBeatProvider = playheadBeatProvider,
                                    draggingClips = draggingClips,
                                    contextMenuClipId = if (track.isGroupTrack) null else contextMenuClipKey?.takeIf { it.first == track.index }?.second,
                                    onDismissContextMenu = { fixedClipMenu = null },
                                    onOpenContextMenu = { clipId -> if (!track.isGroupTrack) openFixedClipMenu(track.index, clipId) },
                                    onOpenEmptyMenu = { beat, rawX ->
                                        if (track.isGroupTrack) return@TrackTimelineLane
                                        val visIdx = visibleTracks.indexOfFirst { it.index == track.index }.coerceAtLeast(0)
                                        val maxX = (timelineViewportWidthPx - 196f).coerceAtLeast(8f)
                                        val anchorX = (rawX - horizontalScroll.value).coerceIn(8f, maxX)
                                        val vpH = tracksViewportBounds?.height?.takeIf { it > 40f } ?: (rowPx * 6f)
                                        val anchorY = (rulerPx + visIdx * rowPx + rowPx * 0.45f - lazyScrollY).coerceIn(rulerPx, rulerPx + vpH)
                                        fixedClipMenu = null
                                        fixedLoopMenu = null
                                        fixedEmptyLaneMenu = FixedEmptyLaneMenuState(track.index, beat, anchorX, anchorY)
                                    },
                                    recordingPreview = if (track.isGroupTrack) null else recordingPreviews.firstOrNull { it.trackIndex == track.index },
                                    vocalClipRenderProgress = vocalClipRenderProgress,
                                    clipLoadingProgress = clipLoadingProgress,
                                    missingAudioClipKeys = missingAudioClipKeys,
                                    onClearAllBrokenClips = onClearAllBrokenClips,
                                    onSelectClip = { clipId -> if (!track.isGroupTrack) onSelectClip(track.index, clipId) },
                                    onToggleClipChecked = { clipId -> if (!track.isGroupTrack) onToggleClipChecked(track.index, clipId) },
                                    onOpenPianoRoll = { clipId -> if (!track.isGroupTrack) onOpenPianoRoll(track.index, clipId) },
                                    onDoubleTapEmptyAtBeat = { beat ->
                                        when {
                                            track.isGroupTrack -> Unit
                                            track.isAudioTrack -> onImportAudioToTrack(track.index)
                                            track.acceptsNoteClips -> onCreateClipAt(track.index, beat)
                                            else -> Unit
                                        }
                                    },
                                    onRenameClip = { clipId -> if (!track.isGroupTrack) onRequestRenameClip(track.index, clipId) },
                                    onColorClips = { keys, col -> onChangeClipsColor(keys, col) },
                                    onCutClips = onCutClips,
                                    onCopyClips = onCopyClips,
                                    onPasteClipsAt = { beat -> if (!track.isGroupTrack) onPasteClipsAt(track.index, beat) },
                                    onDuplicateClips = onDuplicateClips,
                                    onSplitClipsAtPlayhead = onSplitClipsAtPlayhead,
                                    onToggleClipsMuted = onToggleClipsMuted,
                                    onMergeClips = onMergeClips,
                                    onConvertAudioClipsToMidi = onConvertAudioClipsToMidi,
                                    onProcessAudioClips = onProcessAudioClips,
                                    onRenderMidiClipsToAudio = onRenderMidiClipsToAudio,
                                    onConvertMidiClipsToVocal = onConvertMidiClipsToVocal,
                                    onConvertAudioClipsToVocal = onConvertAudioClipsToVocal,
                                    onExportVocalClipsToMidi = onExportVocalClipsToMidi,
                                    onExportVocalClipsToAudio = onExportVocalClipsToAudio,
                                    hasSelectedAudioClips = hasCheckedAudioClips,
                                    hasSelectedMidiClips = hasCheckedMidiClips,
                                    hasSelectedVocalClips = hasCheckedVocalClips,
                                    onResizeClip = { clipId, len -> if (!track.isGroupTrack) onChangeClipLength(track.index, clipId, len) },
                                    onResizeActiveChanged = { resizing -> isResizingClip = resizing },
                                    onResizeClipBounds = { clipId, newStart, newLen, commit ->
                                        if (track.isGroupTrack) return@TrackTimelineLane
                                        if (newStart + newLen > (visibleBars - 4) * 4.0) {
                                            extraBars = (ceil((newStart + newLen) / 4.0).toInt() + 12).coerceAtMost(maxSafeBars)
                                        }
                                        onResizeClipBounds(track.index, clipId, newStart, newLen, commit)
                                    },
                                    onChangeClipFades = { clipId, fadeIn, fadeOut, commit ->
                                        if (!track.isGroupTrack) onChangeClipFades(track.index, clipId, fadeIn, fadeOut, commit)
                                    },
                                    onDeleteClips = onDeleteClips,
                                    snapBeat = ::snapClipBeat,
                                    onClipLongPressDragStart = { clip, grabOffX, grabOffY ->
                                        if (track.isGroupTrack) return@TrackTimelineLane
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        onSelectClip(track.index, clip.id)
                                        val thisKey = track.index to clip.id
                                        val activeKeys = if (thisKey in latestCheckedClips && latestCheckedClips.size > 1) {
                                            latestCheckedClips
                                        } else {
                                            setOf(thisKey)
                                        }
                                        val entries = activeKeys.mapNotNull { (ti, cid) ->
                                            val srcTrk = latestProject.tracks.getOrNull(ti)
                                            val c = srcTrk?.clips?.firstOrNull { it.id == cid }
                                            if (srcTrk != null && c != null) DragClipEntry(ti, srcTrk.trackType, c) else null
                                        }
                                        draggingClips = DraggingClipsState(
                                            anchorTrackIndex = track.index,
                                            anchorClipId = clip.id,
                                            entries = entries,
                                            grabOffsetXPx = grabOffX,
                                            grabOffsetYPx = grabOffY,
                                            deltaX = 0f,
                                            deltaY = 0f,
                                            totalDragDist = 0f,
                                            deltaBeats = 0.0,
                                            deltaTracks = 0
                                        )
                                    },
                                    onClipLongPressDragDelta = { dx, dy ->
                                        draggingClips?.let { cur ->
                                            val ndx = cur.deltaX + dx
                                            val ndy = cur.deltaY + dy
                                            val rawDeltaBeats = (ndx / beatPx).toDouble()
                                            val anchorClip = cur.entries.firstOrNull {
                                                it.sourceTrackIndex == cur.anchorTrackIndex && it.clip.id == cur.anchorClipId
                                            }?.clip ?: cur.entries.first().clip
                                            val minStartAcrossGroup = cur.entries.minOf { it.clip.startBeat }
                                            val snappedAnchorStart = snapClipBeat((anchorClip.startBeat + rawDeltaBeats).coerceAtLeast(0.0))
                                            val clampedDeltaBeats = (snappedAnchorStart - anchorClip.startBeat)
                                                .coerceAtLeast(-minStartAcrossGroup)

                                            val rawDeltaTracks = (ndy / rowPx).roundToInt()
                                            val minTrack = cur.entries.minOf { it.sourceTrackIndex }
                                            val maxTrack = cur.entries.maxOf { it.sourceTrackIndex }
                                            val maxTrackIdx = (latestProject.tracks.size - 1).coerceAtLeast(0)
                                            val clampedDeltaTracks = rawDeltaTracks.coerceIn(-minTrack, maxTrackIdx - maxTrack)

                                            val maxEnd = cur.entries.maxOf { it.clip.endBeat + clampedDeltaBeats }
                                            if (maxEnd > (visibleBars - 4) * 4.0) {
                                                extraBars = (ceil(maxEnd / 4.0).toInt() + 12).coerceAtMost(maxSafeBars)
                                            }

                                            draggingClips = cur.copy(
                                                deltaX = ndx,
                                                deltaY = ndy,
                                                totalDragDist = cur.totalDragDist + abs(dx) + abs(dy),
                                                deltaBeats = clampedDeltaBeats,
                                                deltaTracks = clampedDeltaTracks
                                            )
                                        }
                                    },
                                    onClipLongPressDragEnd = {
                                        val cur = draggingClips
                                        draggingClips = null
                                        if (cur != null) {
                                            if (cur.totalDragDist > 14f) {
                                                val keys = cur.entries.map { it.sourceTrackIndex to it.clip.id }.toSet()
                                                latestMoveBatchCb(keys, cur.deltaBeats, cur.deltaTracks)
                                            } else {
                                                openFixedClipMenu(cur.anchorTrackIndex, cur.anchorClipId)
                                            }
                                        }
                                    },
                                    onClipLongPressDragCancel = {
                                        draggingClips = null
                                    }
                                )
                            }
                            if (isDropEmptyCreateTrack) {
                                item(key = "__drop_create_track__") {
                                    Box(
                                        modifier = Modifier
                                            .width(timelineWidthDp)
                                            .padding(vertical = 6.dp, horizontal = 8.dp)
                                            .height(48.dp)
                                            .clip(StudioRoundedShape(12.dp))
                                            .background(p.accentPlay.copy(alpha = 0.12f))
                                            .border(1.2.dp, p.accentPlay.copy(alpha = 0.85f), StudioRoundedShape(12.dp)),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = s.dropCreateNewTrackHint,
                                            color = p.accentPlay,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(start = 14.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (arrEnvUi.enabled) {
                            ArrangementEnvelopeOverlay(
                                project = project,
                                visibleTracks = visibleTracks,
                                listState = listStateLanes,
                                beatPx = beatPx,
                                rowPx = rowPx,
                                ui = arrEnvUi,
                                onChannelLanes = { ti, lanes -> if (ti >= 0) onChangeTrackLanes(ti, lanes) },
                                onClipEnvelopes = { ti, cid, envs -> if (ti >= 0) onChangeClipEnvelopes(ti, cid, envs) },
                                onDeviceLanes = { ti, lanes -> if (ti >= 0) onChangeDeviceLanes(ti, lanes) },
                                isSuppressed = isMultiTouchSuppressed,
                                onSelectClip = onSelectClip,
                                trackHeightDp = clampedTrackHeightDp,
                                viewportScrollXPx = horizontalScroll.value.toFloat(),
                                viewportWidthPx = timelineViewportWidthPx.toFloat(),
                                modifier = Modifier.matchParentSize()
                            )
                        }

                        // Synchronized Drop Slot Ghosts + Lifted Floating Clips Overlay
                        if (draggingClips != null) {
                            ArrangementClipDragAutoScroll(
                                draggingClipsProvider = { draggingClips },
                                visibleTracks = visibleTracks,
                                beatPx = beatPx,
                                rowPx = rowPx,
                                horizontalScroll = horizontalScroll,
                                scrollYProvider = { lazyScrollY },
                                onVerticalScrollByPx = { dy -> scrollTracksByPx(dy) },
                                viewportWidthPx = timelineViewportWidthPx.toFloat(),
                                viewportHeightPx = tracksViewportBounds?.height ?: (rowPx * 6f),
                                onExpandBars = { extraBars = (visibleBars + 16).coerceAtMost(maxSafeBars) },
                                onScrolledDelta = { dx, dy ->
                                    draggingClips?.let { cur ->
                                        val ndx = cur.deltaX + dx
                                        val ndy = cur.deltaY + dy
                                        val rawDeltaBeats = (ndx / beatPx).toDouble()
                                        val anchorClip = cur.entries.firstOrNull {
                                            it.sourceTrackIndex == cur.anchorTrackIndex && it.clip.id == cur.anchorClipId
                                        }?.clip ?: cur.entries.first().clip
                                        val minStartAcrossGroup = cur.entries.minOf { it.clip.startBeat }
                                        val snappedAnchorStart = snapClipBeat((anchorClip.startBeat + rawDeltaBeats).coerceAtLeast(0.0))
                                        val clampedDeltaBeats = (snappedAnchorStart - anchorClip.startBeat)
                                            .coerceAtLeast(-minStartAcrossGroup)
                                        val rawDeltaTracks = (ndy / rowPx).roundToInt()
                                        val minTrack = cur.entries.minOf { it.sourceTrackIndex }
                                        val maxTrack = cur.entries.maxOf { it.sourceTrackIndex }
                                        val maxTrackIdx = (latestProject.tracks.size - 1).coerceAtLeast(0)
                                        val clampedDeltaTracks = rawDeltaTracks.coerceIn(-minTrack, maxTrackIdx - maxTrack)
                                        val maxEnd = cur.entries.maxOf { it.clip.endBeat + clampedDeltaBeats }
                                        if (maxEnd > (visibleBars - 4) * 4.0) {
                                            extraBars = (ceil(maxEnd / 4.0).toInt() + 12).coerceAtMost(maxSafeBars)
                                        }
                                        draggingClips = cur.copy(
                                            deltaX = ndx,
                                            deltaY = ndy,
                                            totalDragDist = cur.totalDragDist + abs(dx) + abs(dy),
                                            deltaBeats = clampedDeltaBeats,
                                            deltaTracks = clampedDeltaTracks
                                        )
                                    }
                                }
                            )
                        }
                        draggingClips?.let { drag ->
                            val dragClipVertPad = if (isMicroRow) 2.dp else 5.dp
                            val dragClipH = (rowHeight - dragClipVertPad * 2).coerceAtLeast(18.dp)
                            val shape = StudioRoundedShape(if (isMicroRow) 6.dp else 10.dp)
                            for (entry in drag.entries) {
                                val clip = entry.clip
                                val clipColor = Color(clip.colorHex)
                                val clipW = (clip.lengthBeats * beatWidthDp).coerceAtLeast(32.0).dp
                                val srcVisIdx = visibleTracks.indexOfFirst { it.index == entry.sourceTrackIndex }.coerceAtLeast(0)

                                if (drag.totalDragDist > 14f) {
                                    val targetBeat = (clip.startBeat + drag.deltaBeats).coerceAtLeast(0.0)
                                    val targetVisIdx = (srcVisIdx + drag.deltaTracks)
                                        .coerceIn(0, (visibleTracks.size - 1).coerceAtLeast(0))
                                    val dstTrack = visibleTracks.getOrNull(targetVisIdx)
                                    val dropCompatible = dstTrack != null && !dstTrack.isGroupTrack && dstTrack.trackType == entry.sourceTrackType
                                    val targetViewportY = (targetVisIdx * rowPx - lazyScrollY).roundToInt()
                                    Box(
                                        modifier = Modifier
                                            .offset {
                                                IntOffset(
                                                    (targetBeat * beatPx).roundToInt(),
                                                    targetViewportY + with(density) { dragClipVertPad.roundToPx() }
                                                )
                                            }
                                            .width(clipW)
                                            .height(dragClipH)
                                            .clip(shape)
                                            .background(if (dropCompatible) clipColor.copy(alpha = 0.16f) else p.accentArm.copy(alpha = 0.14f))
                                            .border(1.5.dp, if (dropCompatible) p.accentPrimary.copy(alpha = 0.85f) else p.accentArm.copy(alpha = 0.78f), shape)
                                    )
                                }

                                val floatX = ((clip.startBeat * beatPx).toFloat() + drag.deltaX).coerceAtLeast(0f)
                                val floatY = (srcVisIdx * rowPx - lazyScrollY + drag.deltaY + with(density) { dragClipVertPad.toPx() })
                                Column(
                                    modifier = Modifier
                                        .offset { IntOffset(floatX.roundToInt(), floatY.roundToInt()) }
                                        .graphicsLayer {
                                            scaleX = 1.0f
                                            scaleY = 1.02f
                                            translationY = -3.dp.toPx()
                                            alpha = 0.94f
                                        }
                                        .width(clipW)
                                        .height(dragClipH)
                                        .shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                                        .clip(shape)
                                        .background(clipColor.copy(alpha = if (isMicroRow) 0.88f else 0.36f))
                                        .border(1.5.dp, Color.White.copy(alpha = 0.92f), shape)
                                ) {
                                    if (isMicroRow) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(clipColor.copy(alpha = 0.95f))
                                                .padding(horizontal = 6.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = clip.name,
                                                color = computeContrastingOnAccent(clipColor),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(18.dp)
                                                .background(clipColor.copy(alpha = 0.95f))
                                                .padding(horizontal = 7.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                text = clip.name,
                                                color = computeContrastingOnAccent(clipColor),
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        ClipContentPreviewCanvas(
                                            clip = clip,
                                            bpm = project.bpm,
                                            beatPx = beatPx,
                                            waveformStyle = waveformStyle,
                                            waveformDetail = waveformDetail,
                                            clipNotePreviewColorMode = clipNotePreviewColorMode,
                                            showLyrics = entry.sourceTrackType == TrackType.VOCAL || showLyricsOnMidiClips,
                                            modifier = Modifier.fillMaxSize().padding(vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Full-height Crisp Playhead Overlay (Draw-phase vsync read -> 120fps zero-recomposition!)
                        Canvas(modifier = Modifier.matchParentSize()) {
                            clipMarqueeRect?.let { r ->
                                val vpTop = r.top - lazyScrollY
                                val vpBot = r.bottom - lazyScrollY
                                val h = (vpBot - vpTop).coerceAtLeast(2f)
                                val w = (r.right - r.left).coerceAtLeast(2f)
                                val marqueeCorner = CornerRadius(p.scaledRadius(4.dp).toPx())
                                drawRoundRect(
                                    color = p.accentPrimary.copy(alpha = 0.16f),
                                    topLeft = Offset(r.left, vpTop),
                                    size = Size(w, h),
                                    cornerRadius = marqueeCorner
                                )
                                drawRoundRect(
                                    color = p.accentPrimary.copy(alpha = 0.90f),
                                    topLeft = Offset(r.left, vpTop),
                                    size = Size(w, h),
                                    cornerRadius = marqueeCorner,
                                    style = Stroke(width = 1.2.dp.toPx())
                                )
                            }
                            val x = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
                            val lineCol = if (recordingPreviews.isNotEmpty()) p.accentArm else p.playheadLine
                            drawLine(
                                color = lineCol.copy(alpha = 0.22f),
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 4.dp.toPx()
                            )
                            drawLine(
                                color = lineCol,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.6.dp.toPx()
                            )
                        }
                    }
                }
            }

            // Viewport-fixed menus (sibling of horizontalScroll so Follow Playhead NEVER drags menus!)
            ArrangementViewportMenus(
                project = project,
                beatsPerBar = beatsPerBar,
                rulerPx = rulerPx,
                fixedLoopMenu = fixedLoopMenu,
                fixedEmptyLaneMenu = fixedEmptyLaneMenu,
                fixedClipMenu = fixedClipMenu,
                onDismissLoopMenu = { fixedLoopMenu = null },
                onDismissEmptyLaneMenu = { fixedEmptyLaneMenu = null },
                onDismissClipMenu = { fixedClipMenu = null },
                checkedClipKeys = checkedClipKeys,
                hasClipClipboard = hasClipClipboard,
                missingAudioClipKeys = missingAudioClipKeys,
                hasCheckedAudioClips = hasCheckedAudioClips,
                hasCheckedMidiClips = hasCheckedMidiClips,
                hasCheckedVocalClips = hasCheckedVocalClips,
                playheadBeatProvider = playheadBeatProvider,
                onLoopDragStart = onLoopDragStart,
                onLoopRangeChange = onLoopRangeChange,
                onPasteClipsAt = onPasteClipsAt,
                onOpenPianoRoll = onOpenPianoRoll,
                onRequestRenameClip = onRequestRenameClip,
                onChangeClipsColor = onChangeClipsColor,
                onCutClips = onCutClips,
                onCopyClips = onCopyClips,
                onDuplicateClips = onDuplicateClips,
                onSplitClipsAtPlayhead = onSplitClipsAtPlayhead,
                onToggleClipsMuted = onToggleClipsMuted,
                onMergeClips = onMergeClips,
                onConvertAudioClipsToMidi = onConvertAudioClipsToMidi,
                onProcessAudioClips = onProcessAudioClips,
                onRenderMidiClipsToAudio = onRenderMidiClipsToAudio,
                onConvertMidiClipsToVocal = onConvertMidiClipsToVocal,
                onConvertAudioClipsToVocal = onConvertAudioClipsToVocal,
                onExportVocalClipsToAudio = onExportVocalClipsToAudio,
                onExportVocalClipsToMidi = onExportVocalClipsToMidi,
                onChangeClipLength = onChangeClipLength,
                onChangeClipFades = onChangeClipFades,
                onClearAllBrokenClips = onClearAllBrokenClips,
                onDeleteClips = onDeleteClips
            )
            }
        }
        if (arrEnvUi.enabled) {
            ArrangementEnvelopeBar(
                project = project,
                selectedTrack = project.tracks.getOrNull(selectedTrackIndex),
                ui = arrEnvUi,
                onUiChange = { arrEnvUi = it.syncedFor(selectedTrackIndex) },
                onChannelLanes = onChangeTrackLanes,
                onClipEnvelopes = onChangeClipEnvelopes,
                onDeviceLanes = onChangeDeviceLanes
            )
        }

        }

        // Unified Morandi Floating Clip Cut/Copy/Paste Batch Bar (only when clips are checked!)
        if (checkedClipKeys.isNotEmpty()) {
            ArrangementFloatingClipBatchBar(
                checkedClipKeys = checkedClipKeys,
                hasClipClipboard = hasClipClipboard,
                selectedTrackIndex = selectedTrackIndex,
                playheadBeatProvider = playheadBeatProvider,
                onCutClips = onCutClips,
                onCopyClips = onCopyClips,
                onPasteClipsAt = onPasteClipsAt,
                onDeleteClips = onDeleteClips,
                onClearSelections = onClearSelections,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        renameGroupBusTarget?.let { (busId, currentName) ->
            var draftName by remember(busId) { mutableStateOf(currentName) }
            fun submit() {
                val trimmed = draftName.trim()
                if (trimmed.isNotEmpty()) {
                    onRenameGroupBus(busId, trimmed)
                }
                renameGroupBusTarget = null
            }
            AlertDialog(
                onDismissRequest = { renameGroupBusTarget = null },
                containerColor = p.bgElevated,
                shape = StudioRoundedShape(20.dp),
                title = {
                    Text(s.menuRename, color = p.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                },
                text = {
                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        singleLine = true,
                        shape = StudioRoundedShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = p.textPrimary,
                            unfocusedTextColor = p.textPrimary,
                            focusedBorderColor = p.accentPrimary,
                            unfocusedBorderColor = p.borderSubtle,
                            focusedContainerColor = p.bgPanel,
                            unfocusedContainerColor = p.bgPanel
                        )
                    )
                },
                dismissButton = {
                    TextButton(onClick = { renameGroupBusTarget = null }) {
                        Text(s.cancel, color = p.textSecondary)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { submit() }) {
                        Text(s.confirm, color = p.accentPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    }
}

@Composable
private fun ArrangementSubToolbar(
    projectName: String,
    validCheckedTrackIndices: Set<Int>,
    checkedClipKeys: Set<Pair<Int, String>>,
    hasCheckedNoteClips: Boolean,
    hasCheckedMidiClips: Boolean,
    hasCheckedVocalClips: Boolean,
    hasCheckedAudioClips: Boolean,
    hasClipClipboard: Boolean,
    selectedTrackIndex: Int,
    selectedTrack: TrackModel?,
    selectedClip: MidiClipModel?,
    playheadBeatProvider: () -> Double,
    clipSnapEnabled: Boolean,
    clipGridSnap: ClipGridSnap,
    clipSelectMode: Boolean = false,
    onToggleClipSelectMode: (Boolean) -> Unit = {},
    envelopeMode: Boolean = false,
    onToggleEnvelopeMode: () -> Unit = {},
    beatWidthDp: Float,
    onBeatWidthDpChange: (Float) -> Unit,
    clampedTrackHeightDp: Float,
    isMicroRow: Boolean,
    onToggleMuteTracksBatch: (Set<Int>) -> Unit,
    onExportTracksBatch: (Set<Int>) -> Unit,
    onDeleteTracksBatch: (Set<Int>) -> Unit,
    onClearSelections: () -> Unit,
    onMergeClips: (Set<Pair<Int, String>>) -> Unit,
    onRenderMidiClipsToAudio: (Set<Pair<Int, String>>) -> Unit,
    onConvertMidiClipsToVocal: (Set<Pair<Int, String>>) -> Unit,
    onExportVocalClipsToAudio: (Set<Pair<Int, String>>) -> Unit,
    onExportVocalClipsToMidi: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToMidi: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToVocal: (Set<Pair<Int, String>>) -> Unit,
    onProcessAudioClips: (Set<Pair<Int, String>>) -> Unit,
    onCutClips: (Set<Pair<Int, String>>) -> Unit,
    onCopyClips: (Set<Pair<Int, String>>) -> Unit,
    onPasteClipsAt: (Int, Double) -> Unit,
    onSplitClipsAtPlayhead: (Set<Pair<Int, String>>) -> Unit,
    onToggleClipsMuted: (Set<Pair<Int, String>>) -> Unit,
    onDeleteClips: (Set<Pair<Int, String>>) -> Unit,
    onOpenPianoRoll: (Int, String) -> Unit,
    onToggleClipSnap: (Boolean) -> Unit,
    onChangeClipGridSnap: (ClipGridSnap) -> Unit,
    onImportAudioToTrack: (Int) -> Unit,
    onCreateClipAt: (Int, Double) -> Unit,
    onChangeTrackHeightDp: (Float) -> Unit,
    onFitTimeline: () -> Unit = {},
    toolbarTrailing: @Composable () -> Unit = {}
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val isZhUi = s.cancel == "取消" || s.appName.contains("光波")
    val toolbarScroll = rememberScrollState()
    var snapMenuOpen by remember { mutableStateOf(false) }
    var zoomMenuOpen by remember { mutableStateOf(false) }
    val compactLabelStyle = remember {
        TextStyle(
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both
            )
        )
    }
    // Trailing actions stay pinned at the right edge instead of scrolling away with the options.
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().height(34.dp)
            .background(p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.72f).coerceIn(0.32f, 0.90f)))
    ) {
        val toolbarWidth = maxWidth
        val showProjectName = toolbarWidth >= 460.dp
        val expandZoomView = toolbarWidth >= 520.dp
        val expandGridSnap = toolbarWidth >= 680.dp

        LaunchedEffect(expandGridSnap) {
            if (expandGridSnap) snapMenuOpen = false
        }
        LaunchedEffect(expandZoomView) {
            if (expandZoomView) zoomMenuOpen = false
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
    Row(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .horizontalEdgeFade(toolbarScroll)
            .horizontalScroll(toolbarScroll)
            .padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // 1. Multi-select batch action bar (pinned first when >= 2 tracks or clips are checked)
        if (validCheckedTrackIndices.size >= 2) {
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(p.roundedShape(12.dp))
                    .background(p.accentSecondary.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = s.menuSelectedCount(validCheckedTrackIndices.size),
                    color = p.accentSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onToggleMuteTracksBatch(validCheckedTrackIndices) }) { _ ->
                    Icon(Icons.Default.VolumeOff, contentDescription = s.menuBatchMuteTracks, tint = p.accentAmber, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onExportTracksBatch(validCheckedTrackIndices) }) { _ ->
                    Icon(Icons.Default.IosShare, contentDescription = s.menuMixExportTracks, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onDeleteTracksBatch(validCheckedTrackIndices) }) { _ ->
                    Icon(Icons.Default.DeleteSweep, contentDescription = s.menuDeleteSelectedTracks, tint = p.accentArm, modifier = Modifier.size(13.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = onClearSelections) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
                }
            }
        } else if (checkedClipKeys.size >= 2) {
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.accentPrimary.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = s.menuSelectedCount(checkedClipKeys.size),
                    color = p.accentPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (hasCheckedNoteClips) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onMergeClips(checkedClipKeys) }) { _ ->
                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = s.menuMergeClips, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                    }
                }
                if (hasCheckedMidiClips) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onRenderMidiClipsToAudio(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.GraphicEq, contentDescription = s.menuMidiToAudio, tint = p.accentPlay, modifier = Modifier.size(12.dp))
                    }
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onConvertMidiClipsToVocal(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = s.menuMidiToVocal, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                    }
                }
                if (hasCheckedVocalClips) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onExportVocalClipsToAudio(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.GraphicEq, contentDescription = s.menuVocalToAudio, tint = p.accentPlay, modifier = Modifier.size(12.dp))
                    }
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onExportVocalClipsToMidi(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.MusicNote, contentDescription = s.menuVocalToMidi, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                    }
                }
                if (hasCheckedAudioClips) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onConvertAudioClipsToMidi(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.MusicNote, contentDescription = s.menuAudioToMidi, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                    }
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onConvertAudioClipsToVocal(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = s.menuAudioToVocal, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                    }
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onProcessAudioClips(checkedClipKeys) }) { _ ->
                        Icon(Icons.Default.AutoFixHigh, contentDescription = s.menuAudioProcess, tint = p.accentPlay, modifier = Modifier.size(12.dp))
                    }
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onCutClips(checkedClipKeys) }) { _ ->
                    Icon(Icons.Default.ContentCut, contentDescription = s.menuCut, tint = p.textPrimary, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onCopyClips(checkedClipKeys) }) { _ ->
                    Icon(Icons.Default.ContentCopy, contentDescription = s.menuCopy, tint = p.textPrimary, modifier = Modifier.size(12.dp))
                }
                if (hasClipClipboard) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onPasteClipsAt(selectedTrackIndex, playheadBeatProvider()) }) { _ ->
                        Icon(Icons.Default.ContentPaste, contentDescription = s.menuPaste, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                    }
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onSplitClipsAtPlayhead(checkedClipKeys) }) { _ ->
                    SplitClipIcon(tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onToggleClipsMuted(checkedClipKeys) }) { _ ->
                    Icon(Icons.Default.DoNotDisturbOn, contentDescription = s.menuDeactivateClip, tint = p.accentAmber, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onDeleteClips(checkedClipKeys) }) { _ ->
                    Icon(Icons.Default.DeleteOutline, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = onClearSelections) { fg ->
                    Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
                }
            }
        }

        // 2. Core edit mode switcher (Hand / Edit / Envelope) — always visible
        Row(
            modifier = Modifier
                .height(28.dp)
                .clip(StudioRoundedShape(12.dp))
                .background(p.bgSurface)
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconToolButton(
                active = !clipSelectMode && !envelopeMode,
                activeColor = p.accentPrimary,
                width = 26.dp,
                height = 24.dp,
                cornerRadius = 10.dp,
                onClick = { onToggleClipSelectMode(false) }
            ) { fg ->
                Icon(Icons.Default.PanTool, contentDescription = s.modeHand, tint = fg, modifier = Modifier.size(11.dp))
            }
            IconToolButton(
                active = clipSelectMode && !envelopeMode,
                activeColor = p.accentPrimary,
                width = 26.dp,
                height = 24.dp,
                cornerRadius = 10.dp,
                onClick = { onToggleClipSelectMode(true) }
            ) { fg ->
                Icon(Icons.Default.NearMe, contentDescription = s.modeEdit, tint = fg, modifier = Modifier.size(11.dp))
            }
            IconToolButton(
                active = envelopeMode,
                activeColor = p.accentPlay,
                width = 26.dp,
                height = 24.dp,
                cornerRadius = 10.dp,
                onClick = { onToggleEnvelopeMode() }
            ) { fg ->
                Icon(Icons.Default.ShowChart, contentDescription = s.modeEnvelope, tint = fg, modifier = Modifier.size(11.dp))
            }
        }

        // 3. Clip grid snap group — expanded on wide screens, dropdown menu when narrow (< 680dp)
        if (expandGridSnap) {
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgSurface)
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                IconToolButton(
                    active = clipSnapEnabled && clipGridSnap != ClipGridSnap.FREE,
                    activeColor = p.accentAmber,
                    width = 26.dp,
                    height = 24.dp,
                    cornerRadius = 10.dp,
                    onClick = { onToggleClipSnap(!clipSnapEnabled) }
                ) { fg ->
                    Icon(Icons.Default.GridOn, contentDescription = s.toolbarGridSnapMenu, tint = fg, modifier = Modifier.size(11.dp))
                }
                ClipGridSnap.entries.forEach { snap ->
                    val active = clipGridSnap == snap
                    Box(
                        modifier = Modifier
                            .height(24.dp)
                            .clip(StudioRoundedShape(10.dp))
                            .background(
                                when {
                                    active && snap == ClipGridSnap.FREE -> p.accentPrimary
                                    active && clipSnapEnabled -> p.accentAmber
                                    active -> p.bgElevated
                                    else -> Color.Transparent
                                }
                            )
                            .clickable {
                                onChangeClipGridSnap(snap)
                                if (snap != ClipGridSnap.FREE && !clipSnapEnabled) onToggleClipSnap(true)
                            }
                            .padding(horizontal = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = snap.label,
                            color = when {
                                active && (snap == ClipGridSnap.FREE || clipSnapEnabled) -> p.onAccent
                                active -> p.textPrimary
                                else -> p.textSecondary
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            style = compactLabelStyle
                        )
                    }
                }
            }
        } else {
            val snapActive = clipSnapEnabled && clipGridSnap != ClipGridSnap.FREE
            val snapBg = if (snapActive) p.accentAmber.copy(alpha = 0.20f) else p.bgSurface
            val snapFg = if (snapActive) p.accentAmber else p.textSecondary
            val snapBorder = if (snapActive) p.accentAmber.copy(alpha = 0.55f) else p.borderHairline
            Box {
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                        .background(snapBg)
                        .border(0.6.dp, snapBorder, StudioRoundedShape(StudioTokens.RadiusSm))
                        .clickable { snapMenuOpen = true }
                        .padding(start = 6.dp, end = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        Icons.Default.GridOn,
                        contentDescription = s.toolbarGridSnapMenu,
                        tint = snapFg,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = clipGridSnap.label,
                        color = if (snapActive) p.accentAmber else p.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        style = compactLabelStyle
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = snapFg,
                        modifier = Modifier.size(13.dp)
                    )
                }
                StudioDropdownMenu(
                    expanded = snapMenuOpen,
                    onDismissRequest = { snapMenuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (clipSnapEnabled) {
                                    "${s.toolbarGridSnapMenu}: ${if (isZhUi) "已开启" else "On"}"
                                } else {
                                    "${s.toolbarGridSnapMenu}: ${if (isZhUi) "已关闭" else "Off"}"
                                },
                                color = if (clipSnapEnabled) p.accentAmber else p.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.GridOn,
                                contentDescription = null,
                                tint = if (clipSnapEnabled) p.accentAmber else p.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        trailingIcon = if (clipSnapEnabled) {
                            { Icon(Icons.Default.Check, null, tint = p.accentAmber, modifier = Modifier.size(14.dp)) }
                        } else null,
                        onClick = { onToggleClipSnap(!clipSnapEnabled) }
                    )
                    HorizontalDivider(color = p.borderHairline)
                    ClipGridSnap.entries.forEach { snap ->
                        val active = clipGridSnap == snap
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = snap.label,
                                    color = if (active) {
                                        if (snap == ClipGridSnap.FREE) p.accentPrimary else p.accentAmber
                                    } else p.textPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    style = compactLabelStyle
                                )
                            },
                            trailingIcon = if (active) {
                                {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (snap == ClipGridSnap.FREE) p.accentPrimary else p.accentAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else null,
                            onClick = {
                                onChangeClipGridSnap(snap)
                                if (snap != ClipGridSnap.FREE && !clipSnapEnabled) onToggleClipSnap(true)
                                snapMenuOpen = false
                            }
                        )
                    }
                }
            }
        }

        // 4. View & Zoom group — expanded on medium/wide screens, merged dropdown when narrow (< 520dp)
        if (expandZoomView) {
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgSurface)
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 24.dp, height = 24.dp)
                        .clip(CircleShape)
                        .clickable { onBeatWidthDpChange((beatWidthDp - 8f).coerceIn(18f, 88f)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ZoomOut, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                }
                StudioHorizontalSlider(
                    value = beatWidthDp,
                    valueRange = 18f..88f,
                    accentColor = p.accentPrimary,
                    onValueChange = onBeatWidthDpChange,
                    trackHeight = 4.dp,
                    modifier = Modifier.width(64.dp)
                )
                Box(
                    modifier = Modifier
                        .size(width = 24.dp, height = 24.dp)
                        .clip(CircleShape)
                        .clickable { onBeatWidthDpChange((beatWidthDp + 8f).coerceIn(18f, 88f)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.ZoomIn, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(13.dp))
                }
            }

            IconToolButton(
                width = 26.dp,
                height = 26.dp,
                cornerRadius = StudioTokens.RadiusSm,
                onClick = onFitTimeline
            ) { fg ->
                Icon(Icons.Default.FitScreen, contentDescription = s.fitView, tint = fg, modifier = Modifier.size(13.dp))
            }

            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgSurface)
                    .padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 24.dp, height = 24.dp)
                        .clip(CircleShape)
                        .clickable { onChangeTrackHeightDp((clampedTrackHeightDp - 16f).coerceIn(24f, 150f)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.UnfoldLess,
                        contentDescription = s.settingsTrackHeight,
                        tint = if (isMicroRow) p.accentPrimary else p.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                }
                StudioHorizontalSlider(
                    value = clampedTrackHeightDp,
                    valueRange = 24f..150f,
                    accentColor = p.accentSecondary,
                    onValueChange = { onChangeTrackHeightDp(it.coerceIn(24f, 150f)) },
                    trackHeight = 4.dp,
                    modifier = Modifier.width(64.dp)
                )
                Box(
                    modifier = Modifier
                        .size(width = 24.dp, height = 24.dp)
                        .clip(CircleShape)
                        .clickable { onChangeTrackHeightDp((clampedTrackHeightDp + 16f).coerceIn(24f, 150f)) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.UnfoldMore,
                        contentDescription = s.settingsTrackHeight,
                        tint = p.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        } else {
            Box {
                Row(
                    modifier = Modifier
                        .height(26.dp)
                        .clip(StudioRoundedShape(StudioTokens.RadiusSm))
                        .background(p.bgSurface)
                        .border(0.6.dp, p.borderHairline, StudioRoundedShape(StudioTokens.RadiusSm))
                        .clickable { zoomMenuOpen = true }
                        .padding(start = 6.dp, end = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        Icons.Default.ZoomIn,
                        contentDescription = s.toolbarZoomViewMenu,
                        tint = p.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        tint = p.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }
                StudioDropdownMenu(
                    expanded = zoomMenuOpen,
                    onDismissRequest = { zoomMenuOpen = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = s.toolbarZoomViewMenu,
                                color = p.textMuted,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = compactLabelStyle
                            )
                        },
                        enabled = false,
                        onClick = {}
                    )
                    HorizontalDivider(color = p.borderHairline)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isZhUi) "水平放大 (${beatWidthDp.roundToInt()} dp)" else "Zoom In (${beatWidthDp.roundToInt()} dp)",
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.ZoomIn, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                        onClick = { onBeatWidthDpChange((beatWidthDp + 8f).coerceIn(18f, 88f)) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isZhUi) "水平缩小 (${beatWidthDp.roundToInt()} dp)" else "Zoom Out (${beatWidthDp.roundToInt()} dp)",
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.ZoomOut, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                        onClick = { onBeatWidthDpChange((beatWidthDp - 8f).coerceIn(18f, 88f)) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isZhUi) "适应全曲 (${s.fitView})" else "Fit Song",
                                color = p.accentPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.FitScreen, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            onFitTimeline()
                            zoomMenuOpen = false
                        }
                    )
                    HorizontalDivider(color = p.borderHairline)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "${s.settingsTrackHeight} + (${clampedTrackHeightDp.roundToInt()} dp)",
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.UnfoldMore, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = { onChangeTrackHeightDp((clampedTrackHeightDp + 16f).coerceIn(24f, 150f)) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "${s.settingsTrackHeight} − (${clampedTrackHeightDp.roundToInt()} dp)",
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.UnfoldLess, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = { onChangeTrackHeightDp((clampedTrackHeightDp - 16f).coerceIn(24f, 150f)) }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isMicroRow) {
                                    if (isZhUi) "恢复标准轨高 (92 dp)" else "Standard Row Height (92 dp)"
                                } else {
                                    if (isZhUi) "紧凑总览轨高 (28 dp)" else "Compact Overview (28 dp)"
                                },
                                color = p.textPrimary,
                                fontSize = 12.sp,
                                style = compactLabelStyle
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.RestartAlt, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            onChangeTrackHeightDp(if (isMicroRow) 92f else 28f)
                            zoomMenuOpen = false
                        }
                    )
                }
            }
        }

        if (selectedTrack != null && !selectedTrack.isGroupTrack) {
            ElevatedIconToolButton(
                width = 26.dp,
                height = 26.dp,
                onClick = {
                    if (selectedTrack.isAudioTrack) {
                        onImportAudioToTrack(selectedTrack.index)
                    } else {
                        val nextStart = (selectedTrack.clips.maxOfOrNull { it.endBeat } ?: 0.0)
                        onCreateClipAt(selectedTrack.index, nextStart)
                    }
                }
            ) { _ ->
                Icon(
                    if (selectedTrack.isAudioTrack) Icons.Default.AudioFile else Icons.Default.LibraryAdd,
                    contentDescription = s.menuAddClip,
                    tint = p.accentPlay,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        // Single selected clip quick actions (placed after core controls so modes/snap stay anchored)
        if (validCheckedTrackIndices.size < 2 && checkedClipKeys.size < 2 && selectedTrack != null && selectedClip != null) {
            Row(
                modifier = Modifier
                    .height(28.dp)
                    .clip(StudioRoundedShape(12.dp))
                    .background(p.bgSurface)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(selectedClip.colorHex)))
                Text(
                    text = selectedClip.name,
                    color = p.textPrimary,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 90.dp)
                )
                if (!selectedClip.isAudioClip) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onOpenPianoRoll(selectedTrack.index, selectedClip.id) }) { _ ->
                        Icon(Icons.Default.EditNote, contentDescription = s.menuOpenPianoRoll, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                    }
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onCutClips(setOf(selectedTrack.index to selectedClip.id)) }) { fg ->
                    Icon(Icons.Default.ContentCut, contentDescription = s.menuCut, tint = fg, modifier = Modifier.size(12.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onCopyClips(setOf(selectedTrack.index to selectedClip.id)) }) { fg ->
                    Icon(Icons.Default.ContentCopy, contentDescription = s.menuCopy, tint = fg, modifier = Modifier.size(12.dp))
                }
                if (hasClipClipboard) {
                    IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onPasteClipsAt(selectedTrack.index, playheadBeatProvider()) }) { _ ->
                        Icon(Icons.Default.ContentPaste, contentDescription = s.menuPaste, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                    }
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onSplitClipsAtPlayhead(setOf(selectedTrack.index to selectedClip.id)) }) { _ ->
                    SplitClipIcon(tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onToggleClipsMuted(setOf(selectedTrack.index to selectedClip.id)) }) { fg ->
                    Icon(
                        if (selectedClip.muted) Icons.Default.VisibilityOff else Icons.Default.DoNotDisturbOn,
                        contentDescription = s.menuDeactivateClip,
                        tint = if (selectedClip.muted) p.accentAmber else fg,
                        modifier = Modifier.size(12.dp)
                    )
                }
                IconToolButton(width = 26.dp, height = 24.dp, cornerRadius = StudioTokens.RadiusSm, onClick = { onDeleteClips(setOf(selectedTrack.index to selectedClip.id)) }) { _ ->
                    Icon(Icons.Default.DeleteOutline, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(12.dp))
                }
            }
        }

        // 5. Project title — shown on wider viewports (>= 460dp), hidden on ultra-narrow split-screen
        if (showProjectName) {
            Text(
                text = projectName,
                color = p.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = compactLabelStyle,
                modifier = Modifier.padding(start = 2.dp, end = 4.dp).widthIn(max = 120.dp)
            )
        }
    }
    Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) { toolbarTrailing() }
        }
    }
}

@Composable
private fun ArrangementViewportMenus(
    project: DawProjectModel,
    beatsPerBar: Double,
    rulerPx: Float,
    fixedLoopMenu: FixedLoopMenuState?,
    fixedEmptyLaneMenu: FixedEmptyLaneMenuState?,
    fixedClipMenu: FixedClipMenuState?,
    onDismissLoopMenu: () -> Unit,
    onDismissEmptyLaneMenu: () -> Unit,
    onDismissClipMenu: () -> Unit,
    checkedClipKeys: Set<Pair<Int, String>>,
    hasClipClipboard: Boolean,
    missingAudioClipKeys: Set<Pair<Int, String>>,
    hasCheckedAudioClips: Boolean,
    hasCheckedMidiClips: Boolean,
    hasCheckedVocalClips: Boolean,
    playheadBeatProvider: () -> Double,
    onLoopDragStart: () -> Unit,
    onLoopRangeChange: (Double, Double) -> Unit,
    onPasteClipsAt: (Int, Double) -> Unit,
    onOpenPianoRoll: (Int, String) -> Unit,
    onRequestRenameClip: (Int, String) -> Unit,
    onChangeClipsColor: (Set<Pair<Int, String>>, Long) -> Unit,
    onCutClips: (Set<Pair<Int, String>>) -> Unit,
    onCopyClips: (Set<Pair<Int, String>>) -> Unit,
    onDuplicateClips: (Set<Pair<Int, String>>) -> Unit,
    onSplitClipsAtPlayhead: (Set<Pair<Int, String>>) -> Unit,
    onToggleClipsMuted: (Set<Pair<Int, String>>) -> Unit,
    onMergeClips: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToMidi: (Set<Pair<Int, String>>) -> Unit,
    onProcessAudioClips: (Set<Pair<Int, String>>) -> Unit,
    onRenderMidiClipsToAudio: (Set<Pair<Int, String>>) -> Unit,
    onConvertMidiClipsToVocal: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToVocal: (Set<Pair<Int, String>>) -> Unit,
    onExportVocalClipsToAudio: (Set<Pair<Int, String>>) -> Unit,
    onExportVocalClipsToMidi: (Set<Pair<Int, String>>) -> Unit,
    onChangeClipLength: (Int, String, Double) -> Unit,
    onChangeClipFades: (Int, String, Double, Double, Boolean) -> Unit,
    onClearAllBrokenClips: () -> Unit,
    onDeleteClips: (Set<Pair<Int, String>>) -> Unit
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current

    fixedLoopMenu?.let { lm ->
        val barNum = lm.barIdx + 1
        val barStartBeat = lm.barIdx * beatsPerBar
        val barEndBeat = (lm.barIdx + 1) * beatsPerBar
        val songTotalBeats = ClipArrangementOps.computeProjectLengthBeats(project)
        Box(
            modifier = Modifier
                .offset { IntOffset(lm.anchorViewportXPx.roundToInt(), rulerPx.roundToInt()) }
                .size(1.dp)
        ) {
            StudioDropdownMenu(
                expanded = true,
                onDismissRequest = onDismissLoopMenu
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            s.rulerSetRangeStart(barNum),
                            color = p.accentAmber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.FirstPage, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onDismissLoopMenu()
                        onLoopDragStart()
                        val newStart = barStartBeat
                        val newEnd = if (project.loopEndBeat <= newStart + 0.5) (newStart + beatsPerBar * 4.0) else project.loopEndBeat
                        onLoopRangeChange(newStart, newEnd)
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            s.rulerSetRangeEnd(barNum),
                            color = p.accentPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.LastPage, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onDismissLoopMenu()
                        onLoopDragStart()
                        val newEnd = barEndBeat
                        val newStart = if (project.loopStartBeat >= newEnd - 0.5) (newEnd - beatsPerBar * 4.0).coerceAtLeast(0.0) else project.loopStartBeat
                        onLoopRangeChange(newStart, newEnd)
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            s.rulerSelect4Bars(barNum, barNum + 3),
                            color = p.textPrimary,
                            fontSize = 12.sp
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.LinearScale, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onDismissLoopMenu()
                        onLoopDragStart()
                        onLoopRangeChange(barStartBeat, barStartBeat + beatsPerBar * 4.0)
                    }
                )
                HorizontalDivider(color = p.borderHairline)
                DropdownMenuItem(
                    text = { Text(s.rulerSelectFullSong, color = p.textSecondary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.SelectAll, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onDismissLoopMenu()
                        onLoopDragStart()
                        onLoopRangeChange(0.0, songTotalBeats.coerceAtLeast(beatsPerBar))
                    }
                )
            }
        }
    }

    fixedEmptyLaneMenu?.let { em ->
        if (hasClipClipboard) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(em.anchorViewportXPx.roundToInt(), em.anchorViewportYPx.roundToInt()) }
                    .size(1.dp)
            ) {
                StudioDropdownMenu(
                    expanded = true,
                    onDismissRequest = onDismissEmptyLaneMenu
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                s.menuPasteHere,
                                color = p.accentPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.ContentPaste, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp))
                        },
                        onClick = {
                            onDismissEmptyLaneMenu()
                            onPasteClipsAt(em.trackIndex, em.beat)
                        }
                    )
                }
            }
        }
    }

    fixedClipMenu?.let { cm ->
        val trk = project.tracks.getOrNull(cm.trackIndex)
        val clp = trk?.clips?.firstOrNull { it.id == cm.clipId }
        if (trk != null && clp != null) {
            val thisKey = trk.index to clp.id
            val isChecked = thisKey in checkedClipKeys
            val menuTargetKeys = if (isChecked && checkedClipKeys.size > 1) checkedClipKeys else setOf(thisKey)
            Box(
                modifier = Modifier
                    .offset { IntOffset(cm.anchorViewportXPx.roundToInt(), cm.anchorViewportYPx.roundToInt()) }
                    .size(1.dp)
            ) {
                ArrangementClipContextMenu(
                    clip = clp,
                    isVocalTrack = trk.isVocalTrack,
                    hasClipClipboard = hasClipClipboard,
                    isMissingMedia = thisKey in missingAudioClipKeys,
                    multiSelectCount = menuTargetKeys.size,
                    onDismissMenu = onDismissClipMenu,
                    onOpenEditor = { onOpenPianoRoll(trk.index, clp.id) },
                    onRename = { onRequestRenameClip(trk.index, clp.id) },
                    onColorChange = { col -> onChangeClipsColor(menuTargetKeys, col) },
                    onCut = { onCutClips(menuTargetKeys) },
                    onCopy = { onCopyClips(menuTargetKeys) },
                    onPasteAtPlayhead = { onPasteClipsAt(trk.index, playheadBeatProvider()) },
                    onDuplicate = { onDuplicateClips(menuTargetKeys) },
                    onSplitAtPlayhead = { onSplitClipsAtPlayhead(menuTargetKeys) },
                    onToggleMuted = { onToggleClipsMuted(menuTargetKeys) },
                    onMerge = { onMergeClips(menuTargetKeys) },
                    canConvertAudioToMidi = if (menuTargetKeys.size > 1) hasCheckedAudioClips else (trk.isAudioTrack || clp.isAudioClip),
                    canProcessAudio = if (menuTargetKeys.size > 1) hasCheckedAudioClips else (trk.isAudioTrack || clp.isAudioClip),
                    canRenderMidiToAudio = if (menuTargetKeys.size > 1) hasCheckedMidiClips else (trk.isMidiTrack && !clp.isAudioClip),
                    canConvertMidiToVocal = if (menuTargetKeys.size > 1) hasCheckedMidiClips else (trk.isMidiTrack && !clp.isAudioClip),
                    canConvertAudioToVocal = if (menuTargetKeys.size > 1) hasCheckedAudioClips else (trk.isAudioTrack || clp.isAudioClip),
                    canExportVocalToAudio = if (menuTargetKeys.size > 1) hasCheckedVocalClips else (trk.isVocalTrack && !clp.isAudioClip),
                    canExportVocalToMidi = if (menuTargetKeys.size > 1) hasCheckedVocalClips else (trk.isVocalTrack && !clp.isAudioClip),
                    onConvertAudioToMidi = { onConvertAudioClipsToMidi(menuTargetKeys) },
                    onProcessAudio = { onProcessAudioClips(menuTargetKeys) },
                    onRenderMidiToAudio = { onRenderMidiClipsToAudio(menuTargetKeys) },
                    onConvertMidiToVocal = { onConvertMidiClipsToVocal(menuTargetKeys) },
                    onConvertAudioToVocal = { onConvertAudioClipsToVocal(menuTargetKeys) },
                    onExportVocalToAudio = { onExportVocalClipsToAudio(menuTargetKeys) },
                    onExportVocalToMidi = { onExportVocalClipsToMidi(menuTargetKeys) },
                    onResizeLength = { len -> onChangeClipLength(trk.index, clp.id, len) },
                    onChangeFades = { fi, fo, commit -> onChangeClipFades(trk.index, clp.id, fi, fo, commit) },
                    onClearAllBrokenClips = onClearAllBrokenClips,
                    onDelete = { onDeleteClips(menuTargetKeys) }
                )
            }
        }
    }
}

@Composable
private fun ArrangementFloatingClipBatchBar(
    checkedClipKeys: Set<Pair<Int, String>>,
    hasClipClipboard: Boolean,
    selectedTrackIndex: Int,
    playheadBeatProvider: () -> Double,
    onCutClips: (Set<Pair<Int, String>>) -> Unit,
    onCopyClips: (Set<Pair<Int, String>>) -> Unit,
    onPasteClipsAt: (Int, Double) -> Unit,
    onDeleteClips: (Set<Pair<Int, String>>) -> Unit,
    onClearSelections: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val s = LocalStrings.current
    val barShape = StudioRoundedShape(18.dp)
    Row(
        modifier = modifier
            .padding(bottom = 10.dp)
            .shadow(8.dp, barShape)
            .clip(barShape)
            .background(p.bgElevated.copy(alpha = 0.96f))
            .glassBorder(barShape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = s.menuSelectedCount(checkedClipKeys.size),
            color = p.accentPrimary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Box(modifier = Modifier.width(1.dp).height(14.dp).background(p.borderHairline))
        Row(
            modifier = Modifier
                .clip(StudioRoundedShape(11.dp))
                .background(p.bgSurface)
                .clickable { onCutClips(checkedClipKeys) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.ContentCut, contentDescription = s.menuCut, tint = p.textPrimary, modifier = Modifier.size(13.dp))
            Text(s.menuCut, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
        }
        Row(
            modifier = Modifier
                .clip(StudioRoundedShape(11.dp))
                .background(p.bgSurface)
                .clickable { onCopyClips(checkedClipKeys) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Default.ContentCopy, contentDescription = s.menuCopy, tint = p.textPrimary, modifier = Modifier.size(13.dp))
            Text(s.menuCopy, color = p.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
        }
        if (hasClipClipboard) {
            Row(
                modifier = Modifier
                    .clip(StudioRoundedShape(11.dp))
                    .background(p.accentPrimary.copy(alpha = 0.18f))
                    .clickable { onPasteClipsAt(selectedTrackIndex, playheadBeatProvider()) }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = s.menuPaste, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                Text(s.menuPaste, color = p.accentPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        IconToolButton(width = 24.dp, height = 22.dp, cornerRadius = 8.dp, onClick = { onDeleteClips(checkedClipKeys) }) { _ ->
            Icon(Icons.Default.DeleteOutline, contentDescription = s.menuDelete, tint = p.accentArm, modifier = Modifier.size(13.dp))
        }
        IconToolButton(width = 22.dp, height = 22.dp, cornerRadius = 8.dp, onClick = onClearSelections) { fg ->
            Icon(Icons.Default.Close, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
        }
    }
}

@Composable
private fun TrackHeaderRow(
    track: TrackModel,
    parentGroupColor: Color?,
    groupMemberCount: Int,
    availableGroups: List<TrackModel>,
    meterProvider: () -> TrackPeakStereo,
    isSelected: Boolean,
    isChecked: Boolean,
    showCheckbox: Boolean = true,
    multiSelectCount: Int = 1,
    isDropTarget: Boolean,
    isDraggingReorder: Boolean,
    dragOffsetY: Float,
    rowHeight: Dp,
    isCollapsed: Boolean = false,
    showPan: Boolean,
    showMeters: Boolean,
    canDelete: Boolean,
    onSelect: () -> Unit,
    onToggleChecked: () -> Unit,
    onCheckSwipeStart: (Boolean) -> Unit = {},
    onCheckSwipeMoveY: (Float) -> Unit = {},
    onCheckSwipeEnd: () -> Unit = {},
    onToggleGroupCollapsed: () -> Unit,
    onAssignGroup: (String?) -> Unit,
    onReorderDragStart: () -> Unit,
    onReorderDragDelta: (Float) -> Unit,
    onReorderDragEnd: () -> Unit,
    onMixerDragStart: () -> Unit,
    doubleTapAction: ClipDoubleTapAction = ClipDoubleTapAction.TOGGLE_SELECT,
    onVolumeChange: (Float) -> Unit,
    onPanChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    onToggleArm: () -> Unit,
    onToggleMuteBatch: () -> Unit = {},
    onRename: () -> Unit,
    onColorChange: (Long) -> Unit,
    onDuplicate: () -> Unit,
    onAddClipAtPlayhead: () -> Unit,
    onExportTrack: () -> Unit,
    onExportTrackMidi: () -> Unit = {},
    onResetMixer: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val trackColor = Color(track.colorHex)
    var menuExpanded by remember { mutableStateOf(false) }

    val startReorderCb by rememberUpdatedState(onReorderDragStart)
    val deltaReorderCb by rememberUpdatedState(onReorderDragDelta)
    val endReorderCb by rememberUpdatedState(onReorderDragEnd)
    val selectCb by rememberUpdatedState(onSelect)
    val toggleCheckedCb by rememberUpdatedState(onToggleChecked)
    val toggleGroupCollapsedCb by rememberUpdatedState(onToggleGroupCollapsed)
    val latestDblAction by rememberUpdatedState(doubleTapAction)
    val latestCheckSwipeStart by rememberUpdatedState(onCheckSwipeStart)
    val latestCheckSwipeMoveY by rememberUpdatedState(onCheckSwipeMoveY)
    val latestCheckSwipeEnd by rememberUpdatedState(onCheckSwipeEnd)
    val latestIsChecked by rememberUpdatedState(isChecked)
    var lastTapMs by remember(track.index) { mutableLongStateOf(0L) }

    val isMicroRow = rowHeight <= 38.dp
    val isCompactRow = rowHeight > 38.dp && rowHeight <= 66.dp
    val cardCorner = when {
        isMicroRow -> 6.dp
        isCollapsed -> 9.dp
        isCompactRow -> 10.dp
        else -> 12.dp
    }
    val cardVertPad = when {
        isMicroRow -> 1.5.dp
        isCompactRow -> 2.dp
        else -> 3.dp
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                translationY = if (isDraggingReorder) dragOffsetY else 0f
                scaleX = if (isDraggingReorder) 1.02f else 1f
                scaleY = if (isDraggingReorder) 1.02f else 1f
                alpha = if (isDraggingReorder) 0.92f else 1f
            }
    ) {
        // Left vertical group connector bar for child tracks inside a Track Group
        if (parentGroupColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = if (isCollapsed) 1.5.dp else 7.dp)
                    .width(if (isCollapsed) 2.dp else 2.5.dp)
                    .height((rowHeight - 2.dp).coerceAtLeast(16.dp))
                    .clip(CircleShape)
                    .background(parentGroupColor.copy(alpha = 0.65f))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .padding(
                    start = when {
                        isCollapsed && parentGroupColor != null -> 5.dp
                        isCollapsed -> 3.dp
                        parentGroupColor != null -> 15.dp
                        else -> 6.dp
                    },
                    end = if (isCollapsed) 3.dp else 6.dp,
                    top = cardVertPad,
                    bottom = cardVertPad
                )
                .clip(StudioRoundedShape(cardCorner))
                .background(
                    when {
                        isDraggingReorder -> p.bgElevated
                        isDropTarget -> p.accentPrimary.copy(alpha = 0.24f)
                        isChecked -> p.accentPrimary.copy(alpha = 0.14f)
                        track.isGroupTrack -> trackColor.copy(alpha = if (isSelected) 0.22f else 0.14f)
                        isSelected -> trackColor.copy(alpha = if (p.isLight) 0.14f else 0.13f)
                        else -> p.bgCanvas.copy(alpha = if (p.isLight) 0.7f else 0.55f)
                    }
                )
                .border(
                    width = when {
                        isDraggingReorder || isDropTarget -> 1.5.dp
                        isChecked -> 1.dp
                        track.isGroupTrack || isSelected -> 0.9.dp
                        else -> 0.dp
                    },
                    color = when {
                        isDraggingReorder || isDropTarget || isChecked -> p.accentPrimary
                        track.isGroupTrack -> trackColor.copy(alpha = if (isSelected) 0.80f else 0.45f)
                        isSelected -> trackColor.copy(alpha = 0.55f)
                        else -> Color.Transparent
                    },
                    shape = StudioRoundedShape(cardCorner)
                )
                // Tap selects; Right-click opens menu; Long-press in place opens menu; Long-press + drag reorders or drops into Group!
                .pointerInput(track.index) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                event.changes.forEach { it.consume() }
                                selectCb()
                                menuExpanded = true
                            }
                        }
                    }
                }
                .pointerInput(track.index) {
                    detectTapGestures(onTap = {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs < 320L) {
                            lastTapMs = 0L
                            when (latestDblAction) {
                                ClipDoubleTapAction.TOGGLE_SELECT -> toggleCheckedCb()
                                ClipDoubleTapAction.CONTEXT_MENU,
                                ClipDoubleTapAction.OPEN_PIANO_ROLL -> {
                                    selectCb()
                                    menuExpanded = true
                                }
                            }
                        } else {
                            lastTapMs = now
                            selectCb()
                        }
                    })
                }
                .pointerInput(track.index) {
                    var totalDist = 0f
                    var dragStarted = false
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            totalDist = 0f
                            dragStarted = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDist += abs(dragAmount.x) + abs(dragAmount.y)
                            if (!dragStarted && totalDist > 12f) {
                                dragStarted = true
                                startReorderCb()
                            }
                            if (dragStarted) deltaReorderCb(dragAmount.y)
                        },
                        onDragEnd = {
                            if (dragStarted) {
                                endReorderCb()
                            } else {
                                selectCb()
                                menuExpanded = true
                            }
                        },
                        onDragCancel = {
                            if (dragStarted) endReorderCb()
                        }
                    )
                }
        ) {
            // Left Vertical Reorder Color Pill Handle
            Box(
                modifier = Modifier
                    .width(if (isCollapsed) 8.dp else if (isMicroRow) 10.dp else 14.dp)
                    .fillMaxHeight()
                    .pointerInput(track.index) {
                        detectVerticalDragGestures(
                            onDragStart = { startReorderCb() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                deltaReorderCb(dragAmount)
                            },
                            onDragEnd = { endReorderCb() },
                            onDragCancel = { endReorderCb() }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight(if (isMicroRow) 0.78f else 0.76f)
                        .clip(CircleShape)
                        .background(if (isSelected || track.isGroupTrack) trackColor else trackColor.copy(alpha = 0.65f))
                )
            }

            if (isCollapsed) {
                // Ultra-clean 40dp collapsed track rail card: type icon + track # + Mute/Solo/Arm status dots
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val typeIcon = when {
                        track.isGroupTrack -> Icons.Default.FolderCopy
                        track.isAudioTrack -> Icons.Default.GraphicEq
                        track.isVocalTrack -> Icons.Default.RecordVoiceOver
                        else -> Icons.Default.Piano
                    }
                    val typeTint = when {
                        track.isGroupTrack -> trackColor
                        track.isAudioTrack -> p.accentSecondary
                        track.isVocalTrack -> p.accentPrimary
                        isSelected -> trackColor
                        else -> p.textSecondary
                    }
                    if (rowHeight >= 46.dp) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = typeIcon,
                                contentDescription = track.name,
                                tint = typeTint,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "${track.index + 1}",
                                color = if (isSelected) p.textPrimary else p.textSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            if (track.muted || track.solo || (track.armed && !track.isGroupTrack)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (track.muted) {
                                        Box(modifier = Modifier.size(4.5.dp).clip(CircleShape).background(p.accentAmber))
                                    }
                                    if (track.solo) {
                                        Box(modifier = Modifier.size(4.5.dp).clip(CircleShape).background(p.accentSolo))
                                    }
                                    if (track.armed && !track.isGroupTrack) {
                                        Box(modifier = Modifier.size(4.5.dp).clip(CircleShape).background(p.accentArm))
                                    }
                                }
                            }
                        }
                    } else {
                        Icon(
                            imageVector = typeIcon,
                            contentDescription = track.name,
                            tint = typeTint,
                            modifier = Modifier.size(if (isMicroRow) 11.dp else 12.dp)
                        )
                        if (track.muted || track.solo || (track.armed && !track.isGroupTrack)) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 2.dp, end = 1.dp),
                                horizontalArrangement = Arrangement.spacedBy(1.5.dp)
                            ) {
                                if (track.muted) {
                                    Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(p.accentAmber))
                                }
                                if (track.solo) {
                                    Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(p.accentSolo))
                                }
                                if (track.armed && !track.isGroupTrack) {
                                    Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(p.accentArm))
                                }
                            }
                        }
                    }
                }
            } else if (isMicroRow) {
                // Single-strip multi-track overview (24dp..38dp): ZERO vertical overflow, ZERO clipping!
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (track.isGroupTrack) {
                        Box(
                            modifier = Modifier
                                .width(24.dp)
                                .fillMaxHeight()
                                .clickable { toggleGroupCollapsedCb() },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(trackColor.copy(alpha = 0.25f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (track.groupCollapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = trackColor,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }

                    if (!track.isGroupTrack && showCheckbox) {
                        TrackSwipeableCheckBadge(
                            checked = isChecked,
                            accentColor = p.accentPrimary,
                            size = 11.dp,
                            onToggle = { toggleCheckedCb() },
                            onSwipeStart = { latestCheckSwipeStart(!latestIsChecked) },
                            onSwipeMoveY = latestCheckSwipeMoveY,
                            onSwipeEnd = latestCheckSwipeEnd
                        )
                    }
                    val microIcon = when {
                        track.isGroupTrack -> Icons.Default.FolderCopy
                        track.isAudioTrack -> Icons.Default.GraphicEq
                        track.isVocalTrack -> Icons.Default.RecordVoiceOver
                        else -> Icons.Default.Piano
                    }
                    val microIconTint = when {
                        track.isGroupTrack -> trackColor
                        track.isAudioTrack -> p.accentSecondary
                        track.isVocalTrack -> p.accentPrimary
                        else -> p.textSecondary
                    }
                    Icon(
                        imageVector = microIcon,
                        contentDescription = null,
                        tint = microIconTint,
                        modifier = Modifier.size(11.dp)
                    )

                    Text(
                        text = if (track.isGroupTrack && groupMemberCount > 0) "${track.name} ($groupMemberCount)" else track.name,
                        color = p.textPrimary,
                        fontSize = 10.sp,
                        fontWeight = if (isSelected || track.isGroupTrack) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MicroTogglePill(
                            text = "M",
                            active = track.muted,
                            activeColor = p.accentAmber,
                            activeTextColor = p.onAccent,
                            onClick = onToggleMute
                        )
                        MicroTogglePill(
                            text = "S",
                            active = track.solo,
                            activeColor = p.accentSolo,
                            activeTextColor = p.onAccent,
                            onClick = onToggleSolo
                        )
                    }

                    if (showMeters) {
                        MiniHorizontalStereoMeter(
                            peaksProvider = {
                                if (track.muted) 0f to 0f else meterProvider().let { it.left to it.right }
                            },
                            modifier = Modifier.width(20.dp).height(6.dp)
                        )
                    }
                }
            } else if (isCompactRow) {
                // Sleek 2-row compact header (39dp..66dp): Name + M/S/Arm on Row 1, Slim Volume Bar on Row 2
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 5.dp, top = 3.dp, bottom = 3.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (track.isGroupTrack) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { toggleGroupCollapsedCb() },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clip(CircleShape)
                                        .background(trackColor.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (track.groupCollapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = trackColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        } else if (showCheckbox) {
                            TrackSwipeableCheckBadge(
                                checked = isChecked,
                                accentColor = p.accentPrimary,
                                size = 12.dp,
                                onToggle = { toggleCheckedCb() },
                                onSwipeStart = { latestCheckSwipeStart(!latestIsChecked) },
                                onSwipeMoveY = latestCheckSwipeMoveY,
                                onSwipeEnd = latestCheckSwipeEnd
                            )
                        }

                        if (track.isGroupTrack) {
                            Icon(Icons.Default.FolderCopy, contentDescription = null, tint = trackColor, modifier = Modifier.size(11.dp))
                        } else if (track.isAudioTrack) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(11.dp))
                        } else if (track.isVocalTrack) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(11.dp))
                        } else {
                            Icon(Icons.Default.Piano, contentDescription = null, tint = trackColor, modifier = Modifier.size(11.dp))
                        }

                        Text(
                            text = if (track.isGroupTrack && groupMemberCount > 0) "${track.name} ($groupMemberCount)" else track.name,
                            color = p.textPrimary,
                            fontSize = 10.5.sp,
                            fontWeight = if (isSelected || track.isGroupTrack) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            StudioToggle("M", track.muted, p.accentAmber, p.onAccent, width = 19.dp, height = 17.dp, onClick = onToggleMute)
                            StudioToggle("S", track.solo, p.accentSolo, p.onAccent, width = 19.dp, height = 17.dp, onClick = onToggleSolo)
                            if (!track.isGroupTrack) {
                                StudioToggle("●", track.armed, p.accentArm, Color.White, width = 19.dp, height = 17.dp, onClick = onToggleArm)
                            }
                        }
                    }

                    CompactVolumeBar(
                        volume = track.volume,
                        accentColor = trackColor,
                        barHeight = if (rowHeight < 50.dp) 9.dp else 13.dp,
                        onDragStart = onMixerDragStart,
                        onVolumeChange = onVolumeChange,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (showMeters) {
                    Box(modifier = Modifier.fillMaxHeight().padding(top = 4.dp, bottom = 4.dp, end = 5.dp)) {
                        VerticalStereoMeter(
                            peaksProvider = {
                                if (track.muted) 0f to 0f else meterProvider().let { it.left to it.right }
                            }
                        )
                    }
                }
            } else {
                // Full desktop-class mixer header (> 66dp)
                val innerVertPad = if (rowHeight < 78.dp) 5.dp else 7.dp
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = 6.dp, top = innerVertPad, bottom = innerVertPad),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Row: Group Chevron OR CheckBadge + Type Icon + Track Name + M/S/●
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (track.isGroupTrack) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable { toggleGroupCollapsedCb() },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(trackColor.copy(alpha = 0.25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (track.groupCollapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = trackColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        } else if (showCheckbox) {
                            TrackSwipeableCheckBadge(
                                checked = isChecked,
                                accentColor = p.accentPrimary,
                                size = 14.dp,
                                onToggle = { toggleCheckedCb() },
                                onSwipeStart = { latestCheckSwipeStart(!latestIsChecked) },
                                onSwipeMoveY = latestCheckSwipeMoveY,
                                onSwipeEnd = latestCheckSwipeEnd
                            )
                        }

                        if (track.isGroupTrack) {
                            Icon(Icons.Default.FolderCopy, contentDescription = null, tint = trackColor, modifier = Modifier.size(12.dp))
                        } else if (track.isAudioTrack) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = p.accentSecondary, modifier = Modifier.size(12.dp))
                        } else if (track.isVocalTrack) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(12.dp))
                        } else {
                            Icon(Icons.Default.Piano, contentDescription = null, tint = trackColor, modifier = Modifier.size(12.dp))
                        }

                        Text(
                            text = if (track.isGroupTrack && groupMemberCount > 0) "${track.name} ($groupMemberCount)" else track.name,
                            color = p.textPrimary,
                            fontSize = 11.5.sp,
                            fontWeight = if (isSelected || track.isGroupTrack) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            StudioToggle("M", track.muted, p.accentAmber, p.onAccent, onClick = onToggleMute)
                            StudioToggle("S", track.solo, p.accentSolo, p.onAccent, onClick = onToggleSolo)
                            if (!track.isGroupTrack) {
                                StudioToggle("●", track.armed, p.accentArm, Color.White, onClick = onToggleArm)
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        StudioLevelSlider(
                            volume = track.volume,
                            accentColor = trackColor,
                            onDragStart = onMixerDragStart,
                            onVolumeChange = onVolumeChange,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (showPan && rowHeight >= 76.dp) {
                            StudioPanSlider(
                                pan = track.pan,
                                accentColor = p.accentPrimary,
                                onDragStart = onMixerDragStart,
                                onPanChange = onPanChange,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (showMeters) {
                    Box(modifier = Modifier.fillMaxHeight().padding(top = innerVertPad, bottom = innerVertPad, end = 6.dp)) {
                        VerticalStereoMeter(
                            peaksProvider = {
                                if (track.muted) 0f to 0f else meterProvider().let { it.left to it.right }
                            }
                        )
                    }
                }
            }
        }

        StudioDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            if (multiSelectCount > 1) {
                // Dedicated Multi-Selected Tracks Secondary Menu: Mix & Export, Batch Mute, Group, Color, Batch Delete!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.accentPrimary.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.CheckBox, contentDescription = null, tint = p.accentPrimary, modifier = Modifier.size(14.dp))
                    Text(
                        text = s.menuSelectedCount(multiSelectCount),
                        color = p.accentPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                DropdownMenuItem(
                    text = { Text(s.menuMixExportTracks, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.IosShare, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = { menuExpanded = false; onExportTrack() }
                )
                DropdownMenuItem(
                    text = { Text(s.menuBatchMuteTracks, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.VolumeOff, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                    onClick = { menuExpanded = false; onToggleMuteBatch() }
                )
                val currentGroupId = track.mixRoute.output?.takeIf { out -> availableGroups.any { it.trackUid == out } }
                    ?: track.groupId?.takeIf { gid -> availableGroups.any { it.trackUid == gid } }
                if (availableGroups.isNotEmpty() || currentGroupId != null) {
                    HorizontalDivider(color = p.borderHairline)
                    DropdownMenuItem(
                        text = { Text(s.menuRemoveFromGroup, color = p.accentAmber, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.FolderOff, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                        onClick = { menuExpanded = false; onAssignGroup(null) }
                    )
                    availableGroups.forEach { grp ->
                        DropdownMenuItem(
                            text = { Text("${s.menuAssignGroup}: ${grp.name}", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.FolderCopy, null, tint = Color(grp.colorHex), modifier = Modifier.size(16.dp)) },
                            onClick = { menuExpanded = false; onAssignGroup(grp.trackUid) }
                        )
                    }
                }
                HorizontalDivider(color = p.borderHairline)
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    STUDIO_COLOR_SWATCHES.forEach { col ->
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(col))
                                .clickable { menuExpanded = false; onColorChange(col) }
                        )
                    }
                }
                if (canDelete) {
                    HorizontalDivider(color = p.borderHairline)
                    DropdownMenuItem(
                        text = { Text("${s.menuDeleteSelectedTracks} ($multiSelectCount)", color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.Default.DeleteSweep, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            } else {
                DropdownMenuItem(
                    text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { menuExpanded = false; onRename() }
                )
                if (!track.isGroupTrack) {
                    DropdownMenuItem(
                        text = { Text(if (track.isAudioTrack) s.fileImportAudio else s.menuAddClip, color = p.textPrimary, fontSize = 12.sp) },
                        leadingIcon = {
                            Icon(
                                if (track.isAudioTrack) Icons.Default.AudioFile else Icons.Default.LibraryAdd,
                                null,
                                tint = p.accentPlay,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        onClick = { menuExpanded = false; onAddClipAtPlayhead() }
                    )
                }
                if (!track.isGroupTrack) {
                    DropdownMenuItem(
                        text = { Text(s.menuDuplicate, color = p.textPrimary, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                        onClick = { menuExpanded = false; onDuplicate() }
                    )
                }
                val singleTrackGroupId = track.mixRoute.output?.takeIf { out -> availableGroups.any { it.trackUid == out } }
                    ?: track.groupId?.takeIf { gid -> availableGroups.any { it.trackUid == gid } }
                if (!track.isGroupTrack && (singleTrackGroupId != null || availableGroups.isNotEmpty())) {
                    HorizontalDivider(color = p.borderHairline)
                    if (singleTrackGroupId != null) {
                        DropdownMenuItem(
                            text = { Text(s.menuRemoveFromGroup, color = p.accentAmber, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.FolderOff, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                            onClick = { menuExpanded = false; onAssignGroup(null) }
                        )
                    }
                    availableGroups.filter { it.trackUid != singleTrackGroupId }.forEach { grp ->
                        DropdownMenuItem(
                            text = { Text("${s.menuAssignGroup}: ${grp.name}", color = p.textPrimary, fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.FolderCopy, null, tint = Color(grp.colorHex), modifier = Modifier.size(16.dp)) },
                            onClick = { menuExpanded = false; onAssignGroup(grp.trackUid) }
                        )
                    }
                }
                if (!track.isGroupTrack) {
                    DropdownMenuItem(
                        text = { Text(s.menuExportTrack, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                        leadingIcon = { Icon(Icons.Default.IosShare, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                        onClick = { menuExpanded = false; onExportTrack() }
                    )
                    if (!track.isAudioTrack) {
                        val isZhMenu = s.cancel == "取消"
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isZhMenu) "导出音轨 MIDI (.mid)" else "Export Track MIDI (.mid)",
                                    color = p.accentSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.MusicNote, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                            onClick = { menuExpanded = false; onExportTrackMidi() }
                        )
                    }
                }
                DropdownMenuItem(
                    text = { Text(s.menuResetMixer, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.RestartAlt, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { menuExpanded = false; onResetMixer() }
                )
                HorizontalDivider(color = p.borderHairline)
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    STUDIO_COLOR_SWATCHES.forEach { col ->
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(col))
                                .border(
                                    width = if (col == track.colorHex) 1.8.dp else 0.dp,
                                    color = if (col == track.colorHex) p.textPrimary else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { menuExpanded = false; onColorChange(col) }
                        )
                    }
                }
                if (canDelete) {
                    HorizontalDivider(color = p.borderHairline)
                    DropdownMenuItem(
                        text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun MicroTogglePill(
    text: String,
    active: Boolean,
    activeColor: Color,
    activeTextColor: Color,
    onClick: () -> Unit
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(5.dp)
    Box(
        modifier = Modifier
            .size(width = 17.dp, height = 16.dp)
            .clip(shape)
            .background(if (active) activeColor else p.bgSurface.copy(alpha = 0.85f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) activeTextColor else p.textSecondary,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun MiniHorizontalStereoMeter(
    peaksProvider: () -> Pair<Float, Float>,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    Canvas(modifier = modifier) {
        if (size.width <= 2f || size.height <= 2f) return@Canvas
        val (peakL, peakR) = peaksProvider()
        val gap = 1.2.dp.toPx()
        val chH = ((size.height - gap) / 2f).coerceAtLeast(1.5f)
        val radius = CornerRadius(chH * 0.5f)

        fun drawBar(y: Float, peak: Float) {
            val level = peak.coerceIn(0f, 1f)
            drawRoundRect(
                color = p.textMuted.copy(alpha = 0.16f),
                topLeft = Offset(0f, y),
                size = Size(size.width, chH),
                cornerRadius = radius
            )
            if (level > 0.01f) {
                val fillCol = when {
                    level >= 0.90f -> p.accentArm
                    level >= 0.72f -> p.accentAmber
                    else -> p.accentPlay
                }
                drawRoundRect(
                    color = fillCol,
                    topLeft = Offset(0f, y),
                    size = Size((size.width * level).coerceAtLeast(chH), chH),
                    cornerRadius = radius
                )
            }
        }
        drawBar(0f, peakL)
        drawBar(chH + gap, peakR)
    }
}

@Composable
private fun CompactVolumeBar(
    volume: Float,
    accentColor: Color,
    barHeight: Dp,
    onDragStart: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val maxVol = 1.25f
    val startCb by rememberUpdatedState(onDragStart)
    val volCb by rememberUpdatedState(onVolumeChange)
    val shape = StudioRoundedShape(barHeight / 2)

    Box(
        modifier = modifier
            .height(barHeight)
            .clip(shape)
            .background(p.bgSurface.copy(alpha = 0.85f))
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { startCb(); volCb(1.0f) },
                    onTap = { offset ->
                        startCb()
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        volCb(ratio * maxVol)
                    }
                )
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startCb() },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        volCb(ratio * maxVol)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 1f || size.height <= 1f) return@Canvas
            val volFrac = (volume / maxVol).coerceIn(0f, 1f)
            val unityX = (1.0f / maxVol) * size.width
            val r = CornerRadius(size.height * 0.5f)
            drawLine(
                color = p.textMuted.copy(alpha = 0.30f),
                start = Offset(unityX, 1.dp.toPx()),
                end = Offset(unityX, (size.height - 1.dp.toPx()).coerceAtLeast(1.dp.toPx())),
                strokeWidth = 1.dp.toPx()
            )
            if (volFrac > 0.005f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(accentColor.copy(alpha = 0.28f), accentColor.copy(alpha = 0.68f))
                    ),
                    size = Size(size.width * volFrac, size.height),
                    cornerRadius = r
                )
            }
            val padX = minOf(2.dp.toPx(), size.width * 0.45f)
            val handleX = (size.width * volFrac).coerceIn(padX, (size.width - padX).coerceAtLeast(padX))
            drawRoundRect(
                color = if (p.isLight) Color.White else p.textPrimary,
                topLeft = Offset(handleX - 1.dp.toPx(), 1.5.dp.toPx()),
                size = Size(2.dp.toPx(), (size.height - 3.dp.toPx()).coerceAtLeast(2.dp.toPx())),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}

@Composable
private fun TrackSwipeableCheckBadge(
    checked: Boolean,
    accentColor: Color,
    size: Dp,
    onToggle: () -> Unit,
    onSwipeStart: () -> Unit,
    onSwipeMoveY: (Float) -> Unit,
    onSwipeEnd: () -> Unit
) {
    val p = LocalStudioPalette.current
    val toggleCb by rememberUpdatedState(onToggle)
    val swipeStartCb by rememberUpdatedState(onSwipeStart)
    val swipeMoveCb by rememberUpdatedState(onSwipeMoveY)
    val swipeEndCb by rememberUpdatedState(onSwipeEnd)
    Box(
        modifier = Modifier
            .size((size.value + 8f).dp)
            .pointerInput(Unit) {
                val slopPx = 4.dp.toPx()
                val holdMs = 180L
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = android.os.SystemClock.uptimeMillis()
                    val downPos = down.position
                    var swipeStarted = false
                    var moved = false
                    down.consume()

                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        val dy = ch.position.y - downPos.y
                        val dist = (ch.position - downPos).getDistance()
                        if (dist > slopPx) moved = true
                        val heldMs = android.os.SystemClock.uptimeMillis() - downTime
                        // Press-and-hold then slide vertically enters continuous multi-select.
                        if (!swipeStarted && heldMs >= holdMs && abs(dy) > slopPx) {
                            swipeStarted = true
                            swipeStartCb()
                        }
                        if (swipeStarted) {
                            ch.consume()
                            swipeMoveCb(dy)
                        }
                        if (!ch.pressed) {
                            ch.consume()
                            if (swipeStarted) swipeEndCb() else if (!moved) toggleCb()
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(if (checked) accentColor else p.bgDeepest.copy(alpha = 0.45f))
                .border(
                    width = 1.2.dp,
                    color = if (checked) accentColor else p.textSecondary.copy(alpha = 0.55f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = p.onAccent,
                    modifier = Modifier.size((size.value * 0.68f).dp)
                )
            }
        }
    }
}

@Composable
private fun ArrangementClipDragAutoScroll(
    draggingClipsProvider: () -> DraggingClipsState?,
    visibleTracks: List<TrackModel>,
    beatPx: Float,
    rowPx: Float,
    horizontalScroll: ScrollState,
    scrollYProvider: () -> Float,
    onVerticalScrollByPx: suspend (Float) -> Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    onExpandBars: () -> Unit,
    onScrolledDelta: (Float, Float) -> Unit
) {
    val density = LocalDensity.current
    val latestDragProvider by rememberUpdatedState(draggingClipsProvider)
    val latestTracks by rememberUpdatedState(visibleTracks)
    val latestBeatPx by rememberUpdatedState(beatPx)
    val latestRowPx by rememberUpdatedState(rowPx)
    val latestScrollYProvider by rememberUpdatedState(scrollYProvider)
    val latestScrollByPx by rememberUpdatedState(onVerticalScrollByPx)
    val latestVpW by rememberUpdatedState(viewportWidthPx)
    val latestVpH by rememberUpdatedState(viewportHeightPx)
    val latestOnExpand by rememberUpdatedState(onExpandBars)
    val latestOnScrolled by rememberUpdatedState(onScrolledDelta)

    LaunchedEffect(Unit) {
        val edgeZonePx = with(density) { 46.dp.toPx() }
        val minSpeed = with(density) { 170.dp.toPx() }
        val maxSpeed = with(density) { 920.dp.toPx() }
        val frameDelayMs = 16L
        val dtSec = frameDelayMs / 1000f
        while (true) {
            delay(frameDelayMs)
            val drag = latestDragProvider() ?: continue
            val anchorClip = drag.entries.firstOrNull {
                it.sourceTrackIndex == drag.anchorTrackIndex && it.clip.id == drag.anchorClipId
            }?.clip ?: drag.entries.firstOrNull()?.clip ?: continue
            val fingerViewportX = (anchorClip.startBeat * latestBeatPx).toFloat() + drag.grabOffsetXPx + drag.deltaX - horizontalScroll.value.toFloat()
            val srcVisIdx = latestTracks.indexOfFirst { it.index == drag.anchorTrackIndex }.coerceAtLeast(0)
            val fingerViewportY = srcVisIdx * latestRowPx + drag.grabOffsetYPx + drag.deltaY - latestScrollYProvider()

            val vx = computeEdgeAutoScrollVelocityPxPerSec(
                pointerInViewportPx = fingerViewportX,
                viewportSpanPx = latestVpW,
                edgeZonePx = edgeZonePx,
                minSpeedPxPerSec = minSpeed,
                maxSpeedPxPerSec = maxSpeed
            )
            val vy = computeEdgeAutoScrollVelocityPxPerSec(
                pointerInViewportPx = fingerViewportY,
                viewportSpanPx = latestVpH,
                edgeZonePx = edgeZonePx,
                minSpeedPxPerSec = minSpeed * 0.85f,
                maxSpeedPxPerSec = maxSpeed * 0.80f
            )
            if (vx == 0f && vy == 0f) continue
            if (vx > 0f && horizontalScroll.maxValue > 0 && horizontalScroll.value >= horizontalScroll.maxValue - 280) {
                latestOnExpand()
            }
            var actualDx = 0f
            if (vx != 0f) {
                val stepX = (vx * dtSec).roundToInt().let { s -> if (s == 0) if (vx > 0f) 1 else -1 else s }
                val oldX = horizontalScroll.value
                val targetX = (oldX + stepX).coerceIn(0, horizontalScroll.maxValue)
                if (targetX != oldX) {
                    horizontalScroll.scrollTo(targetX)
                    actualDx = (horizontalScroll.value - oldX).toFloat()
                }
            }
            var actualDy = 0f
            if (vy != 0f) {
                actualDy = latestScrollByPx(vy * dtSec)
            }
            if (actualDx != 0f || actualDy != 0f) {
                latestOnScrolled(actualDx, actualDy)
            }
        }
    }
}

@Composable
private fun TimelineRuler(
    totalBars: Int,
    songTotalBeats: Double,
    beatsPerBar: Double,
    beatStep: Double,
    beatWidthDp: Float,
    loopEnabled: Boolean,
    loopStartBeat: Double,
    loopEndBeat: Double,
    playheadBeatProvider: () -> Double,
    rulerHeight: Dp,
    horizontalScroll: ScrollState? = null,
    viewportWidthPx: Int = 0,
    onExpandBars: () -> Unit = {},
    onSeekBeat: (Double) -> Unit,
    onLoopDragStart: () -> Unit,
    onLoopRangeChange: (Double, Double) -> Unit,
    onOpenLoopMenu: (barIdx: Int, rawXPx: Float) -> Unit = { _, _ -> }
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val view = LocalView.current
    val density = LocalDensity.current
    val rulerScope = rememberCoroutineScope()
    val beatPx = with(density) { beatWidthDp.dp.toPx() }
    val totalBeats = totalBars * beatsPerBar

    val latestLoopStart by rememberUpdatedState(loopStartBeat)
    val latestLoopEnd by rememberUpdatedState(loopEndBeat)
    val latestSeekCb by rememberUpdatedState(onSeekBeat)
    val latestLoopStartCb by rememberUpdatedState(onLoopDragStart)
    val latestLoopChangeCb by rememberUpdatedState(onLoopRangeChange)
    val latestOpenLoopMenuCb by rememberUpdatedState(onOpenLoopMenu)
    val latestBeatsPerBar by rememberUpdatedState(beatsPerBar)
    val latestVpW by rememberUpdatedState(viewportWidthPx.toFloat())
    val latestTotalBeats by rememberUpdatedState(totalBeats)
    val latestOnExpand by rememberUpdatedState(onExpandBars)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(rulerHeight)
            .background(p.bgPanel.copy(alpha = (p.bgPanel.alpha * 0.72f).coerceIn(0.32f, 0.90f)))
            .pointerInput(beatPx, totalBars, beatsPerBar) {
                detectTapGestures(
                    onTap = { offset ->
                        val rawBeat = (offset.x / beatPx).toDouble()
                        val snapped = (floor(rawBeat * 2.0) / 2.0).coerceAtLeast(0.0)
                        latestSeekCb(snapped)
                    },
                    onLongPress = { offset ->
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        val rawBeat = (offset.x / beatPx).toDouble().coerceAtLeast(0.0)
                        val barIdx = floor(rawBeat / latestBeatsPerBar).toInt().coerceIn(0, (totalBars - 1).coerceAtLeast(0))
                        latestOpenLoopMenuCb(barIdx, offset.x)
                    }
                )
            }
            .pointerInput(beatPx, horizontalScroll) {
                var dragMode = LoopDragMode.NONE
                var grabOffsetBeats = 0.0
                var initialLoopLen = 4.0
                var lastViewportX = Float.NaN
                var autoScrollJob: kotlinx.coroutines.Job? = null
                val edgeZonePx = 44.dp.toPx()
                val minSpeedPx = 170.dp.toPx()
                val maxSpeedPx = 920.dp.toPx()

                fun applyRulerDragAtContentX(contentX: Float) {
                    val beatAtPointer = (contentX / beatPx).toDouble()
                    when (dragMode) {
                        LoopDragMode.LEFT_EDGE -> {
                            val snapped = round(beatAtPointer).coerceIn(0.0, (latestLoopEnd - 1.0).coerceAtLeast(0.0))
                            if (abs(snapped - latestLoopStart) >= 0.01) {
                                latestLoopChangeCb(snapped, latestLoopEnd)
                            }
                        }
                        LoopDragMode.RIGHT_EDGE -> {
                            val snapped = round(beatAtPointer).coerceIn(latestLoopStart + 1.0, latestTotalBeats)
                            if (abs(snapped - latestLoopEnd) >= 0.01) {
                                latestLoopChangeCb(latestLoopStart, snapped)
                            }
                        }
                        LoopDragMode.MOVE_BODY -> {
                            val newStart = round(beatAtPointer - grabOffsetBeats).coerceAtLeast(0.0)
                            val newEnd = newStart + initialLoopLen
                            if (abs(newStart - latestLoopStart) >= 0.01) {
                                latestLoopChangeCb(newStart, newEnd)
                            }
                        }
                        LoopDragMode.NONE -> {
                            latestSeekCb(beatAtPointer.coerceAtLeast(0.0))
                        }
                    }
                }

                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        val startX = (latestLoopStart * beatPx).toFloat()
                        val endX = (latestLoopEnd * beatPx).toFloat()
                        val handleSlop = 18.dp.toPx()

                        dragMode = when {
                            abs(startOffset.x - startX) <= handleSlop -> LoopDragMode.LEFT_EDGE
                            abs(startOffset.x - endX) <= handleSlop -> LoopDragMode.RIGHT_EDGE
                            startOffset.x in startX..endX && startOffset.y <= size.height * 0.65f -> LoopDragMode.MOVE_BODY
                            else -> LoopDragMode.NONE
                        }

                        if (dragMode != LoopDragMode.NONE) {
                            latestLoopStartCb()
                            grabOffsetBeats = (startOffset.x / beatPx).toDouble() - latestLoopStart
                            initialLoopLen = (latestLoopEnd - latestLoopStart).coerceAtLeast(1.0)
                        } else {
                            val b = (startOffset.x / beatPx).toDouble().coerceAtLeast(0.0)
                            latestSeekCb(b)
                        }

                        val hScroll = horizontalScroll
                        if (hScroll != null) {
                            lastViewportX = startOffset.x - hScroll.value.toFloat()
                            autoScrollJob?.cancel()
                            autoScrollJob = rulerScope.launch {
                                runEdgeAutoScrollLoop(
                                    horizontalScroll = hScroll,
                                    viewportWidthProvider = { latestVpW },
                                    pointerViewportXProvider = { lastViewportX },
                                    edgeZonePx = edgeZonePx,
                                    minSpeedPxPerSec = minSpeedPx,
                                    maxSpeedPxPerSec = maxSpeedPx,
                                    onNearRightEnd = { latestOnExpand() },
                                    onScrolled = { _, _ ->
                                        if (lastViewportX.isFinite()) {
                                            applyRulerDragAtContentX(lastViewportX + hScroll.value.toFloat())
                                        }
                                    }
                                )
                            }
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val hScroll = horizontalScroll
                        if (hScroll != null) {
                            lastViewportX = change.position.x - hScroll.value.toFloat()
                        }
                        applyRulerDragAtContentX(change.position.x)
                    },
                    onDragEnd = {
                        autoScrollJob?.cancel()
                        autoScrollJob = null
                        lastViewportX = Float.NaN
                        dragMode = LoopDragMode.NONE
                    },
                    onDragCancel = {
                        autoScrollJob?.cancel()
                        autoScrollJob = null
                        lastViewportX = Float.NaN
                        dragMode = LoopDragMode.NONE
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (size.width <= 2f || size.height <= 2f) return@Canvas
            val loopX1 = (loopStartBeat * beatPx).toFloat().coerceIn(0f, (size.width - 2f).coerceAtLeast(0f))
            val minX2 = (loopX1 + 8f).coerceAtMost(size.width)
            val loopX2 = (loopEndBeat * beatPx).toFloat().coerceIn(minX2, size.width)
            val braceColor = if (loopEnabled) p.accentAmber else p.textMuted.copy(alpha = 0.45f)
            val braceH = 11.dp.toPx()

            drawRoundRect(
                color = braceColor.copy(alpha = if (loopEnabled) 0.28f else 0.14f),
                topLeft = Offset(loopX1, 2.dp.toPx()),
                size = Size(loopX2 - loopX1, braceH),
                cornerRadius = CornerRadius(5.dp.toPx())
            )
            drawRoundRect(
                color = braceColor,
                topLeft = Offset(loopX1, 2.dp.toPx()),
                size = Size(loopX2 - loopX1, 3.dp.toPx()),
                cornerRadius = CornerRadius(1.5.dp.toPx())
            )
            val handleW = 5.dp.toPx()
            drawRoundRect(
                color = braceColor,
                topLeft = Offset(loopX1, 2.dp.toPx()),
                size = Size(handleW, braceH),
                cornerRadius = CornerRadius(2.5.dp.toPx())
            )
            drawRoundRect(
                color = braceColor,
                topLeft = Offset((loopX2 - handleW).coerceAtLeast(loopX1), 2.dp.toPx()),
                size = Size(handleW, braceH),
                cornerRadius = CornerRadius(2.5.dp.toPx())
            )

            val totalSteps = ceil(totalBeats / beatStep).toInt()
            for (st in 0..totalSteps) {
                val beat = st * beatStep
                val x = (beat * beatPx).toFloat()
                val modBar = beat % beatsPerBar
                val isBar = modBar < 1e-3 || abs(modBar - beatsPerBar) < 1e-3
                drawLine(
                    color = if (isBar) p.gridBarLine else p.gridBeatLine,
                    start = Offset(x, if (isBar) 14.dp.toPx() else size.height * 0.72f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isBar) 1.dp.toPx() else 0.6.dp.toPx()
                )
            }

            val px = (playheadBeatProvider() * beatPx).toFloat().coerceIn(0f, size.width)
            drawCircle(color = p.playheadLine, radius = 3.5.dp.toPx(), center = Offset(px, size.height - 4.dp.toPx()))
        }

        for (bar in 0 until totalBars) {
            Text(
                text = "${bar + 1}",
                color = p.textSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.offset(x = (bar * beatsPerBar * beatWidthDp + 4.0).dp, y = 14.dp)
            )
        }
    }
}

@Composable
private fun TrackTimelineLane(
    track: TrackModel,
    groupMemberClips: List<MidiClipModel>,
    totalBars: Int,
    bpm: Double = 120.0,
    beatsPerBar: Double,
    beatStep: Double,
    beatWidthDp: Float,
    beatPx: Float,
    viewportScrollXPx: Float = 0f,
    viewportWidthPx: Float = 0f,
    horizontalScroll: ScrollState? = null,
    onExpandBars: () -> Unit = {},
    rowHeight: Dp,
    isTrackSelected: Boolean,
    isResourceDropLane: Boolean,
    isMarqueeSelecting: Boolean = false,
    showClipCheckboxes: Boolean = false,
    isMultiTouchSuppressed: () -> Boolean = { false },
    selectedClipId: String?,
    checkedClipKeys: Set<Pair<Int, String>>,
    clipDoubleTapAction: ClipDoubleTapAction,
    waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    clipNotePreviewColorMode: ClipNotePreviewColorMode = ClipNotePreviewColorMode.FOLLOW_CLIP,
    showLyricsOnMidiClips: Boolean = true,
    hasClipClipboard: Boolean = false,
    playheadBeatProvider: () -> Double = { 0.0 },
    draggingClips: DraggingClipsState?,
    contextMenuClipId: String?,
    onDismissContextMenu: () -> Unit,
    onOpenContextMenu: (String) -> Unit,
    onOpenEmptyMenu: (beat: Double, rawXPx: Float) -> Unit = { _, _ -> },
    recordingPreview: ActiveRecordingPreview?,
    vocalClipRenderProgress: Map<Pair<Int, String>, Float> = emptyMap(),
    clipLoadingProgress: Map<Pair<Int, String>, Float> = emptyMap(),
    missingAudioClipKeys: Set<Pair<Int, String>> = emptySet(),
    onClearAllBrokenClips: () -> Unit = {},
    onSelectClip: (String) -> Unit,
    onToggleClipChecked: (String) -> Unit,
    onOpenPianoRoll: (String) -> Unit,
    onDoubleTapEmptyAtBeat: (Double) -> Unit,
    onRenameClip: (String) -> Unit,
    onColorClips: (Set<Pair<Int, String>>, Long) -> Unit,
    onCutClips: (Set<Pair<Int, String>>) -> Unit = {},
    onCopyClips: (Set<Pair<Int, String>>) -> Unit = {},
    onPasteClipsAt: (Double) -> Unit = {},
    onDuplicateClips: (Set<Pair<Int, String>>) -> Unit,
    onSplitClipsAtPlayhead: (Set<Pair<Int, String>>) -> Unit,
    onToggleClipsMuted: (Set<Pair<Int, String>>) -> Unit,
    onMergeClips: (Set<Pair<Int, String>>) -> Unit,
    onConvertAudioClipsToMidi: (Set<Pair<Int, String>>) -> Unit,
    onProcessAudioClips: (Set<Pair<Int, String>>) -> Unit = {},
    onRenderMidiClipsToAudio: (Set<Pair<Int, String>>) -> Unit,
    onConvertMidiClipsToVocal: (Set<Pair<Int, String>>) -> Unit = {},
    onConvertAudioClipsToVocal: (Set<Pair<Int, String>>) -> Unit = {},
    onExportVocalClipsToMidi: (Set<Pair<Int, String>>) -> Unit = {},
    onExportVocalClipsToAudio: (Set<Pair<Int, String>>) -> Unit = {},
    hasSelectedAudioClips: Boolean,
    hasSelectedMidiClips: Boolean,
    hasSelectedVocalClips: Boolean = false,
    onResizeClip: (String, Double) -> Unit,
    onResizeActiveChanged: (Boolean) -> Unit,
    onResizeClipBounds: (String, Double, Double, Boolean) -> Unit,
    onChangeClipFades: (String, Double, Double, Boolean) -> Unit = { _, _, _, _ -> },
    onDeleteClips: (Set<Pair<Int, String>>) -> Unit,
    snapBeat: (Double) -> Double,
    onClipLongPressDragStart: (MidiClipModel, Float, Float) -> Unit,
    onClipLongPressDragDelta: (Float, Float) -> Unit,
    onClipLongPressDragEnd: () -> Unit,
    onClipLongPressDragCancel: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val latestClips by rememberUpdatedState(track.clips)
    val latestHasClipboard by rememberUpdatedState(hasClipClipboard)
    val latestSnapBeat by rememberUpdatedState(snapBeat)
    val latestOpenEmptyMenu by rememberUpdatedState(onOpenEmptyMenu)
    val latestMarqueeActive by rememberUpdatedState(isMarqueeSelecting)
    val isDropLane = isResourceDropLane ||
        (!track.isGroupTrack && draggingClips?.entries?.any {
            (it.sourceTrackType == track.trackType) &&
                (it.sourceTrackIndex + draggingClips.deltaTracks) == track.index
        } == true)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .background(
                when {
                    isDropLane -> p.accentPrimary.copy(alpha = 0.12f)
                    isTrackSelected -> p.bgCanvasAlt.copy(alpha = 0.42f)
                    track.index % 2 == 1 -> p.bgCanvasAlt.copy(alpha = 0.28f)
                    else -> Color.Transparent
                }
            )
            .pointerInput(track.index, beatPx) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                            val pos = ev.changes.firstOrNull { !it.isConsumed }?.position ?: continue
                            val rawBeat = (pos.x / beatPx).toDouble().coerceAtLeast(0.0)
                            val hitExisting = latestClips.any { rawBeat >= it.startBeat && rawBeat <= it.endBeat }
                            if (!track.isGroupTrack && latestHasClipboard && !hitExisting) {
                                ev.changes.forEach { it.consume() }
                                latestOpenEmptyMenu(latestSnapBeat(rawBeat), pos.x)
                            }
                        }
                    }
                }
            }
            .pointerInput(track.index, beatPx) {
                detectTapGestures(
                    onDoubleTap = { offset ->
                        val rawBeat = (offset.x / beatPx).toDouble().coerceAtLeast(0.0)
                        // NEVER create a new clip when double-tapping over an existing clip!
                        val hitExisting = latestClips.any { rawBeat >= it.startBeat && rawBeat <= it.endBeat }
                        if (!hitExisting) {
                            onDoubleTapEmptyAtBeat(latestSnapBeat(rawBeat))
                        }
                    },
                    onLongPress = { offset ->
                        if (!track.isGroupTrack && latestHasClipboard && !latestMarqueeActive) {
                            val rawBeat = (offset.x / beatPx).toDouble().coerceAtLeast(0.0)
                            val hitExisting = latestClips.any { rawBeat >= it.startBeat && rawBeat <= it.endBeat }
                            if (!hitExisting) {
                                latestOpenEmptyMenu(latestSnapBeat(rawBeat), offset.x)
                            }
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val totalBeats = totalBars * beatsPerBar
            val totalSteps = ceil(totalBeats / beatStep).toInt()
            for (st in 0..totalSteps) {
                val beat = st * beatStep
                val x = (beat * beatPx).toFloat()
                val modBar = beat % beatsPerBar
                val isBar = modBar < 1e-3 || abs(modBar - beatsPerBar) < 1e-3
                drawLine(
                    color = if (isBar) p.gridBarLine.copy(alpha = 0.65f) else p.gridBeatLine.copy(alpha = 0.45f),
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = if (isBar) 0.9.dp.toPx() else 0.5.dp.toPx()
                )
            }
            drawLine(
                color = p.borderHairline,
                start = Offset(0f, size.height - 0.5f),
                end = Offset(size.width, size.height - 0.5f),
                strokeWidth = 0.6.dp.toPx()
            )
            if (track.isGroupTrack && groupMemberClips.isNotEmpty()) {
                val isMicroLane = rowHeight <= 38.dp
                val vertInset = if (isMicroLane) 3.dp.toPx() else 10.dp.toPx()
                val barTop = vertInset.coerceAtMost((size.height * 0.25f).coerceAtLeast(1f))
                val barH = (size.height - barTop * 2f).coerceAtLeast(6.dp.toPx())
                val cornerR = if (isMicroLane) 3.5.dp.toPx() else 5.dp.toPx()
                for (mc in groupMemberClips) {
                    val mcColor = if (mc.muted) p.textMuted else Color(mc.colorHex)
                    val mx1 = (mc.startBeat * beatPx).toFloat().coerceIn(0f, size.width)
                    val mw = (mc.lengthBeats * beatPx).toFloat().coerceAtLeast(4.dp.toPx())
                    val clampedW = mw.coerceAtMost((size.width - mx1).coerceAtLeast(0f))
                    drawRoundRect(
                        color = mcColor.copy(alpha = if (isMicroLane) 0.42f else 0.28f),
                        topLeft = Offset(mx1, barTop),
                        size = Size(clampedW, barH),
                        cornerRadius = CornerRadius(cornerR)
                    )
                    if (!isMicroLane && clampedW > 2f) {
                        drawRoundRect(
                            color = mcColor.copy(alpha = 0.62f),
                            topLeft = Offset(mx1, barTop),
                            size = Size(clampedW, barH),
                            cornerRadius = CornerRadius(cornerR),
                            style = Stroke(width = 0.9.dp.toPx())
                        )
                    }
                }
            }
        }

        // Committed Clips
        track.clips.forEach { clip ->
            val thisKey = track.index to clip.id
            val isChecked = thisKey in checkedClipKeys
            val isBeingDragged = draggingClips?.entries?.any {
                it.sourceTrackIndex == track.index && it.clip.id == clip.id
            } == true
            val menuTargetKeys = if (isChecked && checkedClipKeys.size > 1) checkedClipKeys else setOf(thisKey)

            ArrangementClipBox(
                clip = clip,
                bpm = bpm,
                beatWidthDp = beatWidthDp,
                beatPx = beatPx,
                viewportScrollXPx = viewportScrollXPx,
                viewportWidthPx = viewportWidthPx,
                horizontalScroll = horizontalScroll,
                onExpandBars = onExpandBars,
                rowHeight = rowHeight,
                waveformStyle = waveformStyle,
                waveformDetail = waveformDetail,
                clipNotePreviewColorMode = clipNotePreviewColorMode,
                isVocalTrack = track.isVocalTrack,
                showLyricsOnMidiClips = showLyricsOnMidiClips,
                hasClipClipboard = hasClipClipboard,
                vocalRenderProgress = clipLoadingProgress[thisKey] ?: vocalClipRenderProgress[thisKey],
                isMissingMedia = thisKey in missingAudioClipKeys,
                onClearAllBrokenClips = onClearAllBrokenClips,
                isSelected = (clip.id == selectedClipId),
                isChecked = isChecked,
                showCheckbox = showClipCheckboxes || isChecked,
                isBeingDragged = isBeingDragged,
                isMultiTouchSuppressed = isMultiTouchSuppressed,
                multiSelectCount = menuTargetKeys.size,
                menuExpanded = (contextMenuClipId == clip.id),
                onDismissMenu = onDismissContextMenu,
                onOpenMenu = { onOpenContextMenu(clip.id) },
                onTap = { onSelectClip(clip.id) },
                onToggleChecked = { onToggleClipChecked(clip.id) },
                onOpenEditor = { onOpenPianoRoll(clip.id) },
                onDoubleTap = {
                    when (clipDoubleTapAction) {
                        ClipDoubleTapAction.TOGGLE_SELECT -> onToggleClipChecked(clip.id)
                        ClipDoubleTapAction.CONTEXT_MENU -> onOpenContextMenu(clip.id)
                        ClipDoubleTapAction.OPEN_PIANO_ROLL -> onOpenPianoRoll(clip.id)
                    }
                },
                onRename = { onRenameClip(clip.id) },
                onColorChange = { col -> onColorClips(menuTargetKeys, col) },
                onCut = { onCutClips(menuTargetKeys) },
                onCopy = { onCopyClips(menuTargetKeys) },
                onPasteAtPlayhead = { onPasteClipsAt(playheadBeatProvider()) },
                onDuplicate = { onDuplicateClips(menuTargetKeys) },
                onSplitAtPlayhead = { onSplitClipsAtPlayhead(menuTargetKeys) },
                onToggleMuted = { onToggleClipsMuted(menuTargetKeys) },
                onMerge = { onMergeClips(menuTargetKeys) },
                canConvertAudioToMidi = if (menuTargetKeys.size > 1) hasSelectedAudioClips else (track.isAudioTrack || clip.isAudioClip),
                canProcessAudio = if (menuTargetKeys.size > 1) hasSelectedAudioClips else (track.isAudioTrack || clip.isAudioClip),
                canRenderMidiToAudio = if (menuTargetKeys.size > 1) hasSelectedMidiClips else (track.isMidiTrack && !clip.isAudioClip),
                canConvertMidiToVocal = if (menuTargetKeys.size > 1) hasSelectedMidiClips else (track.isMidiTrack && !clip.isAudioClip),
                canConvertAudioToVocal = if (menuTargetKeys.size > 1) hasSelectedAudioClips else (track.isAudioTrack || clip.isAudioClip),
                canExportVocalToAudio = if (menuTargetKeys.size > 1) hasSelectedVocalClips else (track.isVocalTrack && !clip.isAudioClip),
                canExportVocalToMidi = if (menuTargetKeys.size > 1) hasSelectedVocalClips else (track.isVocalTrack && !clip.isAudioClip),
                onConvertAudioToMidi = { onConvertAudioClipsToMidi(menuTargetKeys) },
                onProcessAudio = { onProcessAudioClips(menuTargetKeys) },
                onRenderMidiToAudio = { onRenderMidiClipsToAudio(menuTargetKeys) },
                onConvertMidiToVocal = { onConvertMidiClipsToVocal(menuTargetKeys) },
                onConvertAudioToVocal = { onConvertAudioClipsToVocal(menuTargetKeys) },
                onExportVocalToAudio = { onExportVocalClipsToAudio(menuTargetKeys) },
                onExportVocalToMidi = { onExportVocalClipsToMidi(menuTargetKeys) },
                onResizeLength = { len -> onResizeClip(clip.id, len) },
                onResizeActiveChanged = onResizeActiveChanged,
                onResizeBounds = { newStart, newLen, commit ->
                    onResizeClipBounds(clip.id, newStart, newLen, commit)
                },
                onChangeFades = { fadeIn, fadeOut, commit ->
                    onChangeClipFades(clip.id, fadeIn, fadeOut, commit)
                },
                onDelete = { onDeleteClips(menuTargetKeys) },
                snapBeat = snapBeat,
                onLongPressDragStart = { ox, oy -> onClipLongPressDragStart(clip, ox, oy) },
                onLongPressDragDelta = onClipLongPressDragDelta,
                onLongPressDragEnd = onClipLongPressDragEnd,
                onLongPressDragCancel = onClipLongPressDragCancel
            )
        }

        // Live MIDI Recording Preview Clip
        if (recordingPreview != null) {
            val isMicroRec = rowHeight <= 38.dp
            val recVertPad = if (isMicroRec) 2.dp else 5.dp
            val recHeight = (rowHeight - recVertPad * 2).coerceAtLeast(18.dp)
            val xDp = (recordingPreview.startBeat * beatWidthDp).dp
            val lenBeats = (recordingPreview.currentEndBeat - recordingPreview.startBeat).coerceAtLeast(0.0625)
            val wDp = (lenBeats * beatWidthDp).dp
            val shape = StudioRoundedShape(if (isMicroRec) 6.dp else 10.dp)

            if (isMicroRec) {
                Box(
                    modifier = Modifier
                        .offset(x = xDp, y = recVertPad)
                        .width(wDp)
                        .height(recHeight)
                        .clip(shape)
                        .background(p.accentArm.copy(alpha = 0.86f))
                        .border(1.2.dp, p.accentArm, shape)
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "● REC",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Clip
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .offset(x = xDp, y = recVertPad)
                        .width(wDp)
                        .height(recHeight)
                        .clip(shape)
                        .background(p.accentArm.copy(alpha = 0.24f))
                        .border(1.5.dp, p.accentArm, shape)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp)
                            .background(p.accentArm.copy(alpha = 0.90f))
                            .padding(horizontal = 7.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("● REC", color = Color.White, fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                    Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 3.dp)) {
                        if (size.width <= 4f || size.height <= 4f) return@Canvas
                        if (recordingPreview.isAudioRecording) {
                            val peaks = recordingPreview.waveformPeaks
                            if (peaks.isEmpty()) return@Canvas
                            val pxPerBeat = beatWidthDp.dp.toPx()
                            // Pixel-locked fixed-grid renderer: previously drawn columns never
                            // shift or rescale as new audio buckets arrive during recording.
                            drawLiveLockedWaveform(
                                peaks = peaks,
                                bucketSec = recordingPreview.waveformPeakBucketSec,
                                bpm = bpm,
                                pxPerBeat = pxPerBeat,
                                originX = 0f,
                                drawWidth = size.width,
                                drawHeight = size.height,
                                clipColor = p.accentArm,
                                accentPrimary = p.accentPrimary,
                                accentSecondary = p.accentSecondary,
                                isLight = p.isLight,
                                gainVisual = 1.0f,
                                style = waveformStyle
                            )
                            return@Canvas
                        }
                        if (recordingPreview.notes.isEmpty()) return@Canvas
                        val minP = (recordingPreview.notes.minOf { it.pitch } - 2).coerceAtLeast(0)
                        val maxP = (recordingPreview.notes.maxOf { it.pitch } + 2).coerceAtMost(127)
                        val span = (maxP - minP).coerceAtLeast(12).toFloat()
                        val minNoteW = 3.dp.toPx().coerceAtMost(size.width)
                        val maxX1 = (size.width - minNoteW).coerceAtLeast(0f)
                        val maxY = (size.height - 3.dp.toPx()).coerceAtLeast(0f)
                        for (n in recordingPreview.notes) {
                            val x1 = ((n.startBeat / lenBeats) * size.width).toFloat().coerceIn(0f, maxX1)
                            val rawX2 = (((n.startBeat + n.durationBeats) / lenBeats) * size.width).toFloat()
                            val w = (rawX2 - x1).coerceAtLeast(minNoteW).coerceAtMost((size.width - x1).coerceAtLeast(minNoteW))
                            val y = ((1f - (n.pitch - minP) / span) * maxY).coerceIn(0f, maxY)
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(x1, y),
                                size = Size(w, 2.8.dp.toPx()),
                                cornerRadius = CornerRadius(1.5.dp.toPx())
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArrangementClipBox(
    clip: MidiClipModel,
    bpm: Double = 120.0,
    beatWidthDp: Float,
    beatPx: Float,
    viewportScrollXPx: Float = 0f,
    viewportWidthPx: Float = 0f,
    horizontalScroll: ScrollState? = null,
    onExpandBars: () -> Unit = {},
    rowHeight: Dp,
    waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    clipNotePreviewColorMode: ClipNotePreviewColorMode = ClipNotePreviewColorMode.FOLLOW_CLIP,
    isVocalTrack: Boolean = false,
    showLyricsOnMidiClips: Boolean = true,
    hasClipClipboard: Boolean = false,
    vocalRenderProgress: Float? = null,
    isMissingMedia: Boolean = false,
    onClearAllBrokenClips: () -> Unit = {},
    isSelected: Boolean,
    isChecked: Boolean,
    showCheckbox: Boolean = false,
    isBeingDragged: Boolean,
    isMultiTouchSuppressed: () -> Boolean = { false },
    multiSelectCount: Int,
    menuExpanded: Boolean,
    onDismissMenu: () -> Unit,
    onOpenMenu: () -> Unit,
    onTap: () -> Unit,
    onToggleChecked: () -> Unit,
    onOpenEditor: () -> Unit,
    onDoubleTap: () -> Unit,
    onRename: () -> Unit,
    onColorChange: (Long) -> Unit,
    onCut: () -> Unit = {},
    onCopy: () -> Unit = {},
    onPasteAtPlayhead: () -> Unit = {},
    onDuplicate: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onToggleMuted: () -> Unit,
    onMerge: () -> Unit,
    canConvertAudioToMidi: Boolean = false,
    canProcessAudio: Boolean = false,
    canRenderMidiToAudio: Boolean = false,
    canConvertMidiToVocal: Boolean = false,
    canConvertAudioToVocal: Boolean = false,
    canExportVocalToAudio: Boolean = false,
    canExportVocalToMidi: Boolean = false,
    onConvertAudioToMidi: () -> Unit = {},
    onProcessAudio: () -> Unit = {},
    onRenderMidiToAudio: () -> Unit = {},
    onConvertMidiToVocal: () -> Unit = {},
    onConvertAudioToVocal: () -> Unit = {},
    onExportVocalToAudio: () -> Unit = {},
    onExportVocalToMidi: () -> Unit = {},
    onResizeLength: (Double) -> Unit,
    onResizeActiveChanged: (Boolean) -> Unit,
    onResizeBounds: (newStartBeat: Double, newLengthBeats: Double, commit: Boolean) -> Unit,
    onChangeFades: (fadeInBeats: Double, fadeOutBeats: Double, commit: Boolean) -> Unit = { _, _, _ -> },
    onDelete: () -> Unit,
    snapBeat: (Double) -> Double,
    onLongPressDragStart: (Float, Float) -> Unit,
    onLongPressDragDelta: (Float, Float) -> Unit,
    onLongPressDragEnd: () -> Unit,
    onLongPressDragCancel: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    val rawClipColor = if (clip.muted) p.textMuted else Color(clip.colorHex)
    // Visual gain linkage (-24 dB .. +12 dB): color saturation/brightness and opacity dynamically follow clipGain!
    val clipGainDb = (20.0 * kotlin.math.log10(clip.clipGain.toDouble().coerceAtLeast(0.05))).toFloat().coerceIn(-24f, 12f)
    val gainNorm = ((clipGainDb + 24f) / 36f).coerceIn(0f, 1f) // 0.0 at -24dB, 0.667 at 0dB, 1.0 at +12dB
    val clipColor = if (clip.muted) {
        rawClipColor
    } else if (clipGainDb < -0.1f) {
        val coolMix = ((-clipGainDb) / 24f).coerceIn(0f, 1f) * 0.48f
        Color(
            red = rawClipColor.red + (0.48f - rawClipColor.red) * coolMix,
            green = rawClipColor.green + (0.51f - rawClipColor.green) * coolMix,
            blue = rawClipColor.blue + (0.56f - rawClipColor.blue) * coolMix,
            alpha = 1f
        )
    } else if (clipGainDb > 0.1f) {
        val warmBoost = (clipGainDb / 12f).coerceIn(0f, 1f) * 0.30f
        Color(
            red = (rawClipColor.red + (1.00f - rawClipColor.red) * warmBoost).coerceIn(0f, 1f),
            green = (rawClipColor.green + (0.94f - rawClipColor.green) * warmBoost).coerceIn(0f, 1f),
            blue = (rawClipColor.blue + (0.86f - rawClipColor.blue) * warmBoost).coerceIn(0f, 1f),
            alpha = 1f
        )
    } else {
        rawClipColor
    }
    val gainOpacityFactor = if (clip.muted) 1f else (0.36f + gainNorm * 0.96f).coerceIn(0.36f, 1.38f)
    val gainHeaderAlphaBoost = if (clip.muted) 1f else (0.52f + gainNorm * 0.72f).coerceIn(0.52f, 1.24f)
    val isMicroRow = rowHeight <= 38.dp
    val clipVertPad = if (isMicroRow) 2.dp else 5.dp
    val clipHeight = (rowHeight - clipVertPad * 2).coerceAtLeast(18.dp)
    val shape = StudioRoundedShape(if (isMicroRow) 6.dp else 10.dp)
    val xDp = (clip.startBeat * beatWidthDp).dp
    val wDp = (clip.lengthBeats * beatWidthDp).coerceAtLeast(42.0).dp

    val latestClip by rememberUpdatedState(clip)
    val latestResizeBounds by rememberUpdatedState(onResizeBounds)
    val latestResizeActive by rememberUpdatedState(onResizeActiveChanged)
    val latestChangeFades by rememberUpdatedState(onChangeFades)
    val latestTap by rememberUpdatedState(onTap)
    val latestDblTap by rememberUpdatedState(onDoubleTap)
    val latestOpenMenu by rememberUpdatedState(onOpenMenu)
    val latestDragStart by rememberUpdatedState(onLongPressDragStart)
    val latestDragDelta by rememberUpdatedState(onLongPressDragDelta)
    val latestDragEnd by rememberUpdatedState(onLongPressDragEnd)
    val latestDragCancel by rememberUpdatedState(onLongPressDragCancel)
    val latestMultiTouchSuppressed by rememberUpdatedState(isMultiTouchSuppressed)
    val latestSnap by rememberUpdatedState(snapBeat)
    val latestVpWidthPx by rememberUpdatedState(viewportWidthPx)
    val latestOnExpand by rememberUpdatedState(onExpandBars)
    val clipTrimScope = rememberCoroutineScope()

    var lastTapMs by remember(clip.id) { mutableLongStateOf(0L) }

    val isVocalRendering = vocalRenderProgress != null && vocalRenderProgress < 0.999f && !clip.muted
    val showMissingWarning = isMissingMedia && !isVocalRendering
    // Distinct deep crimson / scarlet warning palette — unmistakable from normal Morandi coral/red clips
    val missingCrimson = if (p.isLight) Color(0xFF9E0B18L) else Color(0xFFD91628L)
    val missingCrimsonBgTop = if (p.isLight) Color(0xFFB50E1EL) else Color(0xFF9E0A17L)
    val missingCrimsonBgBottom = if (p.isLight) Color(0xFF7D0712L) else Color(0xFF5E050DL)
    val smoothVocalProgress by animateFloatAsState(
        targetValue = (vocalRenderProgress ?: 1f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "VocalClipProgress"
    )
    val unrenderedGrayTop = Color(0xFF7A808E).copy(alpha = if (p.isLight) 0.28f else 0.34f)
    val unrenderedGrayBottom = Color(0xFF5C6270).copy(alpha = if (p.isLight) 0.22f else 0.26f)

    Box(
        modifier = Modifier
            .offset(x = xDp, y = clipVertPad)
            .alpha(
                when {
                    isBeingDragged -> 0.22f
                    clip.muted -> 0.45f
                    else -> 1f
                }
            )
    ) {
        Box(
            modifier = Modifier
                .width(wDp)
                .height(clipHeight)
                .clip(shape)
                .background(
                    when {
                        isVocalRendering -> Brush.verticalGradient(
                            colors = listOf(unrenderedGrayTop, unrenderedGrayBottom)
                        )
                        showMissingWarning -> Brush.verticalGradient(
                            colors = listOf(
                                missingCrimsonBgTop.copy(alpha = if (isMicroRow) 0.78f else 0.42f),
                                missingCrimsonBgBottom.copy(alpha = if (isMicroRow) 0.62f else 0.24f)
                            )
                        )
                        isMicroRow && isChecked -> Brush.verticalGradient(
                            colors = listOf(
                                p.accentPrimary.copy(alpha = 0.88f),
                                p.accentPrimary.copy(alpha = 0.72f)
                            )
                        )
                        isMicroRow -> Brush.verticalGradient(
                            colors = listOf(
                                clipColor.copy(alpha = ((if (isSelected) 0.94f else 0.80f) * gainHeaderAlphaBoost).coerceIn(0.32f, 0.99f)),
                                clipColor.copy(alpha = ((if (isSelected) 0.80f else 0.66f) * gainHeaderAlphaBoost).coerceIn(0.24f, 0.94f))
                            )
                        )
                        isChecked -> Brush.verticalGradient(
                            colors = listOf(
                                p.accentPrimary.copy(alpha = if (p.isLight) 0.40f else 0.44f),
                                p.accentPrimary.copy(alpha = if (p.isLight) 0.22f else 0.26f)
                            )
                        )
                        else -> Brush.verticalGradient(
                            colors = listOf(
                                clipColor.copy(alpha = ((if (isSelected) 0.34f else 0.22f) * gainOpacityFactor).coerceIn(0.08f, 0.56f)),
                                clipColor.copy(alpha = ((if (isSelected) 0.20f else 0.12f) * gainOpacityFactor).coerceIn(0.04f, 0.38f))
                            )
                        )
                    }
                )
                .border(
                    width = when {
                        isChecked -> 1.8.dp
                        showMissingWarning -> 1.6.dp
                        isSelected -> 1.4.dp
                        else -> 0.75.dp
                    },
                    color = when {
                        isChecked -> p.accentPrimary
                        showMissingWarning -> missingCrimson
                        isVocalRendering -> clipColor.copy(alpha = 0.65f)
                        isSelected -> if (p.isLight) p.textPrimary.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.90f)
                        else -> clipColor.copy(alpha = (0.65f * gainHeaderAlphaBoost).coerceIn(0.28f, 0.95f))
                    },
                    shape = shape
                )
        ) {
            // Vocaloid-style bottom-to-top colored render progress fill:
            // Unfilled upper region stays muted gray; rendered lower region fills in vibrant clip color!
            if (isVocalRendering && smoothVocalProgress > 0.005f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .fillMaxHeight(smoothVocalProgress)
                        .background(
                            Brush.verticalGradient(
                                colors = if (isMicroRow) {
                                    listOf(
                                        clipColor.copy(alpha = if (isSelected) 0.92f else 0.84f),
                                        clipColor.copy(alpha = if (isSelected) 0.78f else 0.70f)
                                    )
                                } else {
                                    listOf(
                                        clipColor.copy(alpha = if (isSelected) 0.50f else 0.40f),
                                        clipColor.copy(alpha = if (isSelected) 0.32f else 0.24f)
                                    )
                                }
                            )
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(1.5.dp)
                            .background(clipColor.copy(alpha = 0.95f))
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // Long-press lifts clip for cross-time & cross-track drag (or opens menu if released in place).
                    // Placed BEFORE the Main-pass tap detector so tap runs first on release (bottom-up in Main pass)
                    // and cancels long-press/parent TrackTimelineLane on crisp taps!
                    .pointerInput(clip.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startOffset ->
                                val vertPadPx = clipVertPad.toPx()
                                latestDragStart(startOffset.x, startOffset.y + vertPadPx)
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                latestDragDelta(dragAmount.x, dragAmount.y)
                            },
                            onDragEnd = { latestDragEnd() },
                            onDragCancel = { latestDragCancel() }
                        )
                    }
                    // Scroll-Safe Zero-Delay Clip Tap & Double-Tap on Main pass:
                    //  - Right-click opens menu immediately.
                    //  - Touch scroll/drag over a clip NEVER selects it (tracks touch slop without consuming moves).
                    //  - Child StudioCheckBadge consumes release first in Main pass -> ignored cleanly here.
                    //  - Clean tap consumes UP in Main pass BEFORE TrackTimelineLane sees it, selecting in 0ms
                    //    and triggering double-tap action on 2nd tap within 340ms!
                    .pointerInput(clip.id) {
                        val slopPx = 12.dp.toPx()
                        val maxTapMs = (viewConfiguration.longPressTimeoutMillis - 20L).coerceIn(280L, 420L)
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downPos = down.position
                            val downTime = System.currentTimeMillis()
                            var sawMultiTouch = currentEvent.changes.count { it.pressed } >= 2 || latestMultiTouchSuppressed()

                            if (currentEvent.buttons.isSecondaryPressed) {
                                down.consume()
                                latestTap()
                                latestOpenMenu()
                                return@awaitEachGesture
                            }

                            var movedBeyondSlop = false

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                if (event.changes.count { it.pressed } >= 2 || latestMultiTouchSuppressed()) {
                                    sawMultiTouch = true
                                }
                                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                if ((ch.position - downPos).getDistance() > slopPx) {
                                    movedBeyondSlop = true
                                }
                                if (!ch.pressed) {
                                    val elapsed = System.currentTimeMillis() - downTime
                                    if (!sawMultiTouch && !movedBeyondSlop && !ch.isConsumed && elapsed < maxTapMs) {
                                        ch.consume()
                                        val now = System.currentTimeMillis()
                                        latestTap()
                                        if (now - lastTapMs in 1L..340L) {
                                            lastTapMs = 0L
                                            latestDblTap()
                                        } else {
                                            lastTapMs = now
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    }
            ) {
                if (isMicroRow) {
                    // Single crisp colored strip (24dp..38dp multi-track overview):
                    // Full height = merged pill with clip name, muted/audio/vocal icon, Vocaloid % badge (no preview canvas!)
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val headerFg = computeContrastingOnAccent(clipColor)
                        if (isChecked || (showCheckbox && wDp >= 56.dp)) {
                            StudioCheckBadge(
                                checked = isChecked,
                                accentColor = p.accentPrimary,
                                size = 11.dp,
                                onToggle = onToggleChecked
                            )
                        }
                        if (clip.muted) {
                            Icon(Icons.Default.DoNotDisturbOn, contentDescription = null, tint = headerFg, modifier = Modifier.size(10.dp))
                        } else if (clip.isAudioClip) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = headerFg, modifier = Modifier.size(10.dp))
                        } else if (isVocalTrack) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = headerFg, modifier = Modifier.size(10.dp))
                        } else {
                            Icon(Icons.Default.Piano, contentDescription = null, tint = headerFg, modifier = Modifier.size(10.dp))
                        }
                        Text(
                            text = clip.name,
                            color = headerFg,
                            style = TextStyle(
                                fontSize = 9.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isVocalRendering) {
                            Spacer(Modifier.weight(1f))
                            val pct = (smoothVocalProgress * 100f).toInt().coerceIn(0, 99)
                            Text(
                                text = "$pct%",
                                color = p.textPrimary,
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.sp,
                                    lineHeight = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                modifier = Modifier
                                    .clip(StudioRoundedShape(4.dp))
                                    .background(p.bgDeepest.copy(alpha = 0.78f))
                                    .padding(horizontal = 3.5.dp, vertical = 1.dp)
                            )
                        } else if (showMissingWarning && wDp >= 78.dp) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = s.clipMissingMediaBadge,
                                color = Color.White,
                                style = TextStyle(
                                    fontSize = 7.5.sp,
                                    lineHeight = 8.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(StudioRoundedShape(4.dp))
                                    .background(missingCrimson.copy(alpha = 0.94f))
                                    .padding(horizontal = 3.5.dp, vertical = 1.dp)
                            )
                        }
                    }
                } else {
                    // Keep Clip Color Header Bar ALWAYS in clip's own color (gray-tinted with % pill while DiffSinger renders!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(19.dp)
                            .background(
                                when {
                                    isVocalRendering -> Color(0xFF7B818F).copy(alpha = 0.85f)
                                    else -> clipColor.copy(alpha = ((if (isSelected || isChecked) 0.94f else 0.78f) * gainHeaderAlphaBoost).coerceIn(0.38f, 1.0f))
                                }
                            )
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val headerFg = if (isVocalRendering) computeContrastingOnAccent(Color(0xFF7B818F)) else computeContrastingOnAccent(clipColor)
                        if (showCheckbox || isChecked) {
                            StudioCheckBadge(
                                checked = isChecked,
                                accentColor = p.accentPrimary,
                                size = 13.dp,
                                onToggle = onToggleChecked
                            )
                        }
                        if (clip.muted) {
                            Icon(Icons.Default.DoNotDisturbOn, contentDescription = null, tint = headerFg, modifier = Modifier.size(11.dp))
                        } else if (clip.isAudioClip) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = headerFg, modifier = Modifier.size(11.dp))
                        } else if (isVocalTrack) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = headerFg, modifier = Modifier.size(11.dp))
                        } else {
                            Icon(Icons.Default.Piano, contentDescription = null, tint = headerFg, modifier = Modifier.size(11.dp))
                        }
                        Text(
                            text = clip.name,
                            color = headerFg,
                            style = TextStyle(
                                fontSize = 9.5.sp,
                                lineHeight = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isVocalRendering) {
                            Spacer(Modifier.weight(1f))
                            val pct = (smoothVocalProgress * 100f).toInt().coerceIn(0, 99)
                            Text(
                                text = "$pct%",
                                color = p.textPrimary,
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.5.sp,
                                    lineHeight = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                modifier = Modifier
                                    .clip(StudioRoundedShape(4.dp))
                                    .background(p.bgDeepest.copy(alpha = 0.78f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        } else if (!clip.muted && kotlin.math.abs(clipGainDb) >= 0.45f) {
                            Spacer(Modifier.weight(1f))
                            val gainTag = if (clipGainDb > 0f) "+%.0fdB".format(clipGainDb) else "%.0fdB".format(clipGainDb)
                            Text(
                                text = gainTag,
                                color = headerFg.copy(alpha = 0.82f),
                                style = TextStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.sp,
                                    lineHeight = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                ),
                                maxLines = 1
                            )
                        }
                    }

                    if (showMissingWarning) {
                        val densityLocal = LocalDensity.current
                        val clipLeftPx = with(densityLocal) { xDp.toPx() }
                        val clipWidthPx = with(densityLocal) { wDp.toPx() }
                        val clipRightPx = clipLeftPx + clipWidthPx
                        val visLeftPx = if (viewportWidthPx > 1f) max(clipLeftPx, viewportScrollXPx) else clipLeftPx
                        val visRightPx = if (viewportWidthPx > 1f) minOf(clipRightPx, viewportScrollXPx + viewportWidthPx) else clipRightPx
                        val visSpanPx = (visRightPx - visLeftPx).coerceAtLeast(0f)
                        val visOffsetDp = with(densityLocal) { (visLeftPx - clipLeftPx).coerceAtLeast(0f).toDp() }
                        val visWidthDp = with(densityLocal) { (if (visSpanPx > 1f) visSpanPx else clipWidthPx).toDp() }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .offset(x = visOffsetDp)
                                    .width(visWidthDp)
                                    .fillMaxHeight()
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(StudioRoundedShape(6.dp))
                                        .background(missingCrimson.copy(alpha = if (p.isLight) 0.16f else 0.30f))
                                        .border(0.85.dp, missingCrimson.copy(alpha = 0.85f), StudioRoundedShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = missingCrimson, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = s.clipMissingMediaBadge,
                                        color = if (p.isLight) missingCrimson else Color(0xFFFF6B78L),
                                        style = TextStyle(
                                            fontSize = 9.5.sp,
                                            lineHeight = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else {
                        ClipContentPreviewCanvas(
                            clip = clip,
                            bpm = bpm,
                            beatPx = beatPx,
                            waveformStyle = waveformStyle,
                            waveformDetail = waveformDetail,
                            clipNotePreviewColorMode = clipNotePreviewColorMode,
                            showLyrics = isVocalTrack || showLyricsOnMidiClips,
                            modifier = Modifier.fillMaxSize().padding(vertical = 3.dp)
                        )
                    }
                }
            }

            val supportsFadeHandles = !isMicroRow && (clip.isAudioClip || isVocalTrack) && !clip.muted
            val reserveTopForFade = supportsFadeHandles && clipHeight >= 52.dp
            val handleHeight = when {
                isMicroRow -> clipHeight
                reserveTopForFade -> (clipHeight - 39.dp).coerceAtLeast(14.dp)
                else -> (clipHeight - 19.dp).coerceAtLeast(14.dp)
            }
            val handlePillH = if (isMicroRow) {
                (clipHeight - 6.dp).coerceIn(8.dp, 14.dp)
            } else {
                val maxPill = (handleHeight - 6.dp).coerceAtLeast(8.dp)
                (if (isSelected) 22.dp else 13.dp).coerceAtMost(maxPill)
            }

            // LEFT EDGE TRIM HANDLE (root-coord tracking so moving clip offset never fights local positionChange,
            // works seamlessly even when clip is glued at startBeat == 0.0!)
            val leftHandleCoordsHolder = remember(clip.id) {
                object { var coords: LayoutCoordinates? = null }
            }
            val rightHandleCoordsHolder = remember(clip.id) {
                object { var coords: LayoutCoordinates? = null }
            }
            val latestBeatPx by rememberUpdatedState(beatPx)
            val latestHorizontalScroll by rememberUpdatedState(horizontalScroll)
            val isAtTimelineStart = clip.startBeat <= 1e-4
            val leftHandleWidthDp = when {
                isMicroRow -> if (isAtTimelineStart) 14.dp else 10.dp
                isAtTimelineStart -> 24.dp
                else -> 20.dp
            }
            Box(
                modifier = Modifier
                    .align(if (isMicroRow) Alignment.CenterStart else Alignment.BottomStart)
                    .width(leftHandleWidthDp)
                    .height(handleHeight)
                    .onGloballyPositioned { coords ->
                        leftHandleCoordsHolder.coords = coords
                    }
                    .pointerInput(clip.id) {
                        val edgeZonePx = 44.dp.toPx()
                        val minSpeedPx = 170.dp.toPx()
                        val maxSpeedPx = 920.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            latestTap()
                            latestResizeActive(true)
                            var accumPx = 0f
                            val origStart = latestClip.startBeat
                            val origEnd = latestClip.endBeat
                            val hScroll = latestHorizontalScroll
                            val downScrollX = hScroll?.value?.toFloat() ?: 0f
                            val downRootX = leftHandleCoordsHolder.coords
                                ?.takeIf { it.isAttached }
                                ?.localToRoot(down.position)
                                ?.x ?: Float.NaN
                            var lastFingerViewportX = (origStart * latestBeatPx).toFloat() + down.position.x - downScrollX
                            var started = false
                            var trimAutoScrollJob: kotlinx.coroutines.Job? = null
                            fun applyLeftTrim() {
                                val curBeatPx = latestBeatPx.coerceAtLeast(1f)
                                if (!started) {
                                    started = true
                                    latestResizeBounds(origStart, latestClip.lengthBeats, true)
                                }
                                val rawStart = (origStart + (accumPx / curBeatPx).toDouble()).coerceIn(0.0, (origEnd - 0.25).coerceAtLeast(0.0))
                                val newStart = latestSnap(rawStart).coerceIn(0.0, (origEnd - 0.25).coerceAtLeast(0.0))
                                val newLen = (origEnd - newStart).coerceAtLeast(0.25)
                                latestResizeBounds(newStart, newLen, false)
                            }
                            if (hScroll != null) {
                                trimAutoScrollJob = clipTrimScope.launch {
                                    runEdgeAutoScrollLoop(
                                        horizontalScroll = hScroll,
                                        viewportWidthProvider = { latestVpWidthPx },
                                        pointerViewportXProvider = {
                                            // Avoid false left-edge auto-scroll when grabbing a clip at startBeat == 0.0
                                            if (lastFingerViewportX < edgeZonePx && accumPx >= -2f && hScroll.value <= 0) {
                                                Float.NaN
                                            } else {
                                                lastFingerViewportX
                                            }
                                        },
                                        edgeZonePx = edgeZonePx,
                                        minSpeedPxPerSec = minSpeedPx,
                                        maxSpeedPxPerSec = maxSpeedPx,
                                        onNearRightEnd = { latestOnExpand() },
                                        onScrolled = { dx, _ ->
                                            accumPx += dx
                                            applyLeftTrim()
                                        }
                                    )
                                }
                            }
                            try {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    val curScrollX = hScroll?.value?.toFloat() ?: 0f
                                    val curBeatPx = latestBeatPx.coerceAtLeast(1f)
                                    val curRootX = leftHandleCoordsHolder.coords
                                        ?.takeIf { it.isAttached }
                                        ?.localToRoot(ch.position)
                                        ?.x
                                    val nextAccumPx = if (downRootX.isFinite() && curRootX != null && curRootX.isFinite()) {
                                        (curRootX - downRootX) + (curScrollX - downScrollX)
                                    } else {
                                        val curContentX = (latestClip.startBeat * curBeatPx).toFloat() + ch.position.x
                                        curContentX - ((origStart * curBeatPx).toFloat() + down.position.x)
                                    }
                                    lastFingerViewportX = (origStart * curBeatPx).toFloat() + down.position.x + nextAccumPx - curScrollX
                                    if (abs(nextAccumPx - accumPx) > 0.1f) {
                                        ch.consume()
                                        accumPx = nextAccumPx
                                        applyLeftTrim()
                                    }
                                }
                            } finally {
                                trimAutoScrollJob?.cancel()
                                latestResizeActive(false)
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = if (isMicroRow) 2.dp else 3.dp)
                        .width(if (isMicroRow) 2.5.dp else 3.5.dp)
                        .height(handlePillH)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = if (isSelected) 0.85f else 0.30f))
                )
            }

            // RIGHT EDGE RESIZE HANDLE (eager capture + locks horizontalScroll + edge auto-scroll!)
            Box(
                modifier = Modifier
                    .align(if (isMicroRow) Alignment.CenterEnd else Alignment.BottomEnd)
                    .width(if (isMicroRow) 10.dp else 22.dp)
                    .height(handleHeight)
                    .onGloballyPositioned { coords ->
                        rightHandleCoordsHolder.coords = coords
                    }
                    .pointerInput(clip.id) {
                        val edgeZonePx = 44.dp.toPx()
                        val minSpeedPx = 170.dp.toPx()
                        val maxSpeedPx = 920.dp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            latestTap()
                            latestResizeActive(true)
                            var accumPx = 0f
                            val origStart = latestClip.startBeat
                            val origLen = latestClip.lengthBeats
                            val hScroll = latestHorizontalScroll
                            val downScrollX = hScroll?.value?.toFloat() ?: 0f
                            val downRootX = rightHandleCoordsHolder.coords
                                ?.takeIf { it.isAttached }
                                ?.localToRoot(down.position)
                                ?.x ?: Float.NaN
                            var started = false
                            var trimAutoScrollJob: kotlinx.coroutines.Job? = null
                            fun applyRightTrim() {
                                val curBeatPx = latestBeatPx.coerceAtLeast(1f)
                                if (!started) {
                                    started = true
                                    latestResizeBounds(origStart, origLen, true)
                                }
                                val rawEnd = (origStart + origLen + (accumPx / curBeatPx).toDouble()).coerceAtLeast(origStart + 0.25)
                                val snappedEnd = latestSnap(rawEnd).coerceAtLeast(origStart + 0.25)
                                val newLen = (snappedEnd - origStart).coerceAtLeast(0.25)
                                latestResizeBounds(origStart, newLen, false)
                            }
                            if (hScroll != null) {
                                trimAutoScrollJob = clipTrimScope.launch {
                                    runEdgeAutoScrollLoop(
                                        horizontalScroll = hScroll,
                                        viewportWidthProvider = { latestVpWidthPx },
                                        pointerViewportXProvider = {
                                            val edgeContentX = ((origStart + origLen) * latestBeatPx.coerceAtLeast(1f)).toFloat() + accumPx
                                            edgeContentX - hScroll.value.toFloat()
                                        },
                                        edgeZonePx = edgeZonePx,
                                        minSpeedPxPerSec = minSpeedPx,
                                        maxSpeedPxPerSec = maxSpeedPx,
                                        onNearRightEnd = { latestOnExpand() },
                                        onScrolled = { dx, _ ->
                                            accumPx += dx
                                            applyRightTrim()
                                        }
                                    )
                                }
                            }
                            try {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) break
                                    val curScrollX = hScroll?.value?.toFloat() ?: 0f
                                    val curRootX = rightHandleCoordsHolder.coords
                                        ?.takeIf { it.isAttached }
                                        ?.localToRoot(ch.position)
                                        ?.x
                                    val nextAccumPx = if (downRootX.isFinite() && curRootX != null && curRootX.isFinite()) {
                                        (curRootX - downRootX) + (curScrollX - downScrollX)
                                    } else {
                                        accumPx + ch.positionChange().x
                                    }
                                    if (abs(nextAccumPx - accumPx) > 0.1f) {
                                        ch.consume()
                                        accumPx = nextAccumPx
                                        applyRightTrim()
                                    }
                                }
                            } finally {
                                trimAutoScrollJob?.cancel()
                                latestResizeActive(false)
                            }
                        }
                    },
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .padding(end = if (isMicroRow) 2.dp else 3.dp)
                        .width(if (isMicroRow) 2.5.dp else 3.5.dp)
                        .height(handlePillH)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = if (isSelected) 0.88f else 0.35f))
                )
            }

            // TOP-LEFT & TOP-RIGHT FADE HANDLES (Audio & Vocal clips, non-micro rows)
            // Distinct high-contrast corner triangle badges right below the clip header bar,
            // with generous 24x22dp touch targets isolated from left/right edge trim handles!
            if (supportsFadeHandles) {
                var draggingFadeIn by remember(clip.id) { mutableStateOf(false) }
                var draggingFadeOut by remember(clip.id) { mutableStateOf(false) }
                val maxFadeHandleOffsetDp = (wDp - 14.dp).coerceAtLeast(0.dp)
                val fadeInOffsetDp = ((clip.fadeInBeats.coerceIn(0.0, clip.lengthBeats) * beatWidthDp).dp)
                    .coerceIn(0.dp, maxFadeHandleOffsetDp)
                val fadeOutOffsetDp = ((clip.fadeOutBeats.coerceIn(0.0, clip.lengthBeats) * beatWidthDp).dp)
                    .coerceIn(0.dp, maxFadeHandleOffsetDp)
                val fadeInActive = draggingFadeIn || clip.fadeInBeats > 0.01
                val fadeOutActive = draggingFadeOut || clip.fadeOutBeats > 0.01
                val fadeInFill = if (fadeInActive) p.accentAmber else Color.White.copy(alpha = if (isSelected) 0.96f else 0.80f)
                val fadeOutFill = if (fadeOutActive) p.accentAmber else Color.White.copy(alpha = if (isSelected) 0.96f else 0.80f)

                // Fade-In Handle (top-left below header)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = fadeInOffsetDp, y = 19.dp)
                        .size(width = 24.dp, height = 22.dp)
                        .pointerInput(clip.id, beatPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                latestTap()
                                latestResizeActive(true)
                                draggingFadeIn = true
                                var accumPx = 0f
                                val origFadeIn = latestClip.fadeInBeats
                                val origFadeOut = latestClip.fadeOutBeats
                                var started = false
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) break
                                        val dx = ch.positionChange().x
                                        if (abs(dx) > 0.1f) {
                                            ch.consume()
                                            if (!started) {
                                                started = true
                                                latestChangeFades(origFadeIn, origFadeOut, true)
                                            }
                                            accumPx += dx
                                            val maxIn = (latestClip.lengthBeats - origFadeOut).coerceAtLeast(0.0)
                                            val rawIn = (origFadeIn + (accumPx / beatPx).toDouble()).coerceIn(0.0, maxIn)
                                            val cleanIn = if (rawIn < 0.04) 0.0 else rawIn
                                            latestChangeFades(cleanIn, origFadeOut, false)
                                        }
                                    }
                                } finally {
                                    draggingFadeIn = false
                                    latestResizeActive(false)
                                }
                            }
                        },
                    contentAlignment = Alignment.TopStart
                ) {
                    Canvas(modifier = Modifier.padding(start = 1.dp, top = 1.dp).size(12.dp)) {
                        val tri = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(tri, color = fadeInFill)
                        drawPath(tri, color = computeContrastingOnAccent(fadeInFill).copy(alpha = 0.85f), style = Stroke(width = 1.1.dp.toPx()))
                    }
                }

                // Fade-Out Handle (top-right below header)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = -fadeOutOffsetDp, y = 19.dp)
                        .size(width = 24.dp, height = 22.dp)
                        .pointerInput(clip.id, beatPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                latestTap()
                                latestResizeActive(true)
                                draggingFadeOut = true
                                var accumPx = 0f
                                val origFadeIn = latestClip.fadeInBeats
                                val origFadeOut = latestClip.fadeOutBeats
                                var started = false
                                try {
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) break
                                        val dx = ch.positionChange().x
                                        if (abs(dx) > 0.1f) {
                                            ch.consume()
                                            if (!started) {
                                                started = true
                                                latestChangeFades(origFadeIn, origFadeOut, true)
                                            }
                                            accumPx += dx
                                            val maxOut = (latestClip.lengthBeats - origFadeIn).coerceAtLeast(0.0)
                                            val rawOut = (origFadeOut - (accumPx / beatPx).toDouble()).coerceIn(0.0, maxOut)
                                            val cleanOut = if (rawOut < 0.04) 0.0 else rawOut
                                            latestChangeFades(origFadeIn, cleanOut, false)
                                        }
                                    }
                                } finally {
                                    draggingFadeOut = false
                                    latestResizeActive(false)
                                }
                            }
                        },
                    contentAlignment = Alignment.TopEnd
                ) {
                    Canvas(modifier = Modifier.padding(end = 1.dp, top = 1.dp).size(12.dp)) {
                        val tri = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(size.width, size.height)
                            close()
                        }
                        drawPath(tri, color = fadeOutFill)
                        drawPath(tri, color = computeContrastingOnAccent(fadeOutFill).copy(alpha = 0.85f), style = Stroke(width = 1.1.dp.toPx()))
                    }
                }

                if (draggingFadeIn || draggingFadeOut) {
                    val label = if (draggingFadeIn) "IN %.2fb".format(clip.fadeInBeats) else "OUT %.2fb".format(clip.fadeOutBeats)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 3.dp)
                            .clip(StudioRoundedShape(5.dp))
                            .background(p.bgDeepest.copy(alpha = 0.88f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(label, color = p.accentAmber, fontFamily = FontFamily.Monospace, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ArrangementClipContextMenu(
    clip: MidiClipModel,
    isVocalTrack: Boolean,
    hasClipClipboard: Boolean,
    isMissingMedia: Boolean,
    multiSelectCount: Int,
    onDismissMenu: () -> Unit,
    onOpenEditor: () -> Unit,
    onRename: () -> Unit,
    onColorChange: (Long) -> Unit,
    onCut: () -> Unit,
    onCopy: () -> Unit,
    onPasteAtPlayhead: () -> Unit,
    onDuplicate: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onToggleMuted: () -> Unit,
    onMerge: () -> Unit,
    canConvertAudioToMidi: Boolean,
    canProcessAudio: Boolean,
    canRenderMidiToAudio: Boolean,
    canConvertMidiToVocal: Boolean,
    canConvertAudioToVocal: Boolean,
    canExportVocalToAudio: Boolean,
    canExportVocalToMidi: Boolean,
    onConvertAudioToMidi: () -> Unit,
    onProcessAudio: () -> Unit,
    onRenderMidiToAudio: () -> Unit,
    onConvertMidiToVocal: () -> Unit,
    onConvertAudioToVocal: () -> Unit,
    onExportVocalToAudio: () -> Unit,
    onExportVocalToMidi: () -> Unit,
    onResizeLength: (Double) -> Unit,
    onChangeFades: (fadeInBeats: Double, fadeOutBeats: Double, commit: Boolean) -> Unit,
    onClearAllBrokenClips: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalStrings.current
    val p = LocalStudioPalette.current
    StudioDropdownMenu(
        expanded = true,
        onDismissRequest = onDismissMenu
    ) {
            if (multiSelectCount > 1) {
                Text(
                    text = s.menuSelectedCount(multiSelectCount),
                    color = p.accentPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
                HorizontalDivider(color = p.borderHairline)
                DropdownMenuItem(
                    text = { Text(s.menuMergeClips, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.MergeType, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onMerge() }
                )
            } else {
                DropdownMenuItem(
                    text = {
                        Text(
                            if (clip.isAudioClip) s.menuEditAudioClip else s.menuOpenPianoRoll,
                            color = p.accentPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingIcon = {
                        Icon(
                            if (clip.isAudioClip) Icons.Default.GraphicEq else Icons.Default.EditNote,
                            null,
                            tint = p.accentPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    onClick = { onDismissMenu(); onOpenEditor() }
                )
                DropdownMenuItem(
                    text = { Text(s.menuRename, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.DriveFileRenameOutline, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onRename() }
                )
            }

            DropdownMenuItem(
                text = {
                    Text(
                        s.menuSplitClipAtPlayhead,
                        color = p.accentPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                },
                leadingIcon = {
                    SplitClipIcon(
                        tint = p.accentPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                },
                onClick = { onDismissMenu(); onSplitAtPlayhead() }
            )

            DropdownMenuItem(
                text = {
                    Text(
                        if (clip.muted) s.menuActivateClip else s.menuDeactivateClip,
                        color = p.accentAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                },
                leadingIcon = {
                    Icon(
                        if (clip.muted) Icons.Default.CheckCircleOutline else Icons.Default.DoNotDisturbOn,
                        null,
                        tint = p.accentAmber,
                        modifier = Modifier.size(16.dp)
                    )
                },
                onClick = { onDismissMenu(); onToggleMuted() }
            )

            DropdownMenuItem(
                text = { Text(s.menuCut, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.ContentCut, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { onDismissMenu(); onCut() }
            )

            DropdownMenuItem(
                text = { Text(s.menuCopy, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { onDismissMenu(); onCopy() }
            )

            if (hasClipClipboard) {
                DropdownMenuItem(
                    text = { Text(s.menuPaste, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                    leadingIcon = { Icon(Icons.Default.ContentPaste, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onPasteAtPlayhead() }
                )
            }

            DropdownMenuItem(
                text = { Text(s.menuDuplicate, color = p.textPrimary, fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Default.LibraryAdd, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                onClick = { onDismissMenu(); onDuplicate() }
            )

            if ((clip.isAudioClip || isVocalTrack) && (clip.fadeInBeats > 1e-4 || clip.fadeOutBeats > 1e-4)) {
                DropdownMenuItem(
                    text = { Text(s.menuResetFades, color = p.textPrimary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Gradient, null, tint = p.textSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onDismissMenu()
                        onChangeFades(0.0, 0.0, true)
                        onChangeFades(0.0, 0.0, false)
                    }
                )
            }

            if (canConvertAudioToMidi) {
                DropdownMenuItem(
                    text = { Text(s.menuAudioToMidi, color = p.accentSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.MusicNote, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onConvertAudioToMidi() }
                )
            }
            if (canConvertAudioToVocal) {
                DropdownMenuItem(
                    text = { Text(s.menuAudioToVocal, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.RecordVoiceOver, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onConvertAudioToVocal() }
                )
            }
            if (canProcessAudio) {
                DropdownMenuItem(
                    text = { Text(s.menuAudioProcess, color = p.accentPlay, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.AutoFixHigh, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onProcessAudio() }
                )
            }
            if (canRenderMidiToAudio) {
                DropdownMenuItem(
                    text = { Text(s.menuMidiToAudio, color = p.accentPlay, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onRenderMidiToAudio() }
                )
            }
            if (canConvertMidiToVocal) {
                DropdownMenuItem(
                    text = { Text(s.menuMidiToVocal, color = p.accentPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.RecordVoiceOver, null, tint = p.accentPrimary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onConvertMidiToVocal() }
                )
            }
            if (canExportVocalToAudio) {
                DropdownMenuItem(
                    text = { Text(s.menuVocalToAudio, color = p.accentPlay, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.GraphicEq, null, tint = p.accentPlay, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onExportVocalToAudio() }
                )
            }
            if (canExportVocalToMidi) {
                DropdownMenuItem(
                    text = { Text(s.menuVocalToMidi, color = p.accentSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.MusicNote, null, tint = p.accentSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onExportVocalToMidi() }
                )
            }

            if (multiSelectCount == 1) {
                HorizontalDivider(color = p.borderHairline)
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(s.menuClipLength, color = p.textMuted, fontSize = 10.sp)
                    listOf(1, 2, 4, 8).forEach { bars ->
                        val beats = bars * 4.0
                        val active = abs(clip.lengthBeats - beats) < 0.1
                        Box(
                            modifier = Modifier
                                .clip(StudioRoundedShape(6.dp))
                                .background(if (active) p.accentPrimary else p.bgSurface)
                                .clickable { onDismissMenu(); onResizeLength(beats) }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Text("${bars}B", color = if (active) p.onAccent else p.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                STUDIO_COLOR_SWATCHES.forEach { col ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(col))
                            .border(
                                width = if (col == clip.colorHex) 1.8.dp else 0.dp,
                                color = if (col == clip.colorHex) p.textPrimary else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { onDismissMenu(); onColorChange(col) }
                    )
                }
            }
            HorizontalDivider(color = p.borderHairline)
            if (isMissingMedia) {
                DropdownMenuItem(
                    text = { Text(s.menuClearAllBrokenClips, color = p.accentAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Icon(Icons.Default.CleaningServices, null, tint = p.accentAmber, modifier = Modifier.size(16.dp)) },
                    onClick = { onDismissMenu(); onClearAllBrokenClips() }
                )
            }
            DropdownMenuItem(
                text = { Text(s.menuDelete, color = p.accentArm, fontSize = 12.sp, fontWeight = FontWeight.Medium) },
                leadingIcon = { Icon(Icons.Default.DeleteOutline, null, tint = p.accentArm, modifier = Modifier.size(16.dp)) },
                onClick = { onDismissMenu(); onDelete() }
            )
        }
}

@Composable
private fun ClipContentPreviewCanvas(
    clip: MidiClipModel,
    bpm: Double = 120.0,
    beatPx: Float = 0f,
    waveformStyle: WaveformStyle = WaveformStyle.IRIDES_GLOW,
    waveformDetail: WaveformDetail = WaveformDetail.HIGH,
    clipNotePreviewColorMode: ClipNotePreviewColorMode = ClipNotePreviewColorMode.FOLLOW_CLIP,
    showLyrics: Boolean = false,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val clipColor = if (clip.muted) p.textMuted else Color(clip.colorHex)
    val lyricTextSizePx = with(density) { 9.5.sp.toPx() }
    val lyricHaloPaint = remember(lyricTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = lyricTextSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.STROKE
            strokeWidth = lyricTextSizePx * 0.24f
            strokeJoin = Paint.Join.ROUND
            color = android.graphics.Color.argb(185, 16, 18, 26)
        }
    }
    val lyricFillPaint = remember(lyricTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = lyricTextSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            style = Paint.Style.FILL
            color = android.graphics.Color.argb(245, 255, 255, 255)
        }
    }

    Canvas(modifier = modifier) {
        if (clip.lengthBeats <= 0.0) return@Canvas
        val logicalClipWidthPx = if (beatPx > 0.1f) {
            (clip.lengthBeats * beatPx).toFloat().coerceAtLeast(1f)
        } else {
            size.width.coerceAtLeast(1f)
        }
        val effPxPerBeat = if (beatPx > 0.1f) {
            beatPx
        } else {
            (size.width / clip.lengthBeats.coerceAtLeast(1e-4)).toFloat()
        }
        val clipRightPx = logicalClipWidthPx.coerceAtMost(size.width)
        val dividerCol = if (p.isLight) Color(0xFF1F2229).copy(alpha = 0.78f) else Color.White.copy(alpha = 0.88f)
        val noteBaseCol = when (clipNotePreviewColorMode) {
            ClipNotePreviewColorMode.WHITE -> Color.White.copy(alpha = 0.88f)
            ClipNotePreviewColorMode.FOLLOW_CLIP -> {
                if (clip.muted) {
                    p.textMuted.copy(alpha = 0.72f)
                } else {
                    lerp(clipColor, Color.White, if (p.isLight) 0.08f else 0.24f).copy(alpha = 0.92f)
                }
            }
        }

        fun drawClipFadeOverlay() {
            if (size.width <= 4f || size.height <= 4f) return
            val shadeColor = Color(0xFF0E1016).copy(alpha = if (p.isLight) 0.24f else 0.42f)
            val lineColor = Color.White.copy(alpha = 0.85f)
            val strokeW = 1.4.dp.toPx()
            val finBeats = clip.fadeInBeats.coerceIn(0.0, clip.lengthBeats)
            if (finBeats > 1e-4) {
                val finW = ((finBeats / clip.lengthBeats) * size.width).toFloat().coerceIn(2f, size.width)
                val shadePath = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(finW, 0f)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(shadePath, color = shadeColor)
                drawLine(lineColor, Offset(0f, size.height), Offset(finW, 0f), strokeWidth = strokeW)
            }
            val foutBeats = clip.fadeOutBeats.coerceIn(0.0, (clip.lengthBeats - finBeats).coerceAtLeast(0.0))
            if (foutBeats > 1e-4) {
                val foutW = ((foutBeats / clip.lengthBeats) * size.width).toFloat().coerceIn(2f, size.width)
                val x0 = (size.width - foutW).coerceAtLeast(0f)
                val shadePath = Path().apply {
                    moveTo(x0, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(shadePath, color = shadeColor)
                drawLine(lineColor, Offset(x0, 0f), Offset(size.width, size.height), strokeWidth = strokeW)
            }
        }

        if (clip.isAudioClip && clip.waveformPeaks.isNotEmpty() && size.width > 4f && size.height > 4f) {
            val safeBpm = bpm.coerceIn(20.0, 300.0)
            val totalDurSec = clip.audioDurationSec.coerceAtLeast(0.01)
            val clipDurSec = (clip.lengthBeats * (60.0 / safeBpm)).coerceAtLeast(0.005)
            val startSec = clip.audioOffsetSec.coerceIn(0.0, totalDurSec)
            val endSec = (startSec + clipDurSec).coerceAtMost(totalDurSec)
            val startFrac = (startSec / totalDurSec).coerceIn(0.0, 0.999)
            val endFrac = (endSec / totalDurSec).coerceIn(startFrac + 1e-4, 1.0)
            val visibleAudioRatio = if (clip.flexEnabled) {
                1.0
            } else {
                ((endSec - startSec) / clipDurSec).coerceIn(0.0, 1.0)
            }
            val audioDrawW = (logicalClipWidthPx * visibleAudioRatio.toFloat()).coerceAtMost(size.width)
            clipRect(left = 0f, top = 0f, right = clipRightPx, bottom = size.height) {
                if (audioDrawW > 2f) {
                    drawStudioWaveform(
                        peaks = clip.waveformPeaks,
                        startFrac = startFrac,
                        endFrac = endFrac,
                        originX = 0f,
                        drawWidth = audioDrawW,
                        drawHeight = size.height,
                        clipColor = clipColor,
                        accentPrimary = p.accentPrimary,
                        accentSecondary = p.accentSecondary,
                        isLight = p.isLight,
                        gainVisual = clip.clipGain.coerceIn(0.15f, 2.0f),
                        style = waveformStyle,
                        detail = waveformDetail,
                        flexEnabled = clip.flexEnabled,
                        bpm = safeBpm,
                        flexOriginalBpm = clip.flexOriginalBpm,
                        audioOffsetSec = clip.audioOffsetSec,
                        audioDurationSec = clip.audioDurationSec,
                        clipLengthBeats = clip.lengthBeats,
                        flexMarkers = clip.flexMarkers
                    )
                }
            }
            drawClipFadeOverlay()
            return@Canvas
        }

        if (clip.notes.isEmpty()) {
            drawClipFadeOverlay()
            return@Canvas
        }
        val minPitch = (clip.notes.minOf { it.pitch } - 2).coerceAtLeast(0)
        val maxPitch = (clip.notes.maxOf { it.pitch } + 2).coerceAtMost(127)
        val pitchSpan = (maxPitch - minPitch).coerceAtLeast(12).toFloat()
        val loopLen = clip.loopLengthBeats.coerceAtLeast(0.5)
        val cycles = if (clip.looping) ceil(clip.lengthBeats / loopLen).toInt() else 1
        val sortedNotes = if (showLyrics) clip.notes.sortedBy { it.startBeat } else clip.notes

        var lastLabelRightPx = -100f
        val lyricGapPx = 3.dp.toPx()
        val noteH = 2.6.dp.toPx()
        val fm = lyricFillPaint.fontMetrics
        val minBaselineY = (-fm.ascent + 1.dp.toPx()).coerceAtMost(size.height - 1.dp.toPx())
        val maxBaselineY = (size.height - fm.descent - 1.dp.toPx()).coerceAtLeast(minBaselineY)

        clipRect(left = 0f, top = 0f, right = clipRightPx, bottom = size.height) {
            for (c in 0 until cycles) {
                val origin = c * loopLen
                if (origin > 0.0 && origin < clip.lengthBeats) {
                    val lx = (origin * effPxPerBeat).toFloat()
                    if (lx < clipRightPx) {
                        drawLine(dividerCol.copy(alpha = 0.22f), Offset(lx, 0f), Offset(lx, size.height), strokeWidth = 1f)
                    }
                }
                for (n in sortedNotes) {
                    val absStart = origin + n.startBeat
                    if (absStart >= clip.lengthBeats) continue
                    val x1 = (absStart * effPxPerBeat).toFloat()
                    if (x1 >= size.width || x1 >= clipRightPx) continue
                    val absEnd = (absStart + n.durationBeats).coerceAtMost(clip.lengthBeats)
                    val x2 = (absEnd * effPxPerBeat).toFloat().coerceAtMost(clipRightPx)
                    val yNorm = 1f - ((n.pitch - minPitch) / pitchSpan)
                    val y = yNorm * (size.height - 3.dp.toPx())
                    val noteAlpha = (noteBaseCol.alpha * (0.42f + n.velocity * 0.58f)).coerceIn(0.35f, 0.98f)
                    drawRoundRect(
                        color = noteBaseCol.copy(alpha = noteAlpha),
                        topLeft = Offset(x1, y),
                        size = Size((x2 - x1).coerceAtLeast(2.dp.toPx()), noteH),
                        cornerRadius = CornerRadius(1.5.dp.toPx())
                    )

                    if (showLyrics && size.height >= 16.dp.toPx()) {
                        val lyr = n.lyric.trim()
                        if (lyr.isNotEmpty()) {
                            val labelX = x1 + 1.5.dp.toPx()
                            val textW = lyricFillPaint.measureText(lyr)
                            if (labelX >= lastLabelRightPx + lyricGapPx && labelX + textW <= clipRightPx + 2.dp.toPx()) {
                                val preferAbove = y - 2.dp.toPx()
                                val baselineY = if (preferAbove >= minBaselineY) {
                                    preferAbove.coerceIn(minBaselineY, maxBaselineY)
                                } else {
                                    (y + noteH - fm.ascent + 1.dp.toPx()).coerceIn(minBaselineY, maxBaselineY)
                                }
                                val nc = drawContext.canvas.nativeCanvas
                                nc.drawText(lyr, labelX, baselineY, lyricHaloPaint)
                                nc.drawText(lyr, labelX, baselineY, lyricFillPaint)
                                lastLabelRightPx = labelX + textW
                            }
                        }
                    }
                }
            }
        }
        drawClipFadeOverlay()
    }
}
