package com.irideswave.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.irideswave.app.ui.theme.LocalAnimationSpeed
import com.irideswave.app.ui.theme.LocalStudioAmbientBackdrop
import com.irideswave.app.ui.theme.LocalStudioPalette
import com.irideswave.app.ui.theme.LiquidGlassBox
import com.irideswave.app.ui.theme.StudioBackdropState
import com.irideswave.app.ui.theme.StudioMotion
import com.irideswave.app.ui.theme.StudioRoundedShape
import com.irideswave.app.ui.theme.StudioTokens
import com.irideswave.app.ui.theme.captureStudioBackdrop
import com.irideswave.app.ui.theme.rememberStudioBackdropState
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

private val COLLAPSED_STRIP_HEIGHT: Dp = StudioTokens.DockHeaderHeight + 2.dp
private const val COLLAPSED_EXPAND_DRAG_DP = 28f
private const val MIN_SPLIT_WIDTH_DP = 78f
private const val MIN_SPLIT_HEIGHT_DP = 56f
private const val SNAP_COLLAPSE_WIDTH_DP = 54f
private const val SNAP_COLLAPSE_HEIGHT_DP = 42f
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

private data class RailTabItem(
    val key: Any,
    val title: String,
    val icon: ImageVector,
    val accent: Color,
    val active: Boolean,
    val onClick: () -> Unit
)

/**
 * Returns true if [node] at [path] is directly collapsed or is a Split whose entire subtree
 * is collapsed. Supports TabGroup, PluginPane, and arbitrarily nested Split nodes.
 */
private fun isNodeCollapsed(
    node: DockNode,
    path: String,
    collapsedPaths: Set<String>
): Boolean {
    if (path in collapsedPaths) return true
    return when (node) {
        is DockNode.TabGroup, is DockNode.PluginPane -> false
        is DockNode.Split -> {
            val firstPath = DockTreeOps.childPath(path, 0)
            val secondPath = DockTreeOps.childPath(path, 1)
            isNodeCollapsed(node.first, firstPath, collapsedPaths) &&
                isNodeCollapsed(node.second, secondPath, collapsedPaths)
        }
    }
}

/** Collects every valid node path (Split, TabGroup, PluginPane) inside [node]. */
private fun collectValidNodePaths(
    node: DockNode,
    path: String = "",
    out: MutableSet<String> = mutableSetOf()
): Set<String> {
    out.add(path)
    if (node is DockNode.Split) {
        collectValidNodePaths(node.first, DockTreeOps.childPath(path, 0), out)
        collectValidNodePaths(node.second, DockTreeOps.childPath(path, 1), out)
    }
    return out
}

/** Returns the sibling path under the same parent Split, or null for the root path. */
private fun siblingPathOf(path: String): String? {
    if (path.isEmpty()) return null
    val siblingIndex = if (path.last() == '0') '1' else '0'
    return path.dropLast(1) + siblingIndex
}

/** Removes [path] and any descendant path under it from [collapsedMap]. */
private fun clearCollapsedSubtree(path: String, collapsedMap: MutableMap<String, Boolean>) {
    if (path.isEmpty()) {
        collapsedMap.clear()
        return
    }
    collapsedMap.keys.filter { it == path || it.startsWith(path) }.forEach {
        collapsedMap.remove(it)
    }
}

/** Removes any collapsed Split ancestor above [path] so the node can become visible again. */
private fun clearCollapsedAncestors(path: String, collapsedMap: MutableMap<String, Boolean>) {
    var anc = path.dropLast(1)
    while (anc.isNotEmpty()) {
        collapsedMap.remove(anc)
        anc = anc.dropLast(1)
    }
    collapsedMap.remove("")
}

/** Collects tree paths of every [DockNode.TabGroup] whose persisted `collapsed` flag is true. */
private fun collectTreeCollapsedGroupPaths(
    node: DockNode,
    path: String = "",
    out: MutableSet<String> = mutableSetOf()
): Set<String> {
    when (node) {
        is DockNode.TabGroup -> if (node.collapsed) out.add(path)
        is DockNode.PluginPane -> Unit
        is DockNode.Split -> {
            collectTreeCollapsedGroupPaths(node.first, DockTreeOps.childPath(path, 0), out)
            collectTreeCollapsedGroupPaths(node.second, DockTreeOps.childPath(path, 1), out)
        }
    }
    return out
}

/** Returns a copy of [node] with every [DockNode.TabGroup.collapsed] synced to [collapsedPaths]. */
private fun applyCollapsedPathsToTree(
    node: DockNode,
    collapsedPaths: Set<String>,
    path: String = "",
    ancestorCollapsed: Boolean = false
): DockNode = when (node) {
    is DockNode.TabGroup -> {
        val wantCollapsed = ancestorCollapsed || (path in collapsedPaths)
        if (node.collapsed == wantCollapsed) node else node.copy(collapsed = wantCollapsed)
    }
    is DockNode.PluginPane -> node
    is DockNode.Split -> {
        val thisCollapsed = ancestorCollapsed || (path in collapsedPaths)
        val nextFirst = applyCollapsedPathsToTree(node.first, collapsedPaths, DockTreeOps.childPath(path, 0), thisCollapsed)
        val nextSecond = applyCollapsedPathsToTree(node.second, collapsedPaths, DockTreeOps.childPath(path, 1), thisCollapsed)
        if (nextFirst === node.first && nextSecond === node.second) node
        else node.copy(first = nextFirst, second = nextSecond)
    }
}

/** Semantic collapse/expand arrow matching the parent split axis and side. */
private fun collapseToggleIcon(
    parentAxis: DockSplitAxis?,
    isFirstChild: Boolean,
    collapsed: Boolean
): ImageVector = when (parentAxis) {
    DockSplitAxis.HORIZONTAL -> {
        if (isFirstChild) {
            if (collapsed) Icons.Default.ChevronRight else Icons.Default.ChevronLeft
        } else {
            if (collapsed) Icons.Default.ChevronLeft else Icons.Default.ChevronRight
        }
    }
    DockSplitAxis.VERTICAL -> {
        if (isFirstChild) {
            if (collapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess
        } else {
            if (collapsed) Icons.Default.ExpandLess else Icons.Default.ExpandMore
        }
    }
    null -> Icons.Default.ExpandLess
}

/**
 * Rotates a child composable ±90° while properly swapping measured width/height constraints so
 * vertical side rails inside horizontal splits never clip or overlap text.
 */
private fun Modifier.rotateVertical(
    counterClockwise: Boolean,
    maxLengthPx: Int
): Modifier = this.layout { measurable, constraints ->
    val maxAlong = if (constraints.hasBoundedHeight) {
        minOf(constraints.maxHeight, maxLengthPx)
    } else {
        maxLengthPx
    }
    val maxCross = if (constraints.hasBoundedWidth) {
        constraints.maxWidth
    } else {
        constraints.maxHeight
    }
    val placeable = measurable.measure(
        Constraints(
            minWidth = 0,
            maxWidth = maxAlong,
            minHeight = 0,
            maxHeight = maxCross
        )
    )
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = (placeable.height - placeable.width) / 2,
            y = (placeable.width - placeable.height) / 2
        ) {
            rotationZ = if (counterClockwise) -90f else 90f
        }
    }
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
            .fillMaxSize(),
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
            .height(StudioTokens.BorderHairline)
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
 *  - Bidirectional collapse: vertical splits fold to crisp 28dp horizontal strips; horizontal splits
 *    fold to 30dp IDE vertical side rails with rotated tab labels and instant click-to-expand.
 *  - Sibling guard ensures at least one pane under every parent split stays expanded (no dead void).
 *  - Dragging a tab into any dock/floating window's tab bar inserts & reorders it there.
 *  - Dragging a tab near a window gutter highlights the narrow gap and splits a new pane there.
 *  - Dropping away from strips & gutters detaches into a tabbed floating window.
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
    // Panes collapsed to a horizontal strip (vertical split) or vertical side rail (horizontal split),
    // keyed by the dock-tree path of the TabGroup, PluginPane, or Split subtree.
    val collapsedStrips = remember {
        mutableStateMapOf<String, Boolean>().apply {
            collectTreeCollapsedGroupPaths(snapshot.root).forEach { put(it, true) }
        }
    }
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var hostSize by remember { mutableStateOf(IntSize.Zero) }
    val dockedTreeBackdrop = rememberStudioBackdropState()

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

    // Synchronize local collapsedStrips with persisted TabGroup.collapsed flags in snapshot.root
    // (handles shortcuts, layout presets, and external tree edits as a single source of truth).
    LaunchedEffect(snapshot.root) {
        val validNodePaths = collectValidNodePaths(snapshot.root)
        val groupPaths = DockTreeOps.groupPaths(snapshot.root).toSet()
        val treeCollapsedGroups = collectTreeCollapsedGroupPaths(snapshot.root)
        collapsedStrips.keys.filter { it !in validNodePaths }.forEach { collapsedStrips.remove(it) }
        for (gp in groupPaths) {
            if (gp in treeCollapsedGroups) {
                collapsedStrips[gp] = true
            } else {
                collapsedStrips.remove(gp)
            }
        }
        collapsedStrips.keys
            .filter { it !in groupPaths && DockTreeOps.nodeAt(snapshot.root, it) is DockNode.Split }
            .forEach { splitPath ->
                val hasExpandedDescendant = groupPaths.any { gp ->
                    gp.startsWith(splitPath) && gp !in treeCollapsedGroups
                }
                if (hasExpandedDescendant) collapsedStrips.remove(splitPath)
            }
    }

    fun expandCollapsedPath(targetPath: String, activatePanel: DockPanelId? = null) {
        collapsedStrips.remove(targetPath)
        clearCollapsedAncestors(targetPath, collapsedStrips)
        val base = if (activatePanel != null) {
            DockTreeOps.setGroupCollapsed(snapshot, targetPath, collapsed = false, activatePanel = activatePanel)
        } else {
            DockTreeOps.setGroupCollapsed(snapshot, targetPath, collapsed = false)
        }
        val syncedRoot = applyCollapsedPathsToTree(base.root, collapsedStrips.keys)
        if (syncedRoot != snapshot.root || base.root != snapshot.root) {
            onSnapshotChange(base.copy(root = syncedRoot))
        }
    }

    fun toggleCollapse(targetPath: String) {
        if (targetPath.isEmpty()) return // Cannot collapse the sole root node
        val targetGroup = DockTreeOps.groupAt(snapshot.root, targetPath)
        val currentlyCollapsed = collapsedStrips.containsKey(targetPath) || targetGroup?.collapsed == true
        if (currentlyCollapsed) {
            collapsedStrips.remove(targetPath)
            clearCollapsedAncestors(targetPath, collapsedStrips)
            val nextRoot = applyCollapsedPathsToTree(snapshot.root, collapsedStrips.keys)
            if (nextRoot != snapshot.root) {
                onSnapshotChange(snapshot.copy(root = nextRoot))
            }
            return
        }
        // Prevent both siblings under the same parent Split from collapsing simultaneously.
        val sibPath = siblingPathOf(targetPath)
        if (sibPath != null) {
            val sibNode = DockTreeOps.nodeAt(snapshot.root, sibPath)
            if (sibNode != null && isNodeCollapsed(sibNode, sibPath, collapsedStrips.keys)) {
                clearCollapsedSubtree(sibPath, collapsedStrips)
            }
        }
        // Guard ancestor splits so collapsing a nested branch never leaves a parent void.
        var anc = targetPath.dropLast(1)
        while (anc.isNotEmpty()) {
            val parentNode = DockTreeOps.nodeAt(snapshot.root, anc)
            if (parentNode is DockNode.Split) {
                val leftP = DockTreeOps.childPath(anc, 0)
                val rightP = DockTreeOps.childPath(anc, 1)
                val tentative = collapsedStrips.keys + targetPath
                val bothCollapsed = isNodeCollapsed(parentNode.first, leftP, tentative) &&
                    isNodeCollapsed(parentNode.second, rightP, tentative)
                if (bothCollapsed) {
                    val parentSib = siblingPathOf(anc)
                    if (parentSib != null) {
                        clearCollapsedSubtree(parentSib, collapsedStrips)
                    }
                } else {
                    break
                }
            }
            anc = anc.dropLast(1)
        }
        collapsedStrips[targetPath] = true
        val nextRoot = applyCollapsedPathsToTree(snapshot.root, collapsedStrips.keys)
        if (nextRoot != snapshot.root) {
            onSnapshotChange(snapshot.copy(root = nextRoot))
        }
    }

    fun commit(next: DockSnapshot?) {
        if (next == null || next.allPanels.isEmpty()) return
        val validGroups = DockTreeOps.groupPaths(next.root).toSet()
        val validLeafPaths = (validGroups + DockTreeOps.pluginPanePaths(next.root)).toSet()
        val validSplits = DockTreeOps.splitPaths(next.root).toSet()
        val validNodePaths = collectValidNodePaths(next.root)
        groupRects.keys.filter { it !in validLeafPaths }.forEach { groupRects.remove(it) }
        dockStripRects.keys.filter { it !in validLeafPaths }.forEach { dockStripRects.remove(it) }
        dockChipRects.keys.filter { it !in validGroups }.forEach { dockChipRects.remove(it) }
        gutterRects.keys.filter { it !in validSplits }.forEach { gutterRects.remove(it) }
        collapsedStrips.keys.filter { it !in validNodePaths }.forEach { collapsedStrips.remove(it) }
        floatingStripRects.keys.filter { it >= next.floating.size }.forEach { floatingStripRects.remove(it) }
        floatingChipRects.keys.filter { it >= next.floating.size }.forEach { floatingChipRects.remove(it) }
        onSnapshotChange(next)
    }

    fun computeStripInsertion(stripRect: Rect, chips: List<TabChipBoundsInfo>, pointerX: Float): Pair<Int, Rect> {
        val barW = with(density) { 2.5.dp.toPx() }
        // Collapsed vertical side rail: highlight cleanly across the rail center.
        if (stripRect.height > stripRect.width * 1.4f) {
            val h = with(density) { 3.dp.toPx() }
            val y = (stripRect.top + stripRect.bottom - h) * 0.5f
            return 0 to Rect(stripRect.left + 3f, y, stripRect.right - 3f, y + h)
        }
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

        // 0. Check TOP outer edge of expanded groups FIRST so dragging a tab to the very top edge
        //    is never swallowed by the top tab strip hit region.
        if (payload.panel != null) {
            var bestTopGroup: Pair<String, Rect>? = null
            var bestTopArea = Float.MAX_VALUE
            for ((path, rect) in groupRects) {
                if (path in collapsedStrips) continue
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
                    val hlThickness = with(density) { 5.dp.toPx() }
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

        // 2. Dock group tab strips (and collapsed side rails) -> browser-style tab insert / reorder
        for ((path, strip) in dockStripRects) {
            val isCollapsedRail = strip.height > strip.width * 1.4f
            val expanded = if (isCollapsedRail) {
                strip
            } else {
                Rect(strip.left, strip.top, strip.right, strip.bottom + stripSlopY)
            }
            if (expanded.contains(pointer)) {
                val chips = if (path in collapsedStrips) emptyList() else dockChipRects[path].orEmpty()
                val (insIdx, indicator) = computeStripInsertion(strip, chips, pointer.x)
                return DockDropTarget.DockTabStrip(path, insIdx, indicator)
            }
        }

        // 3. Existing window gutters (gaps between docked panes) -> highlight gap to split new pane there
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
            if (path in collapsedStrips) continue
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
                    val hlThickness = with(density) { 5.dp.toPx() }
                    val hlRect = when (zone) {
                        DockDropZone.LEFT -> Rect(rect.left, rect.top, rect.left + hlThickness, rect.bottom)
                        DockDropZone.RIGHT -> Rect(rect.right - hlThickness, rect.top, rect.right, rect.bottom)
                        DockDropZone.TOP -> Rect(rect.left, rect.top, rect.right, rect.top + hlThickness)
                        else -> Rect(rect.left, rect.bottom - hlThickness, rect.right, rect.bottom)
                    }
                    return DockDropTarget.GroupEdgeSplit(path, zone, hlRect)
                }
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
                    val hlThickness = with(density) { 5.dp.toPx() }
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
            val trimmedRoot = DockTreeOps.removePluginPane(snapshot.root, pluginWin.key) ?: snapshot.root
            var nextWin: DockPluginWindow? = null
            var nextRoot: DockNode? = null
            when (target) {
                is DockDropTarget.DockTabStrip -> {
                    val ownPath = pluginWin.dockedGroupPath
                    val targetIsForeignPluginPane = target.groupPath != ownPath &&
                        DockTreeOps.nodeAt(snapshot.root, target.groupPath) is DockNode.PluginPane
                    if (targetIsForeignPluginPane) {
                        nextWin = null
                    } else if (target.groupPath == ownPath) {
                        nextWin = pluginWin
                        nextRoot = snapshot.root
                    } else {
                        nextWin = pluginWin.copy(dockedGroupPath = target.groupPath)
                        nextRoot = trimmedRoot
                    }
                    if (nextWin != null) {
                        clearCollapsedAncestors(target.groupPath, collapsedStrips)
                        collapsedStrips.remove(target.groupPath)
                        val base = nextRoot ?: snapshot.root
                        if (DockTreeOps.groupAt(base, target.groupPath)?.collapsed == true) {
                            nextRoot = DockTreeOps.setGroupCollapsed(
                                snapshot.copy(root = base),
                                target.groupPath,
                                collapsed = false
                            ).root
                        }
                    }
                }
                is DockDropTarget.GutterSplit -> {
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
                clearCollapsedAncestors(target.groupPath, collapsedStrips)
                collapsedStrips.remove(target.groupPath)
                localActiveByGroup[target.groupPath] = panel
                val moved = DockTreeOps.moveAnyPanelToDock(
                    snapshot = snapshot,
                    panel = panel,
                    targetPath = target.groupPath,
                    zone = DockDropZone.CENTER,
                    insertIndex = target.insertIndex
                )
                val next = if (moved != null) {
                    val landed = DockTreeOps.findDockedGroupPath(moved.root, setOf(panel))
                    if (landed != null && landed.second.collapsed) {
                        clearCollapsedAncestors(landed.first, collapsedStrips)
                        collapsedStrips.remove(landed.first)
                        DockTreeOps.setGroupCollapsed(moved, landed.first, collapsed = false, activatePanel = panel)
                    } else {
                        moved
                    }
                } else null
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
            .onGloballyPositioned {
                hostOrigin = it.positionInRoot()
                hostSize = it.size
            }
    ) {
        // ---------- Layer 0: Docked split tree / maximized panel (captured for floating glass) ----------
        Box(
            modifier = Modifier
                .fillMaxSize()
                .captureStudioBackdrop(dockedTreeBackdrop)
        ) {
            val maxPanel = maximizedPanel
            if (maxPanel != null && maxPanel in snapshot.root.panels) {
                val shape = StudioRoundedShape(StudioTokens.RadiusMd)
                val headerBg = p.bgPanel.copy(alpha = (p.paneGlassOpacity * 0.65f + 0.22f).coerceIn(0.35f, 0.96f))
                LiquidGlassBox(
                    modifier = Modifier.fillMaxSize(),
                    shape = shape,
                    cornerRadiusDp = StudioTokens.RadiusMd,
                    backdrop = LocalStudioAmbientBackdrop.current,
                    tintColor = p.bgCanvas.copy(alpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f)),
                    blurRadiusDp = p.paneGlassBlurDp.dp,
                    refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
                    dispersionDp = if (p.glassSheenStrength > 0.02f) 0.8.dp else 0.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = p.borderHairline
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        DockHeaderBar(backgroundColor = headerBg) {
                            UnifiedDockTabChip(
                                chipKey = maxPanel,
                                title = titleOf(maxPanel),
                                icon = iconOf(maxPanel),
                                active = true,
                                accent = p.accentPrimary,
                                onActivate = {},
                                onDoubleClick = { maximizedPanel = null }
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            DockHeaderIconButton(
                                icon = Icons.Default.CloseFullscreen,
                                contentDescription = "还原面板",
                                onClick = { maximizedPanel = null }
                            )
                        }
                        DockHairlineDivider()
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            movers.render(maxPanel)
                        }
                    }
                }
            } else {
                DockNodeView(
                    node = snapshot.root,
                    path = "",
                    parentAxis = null,
                    isFirstChild = true,
                    collapsedPaths = collapsedStrips.keys.toSet(),
                    onToggleCollapse = ::toggleCollapse,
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
                        val grp = DockTreeOps.groupAt(snapshot.root, path)
                        val isCollapsedNow = path in collapsedStrips || grp?.collapsed == true ||
                            (path.isNotEmpty() && generateSequence(path.dropLast(1)) { it.dropLast(1) }
                                .takeWhile { it.isNotEmpty() }.any { it in collapsedStrips })
                        activeDockedPluginByGroup[path] = winKey
                        if (isCollapsedNow) {
                            expandCollapsedPath(path)
                        }
                    },
                    onPluginDragStart = { win, pointer ->
                        dragState = DockDragPayload(null, win, pointer, DockDragSource.FromPlugin(win.key))
                    },
                    onPluginClose = onPluginWindowClose,
                    onActivate = { path, panel ->
                        val grp = DockTreeOps.groupAt(snapshot.root, path)
                        val isCollapsedNow = path in collapsedStrips || grp?.collapsed == true ||
                            (path.isNotEmpty() && generateSequence(path.dropLast(1)) { it.dropLast(1) }
                                .takeWhile { it.isNotEmpty() }.any { it in collapsedStrips })
                        localActiveByGroup[path] = panel
                        activeDockedPluginByGroup.remove(path)
                        if (isCollapsedNow) {
                            expandCollapsedPath(path, activatePanel = panel)
                        }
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
        }

        // ---------- Free floating workspace panels ----------
        val dockablePaths = remember(snapshot.root) {
            (DockTreeOps.groupPaths(snapshot.root) + DockTreeOps.pluginPanePaths(snapshot.root)).toSet()
        }
        val floatingPluginWindows = pluginWindows.filter {
            it.dockedGroupPath == null || it.dockedGroupPath !in dockablePaths
        }
        val highestFloatingZ = maxOf(
            snapshot.floating.maxOfOrNull { it.zIndex } ?: Int.MIN_VALUE,
            floatingPluginWindows.maxOfOrNull { it.zIndex } ?: Int.MIN_VALUE
        )
        snapshot.floating.forEachIndexed { winIdx, window ->
            key(winIdx, window.tabs.firstOrNull()) {
                DockFloatingPanel(
                    window = window,
                    windowIndex = winIdx,
                    hostSize = hostSize,
                    backdrop = dockedTreeBackdrop,
                    isFocused = window.zIndex == highestFloatingZ,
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

        // ---------- AAP plugin native GUI windows ----------
        floatingPluginWindows.forEach { window ->
            key("plugin", window.trackIndex, window.slotIndex) {
                DockPluginWindowFrame(
                    window = window,
                    hostSize = hostSize,
                    backdrop = dockedTreeBackdrop,
                    isFocused = window.zIndex == highestFloatingZ,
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

        // ---------- Drop preview + finger-centered drag ghost ----------
        val payload = dragState
        if (payload != null) {
            val dropTarget = resolveDropTarget(payload.pointer, payload)
            val dropAccent = if (payload.pluginWindow != null) p.accentPluginAap else p.accentPrimary
            when (dropTarget) {
                is DockDropTarget.DockTabStrip -> {
                    DockTabInsertCursor(rect = dropTarget.indicatorRect, hostOrigin = hostOrigin, accent = dropAccent)
                }
                is DockDropTarget.FloatingTabStrip -> {
                    DockTabInsertCursor(rect = dropTarget.indicatorRect, hostOrigin = hostOrigin, accent = dropAccent)
                }
                is DockDropTarget.GutterSplit -> {
                    DockGutterHighlight(
                        rect = dropTarget.rect,
                        axis = dropTarget.axis,
                        hostOrigin = hostOrigin,
                        accent = dropAccent
                    )
                }
                is DockDropTarget.GroupEdgeSplit -> {
                    DockEdgeHighlight(rect = dropTarget.rect, hostOrigin = hostOrigin, accent = dropAccent)
                }
                null -> Unit
            }
            DockDragGhost(
                pointer = payload.pointer,
                hostOrigin = hostOrigin,
                label = payload.pluginWindow?.let { pluginTitle(it) } ?: payload.panel?.let { titleOf(it) } ?: "",
                accent = dropAccent
            )
        }
    }
}

@Composable
private fun DockHairlineDivider() {
    val p = LocalStudioPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(StudioTokens.BorderHairline)
            .background(p.borderHairline)
    )
}

@Composable
private fun DockHeaderIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalStudioPalette.current.textMuted,
    size: Dp = 20.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(StudioRoundedShape(StudioTokens.RadiusSm))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(13.dp)
        )
    }
}

/** Shared chrome row used by dock tab strips and every floating / plugin window title bar. */
@Composable
private fun DockHeaderBar(
    modifier: Modifier = Modifier,
    fillHeight: Boolean = false,
    backgroundColor: Color = LocalStudioPalette.current.bgPanel,
    content: @Composable RowScope.() -> Unit
) {
    val heightModifier = if (fillHeight) {
        Modifier.fillMaxHeight()
    } else {
        Modifier.height(StudioTokens.DockHeaderHeight)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(heightModifier)
            .background(backgroundColor)
            .padding(start = StudioTokens.SpaceXs, end = StudioTokens.SpaceXxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXxs),
        content = content
    )
}

/**
 * IDE-style vertical side rail rendered when a pane inside a horizontal split is collapsed.
 * Clicking the expand arrow, blank rail space, or any tab item immediately restores the pane.
 */
@Composable
private fun DockCollapsedSideRail(
    path: String,
    isFirstChild: Boolean,
    items: List<RailTabItem>,
    borderColor: Color,
    onExpand: () -> Unit,
    onRegisterBounds: (String, Rect) -> Unit,
    onRegisterStripBounds: (String, Rect) -> Unit
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
    val maxLabelPx = with(density) { 104.dp.roundToPx() }
    val expandIcon = collapseToggleIcon(DockSplitAxis.HORIZONTAL, isFirstChild, collapsed = true)

    LiquidGlassBox(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInRoot()
                onRegisterBounds(path, bounds)
                onRegisterStripBounds(path, bounds)
            },
        shape = shape,
        cornerRadiusDp = StudioTokens.RadiusMd,
        backdrop = LocalStudioAmbientBackdrop.current,
        tintColor = p.bgPanel.copy(alpha = p.paneGlassOpacity.coerceIn(0.35f, 1.0f)),
        blurRadiusDp = p.paneGlassBlurDp.dp,
        refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
        dispersionDp = if (p.glassSheenStrength > 0.02f) 0.8.dp else 0.dp,
        strokeWidth = StudioTokens.BorderHairline,
        borderColor = borderColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = onExpand)
                .padding(vertical = StudioTokens.SpaceXxs),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        DockHeaderIconButton(
            icon = expandIcon,
            contentDescription = "展开面板",
            tint = p.textSecondary,
            size = 24.dp,
            onClick = onExpand
        )
        Spacer(modifier = Modifier.height(StudioTokens.SpaceXxs))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 5.dp)
                .height(StudioTokens.BorderHairline)
                .background(p.borderHairline)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = StudioTokens.SpaceXs, bottom = StudioTokens.SpaceXs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
        ) {
            items.forEach { item ->
                key(item.key) {
                    val itemShape = StudioRoundedShape(StudioTokens.RadiusSm)
                    val fg = if (item.active) item.accent else p.textSecondary
                    Column(
                        modifier = Modifier
                            .width(24.dp)
                            .clip(itemShape)
                            .background(
                                if (item.active) item.accent.copy(alpha = 0.16f) else Color.Transparent
                            )
                            .border(
                                width = StudioTokens.BorderHairline,
                                color = if (item.active) item.accent.copy(alpha = 0.45f) else Color.Transparent,
                                shape = itemShape
                            )
                            .clickable(onClick = item.onClick)
                            .padding(vertical = StudioTokens.SpaceSm),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = fg,
                            modifier = Modifier.size(11.dp)
                        )
                        Box(
                            modifier = Modifier.rotateVertical(
                                counterClockwise = isFirstChild,
                                maxLengthPx = maxLabelPx
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = item.title,
                                color = fg,
                                style = DockTabLabelStyle,
                                fontWeight = if (item.active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

/**
 * Whole-title-bar window drag for floating panel windows and plugin window frames.
 * Only claims presses no child consumed, bails if a child claims motion below touchSlop,
 * and computes host coordinates from the live window origin to avoid feedback jitter.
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
    parentAxis: DockSplitAxis?,
    isFirstChild: Boolean,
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
    collapsedPaths: Set<String> = emptySet(),
    onToggleCollapse: (String) -> Unit = {}
) {
    val p = LocalStudioPalette.current
    val density = LocalDensity.current

    when (node) {
        is DockNode.TabGroup -> DockTabGroupView(
            group = node,
            path = path,
            parentAxis = parentAxis,
            isFirstChild = isFirstChild,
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
            secondary = p.accentPluginAap,
            collapsed = collapsedPaths.contains(path),
            onToggleCollapse = { onToggleCollapse(path) }
        )

        is DockNode.PluginPane -> {
            val pWin = dockedPluginWindows.firstOrNull { it.key == node.pluginKey }
            val isCollapsed = collapsedPaths.contains(path)
            val resolvedTitle = pWin?.let { pluginTitle(it) } ?: node.pluginKey
            val pluginAccent = p.accentPluginAap
            val paneShape = StudioRoundedShape(StudioTokens.RadiusMd)

            if (isCollapsed && parentAxis == DockSplitAxis.HORIZONTAL) {
                LaunchedEffect(path) {
                    onRegisterChips(path, emptyList())
                }
                DockCollapsedSideRail(
                    path = path,
                    isFirstChild = isFirstChild,
                    items = listOf(
                        RailTabItem(
                            key = "plugin_pane:${node.pluginKey}",
                            title = resolvedTitle,
                            icon = pluginIcon,
                            accent = pluginAccent,
                            active = true,
                            onClick = { onToggleCollapse(path) }
                        )
                    ),
                    borderColor = p.borderHairline,
                    onExpand = { onToggleCollapse(path) },
                    onRegisterBounds = onRegisterBounds,
                    onRegisterStripBounds = onRegisterStripBounds
                )
            } else {
                val latestPWin by rememberUpdatedState(pWin)
                val latestOnPluginDragStart by rememberUpdatedState(onPluginDragStart)
                val latestOnDragDelta by rememberUpdatedState(onDragDelta)
                val latestOnDragEnd by rememberUpdatedState(onDragEnd)
                val latestOnDragCancel by rememberUpdatedState(onDragCancel)
                val headerBg = if (isCollapsed) {
                    Color.Transparent
                } else {
                    p.bgPanel.copy(alpha = (p.paneGlassOpacity * 0.65f + 0.22f).coerceIn(0.35f, 0.96f))
                }

                LiquidGlassBox(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords -> onRegisterBounds(path, coords.boundsInRoot()) },
                    shape = paneShape,
                    cornerRadiusDp = StudioTokens.RadiusMd,
                    backdrop = LocalStudioAmbientBackdrop.current,
                    tintColor = (if (isCollapsed) p.bgPanel else p.bgCanvas).copy(alpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f)),
                    blurRadiusDp = p.paneGlassBlurDp.dp,
                    refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
                    dispersionDp = if (p.glassSheenStrength > 0.02f) 0.8.dp else 0.dp,
                    strokeWidth = StudioTokens.BorderHairline,
                    borderColor = p.borderHairline
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        DockHeaderBar(
                            fillHeight = isCollapsed,
                            backgroundColor = headerBg,
                            modifier = Modifier
                                .onGloballyPositioned { onRegisterStripBounds(path, it.boundsInRoot()) }
                                .then(
                                    if (isCollapsed) Modifier.clickable { onToggleCollapse(path) } else Modifier
                                )
                        ) {
                            UnifiedDockTabChip(
                                chipKey = "plugin_pane:${node.pluginKey}",
                                title = resolvedTitle,
                                icon = pluginIcon,
                                active = true,
                                accent = pluginAccent,
                                maxTitleWidth = 150.dp,
                                dragHoldMs = 180L,
                                onActivate = if (isCollapsed) ({ onToggleCollapse(path) }) else null,
                                onDragStart = { pointer ->
                                    val win = latestPWin ?: return@UnifiedDockTabChip
                                    latestOnPluginDragStart(win, pointer)
                                },
                                onDragDelta = { latestOnDragDelta(it) },
                                onDragEnd = { latestOnDragEnd() },
                                onDragCancel = { latestOnDragCancel() }
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            if (!isCollapsed && pWin != null) {
                                pluginHeaderActions(pWin)
                            }
                            if (parentAxis != null) {
                                DockHeaderIconButton(
                                    icon = collapseToggleIcon(parentAxis, isFirstChild, isCollapsed),
                                    contentDescription = if (isCollapsed) "展开面板" else "折叠面板",
                                    onClick = { onToggleCollapse(path) }
                                )
                            }
                            if (pWin != null) {
                                DockHeaderIconButton(
                                    icon = Icons.Default.Close,
                                    contentDescription = "关闭插件窗口",
                                    onClick = { onPluginClose(pWin) }
                                )
                            }
                        }
                        if (!isCollapsed) {
                            DockHairlineDivider()
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .background(p.bgDeepest)
                            ) {
                                if (pWin != null) pluginContentFor(pWin) else DockPanelEmptyHint(node.pluginKey)
                            }
                        }
                    }
                }
            }
        }

        is DockNode.Split -> {
            // Key by path (NOT node) so dragging the gutter or changing tabs inside a child
            // doesn't reset previewRatio or destroy child states!
            var previewRatio by remember(path) { mutableFloatStateOf(node.ratio) }
            var dragStartRatio by remember(path) { mutableFloatStateOf(node.ratio) }
            var unclampedRatio by remember(path) { mutableFloatStateOf(node.ratio) }
            var snapCollapseSide by remember(path) { mutableIntStateOf(0) } // 0=none, -1=first, +1=second
            var isDraggingSplit by remember(path) { mutableStateOf(false) }
            LaunchedEffect(path, node.ratio) {
                if (!isDraggingSplit) {
                    previewRatio = node.ratio
                    dragStartRatio = node.ratio
                    unclampedRatio = node.ratio
                }
            }
            var containerSpan by remember(path) { mutableFloatStateOf(1f) }
            val horizontal = node.axis == DockSplitAxis.HORIZONTAL
            val minPanelPx = with(density) { (if (horizontal) MIN_SPLIT_WIDTH_DP else MIN_SPLIT_HEIGHT_DP).dp.toPx() }
            val collapseThresholdPx = with(density) {
                (if (horizontal) SNAP_COLLAPSE_WIDTH_DP else SNAP_COLLAPSE_HEIGHT_DP).dp.toPx()
            }
            val dynamicMinRatio = if (containerSpan > 1f) {
                (minPanelPx / containerSpan).coerceIn(DockTreeOps.MIN_RATIO, 0.35f)
            } else {
                DockTreeOps.MIN_RATIO
            }
            val dynamicMaxRatio = (1f - dynamicMinRatio).coerceAtLeast(dynamicMinRatio)
            val firstWeight = if (containerSpan > 1f) {
                previewRatio.coerceIn(dynamicMinRatio, dynamicMaxRatio)
            } else {
                DockTreeOps.clampRatio(previewRatio)
            }
            val firstChildPath = DockTreeOps.childPath(path, 0)
            val secondChildPath = DockTreeOps.childPath(path, 1)
            val rawFirstCollapsed = isNodeCollapsed(node.first, firstChildPath, collapsedPaths)
            val rawSecondCollapsed = isNodeCollapsed(node.second, secondChildPath, collapsedPaths)
            // Defensive safety: never render both siblings collapsed simultaneously.
            val firstCollapsed = rawFirstCollapsed && !rawSecondCollapsed
            val secondCollapsed = rawSecondCollapsed && !rawFirstCollapsed
            val anyCollapsed = firstCollapsed || secondCollapsed
            val expandDragThresholdPx = with(density) { COLLAPSED_EXPAND_DRAG_DP.dp.toPx() }
            val isSnapFirst = isDraggingSplit && !anyCollapsed && snapCollapseSide == -1
            val isSnapSecond = isDraggingSplit && !anyCollapsed && snapCollapseSide == 1
            val handleDragStart: () -> Unit = {
                isDraggingSplit = true
                dragStartRatio = firstWeight
                unclampedRatio = firstWeight
                snapCollapseSide = 0
            }
            val handleDragDelta: (Float) -> Unit = { delta ->
                val span = containerSpan.coerceAtLeast(1f)
                val nextUnclamped = (unclampedRatio + delta / span).coerceIn(0f, 1f)
                unclampedRatio = nextUnclamped
                val minR = (minPanelPx / span).coerceIn(DockTreeOps.MIN_RATIO, 0.35f)
                val maxR = (1f - minR).coerceAtLeast(minR)
                previewRatio = nextUnclamped.coerceIn(minR, maxR)
                val canSnapCollapse = !anyCollapsed && !rawFirstCollapsed && !rawSecondCollapsed &&
                    span > collapseThresholdPx * 2.2f
                snapCollapseSide = if (!canSnapCollapse) {
                    0
                } else {
                    when {
                        (nextUnclamped * span) < collapseThresholdPx -> -1
                        ((1f - nextUnclamped) * span) < collapseThresholdPx -> 1
                        else -> 0
                    }
                }
            }
            val handleDragEnd: () -> Unit = {
                val side = snapCollapseSide
                val restoreRatio = dragStartRatio
                snapCollapseSide = 0
                isDraggingSplit = false
                if (side == -1 && !anyCollapsed && !rawFirstCollapsed) {
                    previewRatio = restoreRatio
                    unclampedRatio = restoreRatio
                    onToggleCollapse(firstChildPath)
                } else if (side == 1 && !anyCollapsed && !rawSecondCollapsed) {
                    previewRatio = restoreRatio
                    unclampedRatio = restoreRatio
                    onToggleCollapse(secondChildPath)
                } else {
                    unclampedRatio = previewRatio
                    onRatioCommit(path, previewRatio)
                }
            }
            val handleDragCancel: () -> Unit = {
                val side = snapCollapseSide
                val restoreRatio = dragStartRatio
                snapCollapseSide = 0
                isDraggingSplit = false
                if (side != 0) {
                    previewRatio = restoreRatio
                    unclampedRatio = restoreRatio
                } else {
                    unclampedRatio = previewRatio
                    onRatioCommit(path, previewRatio)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { containerSpan = (if (horizontal) it.width else it.height).toFloat().coerceAtLeast(1f) }
            ) {
                if (horizontal) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        val firstMod = when {
                            firstCollapsed -> Modifier.width(StudioTokens.DockRailWidth).fillMaxHeight()
                            secondCollapsed -> Modifier.weight(1f).fillMaxHeight()
                            else -> Modifier.weight(firstWeight).fillMaxHeight()
                        }
                        val secondMod = when {
                            secondCollapsed -> Modifier.width(StudioTokens.DockRailWidth).fillMaxHeight()
                            firstCollapsed -> Modifier.weight(1f).fillMaxHeight()
                            else -> Modifier.weight(1f - firstWeight).fillMaxHeight()
                        }
                        Box(modifier = firstMod) {
                            DockNodeView(
                                node.first, firstChildPath, node.axis, true, movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                            DockSnapCollapseOverlay(
                                visible = isSnapFirst,
                                axis = node.axis,
                                isFirstChild = true,
                                accent = accent,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                        DockGutter(
                            horizontal = true,
                            anyCollapsed = anyCollapsed,
                            snapCollapsing = isSnapFirst || isSnapSecond,
                            expandDragThresholdPx = expandDragThresholdPx,
                            onDragStart = handleDragStart,
                            onDelta = handleDragDelta,
                            onDragEnd = handleDragEnd,
                            onDragCancel = handleDragCancel,
                            onCollapsedDrag = { totalDelta ->
                                if (firstCollapsed && totalDelta >= expandDragThresholdPx) {
                                    onToggleCollapse(firstChildPath)
                                    true
                                } else if (secondCollapsed && totalDelta <= -expandDragThresholdPx) {
                                    onToggleCollapse(secondChildPath)
                                    true
                                } else {
                                    false
                                }
                            },
                            onRegistered = { rect -> onRegisterGutter(path, node.axis, rect) },
                            accent = accent
                        )
                        Box(modifier = secondMod) {
                            DockNodeView(
                                node.second, secondChildPath, node.axis, false, movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                            DockSnapCollapseOverlay(
                                visible = isSnapSecond,
                                axis = node.axis,
                                isFirstChild = false,
                                accent = accent,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        val firstMod = when {
                            firstCollapsed -> Modifier.height(COLLAPSED_STRIP_HEIGHT).fillMaxWidth()
                            secondCollapsed -> Modifier.weight(1f).fillMaxWidth()
                            else -> Modifier.weight(firstWeight).fillMaxWidth()
                        }
                        val secondMod = when {
                            secondCollapsed -> Modifier.height(COLLAPSED_STRIP_HEIGHT).fillMaxWidth()
                            firstCollapsed -> Modifier.weight(1f).fillMaxWidth()
                            else -> Modifier.weight(1f - firstWeight).fillMaxWidth()
                        }
                        Box(modifier = firstMod) {
                            DockNodeView(
                                node.first, firstChildPath, node.axis, true, movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                            DockSnapCollapseOverlay(
                                visible = isSnapFirst,
                                axis = node.axis,
                                isFirstChild = true,
                                accent = accent,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                        DockGutter(
                            horizontal = false,
                            anyCollapsed = anyCollapsed,
                            snapCollapsing = isSnapFirst || isSnapSecond,
                            expandDragThresholdPx = expandDragThresholdPx,
                            onDragStart = handleDragStart,
                            onDelta = handleDragDelta,
                            onDragEnd = handleDragEnd,
                            onDragCancel = handleDragCancel,
                            onCollapsedDrag = { totalDelta ->
                                if (firstCollapsed && totalDelta >= expandDragThresholdPx) {
                                    onToggleCollapse(firstChildPath)
                                    true
                                } else if (secondCollapsed && totalDelta <= -expandDragThresholdPx) {
                                    onToggleCollapse(secondChildPath)
                                    true
                                } else {
                                    false
                                }
                            },
                            onRegistered = { rect -> onRegisterGutter(path, node.axis, rect) },
                            accent = accent
                        )
                        Box(modifier = secondMod) {
                            DockNodeView(
                                node.second, secondChildPath, node.axis, false, movers, activeByPath, titleOf, iconOf,
                                dockedPluginWindows, activeDockedPluginByGroup, pluginTitle, pluginIcon,
                                pluginHeaderActions, pluginContentFor, onActivatePluginInGroup, onPluginDragStart, onPluginClose,
                                onActivate, onDoubleClickTab, onDragStart, onDragDelta, onDragEnd, onDragCancel,
                                onRatioCommit, onFloat, onRegisterBounds, onRegisterStripBounds, onRegisterChips, onRegisterGutter,
                                accent, secondary, collapsedPaths, onToggleCollapse
                            )
                            DockSnapCollapseOverlay(
                                visible = isSnapSecond,
                                axis = node.axis,
                                isFirstChild = false,
                                accent = accent,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockSnapCollapseOverlay(
    visible: Boolean,
    axis: DockSplitAxis,
    isFirstChild: Boolean,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val s = com.irideswave.app.ui.i18n.LocalStrings.current
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(StudioMotion.durationMs(120, animSpeed)),
        label = "dockSnapCollapseAlpha"
    )
    if (!visible && alpha <= 0.01f) return

    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
    val icon = collapseToggleIcon(axis, isFirstChild, collapsed = false)
    val snapLabel = remember(s.dockWorkspacePanelsMenu) {
        if (s.dockWorkspacePanelsMenu.any { it.code >= 0x4E00 }) "松手折叠" else "Collapse"
    }
    val edgeAlignment = when (axis) {
        DockSplitAxis.HORIZONTAL -> if (isFirstChild) Alignment.CenterEnd else Alignment.CenterStart
        DockSplitAxis.VERTICAL -> if (isFirstChild) Alignment.BottomCenter else Alignment.TopCenter
    }

    BoxWithConstraints(
        modifier = modifier
            .zIndex(10f)
            .graphicsLayer { this.alpha = alpha }
            .clip(shape)
            .background(accent.copy(alpha = 0.16f))
            .border(StudioTokens.BorderFocus, accent.copy(alpha = 0.58f), shape),
        contentAlignment = Alignment.Center
    ) {
        val edgeBarModifier = if (axis == DockSplitAxis.HORIZONTAL) {
            Modifier.width(3.dp).fillMaxHeight()
        } else {
            Modifier.height(3.dp).fillMaxWidth()
        }
        Box(
            modifier = edgeBarModifier
                .align(edgeAlignment)
                .background(accent.copy(alpha = 0.85f))
        )
        val showLabel = maxWidth >= 68.dp && maxHeight >= 28.dp
        val pillShape = CircleShape
        if (showLabel) {
            val compact = maxWidth < 104.dp || maxHeight < 42.dp
            Row(
                modifier = Modifier
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .clip(pillShape)
                    .background(accent.copy(alpha = 0.90f))
                    .border(StudioTokens.BorderHairline, Color.White.copy(alpha = 0.28f), pillShape)
                    .padding(
                        horizontal = if (compact) 5.dp else 8.dp,
                        vertical = if (compact) 3.dp else 4.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = snapLabel,
                    tint = p.onAccent,
                    modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                )
                Text(
                    text = snapLabel,
                    color = p.onAccent,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = DockTabLabelStyle
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(pillShape)
                    .background(accent.copy(alpha = 0.92f))
                    .border(StudioTokens.BorderHairline, Color.White.copy(alpha = 0.30f), pillShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = snapLabel,
                    tint = p.onAccent,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun DockGutter(
    horizontal: Boolean,
    anyCollapsed: Boolean,
    snapCollapsing: Boolean = false,
    expandDragThresholdPx: Float,
    onDragStart: () -> Unit,
    onDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onCollapsedDrag: (Float) -> Boolean,
    onRegistered: (Rect) -> Unit,
    accent: Color
) {
    val p = LocalStudioPalette.current
    var dragging by remember { mutableStateOf(false) }
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDelta by rememberUpdatedState(onDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)
    val latestOnCollapsedDrag by rememberUpdatedState(onCollapsedDrag)
    val pulseAlpha = if (snapCollapsing && !anyCollapsed) {
        val transition = rememberInfiniteTransition(label = "dockGutterSnapPulse")
        transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dockGutterSnapPulseAlpha"
        ).value
    } else {
        1f
    }
    val slotModifier = if (horizontal) {
        Modifier.width(StudioTokens.DockSplitterGap).fillMaxHeight()
    } else {
        Modifier.height(StudioTokens.DockSplitterGap).fillMaxWidth()
    }
    val hitModifier = if (horizontal) {
        Modifier.requiredWidth(9.dp).fillMaxHeight()
    } else {
        Modifier.requiredHeight(9.dp).fillMaxWidth()
    }
    Box(
        modifier = slotModifier
            .onGloballyPositioned { onRegistered(it.boundsInRoot()) }
            .zIndex(2f),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = hitModifier
                .background(
                    when {
                        snapCollapsing && !anyCollapsed -> accent.copy(alpha = 0.26f * pulseAlpha)
                        dragging && !anyCollapsed -> accent.copy(alpha = 0.16f)
                        else -> Color.Transparent
                    }
                )
                .pointerInput(horizontal, anyCollapsed, expandDragThresholdPx) {
                    if (anyCollapsed) {
                        var accum = 0f
                        var expanded = false
                        detectDragGestures(
                            onDragStart = {
                                dragging = true
                                accum = 0f
                                expanded = false
                            },
                            onDragEnd = {
                                dragging = false
                                accum = 0f
                                expanded = false
                            },
                            onDragCancel = {
                                dragging = false
                                accum = 0f
                                expanded = false
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                accum += if (horizontal) amount.x else amount.y
                                if (!expanded) {
                                    expanded = latestOnCollapsedDrag(accum)
                                }
                            }
                        )
                    } else {
                        detectDragGestures(
                            onDragStart = { dragging = true; latestOnDragStart() },
                            onDragEnd = { dragging = false; latestOnDragEnd() },
                            onDragCancel = { dragging = false; latestOnDragCancel() },
                            onDrag = { change, amount ->
                                change.consume()
                                latestOnDelta(if (horizontal) amount.x else amount.y)
                            }
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (!anyCollapsed) {
                val handleMod = if (horizontal) {
                    Modifier.width(if (snapCollapsing) 3.5.dp else 2.dp).height(if (snapCollapsing) 36.dp else 24.dp)
                } else {
                    Modifier.width(if (snapCollapsing) 36.dp else 24.dp).height(if (snapCollapsing) 3.5.dp else 2.dp)
                }
                Box(
                    modifier = handleMod
                        .clip(CircleShape)
                        .background(
                            when {
                                snapCollapsing -> accent.copy(alpha = pulseAlpha)
                                dragging -> accent.copy(alpha = 0.80f)
                                else -> p.textMuted.copy(alpha = 0.34f)
                            }
                        )
                )
            }
        }
    }
}

@Composable
private fun DockTabGroupView(
    group: DockNode.TabGroup,
    path: String,
    parentAxis: DockSplitAxis?,
    isFirstChild: Boolean,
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
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
    val chipMap = remember(path) { mutableStateMapOf<DockPanelId, TabChipBoundsInfo>() }
    LaunchedEffect(group.tabs) {
        val valid = group.tabs.toSet()
        chipMap.keys.filter { it !in valid }.forEach { chipMap.remove(it) }
    }
    val activePlugin = dockedPlugins.firstOrNull { it.key == activeDockedPluginKey }
    // Local-only active tab so switching is instantaneous (no snapshot/persist churn).
    val effectiveActive = activePanelOverride?.takeIf { it in group.tabs } ?: group.active

    val latestOnActivate = rememberUpdatedState(onActivate)
    val latestOnDoubleClick = rememberUpdatedState(onDoubleClickTab)
    val latestOnDragStart = rememberUpdatedState(onDragStart)
    val latestOnDragDelta = rememberUpdatedState(onDragDelta)
    val latestOnDragEnd = rememberUpdatedState(onDragEnd)
    val latestOnDragCancel = rememberUpdatedState(onDragCancel)
    val latestOnRegisterChips = rememberUpdatedState(onRegisterChips)
    val latestTabs = rememberUpdatedState(group.tabs)
    val chipDragDelta: (Offset) -> Unit = remember { { delta: Offset -> latestOnDragDelta.value(delta) } }
    val chipDragEnd: () -> Unit = remember { { latestOnDragEnd.value() } }
    val chipDragCancel: () -> Unit = remember { { latestOnDragCancel.value() } }

    // Collapsed inside a horizontal split -> sleek vertical side rail with rotated tab labels.
    if (collapsed && parentAxis == DockSplitAxis.HORIZONTAL) {
        LaunchedEffect(path) {
            onRegisterChips(path, emptyList())
        }
        val railItems = buildList {
            group.tabs.forEach { panel ->
                add(
                    RailTabItem(
                        key = panel,
                        title = titleOf(panel),
                        icon = iconOf(panel),
                        accent = accent,
                        active = activePlugin == null && effectiveActive == panel,
                        onClick = { onActivate(path, panel) }
                    )
                )
            }
            dockedPlugins.forEach { pWin ->
                add(
                    RailTabItem(
                        key = "docked_plugin:${pWin.key}",
                        title = pluginTitle(pWin),
                        icon = pluginIcon,
                        accent = secondary,
                        active = activePlugin?.key == pWin.key,
                        onClick = { onActivatePlugin(pWin.key) }
                    )
                )
            }
        }
        DockCollapsedSideRail(
            path = path,
            isFirstChild = isFirstChild,
            items = railItems,
            borderColor = p.borderHairline,
            onExpand = onToggleCollapse,
            onRegisterBounds = onRegisterBounds,
            onRegisterStripBounds = onRegisterStripBounds
        )
        return
    }

    val headerBg = if (collapsed) {
        Color.Transparent
    } else {
        p.bgPanel.copy(alpha = (p.paneGlassOpacity * 0.65f + 0.22f).coerceIn(0.35f, 0.96f))
    }

    LiquidGlassBox(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords -> onRegisterBounds(path, coords.boundsInRoot()) },
        shape = shape,
        cornerRadiusDp = StudioTokens.RadiusMd,
        backdrop = LocalStudioAmbientBackdrop.current,
        tintColor = (if (collapsed) p.bgPanel else p.bgCanvas).copy(alpha = p.paneGlassOpacity.coerceIn(0.25f, 1.0f)),
        blurRadiusDp = p.paneGlassBlurDp.dp,
        refractionDp = if (p.glassSheenStrength > 0.02f) 5.dp else 0.dp,
        dispersionDp = if (p.glassSheenStrength > 0.02f) 0.8.dp else 0.dp,
        strokeWidth = StudioTokens.BorderHairline,
        borderColor = p.borderHairline
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        DockHeaderBar(
            fillHeight = collapsed,
            backgroundColor = headerBg,
            modifier = Modifier
                .onGloballyPositioned { onRegisterStripBounds(path, it.boundsInRoot()) }
                .then(if (collapsed) Modifier.clickable(onClick = onToggleCollapse) else Modifier)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
            ) {
                group.tabs.forEachIndexed { idx, panel ->
                    key(panel) {
                        val title = remember(panel, titleOf) { titleOf(panel) }
                        val icon = remember(panel, iconOf) { iconOf(panel) }
                        val chipOnActivate: () -> Unit = remember(path, panel) {
                            { latestOnActivate.value(path, panel) }
                        }
                        val chipOnDoubleClick: () -> Unit = remember(panel) {
                            { latestOnDoubleClick.value(panel) }
                        }
                        val chipOnDragStart: (Offset) -> Unit = remember(path, panel) {
                            { pointer: Offset -> latestOnDragStart.value(panel, pointer, path) }
                        }
                        val chipOnMeasured: (Offset, Rect) -> Unit = remember(path, panel, idx) {
                            { _, bounds ->
                                chipMap[panel] = TabChipBoundsInfo(panel, idx, bounds)
                                latestOnRegisterChips.value(path, latestTabs.value.mapNotNull { chipMap[it] })
                            }
                        }
                        UnifiedDockTabChip(
                            chipKey = panel,
                            title = title,
                            icon = icon,
                            active = activePlugin == null && effectiveActive == panel,
                            accent = accent,
                            maxTitleWidth = 148.dp,
                            onActivate = chipOnActivate,
                            onDoubleClick = chipOnDoubleClick,
                            onDragStart = chipOnDragStart,
                            onDragDelta = chipDragDelta,
                            onDragEnd = chipDragEnd,
                            onDragCancel = chipDragCancel,
                            onMeasuredBounds = chipOnMeasured
                        )
                    }
                }
                dockedPlugins.forEach { pWin ->
                    key("docked_plugin", pWin.key) {
                        val isPluginActive = activePlugin?.key == pWin.key
                        val latestPWin by rememberUpdatedState(pWin)
                        val latestPluginDragStart by rememberUpdatedState(onPluginDragStart)
                        val latestOnActivatePlugin by rememberUpdatedState(onActivatePlugin)
                        UnifiedDockTabChip(
                            chipKey = "docked_plugin:${pWin.key}",
                            title = pluginTitle(pWin),
                            icon = pluginIcon,
                            active = isPluginActive,
                            accent = secondary,
                            maxTitleWidth = 120.dp,
                            showClose = true,
                            onClose = { onPluginClose(latestPWin) },
                            onActivate = { latestOnActivatePlugin(latestPWin.key) },
                            onDragStart = { pointer -> latestPluginDragStart(latestPWin, pointer) },
                            onDragDelta = chipDragDelta,
                            onDragEnd = chipDragEnd,
                            onDragCancel = chipDragCancel
                        )
                    }
                }
            }
            if (!collapsed && activePlugin != null) {
                pluginHeaderActions(activePlugin)
            }
            if (parentAxis != null) {
                DockHeaderIconButton(
                    icon = collapseToggleIcon(parentAxis, isFirstChild, collapsed),
                    contentDescription = if (collapsed) "展开面板" else "折叠面板",
                    onClick = onToggleCollapse
                )
            }
        }

        // Keep-alive cache for visited NON-PLUGIN core panels inside this group while keeping
        // AAP plugin content and DEVICE_RACK / BOTTOM_DOCK strictly single-active so SurfaceViews
        // can never bleed through on top of other tabs.
        val visitedKeepAliveTabs = remember(path) { mutableStateListOf<DockPanelId>() }
        LaunchedEffect(effectiveActive, group.tabs, activePlugin) {
            visitedKeepAliveTabs.removeAll {
                it !in group.tabs || it == DockPanelId.DEVICE_RACK || it == DockPanelId.BOTTOM_DOCK
            }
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
        if (!collapsed) {
            DockHairlineDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (activePlugin != null) {
                    pluginContentFor(activePlugin)
                } else {
                    val keepAlivePanels = visitedKeepAliveTabs.filter { it in group.tabs }
                    if (!activeIsSurfaceSafe) {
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
                                                                awaitPointerEvent(PointerEventPass.Initial)
                                                                    .changes.forEach { it.consume() }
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
    }
}

/**
 * Compact label style for dock tab chips and rotated side-rail labels. Disabling the platform's
 * extra font padding and trimming/centering the line box keeps the glyphs optically centered
 * inside the 20dp tab chip instead of being pushed down by Android's default ascent/descent padding.
 */
private val DockTabLabelStyle = TextStyle(
    fontSize = 10.sp,
    lineHeight = 12.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)

/**
 * Single unified tab chip shared across docked core tabs, docked plugin tabs, dedicated
 * PluginPane headers, floating core panel windows, and floating plugin window frames.
 */
@Composable
private fun UnifiedDockTabChip(
    chipKey: Any,
    title: String,
    icon: ImageVector,
    active: Boolean,
    accent: Color,
    maxTitleWidth: Dp = 144.dp,
    showClose: Boolean = false,
    onClose: (() -> Unit)? = null,
    onActivate: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    dragHoldMs: Long = 220L,
    immediateDrag: Boolean = false,
    onDragStart: (Offset) -> Unit = {},
    onDragDelta: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onDragCancel: () -> Unit = {},
    onMeasuredBounds: ((positionInRoot: Offset, boundsInRoot: Rect) -> Unit)? = null
) {
    val p = LocalStudioPalette.current
    val animSpeed = LocalAnimationSpeed.current
    val chipShape = StudioRoundedShape(StudioTokens.RadiusSm)
    var chipRoot by remember { mutableStateOf(Offset.Zero) }
    var pressed by remember(chipKey) { mutableStateOf(false) }

    val targetBgAlpha = when {
        active && pressed -> 0.28f
        active -> 0.16f
        pressed -> 0.14f
        else -> 0.0f
    }
    val bgAlpha by animateFloatAsState(
        targetValue = targetBgAlpha,
        animationSpec = tween(StudioMotion.durationMs(120, animSpeed)),
        label = "unifiedDockTabBg"
    )
    val bgColor = if (active || pressed) accent.copy(alpha = bgAlpha) else p.bgSurface.copy(alpha = 0.58f)
    val fg = if (active) accent else p.textSecondary

    val latestOnActivate by rememberUpdatedState(onActivate)
    val latestOnDoubleClick by rememberUpdatedState(onDoubleClick)
    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDragDelta by rememberUpdatedState(onDragDelta)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)
    val latestOnDragCancel by rememberUpdatedState(onDragCancel)
    var lastTapMs by remember(chipKey) { mutableLongStateOf(0L) }

    val gestureModifier = if (immediateDrag) {
        Modifier.pointerInput(chipKey) {
            detectDragGestures(
                onDragStart = { offset ->
                    pressed = true
                    latestOnDragStart(chipRoot + offset)
                },
                onDragEnd = {
                    pressed = false
                    latestOnDragEnd()
                },
                onDragCancel = {
                    pressed = false
                    latestOnDragCancel()
                },
                onDrag = { change, amount ->
                    change.consume()
                    latestOnDragDelta(amount)
                }
            )
        }
    } else {
        Modifier.pointerInput(chipKey, dragHoldMs) {
            // Zero-delay single-tap activation + hold-then-move drag (never blocks strip scrolling).
            val slopPx = 8.dp.toPx()
            val maxTapMs = (viewConfiguration.longPressTimeoutMillis - 20L).coerceIn(280L, 420L)
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val downTime = android.os.SystemClock.uptimeMillis()
                val downPos = down.position
                var started = false
                var movedBeyondSlop = false
                var lastPos = downPos
                pressed = true
                try {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        val held = android.os.SystemClock.uptimeMillis() - downTime
                        val moved = (ch.position - downPos).getDistance()
                        if (moved > slopPx) movedBeyondSlop = true
                        if (!started) {
                            if (held >= dragHoldMs && moved > slopPx) {
                                started = true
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
                                latestOnActivate?.invoke()
                                if (latestOnDoubleClick != null && now - lastTapMs in 1L..320L) {
                                    lastTapMs = 0L
                                    latestOnDoubleClick?.invoke()
                                } else {
                                    lastTapMs = now
                                }
                            }
                            break
                        }
                    }
                } finally {
                    pressed = false
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                chipRoot = pos
                onMeasuredBounds?.invoke(pos, coords.boundsInRoot())
            }
            .height(StudioTokens.DockTabHeight)
            .clip(chipShape)
            .background(bgColor)
            .border(
                width = StudioTokens.BorderHairline,
                color = if (active) accent.copy(alpha = 0.50f) else Color.Transparent,
                shape = chipShape
            )
            .then(gestureModifier)
            .padding(start = StudioTokens.SpaceSm, end = if (showClose) StudioTokens.SpaceXs else StudioTokens.SpaceSm)
            .wrapContentHeight(Alignment.CenterVertically, unbounded = true),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs, Alignment.CenterHorizontally)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(11.dp))
        Text(
            text = title,
            color = fg,
            style = DockTabLabelStyle,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxTitleWidth)
        )
        if (showClose && onClose != null) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "关闭",
                tint = p.textMuted,
                modifier = Modifier
                    .size(13.dp)
                    .clip(StudioRoundedShape(StudioTokens.RadiusXs))
                    .clickable(onClick = onClose)
                    .padding(1.dp)
            )
        }
    }
}

/** Floating workspace panel with true tabbed header matching dock windows and plugin windows. */
@Composable
private fun DockFloatingPanel(
    window: DockFloatingWindow,
    windowIndex: Int,
    hostSize: IntSize,
    backdrop: StudioBackdropState? = null,
    isFocused: Boolean = false,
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
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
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

    val floatingTint = p.bgFloating.copy(alpha = p.bgFloating.alpha.coerceAtLeast(0.84f))
    val shadowElevation = if (isFocused) 14.dp else 8.dp
    LiquidGlassBox(
        modifier = Modifier
            .offset { IntOffset(with(density) { posX.dp.toPx() }.roundToInt(), with(density) { posY.dp.toPx() }.roundToInt()) }
            .width(sizeW.coerceAtMost(maxWindowWidthDp).dp)
            .height(sizeH.dp)
            .zIndex(window.zIndex.toFloat())
            .shadow(shadowElevation, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) onFocus()
                    }
                }
            },
        shape = shape,
        cornerRadiusDp = StudioTokens.RadiusMd,
        backdrop = backdrop,
        tintColor = floatingTint,
        blurRadiusDp = 24.dp,
        refractionDp = 8.dp,
        dispersionDp = 1.2.dp,
        strokeWidth = StudioTokens.BorderHairline,
        borderColor = p.borderSubtle
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DockHeaderBar(
                backgroundColor = Color.Transparent,
                modifier = Modifier
                    .onGloballyPositioned { onRegisterStripBounds(it.boundsInRoot()) }
                    .then(
                        rememberHeaderWindowDrag(
                            key = windowIndex,
                            getWindowOriginPx = {
                                with(density) { Offset(posX.dp.toPx(), posY.dp.toPx()) }
                            },
                            onMoveToOriginPx = { originPx ->
                                val rawX = with(density) { originPx.x.toDp().value }
                                val rawY = with(density) { originPx.y.toDp().value }
                                val hostWDpNow = with(density) { hostSize.width.toDp().value }.coerceAtLeast(sizeW)
                                val hostHDpNow = with(density) { hostSize.height.toDp().value }.coerceAtLeast(sizeH)
                                posX = rawX.coerceIn(0f, (hostWDpNow - 72f).coerceAtLeast(0f))
                                posY = rawY.coerceIn(0f, (hostHDpNow - 40f).coerceAtLeast(0f))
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
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(StudioTokens.SpaceXs)
                    ) {
                        window.tabs.forEachIndexed { idx, panel ->
                            key(panel) {
                                val title = remember(panel, titleOf) { titleOf(panel) }
                                val icon = remember(panel, iconOf) { iconOf(panel) }
                                val chipOnActivate: () -> Unit = remember(panel) {
                                    { latestOnActivateTab.value(panel) }
                                }
                                val chipOnDragStart: (Offset) -> Unit = remember(panel) {
                                    { pointer: Offset -> latestOnTabDragStart.value(panel, pointer) }
                                }
                                val chipOnMeasured: (Offset, Rect) -> Unit = remember(panel, idx) {
                                    { _, bounds ->
                                        chipMap[panel] = TabChipBoundsInfo(panel, idx, bounds)
                                        latestOnRegisterChips.value(latestTabs.value.mapNotNull { chipMap[it] })
                                    }
                                }
                                UnifiedDockTabChip(
                                    chipKey = panel,
                                    title = title,
                                    icon = icon,
                                    active = window.active == panel,
                                    accent = p.accentPrimary,
                                    maxTitleWidth = 148.dp,
                                    onActivate = chipOnActivate,
                                    onDoubleClick = chipOnDockBack,
                                    onDragStart = chipOnDragStart,
                                    onDragDelta = chipOnDragDelta,
                                    onDragEnd = chipOnDragEnd,
                                    onDragCancel = chipOnDragCancel,
                                    onMeasuredBounds = chipOnMeasured
                                )
                            }
                        }
                    }
                }
                DockHeaderIconButton(
                    icon = Icons.Default.Fullscreen,
                    contentDescription = "停靠回工作区",
                    onClick = onDockBack
                )
            }
            DockHairlineDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                content()
            }
        }
        // Aligned cleanly to bottom-right (fixes historical top-left overlap bug).
        DockResizeGrip(
            modifier = Modifier.align(Alignment.BottomEnd),
            onResize = { dx, dy ->
                val maxH = with(density) { hostSize.height.toDp().value }
                sizeW = (sizeW + dx).coerceIn(minFloatingW, maxWindowWidthDp)
                sizeH = (sizeH + dy).coerceIn(MIN_FLOATING_H_DP, max(maxH, MIN_FLOATING_H_DP))
            },
            onCommit = { onCommit(posX, posY, sizeW.coerceIn(minFloatingW, maxWindowWidthDp), sizeH) }
        )
    }
}

/** AAP plugin GUI window rendered with unified single-row tab bar chrome and unoccluded resize grip. */
@Composable
private fun DockPluginWindowFrame(
    window: DockPluginWindow,
    hostSize: IntSize,
    backdrop: StudioBackdropState? = null,
    isFocused: Boolean = false,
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
    val shape = StudioRoundedShape(StudioTokens.RadiusMd)
    val pluginAccent = p.accentPluginAap

    var posX by remember(window.key) { mutableFloatStateOf(window.xDp) }
    var posY by remember(window.key) { mutableFloatStateOf(window.yDp) }
    var sizeW by remember(window.key) { mutableFloatStateOf(window.widthDp) }
    var sizeH by remember(window.key) { mutableFloatStateOf(window.heightDp) }
    val maxWindowWidthDp = (with(density) { hostSize.width.toDp().value } * 0.8f)
        .coerceAtLeast(MIN_FLOATING_W_DP)
    LaunchedEffect(window.xDp, window.yDp, window.widthDp, window.heightDp) {
        if (window.xDp != posX) posX = window.xDp
        if (window.yDp != posY) posY = window.yDp
        val cappedW = window.widthDp.coerceAtMost(maxWindowWidthDp)
        if (cappedW != sizeW) sizeW = cappedW
        if (window.heightDp != sizeH) sizeH = window.heightDp
    }

    val latestTabDragStart by rememberUpdatedState(onTabDragStart)
    val latestTabDragDelta by rememberUpdatedState(onTabDragDelta)
    val latestTabDragEnd by rememberUpdatedState(onTabDragEnd)
    val latestTabDragCancel by rememberUpdatedState(onTabDragCancel)

    val floatingTint = p.bgFloating.copy(alpha = p.bgFloating.alpha.coerceAtLeast(0.84f))
    val shadowElevation = if (isFocused) 14.dp else 8.dp
    LiquidGlassBox(
        modifier = Modifier
            // Plain placement offset so native AAP SurfaceView follows the frame 1:1.
            .offset {
                IntOffset(
                    with(density) { posX.dp.toPx() }.roundToInt(),
                    with(density) { posY.dp.toPx() }.roundToInt()
                )
            }
            .width(sizeW.coerceAtMost(maxWindowWidthDp).dp)
            .height(sizeH.dp)
            .zIndex(window.zIndex.toFloat())
            .shadow(shadowElevation, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .pointerInput(window.key) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) onFocus()
                    }
                }
            },
        shape = shape,
        cornerRadiusDp = StudioTokens.RadiusMd,
        backdrop = backdrop,
        tintColor = floatingTint,
        blurRadiusDp = 24.dp,
        refractionDp = 8.dp,
        dispersionDp = 1.2.dp,
        strokeWidth = StudioTokens.BorderHairline,
        borderColor = p.borderSubtle
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DockHeaderBar(
                backgroundColor = Color.Transparent,
                modifier = Modifier.then(
                    rememberHeaderWindowDrag(
                        key = window.key,
                        getWindowOriginPx = {
                            with(density) { Offset(posX.dp.toPx(), posY.dp.toPx()) }
                        },
                        onMoveToOriginPx = { originPx ->
                            val rawX = with(density) { originPx.x.toDp().value }
                            val rawY = with(density) { originPx.y.toDp().value }
                            val hostWDpNow = with(density) { hostSize.width.toDp().value }.coerceAtLeast(sizeW)
                            val hostHDpNow = with(density) { hostSize.height.toDp().value }.coerceAtLeast(sizeH)
                            posX = rawX.coerceIn(0f, (hostWDpNow - 72f).coerceAtLeast(0f))
                            posY = rawY.coerceIn(0f, (hostHDpNow - 40f).coerceAtLeast(0f))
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
                UnifiedDockTabChip(
                    chipKey = window.key,
                    title = title,
                    icon = icon,
                    active = true,
                    accent = pluginAccent,
                    maxTitleWidth = 130.dp,
                    immediateDrag = true,
                    onDragStart = { pointer -> latestTabDragStart(pointer) },
                    onDragDelta = { latestTabDragDelta(it) },
                    onDragEnd = { latestTabDragEnd() },
                    onDragCancel = { latestTabDragCancel() }
                )
                Spacer(modifier = Modifier.weight(1f))
                headerActions()
                DockHeaderIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "关闭插件窗口",
                    onClick = onClose
                )
            }
            DockHairlineDivider()
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(p.bgDeepest)
            ) {
                content()
            }
            DockHairlineDivider()
            // Dedicated 16dp bottom footer strip strictly OUTSIDE the SurfaceView region so
            // AudioPluginSurfaceView's `setZOrderOnTop(true)` never occludes the resize grip.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp),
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
    val ghostShape = StudioRoundedShape(StudioTokens.RadiusSm)
    val x = pointer.x - hostOrigin.x
    val y = pointer.y - hostOrigin.y
    Box(
        modifier = Modifier
            .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            .zIndex(999f)
            .graphicsLayer {
                translationX = -size.width * 0.5f
                translationY = -size.height * 0.5f
            }
            .shadow(10.dp, ghostShape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(ghostShape)
            .background(p.surfaceOverlay)
            .border(StudioTokens.BorderFocus, accent.copy(alpha = 0.85f), ghostShape)
            .padding(horizontal = StudioTokens.SpaceMd, vertical = StudioTokens.SpaceXs)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Icons.Default.DragIndicator, null, tint = accent, modifier = Modifier.size(11.dp))
            Text(
                text = label,
                color = p.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
        }
    }
}
