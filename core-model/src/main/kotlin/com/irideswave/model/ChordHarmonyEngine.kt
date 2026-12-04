package com.irideswave.model

/**
 * 100% Original Pure-Kotlin Music Theory Engine for Real-Time Chord Recognition
 * and Functional Harmonic Progression Prediction.
 */
enum class ChordQuality(val suffix: String, val intervals: Set<Int>, val priority: Int) {
    MAJOR("", setOf(0, 4, 7), 100),
    MINOR("m", setOf(0, 3, 7), 99),
    DOM7("7", setOf(0, 4, 7, 10), 96),
    MAJ7("maj7", setOf(0, 4, 7, 11), 95),
    MIN7("m7", setOf(0, 3, 7, 10), 95),
    DIM("dim", setOf(0, 3, 6), 92),
    AUG("aug", setOf(0, 4, 8), 91),
    SUS4("sus4", setOf(0, 5, 7), 90),
    SUS2("sus2", setOf(0, 2, 7), 89),
    MIN7B5("m7b5", setOf(0, 3, 6, 10), 88),
    DIM7("dim7", setOf(0, 3, 6, 9), 87),
    ADD9("add9", setOf(0, 2, 4, 7), 86),
    MADD9("m(add9)", setOf(0, 2, 3, 7), 85),
    MAJ6("6", setOf(0, 4, 7, 9), 84),
    MIN6("m6", setOf(0, 3, 7, 9), 83),
    MAJ9("maj9", setOf(0, 2, 4, 7, 11), 82),
    MIN9("m9", setOf(0, 2, 3, 7, 10), 82),
    DOM9("9", setOf(0, 2, 4, 7, 10), 82),
    POWER5("5", setOf(0, 7), 70)
}

data class DetectedChord(
    val rootPc: Int,          // 0..11 (C..B)
    val quality: ChordQuality,
    val bassPc: Int,          // 0..11 lowest sounding note pitch class
    val symbol: String,       // e.g. "Am7", "Fmaj7/C"
    val romanNumeral: String?,
    val pitchClasses: Set<Int>
)

data class ChordSuggestion(
    val rootPc: Int,
    val quality: ChordQuality,
    val symbol: String,
    val romanNumeral: String,
    val pitchClasses: Set<Int>,
    val confidence: Float
) {
    /** Builds a clean mid-register voicing around octave 4 (MIDI 55..76) for audition/insertion. */
    fun midiVoicing(baseOctaveMidi: Int = 60): List<Int> {
        val rootMidi = baseOctaveMidi + rootPc
        val sortedIntervals = quality.intervals.sorted()
        return sortedIntervals.map { semi ->
            val raw = rootMidi + semi
            if (raw > 79) raw - 12 else raw
        }.distinct().sorted()
    }
}

object ChordHarmonyEngine {

    val NOTE_NAMES_SHARP = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    private val MAJOR_DIATONIC = listOf(
        Triple(0, ChordQuality.MAJOR, "I"),
        Triple(2, ChordQuality.MINOR, "ii"),
        Triple(4, ChordQuality.MINOR, "iii"),
        Triple(5, ChordQuality.MAJOR, "IV"),
        Triple(7, ChordQuality.MAJOR, "V"),
        Triple(9, ChordQuality.MINOR, "vi"),
        Triple(11, ChordQuality.DIM, "vii°")
    )

    private val MINOR_DIATONIC = listOf(
        Triple(0, ChordQuality.MINOR, "i"),
        Triple(2, ChordQuality.DIM, "ii°"),
        Triple(3, ChordQuality.MAJOR, "III"),
        Triple(5, ChordQuality.MINOR, "iv"),
        Triple(7, ChordQuality.MINOR, "v"),
        Triple(8, ChordQuality.MAJOR, "VI"),
        Triple(10, ChordQuality.MAJOR, "VII")
    )

    /**
     * Identifies the most musically plausible chord from any collection of MIDI pitches (0..127).
     * Requires at least 2 distinct pitch classes (or 2+ notes). Returns null for silence or single note.
     */
    fun detectChord(
        pitches: Collection<Int>,
        scaleEnabled: Boolean = false,
        scaleRoot: Int = 0,
        scaleType: ScaleType = ScaleType.MAJOR
    ): DetectedChord? {
        if (pitches.isEmpty()) return null
        val sorted = pitches.map { it.coerceIn(0, 127) }.sorted()
        val bassPc = sorted.first() % 12
        val pcs = sorted.map { it % 12 }.toSet()
        if (pcs.size < 2) return null

        var bestScore = Int.MIN_VALUE
        var bestRoot = bassPc
        var bestQuality = ChordQuality.MAJOR

        for (candidateRoot in pcs) {
            val relIntervals = pcs.map { (it - candidateRoot + 12) % 12 }.toSet()
            for (q in ChordQuality.entries) {
                if (pcs.size == 2 && q != ChordQuality.POWER5) {
                    // Allow clear 3rd dyads (e.g., C+E -> C, C+Eb -> Cm)
                    if (relIntervals != setOf(0, 4) && relIntervals != setOf(0, 3)) continue
                    if (relIntervals == setOf(0, 4) && q != ChordQuality.MAJOR) continue
                    if (relIntervals == setOf(0, 3) && q != ChordQuality.MINOR) continue
                }
                val matched = relIntervals.intersect(q.intervals).size
                val missing = q.intervals.size - matched
                val extra = relIntervals.size - matched

                // For 3+ note chords, reject templates missing more than 1 tone (except omitted 5th in 7th/9th chords)
                if (pcs.size >= 3) {
                    if (missing > 1) continue
                    if (missing == 1 && !q.intervals.contains(7)) continue
                    if (missing == 1 && relIntervals.contains(7)) continue // missing tone must be the 5th!
                    if (extra > 1) continue
                }

                var score = matched * 32 - missing * 22 - extra * 26 + (q.priority / 4)
                if (candidateRoot == bassPc) score += 16 // Root-position strongly preferred over inversion
                if (relIntervals == q.intervals) score += 28 // Exact match bonus
                if (scaleEnabled && scaleType.containsPitch(candidateRoot, scaleRoot)) score += 6

                if (score > bestScore) {
                    bestScore = score
                    bestRoot = candidateRoot
                    bestQuality = q
                }
            }
        }

        if (bestScore < 20) return null

        val rootName = NOTE_NAMES_SHARP[bestRoot]
        val slash = if (bassPc != bestRoot && pcs.size >= 3) "/${NOTE_NAMES_SHARP[bassPc]}" else ""
        val symbol = "$rootName${bestQuality.suffix}$slash"
        val roman = if (scaleEnabled) computeRomanNumeral(bestRoot, bestQuality, scaleRoot, scaleType) else null
        val chordPcs = bestQuality.intervals.map { (bestRoot + it) % 12 }.toSet()

        return DetectedChord(
            rootPc = bestRoot,
            quality = bestQuality,
            bassPc = bassPc,
            symbol = symbol,
            romanNumeral = roman,
            pitchClasses = chordPcs
        )
    }

    /**
     * Predicts 4 musically strong next chords given the current detected chord (or silence)
     * and the active key/scale context. Uses functional harmony transition tables (Pop, Jazz, Classical).
     */
    fun predictNextChords(
        currentChord: DetectedChord?,
        scaleEnabled: Boolean,
        scaleRoot: Int,
        scaleType: ScaleType
    ): List<ChordSuggestion> {
        val effectiveIsMinor = when {
            scaleEnabled -> scaleType.isMinorFlavor
            currentChord != null -> currentChord.quality in setOf(ChordQuality.MINOR, ChordQuality.MIN7, ChordQuality.MIN9, ChordQuality.MADD9, ChordQuality.MIN6)
            else -> false
        }
        val keyRoot = when {
            scaleEnabled -> ((scaleRoot % 12) + 12) % 12
            currentChord != null -> currentChord.rootPc
            else -> 0
        }
        val diatonic = if (effectiveIsMinor) MINOR_DIATONIC else MAJOR_DIATONIC

        // Determine current degree index 0..6 within key
        val curDegreeIdx = if (currentChord == null) {
            -1
        } else {
            val relRoot = (currentChord.rootPc - keyRoot + 12) % 12
            diatonic.indexOfFirst { it.first == relRoot }
        }

        // Functional progression transition candidates (target degree indices in priority order)
        val targetDegrees: List<Int> = if (!effectiveIsMinor) {
            when (curDegreeIdx) {
                0 -> listOf(4, 5, 3, 1) // I -> V, vi, IV, ii
                1 -> listOf(4, 3, 0, 5) // ii -> V, IV, I, vi
                2 -> listOf(5, 3, 1, 4) // iii -> vi, IV, ii, V
                3 -> listOf(4, 0, 1, 5) // IV -> V, I, ii, vi
                4 -> listOf(0, 5, 3, 1) // V -> I, vi, IV, ii
                5 -> listOf(3, 1, 4, 0) // vi -> IV, ii, V, I
                6 -> listOf(0, 5, 2, 4) // vii° -> I, vi, iii, V
                else -> listOf(0, 3, 4, 5) // Start / Out-of-key -> I, IV, V, vi
            }
        } else {
            when (curDegreeIdx) {
                0 -> listOf(5, 6, 3, 4) // i -> VI, VII, iv, v/V
                1 -> listOf(4, 6, 0, 5) // ii° -> V, VII, i, VI
                2 -> listOf(5, 3, 6, 4) // III -> VI, iv, VII, V
                3 -> listOf(4, 6, 0, 5) // iv -> V, VII, i, VI
                4 -> listOf(0, 5, 3, 6) // v/V -> i, VI, iv, VII
                5 -> listOf(6, 3, 2, 4) // VI -> VII, iv, III, V
                6 -> listOf(0, 2, 5, 3) // VII -> i, III, VI, iv
                else -> listOf(0, 5, 6, 3) // Start -> i, VI, VII, iv
            }
        }

        val useRich7ths = currentChord?.quality in setOf(
            ChordQuality.MAJ7, ChordQuality.MIN7, ChordQuality.DOM7,
            ChordQuality.MAJ9, ChordQuality.MIN9, ChordQuality.DOM9
        )

        return targetDegrees.mapIndexed { rank, degIdx ->
            val (semi, baseQ, roman) = diatonic[degIdx]
            val q = when {
                effectiveIsMinor && degIdx == 4 -> if (useRich7ths) ChordQuality.DOM7 else ChordQuality.MAJOR // Harmonic minor V(7) resolution!
                useRich7ths && degIdx == 4 -> ChordQuality.DOM7
                useRich7ths && baseQ == ChordQuality.MAJOR -> ChordQuality.MAJ7
                useRich7ths && baseQ == ChordQuality.MINOR -> ChordQuality.MIN7
                else -> baseQ
            }
            val chordRoot = (keyRoot + semi) % 12
            val finalRoman = if (effectiveIsMinor && degIdx == 4) "V" else roman
            val pcs = q.intervals.map { (chordRoot + it) % 12 }.toSet()
            ChordSuggestion(
                rootPc = chordRoot,
                quality = q,
                symbol = "${NOTE_NAMES_SHARP[chordRoot]}${q.suffix}",
                romanNumeral = finalRoman,
                pitchClasses = pcs,
                confidence = (0.95f - rank * 0.14f).coerceIn(0.4f, 0.98f)
            )
        }
    }

    /**
     * Collects all pitches actively sounding inside a clip at the given song playhead beat
     * (accounting for clip start, length, and loop wrapping).
     */
    fun activePitchesInClipAtBeat(clip: MidiClipModel, songBeat: Double): List<Int> {
        if (clip.isAudioClip || clip.notes.isEmpty()) return emptyList()
        if (songBeat < clip.startBeat - 1e-6 || songBeat >= clip.endBeat - 1e-6) return emptyList()
        val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
        val relBeat = songBeat - clip.startBeat
        val localBeat = if (clip.looping) relBeat % loopLen else relBeat
        return clip.notes.mapNotNull { n ->
            if (localBeat >= n.startBeat - 1e-4 && localBeat < n.startBeat + n.durationBeats - 1e-4) {
                n.pitch
            } else null
        }
    }

    private fun computeRomanNumeral(rootPc: Int, quality: ChordQuality, scaleRoot: Int, scaleType: ScaleType): String? {
        val rel = (rootPc - ((scaleRoot % 12) + 12) % 12 + 12) % 12
        val isMinorScale = scaleType.isMinorFlavor
        val table = if (isMinorScale) MINOR_DIATONIC else MAJOR_DIATONIC
        table.firstOrNull { it.first == rel }?.let { return it.third }
        // Chromatic / borrowed numeral fallback
        val base = when (rel) {
            0 -> "I"; 1 -> "bII"; 2 -> "II"; 3 -> "bIII"; 4 -> "III"; 5 -> "IV"
            6 -> "#IV"; 7 -> "V"; 8 -> "bVI"; 9 -> "VI"; 10 -> "bVII"; else -> "VII"
        }
        val isMin = quality in setOf(ChordQuality.MINOR, ChordQuality.MIN7, ChordQuality.MIN9, ChordQuality.DIM, ChordQuality.DIM7, ChordQuality.MIN7B5)
        return if (isMin) base.lowercase() else base
    }
}
