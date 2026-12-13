package com.irideswave.model

import java.io.File
import java.io.RandomAccessFile

/** One preset (a playable instrument) declared inside a .sf2 bank. */
data class SoundFontPresetInfo(val name: String, val bank: Int, val program: Int)

/**
 * Minimal SoundFont2 preset reader. Only the RIFF `pdta`/`phdr` chunk is parsed, so an imported bank
 * can list *its own* patches instead of the bundled GeneralUser GS catalog. Reading is header-only:
 * sample data chunks are skipped by size, never loaded.
 */
object SoundFontFileReader {

    private const val PHDR_RECORD_BYTES = 38

    private val cache = HashMap<String, Pair<Long, List<SoundFontPresetInfo>>>()

    /** Cached by path + mtime so the UI can ask on every recomposition without re-reading chunks. */
    fun presetsFor(path: String): List<SoundFontPresetInfo> {
        val file = File(path)
        if (!file.isFile) return emptyList()
        val key = file.absolutePath
        val stamp = file.lastModified()
        cache[key]?.let { (cachedStamp, presets) -> if (cachedStamp == stamp) return presets }
        val parsed = readPresets(file)
        cache[key] = stamp to parsed
        return parsed
    }

    fun nameFor(path: String, bank: Int, program: Int): String? =
        presetsFor(path).firstOrNull { it.bank == bank && it.program == program }?.name

    fun readPresets(file: File): List<SoundFontPresetInfo> {
        return try {
            readPresetsOrEmpty(file)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun readPresetsOrEmpty(file: File): List<SoundFontPresetInfo> {
        if (!file.isFile || file.length() < 32L) return emptyList()
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length()
            if (readId(raf, 0L) != "RIFF" || readId(raf, 8L) != "sfbk") return emptyList()
            var pos = 12L
            var guard = 0
            while (pos + 8 <= length && guard++ < 4096) {
                val id = readId(raf, pos)
                val size = readU32(raf, pos + 4)
                val body = pos + 8
                if (id == "LIST" && body + 4 <= length && readId(raf, body) == "pdta") {
                    val end = (body + size).coerceAtMost(length)
                    var sub = body + 4
                    while (sub + 8 <= end) {
                        val subId = readId(raf, sub)
                        val subSize = readU32(raf, sub + 4)
                        if (subId == "phdr") return parsePhdr(raf, sub + 8, subSize)
                        sub += 8 + subSize + (subSize and 1L)
                    }
                }
                pos = body + size + (size and 1L)
            }
            return emptyList()
        }
    }

    private fun parsePhdr(raf: RandomAccessFile, offset: Long, size: Long): List<SoundFontPresetInfo> {
        val out = ArrayList<SoundFontPresetInfo>()
        var record = offset
        val end = offset + size
        val nameBytes = ByteArray(20)
        while (record + PHDR_RECORD_BYTES <= end) {
            raf.seek(record)
            raf.readFully(nameBytes)
            val nameLen = nameBytes.indexOf(0.toByte()).let { if (it < 0) nameBytes.size else it }
            val name = String(nameBytes, 0, nameLen, Charsets.UTF_8).trim()
            val preset = readU16(raf, record + 20)
            val bank = readU16(raf, record + 22)
            // The last record is a terminator with an empty name: stop there.
            if (name.isEmpty()) break
            out.add(SoundFontPresetInfo(name = name, bank = bank, program = preset))
            record += PHDR_RECORD_BYTES
        }
        return out
    }

    private fun readId(raf: RandomAccessFile, offset: Long): String {
        val b = ByteArray(4)
        raf.seek(offset)
        raf.readFully(b)
        return String(b, Charsets.US_ASCII)
    }

    private fun readU32(raf: RandomAccessFile, offset: Long): Long {
        raf.seek(offset)
        return Integer.toUnsignedLong(Integer.reverseBytes(raf.readInt()))
    }

    private fun readU16(raf: RandomAccessFile, offset: Long): Int {
        raf.seek(offset)
        return java.lang.Short.toUnsignedInt(java.lang.Short.reverseBytes(raf.readShort()))
    }
}
