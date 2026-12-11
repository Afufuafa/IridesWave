package com.irideswave.engine

/** Each target renders the complete upstream graph. Bus is post-fader, pre-destination. */
sealed class MixExportTarget {
    object Master: MixExportTarget()
    object ReturnA: MixExportTarget()
    object ReturnB: MixExportTarget()
    data class Bus(val id:String): MixExportTarget()
}

data class MixExportOptions(val target:MixExportTarget=MixExportTarget.Master, val sampleRate:Int=48000,
    val bitDepth:Int=24, val tailSeconds:Double=2.0, val maxBeats:Double=2400.0) {
    init {require(sampleRate in 22050..96000 && bitDepth in listOf(16,24,32) && tailSeconds in 0.0..30.0 && maxBeats in 1.0..2400.0)}
}
