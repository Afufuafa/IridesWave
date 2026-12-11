package com.irideswave.model

/** Beat positions are absolute song beats. Before the first point the manual value wins. */
enum class MixParameter { FADER, PAN, SEND }
data class MixPoint(val beat: Double, val value: Float)
data class MixLane(val parameter: MixParameter, val sendBusId: String? = null, val points: List<MixPoint> = emptyList(), val enabled: Boolean = true) {
    fun valid(sendIds: Set<String>): Boolean {
        if (parameter == MixParameter.SEND && sendBusId !in sendIds || parameter != MixParameter.SEND && sendBusId != null) return false
        var previous = -1.0
        val range = when(parameter) { MixParameter.FADER -> 0f..1.5f; MixParameter.PAN -> -1f..1f; MixParameter.SEND -> 0f..1f }
        return points.size <= 65536 && points.all { p ->
            (p.beat.isFinite() && p.beat >= 0 && p.beat > previous && p.value in range).also { previous = p.beat }
        }
    }
    fun read(beat: Double, manual: Float): Float {
        if (!enabled || points.isEmpty() || !beat.isFinite() || beat < points.first().beat) return manual
        val index=points.binarySearchBy(beat) { it.beat }; if(index>=0)return points[index].value
        val next=-index-1; val a=points[next-1]; val b=points.getOrNull(next) ?: return a.value
        return (a.value+(b.value-a.value)*((beat-a.beat)/(b.beat-a.beat))).toFloat()
    }
    /** One completed Touch gesture yields one immutable lane edit. Preserve data outside the
     * touched interval and ramp back to the old envelope (or manual value) at returnBeat. */
    fun touch(samples: List<MixPoint>, returnBeat: Double, manual: Float): MixLane {
        require(samples.isNotEmpty() && samples.zipWithNext().all { (a,b)->a.beat < b.beat } && returnBeat.isFinite() && returnBeat>samples.last().beat)
        val start=samples.first().beat
        // Guard the left side so a touch does not rewrite the slope from the previous point.
        val before=Math.nextDown(start)
        val left=points.filter { it.beat < before }.toMutableList()
        if(before>=0.0) left.add(MixPoint(before,read(before,manual)))
        val updated=copy(enabled=true,points=left + samples + MixPoint(returnBeat,read(returnBeat,manual)) + points.filter { it.beat>returnBeat })
        require(updated.valid(setOfNotNull(sendBusId))); return updated
    }
}
