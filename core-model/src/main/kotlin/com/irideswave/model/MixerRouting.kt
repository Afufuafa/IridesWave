package com.irideswave.model

/** Destination IDs belong to buses only. null denotes the master, never a track index. */
enum class MixBusKind { GROUP, RETURN }
/** [pan] is a stereo balance applied to the sent copy only (-1 left .. +1 right), never to the main output. */
data class MixSend(val busId: String, val level: Float = 0f, val preFader: Boolean = false, val pan: Float = 0f)
data class DetectorSend(val busId: String, val slot: Int, val gain: Float = 1f, val preFader: Boolean = true)
/**
 * Track-scoped, absolute-time automation of one device parameter (built-in synth/SF2 or a plugin).
 * Values are normalized 0..1 against ParameterModel.minValue..maxValue. This is the single source
 * of truth for a device parameter: the arrangement envelope lane and the piano-roll clip-window
 * view both edit these same points; before the first point the manual value wins.
 */
data class DeviceParamLane(
    val slotIndex: Int,
    val paramId: Int,
    val points: List<MixPoint> = emptyList(),
    val enabled: Boolean = true,
    /** Identity of the device this lane belongs to (pluginId|packageName|sourcePath). A lane whose
     *  device no longer occupies [slotIndex] is dormant: kept in the project, not evaluated, and
     *  automatically re-attached when the same device is loaded into that slot again. */
    val deviceKey: String = "",
    /** Parameter name snapshot — a safety check against param ids that change across plugin versions. */
    val paramName: String = "",
    /** Device display name snapshot for the dormant-lane UI. */
    val deviceName: String = ""
) {
    fun sample(beat: Double): Float? {
        if (!enabled || points.isEmpty() || !beat.isFinite()) return null
        val sorted = points
        if (beat < sorted.first().beat) return null
        val index = sorted.binarySearchBy(beat) { it.beat }
        if (index >= 0) return sorted[index].value
        val next = -index - 1
        val a = sorted[next - 1]
        val b = sorted.getOrNull(next) ?: return a.value
        val t = (beat - a.beat) / (b.beat - a.beat)
        return (a.value + (b.value - a.value) * t).toFloat()
    }
}

data class MixRoute(val output: String? = null, val sends: List<MixSend> = emptyList(), val trim: Float = 1f,
                    val detectors: List<DetectorSend> = emptyList(), val lanes: List<MixLane> = emptyList(),
                    val deviceLanes: List<DeviceParamLane> = emptyList())
data class MixBus(
    val id: String, val name: String, val kind: MixBusKind, val route: MixRoute = MixRoute(),
    val volume: Float = 1f, val pan: Float = 0f, val muted: Boolean = false, val solo: Boolean = false,
    val devices: List<DeviceModel> = emptyList(),
    val colorHex: Long = 0xFFA296D4L,
    val collapsed: Boolean = false
)

object MixerRouting {
    /** Runs on the control thread. Even disabled/zero-gain sends participate in cycle detection. */
    fun orderedBuses(buses: List<MixBus>, tracks: List<MixRoute>): List<MixBus>? {
        val ids = buses.map { it.id }.toSet()
        if (ids.size != buses.size || ids.any { it.isBlank() }) return null
        val byId = buses.associateBy { it.id }
        fun destinations(r: MixRoute) = listOfNotNull(r.output) + r.sends.map { it.busId } + r.detectors.map { it.busId }
        fun valid(r: MixRoute) = r.deviceLanes.distinctBy { Triple(it.slotIndex, it.deviceKey, it.paramId) }.size == r.deviceLanes.size &&
            r.deviceLanes.all { dl -> dl.slotIndex in 0..7 && dl.points.size <= 4096 && dl.points.all { it.beat.isFinite() && it.beat >= 0.0 && it.value in 0f..1f } && dl.points.zipWithNext().all { (a, b) -> b.beat > a.beat } } &&
            r.trim.isFinite() && r.trim in 0f..4f &&
            r.lanes.distinctBy { it.parameter to it.sendBusId }.size == r.lanes.size && r.lanes.all { it.valid(r.sends.map { s -> s.busId }.toSet()) } &&
            r.detectors.all { d -> d.gain in 0f..4f && byId[d.busId]?.devices?.any { it.slotIndex == d.slot && it.backend == DeviceBackend.BUILTIN_FX && it.pluginId == DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID } == true } &&
            r.detectors.distinctBy { it.busId to it.slot }.size == r.detectors.size && r.sends.all { it.level.isFinite() && it.level in 0f..1f && it.pan.isFinite() && it.pan in -1f..1f } &&
            r.sends.distinctBy { it.busId }.size == r.sends.size && destinations(r).all { it in ids }
        if (tracks.any { !valid(it) } || buses.any { !valid(it.route) }) return null
        val incoming = ids.associateWith { 0 }.toMutableMap()
        for (bus in buses) for (to in destinations(bus.route)) incoming[to] = incoming.getValue(to) + 1
        val ready = ArrayDeque(buses.filter { incoming[it.id] == 0 })
        val order = ArrayList<MixBus>(buses.size)
        while (ready.isNotEmpty()) {
            val bus = ready.removeFirst()
            order += bus
            for (to in destinations(bus.route)) {
                val n = incoming.getValue(to) - 1
                incoming[to] = n
                if (n == 0) ready.addLast(byId.getValue(to))
            }
        }
        return order.takeIf { it.size == buses.size }
    }

    /**
     * GROUP tracks are the legacy way to build a submix. Buses are the single source of truth, so a
     * project that still carries GROUP tracks is converted: each group becomes a GROUP bus, its
     * members output into it, and the group's fader, pan, mute/solo and FX move onto the bus. Projects
     * without group tracks come back untouched, which also makes the conversion idempotent.
     *
     * A member that already had an explicit output keeps it — only members that went straight to the
     * master are re-routed, so no explicit routing decision is silently overwritten.
     */
    fun migrateGroupTracks(project: DawProjectModel): DawProjectModel {
        val groups = project.tracks.filter { it.isGroupTrack }
        if (groups.isEmpty()) return migrateLegacyDeviceLanes(project)
        val usedIds = project.mixBuses.map { it.id }.toMutableSet()
        val busIdByGroupUid = LinkedHashMap<String, String>()
        val newBuses = groups.map { g ->
            val base = g.trackUid.ifBlank { "group_${g.index}" }
            var id = base
            var n = 2
            while (!usedIds.add(id)) { id = "${base}_$n"; n++ }
            busIdByGroupUid[g.trackUid] = id
            MixBus(
                id = id,
                name = g.name,
                kind = MixBusKind.GROUP,
                route = g.mixRoute,
                volume = g.volume,
                pan = g.pan,
                muted = g.muted,
                solo = g.solo,
                devices = g.devices.filter { it.backend == DeviceBackend.BUILTIN_FX }.sortedBy { it.slotIndex },
                colorHex = g.colorHex,
                collapsed = g.groupCollapsed
            )
        }
        val tracks = project.tracks.filterNot { it.isGroupTrack }.map { t ->
            val busId = t.groupId?.let { busIdByGroupUid[it] }
            if (busId == null) {
                t.copy(groupId = null, groupCollapsed = false)
            } else {
                t.copy(
                    groupId = null,
                    groupCollapsed = false,
                    mixRoute = if (t.mixRoute.output == null) t.mixRoute.copy(output = busId) else t.mixRoute
                )
            }
        }.mapIndexed { idx, t -> t.copy(index = idx) }
        return migrateLegacyDeviceLanes(project.copy(tracks = tracks, mixBuses = project.mixBuses + newBuses))
    }

    /**
     * Lanes saved before device identity existed have an empty [DeviceParamLane.deviceKey] and would
     * otherwise attach to whatever device sits in that slot later. Bind them once to the device that
     * occupies the slot at load time (key + parameter name + device name); lanes without a matching
     * device get a non-matching placeholder key so they stay dormant (visible in the offline list).
     */
    fun migrateLegacyDeviceLanes(project: DawProjectModel): DawProjectModel {
        var changed = false
        val tracks = project.tracks.map { t ->
            if (t.mixRoute.deviceLanes.none { it.deviceKey.isEmpty() }) t else {
                changed = true
                t.copy(mixRoute = t.mixRoute.copy(deviceLanes = t.mixRoute.deviceLanes.map { l ->
                    if (l.deviceKey.isNotEmpty()) l else {
                        val dev = t.devices.firstOrNull { it.slotIndex == l.slotIndex }
                        val pm = dev?.parameters?.firstOrNull { it.id == l.paramId }
                            ?: dev?.parameters?.firstOrNull { l.paramName.isNotEmpty() && it.name == l.paramName }
                        if (dev != null && pm != null) {
                            l.copy(deviceKey = "${dev.pluginId}|${dev.packageName}|${dev.sourcePath}", paramName = pm.name, deviceName = dev.displayName)
                        } else {
                            l.copy(deviceKey = "legacy-unbound|${l.slotIndex}|${l.paramId}")
                        }
                    }
                }))
            }
        }
        return if (changed) project.copy(tracks = tracks) else project
    }

    fun withoutTarget(route: MixRoute, id: String) = route.copy(
        output = route.output.takeUnless { it == id }, sends = route.sends.filterNot { it.busId == id }, detectors = route.detectors.filterNot { it.busId == id }, lanes = route.lanes.filterNot { it.sendBusId == id }
    )
}
