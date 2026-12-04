package com.irideswave.model

import kotlin.math.floor
import kotlin.math.round

/**
 * Musical quantization grids including triplets for MIDI Note Quantizer (T8).
 */
enum class QuantizeGrid(val beats: Double, val label: String) {
    QUARTER_1_4(1.0, "1/4"),
    EIGHTH_1_8(0.5, "1/8"),
    EIGHTH_TRIPLET_1_8T(1.0 / 3.0, "1/8T"),
    SIXTEENTH_1_16(0.25, "1/16"),
    SIXTEENTH_TRIPLET_1_16T(1.0 / 6.0, "1/16T"),
    THIRTY_SECOND_1_32(0.125, "1/32")
}

data class QuantizeOptions(
    val grid: QuantizeGrid = QuantizeGrid.SIXTEENTH_1_16,
    val strength: Float = 1.0f,        // 0.0..1.0 (0% = untouched, 100% = hard snap)
    val swing: Float = 0.0f,           // 0.0..0.75 (0% = straight, 50%..75% = delayed offbeats)
    val quantizeDuration: Boolean = false,
    val selectedOnly: Boolean = false
)

/**
 * Pure-Kotlin non-destructive MIDI note quantizer supporting:
 *  - Straight & triplet grids (1/4 .. 1/32, 1/8T, 1/16T)
 *  - Quantize strength interpolation (0%..100%)
 *  - Musical swing on odd grid subdivisions (0%..75%)
 *  - Start-only or Start + Duration quantization
 *  - Scoped to selected note IDs or all notes in the clip
 */
object MidiNoteQuantizer {

    private const val MIN_NOTE_DURATION_BEATS = 0.0625

    fun quantize(
        notes: List<MidiNoteModel>,
        options: QuantizeOptions,
        selectedNoteIds: Set<Long> = emptySet(),
        clipLengthBeats: Double? = null
    ): List<MidiNoteModel> {
        if (notes.isEmpty()) return notes
        val grid = options.grid.beats.coerceAtLeast(MIN_NOTE_DURATION_BEATS)
        val strength = options.strength.coerceIn(0f, 1f).toDouble()
        if (strength <= 1e-6) return notes

        val swing = options.swing.coerceIn(0f, 0.75f).toDouble()
        val applyToSelectedOnly = options.selectedOnly && selectedNoteIds.isNotEmpty()
        val maxEnd = clipLengthBeats?.coerceAtLeast(MIN_NOTE_DURATION_BEATS)

        return notes.map { note ->
            if (applyToSelectedOnly && note.id !in selectedNoteIds) {
                return@map note
            }

            val rawStepIndex = round(note.startBeat / grid).toLong().coerceAtLeast(0L)
            val isOddSubdivision = (rawStepIndex and 1L) == 1L
            // Swing shifts odd subdivisions forward within the 2-grid pair:
            // swing = 0.0 -> 0.0 offset (straight 50/50)
            // swing = 0.5 -> +0.333 * grid (classic triplet shuffle)
            // swing = 0.75 -> +0.5 * grid (hard dotted feel)
            val swingOffsetBeats = if (isOddSubdivision && swing > 1e-6) {
                grid * (swing * (2.0 / 3.0))
            } else {
                0.0
            }
            val targetStart = (rawStepIndex.toDouble() * grid + swingOffsetBeats).coerceAtLeast(0.0)
            var newStart = (note.startBeat + (targetStart - note.startBeat) * strength).coerceAtLeast(0.0)

            var newDuration = note.durationBeats
            if (options.quantizeDuration) {
                val rawDurSteps = round(note.durationBeats / grid).toLong().coerceAtLeast(1L)
                val targetDur = (rawDurSteps.toDouble() * grid).coerceAtLeast(MIN_NOTE_DURATION_BEATS)
                newDuration = (note.durationBeats + (targetDur - note.durationBeats) * strength)
                    .coerceAtLeast(MIN_NOTE_DURATION_BEATS)
            }

            if (maxEnd != null) {
                newStart = newStart.coerceIn(0.0, (maxEnd - MIN_NOTE_DURATION_BEATS).coerceAtLeast(0.0))
                newDuration = newDuration.coerceAtMost((maxEnd - newStart).coerceAtLeast(MIN_NOTE_DURATION_BEATS))
                    .coerceAtLeast(MIN_NOTE_DURATION_BEATS)
            }

            // Clean micro floating-point noise (1e-6 beat precision)
            val cleanStart = floor(newStart * 1_000_000.0 + 0.5) / 1_000_000.0
            val cleanDur = (floor(newDuration * 1_000_000.0 + 0.5) / 1_000_000.0)
                .coerceAtLeast(MIN_NOTE_DURATION_BEATS)

            note.copy(
                startBeat = cleanStart,
                durationBeats = cleanDur
            )
        }
    }
}
