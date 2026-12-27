package com.irideswave.model

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Pure Kotlin Arrangement & Snapping Domain Operations:
 *  - Magnetic Grid Snapping with user-adjustable sensitivity + Free continuous sliding
 *  - Mutually Exclusive (Non-Overlapping) Clip Placement with automatic trim/split/replace
 *  - Multi-Clip Merge / Consolidate
 *  - Track Reordering with index normalization
 */
object ClipArrangementOps {

    private const val EPS = 1e-4

    /**
     * Computes snapped beat position honoring snap toggle, grid step, and magnetic sensitivity.
     * - If snapEnabled == false or gridBeats <= 0.0 -> pure continuous free slide.
     * - If sensitivity >= 0.96 -> strict grid quantization.
     * - Otherwise -> pulls to nearest grid line when within (sensitivity * 0.5 * gridBeats),
     *   allowing free sliding between magnetic zones.
     */
    fun magneticSnap(
        rawBeat: Double,
        gridBeats: Double,
        snapEnabled: Boolean,
        sensitivity: Float,
        minBeat: Double = 0.0
    ): Double {
        val clampedRaw = rawBeat.coerceAtLeast(minBeat)
        if (!snapEnabled || gridBeats <= EPS) return clampedRaw
        val sens = sensitivity.coerceIn(0.05f, 1.0f)
        val nearest = round(clampedRaw / gridBeats) * gridBeats
        if (sens >= 0.96f) return nearest.coerceAtLeast(minBeat)
        val pullRadius = (gridBeats * 0.5) * sens.toDouble()
        return if (abs(clampedRaw - nearest) <= pullRadius) {
            nearest.coerceAtLeast(minBeat)
        } else {
            clampedRaw
        }
    }

    /**
     * Places `incoming` clips onto a track containing `existing` clips while guaranteeing
     * ZERO overlap (mutually exclusive clips).
     * Any existing clip overlapped by an incoming clip is trimmed, split, or removed cleanly.
     */
    fun resolveNonOverlapping(
        existing: List<MidiClipModel>,
        incoming: List<MidiClipModel>
    ): List<MidiClipModel> {
        if (incoming.isEmpty()) return existing.sortedBy { it.startBeat }

        val incomingIds = incoming.map { it.id }.toSet()
        // First sanitize incoming clips among themselves (later incoming clip wins)
        val cleanIncoming = mutableListOf<MidiClipModel>()
        for (inc in incoming) {
            val trimmedPrior = subtractIntervalFromClips(cleanIncoming, inc.startBeat, inc.endBeat)
            cleanIncoming.clear()
            cleanIncoming.addAll(trimmedPrior)
            cleanIncoming.add(inc)
        }

        // Subtract all incoming clip intervals from existing (excluding incoming IDs themselves)
        var survivors = existing.filterNot { it.id in incomingIds }
        for (inc in cleanIncoming) {
            survivors = subtractIntervalFromClips(survivors, inc.startBeat, inc.endBeat)
        }

        return (survivors + cleanIncoming).sortedBy { it.startBeat }
    }

    private fun subtractIntervalFromClips(
        clips: List<MidiClipModel>,
        cutStart: Double,
        cutEnd: Double
    ): List<MidiClipModel> {
        if (cutEnd <= cutStart + EPS) return clips
        val result = ArrayList<MidiClipModel>(clips.size + 1)
        for (c in clips) {
            val cStart = c.startBeat
            val cEnd = c.endBeat
            // No overlap
            if (cEnd <= cutStart + EPS || cStart >= cutEnd - EPS) {
                result.add(c)
                continue
            }
            // Completely covered -> dropped
            if (cStart >= cutStart - EPS && cEnd <= cutEnd + EPS) {
                continue
            }
            // Cut splits clip in the middle -> keep left & right fragments
            if (cStart < cutStart - EPS && cEnd > cutEnd + EPS) {
                val leftLen = cutStart - cStart
                if (leftLen >= 0.125) {
                    result.add(trimClipEnd(c, leftLen))
                }
                val rightLen = cEnd - cutEnd
                if (rightLen >= 0.125) {
                    result.add(
                        trimClipStart(
                            c.copy(id = "${c.id}_r${(cutEnd * 100).toInt()}"),
                            newStartBeat = cutEnd,
                            newLengthBeats = rightLen
                        )
                    )
                }
                continue
            }
            // Overlapped on the right edge -> trim end
            if (cStart < cutStart - EPS) {
                val newLen = cutStart - cStart
                if (newLen >= 0.125) {
                    result.add(trimClipEnd(c, newLen))
                }
                continue
            }
            // Overlapped on the left edge -> trim start
            val newLen = cEnd - cutEnd
            if (newLen >= 0.125) {
                result.add(trimClipStart(c, newStartBeat = cutEnd, newLengthBeats = newLen))
            }
        }
        return result
    }

    private fun trimClipEnd(clip: MidiClipModel, newLength: Double): MidiClipModel {
        val len = newLength.coerceAtLeast(0.125)
        val filteredNotes = if (clip.looping) {
            clip.notes
        } else {
            clip.notes.mapNotNull { n ->
                if (n.startBeat >= len - EPS) null
                else n.copy(durationBeats = n.durationBeats.coerceAtMost(len - n.startBeat).coerceAtLeast(0.0625))
            }
        }
        val newFadeIn = clip.fadeInBeats.coerceIn(0.0, len)
        val newFadeOut = clip.fadeOutBeats.coerceIn(0.0, (len - newFadeIn).coerceAtLeast(0.0))
        return clip.copy(
            lengthBeats = len,
            loopLengthBeats = clip.loopLengthBeats.coerceAtMost(len).coerceAtLeast(0.125),
            fadeInBeats = newFadeIn,
            fadeOutBeats = newFadeOut,
            notes = filteredNotes
        )
    }

    private fun trimClipStart(clip: MidiClipModel, newStartBeat: Double, newLengthBeats: Double): MidiClipModel {
        val shiftBeats = (newStartBeat - clip.startBeat).coerceAtLeast(0.0)
        val len = newLengthBeats.coerceAtLeast(0.125)
        val unrolled = unrollClipNotes(clip)
        val shiftedNotes = unrolled.mapNotNull { n ->
            val relStart = n.startBeat - shiftBeats
            val relEnd = relStart + n.durationBeats
            if (relEnd <= EPS || relStart >= len - EPS) null
            else {
                val clampedStart = relStart.coerceAtLeast(0.0)
                val clampedEnd = relEnd.coerceAtMost(len)
                val dur = (clampedEnd - clampedStart).coerceAtLeast(0.0625)
                n.copy(startBeat = clampedStart, durationBeats = dur)
            }
        }
        val newFadeIn = (clip.fadeInBeats - shiftBeats).coerceIn(0.0, len)
        val newFadeOut = clip.fadeOutBeats.coerceIn(0.0, (len - newFadeIn).coerceAtLeast(0.0))
        val shiftedEnvelopes = shiftEnvelopes(clip.envelopes, -shiftBeats, len)
        return clip.copy(
            startBeat = newStartBeat,
            lengthBeats = len,
            loopLengthBeats = len,
            looping = false,
            fadeInBeats = newFadeIn,
            fadeOutBeats = newFadeOut,
            envelopes = shiftedEnvelopes,
            notes = shiftedNotes
        )
    }

    /**
     * Resizes a clip's [startBeat, startBeat + lengthBeats) bounds from either its left or right edge
     * while keeping all notes, automation envelopes, and audio waveform playback locked to their
     * exact ABSOLUTE timeline beat positions!
     *  - Left edge moved right (inward trim): shifts clip-local note/envelope beats left by `delta`,
     *    trims/drops content before the new start, and advances `audioOffsetSec` for audio clips.
     *  - Left edge moved left (outward extend): shifts clip-local note/envelope beats right by `|delta|`
     *    so existing notes stay pinned at their absolute timeline beats, and rewinds `audioOffsetSec`
     *    (clamped to >= 0.0).
     *  - Right edge moved: preserves startBeat/notes/audioOffsetSec cleanly and clamps fades.
     */
    fun resizeClipBounds(
        clip: MidiClipModel,
        newStartBeat: Double,
        newLengthBeats: Double,
        bpm: Double = 120.0
    ): MidiClipModel {
        val requestedStart = newStartBeat.coerceAtLeast(0.0)
        val requestedLen = newLengthBeats.coerceAtLeast(0.125)
        val safeBpm = bpm.coerceIn(20.0, 300.0)
        // Audio clips cannot expose time before the start of their source audio: left-extending
        // stops once audioOffsetSec reaches 0.0 so the waveform stays pinned to its absolute beats.
        val audioMinStart = if (clip.isAudioClip) {
            max(0.0, clip.startBeat - clip.audioOffsetSec.coerceAtLeast(0.0) * safeBpm / 60.0)
        } else {
            0.0
        }
        val safeStart = max(requestedStart, audioMinStart)
        val clampedByAudioStart = safeStart - requestedStart
        val safeLen = if (clampedByAudioStart > EPS) {
            (requestedLen - clampedByAudioStart).coerceAtLeast(0.125)
        } else {
            requestedLen
        }
        val deltaBeats = safeStart - clip.startBeat

        // Right-edge-only resize: startBeat unchanged
        if (abs(deltaBeats) <= EPS) {
            val newFadeIn = clip.fadeInBeats.coerceIn(0.0, safeLen)
            val newFadeOut = clip.fadeOutBeats.coerceIn(0.0, (safeLen - newFadeIn).coerceAtLeast(0.0))
            return clip.copy(
                lengthBeats = safeLen,
                loopLengthBeats = if (clip.looping) {
                    // Shortening a looping clip must not shrink its loop period, otherwise the
                    // unrolled note grid shifts when the loop is later extended again.
                    clip.loopLengthBeats.coerceAtLeast(0.25)
                } else {
                    safeLen
                },
                fadeInBeats = newFadeIn,
                fadeOutBeats = newFadeOut
            )
        }

        // Left-edge resize: preserve absolute timeline positions of notes, envelopes, and audio
        val sourceNotes = if (clip.looping) unrollClipNotes(clip) else clip.notes
        val shiftedNotes = sourceNotes.mapNotNull { n ->
            val relStart = n.startBeat - deltaBeats
            val relEnd = relStart + n.durationBeats
            if (relEnd <= EPS || relStart >= safeLen - EPS) {
                null
            } else {
                val clampedStart = relStart.coerceAtLeast(0.0)
                val clampedEnd = relEnd.coerceAtMost(safeLen)
                val dur = (clampedEnd - clampedStart).coerceAtLeast(0.0625)
                n.copy(startBeat = clampedStart, durationBeats = dur)
            }
        }
        val shiftedEnvelopes = shiftEnvelopes(clip.envelopes, -deltaBeats, safeLen)

        val newAudioOffsetSec = if (clip.isAudioClip) {
            val deltaSec = deltaBeats * (60.0 / safeBpm)
            val rawOff = (clip.audioOffsetSec + deltaSec).coerceAtLeast(0.0)
            if (clip.audioDurationSec > 0.02) {
                rawOff.coerceAtMost((clip.audioDurationSec - 0.02).coerceAtLeast(0.0))
            } else {
                rawOff
            }
        } else {
            clip.audioOffsetSec
        }

        val newFadeIn = if (deltaBeats > 0.0) {
            (clip.fadeInBeats - deltaBeats).coerceIn(0.0, safeLen)
        } else {
            clip.fadeInBeats.coerceIn(0.0, safeLen)
        }
        val newFadeOut = clip.fadeOutBeats.coerceIn(0.0, (safeLen - newFadeIn).coerceAtLeast(0.0))

        return clip.copy(
            startBeat = safeStart,
            lengthBeats = safeLen,
            loopLengthBeats = safeLen,
            looping = false,
            fadeInBeats = newFadeIn,
            fadeOutBeats = newFadeOut,
            audioOffsetSec = newAudioOffsetSec,
            envelopes = shiftedEnvelopes,
            notes = shiftedNotes
        )
    }

    private fun shiftEnvelopes(
        envelopes: List<ClipEnvelopeLane>,
        deltaLocalBeats: Double,
        newLengthBeats: Double
    ): List<ClipEnvelopeLane> {
        if (envelopes.isEmpty()) return envelopes
        return envelopes.map { lane ->
            val pts = lane.points.mapNotNull { pt ->
                val nb = pt.beat + deltaLocalBeats
                if (nb < -EPS || nb > newLengthBeats + EPS) null
                else pt.copy(beat = nb.coerceIn(0.0, newLengthBeats))
            }
            lane.copy(points = pts)
        }
    }

    /**
     * Expands a clip's looped notes across its full [0, lengthBeats) span.
     */
    fun unrollClipNotes(clip: MidiClipModel): List<MidiNoteModel> {
        if (clip.notes.isEmpty() || clip.lengthBeats <= EPS) return emptyList()
        val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
        val cycles = if (clip.looping) ceil(clip.lengthBeats / loopLen).toInt().coerceAtLeast(1) else 1
        val out = ArrayList<MidiNoteModel>(clip.notes.size * cycles)
        var nextId = 1L
        for (c in 0 until cycles) {
            val origin = c * loopLen
            if (origin >= clip.lengthBeats - EPS) break
            for (n in clip.notes) {
                val absStart = origin + n.startBeat
                if (absStart >= clip.lengthBeats - EPS) continue
                val dur = n.durationBeats.coerceAtMost(clip.lengthBeats - absStart).coerceAtLeast(0.0625)
                out.add(n.copy(id = nextId++, startBeat = absStart, durationBeats = dur))
            }
        }
        return out.sortedBy { it.startBeat }
    }

    /**
     * Consolidates / merges multiple selected MIDI clips into one continuous clip.
     */
    fun mergeClips(
        clips: List<MidiClipModel>,
        mergedId: String,
        mergedName: String
    ): MidiClipModel? {
        val midiClips = clips.filterNot { it.isAudioClip }.sortedBy { it.startBeat }
        if (midiClips.size < 2) return null

        val minStart = midiClips.minOf { it.startBeat }
        val maxEnd = midiClips.maxOf { it.endBeat }
        val totalLen = (maxEnd - minStart).coerceAtLeast(0.25)

        val mergedNotes = mutableListOf<MidiNoteModel>()
        var noteId = 1L
        for (clip in midiClips) {
            if (clip.muted) continue
            val clipOffset = clip.startBeat - minStart
            for (n in unrollClipNotes(clip)) {
                val s = (clipOffset + n.startBeat).coerceIn(0.0, totalLen - 0.0625)
                val d = n.durationBeats.coerceAtMost(totalLen - s).coerceAtLeast(0.0625)
                mergedNotes.add(n.copy(id = noteId++, startBeat = s, durationBeats = d))
            }
        }

        val first = midiClips.first()
        return MidiClipModel(
            id = mergedId,
            name = mergedName,
            colorHex = first.colorHex,
            startBeat = minStart,
            lengthBeats = totalLen,
            loopLengthBeats = totalLen,
            looping = true,
            muted = false,
            notes = mergedNotes.sortedBy { it.startBeat }
        )
    }

    /**
     * Reorders tracks from `fromIndex` to `toIndex`, re-normalizing TrackModel.index cleanly.
     */
    fun reorderTracks(tracks: List<TrackModel>, fromIndex: Int, toIndex: Int): List<TrackModel> {
        if (fromIndex == toIndex || fromIndex !in tracks.indices || toIndex !in tracks.indices) return tracks
        val mutable = tracks.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        return mutable.mapIndexed { idx, t -> t.copy(index = idx) }
    }

    /**
     * Moves a set of checked tracks together as a contiguous block to `targetIndex`,
     * preserving their relative order and re-normalizing TrackModel.index cleanly.
     */
    fun reorderTracksBatch(
        tracks: List<TrackModel>,
        movingIndices: Set<Int>,
        targetIndex: Int
    ): List<TrackModel> {
        val validMoving = movingIndices.filter { it in tracks.indices }.toSet()
        if (validMoving.isEmpty() || validMoving.size >= tracks.size) return tracks
        val clampedTarget = targetIndex.coerceIn(0, tracks.lastIndex)
        val movingTracks = tracks.filter { it.index in validMoving }
        val remaining = tracks.filterNot { it.index in validMoving }
        val removedBeforeTarget = validMoving.count { it < clampedTarget }
        val insertAt = (clampedTarget - removedBeforeTarget).coerceIn(0, remaining.size)
        val result = remaining.toMutableList()
        result.addAll(insertAt, movingTracks)
        return result.mapIndexed { idx, t -> t.copy(index = idx) }
    }

    /**
     * Computes project musical length in beats based on all active clips + loop end.
     */
    fun computeProjectLengthBeats(project: DawProjectModel): Double {
        val maxClipEnd = project.tracks
            .flatMap { it.clips }
            .filterNot { it.muted }
            .maxOfOrNull { it.endBeat } ?: 0.0
        val loopEnd = if (project.loopEnabled) project.loopEndBeat else 0.0
        return max(maxClipEnd, loopEnd).coerceAtLeast(16.0)
    }

    /**
     * Overdub-merges a newly recorded MIDI clip onto a track WITHOUT overwriting existing notes:
     * any existing MIDI clips overlapped by `recorded` are consolidated together with `recorded`
     * so original notes are preserved and new notes are layered cleanly on top!
     */
    fun overdubMergeClip(
        existing: List<MidiClipModel>,
        recorded: MidiClipModel
    ): Pair<List<MidiClipModel>, String> {
        val overlappingMidi = existing.filter { c ->
            !c.isAudioClip && c.endBeat > recorded.startBeat + EPS && c.startBeat < recorded.endBeat - EPS
        }
        if (overlappingMidi.isEmpty()) {
            return resolveNonOverlapping(existing, listOf(recorded)) to recorded.id
        }

        val allToMerge = overlappingMidi + recorded
        val minStart = allToMerge.minOf { it.startBeat }
        val maxEnd = allToMerge.maxOf { it.endBeat }
        val totalLen = (maxEnd - minStart).coerceAtLeast(0.25)

        val combinedNotes = mutableListOf<MidiNoteModel>()
        var nextId = 1L
        for (c in allToMerge) {
            val offset = c.startBeat - minStart
            for (n in unrollClipNotes(c)) {
                val s = (offset + n.startBeat).coerceIn(0.0, totalLen - 0.0625)
                val d = n.durationBeats.coerceAtMost(totalLen - s).coerceAtLeast(0.0625)
                combinedNotes.add(n.copy(id = nextId++, startBeat = s, durationBeats = d))
            }
        }

        val anchor = overlappingMidi.minByOrNull { it.startBeat } ?: recorded
        val mergedClip = anchor.copy(
            startBeat = minStart,
            lengthBeats = totalLen,
            loopLengthBeats = totalLen,
            looping = false,
            notes = combinedNotes.sortedBy { it.startBeat }
        )

        val removedIds = overlappingMidi.map { it.id }.toSet()
        val untouched = existing.filterNot { it.id in removedIds }
        return (untouched + mergedClip).sortedBy { it.startBeat } to mergedClip.id
    }

    /**
     * Updates global time signature on the project AND cascades to every clip whose local
     * time signature matched the previous global time signature. Clips with custom local
     * time signatures are preserved untouched!
     */
    fun applyGlobalTimeSignature(
        project: DawProjectModel,
        newNumerator: Int,
        newDenominator: Int
    ): DawProjectModel {
        val nNum = newNumerator.coerceIn(1, 16)
        val nDen = when (newDenominator) { 2, 4, 8, 16 -> newDenominator; else -> 4 }
        val oldNum = project.timeSigNumerator
        val oldDen = project.timeSigDenominator
        return project.copy(
            timeSigNumerator = nNum,
            timeSigDenominator = nDen,
            tracks = project.tracks.map { t ->
                t.copy(
                    clips = t.clips.map { c ->
                        if (c.timeSigNumerator == oldNum && c.timeSigDenominator == oldDen) {
                            c.copy(timeSigNumerator = nNum, timeSigDenominator = nDen)
                        } else c
                    }
                )
            }
        )
    }

    /**
     * Updates global scale on the project AND cascades to every clip whose local scale
     * matched the previous global scale. Clips with customized local scales stay untouched!
     */
    fun applyGlobalScale(
        project: DawProjectModel,
        newEnabled: Boolean,
        newRoot: Int,
        newType: ScaleType
    ): DawProjectModel {
        val oldEnabled = project.scaleEnabled
        val oldRoot = project.scaleRoot
        val oldType = project.scaleType
        val cleanRoot = ((newRoot % 12) + 12) % 12
        return project.copy(
            scaleEnabled = newEnabled,
            scaleRoot = cleanRoot,
            scaleType = newType,
            tracks = project.tracks.map { t ->
                t.copy(
                    clips = t.clips.map { c ->
                        if (c.scaleEnabled == oldEnabled && c.scaleRoot == oldRoot && c.scaleType == oldType) {
                            c.copy(scaleEnabled = newEnabled, scaleRoot = cleanRoot, scaleType = newType)
                        } else c
                    }
                )
            }
        )
    }

    /**
     * Normalizes (snaps) MIDI notes in a clip to the nearest pitch belonging to the specified scale.
     * If `selectedIds` is non-empty, only selected notes are normalized; otherwise all notes are normalized.
     */
    fun normalizeNotesToScale(
        notes: List<MidiNoteModel>,
        scaleRoot: Int,
        scaleType: ScaleType,
        selectedIds: Set<Long> = emptySet()
    ): List<MidiNoteModel> {
        if (notes.isEmpty()) return notes
        val cleanRoot = ((scaleRoot % 12) + 12) % 12
        val targetAll = selectedIds.isEmpty()
        return notes.map { n ->
            if (targetAll || n.id in selectedIds) {
                val snapped = scaleType.snapToNearestInScale(n.pitch, cleanRoot).coerceIn(0, 127)
                if (snapped != n.pitch) n.copy(pitch = snapped) else n
            } else {
                n
            }
        }
    }

    /**
     * Slices a DawProjectModel to a specific beat range `[startBeat, endBeat]` and shifts all
     * clips, unrolled MIDI notes, automation envelopes, and audio offsets so the exported fragment
     * starts cleanly at beat 0.0. Used by WAV / MP3 / M4A / FLAC / MIDI / .irides Range Export.
     */
    fun sliceProjectRange(
        project: DawProjectModel,
        startBeat: Double,
        endBeat: Double
    ): DawProjectModel {
        val safeStart = startBeat.coerceAtLeast(0.0)
        val safeEnd = endBeat.coerceAtLeast(safeStart + 0.5)
        val rangeLen = (safeEnd - safeStart).coerceAtLeast(0.5)
        val beatsPerBar = project.beatsPerBar.coerceAtLeast(1.0)
        val rangeBars = kotlin.math.ceil(rangeLen / beatsPerBar).toInt().coerceAtLeast(1)

        val slicedTracks = project.tracks.map { track ->
            if (track.isGroupTrack) {
                track
            } else {
                val newClips = mutableListOf<MidiClipModel>()
                for (clip in track.clips) {
                    if (clip.muted) continue
                    val clipEnd = clip.endBeat
                    if (clipEnd <= safeStart + 1e-6 || clip.startBeat >= safeEnd - 1e-6) continue

                    val cutStart = max(clip.startBeat, safeStart)
                    val cutEnd = min(clipEnd, safeEnd)
                    val newStartBeat = (cutStart - safeStart).coerceAtLeast(0.0)
                    val newLenBeats = (cutEnd - cutStart).coerceAtLeast(0.0625)

                    if (clip.isAudioClip) {
                        val deltaBeats = (cutStart - clip.startBeat).coerceAtLeast(0.0)
                        val refBpm = if (clip.flexEnabled && clip.flexOriginalBpm > 10.0) {
                            clip.flexOriginalBpm
                        } else {
                            project.bpm.coerceAtLeast(20.0)
                        }
                        val addedOffsetSec = deltaBeats * 60.0 / refBpm
                        newClips.add(
                            clip.copy(
                                startBeat = newStartBeat,
                                lengthBeats = newLenBeats,
                                loopLengthBeats = newLenBeats,
                                looping = false,
                                audioOffsetSec = (clip.audioOffsetSec + addedOffsetSec).coerceAtLeast(0.0)
                            )
                        )
                    } else {
                        val unrolled = unrollClipNotes(clip)
                        var nid = 1L
                        val slicedNotes = mutableListOf<MidiNoteModel>()
                        for (n in unrolled) {
                            val absStart = clip.startBeat + n.startBeat
                            val absEnd = absStart + n.durationBeats
                            if (absEnd <= cutStart + 1e-5 || absStart >= cutEnd - 1e-5) continue
                            val clippedStart = max(absStart, cutStart)
                            val clippedEnd = min(absEnd, cutEnd)
                            val relStart = (clippedStart - cutStart).coerceAtLeast(0.0)
                            val relDur = (clippedEnd - clippedStart).coerceAtLeast(0.0625)
                            slicedNotes.add(
                                n.copy(
                                    id = nid++,
                                    startBeat = relStart,
                                    durationBeats = relDur
                                )
                            )
                        }
                        val localCutStart = cutStart - clip.startBeat
                        val localCutEnd = cutEnd - clip.startBeat
                        val slicedEnvs = clip.envelopes.mapNotNull { lane ->
                            if (lane.points.isEmpty()) return@mapNotNull null
                            val pts = mutableListOf<EnvelopePoint>()
                            val startVal = lane.sampleAt(localCutStart)
                            val endVal = lane.sampleAt(localCutEnd)
                            if (startVal != null) pts.add(EnvelopePoint(0.0, startVal))
                            lane.points.forEach { pt ->
                                if (pt.beat > localCutStart + 1e-4 && pt.beat < localCutEnd - 1e-4) {
                                    pts.add(EnvelopePoint((pt.beat - localCutStart).coerceAtLeast(0.0), pt.value))
                                }
                            }
                            if (endVal != null) pts.add(EnvelopePoint(newLenBeats, endVal))
                            if (pts.isEmpty()) null else ClipEnvelopeLane(lane.param, pts)
                        }
                        newClips.add(
                            clip.copy(
                                startBeat = newStartBeat,
                                lengthBeats = newLenBeats,
                                loopLengthBeats = newLenBeats,
                                looping = false,
                                notes = slicedNotes.sortedBy { it.startBeat },
                                envelopes = slicedEnvs
                            )
                        )
                    }
                }
                track.copy(clips = newClips)
            }
        }

        return project.copy(
            totalBars = rangeBars,
            loopEnabled = false,
            loopStartBeat = 0.0,
            loopEndBeat = rangeLen,
            tracks = slicedTracks
        )
    }

    /**
     * Splits a single MIDI or Audio clip into two contiguous halves at `splitBeat` (song timeline beat).
     * Returns `null` if `splitBeat` is outside `(clip.startBeat + 0.0625, clip.endBeat - 0.0625)`.
     */
    fun splitClipAtBeat(
        clip: MidiClipModel,
        splitBeat: Double,
        bpm: Double,
        rightId: String = "${clip.id}_r_${System.nanoTime()}"
    ): Pair<MidiClipModel, MidiClipModel>? {
        val minEdge = 0.0625
        if (splitBeat <= clip.startBeat + minEdge || splitBeat >= clip.endBeat - minEdge) return null

        val leftLen = (splitBeat - clip.startBeat).coerceAtLeast(minEdge)
        val rightLen = (clip.endBeat - splitBeat).coerceAtLeast(minEdge)

        if (clip.isAudioClip) {
            val refBpm = if (clip.flexEnabled && clip.flexOriginalBpm > 10.0) {
                clip.flexOriginalBpm
            } else {
                bpm.coerceAtLeast(20.0)
            }
            val deltaSec = leftLen * 60.0 / refBpm
            val left = clip.copy(
                lengthBeats = leftLen,
                loopLengthBeats = leftLen,
                looping = false,
                fadeInBeats = clip.fadeInBeats.coerceIn(0.0, leftLen),
                fadeOutBeats = 0.0
            )
            val right = clip.copy(
                id = rightId,
                startBeat = splitBeat,
                lengthBeats = rightLen,
                loopLengthBeats = rightLen,
                looping = false,
                fadeInBeats = 0.0,
                fadeOutBeats = clip.fadeOutBeats.coerceIn(0.0, rightLen),
                audioOffsetSec = (clip.audioOffsetSec + deltaSec).coerceAtLeast(0.0)
            )
            return left to right
        }

        val unrolled = unrollClipNotes(clip)
        val leftNotes = mutableListOf<MidiNoteModel>()
        val rightNotes = mutableListOf<MidiNoteModel>()
        var lid = 1L
        var rid = 1L
        for (n in unrolled) {
            val nStart = n.startBeat
            val nEnd = n.startBeat + n.durationBeats
            if (nEnd <= leftLen + 1e-5) {
                leftNotes.add(n.copy(id = lid++, durationBeats = (nEnd.coerceAtMost(leftLen) - nStart).coerceAtLeast(0.0625)))
            } else if (nStart >= leftLen - 1e-5) {
                val rStart = (nStart - leftLen).coerceAtLeast(0.0)
                val rDur = (nEnd - max(nStart, leftLen)).coerceAtLeast(0.0625)
                rightNotes.add(n.copy(id = rid++, startBeat = rStart, durationBeats = rDur))
            } else {
                // Note crosses the playhead boundary: cleanly split note into left & right halves
                val lDur = (leftLen - nStart).coerceAtLeast(0.0625)
                val rDur = (nEnd - leftLen).coerceAtLeast(0.0625)
                leftNotes.add(n.copy(id = lid++, startBeat = nStart, durationBeats = lDur))
                rightNotes.add(n.copy(id = rid++, startBeat = 0.0, durationBeats = rDur))
            }
        }

        val leftEnvs = clip.envelopes.mapNotNull { lane ->
            if (lane.points.isEmpty()) return@mapNotNull null
            val pts = mutableListOf<EnvelopePoint>()
            lane.points.forEach { if (it.beat < leftLen - 1e-4) pts.add(it) }
            lane.sampleAt(leftLen)?.let { pts.add(EnvelopePoint(leftLen, it)) }
            if (pts.isEmpty()) null else ClipEnvelopeLane(lane.param, pts.sortedBy { it.beat })
        }
        val rightEnvs = clip.envelopes.mapNotNull { lane ->
            if (lane.points.isEmpty()) return@mapNotNull null
            val pts = mutableListOf<EnvelopePoint>()
            lane.sampleAt(leftLen)?.let { pts.add(EnvelopePoint(0.0, it)) }
            lane.points.forEach { if (it.beat > leftLen + 1e-4) pts.add(EnvelopePoint(it.beat - leftLen, it.value)) }
            if (pts.isEmpty()) null else ClipEnvelopeLane(lane.param, pts.sortedBy { it.beat })
        }

        val left = clip.copy(
            lengthBeats = leftLen,
            loopLengthBeats = leftLen,
            looping = false,
            fadeInBeats = clip.fadeInBeats.coerceIn(0.0, leftLen),
            fadeOutBeats = 0.0,
            notes = leftNotes.sortedBy { it.startBeat },
            envelopes = leftEnvs
        )
        val right = clip.copy(
            id = rightId,
            startBeat = splitBeat,
            lengthBeats = rightLen,
            loopLengthBeats = rightLen,
            looping = false,
            fadeInBeats = 0.0,
            fadeOutBeats = clip.fadeOutBeats.coerceIn(0.0, rightLen),
            notes = rightNotes.sortedBy { it.startBeat },
            envelopes = rightEnvs
        )
        return left to right
    }
}
