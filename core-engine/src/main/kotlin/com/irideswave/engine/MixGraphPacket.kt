package com.irideswave.engine

import com.irideswave.model.*

/** Control thread only. Native indices are ephemeral ordinals of this exact snapshot. */
internal object MixGraphPacket {
    private val effects = listOf(DemoProjectFactory.BUILTIN_FILTER_PLUGIN_ID, DemoProjectFactory.BUILTIN_REVERB_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_DELAY_PLUGIN_ID, DemoProjectFactory.BUILTIN_EQ3_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_COMP_PLUGIN_ID, DemoProjectFactory.BUILTIN_CHORUS_PLUGIN_ID, DemoProjectFactory.BUILTIN_DRIVE_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_PHASER_PLUGIN_ID, DemoProjectFactory.BUILTIN_FLANGER_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_TREMOLO_PLUGIN_ID, DemoProjectFactory.BUILTIN_SHIMMER_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_WIDENER_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_EQ8_PLUGIN_ID, DemoProjectFactory.BUILTIN_AUTOFILTER_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_GATE_PLUGIN_ID, DemoProjectFactory.BUILTIN_LIMITER_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_VINYL_PLUGIN_ID, DemoProjectFactory.BUILTIN_OTT_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_PLATE_REVERB_PLUGIN_ID, DemoProjectFactory.BUILTIN_SPRING_REVERB_PLUGIN_ID,
        DemoProjectFactory.BUILTIN_FDN_REVERB_PLUGIN_ID)

    fun encode(p: DawProjectModel): IntArray {
        if (p.mixBuses.isEmpty() && p.masterInserts.isEmpty() && p.tracks.all { it.mixRoute == MixRoute() }) return intArrayOf()
        val buses = requireNotNull(MixerRouting.orderedBuses(p.mixBuses, p.tracks.map { it.mixRoute })) { "Invalid mixer routes" }
        val ordinal = buses.mapIndexed { i, b -> b.id to i }.toMap()
        val words = ArrayList<Int>()
        fun route(r: MixRoute) {
            words += r.output?.let(ordinal::getValue) ?: -1; words += r.trim.toBits(); words += r.sends.size
            for (s in r.sends) { words += ordinal.getValue(s.busId); words += s.level.toBits(); words += if (s.preFader) 1 else 0; words += s.pan.toBits() }
            words += r.detectors.size
            for (d in r.detectors) {
                val bus = ordinal.getValue(d.busId); words += bus
                words += buses[bus].devices.indexOfFirst { it.slotIndex == d.slot }
                words += d.gain.toBits(); words += if (d.preFader) 1 else 0
            }
            val lanes=r.lanes.filter { it.enabled }; words+=lanes.size
            for(l in lanes){ words+=l.parameter.ordinal; words+=r.sends.indexOfFirst { it.busId==l.sendBusId }; words+=l.points.size
                for(pt in l.points){val bits=pt.beat.toBits();words+=bits.toInt();words+=(bits ushr 32).toInt();words+=pt.value.toBits()}
            }
        }
        fun inserts(chain: List<DeviceModel>) {
            words += chain.size
            for (fx in chain) {
                val type = effects.indexOf(fx.pluginId)
                require(type >= 0 && fx.backend == DeviceBackend.BUILTIN_FX) { "Unsupported mixer insert: ${fx.pluginId}" }
                words += type; words += if (fx.bypassed) 1 else 0; words += fx.parameters.size
                for (param in fx.parameters) { words += param.id; words += param.value.toBits() }
            }
        }
        words += 3; words += p.tracks.size; words += buses.size
        p.tracks.forEach { route(it.mixRoute) }
        for (b in buses) {
            route(b.route); words += b.volume.toBits(); words += b.pan.toBits(); words += if (b.muted) 1 else 0
            words += if (b.solo) 1 else 0; inserts(b.devices)
        }
        inserts(p.masterInserts)
        return words.toIntArray()
    }
}
