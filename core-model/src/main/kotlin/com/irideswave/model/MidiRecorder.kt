package com.irideswave.model

import kotlin.math.abs
import kotlin.math.ceil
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
        val velocity: Float,
        val pressedUptimeMs: Long
    )

    @Volatile
    var isRecording: Boolean = false
        private set

    private var trackIndex: Int = 0
    private var recordStartBeat: Double = 0.0
    private var latestBeat: Double = 0.0
    private var quantizeStepBeats: Double = 0.0
    private var beatsPerBar: Double = 4.0
    private var nextId: Long = 100_000L

    private val heldNotes = mutableMapOf<Int, HeldNote>()
    private val finishedNotes = mutableListOf<MidiNoteModel>()

    @Synchronized
    fun start(
        trackIndex: Int,
        startBeat: Double,
        quantizeBeats: Double = 0.0,
        beatsPerBar: Double = 4.0
    ) {
        this.trackIndex = trackIndex
        this.recordStartBeat = startBeat.coerceAtLeast(0.0)
        this.latestBeat = this.recordStartBeat
        this.quantizeStepBeats = quantizeBeats.coerceAtLeast(0.0)
        this.beatsPerBar = beatsPerBar.coerceIn(1.0, 16.0)
        this.heldNotes.clear()
        this.finishedNotes.clear()
        this.isRecording = true
    }

    @Synchronized
    fun onNoteOn(
        pitch: Int,
        velocity: Float,
        currentBeat: Double,
        nowMs: Long = System.nanoTime() / 1_000_000L
    ) {
        if (!isRecording) return
        val p = pitch.coerceIn(0, 127)
        val beat = if (currentBeat < recordStartBeat) {
            latestBeat.coerceAtLeast(recordStartBeat)
        } else {
            currentBeat
        }
        latestBeat = max(latestBeat, beat)
        val clampedVel = velocity.coerceIn(0.05f, 1.0f)

        val prev = heldNotes[p]
        if (prev != null) {
            if ((beat - prev.startBeatAbs) < 0.04 || (nowMs - prev.pressedUptimeMs) < 35L) {
                if (clampedVel > prev.velocity) {
                    heldNotes[p] = prev.copy(velocity = clampedVel)
                }
                return
            }
            heldNotes.remove(p)
            closeHeldNote(prev, max(beat, prev.startBeatAbs))
        }
        heldNotes[p] = HeldNote(
            id = nextId++,
            pitch = p,
            startBeatAbs = beat,
            velocity = clampedVel,
            pressedUptimeMs = nowMs
        )
    }

    @Synchronized
    fun onNoteOff(pitch: Int, currentBeat: Double) {
        if (!isRecording) return
        val p = pitch.coerceIn(0, 127)
        val beat = if (currentBeat < recordStartBeat) {
            latestBeat.coerceAtLeast(recordStartBeat)
        } else {
            currentBeat
        }
        latestBeat = max(latestBeat, beat)
        heldNotes.remove(p)?.let { held ->
            closeHeldNote(held, max(beat, held.startBeatAbs))
        }
    }

    @Synchronized
    fun updatePlayhead(currentBeat: Double): ActiveRecordingPreview? {
        if (!isRecording) return null
        if (currentBeat >= recordStartBeat) {
            latestBeat = max(latestBeat, currentBeat)
        }
        // Exact record-start position (NOT the bar line): the preview clip must begin exactly
        // where recording was armed so the very first played note keeps its true timing offset.
        val clipOrigin = recordStartBeat
        val previewNotes = ArrayList<MidiNoteModel>(finishedNotes.size + heldNotes.size)
        var maxEndRel = 0.0
        for (n in finishedNotes) {
            val relStart = (n.startBeat - clipOrigin).coerceAtLeast(0.0)
            val dur = n.durationBeats.coerceAtLeast(0.0625)
            maxEndRel = max(maxEndRel, relStart + dur)
            previewNotes.add(n.copy(startBeat = relStart, durationBeats = dur))
        }
        for (h in heldNotes.values) {
            val relStart = (h.startBeatAbs - clipOrigin).coerceAtLeast(0.0)
            val dur = (latestBeat - h.startBeatAbs).coerceAtLeast(0.0625)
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
        // The preview clip's RIGHT EDGE must never run past the live playhead: clamp the end to
        // the current transport beat (plus the longest currently-sounding note, if any), instead of
        // padding it to a whole bar / +0.25 beat which made the clip visibly overshoot.
        val soundingEnd = clipOrigin + maxEndRel
        val endBeat = max(max(clipOrigin, latestBeat), soundingEnd)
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
            closeHeldNote(held, max(finalBeat, held.startBeatAbs))
        }
        heldNotes.clear()
        isRecording = false

        if (finishedNotes.isEmpty()) return null

        // The recorded clip must begin at the EXACT armed record position (not the bar line), so the
        // first played note keeps its true timing offset and the clip right edge never overshoots.
        val clipStartBeat = recordStartBeat.coerceAtLeast(0.0)
        val maxNoteEndAbs = finishedNotes.maxOf { it.startBeat + it.durationBeats }
        val rawLength = (max(finalBeat, maxNoteEndAbs) - clipStartBeat).coerceAtLeast(0.0625)
        val alignedBars = ceil(rawLength / beatsPerBar).toInt().coerceAtLeast(1)
        // Loop length stays bar-aligned for convenient looping, but the visible clip length is exact.
        val clipLoopBeats = alignedBars * beatsPerBar
        val clipLengthBeats = rawLength

        val relativeNotes = finishedNotes.map { n ->
            val relStart = (n.startBeat - clipStartBeat).coerceIn(0.0, (clipLengthBeats - 0.0625).coerceAtLeast(0.0))
            val clampedDur = n.durationBeats.coerceIn(0.0625, (clipLengthBeats - relStart).coerceAtLeast(0.0625))
            n.copy(startBeat = relStart, durationBeats = clampedDur)
        }.sortedBy { it.startBeat }

        val dedupedNotes = relativeNotes.filterIndexed { idx, candidate ->
            if (candidate.durationBeats > 0.075) {
                true
            } else {
                val shadowedByLonger = relativeNotes.indices.any { otherIdx ->
                    if (otherIdx == idx) return@any false
                    val other = relativeNotes[otherIdx]
                    other.pitch == candidate.pitch &&
                        other.durationBeats > 0.075 &&
                        abs(other.startBeat - candidate.startBeat) < 0.04
                }
                !shadowedByLonger
            }
        }

        finishedNotes.clear()
        return MidiClipModel(
            id = clipId,
            name = clipName,
            colorHex = colorHex,
            startBeat = clipStartBeat,
            lengthBeats = clipLengthBeats,
            loopLengthBeats = clipLoopBeats,
            looping = true,
            notes = dedupedNotes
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

        val safeEndBeatAbs = max(endBeatAbs, held.startBeatAbs)
        val rawDur = (safeEndBeatAbs - held.startBeatAbs).coerceAtLeast(0.0625)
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
