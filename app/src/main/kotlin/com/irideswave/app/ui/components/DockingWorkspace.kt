package com.irideswave.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.model.DockDropZone
import com.irideswave.model.DockFloatingWindow
import com.irideswave.model.DockNode
import com.irideswave.model.DockPanelId
import com.irideswave.model.DockPluginWindow
import com.irideswave.model.DockSnapshot
import com.irideswave.model.DockSplitAxis
import com.irideswave.model.DockTreeOps
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val HEADER_HEIGHT_DP = 30
private const val SPLITTER_THICKNESS_DP = 5
private const val MIN_FLOATING_W_DP = 260f
private const val MIN_FLOATING_H_DP = 150f

private sealed class DockDragSource {
    data class FromDock(val path: String) : DockDragSource()
    data class FromFloating(val windowIndex: Int) : DockDragSource()
    data class FromPlugin(val pluginKey: String) : DockDragSource()
}

private data class DockDragPayload(
    val panel: DockPanelId?,
    val pluginWindow: DockPluginWindow? = null,
    val pointer: Offset,
    val source: DockDragSource
)

private data class GutterBoundsInfo(
    val splitPath: String,
    val axis: DockSplitAxis,
    val rect: Rect
)

private data class TabChipBoundsInfo(
    val panel: DockPanelId,
    val index: Int,
    val rect: Rect
)

private sealed class DockDropTarget {
    data class DockTabStrip(
        val groupPath: String,
        val insertIndex: Int,
        val indicatorRect: Rect
    ) : DockDropTarget()

    data class FloatingTabStrip(
        val windowIndex: Int,
        val insertIndex: Int,
        val indicatorRect: Rect
    ) : DockDropTarget()

    data class GutterSplit(
        val splitPath: String,
        val axis: DockSplitAxis,
        val rect: Rect
    ) : DockDropTarget()

    data class GroupEdgeSplit(
        val groupPath: String,
        val zone: DockDropZone,
        val rect: Rect
    ) : DockDropTarget()
}

/** Icon used by dock tab strips, the panel menu and floating window title bars. */
fun dockPanelIcon(panel: DockPanelId): ImageVector = when (panel) {
    DockPanelId.LIBRARY -> Icons.Default.FolderOpen
    DockPanelId.ARRANGEMENT -> Icons.Default.GridOn
    DockPanelId.MIXER, DockPanelId.DEVICE_RACK -> Icons.Default.Tune
    DockPanelId.PIANO_ROLL -> Icons.Default.Piano
    DockPanelId.BOTTOM_DOCK -> Icons.Default.Tune
    DockPanelId.AI_ASSISTANT -> Icons.Default.AutoAwesome
}

/** Neutral placeholder shown when a docked panel has nothing to display yet. */
@Composable
fun DockPanelEmptyHint(text: String) {
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bgCanvas),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = p.textMuted, fontSize = 11.5.sp)
    }
}

/** Shared content for the top-bar "Workspace Panels" menu. */
@Composable
fun ColumnScope.DockPanelsMenuContent(
    snapshot: DockSnapshot,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    onTogglePanel: (DockPanelId) -> Unit,
    onResetLayout: () -> Unit,
    isPanelVisibleOverride: ((DockPanelId) -> Boolean)? = null
) {
    val p = LocalStudioPalette.current
    val s = com.irideswave.app.ui.i18n.LocalStrings.current
    Text(
        text = s.dockWorkspacePanelsMenu,
        color = p.textMuted,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
    )
    DockPanelId.visibleOrder.forEach { panel ->
        val visible = isPanelVisibleOverride?.invoke(panel) ?: snapshot.isVisible(panel)
        DropdownMenuItem(
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            iconOf(panel),
                            null,
                            tint = if (visible) p.accentPrimary else p.textMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = titleOf(panel),
                            color = if (visible) p.textPrimary else p.textMuted,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (visible) {
                        Icon(Icons.Default.Check, null, tint = p.accentPrimary, modifier = Modifier.size(13.dp))
                    }
                }
            },
            onClick = { onTogglePanel(panel) }
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp, horizontal = 10.dp)
            .height(0.6.dp)
            .background(p.borderHairline)
    )
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Default.RestartAlt, null, tint = p.textSecondary, modifier = Modifier.size(14.dp))
                Text(text = s.settingsDockResetLayout, color = p.textPrimary, fontSize = 11.5.sp)
            }
        },
        onClick = { onResetLayout() }
    )
}

/**
 * Holds one [movableContentOf] instance per core panel so re-docking / floating / maximizing
 * never destroys internal state (scroll positions, piano-roll viewport, text fields, etc.).
 */
private class DockMovers(
    val mixer: @Composable () -> Unit,
    val library: @Composable () -> Unit,
    val arrangement: @Composable () -> Unit,
    val deviceRack: @Composable () -> Unit,
    val pianoRoll: @Composable () -> Unit,
    val bottomDock: @Composable () -> Unit,
    val assistant: @Composable () -> Unit
) {
    @Composable
    fun render(panel: DockPanelId, shown: Boolean = true) {
        CompositionLocalProvider(LocalDockPanelActive provides shown) { renderPanel(panel) }
    }

    @Composable
    private fun renderPanel(panel: DockPanelId) {
        when (panel) {
            DockPanelId.MIXER -> mixer()
            DockPanelId.LIBRARY -> library()
            DockPanelId.ARRANGEMENT -> arrangement()
            DockPanelId.DEVICE_RACK -> deviceRack()
            DockPanelId.PIANO_ROLL -> pianoRoll()
            DockPanelId.BOTTOM_DOCK -> bottomDock()
            DockPanelId.AI_ASSISTANT -> assistant()
        }
    }
}

/**
 * Browser-style dockable workspace host:
 *  - Dragging a tab into any dock/floating window's tab bar inserts & reorders it there (with vertical insertion cursor).
 *  - Dragging a tab near a window gutter highlights the narrow gap and splits a new pane right at that gap.
 *  - Dropping onto empty area / away from strips & gutters detaches into a tabbed floating window (remembering originPath).
 *  - Double-clicking any docked tab temporarily maximizes/restores that panel.
 *  - AAP plugin native GUIs share the exact single-row header strip and window chrome.
 */
@Composable
fun DockingWorkspace(
    snapshot: DockSnapshot,
    onSnapshotChange: (DockSnapshot) -> Unit,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    onResetLayout: () -> Unit,
    modifier: Modifier = Modifier,
    pluginWindows: List<DockPluginWindow> = emptyList(),
    pluginTitle: (DockPluginWindow) -> String = { "Plugin" },
    pluginIcon: ImageVector = Icons.Default.Tune,
    onPluginWindowCommit: (DockPluginWindow) -> Unit = {},
    onPluginWindowClose: (DockPluginWindow) -> Unit = {},
    pluginHeaderActions: @Composable RowScope.(DockPluginWindow) -> Unit = {},
    pluginWindowContent: @Composable (DockPluginWindow) -> Unit = {},
    panelContent: @Composable (DockPanelId) -> Unit
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val contentState = rememberUpdatedState(panelContent)

    val movers = remember {
        DockMovers(
            mixer = movableContentOf { contentState.value(DockPanelId.MIXER) },
            library = movableContentOf { contentState.value(DockPanelId.LIBRARY) },
            arrangement = movableContentOf { contentState.value(DockPanelId.ARRANGEMENT) },
            deviceRack = movableContentOf { contentState.value(DockPanelId.DEVICE_RACK) },
            pianoRoll = movableContentOf { contentState.value(DockPanelId.PIANO_ROLL) },
            bottomDock = movableContentOf { contentState.value(DockPanelId.BOTTOM_DOCK) },
            assistant = movableContentOf { contentState.value(DockPanelId.AI_ASSISTANT) }
        )
    }

    // Track active docked plugin per group path ("0.1", etc.) when a plugin window is docked into a workspace group
    val activeDockedPluginByGroup = remember { mutableStateMapOf<String, String>() }
    // Active tab per group is kept OUTSIDE the persisted snapshot so switching tabs is a pure local
    // recomposition (no snapshot copy, no codec encode, no settings write, no full-tree recompose).
    val localActiveByGroup = remember { mutableStateMapOf<String, DockPanelId>() }
    val pluginContentState = rememberUpdatedState(pluginWindowContent)
    val pluginMovers = remember {
        mutableMapOf<String, @Composable () -> Unit>()
    }
    fun pluginMoverFor(win: DockPluginWindow): @Composable () -> Unit =
        pluginMovers.getOrPut(win.key) {
            movableContentOf { pluginContentState.value(win) }
        }
    LaunchedEffect(pluginWindows) {
        val validKeys = pluginWindows.map { it.key }.toSet()
        pluginMovers.keys.filter { it !in validKeys }.forEach { pluginMovers.remove(it) }
        activeDockedPluginByGroup.entries.filter { it.value !in validKeys }.forEach {
            activeDockedPluginByGroup.remove(it.key)
        }
    }

    var dragState by remember { mutableStateOf<DockDragPayload?>(null) }
    var maximizedPanel by remember { mutableStateOf<DockPanelId?>(null) }
    // Panes minimized to just their tab strip ("minimize/collapse"): keyed by the dock-tree path of
    // the TabGroup. Cleared per path; stale entries are harmless (a path only matches a TabGroup).
    val collapsedStrips = remember { mutableStateMapOf<String, Boolean>() }
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }

    val groupRects = remember { mutableStateMapOf<String, Rect>() }
    val dockStripRects = remember { mutableStateMapOf<String, Rect>() }
    val dockChipRects = remember { mutableStateMapOf<String, List<TabChipBoundsInfo>>() }
    val gutterRects = remember { mutableStateMapOf<String, GutterBoundsInfo>() }
    val floatingStripRects = remember { mutableStateMapOf<Int, Rect>() }
    val floatingChipRects = remember { mutableStateMapOf<Int, List<TabChipBoundsInfo>>() }

    var topZ by remember {
        mutableStateOf(
            ((snapshot.floating.maxOfOrNull { it.zIndex } ?: 0)
                .coerceAtLeast(snapshot.pluginWindows.maxOfOrNull { it.zIndex } ?: 0)) + 1
        )
    }

    LaunchedEffect(snapshot.allPanels) {
        if (maximizedPanel != null && maximizedPanel !in snapshot.root.panels) {
            maximizedPanel = null
        }
    }

    fun commit(next: DockSnapshot?) {
        if (next == null || next.allPanels.isEmpty()) return
        val validGroups = DockTreeOps.groupPaths(next.root).toSet()
        val validSplits = DockTreeOps.splitPaths(next.root).toSet()
        groupRects.keys.filter { it !in validGroups }.forEach { groupRects.remove(it) }
        dockStripRects.keys.filter { it !in validGroups }.forEach { dockStripRects.remove(it) }
        dockChipRects.keys.filter { it !in validGroups }.forEach { dockChipRects.remove(it) }
        gutterRects.keys.filter { it !in validSplits }.forEach { gutterRects.remove(it) }
        floatingStripRects.keys.filter { it >= next.floating.size }.forEach { floatingStripRects.remove(it) }
        floatingChipRects.keys.filter { it >= next.floating.size }.forEach { floatingChipRects.remove(it) }
        onSnapshotChange(next)
    }

    fun computeStripInsertion(stripRect: Rect, chips: List<TabChipBoundsInfo>, pointerX: Float): Pair<Int, Rect> {
        val barW = with(density) { 2.8.dp.toPx() }
        val sorted = chips.sortedBy { it.index }
        if (sorted.isEmpty()) {
            val x = stripRect.left + with(density) { 8.dp.toPx() }
            return 0 to Rect(x, stripRect.top + 3f, x + barW, stripRect.bottom - 3f)
        }
        for (chip in sorted) {
            val midX = (chip.rect.left + chip.rect.right) * 0.5f
            if (pointerX < midX) {
                val x = (chip.rect.left - barW * 0.5f).coerceAtLeast(stripRect.left + 2f)
                return chip.index to Rect(x, stripRect.top + 3f, x + barW, stripRect.bottom - 3f)
            }
        }
        val last = sorted.last()
        val x = (last.rect.right + barW * 0.5f).coerceAtMost(stripRect.right - barW - 2f)
        return (last.index + 1) to Rect(x, stripRect.top + 3f, x + barW, stripRect.bottom - 3f)
    }

    fun resolveDropTarget(pointer: Offset, payload: DockDragPayload): DockDropTarget? {
        val stripSlopY = with(density) { 8.dp.toPx() }
        val gutterHitPx = with(density) { 20.dp.toPx() }
        val outerEdgePx = with(density) { 20.dp.toPx() }
        val outerTopEdgePx = with(density) { 12.dp.toPx() }

        // 0. Check TOP outer edge of the workspace/groups FIRST so dragging a tab to the very top edge
        //    is never swallowed by the top tab strip's `strip.top - 4f` hit region!
        if (payload.panel != null) {
            var bestTopGroup: Pair<String, Rect>? = null
            var bestTopArea = Float.MAX_VALUE
            for ((path, rect) in groupRects) {
                if (rect.contains(pointer) && rect.width > 8f && rect.height > 8f && (pointer.y - rect.top) <= outerTopEdgePx) {
                    val area = rect.width * rect.height
                    if (area < bestTopArea) {
                        bestTopArea = area
                        bestTopGroup = path to rect
                    }
                }
            }
            if (bestTopGroup != null) {
                val (path, rect) = bestTopGroup
                val grp = DockTreeOps.groupAt(snapshot.root, path)
                val isOwnLoneGroup = (payload.source as? DockDragSource.FromDock)?.path == path &&
                    grp != null && grp.tabs.size == 1 && grp.tabs.first() == payload.panel
                if (!isOwnLoneGroup) {
                    val hlThickness = with(density) { 6.dp.toPx() }
                    return DockDropTarget.GroupEdgeSplit(
                        path,
                        DockDropZone.TOP,
                        Rect(rect.left, rect.top, rect.right, rect.top + hlThickness)
                    )
                }
            }
        }

        // 1. Floating window tab strips (top z-order first)
        if (payload.panel != null) {
            val sortedFloatIndices = snapshot.floating.indices.sortedByDescending { snapshot.floating[it].zIndex }
            for (wIdx in sortedFloatIndices) {
                val strip = floatingStripRects[wIdx] ?: continue
                val expanded = Rect(strip.left, strip.top, strip.right, strip.bottom + stripSlopY)
                if (expanded.contains(pointer)) {
                    val chips = floatingChipRects[wIdx].orEmpty()
                    val (insIdx, indicator) = computeStripInsertion(strip, chips, pointer.x)
                    return DockDropTarget.FloatingTabStrip(wIdx, insIdx, indicator)
                }
            }
        }

        // 2. Dock group tab strips -> browser-style tab insert / reorder (works for BOTH core panels and plugin windows!)
        for ((path, strip) in dockStripRects) {
            val expanded = Rect(strip.left, strip.top, strip.right, strip.bottom + stripSlopY)
            if (expanded.contains(pointer)) {
                val chips = dockChipRects[path].orEmpty()
                val (insIdx, indicator) = computeStripInsertion(strip, chips, pointer.x)
                return DockDropTarget.DockTabStrip(path, insIdx, indicator)
            }
        }

        // 3. Existing window gutters (gaps between docked panes) -> highlight gap to split new pane there
        //    (works for both core panels and plugin windows)
        run {
            var bestGutter: Pair<GutterBoundsInfo, Float>? = null
            for ((_, info) in gutterRects) {
                val r = info.rect
                val inAxisSpan = if (info.axis == DockSplitAxis.HORIZONTAL) {
                    pointer.y in r.top..r.bottom
                } else {
                    pointer.x in r.left..r.right
                }
                if (!inAxisSpan) continue
                val dist = if (info.axis == DockSplitAxis.HORIZONTAL) {
                    abs(pointer.x - (r.left + r.right) * 0.5f)
                } else {
                    abs(pointer.y - (r.top + r.bottom) * 0.5f)
                }
                if (dist <= gutterHitPx && (bestGutter == null || dist < bestGutter.second)) {
                    bestGutter = info to dist
                }
            }
            if (bestGutter != null) {
                val info = bestGutter.first
                return DockDropTarget.GutterSplit(info.splitPath, info.axis, info.rect)
            }
        }

        // 4. Outer perimeter edges of docked groups -> slim edge highlight to split new pane at outer edge
        var bestGroup: Pair<String, Rect>? = null
        var bestArea = Float.MAX_VALUE
        for ((path, rect) in groupRects) {
            if (rect.contains(pointer) && rect.width > 8f && rect.height > 8f) {
                val area = rect.width * rect.height
                if (area < bestArea) {
                    bestArea = area
                    bestGroup = path to rect
                }
            }
        }
        if (bestGroup != null) {
            val (path, rect) = bestGroup
            if (payload.panel == null) {
                // Plugin dropped on a pane edge -> split and give the plugin its own dedicated pane.
                val edge = minOf(
                    pointer.x - rect.left,
                    rect.right - pointer.x,
                    pointer.y - rect.top,
                    rect.bottom - pointer.y
                )
                if (edge <= outerEdgePx) {
                    val zone = when (edge) {
                        pointer.x - rect.left -> DockDropZone.LEFT
                        rect.right - pointer.x -> DockDropZone.RIGHT
                        pointer.y - rect.top -> DockDropZone.TOP
                        else -> DockDropZone.BOTTOM
                    }
                    val hlThickness = with(density) { 6.dp.toPx() }
                    val hlRect = when (zone) {
                        DockDropZone.LEFT -> Rect(rect.left, rect.top, rect.left + hlThickness, rect.bottom)
                        DockDropZone.RIGHT -> Rect(rect.right - hlThickness, rect.top, rect.right, rect.bottom)
                        DockDropZone.TOP -> Rect(rect.left, rect.top, rect.right, rect.top + hlThickness)
                        else -> Rect(rect.left, rect.bottom - hlThickness, rect.right, rect.bottom)
                    }
                    return DockDropTarget.GroupEdgeSplit(path, zone, hlRect)
                }
                // Middle of the pane -> let the plugin float freely (tab-strip docking is already
                // matched in step 2 when hovering the header strip itself).
                return null
            }
            val grp = DockTreeOps.groupAt(snapshot.root, path)
            val isOwnLoneGroup = (payload.source as? DockDragSource.FromDock)?.path == path &&
                grp != null && grp.tabs.size == 1 && grp.tabs.first() == payload.panel
            if (!isOwnLoneGroup) {
                val dl = pointer.x - rect.left
                val dr = rect.right - pointer.x
                val dt = pointer.y - rect.top
                val db = rect.bottom - pointer.y
                val minDist = minOf(dl, dr, dt, db)
                if (minDist <= outerEdgePx) {
                    val zone = when (minDist) {
                        dl -> DockDropZone.LEFT
                        dr -> DockDropZone.RIGHT
                        dt -> DockDropZone.TOP
                        else -> DockDropZone.BOTTOM
                    }
                    val hlThickness = with(density) { 6.dp.toPx() }
                    val hlRect = when (zone) {
                        DockDropZone.LEFT -> Rect(rect.left, rect.top, rect.left + hlThickness, rect.bottom)
                        DockDropZone.RIGHT -> Rect(rect.right - hlThickness, rect.top, rect.right, rect.bottom)
                        DockDropZone.TOP -> Rect(rect.left, rect.top, rect.right, rect.top + hlThickness)
                        else -> Rect(rect.left, rect.bottom - hlThickness, rect.right, rect.bottom)
                    }
                    return DockDropTarget.GroupEdgeSplit(path, zone, hlRect)
                }
            }
        }
        return null
    }

    fun defaultFloatingWidthDpFor(panel: DockPanelId, hostWDp: Float): Float {
        val preferred = when (panel) {
            DockPanelId.LIBRARY -> 240f
            DockPanelId.AI_ASSISTANT -> 310f
            DockPanelId.DEVICE_RACK, DockPanelId.PIANO_ROLL, DockPanelId.BOTTOM_DOCK -> 420f
            DockPanelId.MIXER, DockPanelId.ARRANGEMENT -> 460f
        }
        val cap = if (hostWDp > MIN_FLOATING_W_DP) {
            when (panel) {
                DockPanelId.LIBRARY -> (hostWDp * 0.34f).coerceIn(220f, 300f)
                DockPanelId.AI_ASSISTANT -> (hostWDp * 0.38f).coerceIn(240f, 340f)
                else -> (hostWDp * 0.72f).coerceAtLeast(MIN_FLOATING_W_DP)
            }
        } else preferred
        return preferred.coerceAtMost(cap).coerceAtLeast(220f)
    }

    fun floatPanelAt(panel: DockPanelId, pointer: Offset, originPath: String?, current: DockSnapshot) {
        val hostWDp = with(density) { hostSize.width.toDp().value }
        val w = defaultFloatingWidthDpFor(panel, hostWDp)
        val h = when (panel) {
            DockPanelId.LIBRARY, DockPanelId.AI_ASSISTANT -> {
                val hostHDp = with(density) { hostSize.height.toDp().value }
                if (hostHDp > 360f) (hostHDp * 0.72f).coerceIn(320f, 540f) else 340f
            }
            else -> 320f
        }
        val wPx = with(density) { w.dp.toPx() }
        val hPx = with(density) { h.dp.toPx() }
        val xPx = (pointer.x - hostOrigin.x - wPx * 0.35f).coerceAtLeast(4f)
        val yPx = (pointer.y - hostOrigin.y - 16f).coerceAtLeast(4f)
        val maxX = (hostSize.width - wPx * 0.45f).coerceAtLeast(4f)
        val maxY = (hostSize.height - hPx * 0.35f).coerceAtLeast(4f)
        commit(
            DockTreeOps.detachToFloating(
                snapshot = current,
                panel = panel,
                xDp = with(density) { xPx.coerceAtMost(maxX).toDp().value },
                yDp = with(density) { yPx.coerceAtMost(maxY).toDp().value },
                widthDp = w,
                heightDp = h,
                originPath = originPath
            )
        )
    }

    fun snapFloatingPosition(rawX: Float, rawY: Float, wDp: Float, hDp: Float): Pair<Float, Float> {
        val snapThresh = 8f
        val hostWDp = with(density) { hostSize.width.toDp().value }.coerceAtLeast(wDp)
        val hostHDp = with(density) { hostSize.height.toDp().value }.coerceAtLeast(hDp)
        var sx = rawX.coerceIn(0f, (hostWDp - 72f).coerceAtLeast(0f))
        var sy = rawY.coerceIn(0f, (hostHDp - 40f).coerceAtLeast(0f))
        if (abs(sx) < snapThresh) sx = 0f
        if (abs(sy) < snapThresh) sy = 0f
        if (abs((sx + wDp) - hostWDp) < snapThresh) sx = (hostWDp - wDp).coerceAtLeast(0f)
        if (abs((sy + hDp) - hostHDp) < snapThresh) sy = (hostHDp - hDp).coerceAtLeast(0f)
        return sx to sy
    }

    fun finishDrag() {
        val payload = dragState ?: return
        dragState = null
        val target = resolveDropTarget(payload.pointer, payload)
        val pluginWin = payload.pluginWindow
        if (pluginWin != null) {
            // A plugin key may own AT MOST one dedicated PluginPane: `pluginContentFor` composes one
            // movableContentOf per plugin key, and composing that instance in two panes at once is
            // illegal. Now that a PluginPane's own tab is draggable (docking it onto a gutter / pane
            // edge would add a second pane for the same key, and detaching it would leave a pane with
            // no window behind forever), strip the pane this plugin currently occupies first and apply
            // the drop to that trimmed tree.
            val trimmedRoot = DockTreeOps.removePluginPane(snapshot.root, pluginWin.key) ?: snapshot.root
            var nextWin: DockPluginWindow? = null
            var nextRoot: DockNode? = null
            when (target) {
                is DockDropTarget.DockTabStrip -> {
                    val ownPath = pluginWin.dockedGroupPath
                    val targetIsForeignPluginPane = target.groupPath != ownPath &&
                        DockTreeOps.nodeAt(snapshot.root, target.groupPath) is DockNode.PluginPane
                    if (targetIsForeignPluginPane) {
                        // A plugin pane strip only renders its OWN plugin key; docking another plugin
                        // there would hide it completely -> ignore the drop.
                        nextWin = null
                    } else if (target.groupPath == ownPath) {
                        // Dropped back onto its own pane strip -> no structural change.
                        nextWin = pluginWin
                        nextRoot = snapshot.root
                    } else {
                        nextWin = pluginWin.copy(dockedGroupPath = target.groupPath)
                        nextRoot = trimmedRoot
                    }
                }
                is DockDropTarget.GutterSplit -> {
                    // Dedicated plugin pane created right at that window gutter.
                    val res = DockTreeOps.insertPluginPaneAtGutter(
                        node = trimmedRoot,
                        splitPath = target.splitPath,
                        pluginKey = pluginWin.key
                    )
                    if (res != null) {
                        nextWin = pluginWin.copy(dockedGroupPath = res.second)
                        nextRoot = res.first
                    }
                }
                is DockDropTarget.GroupEdgeSplit -> {
                    // Dedicated plugin pane split off that pane edge.
                    val res = DockTreeOps.splitGroupWithPluginPane(
                        node = trimmedRoot,
                        path = target.groupPath,
                        zone = target.zone,
                        pluginKey = pluginWin.key
                    )
                    if (res != null) {
                        nextWin = pluginWin.copy(dockedGroupPath = res.second)
                        nextRoot = res.first
                    }
                }
                else -> {
                    // Float / detach plugin window at drop pointer if dragged out of a dock tab strip
                    if (pluginWin.dockedGroupPath != null) {
                        val wPx = with(density) { pluginWin.widthDp.dp.toPx() }
                        val xPx = (payload.pointer.x - hostOrigin.x - wPx * 0.35f).coerceAtLeast(4f)
                        val yPx = (payload.pointer.y - hostOrigin.y - 16f).coerceAtLeast(4f)
                        val xDp = with(density) { xPx.toDp().value }
                        val yDp = with(density) { yPx.toDp().value }
                        val (sx, sy) = snapFloatingPosition(xDp, yDp, pluginWin.widthDp, pluginWin.heightDp)
                        topZ += 1
                        nextWin = pluginWin.copy(dockedGroupPath = null, xDp = sx, yDp = sy, zIndex = topZ)
                        nextRoot = trimmedRoot
                    }
                }
            }
            val win = nextWin ?: return
            activeDockedPluginByGroup.entries.filter { it.value == win.key }.forEach {
                activeDockedPluginByGroup.remove(it.key)
            }
            if (target is DockDropTarget.DockTabStrip) {
                activeDockedPluginByGroup[target.groupPath] = win.key
            }
            val rootToCommit = nextRoot
            if (rootToCommit != null && rootToCommit != snapshot.root) {
                // Commit tree + plugin windows in ONE atomic snapshot update so the plugin
                // window never unmounts between separate root/window commits.
                commit(
                    snapshot.copy(
                        root = rootToCommit,
                        pluginWindows = snapshot.pluginWindows.filterNot { it.key == win.key } + win
                    )
                )
            } else {
                onPluginWindowCommit(win)
            }
            return
        }
        val panel = payload.panel ?: return
        when (target) {
            is DockDropTarget.DockTabStrip -> {
                activeDockedPluginByGroup.remove(target.groupPath)
                val next = DockTreeOps.moveAnyPanelToDock(
                    snapshot = snapshot,
                    panel = panel,
                    targetPath = target.groupPath,
                    zone = DockDropZone.CENTER,
                    insertIndex = target.insertIndex
                )
                commit(next)
            }
            is DockDropTarget.FloatingTabStrip -> {
                val next = DockTreeOps.moveAnyPanelToFloatingWindow(
                    snapshot = snapshot,
                    panel = panel,
                    targetWindowIndex = target.windowIndex,
                    insertIndex = target.insertIndex
                )
                commit(next)
            }
            is DockDropTarget.GutterSplit -> {
                val next = DockTreeOps.moveAnyPanelToGutter(
                    snapshot = snapshot,
                    panel = panel,
                    splitPath = target.splitPath,
                    insertBeforeSecond = true
                )
                commit(next)
            }
            is DockDropTarget.GroupEdgeSplit -> {
                val next = DockTreeOps.moveAnyPanelToDock(
                    snapshot = snapshot,
                    panel = panel,
                    targetPath = target.groupPath,
                    zone = target.zone
                )
                commit(next)
            }
            null -> {
                val origin = (payload.source as? DockDragSource.FromDock)?.path
                floatPanelAt(panel, payload.pointer, origin, snapshot)
            }
        }
    }

    Box(
        modifier = modifier
            .background(p.bgCanvas)
            .onGloballyPositioned {
                hostOrigin = it.positionInRoot()
                hostSize = it.size
            }
    ) {
        val maxPanel = maximizedPanel
        if (maxPanel != null && maxPanel in snapshot.root.panels) {
            // Temporarily maximized panel view (double-click tab again to restore full split layout)
            val shape = StudioRoundedShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.dp)
                    .clip(shape)
                    .background(p.bgPanel.copy(alpha = 0.45f))
                    .border(0.6.dp, p.borderHairline, shape)
            ) {
                DockHeaderBar {
                    DockTabChip(
                        panel = maxPanel,
                        index = 0,
                        titleOf = titleOf,
                        iconOf = iconOf,
                        active = true,
                        accent = p.accentPrimary,
                        onActivate = {},
                        onDoubleClick = { maximizedPanel = null },
                        onDragStart = { _ -> },
                        onDragDelta = {},
                        onDragEnd = {},
                        onDragCancel = {},
                        onMeasured = {}
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.Default.CloseFullscreen,
                        contentDescription = null,
                        tint = p.textMuted,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(StudioRoundedShape(6.dp))
                            .clickable { maximizedPanel = null }
                            .padding(4.dp)
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth().background(p.bgCanvas)) {
                    movers.render(maxPanel)
                }
            }
        } else {
            DockNodeView(
                node = snapshot.root,
                path = "",
                collapsedPaths = collapsedStrips.keys.toSet(),
                onToggleCollapse = { pth -> if (collapsedStrips.containsKey(pth)) collapsedStrips.remove(pth) else collapsedStrips[pth] = true },
                movers = movers,
                activeByPath = localActiveByGroup,
                titleOf = titleOf,
                iconOf = iconOf,
                dockedPluginWindows = pluginWindows.filter { it.dockedGroupPath != null },
                activeDockedPluginByGroup = activeDockedPluginByGroup,
                pluginTitle = pluginTitle,
                pluginIcon = pluginIcon,
                pluginHeaderActions = pluginHeaderActions,
                pluginContentFor = { win -> pluginMoverFor(win)() },
                onActivatePluginInGroup = { path, winKey ->
                    activeDockedPluginByGroup[path] = winKey
                },
                onPluginDragStart = { win, pointer ->
                    dragState = DockDragPayload(null, win, pointer, DockDragSource.FromPlugin(win.key))
                },
                onPluginClose = onPluginWindowClose,
                onActivate = { path, panel ->
                    // Local-only switch: instant UI, zero snapshot churn.
                    localActiveByGroup[path] = panel
                    activeDockedPluginByGroup.remove(path)
                },
                onDoubleClickTab = { panel ->
                    maximizedPanel = if (maximizedPanel == panel) null else panel
                },
                onDragStart = { panel, pointer, originPath ->
                    dragState = DockDragPayload(panel, null, pointer, DockDragSource.FromDock(originPath))
                },
                onDragDelta = { delta ->
                    dragState = dragState?.let { it.copy(pointer = it.pointer + delta) }
                },
                onDragEnd = { finishDrag() },
                onDragCancel = { dragState = null },
                onRatioCommit = { path, ratio ->
                    commit(snapshot.copy(root = DockTreeOps.setRatio(snapshot.root, path, ratio)))
                },
                onFloat = { panel, originPath ->
                    val center = Offset(hostOrigin.x + hostSize.width * 0.45f, hostOrigin.y + hostSize.height * 0.4f)
                    floatPanelAt(panel, center, originPath, snapshot)
                },
                onRegisterBounds = { path, rect -> groupRects[path] = rect },
                onRegisterStripBounds = { path, rect -> dockStripRects[path] = rect },
                onRegisterChips = { path, chips -> dockChipRects[path] = chips },
                onRegisterGutter = { splitPath, axis, rect ->
                    gutterRects[splitPath] = GutterBoundsInfo(splitPath, axis, rect)
                },
                accent = p.accentPrimary,
                secondary = p.accentSecondary
            )
        }

        // ---------- Free floating workspace panels (tabbed, draggable, resizable, returnable to origin) ----------
        snapshot.floating.forEachIndexed { winIdx, window ->
            key(winIdx, window.tabs.firstOrNull()) {
                DockFloatingPanel(
                    window = window,
                    windowIndex = winIdx,
                    hostSize = hostSize,
                    titleOf = titleOf,
                    iconOf = iconOf,
                    content = { movers.render(window.active) },
                    snapPosition = ::snapFloatingPosition,
                    onActivateTab = { panel ->
                        commit(DockTreeOps.activateInFloatingWindow(snapshot, winIdx, panel))
                    },
                    onTabDragStart = { panel, pointer ->
                        dragState = DockDragPayload(panel, null, pointer, DockDragSource.FromFloating(winIdx))
                    },
                    onTabDragDelta = { delta ->
                        dragState = dragState?.let { it.copy(pointer = it.pointer + delta) }
                    },
                    onTabDragEnd = { finishDrag() },
                    onTabDragCancel = { dragState = null },
                    onRegisterStripBounds = { rect -> floatingStripRects[winIdx] = rect },
                    onRegisterChips = { chips -> floatingChipRects[winIdx] = chips },
                    onCommit = { x, y, w, h ->
                        onSnapshotChange(
                            snapshot.copy(
                                floating = snapshot.floating.mapIndexed { i, it ->
                                    if (i == winIdx) it.copy(xDp = x, yDp = y, widthDp = w, heightDp = h) else it
                                }
                            )
                        )
                    },
                    onFocus = {
                        if (window.zIndex >= topZ - 1) return@DockFloatingPanel
                        topZ += 1
                        onSnapshotChange(
                            snapshot.copy(
                                floating = snapshot.floating.mapIndexed { i, it ->
                                    if (i == winIdx) it.copy(zIndex = topZ) else it
                                }
                            )
                        )
                    },
                    onDockBack = {
                        val target = DockTreeOps.resolveDockBackPath(snapshot, window) ?: return@DockFloatingPanel
                        commit(DockTreeOps.dockFloatingBack(snapshot, window.active, target, DockDropZone.CENTER))
                    }
                )
            }
        }

        // ---------- AAP plugin native GUI windows (unified single-row tab bar chrome + draggable tab to dock!) ----------
        val dockablePaths = remember(snapshot.root) {
            (DockTreeOps.groupPaths(snapshot.root) + DockTreeOps.pluginPanePaths(snapshot.root)).toSet()
        }
        pluginWindows.filter { it.dockedGroupPath == null || it.dockedGroupPath !in dockablePaths }.forEach { window ->
            key("plugin", window.trackIndex, window.slotIndex) {
                DockPluginWindowFrame(
                    window = window,
                    hostSize = hostSize,
                    title = pluginTitle(window),
                    icon = pluginIcon,
                    snapPosition = ::snapFloatingPosition,
                    headerActions = { pluginHeaderActions(window) },
                    content = { pluginMoverFor(window)() },
                    onTabDragStart = { pointer ->
                        dragState = DockDragPayload(null, window, pointer, DockDragSource.FromPlugin(window.key))
                    },
                    onTabDragDelta = { delta ->
                        dragState = dragState?.let { it.copy(pointer = it.pointer + delta) }
                    },
                    onTabDragEnd = { finishDrag() },
                    onTabDragCancel = { dragState = null },
                    onCommit = { x, y, w, h ->
                        onPluginWindowCommit(window.copy(xDp = x, yDp = y, widthDp = w, heightDp = h))
                    },
                    onFocus = {
                        if (window.zIndex >= topZ - 1) return@DockPluginWindowFrame
                        topZ += 1
                        onPluginWindowCommit(window.copy(zIndex = topZ))
                    },
                    onClose = { onPluginWindowClose(window) }
                )
            }
        }

        // ---------- Browser-style drop preview + finger-centered drag ghost ----------
        val payload = dragState
        if (payload != null) {
            val dropTarget = resolveDropTarget(payload.pointer, payload)
            when (dropTarget) {
                is DockDropTarget.DockTabStrip -> {
                    DockTabInsertCursor(rect = dropTarget.indicatorRect, hostOrigin = hostOrigin, accent = p.accentPrimary)
                }
                is DockDropTarget.FloatingTabStrip -> {
                    DockTabInsertCursor(rect = dropTarget.indicatorRect, hostOrigin = hostOrigin, accent = p.accentPrimary)
                }
                is DockDropTarget.GutterSplit -> {
                    DockGutterHighlight(
                        rect = dropTarget.rect,
                        axis = dropTarget.axis,
                        hostOrigin = hostOrigin,
                        accent = p.accentPrimary
                    )
                }
                is DockDropTarget.GroupEdgeSplit -> {
                    DockEdgeHighlight(rect = dropTarget.rect, hostOrigin = hostOrigin, accent = p.accentPrimary)
                }
                null -> Unit
            }
            DockDragGhost(
                pointer = payload.pointer,
                hostOrigin = hostOrigin,
                label = payload.pluginWindow?.let { pluginTitle(it) } ?: payload.panel?.let { titleOf(it) } ?: "",
                accent = if (payload.pluginWindow != null) p.accentSecondary else p.accentPrimary
            )
        }
    }
}

/** Shared chrome row used by dock tab strips and every floating / plugin window title bar. */
@Composable
private fun DockHeaderBar(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val p = LocalStudioPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT_DP.dp)
            .background(p.bgPanel)
            .padding(start = 5.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        content = content
    )
}

/**
 * Whole-title-bar window drag for the free floating panel window and the plugin window frames.
 *
 * Previously `detectDragGestures` was hung on the header Row, but nearly the whole bar is covered by
 * the tab strip Row (which itself owns a `horizontalScroll`) and by the action / close buttons, so the
 * recognizer was starved (or cancelled by a child that took the gesture over): "the window never moves".
 *
 * This recognizer is mounted on the header Row and:
 *  - only takes over a press that no tab / button consumed (`awaitFirstDown(requireUnconsumed = true)`),
 *  - bails out as soon as a child consumes the movement (`change.isConsumed`) while still below slop,
 *    so tab taps, tab drags, strip scrolling and the close button keep working untouched,
 *  - after `touchSlop` feeds raw pixel deltas to [onDragPx] every frame, starting with the whole
 *    accumulated delta (no pre-slop movement is lost, so the frame follows the finger 1:1),
 *  - calls [onDragEnd] once the gesture that actually dragged ends (release, or the pointer input
 *    being restarted / the window disposed, in which case the loop simply exits).
 * That makes every blank pixel of the title bar - not just a tiny grip - move the window.
 */
@Composable
private fun rememberHeaderWindowDrag(
    key: Any?,
    getWindowOriginPx: () -> Offset,
    onMoveToOriginPx: (Offset) -> Unit,
    onDragEnd: () -> Unit
): Modifier {
    val latestGetOrigin by rememberUpdatedState(getWindowOriginPx)
    val latestMoveToOrigin by rememberUpdatedState(onMoveToOriginPx)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    return Modifier.pointerInput(key) {
        val slopPx = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            // Compute absolute position in HOST coordinates = currentWindowOriginPx + localPosition!
            // Because we re-evaluate `latestGetOrigin()` on every event, moving the window does NOT
            // inject a `-boxDelta` feedback loop (zero 0.5x lag, zero jitter/flicker, 1:1 with finger)!
            val startOrigin = latestGetOrigin()
            val startHostFinger = startOrigin + down.position
            var dragging = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!ch.pressed) break
                val curHostFinger = latestGetOrigin() + ch.position
                val totalShift = curHostFinger - startHostFinger
                if (!dragging) {
                    if (ch.isConsumed) break
                    if (totalShift.getDistance() > slopPx) {
                        dragging = true
                        ch.consume()
                        latestMoveToOrigin(startOrigin + totalShift)
                    }
                } else {
                    ch.consume()
                    latestMoveToOrigin(startOrigin + totalShift)
                }
            }
            if (dragging) latestOnDragEnd()
        }
    }
}

@Composable
private fun DockNodeView(
    node: DockNode,
    path: String,
    movers: DockMovers,
    activeByPath: Map<String, DockPanelId>,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    dockedPluginWindows: List<DockPluginWindow>,
    activeDockedPluginByGroup: Map<String, String>,
    pluginTitle: (DockPluginWindow) -> String,
    pluginIcon: ImageVector,
    pluginHeaderActions: @Composable RowScope.(DockPluginWindow) -> Unit,
    pluginContentFor: @Composable (DockPluginWindow) -> Unit,
    onActivatePluginInGroup: (String, String) -> Unit,
    onPluginDragStart: (DockPluginWindow, Offset) -> Unit,
    onPluginClose: (DockPluginWindow) -> Unit,
    onActivate: (String, DockPanelId) -> Unit,
    onDoubleClickTab: (DockPanelId) -> Unit,
    onDragStart: (DockPanelId, Offset, String) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRatioCommit: (String, Float) -> Unit,
    onFloat: (DockPanelId, String) -> Unit,
    onRegisterBounds: (String, Rect) -> Unit,
    onRegisterStripBounds: (String, Rect) -> Unit,
    onRegisterChips: (String, List<TabChipBoundsInfo>) -> Unit,
    onRegisterGutter: (String, DockSplitAxis, Rect) -> Unit,
    accent: Color,
    secondary: Color,
    /** TabGroup paths that are collapsed to only their tab strip. */
    collapsedPaths: Set<String> = emptySet(),
    onToggleCollapse: (String) -> Unit = {}
) {
    val p = LocalStudioPalette.current
    when (node) {
        is DockNode.TabGroup -> DockTabGroupView(
            group = node,
            path = path,
            movers = movers,
            activePanelOverride = activeByPath[path],
            titleOf = titleOf,
            iconOf = iconOf,
            dockedPlugins = dockedPluginWindows.filter { it.dockedGroupPath == path },
            activeDockedPluginKey = activeDockedPluginByGroup[path],
            pluginTitle = pluginTitle,
            pluginIcon = pluginIcon,
            pluginHeaderActions = pluginHeaderActions,
            pluginContentFor = pluginContentFor,
            onActivatePlugin = { winKey -> onActivatePluginInGroup(path, winKey) },
            onPluginDragStart = onPluginDragStart,
            onPluginClose = onPluginClose,
            onActivate = onActivate,
            onDoubleClickTab = onDoubleClickTab,
            onDragStart = onDragStart,
            onDragDelta = onDragDelta,
            onDragEnd = onDragEnd,
            onDragCancel = onDragCancel,
            onFloat = onFloat,
            onRegisterBounds = onRegisterBounds,
            onRegisterStripBounds = onRegisterStripBounds,
            onRegisterChips = onRegisterChips,
            accent = accent,
            secondary = secondary,
            collapsed = collapsedPaths.contains(path),
            onToggleCollapse = { onToggleCollapse(path) }
        )

        is DockNode.PluginPane -> {
            val pWin = dockedPluginWindows.firstOrNull { it.key == node.pluginKey }
            val paneShape = StudioRoundedShape(12.dp)
            val pluginTabShape = StudioRoundedShape(8.dp)
            // Live handles so a long drag can never capture a stale window / callback lambda.
            val latestPWin by rememberUpdatedState(pWin)
            val latestOnPluginDragStart by rememberUpdatedState(onPluginDragStart)
            val latestOnDragDelta by rememberUpdatedState(onDragDelta)
            val latestOnDragEnd by rememberUpdatedState(onDragEnd)
            var pluginChipRoot by remember(node.pluginKey) { mutableStateOf(Offset.Zero) }
            var pluginChipPressed by remember(node.pluginKey) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(1.dp)
                    .clip(paneShape)
                    .background(p.bgPanel.copy(alpha = 0.55f))
                    .border(0.8.dp, p.accentSecondary.copy(alpha = 0.45f), paneShape)
                    .onGloballyPositioned { coords -> onRegisterBounds(path, coords.boundsInRoot()) }
            ) {
                DockHeaderBar(
                    modifier = Modifier.onGloballyPositioned { onRegisterStripBounds(path, it.boundsInRoot()) }
                ) {
                    // Dedicated plugin pane tab: same 22dp chip geometry as [DockTabChip]
                    // (rounded, icon + title) so it reads as a real tab instead of a static caption.
                    //  - tap  -> no side effect, but visible press feedback (`pluginChipPressed`)
                    //  - hold (>=180ms) + move -> drag the plugin out of this pane as a free floating
                    //    window, reusing the exact shared drag pipeline of DockTabChip:
                    //    onPluginDragStart(win, pointer) / onDragDelta / onDragEnd.
                    Row(
                        modifier = Modifier
                            .onGloballyPositioned { pluginChipRoot = it.positionInRoot() }
                            .height(22.dp)
                            .clip(pluginTabShape)
                            .background(
                                p.accentSecondary.copy(alpha = if (pluginChipPressed) 0.32f else 0.16f)
                            )
                            .border(0.8.dp, p.accentSecondary.copy(alpha = 0.55f), pluginTabShape)
                            .pointerInput(node.pluginKey) {
                                val holdMs = 180L
                                val slopPx = 6.dp.toPx()
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = true)
                                    val downTime = android.os.SystemClock.uptimeMillis()
                                    val downPos = down.position
                                    var started = false
                                    var lastPos = downPos
                                    pluginChipPressed = true
                                    try {
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!started) {
                                                val held = android.os.SystemClock.uptimeMillis() - downTime
                                                val moved = (ch.position - downPos).getDistance()
                                                val win = latestPWin
                                                if (win != null && held >= holdMs && moved > slopPx) {
                                                    started = true
                                                    // Anchor the drag at the LIVE finger position (not the
                                                    // down point) so the ghost does not trail the launch
                                                    // movement, and seed lastPos with it.
                                                    latestOnPluginDragStart(win, pluginChipRoot + ch.position)
                                                    lastPos = ch.position
                                                }
                                            } else {
                                                ch.consume()
                                                val delta = ch.position - lastPos
                                                lastPos = ch.position
                                                if (delta != Offset.Zero) latestOnDragDelta(delta)
                                            }
                                            if (!ch.pressed) {
                                                if (started) latestOnDragEnd()
                                                break
                                            }
                                        }
                                    } finally {
                                        pluginChipPressed = false
                                    }
                                }
                            }
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = pluginIcon,
                            contentDescription = null,
                            tint = p.accentSecondary,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = pWin?.let { pluginTitle(it) } ?: node.pluginKey,
                            color = p.accentSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 150.dp)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (pWin != null) {
                        pluginHeaderActions(pWin)
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = p.textMuted,
                            modifier = Modifier
                                .size(20.dp)
                                .clip(StudioRoundedShape(5.dp))
                                .clickable { onPluginClose(pWin) }
                                .padding(4.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF0C0E13))
                ) {
                    if (pWin != null) pluginContentFor(pWin) else DockPanelEmptyHint(node.pluginKey)
                }
            }
        }

        is DockNode.Split -> {
            // Key by path (NOT node) so dragging the gutter or changing tabs inside a child
            // doesn't reset previewRatio or destroy child states!
            var previewRatio by remember(path) { mutableFloatStateOf(node.ratio) }
            LaunchedEffect(path, node.ratio) { previewRatio = node.ratio }
            var containerSpan by remember(path) { mutableFloatStateOf(1f) }
            val horizontal = node.axis == DockSplitAxis.HORIZONTAL
            val firstWeight = DockTreeOps.clampRatio(previewRatio)
        val firstChildPath = DockTreeOps.childPath(path, 0)
        val secondChildPath = DockTreeOps.childPath(path, 1)
        val firstCollapsed = collapsedPaths.contains(firstChildPath) && node.first is DockNode.TabGroup
        val secondCollapsed = collapsedPaths.contains(secondChildPath) && node.second is DockNode.TabGroup

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSpan = (if (horizontal) it.width else it.height).toFloat().coerceAtLeast(1f) }
            ) {
                if (horizontal) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = if (firstCollapsed) Modifier.width(44.dp).fillMaxHeight() else Modifier.weight(firstWeight).fillMaxHeight()) {
                            DockNodeView(
                                node.first, DockTreeOps.childPath(path, 0), movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                        }
                        DockGutter(
                            horizontal = true,
                            onDelta = { delta ->
                                val span = containerSpan.coerceAtLeast(1f)
                                previewRatio = DockTreeOps.clampRatio(previewRatio + delta / span)
                            },
                            onCommit = { onRatioCommit(path, previewRatio) },
                            onRegistered = { rect -> onRegisterGutter(path, node.axis, rect) },
                            accent = secondary
                        )
                        Box(modifier = if (secondCollapsed) Modifier.width(44.dp).fillMaxHeight() else Modifier.weight(1f - firstWeight).fillMaxHeight()) {
                            DockNodeView(
                                node.second, DockTreeOps.childPath(path, 1), movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = if (firstCollapsed) Modifier.height(HEADER_HEIGHT_DP.dp).fillMaxWidth() else Modifier.weight(firstWeight).fillMaxWidth()) {
                            DockNodeView(
                                node.first, DockTreeOps.childPath(path, 0), movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                        }
                        DockGutter(
                            horizontal = false,
                            onDelta = { delta ->
                                val span = containerSpan.coerceAtLeast(1f)
                                previewRatio = DockTreeOps.clampRatio(previewRatio + delta / span)
                            },
                            onCommit = { onRatioCommit(path, previewRatio) },
                            onRegistered = { rect -> onRegisterGutter(path, node.axis, rect) },
                            accent = secondary
                        )
                        Box(modifier = if (secondCollapsed) Modifier.height(HEADER_HEIGHT_DP.dp).fillMaxWidth() else Modifier.weight(1f - firstWeight).fillMaxWidth()) {
                            DockNodeView(
                                node.second, DockTreeOps.childPath(path, 1), movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockGutter(
    horizontal: Boolean,
    onDelta: (Float) -> Unit,
    onCommit: () -> Unit,
    onRegistered: (Rect) -> Unit,
    accent: Color
) {
    val p = LocalStudioPalette.current
    var dragging by remember { mutableStateOf(false) }
    val latestOnDelta by rememberUpdatedState(onDelta)
    val latestOnCommit by rememberUpdatedState(onCommit)
    val modifier = if (horizontal) {
        Modifier.width(SPLITTER_THICKNESS_DP.dp).fillMaxHeight()
    } else {
        Modifier.height(SPLITTER_THICKNESS_DP.dp).fillMaxWidth()
    }
    Box(
        modifier = modifier
            .onGloballyPositioned { onRegistered(it.boundsInRoot()) }
            .background(if (dragging) accent.copy(alpha = 0.16f) else Color.Transparent)
            .pointerInput(horizontal) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false; latestOnCommit() },
                    onDragCancel = { dragging = false; latestOnCommit() },
                    onDrag = { change, amount ->
                        change.consume()
                        latestOnDelta(if (horizontal) amount.x else amount.y)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .let { if (horizontal) it.width(2.5.dp).height(28.dp) else it.width(28.dp).height(2.5.dp) }
                .clip(CircleShape)
                .background(if (dragging) accent.copy(alpha = 0.7f) else p.textMuted.copy(alpha = 0.22f))
        )
    }
}

@Composable
private fun DockTabGroupView(
    group: DockNode.TabGroup,
    path: String,
    movers: DockMovers,
    activePanelOverride: DockPanelId?,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    dockedPlugins: List<DockPluginWindow>,
    activeDockedPluginKey: String?,
    pluginTitle: (DockPluginWindow) -> String,
    pluginIcon: ImageVector,
    pluginHeaderActions: @Composable RowScope.(DockPluginWindow) -> Unit,
    pluginContentFor: @Composable (DockPluginWindow) -> Unit,
    onActivatePlugin: (String) -> Unit,
    onPluginDragStart: (DockPluginWindow, Offset) -> Unit,
    onPluginClose: (DockPluginWindow) -> Unit,
    onActivate: (String, DockPanelId) -> Unit,
    onDoubleClickTab: (DockPanelId) -> Unit,
    onDragStart: (DockPanelId, Offset, String) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onFloat: (DockPanelId, String) -> Unit,
    onRegisterBounds: (String, Rect) -> Unit,
    onRegisterStripBounds: (String, Rect) -> Unit,
    onRegisterChips: (String, List<TabChipBoundsInfo>) -> Unit,
    accent: Color,
    secondary: Color,
    collapsed: Boolean = false,
    onToggleCollapse: () -> Unit = {}
) {
    val p = LocalStudioPalette.current
    val shape = StudioRoundedShape(12.dp)
    val tabShape = StudioRoundedShape(8.dp)
    // ==== Tab-switch cost, re-measured on this exact code path (keep-alive already reverted) ====
    // 1. The switch itself is LOCAL only: `onActivate` writes `localActiveByGroup[path]` and never
    //    calls `commit(...)` / `onSnapshotChange(...)`, so there is no snapshot copy, no layout
    //    codec encode, no settings write and no re-layout of the tree. Keep it that way.
    // 2. That one SnapshotStateMap write still invalidates every `activeByPath[path]` reader,
    //    because a state map tracks the whole map record rather than a single key, so every
    //    TabGroup in the tree runs its body once. That floor is cheap: a strip is a few chips.
    // 3. The REAL residual cost is the CONTENT AREA, i.e. `movers.render(effectiveActive)`:
    //    with single-active rendering the incoming panel (ArrangementView / PianoRollEditor /
    //    DeviceRack) is composed from scratch and the outgoing one disposed. That panel-body
    //    composition dominates the switch, not the tab strip. Keep-alive removed it but let AAP
    //    SurfaceView GUIs bleed through, so single-active stays; what is safe to remove is the
    //    extra churn around it:
    //      * chip callbacks are remembered -> stable identities, `key(panel)` chips can skip;
    //      * `chipMap` is keyed on `path` ONLY (never on `group.tabs`: a list whose identity
    //        changes on every structural edit, which needlessly rebuilt the measurement map);
    //      * every chip's `titleOf(panel)` / `iconOf(panel)` lookup is resolved once per panel
    //        inside [DockTabChip] instead of on every strip recomposition.
    // =============================================================================================
    val chipMap = remember(path) { mutableStateMapOf<DockPanelId, TabChipBoundsInfo>() }
    val activePlugin = dockedPlugins.firstOrNull { it.key == activeDockedPluginKey }
    // Local-only active tab so switching is instantaneous (no snapshot/persist churn).
    val effectiveActive = activePanelOverride?.takeIf { it in group.tabs } ?: group.active

    // Live handles: remembered chip lambdas keep a stable identity (so `key(panel)` chips can skip
    // recomposition) while still always invoking the newest callback instances.
    val latestOnActivate = rememberUpdatedState(onActivate)
    val latestOnDoubleClick = rememberUpdatedState(onDoubleClickTab)
    val latestOnDragStart = rememberUpdatedState(onDragStart)
    val latestOnDragDelta = rememberUpdatedState(onDragDelta)
    val latestOnDragEnd = rememberUpdatedState(onDragEnd)
    val latestOnDragCancel = rememberUpdatedState(onDragCancel)
    val latestOnRegisterChips = rememberUpdatedState(onRegisterChips)
    val latestTabs = rememberUpdatedState(group.tabs)
    // Panel independent -> one instance per group, shared by every chip.
    val chipDragDelta: (Offset) -> Unit = remember { { delta: Offset -> latestOnDragDelta.value(delta) } }
    val chipDragEnd: () -> Unit = remember { { latestOnDragEnd.value() } }
    val chipDragCancel: () -> Unit = remember { { latestOnDragCancel.value() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(1.dp)
            .clip(shape)
            .background(p.bgPanel.copy(alpha = 0.40f))
            .border(0.6.dp, p.borderHairline, shape)
            .onGloballyPositioned { coords -> onRegisterBounds(path, coords.boundsInRoot()) }
    ) {
        DockHeaderBar(
            modifier = Modifier.onGloballyPositioned { onRegisterStripBounds(path, it.boundsInRoot()) }
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                group.tabs.forEachIndexed { idx, panel ->
                    key(panel) {
                        // Stable per (path, panel): every one of these used to be a fresh lambda on
                        // each strip recomposition, which invalidated the chip's parameters.
                        val chipOnActivate: () -> Unit = remember(path, panel) {
                            { latestOnActivate.value(path, panel) }
                        }
                        val chipOnDoubleClick: () -> Unit = remember(path, panel) {
                            { latestOnDoubleClick.value(panel) }
                        }
                        val chipOnDragStart: (Offset) -> Unit = remember(path, panel) {
                            { pointer: Offset -> latestOnDragStart.value(panel, pointer, path) }
                        }
                        val chipOnMeasured: (TabChipBoundsInfo) -> Unit = remember(path, panel) {
                            { info: TabChipBoundsInfo ->
                                chipMap[panel] = info
                                latestOnRegisterChips.value(path, latestTabs.value.mapNotNull { chipMap[it] })
                            }
                        }
                        DockTabChip(
                            panel = panel,
                            index = idx,
                            titleOf = titleOf,
                            iconOf = iconOf,
                            active = activePlugin == null && effectiveActive == panel,
                            accent = accent,
                            onActivate = chipOnActivate,
                            onDoubleClick = chipOnDoubleClick,
                            onDragStart = chipOnDragStart,
                            onDragDelta = chipDragDelta,
                            onDragEnd = chipDragEnd,
                            onDragCancel = chipDragCancel,
                            onMeasured = chipOnMeasured
                        )
                    }
                }
                dockedPlugins.forEach { pWin ->
                    key("docked_plugin", pWin.key) {
                        val isPluginActive = activePlugin?.key == pWin.key
                        var pluginChipRoot by remember { mutableStateOf(Offset.Zero) }
                        val latestPluginDragStart by rememberUpdatedState(onPluginDragStart)
                        val latestDragDelta by rememberUpdatedState(onDragDelta)
                        val latestDragEnd by rememberUpdatedState(onDragEnd)
                        val latestDragCancel by rememberUpdatedState(onDragCancel)
                        val latestOnActivatePlugin by rememberUpdatedState(onActivatePlugin)
                        val tabKey = "docked_plugin:${pWin.key}"
                        Row(
                            modifier = Modifier
                                .onGloballyPositioned { pluginChipRoot = it.positionInRoot() }
                                .height(22.dp)
                                .clip(tabShape)
                                .background(if (isPluginActive) secondary.copy(alpha = 0.18f) else p.bgSurface.copy(alpha = 0.7f))
                                .border(
                                    width = if (isPluginActive) 0.8.dp else 0.5.dp,
                                    color = if (isPluginActive) secondary.copy(alpha = 0.5f) else Color.Transparent,
                                    shape = tabShape
                                )
                                .pointerInput(tabKey) {
                                    // Zero-delay single-tap activation + time-threshold tab drag.
                                    val holdMs = 220L
                                    val slopPx = 8.dp.toPx()
                                    val maxTapMs = (viewConfiguration.longPressTimeoutMillis - 20L).coerceIn(280L, 420L)
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val downTime = android.os.SystemClock.uptimeMillis()
                                        val downPos = down.position
                                        var started = false
                                        var movedBeyondSlop = false
                                        var lastPos = downPos
                                        while (true) {
                                            val ev = awaitPointerEvent(PointerEventPass.Main)
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            val held = android.os.SystemClock.uptimeMillis() - downTime
                                            val moved = (ch.position - downPos).getDistance()
                                            if (moved > slopPx) movedBeyondSlop = true
                                            if (!started) {
                                                if (held >= holdMs && moved > slopPx) {
                                                    started = true
                                                    latestPluginDragStart(pWin, pluginChipRoot + ch.position)
                                                    lastPos = ch.position
                                                }
                                            } else {
                                                ch.consume()
                                                val delta = ch.position - lastPos
                                                lastPos = ch.position
                                                if (delta != Offset.Zero) latestDragDelta(delta)
                                            }
                                            if (!ch.pressed) {
                                                if (started) {
                                                    latestDragEnd()
                                                } else if (!movedBeyondSlop && !ch.isConsumed && held < maxTapMs) {
                                                    ch.consume()
                                                    latestOnActivatePlugin(pWin.key)
                                                }
                                                break
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(pluginIcon, null, tint = if (isPluginActive) secondary else p.textSecondary, modifier = Modifier.size(11.dp))
                            Text(
                                text = pluginTitle(pWin),
                                color = if (isPluginActive) secondary else p.textSecondary,
                                fontSize = 10.5.sp,
                                fontWeight = if (isPluginActive) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 120.dp)
                            )
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = p.textMuted,
                                modifier = Modifier
                                    .size(13.dp)
                                    .clickable { onPluginClose(pWin) }
                            )
                        }
                    }
                }
            }
            if (activePlugin != null) {
                pluginHeaderActions(activePlugin)
            }
            // Minimize the whole pane to just this tab strip; tap again to expand.
            Icon(
                imageVector = if (collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                contentDescription = if (collapsed) "展开面板" else "折叠到标签栏",
                tint = p.textMuted,
                modifier = Modifier
                    .size(20.dp)
                    .clip(StudioRoundedShape(6.dp))
                    .clickable { onToggleCollapse() }
                    .padding(4.dp)
            )
            // NOTE: the per-pane "float this panel" button was removed by request
            // (free-window detaching is still available by dragging the tab out).
        }
        // Keep-alive cache for visited NON-PLUGIN core panels inside this group (so switching between
        // Arrangement / Piano Roll / Library / AI is instant without re-composing heavy trees from
        // scratch), WHILE keeping AAP plugin content strictly single-active:
        //  * `activePlugin != null`: only `pluginContentFor(activePlugin)` is composed (and core tabs
        //    are NOT composed behind it, or vice versa, so AAP SurfaceView GUIs can NEVER bleed through
        //    on top of other tabs!).
        //  * `DeviceRack` / `BottomDock` may itself embed an inline AAP SurfaceView when
        //    `autoEmbedAapGuiInRack` is on; therefore `DEVICE_RACK` and `BOTTOM_DOCK` are NEVER kept
        //    alive in the background at alpha=0.
        //  * When switching from a keep-alive core tab to `DEVICE_RACK`/`BOTTOM_DOCK`, keep the other
        //    visited core tabs composed behind it at alpha=0 (they have no SurfaceView, and `movers`
        //    can only be invoked once per active panel!), and only unmount keep-alive when a docked
        //    plugin tab (`activePlugin != null`) is active or a panel leaves `group.tabs`.
        val visitedKeepAliveTabs = remember(path) { mutableStateListOf<DockPanelId>() }
        LaunchedEffect(effectiveActive, group.tabs, activePlugin) {
            visitedKeepAliveTabs.removeAll { it !in group.tabs || it == DockPanelId.DEVICE_RACK || it == DockPanelId.BOTTOM_DOCK }
            if (activePlugin == null &&
                effectiveActive in group.tabs &&
                effectiveActive != DockPanelId.DEVICE_RACK &&
                effectiveActive != DockPanelId.BOTTOM_DOCK &&
                effectiveActive !in visitedKeepAliveTabs
            ) {
                visitedKeepAliveTabs.add(effectiveActive)
            }
        }
        val activeIsSurfaceSafe = effectiveActive != DockPanelId.DEVICE_RACK && effectiveActive != DockPanelId.BOTTOM_DOCK
        if (!collapsed) Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(p.bgCanvas)
        ) {
            if (activePlugin != null) {
                pluginContentFor(activePlugin)
            } else {
                val keepAlivePanels = visitedKeepAliveTabs.filter { it in group.tabs }
                if (!activeIsSurfaceSafe) {
                    // DEVICE_RACK / BOTTOM_DOCK may contain an inline AAP SurfaceView; render strictly
                    // single-active without background siblings so nothing competes with the SurfaceView
                    // and switching back out disposes it cleanly.
                    key(effectiveActive) {
                        movers.render(effectiveActive)
                    }
                } else {
                    keepAlivePanels.forEach { panel ->
                        key(panel) {
                            val isShown = panel == effectiveActive
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (isShown) {
                                            Modifier
                                        } else {
                                            Modifier
                                                .graphicsLayer { alpha = 0f }
                                                .zIndex(-1f)
                                                .pointerInput(Unit) {
                                                    awaitPointerEventScope {
                                                        while (true) {
                                                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                                        }
                                                    }
                                                }
                                        }
                                    )
                            ) {
                                movers.render(panel, isShown)
                            }
                        }
                    }
                    if (effectiveActive !in keepAlivePanels) {
                        key(effectiveActive) {
                            movers.render(effectiveActive)
                        }
                    }
                }
            }
        }
    }
}

/** Compact tab chip matching the classic Device Rack / Piano Roll tab style. */
@Composable
private fun DockTabChip(
    panel: DockPanelId,
    index: Int,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    active: Boolean,
    accent: Color,
    onActivate: () -> Unit,
    onDoubleClick: () -> Unit = {},
    onDragStart: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onMeasured: (TabChipBoundsInfo) -> Unit
) {
    val p = LocalStudioPalette.current
    var chipRoot by remember { mutableStateOf(Offset.Zero) }
    val chipShape = StudioRoundedShape(8.dp)
    val bgAlpha by animateFloatAsState(if (active) 0.16f else 0.05f, tween(120), label = "dockTabBg")
    val fg = if (active) accent else p.textSecondary
    // A title may be assembled by string concatenation in `titleOf`; resolve it once per panel
    // (and only again if the lookup itself changes) instead of on every strip recomposition.
    val title = remember(panel, titleOf) { titleOf(panel) }
    val icon = remember(panel, iconOf) { iconOf(panel) }

    val latestOnActivate by rememberUpdatedState(onActivate)
    val latestOnDoubleClick by rememberUpdatedState(onDoubleClick)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)

    var lastTapMs by remember(panel) { mutableLongStateOf(0L) }

    Row(
        modifier = Modifier
            .onGloballyPositioned { coords ->
                chipRoot = coords.positionInRoot()
                onMeasured(TabChipBoundsInfo(panel, index, coords.boundsInRoot()))
            }
            .height(22.dp)
            .clip(chipShape)
            .background(if (active) accent.copy(alpha = bgAlpha) else p.bgSurface.copy(alpha = 0.7f))
            .border(
                width = if (active) 0.8.dp else 0.5.dp,
                color = if (active) accent.copy(alpha = 0.45f) else Color.Transparent,
                shape = chipShape
            )
            .pointerInput(panel) {
                // Zero-delay single-tap activation + time-threshold tab drag:
                //  - Do NOT use detectTapGestures(onDoubleTap = ...) because Compose waits ~300ms
                //    before firing onTap, making tab switching feel sluggish.
                //  - Instead, fire onActivate() immediately on finger-up and trigger onDoubleClick()
                //    if a second clean tap arrives within 320ms.
                //  - A quick horizontal swipe lets the strip scroll; holding >=220ms + move starts drag.
                val holdMs = 220L
                val slopPx = 8.dp.toPx()
                val maxTapMs = (viewConfiguration.longPressTimeoutMillis - 20L).coerceIn(280L, 420L)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = android.os.SystemClock.uptimeMillis()
                    val downPos = down.position
                    var started = false
                    var movedBeyondSlop = false
                    var lastPos = downPos
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        val held = android.os.SystemClock.uptimeMillis() - downTime
                        val moved = (ch.position - downPos).getDistance()
                        if (moved > slopPx) movedBeyondSlop = true
                        if (!started) {
                            if (held >= holdMs && moved > slopPx) {
                                started = true
                                // Anchor the drag at the LIVE finger position: by the time the hold
                                // threshold is reached the finger has already travelled away from
                                // `downPos`, and anchoring there made the ghost/drop point trail the
                                // finger by exactly that launch distance (worse the faster you start).
                                latestOnDragStart(chipRoot + ch.position)
                                lastPos = ch.position
                            }
                        } else {
                            ch.consume()
                            val delta = ch.position - lastPos
                            lastPos = ch.position
                            if (delta != Offset.Zero) latestOnDragDelta(delta)
                        }
                        if (!ch.pressed) {
                            if (started) {
                                latestOnDragEnd()
                            } else if (!movedBeyondSlop && !ch.isConsumed && held < maxTapMs) {
                                ch.consume()
                                val now = android.os.SystemClock.uptimeMillis()
                                latestOnActivate()
                                if (now - lastTapMs in 1L..320L) {
                                    lastTapMs = 0L
                                    latestOnDoubleClick()
                                } else {
                                    lastTapMs = now
                                }
                            }
                            break
                        }
                    }
                }
            }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
        Text(
            text = title,
            color = fg,
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp)
        )
    }
}

/** Floating workspace panel with true tabbed header matching dock windows and plugin windows. */
@Composable
private fun DockFloatingPanel(
    window: DockFloatingWindow,
    windowIndex: Int,
    hostSize: IntSize,
    titleOf: (DockPanelId) -> String,
    iconOf: (DockPanelId) -> ImageVector,
    content: @Composable () -> Unit,
    snapPosition: (Float, Float, Float, Float) -> Pair<Float, Float>,
    onActivateTab: (DockPanelId) -> Unit,
    onTabDragStart: (DockPanelId, Offset) -> Unit,
    onTabDragDelta: (Offset) -> Unit,
    onTabDragEnd: () -> Unit,
    onTabDragCancel: () -> Unit,
    onRegisterStripBounds: (Rect) -> Unit,
    onRegisterChips: (List<TabChipBoundsInfo>) -> Unit,
    onCommit: (Float, Float, Float, Float) -> Unit,
    onFocus: () -> Unit,
    onDockBack: () -> Unit
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val shape = StudioRoundedShape(12.dp)
    // Keyed on `windowIndex` ONLY: keying this on `window.tabs` (a list whose identity changes on
    // every structural edit) rebuilt the chip measurement map for nothing.
    val chipMap = remember(windowIndex) { mutableStateMapOf<DockPanelId, TabChipBoundsInfo>() }
    val latestTabs = rememberUpdatedState(window.tabs)
    LaunchedEffect(window.tabs) {
        val valid = window.tabs.toSet()
        chipMap.keys.filter { it !in valid }.forEach { chipMap.remove(it) }
    }

    val minFloatingW = when (window.active) {
        DockPanelId.LIBRARY -> 200f
        DockPanelId.AI_ASSISTANT -> 230f
        else -> MIN_FLOATING_W_DP
    }
    val hostWDp = with(density) { hostSize.width.toDp().value }
    val maxWindowWidthDp = when {
        hostWDp <= 1f -> window.widthDp.coerceAtLeast(minFloatingW)
        window.tabs.size == 1 && window.active == DockPanelId.LIBRARY ->
            (hostWDp * 0.36f).coerceIn(220f, 320f)
        window.tabs.size == 1 && window.active == DockPanelId.AI_ASSISTANT ->
            (hostWDp * 0.42f).coerceIn(240f, 360f)
        else -> (hostWDp * 0.72f).coerceAtLeast(minFloatingW)
    }
    var posX by remember(windowIndex) { mutableFloatStateOf(window.xDp) }
    var posY by remember(windowIndex) { mutableFloatStateOf(window.yDp) }
    var sizeW by remember(windowIndex) { mutableFloatStateOf(window.widthDp.coerceIn(minFloatingW, maxWindowWidthDp)) }
    var sizeH by remember(windowIndex) { mutableFloatStateOf(window.heightDp) }
    LaunchedEffect(window.xDp, window.yDp, window.widthDp, window.heightDp, maxWindowWidthDp) {
        if (window.xDp != posX) posX = window.xDp
        if (window.yDp != posY) posY = window.yDp
        val cappedW = window.widthDp.coerceIn(minFloatingW, maxWindowWidthDp)
        if (cappedW != sizeW) sizeW = cappedW
        if (window.heightDp != sizeH) sizeH = window.heightDp
    }

    // Live handles + stable chip callbacks (same reasoning as in DockTabGroupView): remembered
    // lambda instances keep `key(panel)` chips skippable while still calling the newest callbacks.
    val latestOnActivateTab = rememberUpdatedState(onActivateTab)
    val latestOnTabDragStart = rememberUpdatedState(onTabDragStart)
    val latestOnTabDragDelta = rememberUpdatedState(onTabDragDelta)
    val latestOnTabDragEnd = rememberUpdatedState(onTabDragEnd)
    val latestOnTabDragCancel = rememberUpdatedState(onTabDragCancel)
    val latestOnRegisterChips = rememberUpdatedState(onRegisterChips)
    val latestOnDockBack = rememberUpdatedState(onDockBack)
    val chipOnDockBack: () -> Unit = remember { { latestOnDockBack.value() } }
    val chipOnDragDelta: (Offset) -> Unit = remember { { delta: Offset -> latestOnTabDragDelta.value(delta) } }
    val chipOnDragEnd: () -> Unit = remember { { latestOnTabDragEnd.value() } }
    val chipOnDragCancel: () -> Unit = remember { { latestOnTabDragCancel.value() } }

    Box(
        modifier = Modifier
            // Plain layout offset driven by the real dp position: every drag frame moves the window
            // itself (posX/posY), exactly like the original simple implementation.
            .offset { IntOffset(with(density) { posX.dp.toPx() }.roundToInt(), with(density) { posY.dp.toPx() }.roundToInt()) }
            .width(sizeW.coerceAtMost(maxWindowWidthDp).dp)
            .height(sizeH.dp)
            .zIndex(window.zIndex.toFloat())
            .shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(p.bgElevated)
            .border(1.dp, p.accentPrimary.copy(alpha = 0.38f), shape)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) onFocus()
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DockHeaderBar(
                modifier = Modifier
                    .onGloballyPositioned { onRegisterStripBounds(it.boundsInRoot()) }
                    // Whole-title-bar move: blank header pixels (outside the tab chips and the
                    // fullscreen button) drag the window; the chips/button keep consuming their own.
                    .then(
                        rememberHeaderWindowDrag(
                            key = windowIndex,
                            getWindowOriginPx = {
                                with(density) { Offset(posX.dp.toPx(), posY.dp.toPx()) }
                            },
                            onMoveToOriginPx = { originPx ->
                                val rawX = with(density) { originPx.x.toDp().value }
                                val rawY = with(density) { originPx.y.toDp().value }
                                val hostWDp = with(density) { hostSize.width.toDp().value }.coerceAtLeast(sizeW)
                                val hostHDp = with(density) { hostSize.height.toDp().value }.coerceAtLeast(sizeH)
                                posX = rawX.coerceIn(0f, (hostWDp - 72f).coerceAtLeast(0f))
                                posY = rawY.coerceIn(0f, (hostHDp - 40f).coerceAtLeast(0f))
                            },
                            onDragEnd = {
                                val (sx, sy) = snapPosition(posX, posY, sizeW, sizeH)
                                posX = sx
                                posY = sy
                                onCommit(sx, sy, sizeW, sizeH)
                            }
                        )
                    )
            ) {
                // Full-width strip container + CONTENT-SIZED scrollable chip row: the empty space to
                // the right of the last chip must belong to the title bar (not to the scrollable Row),
                // otherwise `horizontalScroll` - whose canDrag only excludes the mouse, even when
                // there is nothing to scroll - would swallow every touch drag started there and the
                // window would never move.
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        window.tabs.forEachIndexed { idx, panel ->
                            key(panel) {
                                // Stable per panel: these were fresh lambdas on every recomposition.
                                val chipOnActivate: () -> Unit = remember(panel) {
                                    { latestOnActivateTab.value(panel) }
                                }
                                val chipOnDragStart: (Offset) -> Unit = remember(panel) {
                                    { pointer: Offset -> latestOnTabDragStart.value(panel, pointer) }
                                }
                                val chipOnMeasured: (TabChipBoundsInfo) -> Unit = remember(panel) {
                                    { info: TabChipBoundsInfo ->
                                        chipMap[panel] = info
                                        latestOnRegisterChips.value(latestTabs.value.mapNotNull { chipMap[it] })
                                    }
                                }
                                DockTabChip(
                                    panel = panel,
                                    index = idx,
                                    titleOf = titleOf,
                                    iconOf = iconOf,
                                    active = window.active == panel,
                                    accent = p.accentPrimary,
                                    onActivate = chipOnActivate,
                                    onDoubleClick = chipOnDockBack,
                                    onDragStart = chipOnDragStart,
                                    onDragDelta = chipOnDragDelta,
                                    onDragEnd = chipOnDragEnd,
                                    onDragCancel = chipOnDragCancel,
                                    onMeasured = chipOnMeasured
                                )
                            }
                        }
                    }
                }
                Icon(
                    imageVector = Icons.Default.Fullscreen,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(StudioRoundedShape(5.dp))
                        .clickable { onDockBack() }
                        .padding(4.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(p.bgCanvas)
            ) {
                content()
            }
        }
        DockResizeGrip(
            onResize = { dx, dy ->
                val maxH = with(density) { hostSize.height.toDp().value }
                sizeW = (sizeW + dx).coerceIn(minFloatingW, maxWindowWidthDp)
                sizeH = (sizeH + dy).coerceIn(MIN_FLOATING_H_DP, max(maxH, MIN_FLOATING_H_DP))
            },
            onCommit = { onCommit(posX, posY, sizeW.coerceIn(minFloatingW, maxWindowWidthDp), sizeH) }
        )
    }
}

/** AAP plugin GUI window rendered with the unified single-row tab bar chrome + draggable tab to dock + unoccluded resize grip. */
@Composable
private fun DockPluginWindowFrame(
    window: DockPluginWindow,
    hostSize: IntSize,
    title: String,
    icon: ImageVector,
    snapPosition: (Float, Float, Float, Float) -> Pair<Float, Float>,
    headerActions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit,
    onTabDragStart: (Offset) -> Unit = {},
    onTabDragDelta: (Offset) -> Unit = {},
    onTabDragEnd: () -> Unit = {},
    onTabDragCancel: () -> Unit = {},
    onCommit: (Float, Float, Float, Float) -> Unit,
    onFocus: () -> Unit,
    onClose: () -> Unit
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val shape = StudioRoundedShape(12.dp)
    val tabShape = StudioRoundedShape(8.dp)

    var posX by remember(window.key) { mutableFloatStateOf(window.xDp) }
    var posY by remember(window.key) { mutableFloatStateOf(window.yDp) }
    var sizeW by remember(window.key) { mutableFloatStateOf(window.widthDp) }
    var sizeH by remember(window.key) { mutableFloatStateOf(window.heightDp) }
    // A re-summoned plugin window may carry a width far wider than the host should show: cap it at
    // 80% of the host width, never below MIN_FLOATING_W_DP. `hostSize` is IntSize.Zero on the very
    // first frame, and `coerceAtLeast` is what keeps that 0f cap from crushing the window to minimum.
    val maxWindowWidthDp = (with(density) { hostSize.width.toDp().value } * 0.8f)
        .coerceAtLeast(MIN_FLOATING_W_DP)
    LaunchedEffect(window.xDp, window.yDp, window.widthDp, window.heightDp) {
        if (window.xDp != posX) posX = window.xDp
        if (window.yDp != posY) posY = window.yDp
        val cappedW = window.widthDp.coerceAtMost(maxWindowWidthDp)
        if (cappedW != sizeW) sizeW = cappedW
        if (window.heightDp != sizeH) sizeH = window.heightDp
    }

    var pluginTabRoot by remember { mutableStateOf(Offset.Zero) }
    val latestTabDragStart by rememberUpdatedState(onTabDragStart)
    val latestTabDragDelta by rememberUpdatedState(onTabDragDelta)
    val latestTabDragEnd by rememberUpdatedState(onTabDragEnd)
    val latestTabDragCancel by rememberUpdatedState(onTabDragCancel)

    Box(
        modifier = Modifier
            // Plain placement offset driven by the real dp position: a drag frame writes posX/posY,
            // exactly like the original simple implementation. (A `graphicsLayer` translation is not
            // used here on purpose: this frame hosts an AAP plugin's native GUI, a real SurfaceView
            // that is laid out by the View system and does not follow Compose render-node /
            // `graphicsLayer` transforms, so it would be left behind while only the chrome moved.)
            .offset {
                IntOffset(
                    with(density) { posX.dp.toPx() }.roundToInt(),
                    with(density) { posY.dp.toPx() }.roundToInt()
                )
            }
            .width(sizeW.coerceAtMost(maxWindowWidthDp).dp)
            .height(sizeH.dp)
            .zIndex(window.zIndex.toFloat())
            .shadow(18.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(p.bgElevated)
            .border(1.dp, p.accentSecondary.copy(alpha = 0.45f), shape)
            .pointerInput(window.key) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) onFocus()
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DockHeaderBar(
                modifier = Modifier
                    // Whole-title-bar move: the Spacer / gaps between the tab, the header actions and
                    // the close button all drag the window; the tab and the buttons keep their gestures.
                    .then(
                        rememberHeaderWindowDrag(
                            key = window.key,
                            getWindowOriginPx = {
                                with(density) { Offset(posX.dp.toPx(), posY.dp.toPx()) }
                            },
                            onMoveToOriginPx = { originPx ->
                                val rawX = with(density) { originPx.x.toDp().value }
                                val rawY = with(density) { originPx.y.toDp().value }
                                val hostWDp = with(density) { hostSize.width.toDp().value }.coerceAtLeast(sizeW)
                                val hostHDp = with(density) { hostSize.height.toDp().value }.coerceAtLeast(sizeH)
                                posX = rawX.coerceIn(0f, (hostWDp - 72f).coerceAtLeast(0f))
                                posY = rawY.coerceIn(0f, (hostHDp - 40f).coerceAtLeast(0f))
                            },
                            onDragEnd = {
                                val (sx, sy) = snapPosition(posX, posY, sizeW, sizeH)
                                posX = sx
                                posY = sy
                                onCommit(sx, sy, sizeW, sizeH)
                            }
                        )
                    )
            ) {
                // Draggable plugin tab chip: drag onto any workspace pane tab strip to dock/merge!
                Row(
                    modifier = Modifier
                        .onGloballyPositioned { pluginTabRoot = it.positionInRoot() }
                        .height(22.dp)
                        .clip(tabShape)
                        .background(p.accentSecondary.copy(alpha = 0.16f))
                        .border(0.8.dp, p.accentSecondary.copy(alpha = 0.45f), tabShape)
                        .pointerInput(window.key) {
                            detectDragGestures(
                                onDragStart = { offset -> latestTabDragStart(pluginTabRoot + offset) },
                                onDragEnd = { latestTabDragEnd() },
                                onDragCancel = { latestTabDragCancel() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    latestTabDragDelta(amount)
                                }
                            )
                        }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(icon, null, tint = p.accentSecondary, modifier = Modifier.size(11.dp))
                    Text(
                        text = title,
                        color = p.accentSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 130.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                headerActions()
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    tint = p.textMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(StudioRoundedShape(5.dp))
                        .clickable { onClose() }
                        .padding(4.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0C0E13))
            ) {
                content()
            }
            // Dedicated 16dp bottom footer strip strictly OUTSIDE the SurfaceView region so
            // AudioPluginSurfaceView's `setZOrderOnTop(true)` never occludes the bottom-right resize grip!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .background(p.bgPanel),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.weight(1f))
                DockResizeGrip(
                    onResize = { dx, dy ->
                        val maxH = with(density) { hostSize.height.toDp().value }
                        sizeW = (sizeW + dx).coerceIn(MIN_FLOATING_W_DP, maxWindowWidthDp)
                        sizeH = (sizeH + dy).coerceIn(MIN_FLOATING_H_DP, max(maxH, MIN_FLOATING_H_DP))
                    },
                    onCommit = { onCommit(posX, posY, sizeW.coerceAtMost(maxWindowWidthDp), sizeH) }
                )
            }
        }
    }
}

@Composable
private fun DockResizeGrip(
    onResize: (Float, Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val latestOnResize by rememberUpdatedState(onResize)
    val latestOnCommit by rememberUpdatedState(onCommit)
    Box(
        modifier = modifier
            .size(22.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, amount ->
                        change.consume()
                        latestOnResize(with(density) { amount.x.toDp().value }, with(density) { amount.y.toDp().value })
                    },
                    onDragEnd = { latestOnCommit() },
                    onDragCancel = { latestOnCommit() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val grip = p.textMuted.copy(alpha = 0.75f)
        Canvas(modifier = Modifier.size(10.dp)) {
            val strokeW = 1.4.dp.toPx()
            drawLine(grip, Offset(size.width * 0.25f, size.height), Offset(size.width, size.height * 0.25f), strokeW)
            drawLine(grip, Offset(size.width * 0.6f, size.height), Offset(size.width, size.height * 0.6f), strokeW)
        }
    }
}

@Composable
private fun DockTabInsertCursor(
    rect: Rect,
    hostOrigin: Offset,
    accent: Color
) {
    val density = LocalDensity.current
    val x = rect.left - hostOrigin.x
    val y = rect.top - hostOrigin.y
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .zIndex(995f)
            .clip(CircleShape)
            .background(accent)
    )
}

@Composable
private fun DockGutterHighlight(
    rect: Rect,
    axis: DockSplitAxis,
    hostOrigin: Offset,
    accent: Color
) {
    val density = LocalDensity.current
    val padPx = with(density) { 4.dp.toPx() }
    val x = rect.left - hostOrigin.x - (if (axis == DockSplitAxis.HORIZONTAL) padPx else 0f)
    val y = rect.top - hostOrigin.y - (if (axis == DockSplitAxis.VERTICAL) padPx else 0f)
    val w = rect.width + (if (axis == DockSplitAxis.HORIZONTAL) padPx * 2 else 0f)
    val h = rect.height + (if (axis == DockSplitAxis.VERTICAL) padPx * 2 else 0f)
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .zIndex(994f)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.65f))
    )
}

@Composable
private fun DockEdgeHighlight(
    rect: Rect,
    hostOrigin: Offset,
    accent: Color
) {
    val density = LocalDensity.current
    val x = rect.left - hostOrigin.x
    val y = rect.top - hostOrigin.y
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .zIndex(994f)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.65f))
    )
}

@Composable
private fun DockDragGhost(
    pointer: Offset,
    hostOrigin: Offset,
    label: String,
    accent: Color
) {
    val p = LocalStudioPalette.current
    val x = pointer.x - hostOrigin.x
    val y = pointer.y - hostOrigin.y
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .zIndex(999f)
            // Center the ghost directly above the finger tip so there is no bottom-right offset drift
            .graphicsLayer {
                translationX = -size.width * 0.5f
                translationY = -size.height * 0.5f
            }
            .shadow(10.dp, StudioRoundedShape(8.dp))
            .clip(StudioRoundedShape(8.dp))
            .background(p.bgFloating.copy(alpha = 0.96f))
            .border(1.dp, accent.copy(alpha = 0.85f), StudioRoundedShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Default.DragIndicator, null, tint = accent, modifier = Modifier.size(11.dp))
            Text(
                text = label,
                color = p.textPrimary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
    }
}
