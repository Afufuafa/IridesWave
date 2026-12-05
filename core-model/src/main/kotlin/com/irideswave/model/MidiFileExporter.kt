package com.irideswave.model

import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure Kotlin Standard MIDI File (SMF Type 1, 480 PPQ) Exporter.
 * Exports all active (non-muted) MIDI clips across all tracks with tempo meta event.
 */
object MidiFileExporter {

    private const val PPQ = 480

    fun encodeProjectToMidi(
        project: DawProjectModel,
        metadata: AudioExportMetadata = AudioExportMetadata()
    ): ByteArray {
        val midiTracks = project.tracks.mapIndexed { idx, track ->
            buildMidiTrackChunk(track, idx, includeTempo = (idx == 0), bpm = project.bpm, metadata = if (idx == 0) metadata else null)
        }
        val out = ByteArrayOutputStream()
        // MThd Header
        out.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt32BE(out, 6)
        writeInt16BE(out, 1) // Format 1 (multi-track)
        writeInt16BE(out, midiTracks.size.coerceAtLeast(1))
        writeInt16BE(out, PPQ)

        if (midiTracks.isEmpty()) {
            out.write(buildEmptyTrackChunk(project.bpm, metadata))
        } else {
            midiTracks.forEach { out.write(it) }
        }
        return out.toByteArray()
    }

    private data class RawMidiEvent(val tick: Long, val order: Int, val bytes: ByteArray)

    private fun buildTextMetaEvent(metaType: Int, text: String): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8).take(240).toByteArray()
        return ByteArrayOutputStream().apply {
            write(0xFF)
            write(metaType and 0x7F)
            writeVarLen(this, raw.size.toLong())
            write(raw)
        }.toByteArray()
    }

    private fun buildMidiTrackChunk(
        track: TrackModel,
        channelIndex: Int,
        includeTempo: Boolean,
        bpm: Double,
        metadata: AudioExportMetadata? = null
    ): ByteArray {
        val ch = (channelIndex % 16) and 0x0F
        val events = mutableListOf<RawMidiEvent>()

        if (includeTempo) {
            val usPerQuarter = (60_000_000.0 / bpm.coerceIn(40.0, 240.0)).roundToInt()
            events.add(
                RawMidiEvent(
                    0L, 0,
                    byteArrayOf(
                        0xFF.toByte(), 0x51, 0x03,
                        ((usPerQuarter shr 16) and 0xFF).toByte(),
                        ((usPerQuarter shr 8) and 0xFF).toByte(),
                        (usPerQuarter and 0xFF).toByte()
                    )
                )
            )
            if (metadata != null) {
                if (metadata.title.isNotBlank()) {
                    events.add(RawMidiEvent(0L, 0, buildTextMetaEvent(0x01, "Title: ${metadata.title.trim()}")))
                }
                if (metadata.artist.isNotBlank()) {
                    events.add(RawMidiEvent(0L, 0, buildTextMetaEvent(0x01, "Artist: ${metadata.artist.trim()}")))
                }
                if (metadata.album.isNotBlank()) {
                    events.add(RawMidiEvent(0L, 0, buildTextMetaEvent(0x01, "Album: ${metadata.album.trim()}")))
                }
                if (metadata.copyright.isNotBlank()) {
                    events.add(RawMidiEvent(0L, 0, buildTextMetaEvent(0x02, metadata.copyright.trim())))
                }
                if (metadata.comment.isNotBlank()) {
                    events.add(RawMidiEvent(0L, 0, buildTextMetaEvent(0x01, metadata.comment.trim())))
                }
            }
        }

        // Track name meta-event
        val nameBytes = track.name.toByteArray(Charsets.UTF_8).take(60).toByteArray()
        val metaName = ByteArrayOutputStream().apply {
            write(0xFF)
            write(0x03)
            writeVarLen(this, nameBytes.size.toLong())
            write(nameBytes)
        }.toByteArray()
        events.add(RawMidiEvent(0L, 1, metaName))

        for (clip in track.clips) {
            if (clip.muted || clip.isAudioClip) continue
            for (n in ClipArrangementOps.unrollClipNotes(clip)) {
                val startTick = ((clip.startBeat + n.startBeat) * PPQ).roundToLong().coerceAtLeast(0L)
                val endTick = ((clip.startBeat + n.startBeat + n.durationBeats) * PPQ).roundToLong().coerceAtLeast(startTick + 1L)
                val vel = (n.velocity * 127f).roundToInt().coerceIn(1, 127)
                events.add(RawMidiEvent(startTick, 3, byteArrayOf((0x90 or ch).toByte(), (n.pitch and 0x7F).toByte(), vel.toByte())))
                events.add(RawMidiEvent(endTick, 2, byteArrayOf((0x80 or ch).toByte(), (n.pitch and 0x7F).toByte(), 0)))
            }
        }

        events.sortWith(compareBy<RawMidiEvent> { it.tick }.thenBy { it.order })

        val body = ByteArrayOutputStream()
        var lastTick = 0L
        for (ev in events) {
            val delta = (ev.tick - lastTick).coerceAtLeast(0L)
            writeVarLen(body, delta)
            body.write(ev.bytes)
            lastTick = ev.tick
        }
        // End of Track
        writeVarLen(body, 0L)
        body.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))

        val bodyBytes = body.toByteArray()
        val chunk = ByteArrayOutputStream()
        chunk.write("MTrk".toByteArray(Charsets.US_ASCII))
        writeInt32BE(chunk, bodyBytes.size)
        chunk.write(bodyBytes)
        return chunk.toByteArray()
    }

    private fun buildEmptyTrackChunk(bpm: Double, metadata: AudioExportMetadata? = null): ByteArray {
        val dummy = TrackModel(index = 0, name = "Master", colorHex = 0xFF879ED1)
        return buildMidiTrackChunk(dummy, 0, includeTempo = true, bpm = bpm, metadata = metadata)
    }

    private fun writeInt32BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 24) and 0xFF)
        out.write((v shr 16) and 0xFF)
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeInt16BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeVarLen(out: ByteArrayOutputStream, value: Long) {
        var v = value.coerceAtLeast(0L)
        val buf = IntArray(5)
        var n = 0
        buf[n++] = (v and 0x7F).toInt()
        v = v ushr 7
        while (v > 0L) {
            buf[n++] = ((v and 0x7F) or 0x80).toInt()
            v = v ushr 7
        }
        for (i in n - 1 downTo 0) {
            out.write(buf[i])
        }
    }
}
