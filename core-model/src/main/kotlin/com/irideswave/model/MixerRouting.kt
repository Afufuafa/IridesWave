package com.irideswave.model

/** Destination IDs belong to buses only. null denotes the master, never a track index. */
enum class MixBusKind { GROUP, RETURN }
/** [pan] is a stereo balance applied to the sent copy only (-1 left .. +1 right), never to the main output. */
data class MixSend(val busId: String, val level: Float = 0f, val preFader: Boolean = false, val pan: Float = 0f)
data class DetectorSend(val busId: String, val slot: Int, val gain: Float = 1f, val preFader: Boolean = true)
data class MixRoute(val output: String? = null, val sends: List<MixSend> = emptyList(), val trim: Float = 1f,
                    val detectors: List<DetectorSend> = emptyList(), val lanes: List<MixLane> = emptyList())
data class MixBus(
    val id: String, val name: String, val kind: MixBusKind, val route: MixRoute = MixRoute(),
    val volume: Float = 1f, val pan: Float = 0f, val muted: Boolean = false, val solo: Boolean = false,
    val devices: List<DeviceModel> = emptyList()
)

object MixerRouting {
    /** Runs on the control thread. Even disabled/zero-gain sends participate in cycle detection. */
    fun orderedBuses(buses: List<MixBus>, tracks: List<MixRoute>): List<MixBus>? {
        val ids = buses.map { it.id }.toSet()
        if (ids.size != buses.size || ids.any { it.isBlank() }) return null
        val byId = buses.associateBy { it.id }
        fun destinations(r: MixRoute) = listOfNotNull(r.output) + r.sends.map { it.busId } + r.detectors.map { it.busId }
        fun valid(r: MixRoute) = r.trim.isFinite() && r.trim in 0f..4f &&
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

    fun withoutTarget(route: MixRoute, id: String) = route.copy(
        output = route.output.takeUnless { it == id }, sends = route.sends.filterNot { it.busId == id }, detectors = route.detectors.filterNot { it.busId == id }, lanes = route.lanes.filterNot { it.sendBusId == id }
    )
}
