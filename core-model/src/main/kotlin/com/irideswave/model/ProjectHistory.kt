package com.irideswave.model

data class HistoryEntry(
    val id: Long,
    val label: String,
    val timestampMs: Long,
    val snapshot: DawProjectModel
)

/**
 * Immutable snapshot-based Undo / Redo timeline with named history entries,
 * user-configurable max step limit (16..256), and direct jump-to-any-entry support.
 */
class ProjectHistory(
    initialState: DawProjectModel,
    maxSteps: Int = 64
) {
    private var maxLimit: Int = maxSteps.coerceIn(8, 256)
    private var nextEntryId: Long = 1L

    private val timeline = ArrayList<HistoryEntry>()
    private var cursor: Int = 0

    init {
        timeline.add(HistoryEntry(nextEntryId++, "Initial", System.currentTimeMillis(), initialState))
        cursor = 0
    }

    val current: DawProjectModel get() = timeline[cursor].snapshot
    val canUndo: Boolean get() = cursor > 0
    val canRedo: Boolean get() = cursor < timeline.lastIndex
    val undoCount: Int get() = cursor
    val redoCount: Int get() = (timeline.lastIndex - cursor).coerceAtLeast(0)
    val currentIndex: Int get() = cursor
    val maxSteps: Int get() = maxLimit

    fun entries(): List<HistoryEntry> = timeline.toList()

    fun setMaxSteps(limit: Int) {
        maxLimit = limit.coerceIn(8, 256)
        trimToLimit()
    }

    private fun trimToLimit() {
        val maxEntries = maxLimit + 1
        while (timeline.size > maxEntries && cursor > 0) {
            timeline.removeAt(0)
            cursor--
        }
    }

    fun commit(nextState: DawProjectModel, label: String = "Edit"): DawProjectModel {
        if (nextState == current) return current
        while (timeline.lastIndex > cursor) {
            timeline.removeAt(timeline.lastIndex)
        }
        timeline.add(HistoryEntry(nextEntryId++, label, System.currentTimeMillis(), nextState))
        cursor = timeline.lastIndex
        trimToLimit()
        return current
    }

    fun replaceCurrentWithoutHistory(nextState: DawProjectModel): DawProjectModel {
        val cur = timeline[cursor]
        timeline[cursor] = cur.copy(snapshot = nextState)
        return nextState
    }

    fun pushCheckpoint(label: String = "Adjust") {
        val cur = timeline[cursor]
        if (cursor > 0 && timeline[cursor - 1].snapshot == cur.snapshot) return
        while (timeline.lastIndex > cursor) {
            timeline.removeAt(timeline.lastIndex)
        }
        // Keep current as prior checkpoint and clone a working head entry right after it
        timeline.add(HistoryEntry(nextEntryId++, label, System.currentTimeMillis(), cur.snapshot))
        cursor = timeline.lastIndex
        trimToLimit()
    }

    fun undo(): DawProjectModel? {
        if (!canUndo) return null
        cursor--
        return current
    }

    fun redo(): DawProjectModel? {
        if (!canRedo) return null
        cursor++
        return current
    }

    fun jumpTo(targetIndex: Int): DawProjectModel? {
        if (targetIndex !in timeline.indices || targetIndex == cursor) return null
        cursor = targetIndex
        return current
    }

    fun reset(newInitial: DawProjectModel, initialLabel: String = "Open Project") {
        timeline.clear()
        timeline.add(HistoryEntry(nextEntryId++, initialLabel, System.currentTimeMillis(), newInitial))
        cursor = 0
    }

    fun restore(entries: List<HistoryEntry>, restoredCursor: Int, fallbackProject: DawProjectModel) {
        if (entries.isEmpty()) {
            reset(fallbackProject)
            return
        }
        timeline.clear()
        var maxId = nextEntryId
        entries.forEach { e ->
            val eid = if (e.id > 0L) e.id else ++maxId
            if (eid >= maxId) maxId = eid + 1
            timeline.add(e.copy(id = eid))
        }
        nextEntryId = maxId
        cursor = restoredCursor.coerceIn(0, timeline.lastIndex)
        trimToLimit()
    }
}
