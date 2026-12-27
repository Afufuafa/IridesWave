package com.irideswave.model

/**
 * IDE-Style Dockable Workspace model.
 *
 * The workspace is described by an immutable tree of [DockNode]s:
 *  - [DockNode.Split]      -> two child regions separated by a draggable splitter.
 *  - [DockNode.TabGroup]   -> one or more panels sharing a single tab strip.
 *
 * Node identity is derived from its path inside the tree ("", "0", "1", "0.1", ...),
 * so no stable GUID has to be persisted and the tree stays trivially serialisable.
 *
 * [DockSnapshot] additionally holds the list of free-floating panel windows.
 */
enum class DockPanelId {
    LIBRARY,
    ARRANGEMENT,
    DEVICE_RACK,
    PIANO_ROLL,
    AI_ASSISTANT,
    MIXER,

    /** Legacy combined bottom dock (kept so older snapshots still decode). */
    BOTTOM_DOCK;

    companion object {
        /** Panels offered in the workspace panel menu, in display order. */
        val visibleOrder: List<DockPanelId> = listOf(
            LIBRARY, ARRANGEMENT, MIXER, DEVICE_RACK, PIANO_ROLL, AI_ASSISTANT
        )

        /** Maps a persisted panel name onto a live panel id (handles the legacy combined dock). */
        fun fromPersistedName(name: String): DockPanelId? = when (name) {
            "BOTTOM_DOCK" -> DEVICE_RACK
            else -> entries.firstOrNull { it.name == name }
        }
    }
}

/** Side-by-side ([HORIZONTAL]) or stacked ([VERTICAL]). */
enum class DockSplitAxis {
    HORIZONTAL,
    VERTICAL
}

/** The five magnet zones shown while dragging a panel over a target group. */
enum class DockDropZone {
    TOP,
    BOTTOM,
    LEFT,
    RIGHT,
    CENTER
}

sealed class DockNode {
    abstract val panels: Set<DockPanelId>

    data class Split(
        val axis: DockSplitAxis,
        val ratio: Float,
        val first: DockNode,
        val second: DockNode
    ) : DockNode() {
        override val panels: Set<DockPanelId> = first.panels + second.panels
    }

    data class TabGroup(
        val tabs: List<DockPanelId>,
        val active: DockPanelId,
        /** When true only the tab strip stays visible and the group's content is minimized. */
        val collapsed: Boolean = false
    ) : DockNode() {
        init {
            require(tabs.isNotEmpty()) { "TabGroup must contain at least one panel" }
        }

        override val panels: Set<DockPanelId> = tabs.toSet()
    }

    /**
     * A leaf pane occupied solely by an AAP plugin native GUI (key = "trackIndex:slotIndex").
     * Lets a plugin window be dropped into a splitter gutter / pane edge and own that region,
     * which a [TabGroup] cannot express (it always requires at least one core panel).
     */
    data class PluginPane(val pluginKey: String) : DockNode() {
        override val panels: Set<DockPanelId> = emptySet()
    }
}

/** A free-floating window holding one or more panels (supports browser-style multi-tab merging). */
data class DockFloatingWindow(
    val tabs: List<DockPanelId>,
    val active: DockPanelId = tabs.first(),
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float,
    val zIndex: Int = 0,
    /** Group path the window's primary panel was detached from, so "dock back" restores its original slot. */
    val originPath: String? = null
) {
    init {
        require(tabs.isNotEmpty()) { "DockFloatingWindow must contain at least one panel" }
    }

    /** Primary panel convenience accessor (for legacy single-panel callers/tests). */
    val panel: DockPanelId get() = active

    constructor(
        panel: DockPanelId,
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        zIndex: Int = 0,
        originPath: String? = null
    ) : this(listOf(panel), panel, xDp, yDp, widthDp, heightDp, zIndex, originPath)
}

/** An AAP plugin native GUI hosted as a free floating or docked workspace window. */
data class DockPluginWindow(
    val trackIndex: Int,
    val slotIndex: Int,
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float,
    val zIndex: Int = 0,
    /** Non-null when this plugin GUI tab is docked into a workspace split group path. */
    val dockedGroupPath: String? = null
) {
    val key: String get() = "$trackIndex:$slotIndex"
}

data class DockSnapshot(
    val root: DockNode,
    val floating: List<DockFloatingWindow> = emptyList(),
    val pluginWindows: List<DockPluginWindow> = emptyList()
) {
    val allPanels: Set<DockPanelId>
        get() = root.panels + floating.flatMap { it.tabs }.toSet()

    fun isVisible(panel: DockPanelId): Boolean = panel in allPanels

    fun floatingOf(panel: DockPanelId): DockFloatingWindow? = floating.firstOrNull { panel in it.tabs }

    fun pluginWindowOf(trackIndex: Int, slotIndex: Int): DockPluginWindow? =
        pluginWindows.firstOrNull { it.trackIndex == trackIndex && it.slotIndex == slotIndex }
}

/** A named, user-saved workspace layout (IDE "layout preset"). */
data class DockLayoutPreset(
    val name: String,
    val encoded: String
)

/**
 * Pure, side-effect free dock tree operations. All of them return a NEW tree (or `null`
 * when the operation would leave the workspace empty) and never mutate their input.
 */
object DockTreeOps {

    const val MIN_RATIO = 0.06f
    const val MAX_RATIO = 0.94f

    fun clampRatio(raw: Float): Float = if (raw.isNaN()) 0.5f else raw.coerceIn(MIN_RATIO, MAX_RATIO)

    fun childPath(parent: String, index: Int): String =
        if (parent.isEmpty()) index.toString() else "$parent$index"

    /** Collects every TabGroup path in render order (used for drop-target hit testing). */
    fun groupPaths(node: DockNode, path: String = "", out: MutableList<String> = mutableListOf()): List<String> {
        when (node) {
            is DockNode.Split -> {
                groupPaths(node.first, childPath(path, 0), out)
                groupPaths(node.second, childPath(path, 1), out)
            }
            is DockNode.TabGroup -> out.add(path)
            is DockNode.PluginPane -> Unit
        }
        return out
    }

    /** Collects every Split node path in render order (used for gutter hit testing). */
    fun splitPaths(node: DockNode, path: String = "", out: MutableList<String> = mutableListOf()): List<String> {
        if (node is DockNode.Split) {
            out.add(path)
            splitPaths(node.first, childPath(path, 0), out)
            splitPaths(node.second, childPath(path, 1), out)
        }
        return out
    }

    /** Collects every [DockNode.PluginPane] path (used to validate docked plugin windows). */
    fun pluginPanePaths(node: DockNode, path: String = "", out: MutableList<String> = mutableListOf()): List<String> {
        when (node) {
            is DockNode.Split -> {
                pluginPanePaths(node.first, childPath(path, 0), out)
                pluginPanePaths(node.second, childPath(path, 1), out)
            }
            is DockNode.PluginPane -> out.add(path)
            is DockNode.TabGroup -> Unit
        }
        return out
    }

    /** Ensures every panel has exactly ONE host across the dock tree and floating windows. */
    fun ensureUniqueHosts(snapshot: DockSnapshot): DockSnapshot {
        val seen = mutableSetOf<DockPanelId>()
        fun walk(n: DockNode): DockNode? = when (n) {
            is DockNode.PluginPane -> n
            is DockNode.TabGroup -> {
                val keep = n.tabs.filter { seen.add(it) }
                when {
                    keep.isEmpty() && n.tabs.isNotEmpty() -> null
                    keep.isEmpty() -> n
                    else -> n.copy(tabs = keep, active = if (n.active in keep) n.active else keep.first())
                }
            }
            is DockNode.Split -> {
                val first = walk(n.first)
                val second = walk(n.second)
                when {
                    first == null && second == null -> null
                    first == null -> second
                    second == null -> first
                    else -> n.copy(first = first, second = second)
                }
            }
        }
        val root = walk(snapshot.root) ?: snapshot.root
        val floating = snapshot.floating.mapNotNull { w ->
            val keep = w.tabs.filter { seen.add(it) }
            if (keep.isEmpty()) null else w.copy(tabs = keep, active = if (w.active in keep) w.active else keep.first())
        }
        return snapshot.copy(root = root, floating = floating)
    }

    /** Removes the dedicated plugin pane for [pluginKey] (if any) and prunes the tree. */
    fun removePluginPane(node: DockNode, pluginKey: String): DockNode? {
        fun strip(n: DockNode): DockNode? = when (n) {
            is DockNode.PluginPane -> if (n.pluginKey == pluginKey) null else n
            is DockNode.TabGroup -> n
            is DockNode.Split -> {
                val first = strip(n.first)
                val second = strip(n.second)
                when {
                    first == null && second == null -> null
                    first == null -> second
                    second == null -> first
                    else -> n.copy(first = first, second = second)
                }
            }
        }
        return prune(strip(node))
    }

    /** True when [path] resolves to a leaf that can host content. */
    fun containsPath(node: DockNode, path: String): Boolean = nodeAt(node, path) != null

    /**
     * Inserts a dedicated [DockNode.PluginPane] at the gutter [splitPath].
     * Returns the new tree plus the path of the freshly created pane.
     */
    fun insertPluginPaneAtGutter(
        node: DockNode,
        splitPath: String,
        pluginKey: String,
        insertBeforeSecond: Boolean = true
    ): Pair<DockNode, String>? {
        val targetSplit = nodeAt(node, splitPath) as? DockNode.Split ?: return null
        val pane = DockNode.PluginPane(pluginKey)
        val updated = if (insertBeforeSecond) {
            targetSplit.copy(
                ratio = 0.5f,
                first = DockNode.Split(
                    axis = targetSplit.axis,
                    ratio = 0.62f,
                    first = targetSplit.first,
                    second = pane
                )
            )
        } else {
            targetSplit.copy(
                ratio = 0.5f,
                second = DockNode.Split(
                    axis = targetSplit.axis,
                    ratio = 0.62f,
                    first = pane,
                    second = targetSplit.second
                )
            )
        }
        val newPath = childPath(childPath(splitPath, if (insertBeforeSecond) 0 else 1), if (insertBeforeSecond) 1 else 0)
        return replaceGroup(node, splitPath, updated) to newPath
    }

    /**
     * Splits the group at [path] toward [zone] and puts a dedicated plugin pane on that side.
     * Returns the new tree plus the new pane path.
     */
    fun splitGroupWithPluginPane(
        node: DockNode,
        path: String,
        zone: DockDropZone,
        pluginKey: String
    ): Pair<DockNode, String>? {
        if (zone == DockDropZone.CENTER) return null
        val group = nodeAt(node, path) ?: return null
        val pane = DockNode.PluginPane(pluginKey)
        val horizontal = zone == DockDropZone.LEFT || zone == DockDropZone.RIGHT
        val newFirst = zone == DockDropZone.LEFT || zone == DockDropZone.TOP
        val split = DockNode.Split(
            axis = if (horizontal) DockSplitAxis.HORIZONTAL else DockSplitAxis.VERTICAL,
            ratio = 0.5f,
            first = if (newFirst) pane else group,
            second = if (newFirst) group else pane
        )
        val newPath = childPath(path, if (newFirst) 0 else 1)
        return replaceGroup(node, path, split) to newPath
    }

    fun groupAt(node: DockNode, path: String): DockNode.TabGroup? {
        var current: DockNode = node
        for (ch in path) {
            val split = current as? DockNode.Split ?: return null
            current = if (ch == '0') split.first else split.second
        }
        return current as? DockNode.TabGroup
    }

    /**
     * Finds the first [DockNode.TabGroup] in render order that hosts any of [panels] and returns
     * its path inside [root] together with the group itself, or `null` when none matches.
     */
    fun findDockedGroupPath(root: DockNode, panels: Set<DockPanelId>): Pair<String, DockNode.TabGroup>? {
        if (panels.isEmpty()) return null
        for (path in groupPaths(root)) {
            val group = groupAt(root, path) ?: continue
            if (group.tabs.any { it in panels }) return path to group
        }
        return null
    }

    /**
     * Sets the [DockNode.TabGroup.collapsed] flag of the group at [path]. When expanding with a
     * non-null [activatePanel] that lives in the group's tabs, that panel also becomes active.
     */
    fun setGroupCollapsed(
        snapshot: DockSnapshot,
        path: String,
        collapsed: Boolean,
        activatePanel: DockPanelId? = null
    ): DockSnapshot {
        val group = groupAt(snapshot.root, path) ?: return snapshot
        val nextActive = if (!collapsed && activatePanel != null && activatePanel in group.tabs) {
            activatePanel
        } else {
            group.active
        }
        if (group.collapsed == collapsed && group.active == nextActive) return snapshot
        val updated = group.copy(collapsed = collapsed, active = nextActive)
        return snapshot.copy(root = replaceGroup(snapshot.root, path, updated))
    }

    /** Removes [panel] from every group / floating list. Returns `null` if the tree becomes empty. */
    fun removePanel(node: DockNode, panel: DockPanelId): DockNode? = prune(removePanelsInternal(node, setOf(panel)))

    private fun removePanelsInternal(node: DockNode, panels: Set<DockPanelId>): DockNode? = when (node) {
        is DockNode.PluginPane -> node
        is DockNode.TabGroup -> {
            val remaining = node.tabs.filterNot { it in panels }
            when {
                remaining.isEmpty() -> null
                remaining.size == node.tabs.size -> node
                else -> node.copy(
                    tabs = remaining,
                    active = if (node.active in remaining) node.active else remaining.first()
                )
            }
        }
        is DockNode.Split -> {
            val first = removePanelsInternal(node.first, panels)
            val second = removePanelsInternal(node.second, panels)
            when {
                first == null && second == null -> null
                first == null -> second
                second == null -> first
                else -> node.copy(first = first, second = second)
            }
        }
    }

    /** Collapses empty groups and single-child splits so the tree never degenerates. */
    fun prune(node: DockNode?): DockNode? {
        if (node == null) return null
        return when (node) {
            is DockNode.PluginPane -> node
            is DockNode.TabGroup -> if (node.tabs.isEmpty()) null else node
            is DockNode.Split -> {
                val first = prune(node.first)
                val second = prune(node.second)
                when {
                    first == null && second == null -> null
                    first == null -> second
                    second == null -> first
                    else -> node.copy(first = first, second = second)
                }
            }
        }
    }

    /** Adds [panel] as a new tab inside the group at [path] (optionally at [insertIndex]) and activates it. */
    fun addToGroup(node: DockNode, path: String, panel: DockPanelId, insertIndex: Int? = null): DockNode {
        val group = groupAt(node, path) ?: return node
        val remaining = group.tabs.filterNot { it == panel }
        val newTabs = if (insertIndex == null) {
            remaining + panel
        } else {
            val idx = insertIndex.coerceIn(0, remaining.size)
            remaining.toMutableList().apply { add(idx, panel) }
        }
        val merged = group.copy(tabs = newTabs, active = panel)
        return replaceGroup(node, path, merged)
    }

    /** Reorders [panel] within the same tab group at [path] to [targetIndex] and activates it. */
    fun reorderTabInGroup(node: DockNode, path: String, panel: DockPanelId, targetIndex: Int): DockNode {
        val group = groupAt(node, path) ?: return node
        if (panel !in group.tabs) return node
        val oldIdx = group.tabs.indexOf(panel)
        val remaining = group.tabs.filterNot { it == panel }
        val adjusted = if (targetIndex > oldIdx) (targetIndex - 1) else targetIndex
        val idx = adjusted.coerceIn(0, remaining.size)
        val reordered = remaining.toMutableList().apply { add(idx, panel) }
        return replaceGroup(node, path, group.copy(tabs = reordered, active = panel))
    }

    /** Splits directly at an existing [Split] node gutter [splitPath], creating a new single-tab group. */
    fun splitAtGutter(
        node: DockNode,
        splitPath: String,
        panel: DockPanelId,
        insertBeforeSecond: Boolean = true
    ): DockNode {
        val targetSplit = nodeAt(node, splitPath) as? DockNode.Split ?: return node
        val newGroup = DockNode.TabGroup(listOf(panel), panel)
        val updated = if (insertBeforeSecond) {
            targetSplit.copy(
                ratio = 0.5f,
                first = DockNode.Split(
                    axis = targetSplit.axis,
                    ratio = 0.65f,
                    first = targetSplit.first,
                    second = newGroup
                )
            )
        } else {
            targetSplit.copy(
                ratio = 0.5f,
                second = DockNode.Split(
                    axis = targetSplit.axis,
                    ratio = 0.35f,
                    first = newGroup,
                    second = targetSplit.second
                )
            )
        }
        return replaceGroup(node, splitPath, updated)
    }

    /** Selects [panel] inside the group at [path]. */
    fun activate(node: DockNode, path: String, panel: DockPanelId): DockNode {
        val group = groupAt(node, path) ?: return node
        if (panel !in group.tabs || group.active == panel) return node
        return replaceGroup(node, path, group.copy(active = panel))
    }

    /** Splits the group at [path] on [zone] and places a fresh single-tab group holding [panel]. */
    fun splitGroupAt(
        node: DockNode,
        path: String,
        zone: DockDropZone,
        panel: DockPanelId,
        ratio: Float = 0.5f
    ): DockNode {
        if (zone == DockDropZone.CENTER) return addToGroup(node, path, panel)
        val group = groupAt(node, path) ?: return node
        // The target group keeps its own tabs; the dragged panel lives alone in the new sibling group.
        val target = group.copy(active = if (panel in group.tabs) group.active else group.active)
        val newGroup = DockNode.TabGroup(listOf(panel), panel)
        val horizontal = zone == DockDropZone.LEFT || zone == DockDropZone.RIGHT
        val newFirst = zone == DockDropZone.LEFT || zone == DockDropZone.TOP
        val split = DockNode.Split(
            axis = if (horizontal) DockSplitAxis.HORIZONTAL else DockSplitAxis.VERTICAL,
            ratio = clampRatio(ratio),
            first = if (newFirst) newGroup else target,
            second = if (newFirst) target else newGroup
        )
        return replaceGroup(node, path, split)
    }

    /** Replaces whatever node lives at [path] with [replacement]. */
    fun replaceGroup(node: DockNode, path: String, replacement: DockNode): DockNode {
        if (path.isEmpty()) return replacement
        return when (node) {
            is DockNode.PluginPane -> node
            is DockNode.TabGroup -> node
            is DockNode.Split -> {
                val head = path.first()
                val rest = path.drop(1)
                if (head == '0') {
                    node.copy(first = replaceGroup(node.first, rest, replacement))
                } else {
                    node.copy(second = replaceGroup(node.second, rest, replacement))
                }
            }
        }
    }

    /** Updates the split ratio at [path] (path points at a Split node). */
    fun setRatio(node: DockNode, path: String, ratio: Float): DockNode {
        val target = nodeAt(node, path) as? DockNode.Split ?: return node
        val updated = target.copy(ratio = clampRatio(ratio))
        return if (path.isEmpty()) updated else replaceGroup(node, path, updated)
    }

    fun nodeAt(node: DockNode, path: String): DockNode? {
        if (path.isEmpty()) return node
        var current: DockNode = node
        for (ch in path) {
            val split = current as? DockNode.Split ?: return null
            current = if (ch == '0') split.first else split.second
        }
        return current
    }

    /** Moves [panel] into [targetPath] applying [zone] (and optional [insertIndex] for CENTER); removes it from its previous group first. */
    fun movePanel(
        node: DockNode,
        panel: DockPanelId,
        targetPath: String,
        zone: DockDropZone,
        insertIndex: Int? = null
    ): DockNode? {
        if (panel !in node.panels) return node
        val targetBefore = groupAt(node, targetPath) ?: return node
        // Same-group reorder when moving within the same tab strip
        if (zone == DockDropZone.CENTER && panel in targetBefore.tabs && insertIndex != null) {
            return reorderTabInGroup(node, targetPath, panel, insertIndex)
        }
        val anchor = targetBefore.tabs.firstOrNull { it != panel }
        val stripped = removePanel(node, panel) ?: return null
        val effectivePath = when {
            groupAt(stripped, targetPath)?.let { group ->
                anchor == null || anchor in group.tabs
            } == true -> targetPath
            anchor != null -> groupPaths(stripped).firstOrNull { path ->
                groupAt(stripped, path)?.tabs?.contains(anchor) == true
            }
            else -> groupPaths(stripped).firstOrNull()
        } ?: return null
        val next = if (zone == DockDropZone.CENTER) {
            addToGroup(stripped, effectivePath, panel, insertIndex)
        } else {
            splitGroupAt(stripped, effectivePath, zone, panel)
        }
        return prune(next)
    }

    /** Moves any panel (whether currently docked or inside a floating window) to a target dock group [targetPath] on [zone]. */
    fun moveAnyPanelToDock(
        snapshot: DockSnapshot,
        panel: DockPanelId,
        targetPath: String,
        zone: DockDropZone,
        insertIndex: Int? = null
    ): DockSnapshot? {
        val floatingHost = snapshot.floatingOf(panel)
        if (floatingHost == null) {
            val nextRoot = movePanel(snapshot.root, panel, targetPath, zone, insertIndex) ?: return null
            return snapshot.copy(root = nextRoot)
        }
        val nextFloating = removePanelFromFloatingList(snapshot.floating, panel)
        val nextRoot = if (zone == DockDropZone.CENTER) {
            addToGroup(snapshot.root, targetPath, panel, insertIndex)
        } else {
            splitGroupAt(snapshot.root, targetPath, zone, panel)
        }
        return snapshot.copy(root = prune(nextRoot) ?: return null, floating = nextFloating)
    }

    /** Moves any panel (docked or floating) into a split directly at an existing gutter [splitPath]. */
    fun moveAnyPanelToGutter(
        snapshot: DockSnapshot,
        panel: DockPanelId,
        splitPath: String,
        insertBeforeSecond: Boolean = true
    ): DockSnapshot? {
        val floatingHost = snapshot.floatingOf(panel)
        if (floatingHost != null) {
            val nextFloating = removePanelFromFloatingList(snapshot.floating, panel)
            val nextRoot = splitAtGutter(snapshot.root, splitPath, panel, insertBeforeSecond)
            return snapshot.copy(root = prune(nextRoot) ?: return null, floating = nextFloating)
        }
        val targetSplit = nodeAt(snapshot.root, splitPath) as? DockNode.Split ?: return snapshot
        val anchor = groupPaths(targetSplit.first).firstNotNullOfOrNull { p ->
            groupAt(targetSplit.first, p)?.tabs?.firstOrNull { it != panel }
        } ?: groupPaths(targetSplit.second).firstNotNullOfOrNull { p ->
            groupAt(targetSplit.second, p)?.tabs?.firstOrNull { it != panel }
        }
        val stripped = removePanel(snapshot.root, panel) ?: return null
        val nextRoot = if (nodeAt(stripped, splitPath) is DockNode.Split) {
            splitAtGutter(stripped, splitPath, panel, insertBeforeSecond)
        } else {
            val fallbackPath = (if (anchor != null) {
                groupPaths(stripped).firstOrNull { p -> groupAt(stripped, p)?.tabs?.contains(anchor) == true }
            } else null) ?: groupPaths(stripped).firstOrNull() ?: return null
            val zone = if (targetSplit.axis == DockSplitAxis.HORIZONTAL) DockDropZone.RIGHT else DockDropZone.BOTTOM
            splitGroupAt(stripped, fallbackPath, zone, panel)
        }
        return snapshot.copy(root = prune(nextRoot) ?: return null)
    }

    /** Detaches or moves [panel] (from dock or another floating window) into a floating window's tab strip. */
    fun moveAnyPanelToFloatingWindow(
        snapshot: DockSnapshot,
        panel: DockPanelId,
        targetWindowIndex: Int,
        insertIndex: Int? = null
    ): DockSnapshot? {
        val targetWin = snapshot.floating.getOrNull(targetWindowIndex) ?: return null
        // Same floating window -> reorder tabs
        if (panel in targetWin.tabs) {
            val oldIdx = targetWin.tabs.indexOf(panel)
            val remaining = targetWin.tabs.filterNot { it == panel }
            val adjusted = if (insertIndex != null && insertIndex > oldIdx) insertIndex - 1 else (insertIndex ?: remaining.size)
            val idx = adjusted.coerceIn(0, remaining.size)
            val reordered = remaining.toMutableList().apply { add(idx, panel) }
            val updated = targetWin.copy(tabs = reordered, active = panel)
            return snapshot.copy(floating = snapshot.floating.mapIndexed { i, w -> if (i == targetWindowIndex) updated else w })
        }
        // Coming from another floating window or dock tree
        val fromDock = panel in snapshot.root.panels
        val nextRoot = if (fromDock) {
            removePanel(snapshot.root, panel) ?: return null // keep at least 1 panel in dock tree
        } else snapshot.root
        val remainingFloats = mutableListOf<DockFloatingWindow>()
        for ((i, w) in snapshot.floating.withIndex()) {
            if (i == targetWindowIndex) {
                val clean = w.tabs.filterNot { it == panel }
                val idx = (insertIndex ?: clean.size).coerceIn(0, clean.size)
                val newTabs = clean.toMutableList().apply { add(idx, panel) }
                remainingFloats.add(w.copy(tabs = newTabs, active = panel))
            } else {
                val left = w.tabs.filterNot { it == panel }
                if (left.isNotEmpty()) {
                    remainingFloats.add(w.copy(tabs = left, active = if (w.active in left) w.active else left.first()))
                }
            }
        }
        return snapshot.copy(root = nextRoot, floating = remainingFloats)
    }

    /** Activates [panel] inside floating window [windowIndex]. */
    fun activateInFloatingWindow(snapshot: DockSnapshot, windowIndex: Int, panel: DockPanelId): DockSnapshot {
        val w = snapshot.floating.getOrNull(windowIndex) ?: return snapshot
        if (panel !in w.tabs || w.active == panel) return snapshot
        return snapshot.copy(
            floating = snapshot.floating.mapIndexed { i, win -> if (i == windowIndex) win.copy(active = panel) else win }
        )
    }

    private fun removePanelFromFloatingList(floating: List<DockFloatingWindow>, panel: DockPanelId): List<DockFloatingWindow> =
        floating.mapNotNull { w ->
            val rem = w.tabs.filterNot { it == panel }
            if (rem.isEmpty()) null else w.copy(tabs = rem, active = if (w.active in rem) w.active else rem.first())
        }

    /** Detaches [panel] into a fresh floating window (removing it from dock or any prior floating window). */
    fun detachToFloating(
        snapshot: DockSnapshot,
        panel: DockPanelId,
        xDp: Float,
        yDp: Float,
        widthDp: Float,
        heightDp: Float,
        originPath: String? = null
    ): DockSnapshot? {
        val fromDock = panel in snapshot.root.panels
        val nextRoot = if (fromDock) {
            removePanel(snapshot.root, panel) ?: return null
        } else snapshot.root
        val others = removePanelFromFloatingList(snapshot.floating, panel)
        val z = (others.maxOfOrNull { it.zIndex } ?: 0) + 1
        return snapshot.copy(
            root = nextRoot,
            floating = others + DockFloatingWindow(listOf(panel), panel, xDp, yDp, widthDp, heightDp, z, originPath)
        )
    }

    /** Re-docks a floating [panel] back into the group at [targetPath] on [zone]. */
    fun dockFloatingBack(
        snapshot: DockSnapshot,
        panel: DockPanelId,
        targetPath: String,
        zone: DockDropZone
    ): DockSnapshot? {
        val root = snapshot.root
        val floating = removePanelFromFloatingList(snapshot.floating, panel)
        val next = if (zone == DockDropZone.CENTER) {
            addToGroup(root, targetPath, panel)
        } else {
            splitGroupAt(root, targetPath, zone, panel)
        }
        return snapshot.copy(root = prune(next) ?: return null, floating = floating)
    }

    /**
     * Resolves the best group path to dock a floating window back into:
     * its remembered origin slot when it still exists, otherwise the largest remaining group.
     */
    fun resolveDockBackPath(snapshot: DockSnapshot, window: DockFloatingWindow): String? {
        val origin = window.originPath
        if (origin != null && groupAt(snapshot.root, origin) != null) return origin
        return groupPaths(snapshot.root).firstOrNull()
    }

    /** Natural default split ratio when re-docking [panel] relative to Arrangement. */
    private fun naturalRatioForPanel(panel: DockPanelId, zone: DockDropZone): Float = when {
        panel == DockPanelId.LIBRARY && zone == DockDropZone.LEFT -> 0.22f
        panel == DockPanelId.AI_ASSISTANT && zone == DockDropZone.RIGHT -> 0.72f
        (panel == DockPanelId.DEVICE_RACK || panel == DockPanelId.PIANO_ROLL || panel == DockPanelId.BOTTOM_DOCK) &&
            zone == DockDropZone.BOTTOM -> 0.68f
        else -> 0.5f
    }

    /**
     * Re-shows [panel] into its natural home in [root] using the default width/height proportions
     * rather than an oversized 50/50 split.
     */
    private fun insertPanelAtNaturalHome(root: DockNode, panel: DockPanelId): DockNode {
        val zone = when (panel) {
            DockPanelId.LIBRARY -> DockDropZone.LEFT
            DockPanelId.AI_ASSISTANT -> DockDropZone.RIGHT
            DockPanelId.DEVICE_RACK, DockPanelId.PIANO_ROLL, DockPanelId.BOTTOM_DOCK -> DockDropZone.BOTTOM
            else -> DockDropZone.CENTER
        }
        if (panel == DockPanelId.MIXER) {
            // Mixer is a sibling tab of Arrangement, placed immediately to its right.
            val arrangementPath = groupPaths(root).firstOrNull { p ->
                groupAt(root, p)?.tabs?.contains(DockPanelId.ARRANGEMENT) == true
            }
            return if (arrangementPath != null) {
                addToGroup(root, arrangementPath, panel, insertIndex = 1)
            } else {
                val target = groupPaths(root).firstOrNull()
                if (target != null) addToGroup(root, target, panel) else DockNode.TabGroup(listOf(panel), panel)
            }
        }
        val ratio = naturalRatioForPanel(panel, zone)
        if (panel == DockPanelId.LIBRARY) {
            // Library belongs on the far-left edge of the workspace (never inside the right split),
            // matching `defaultRoot()` where Library takes ~22% of the outer width.
            return when (root) {
                is DockNode.Split -> {
                    val arrangementInFirst = DockPanelId.ARRANGEMENT in root.first.panels
                    val aiInSecond = DockPanelId.AI_ASSISTANT in root.second.panels &&
                        root.axis == DockSplitAxis.HORIZONTAL
                    if (aiInSecond && arrangementInFirst) {
                        val innerW = clampRatio(0.22f / root.ratio.coerceAtLeast(0.35f))
                        root.copy(
                            first = DockNode.Split(
                                axis = DockSplitAxis.HORIZONTAL,
                                ratio = innerW,
                                first = DockNode.TabGroup(listOf(DockPanelId.LIBRARY), DockPanelId.LIBRARY),
                                second = root.first
                            )
                        )
                    } else {
                        DockNode.Split(
                            axis = DockSplitAxis.HORIZONTAL,
                            ratio = 0.22f,
                            first = DockNode.TabGroup(listOf(DockPanelId.LIBRARY), DockPanelId.LIBRARY),
                            second = root
                        )
                    }
                }
                else -> DockNode.Split(
                    axis = DockSplitAxis.HORIZONTAL,
                    ratio = 0.22f,
                    first = DockNode.TabGroup(listOf(DockPanelId.LIBRARY), DockPanelId.LIBRARY),
                    second = root
                )
            }
        }
        if (panel == DockPanelId.AI_ASSISTANT) {
            // AI Assistant belongs on the far-right edge of the workspace (~24% of outer width),
            // matching `defaultRoot()`.
            return DockNode.Split(
                axis = DockSplitAxis.HORIZONTAL,
                ratio = 0.76f,
                first = root,
                second = DockNode.TabGroup(listOf(DockPanelId.AI_ASSISTANT), DockPanelId.AI_ASSISTANT)
            )
        }
        if (panel == DockPanelId.DEVICE_RACK || panel == DockPanelId.PIANO_ROLL || panel == DockPanelId.BOTTOM_DOCK) {
            // If the sibling bottom tab (e.g. PIANO_ROLL or DEVICE_RACK) is already docked, merge into
            // that bottom tab group instead of splitting Arrangement again!
            val sibling = when (panel) {
                DockPanelId.DEVICE_RACK -> DockPanelId.PIANO_ROLL
                DockPanelId.PIANO_ROLL -> DockPanelId.DEVICE_RACK
                else -> null
            }
            if (sibling != null) {
                val siblingPath = groupPaths(root).firstOrNull { p ->
                    groupAt(root, p)?.tabs?.contains(sibling) == true
                }
                if (siblingPath != null) {
                    return addToGroup(root, siblingPath, panel)
                }
            }
        }
        val arrangementPath = groupPaths(root).firstOrNull { p ->
            groupAt(root, p)?.tabs?.contains(DockPanelId.ARRANGEMENT) == true
        }
        if (arrangementPath != null && zone != DockDropZone.CENTER) {
            val next = splitGroupAt(root, arrangementPath, zone, panel, ratio)
            return prune(next) ?: root
        }
        val target = groupPaths(root).firstOrNull()
        return if (target != null) {
            addToGroup(root, target, panel)
        } else {
            DockNode.TabGroup(listOf(panel), panel)
        }
    }

    /**
     * Shows or hides [panel]. Returns `null` when the action would leave the workspace empty
     * (a dockable workspace must always keep at least one visible panel).
     */
    fun togglePanel(snapshot: DockSnapshot, panel: DockPanelId): DockSnapshot? {
        return if (snapshot.isVisible(panel)) {
            if (snapshot.allPanels.size <= 1) return null
            val nextFloating = removePanelFromFloatingList(snapshot.floating, panel)
            val nextRoot = if (panel in snapshot.root.panels) {
                removePanel(snapshot.root, panel) ?: run {
                    // If removing last docked panel while floating panels still exist, promote first floating panel
                    val promoted = nextFloating.firstOrNull() ?: return null
                    return DockSnapshot(
                        root = DockNode.TabGroup(promoted.tabs, promoted.active),
                        floating = nextFloating.drop(1),
                        pluginWindows = snapshot.pluginWindows
                    )
                }
            } else snapshot.root
            snapshot.copy(root = nextRoot, floating = nextFloating)
        } else {
            snapshot.copy(root = insertPanelAtNaturalHome(snapshot.root, panel))
        }
    }

    /** Ensures missing panels exist somewhere (used when re-enabling the workspace mode or returning to landscape). */
    fun ensurePanels(snapshot: DockSnapshot, required: List<DockPanelId>): DockSnapshot {
        var root: DockNode = snapshot.root
        val floating = snapshot.floating.toMutableList()
        for (panel in required) {
            val present = root.panels.contains(panel) || floating.any { panel in it.tabs }
            if (present) continue
            root = insertPanelAtNaturalHome(root, panel)
        }
        return snapshot.copy(root = root, floating = floating)
    }

    /** IDE-like default layout: Library | (Arrangement+Mixer tabs over Rack/Piano tabs) | Assistant. */
    fun defaultRoot(): DockNode {
        val centre = DockNode.Split(
            axis = DockSplitAxis.VERTICAL,
            ratio = 0.68f,
            first = DockNode.TabGroup(listOf(DockPanelId.ARRANGEMENT, DockPanelId.MIXER), DockPanelId.ARRANGEMENT),
            second = DockNode.TabGroup(
                listOf(DockPanelId.DEVICE_RACK, DockPanelId.PIANO_ROLL),
                DockPanelId.DEVICE_RACK
            )
        )
        val withLibrary = DockNode.Split(
            axis = DockSplitAxis.HORIZONTAL,
            ratio = 0.22f,
            first = DockNode.TabGroup(listOf(DockPanelId.LIBRARY), DockPanelId.LIBRARY),
            second = centre
        )
        return DockNode.Split(
            axis = DockSplitAxis.HORIZONTAL,
            ratio = 0.76f,
            first = withLibrary,
            second = DockNode.TabGroup(listOf(DockPanelId.AI_ASSISTANT), DockPanelId.AI_ASSISTANT)
        )
    }

    fun defaultSnapshot(): DockSnapshot = DockSnapshot(defaultRoot())
}

/**
 * Compact, human readable codec for [DockSnapshot].
 *
 * Group : `T{panel1,panel2}#{activeIndex}` (trailing `!` marks a collapsed group)
 * Split : `S{H|V}{ratio3f}[{first}][{second}]`
 * Float : appended after `|F:` as `PANEL,x,y,w,h,z;...`
 */
object DockLayoutCodec {

    fun encode(snapshot: DockSnapshot): String = buildString {
        append(encodeNode(snapshot.root))
        if (snapshot.floating.isNotEmpty()) {
            append("|F:")
            snapshot.floating.forEachIndexed { index, window ->
                if (index > 0) append(';')
                // Support multi-tab floating windows as `P1+P2#activeIdx` (backward compatible with single `PANEL`)
                if (window.tabs.size == 1 && window.active == window.tabs.first()) {
                    append(window.tabs.first().name)
                } else {
                    window.tabs.joinTo(this, "+") { it.name }
                    append('#').append(window.tabs.indexOf(window.active).coerceAtLeast(0))
                }
                append(',')
                append(fmt(window.xDp)).append(',')
                append(fmt(window.yDp)).append(',')
                append(fmt(window.widthDp)).append(',')
                append(fmt(window.heightDp)).append(',')
                append(window.zIndex)
                if (!window.originPath.isNullOrBlank()) {
                    append(',').append(window.originPath)
                }
            }
        }
        if (snapshot.pluginWindows.isNotEmpty()) {
            append("|P:")
            snapshot.pluginWindows.forEachIndexed { index, window ->
                if (index > 0) append(';')
                append("${window.trackIndex},${window.slotIndex},")
                append(fmt(window.xDp)).append(',')
                append(fmt(window.yDp)).append(',')
                append(fmt(window.widthDp)).append(',')
                append(fmt(window.heightDp)).append(',')
                append(window.zIndex)
                if (!window.dockedGroupPath.isNullOrBlank()) {
                    append(',').append(window.dockedGroupPath)
                }
            }
        }
    }

    private fun fmt(value: Float): String {
        val rounded = kotlin.math.round(value * 10f) / 10f
        return if (rounded == rounded.toInt().toFloat()) rounded.toInt().toString() else rounded.toString()
    }

    private fun encodeNode(node: DockNode): String = when (node) {
        is DockNode.PluginPane -> buildString {
            append('P')
            append(node.pluginKey)
        }
        is DockNode.TabGroup -> buildString {
            append('T')
            node.tabs.joinTo(this, ",") { it.name }
            append('#')
            append(node.tabs.indexOf(node.active).coerceAtLeast(0))
            if (node.collapsed) append('!')
        }
        is DockNode.Split -> buildString {
            append('S')
            append(if (node.axis == DockSplitAxis.HORIZONTAL) 'H' else 'V')
            append(kotlin.math.round(DockTreeOps.clampRatio(node.ratio) * 1000f) / 1000f)
            append('[')
            append(encodeNode(node.first))
            append("][")
            append(encodeNode(node.second))
            append(']')
        }
    }

    fun decode(raw: String?): DockSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val floatIndex = raw.indexOf("|F:")
            val pluginIndex = raw.indexOf("|P:")
            val treeEnd = listOf(floatIndex, pluginIndex).filter { it >= 0 }.minOrNull() ?: raw.length
            val treePart = raw.substring(0, treeEnd)
            val floatPart = when {
                floatIndex < 0 -> ""
                pluginIndex < 0 || pluginIndex > floatIndex -> raw.substring(floatIndex + 3)
                else -> raw.substring(floatIndex + 3, pluginIndex)
            }
            val pluginPart = if (pluginIndex >= 0) {
                val end = if (floatIndex > pluginIndex) floatIndex else raw.length
                raw.substring(pluginIndex + 3, end)
            } else ""
            val parsed = parseNode(treePart) ?: return null
            val floating = if (floatPart.isBlank()) emptyList() else floatPart.split(';').mapNotNull { entry ->
                val f = entry.split(',')
                if (f.size < 6) return@mapNotNull null
                val tabSpec = f[0]
                val hash = tabSpec.indexOf('#')
                val (tabNamesStr, activeIdx) = if (hash >= 0) {
                    tabSpec.substring(0, hash) to (tabSpec.substring(hash + 1).toIntOrNull() ?: 0)
                } else {
                    tabSpec to 0
                }
                val tabs = tabNamesStr.split('+').mapNotNull { DockPanelId.fromPersistedName(it) }.distinct()
                if (tabs.isEmpty()) return@mapNotNull null
                val active = tabs[activeIdx.coerceIn(0, tabs.lastIndex)]
                DockFloatingWindow(
                    tabs = tabs,
                    active = active,
                    xDp = f[1].toFloatOrNull() ?: return@mapNotNull null,
                    yDp = f[2].toFloatOrNull() ?: return@mapNotNull null,
                    widthDp = f[3].toFloatOrNull() ?: return@mapNotNull null,
                    heightDp = f[4].toFloatOrNull() ?: return@mapNotNull null,
                    zIndex = f[5].toIntOrNull() ?: 0,
                    originPath = f.getOrNull(6)?.takeIf { it.isNotBlank() && it != "-" }
                )
            }
            val pluginWindows = if (pluginPart.isBlank()) emptyList() else pluginPart.split(';').mapNotNull { entry ->
                val f = entry.split(',')
                if (f.size < 7) return@mapNotNull null
                DockPluginWindow(
                    trackIndex = f[0].toIntOrNull() ?: return@mapNotNull null,
                    slotIndex = f[1].toIntOrNull() ?: return@mapNotNull null,
                    xDp = f[2].toFloatOrNull() ?: return@mapNotNull null,
                    yDp = f[3].toFloatOrNull() ?: return@mapNotNull null,
                    widthDp = f[4].toFloatOrNull() ?: return@mapNotNull null,
                    heightDp = f[5].toFloatOrNull() ?: return@mapNotNull null,
                    zIndex = f[6].toIntOrNull() ?: 0,
                    dockedGroupPath = f.getOrNull(7)?.takeIf { it.isNotBlank() && it != "-" }
                )
            }
            DockSnapshot(DockTreeOps.prune(parsed.first) ?: return null, floating, pluginWindows).let {
                DockTreeOps.ensureUniqueHosts(it)
            }
        }.getOrNull()
    }

    /** Returns the parsed node plus the index right after it. */
    private fun parseNode(text: String): Pair<DockNode, Int>? {
        if (text.isEmpty()) return null
        return when (text[0]) {
            'P' -> {
                var cursor = 1
                while (cursor < text.length && text[cursor] != ']') cursor++
                val key = text.substring(1, cursor)
                if (key.isBlank()) return null
                DockNode.PluginPane(key) to cursor
            }
            'T' -> {
                val hash = text.indexOf('#')
                if (hash <= 0) return null
                val names = text.substring(1, hash).split(',')
                val tabs = names.mapNotNull { name -> DockPanelId.fromPersistedName(name) }.distinct()
                if (tabs.isEmpty()) return null
                var cursor = hash + 1
                val digits = StringBuilder()
                while (cursor < text.length && text[cursor].isDigit()) {
                    digits.append(text[cursor])
                    cursor++
                }
                val activeIndex = digits.toString().toIntOrNull()?.coerceIn(0, tabs.lastIndex) ?: 0
                val collapsed = text.getOrNull(cursor) == '!'
                if (collapsed) cursor++
                DockNode.TabGroup(tabs, tabs[activeIndex], collapsed) to cursor
            }
            'S' -> {
                val axis = when (text.getOrNull(1)) {
                    'H' -> DockSplitAxis.HORIZONTAL
                    'V' -> DockSplitAxis.VERTICAL
                    else -> return null
                }
                var cursor = 2
                val number = StringBuilder()
                while (cursor < text.length && (text[cursor].isDigit() || text[cursor] == '.')) {
                    number.append(text[cursor])
                    cursor++
                }
                val ratio = number.toString().toFloatOrNull() ?: 0.5f
                if (text.getOrNull(cursor) != '[') return null
                cursor++
                val firstStart = cursor
                var depth = 1
                while (cursor < text.length && depth > 0) {
                    when (text[cursor]) {
                        '[' -> depth++
                        ']' -> depth--
                    }
                    cursor++
                }
                if (depth != 0) return null
                val firstText = text.substring(firstStart, cursor - 1)
                if (text.getOrNull(cursor) != '[') return null
                cursor++
                val secondStart = cursor
                depth = 1
                while (cursor < text.length && depth > 0) {
                    when (text[cursor]) {
                        '[' -> depth++
                        ']' -> depth--
                    }
                    cursor++
                }
                if (depth != 0) return null
                val secondText = text.substring(secondStart, cursor - 1)
                val first = parseNode(firstText)?.first ?: return null
                val second = parseNode(secondText)?.first ?: return null
                DockNode.Split(axis, DockTreeOps.clampRatio(ratio), first, second) to cursor
            }
            else -> null
        }
    }
}
