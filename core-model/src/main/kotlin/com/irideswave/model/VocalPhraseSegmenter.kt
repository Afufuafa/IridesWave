package com.irideswave.model

import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Synthesis-relevant parameters that actually affect DiffSinger / UTAU rendered PCM.
 * Deliberately EXCLUDES real-time output Gain (`paramId == 6`), clipGain, mixer volume/pan,
 * track FX, clip color/name, scale display settings, and note velocity so adjusting those
 * NEVER invalidates or re-triggers vocal synthesis!
 */
data class VocalSynthFingerprintParams(
    val voicebankId: String,
    val voicebankRootDir: String,
    val bpm: Double,
    val breath: Float = 0.20f,
    val gender: Float = 0.0f,
    val tension: Float = 0.45f,
    val vibratoDepth: Float = 0.30f,
    val vibratoRateHz: Float = 5.4f,
    val diffSingerSteps: Int = 10
)

/**
 * A single independently renderable & cacheable vocal phrase segment inside a clip.
 * Uses relative note & envelope coordinates for `synthHash` so moving a clip on the
 * timeline reuses its cached PCM instantly with zero re-rendering!
 */
data class VocalSegmentSpec(
    val clipId: String,
    val segmentIndexInClip: Int,
    val startBeat: Double,
    val endBeat: Double,
    val syntheticClip: MidiClipModel,
    val synthHash: String
) {
    val segmentKey: String get() = "$clipId#$segmentIndexInClip"
    val durationBeats: Double get() = (endBeat - startBeat).coerceAtLeast(0.125)
}

/**
 * Splits vocal MIDI clips into independent phrase segments at natural silence/rest gaps
 * (with a safety duration cap for huge pause-free clips) and computes deterministic
 * content hashes for incremental caching and zero-latency Undo restoration.
 */
object VocalPhraseSegmenter {

    /** Default silence gap threshold (seconds) that cleanly separates vocal phrases. */
    const val DEFAULT_GAP_THRESHOLD_SEC = 0.35

    /** Default maximum single-segment duration (seconds) to keep ONNX peak memory low & latency fast. */
    const val DEFAULT_MAX_SEGMENT_SEC = 12.0

    /** Default max notes per segment before looking for the best phrasing split point. */
    const val DEFAULT_MAX_NOTES_PER_SEGMENT = 24

    /** Envelope lanes that actually feed DiffSinger ONNX neural synthesis. */
    val SYNTH_RELEVANT_ENVELOPES: Set<EnvelopeParamType> = setOf(
        EnvelopeParamType.PITCH_BEND,
        EnvelopeParamType.VOCAL_BREATH,
        EnvelopeParamType.VOCAL_GENDER,
        EnvelopeParamType.VOCAL_TENSION,
        EnvelopeParamType.VOCAL_VIBRATO,
        EnvelopeParamType.VOCAL_VIB_RATE,
        EnvelopeParamType.VOCAL_DYNAMICS
    )

    private data class AbsNoteItem(
        val absStart: Double,
        val absEnd: Double,
        val pitch: Int,
        val velocity: Float,
        val lyric: String
    )

    fun segmentClips(
        clips: List<MidiClipModel>,
        bpm: Double,
        params: VocalSynthFingerprintParams,
        gapThresholdSec: Double = DEFAULT_GAP_THRESHOLD_SEC,
        maxSegmentSec: Double = DEFAULT_MAX_SEGMENT_SEC,
        maxNotesPerSegment: Int = DEFAULT_MAX_NOTES_PER_SEGMENT
    ): List<VocalSegmentSpec> {
        val safeBpm = bpm.coerceIn(30.0, 300.0)
        val secPerBeat = 60.0 / safeBpm
        val out = mutableListOf<VocalSegmentSpec>()

        for (clip in clips.sortedBy { it.startBeat }) {
            if (clip.muted || clip.isAudioClip) continue
            val absNotes = ClipArrangementOps.unrollClipNotes(clip).map { n ->
                val s = clip.startBeat + n.startBeat
                val e = s + n.durationBeats.coerceAtLeast(0.0625)
                AbsNoteItem(s, e, n.pitch, n.velocity, n.lyric)
            }.sortedBy { it.absStart }
            if (absNotes.isEmpty()) continue

            val unrolledEnvs = unrollSynthEnvelopes(clip)
            val groups = splitNotesIntoPhrases(
                notes = absNotes,
                secPerBeat = secPerBeat,
                gapThresholdSec = gapThresholdSec,
                maxSegmentSec = maxSegmentSec,
                maxNotesPerSegment = maxNotesPerSegment
            )

            groups.forEachIndexed { segIdx, group ->
                val segStart = group.first().absStart
                val segEnd = group.maxOf { it.absEnd }
                val segLenBeats = (segEnd - segStart).coerceAtLeast(0.125)
                val relNotes = group.mapIndexed { ni, item ->
                    MidiNoteModel(
                        id = (ni + 1).toLong(),
                        pitch = item.pitch,
                        startBeat = (item.absStart - segStart).coerceAtLeast(0.0),
                        durationBeats = (item.absEnd - item.absStart).coerceAtLeast(0.0625),
                        velocity = item.velocity,
                        lyric = item.lyric
                    )
                }
                val relEnvs = sliceRelativeEnvelopes(unrolledEnvs, segStart, segEnd)
                val syntheticClip = MidiClipModel(
                    id = "${clip.id}#seg$segIdx",
                    name = clip.name,
                    colorHex = clip.colorHex,
                    startBeat = segStart,
                    lengthBeats = segLenBeats + 0.25,
                    loopLengthBeats = segLenBeats + 0.25,
                    looping = false,
                    notes = relNotes,
                    envelopes = relEnvs
                )
                val hash = computeSynthHash(params, relNotes, relEnvs)
                out.add(
                    VocalSegmentSpec(
                        clipId = clip.id,
                        segmentIndexInClip = segIdx,
                        startBeat = segStart,
                        endBeat = segEnd,
                        syntheticClip = syntheticClip,
                        synthHash = hash
                    )
                )
            }
        }
        return out
    }

    /**
     * Prioritizes segments starting at or right ahead of the playhead so playback catches up
     * smoothly while earlier/later segments finish in the background.
     */
    fun orderByPlayheadPriority(
        segments: List<VocalSegmentSpec>,
        playheadBeat: Double,
        isPlaying: Boolean
    ): List<VocalSegmentSpec> {
        if (segments.size <= 1) return segments
        val sorted = segments.sortedBy { it.startBeat }
        if (!isPlaying && playheadBeat <= 0.25) return sorted
        val pivot = (playheadBeat - 0.25).coerceAtLeast(0.0)
        val ahead = sorted.filter { it.endBeat >= pivot }
        val behind = sorted.filter { it.endBeat < pivot }
        return ahead + behind
    }

    /**
     * Computes duration-weighted per-clip completion progress in `0f..1f`.
     */
    fun computeClipProgress(
        allSegments: List<VocalSegmentSpec>,
        segmentProgressByKey: Map<String, Float>
    ): Map<String, Float> {
        if (allSegments.isEmpty()) return emptyMap()
        val grouped = allSegments.groupBy { it.clipId }
        val result = LinkedHashMap<String, Float>(grouped.size)
        for ((clipId, segs) in grouped) {
            var totalWeight = 0.0
            var doneWeight = 0.0
            for (seg in segs) {
                val w = seg.durationBeats.coerceAtLeast(0.25)
                val p = (segmentProgressByKey[seg.segmentKey] ?: 0f).coerceIn(0f, 1f)
                totalWeight += w
                doneWeight += w * p
            }
            result[clipId] = if (totalWeight > 0.0) {
                (doneWeight / totalWeight).toFloat().coerceIn(0f, 1f)
            } else 1f
        }
        return result
    }

    private fun splitNotesIntoPhrases(
        notes: List<AbsNoteItem>,
        secPerBeat: Double,
        gapThresholdSec: Double,
        maxSegmentSec: Double,
        maxNotesPerSegment: Int
    ): List<List<AbsNoteItem>> {
        if (notes.isEmpty()) return emptyList()
        val result = mutableListOf<List<AbsNoteItem>>()
        var cur = mutableListOf<AbsNoteItem>()
        var curStart = notes.first().absStart
        var curEnd = notes.first().absEnd

        for (note in notes) {
            if (cur.isEmpty()) {
                cur.add(note)
                curStart = note.absStart
                curEnd = note.absEnd
                continue
            }

            val gapBeats = note.absStart - curEnd
            val gapSec = gapBeats * secPerBeat
            val isNaturalPause = gapSec >= gapThresholdSec || (gapBeats >= 0.75 && gapSec >= 0.25)

            if (isNaturalPause) {
                result.add(cur)
                cur = mutableListOf(note)
                curStart = note.absStart
                curEnd = note.absEnd
                continue
            }

            val nextSpanSec = (max(curEnd, note.absEnd) - curStart) * secPerBeat
            val exceedsSafetyCap = cur.size >= 4 && (cur.size >= maxNotesPerSegment || nextSpanSec > maxSegmentSec)

            if (exceedsSafetyCap) {
                // Find the cleanest phrasing cut (largest gap) in the back half of `cur`
                val searchStart = (cur.size / 2).coerceAtLeast(1)
                var bestCutIdx = cur.size // default: cut right before `note`
                var bestGap = gapBeats
                var runningEnd = cur[0].absEnd
                for (i in 1 until cur.size) {
                    if (i >= searchStart) {
                        val g = cur[i].absStart - runningEnd
                        if (g > bestGap + 1e-4) {
                            bestGap = g
                            bestCutIdx = i
                        }
                    }
                    runningEnd = max(runningEnd, cur[i].absEnd)
                }

                if (bestCutIdx < cur.size) {
                    result.add(cur.subList(0, bestCutIdx).toList())
                    val carry = cur.subList(bestCutIdx, cur.size).toMutableList()
                    carry.add(note)
                    cur = carry
                    curStart = cur.first().absStart
                    curEnd = cur.maxOf { it.absEnd }
                } else {
                    result.add(cur)
                    cur = mutableListOf(note)
                    curStart = note.absStart
                    curEnd = note.absEnd
                }
            } else {
                cur.add(note)
                curEnd = max(curEnd, note.absEnd)
            }
        }
        if (cur.isNotEmpty()) {
            result.add(cur)
        }
        return result
    }

    private fun unrollSynthEnvelopes(clip: MidiClipModel): Map<EnvelopeParamType, List<Pair<Double, Float>>> {
        val map = LinkedHashMap<EnvelopeParamType, List<Pair<Double, Float>>>()
        val loopLen = clip.loopLengthBeats.coerceAtLeast(0.25)
        val reps = if (clip.lengthBeats > loopLen + 1e-4) {
            ceil(clip.lengthBeats / loopLen).toInt().coerceIn(1, 64)
        } else 1
        for (env in clip.envelopes) {
            if (env.param !in SYNTH_RELEVANT_ENVELOPES || env.points.isEmpty()) continue
            val sorted = env.points.sortedBy { it.beat }
            val pts = mutableListOf<Pair<Double, Float>>()
            for (r in 0 until reps) {
                val off = r * loopLen
                for (pt in sorted) {
                    val lb = off + pt.beat
                    if (lb <= clip.lengthBeats + 1e-4) {
                        pts.add((clip.startBeat + lb) to pt.value.coerceIn(0f, 1f))
                    }
                }
            }
            pts.sortBy { it.first }
            if (pts.isNotEmpty()) map[env.param] = pts
        }
        return map
    }

    private fun sliceRelativeEnvelopes(
        unrolled: Map<EnvelopeParamType, List<Pair<Double, Float>>>,
        segStart: Double,
        segEnd: Double
    ): List<ClipEnvelopeLane> {
        if (unrolled.isEmpty()) return emptyList()
        val lanes = mutableListOf<ClipEnvelopeLane>()
        val len = (segEnd - segStart).coerceAtLeast(0.0625)
        for ((param, pts) in unrolled) {
            val segPts = mutableListOf<EnvelopePoint>()
            sampleEnvelopeList(pts, segStart)?.let { v ->
                segPts.add(EnvelopePoint(0.0, v))
            }
            for ((b, v) in pts) {
                if (b > segStart + 1e-4 && b < segEnd - 1e-4) {
                    segPts.add(EnvelopePoint(b - segStart, v))
                }
            }
            sampleEnvelopeList(pts, segEnd)?.let { v ->
                segPts.add(EnvelopePoint(len, v))
            }
            if (segPts.isNotEmpty()) {
                lanes.add(ClipEnvelopeLane(param, segPts))
            }
        }
        return lanes
    }

    private fun sampleEnvelopeList(pts: List<Pair<Double, Float>>, beat: Double): Float? {
        if (pts.isEmpty()) return null
        if (beat <= pts.first().first) return pts.first().second
        if (beat >= pts.last().first) return pts.last().second
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (beat >= a.first && beat <= b.first) {
                val span = b.first - a.first
                if (span <= 1e-6) return b.second
                val t = ((beat - a.first) / span).toFloat()
                return a.second + (b.second - a.second) * t
            }
        }
        return pts.last().second
    }

    private fun computeSynthHash(
        params: VocalSynthFingerprintParams,
        relNotes: List<MidiNoteModel>,
        relEnvs: List<ClipEnvelopeLane>
    ): String {
        val sb = StringBuilder(256)
        sb.append("v2|")
            .append(params.voicebankId).append('|')
            .append(params.voicebankRootDir).append('|')
            .append((params.bpm * 100.0).roundToLong()).append('|')
            .append((params.breath * 1000f).roundToInt()).append('|')
            .append((params.gender * 1000f).roundToInt()).append('|')
            .append((params.tension * 1000f).roundToInt()).append('|')
            .append((params.vibratoDepth * 1000f).roundToInt()).append('|')
            .append((params.vibratoRateHz * 100f).roundToInt()).append('|')
            .append(params.diffSingerSteps).append("#N:")
        for (n in relNotes) {
            sb.append((n.startBeat * 1000.0).roundToLong()).append(',')
                .append((n.durationBeats * 1000.0).roundToLong()).append(',')
                .append(n.pitch).append(',')
                .append(n.lyric.trim()).append(';')
        }
        if (relEnvs.isNotEmpty()) {
            sb.append("#E:")
            for (lane in relEnvs.sortedBy { it.param.ordinal }) {
                sb.append(lane.param.ordinal).append('=')
                for (pt in lane.points) {
                    sb.append((pt.beat * 1000.0).roundToLong()).append(':')
                        .append((pt.value * 1000f).roundToInt()).append(',')
                }
                sb.append(';')
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        // 16 hex bytes (128-bit) is collision-free and compact
        val hex = CharArray(32)
        val digits = "0123456789abcdef"
        for (i in 0 until 16) {
            val b = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[b ushr 4]
            hex[i * 2 + 1] = digits[b and 0x0F]
        }
        return String(hex)
    }
}
