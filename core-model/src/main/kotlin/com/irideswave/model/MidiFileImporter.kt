package com.irideswave.model

import kotlin.math.roundToInt

data class ParsedMidiTrack(
    val name: String,
    val channel: Int,
    val notes: List<MidiNoteModel>
)

data class ParsedMidiFile(
    val bpm: Double,
    val timeSigNumerator: Int,
    val timeSigDenominator: Int,
    val tracks: List<ParsedMidiTrack>
) {
    fun toCompactAiContext(fileName: String, maxNotesTotal: Int = 120): String = buildString {
        appendLine("ATTACHED_MIDI($fileName): bpm=${"%.1f".format(bpm)} sig=$timeSigNumerator/$timeSigDenominator tracks=${tracks.size}")
        var remaining = maxNotesTotal
        tracks.forEachIndexed { idx, t ->
            if (remaining <= 0 || t.notes.isEmpty()) return@forEachIndexed
            val taken = t.notes.sortedBy { it.startBeat }.take(remaining)
            remaining -= taken.size
            val encoded = taken.joinToString(",") { n ->
                val s = "%.2f".format(n.startBeat).trimEnd('0').trimEnd('.')
                val d = "%.2f".format(n.durationBeats).trimEnd('0').trimEnd('.')
                "[${n.pitch},$s,$d,${"%.1f".format(n.velocity)}]"
            }
            appendLine("  T$idx '${t.name}' ch=${t.channel} notes(${t.notes.size}):[$encoded]")
        }
    }
}

/**
 * Pure Kotlin Standard MIDI File (SMF Type 0 / Type 1) Parser for Irides chat MIDI attachments.
 */
object MidiFileImporter {

    fun parseSmf(bytes: ByteArray): ParsedMidiFile? {
        if (bytes.size < 14) return null
        if (String(bytes, 0, 4, Charsets.US_ASCII) != "MThd") return null
        val headerLen = readInt32BE(bytes, 4)
        if (headerLen < 6 || 8 + headerLen > bytes.size) return null
        val trackCount = readInt16BE(bytes, 10).coerceAtLeast(1)
        val rawDivision = readInt16BE(bytes, 12)
        val ppq = if ((rawDivision and 0x8000) == 0) rawDivision.coerceAtLeast(1) else 480

        var bpm = 120.0
        var timeSigNum = 4
        var timeSigDen = 4
        val parsedTracks = mutableListOf<ParsedMidiTrack>()

        var pos = 8 + headerLen
        var tIdx = 0
        while (pos + 8 <= bytes.size && tIdx < trackCount + 8) {
            val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
            val chunkLen = readInt32BE(bytes, pos + 4).coerceAtLeast(0)
            val chunkStart = pos + 8
            val chunkEnd = (chunkStart + chunkLen).coerceAtMost(bytes.size)
            pos = chunkEnd
            if (chunkId != "MTrk") continue

            var cur = chunkStart
            var tick = 0L
            var runningStatus = 0
            var trackName = "Track ${tIdx + 1}"
            var primaryChannel = 0
            val activeNotes = HashMap<Int, ArrayDeque<Pair<Long, Int>>>() // key = (ch shl 8) | pitch -> (startTick, vel)
            val notes = mutableListOf<MidiNoteModel>()

            while (cur < chunkEnd) {
                val (delta, nextPos) = readVarLen(bytes, cur, chunkEnd)
                cur = nextPos
                tick += delta
                if (cur >= chunkEnd) break

                val peek = bytes[cur].toInt() and 0xFF
                val status: Int
                if (peek >= 0x80) {
                    status = peek
                    cur++
                    if (status < 0xF0) runningStatus = status
                } else {
                    if (runningStatus == 0) break
                    status = runningStatus
                }

                when {
                    status == 0xFF -> {
                        if (cur >= chunkEnd) break
                        val metaType = bytes[cur++].toInt() and 0xFF
                        val (metaLen, dataStart) = readVarLen(bytes, cur, chunkEnd)
                        val dataEnd = (dataStart + metaLen).coerceAtMost(chunkEnd)
                        when (metaType) {
                            0x03 -> { // Track Name
                                val nm = String(bytes, dataStart, (dataEnd - dataStart).coerceAtLeast(0), Charsets.UTF_8).trim()
                                if (nm.isNotEmpty()) trackName = nm.take(28)
                            }
                            0x51 -> { // Tempo (us per quarter note)
                                if (dataStart + 3 <= dataEnd) {
                                    val us = ((bytes[dataStart].toInt() and 0xFF) shl 16) or
                                        ((bytes[dataStart + 1].toInt() and 0xFF) shl 8) or
                                        (bytes[dataStart + 2].toInt() and 0xFF)
                                    if (us > 0) bpm = (60_000_000.0 / us).coerceIn(30.0, 260.0)
                                }
                            }
                            0x58 -> { // Time Signature
                                if (dataStart + 2 <= dataEnd) {
                                    timeSigNum = (bytes[dataStart].toInt() and 0xFF).coerceIn(1, 16)
                                    val denPow = (bytes[dataStart + 1].toInt() and 0xFF).coerceIn(0, 4)
                                    timeSigDen = 1 shl denPow
                                }
                            }
                        }
                        cur = dataEnd
                    }

                    status == 0xF0 || status == 0xF7 -> {
                        val (sysLen, dataStart) = readVarLen(bytes, cur, chunkEnd)
                        cur = (dataStart + sysLen).coerceAtMost(chunkEnd)
                    }

                    (status and 0xF0) == 0x90 -> {
                        if (cur + 2 > chunkEnd) break
                        val ch = status and 0x0F
                        val pitch = bytes[cur++].toInt() and 0x7F
                        val vel = bytes[cur++].toInt() and 0x7F
                        primaryChannel = ch
                        val key = (ch shl 8) or pitch
                        if (vel > 0) {
                            activeNotes.getOrPut(key) { ArrayDeque() }.addLast(tick to vel)
                        } else {
                            closeNote(activeNotes, key, tick, ppq, notes)
                        }
                    }

                    (status and 0xF0) == 0x80 -> {
                        if (cur + 2 > chunkEnd) break
                        val ch = status and 0x0F
                        val pitch = bytes[cur++].toInt() and 0x7F
                        cur++ // release velocity
                        closeNote(activeNotes, (ch shl 8) or pitch, tick, ppq, notes)
                    }

                    (status and 0xF0) in listOf(0xA0, 0xB0, 0xE0) -> {
                        cur = (cur + 2).coerceAtMost(chunkEnd)
                    }

                    (status and 0xF0) in listOf(0xC0, 0xD0) -> {
                        cur = (cur + 1).coerceAtMost(chunkEnd)
                    }

                    else -> break
                }
            }

            // Close any hanging notes
            activeNotes.forEach { (key, q) ->
                val pitch = key and 0x7F
                while (q.isNotEmpty()) {
                    val (startT, vel) = q.removeFirst()
                    val startBeat = startT.toDouble() / ppq
                    val dur = ((tick - startT).coerceAtLeast(ppq / 4L)).toDouble() / ppq
                    notes.add(MidiNoteModel(pitch = pitch.coerceIn(24, 108), startBeat = startBeat, durationBeats = dur.coerceIn(0.0625, 32.0), velocity = (vel / 127f).coerceIn(0.15f, 1.0f)))
                }
            }

            if (notes.isNotEmpty()) {
                parsedTracks.add(ParsedMidiTrack(trackName, primaryChannel, notes.sortedBy { it.startBeat }))
            }
            tIdx++
        }

        return ParsedMidiFile(
            bpm = (bpm * 10.0).roundToInt() / 10.0,
            timeSigNumerator = timeSigNum,
            timeSigDenominator = timeSigDen,
            tracks = parsedTracks
        )
    }

    private fun closeNote(
        active: HashMap<Int, ArrayDeque<Pair<Long, Int>>>,
        key: Int,
        endTick: Long,
        ppq: Int,
        out: MutableList<MidiNoteModel>
    ) {
        val q = active[key] ?: return
        if (q.isEmpty()) return
        val (startT, vel) = q.removeFirst()
        val pitch = key and 0x7F
        val startBeat = startT.toDouble() / ppq
        val dur = ((endTick - startT).coerceAtLeast(ppq / 16L)).toDouble() / ppq
        out.add(
            MidiNoteModel(
                pitch = pitch.coerceIn(24, 108),
                startBeat = startBeat.coerceAtLeast(0.0),
                durationBeats = dur.coerceIn(0.0625, 32.0),
                velocity = (vel / 127f).coerceIn(0.15f, 1.0f)
            )
        )
    }

    private fun readInt16BE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun readInt32BE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readVarLen(b: ByteArray, start: Int, limit: Int): Pair<Int, Int> {
        var value = 0
        var idx = start
        var count = 0
        while (idx < limit && count < 4) {
            val byteVal = b[idx++].toInt() and 0xFF
            value = (value shl 7) or (byteVal and 0x7F)
            count++
            if ((byteVal and 0x80) == 0) break
        }
        return value to idx
    }
}
