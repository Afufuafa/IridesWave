package com.irideswave.model

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

/**
 * Thread-safe pure Kotlin real-time MIDI Clip Recorder.
 * Synchronized across UI Compose touch piano, hardware MIDI Binder threads, and 60Hz preview polling.
 */
class MidiRecorder {

    private data class HeldNote(
        val id: Long,
        val pitch: Int,
        val startBeatAbs: Double,
        val velocity: Float
    )

    @Volatile
    var isRecording: Boolean = false
        private set

    private var trackIndex: Int = 0
    private var recordStartBeat: Double = 0.0
    private var latestBeat: Double = 0.0
    private var quantizeStepBeats: Double = 0.0
    private var nextId: Long = 100_000L

    private val heldNotes = mutableMapOf<Int, HeldNote>()
    private val finishedNotes = mutableListOf<MidiNoteModel>()

    @Synchronized
    fun start(
        trackIndex: Int,
        startBeat: Double,
        quantizeBeats: Double = 0.0
    ) {
        this.trackIndex = trackIndex
        this.recordStartBeat = startBeat.coerceAtLeast(0.0)
        this.latestBeat = this.recordStartBeat
        this.quantizeStepBeats = quantizeBeats.coerceAtLeast(0.0)
        this.heldNotes.clear()
        this.finishedNotes.clear()
        this.isRecording = true
    }

    @Synchronized
    fun onNoteOn(pitch: Int, velocity: Float, currentBeat: Double) {
        if (!isRecording) return
        val p = pitch.coerceIn(0, 127)
        val beat = currentBeat.coerceAtLeast(recordStartBeat)
        latestBeat = max(latestBeat, beat)

        heldNotes.remove(p)?.let { prev ->
            closeHeldNote(prev, beat)
        }
        heldNotes[p] = HeldNote(
            id = nextId++,
            pitch = p,
            startBeatAbs = beat,
            velocity = velocity.coerceIn(0.05f, 1.0f)
        )
    }

    @Synchronized
    fun onNoteOff(pitch: Int, currentBeat: Double) {
        if (!isRecording) return
        val p = pitch.coerceIn(0, 127)
        val beat = currentBeat.coerceAtLeast(recordStartBeat)
        latestBeat = max(latestBeat, beat)
        heldNotes.remove(p)?.let { held ->
            closeHeldNote(held, beat)
        }
    }

    @Synchronized
    fun updatePlayhead(currentBeat: Double): ActiveRecordingPreview? {
        if (!isRecording) return null
        if (currentBeat >= recordStartBeat) {
            latestBeat = max(latestBeat, currentBeat)
        }
        val clipOrigin = floor(recordStartBeat / 4.0) * 4.0
        val previewNotes = ArrayList<MidiNoteModel>(finishedNotes.size + heldNotes.size)
        var maxEndRel = 4.0
        for (n in finishedNotes) {
            val relStart = (n.startBeat - clipOrigin).coerceAtLeast(0.0)
            val dur = n.durationBeats.coerceAtLeast(0.0625)
            maxEndRel = max(maxEndRel, relStart + dur)
            previewNotes.add(n.copy(startBeat = relStart, durationBeats = dur))
        }
        for (h in heldNotes.values) {
            val relStart = (h.startBeatAbs - clipOrigin).coerceAtLeast(0.0)
            val dur = (latestBeat - h.startBeatAbs).coerceAtLeast(0.125)
            maxEndRel = max(maxEndRel, relStart + dur)
            previewNotes.add(
                MidiNoteModel(
                    id = h.id,
                    pitch = h.pitch,
                    startBeat = relStart,
                    durationBeats = dur,
                    velocity = h.velocity
                )
            )
        }
        val endBeat = max(max(clipOrigin + 4.0, latestBeat + 0.25), clipOrigin + maxEndRel)
        return ActiveRecordingPreview(
            trackIndex = trackIndex,
            startBeat = clipOrigin,
            currentEndBeat = endBeat,
            notes = previewNotes
        )
    }

    @Synchronized
    fun stopAndFinalize(
        endBeat: Double,
        clipId: String,
        clipName: String,
        colorHex: Long
    ): MidiClipModel? {
        if (!isRecording) return null
        val finalBeat = max(latestBeat, endBeat.coerceAtLeast(recordStartBeat))

        heldNotes.values.toList().forEach { held ->
            closeHeldNote(held, finalBeat)
        }
        heldNotes.clear()
        isRecording = false

        if (finishedNotes.isEmpty()) return null

        val clipStartBarBeat = floor(recordStartBeat / 4.0) * 4.0
        val maxNoteEndAbs = finishedNotes.maxOf { it.startBeat + it.durationBeats }
        val rawLength = max(finalBeat, maxNoteEndAbs) - clipStartBarBeat
        val alignedBars = ceil(rawLength / 4.0).toInt().coerceAtLeast(1)
        val clipLengthBeats = alignedBars * 4.0

        val relativeNotes = finishedNotes.map { n ->
            val relStart = (n.startBeat - clipStartBarBeat).coerceIn(0.0, (clipLengthBeats - 0.0625).coerceAtLeast(0.0))
            val clampedDur = n.durationBeats.coerceIn(0.0625, (clipLengthBeats - relStart).coerceAtLeast(0.0625))
            n.copy(startBeat = relStart, durationBeats = clampedDur)
        }.sortedBy { it.startBeat }

        finishedNotes.clear()
        return MidiClipModel(
            id = clipId,
            name = clipName,
            colorHex = colorHex,
            startBeat = clipStartBarBeat,
            lengthBeats = clipLengthBeats,
            loopLengthBeats = clipLengthBeats,
            looping = true,
            notes = relativeNotes
        )
    }

    @Synchronized
    fun cancel() {
        isRecording = false
        heldNotes.clear()
        finishedNotes.clear()
    }

    private fun closeHeldNote(held: HeldNote, endBeatAbs: Double) {
        val startB = if (quantizeStepBeats > 0.0) {
            round(held.startBeatAbs / quantizeStepBeats) * quantizeStepBeats
        } else {
            held.startBeatAbs
        }.coerceAtLeast(0.0)

        val rawDur = (endBeatAbs - held.startBeatAbs).coerceAtLeast(0.0625)
        val dur = if (quantizeStepBeats > 0.0) {
            (round(rawDur / quantizeStepBeats) * quantizeStepBeats).coerceAtLeast(quantizeStepBeats)
        } else {
            rawDur
        }

        finishedNotes.add(
            MidiNoteModel(
                id = held.id,
                pitch = held.pitch,
                startBeat = startB,
                durationBeats = dur,
                velocity = held.velocity
            )
        )
    }
}
