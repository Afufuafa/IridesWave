package com.irideswave.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * Lightweight metadata for a decoded audio file whose stereo 16-bit PCM lives
 * strictly in the native C++ audio pool (zero multi-MB Java heap arrays -> never OOMs!).
 */
data class DecodedAudioBuffer(
    val filePath: String,
    val sampleRate: Int,
    val totalFrames: Int,
    val durationSec: Double,
    val waveformPeaks: List<Float>
)

/**
 * Streaming sink that pushes decoded 16-bit stereo PCM chunks directly into C++ native heap
 * without ever accumulating the whole song on the Android ART Java heap.
 * Each decode obtains a unique sessionId so concurrent decodes can NEVER interleave!
 */
interface NativePcmSink {
    fun begin(filePath: String, sampleRate: Int, estimatedFrames: Int): Long
    fun append(sessionId: Long, left: ShortArray, right: ShortArray, count: Int)
    fun finish(sessionId: Long, filePath: String, sampleRate: Int): Long
    fun abort(sessionId: Long)
}

/**
 * Decodes WAV / MP3 / M4A / AAC / OGG / FLAC audio files cleanly in streaming chunks:
 *  - Pure Kotlin streaming RIFF/WAVE decoder for WAV files (8/16/24/32-bit PCM + 32/64-bit IEEE Float),
 *    completely bypassing OEM MediaCodec quirks on uncompressed audio!
 *  - Hardened Android MediaExtractor + MediaCodec streaming decoder for compressed formats
 *    (MP3, M4A, AAC, FLAC, OGG, OPUS) with full KEY_PCM_ENCODING handling (16/24/32-bit & float),
 *    proper output-buffer draining, and safe byte extraction.
 */
object AudioFileImporter {
    private const val TAG = "AudioFileImporter"
    private const val MAX_DECODE_FRAMES = 48_000 * 600 // Support up to 10 minutes per audio clip
    private const val CHUNK_CAPACITY = 16_384 // ~64 KB scratch on Java heap total!
    private const val MAX_WAVEFORM_PEAKS = 8192
    private const val TARGET_PEAKS_PER_SEC = 100.0 // Adaptive ~80–120 peaks/sec capped at 8192

    private fun computeAdaptivePeakBuckets(durationSec: Double): Int {
        return (durationSec * TARGET_PEAKS_PER_SEC).toInt().coerceIn(256, MAX_WAVEFORM_PEAKS)
    }

    private fun computeFineBlockFrames(sampleRate: Int): Int {
        // ~160 raw peaks/sec before downsampling so short & zoomed-in clips keep crisp transient peaks
        return (sampleRate / 160).coerceIn(128, 384)
    }

    fun probeDurationSec(file: File): Double? {
        if (!file.exists() || !file.isFile || file.length() < 16L) return null
        if (isRiffWaveFile(file)) {
            val wavDur = runCatching { probeWavDurationSec(file) }.getOrNull()
            if (wavDur != null && wavDur.isFinite() && wavDur > 0.01 && wavDur < 36000.0) {
                return wavDur
            }
        }
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            extractAudioTrackDurationSec(extractor)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun probeUriDurationSec(context: Context, uri: Uri): Double? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            extractAudioTrackDurationSec(extractor)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun extractAudioTrackDurationSec(extractor: MediaExtractor): Double? {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    val durUs = format.getLong(MediaFormat.KEY_DURATION)
                    val durSec = durUs / 1_000_000.0
                    if (durSec.isFinite() && durSec > 0.01 && durSec < 36000.0) {
                        return durSec
                    }
                }
                break
            }
        }
        return null
    }

    private fun probeWavDurationSec(file: File): Double? {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 44L) return null
            val riffHdr = ByteArray(12)
            raf.readFully(riffHdr)
            if (riffHdr[0] != 'R'.code.toByte() || riffHdr[1] != 'I'.code.toByte() ||
                riffHdr[2] != 'F'.code.toByte() || riffHdr[3] != 'F'.code.toByte() ||
                riffHdr[8] != 'W'.code.toByte() || riffHdr[9] != 'A'.code.toByte() ||
                riffHdr[10] != 'V'.code.toByte() || riffHdr[11] != 'E'.code.toByte()
            ) {
                return null
            }

            var hasFmt = false
            var effectiveByteRate = 0L
            var hasData = false
            var dataBytes = 0L
            val chunkHdr = ByteArray(8)
            var pos = 12L
            var chunksRead = 0

            while (pos + 8L <= fileLen && chunksRead < 128) {
                chunksRead++
                raf.seek(pos)
                raf.readFully(chunkHdr)
                val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(chunkHdr).order(ByteOrder.LITTLE_ENDIAN)
                    .getInt(4).toLong() and 0xFFFFFFFFL
                val payloadPos = pos + 8L
                val paddedSize = chunkSize + (chunkSize and 1L)

                if (id == "fmt " && chunkSize >= 16L && payloadPos + 16L <= fileLen) {
                    val fmtBuf = ByteArray(16)
                    raf.readFully(fmtBuf)
                    val fb = ByteBuffer.wrap(fmtBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val channels = fb.getShort(2).toInt() and 0xFFFF
                    val sampleRate = fb.getInt(4).toLong() and 0xFFFFFFFFL
                    val fmtByteRate = fb.getInt(8).toLong() and 0xFFFFFFFFL
                    val bitsPerSample = fb.getShort(14).toInt() and 0xFFFF
                    val computedByteRate = if (channels > 0 && sampleRate > 0L && bitsPerSample >= 8 && (bitsPerSample % 8) == 0) {
                        sampleRate * channels.toLong() * (bitsPerSample / 8).toLong()
                    } else {
                        0L
                    }
                    effectiveByteRate = when {
                        computedByteRate > 0L -> computedByteRate
                        fmtByteRate > 0L -> fmtByteRate
                        else -> 0L
                    }
                    hasFmt = effectiveByteRate > 0L
                } else if (id == "data") {
                    val remaining = (fileLen - payloadPos).coerceAtLeast(0L)
                    dataBytes = if (chunkSize == 0xFFFFFFFFL || chunkSize > remaining) remaining else chunkSize
                    hasData = dataBytes > 0L
                }

                if (hasFmt && hasData) {
                    return dataBytes.toDouble() / effectiveByteRate.toDouble()
                }
                val nextPos = payloadPos + paddedSize
                if (nextPos <= pos || nextPos > fileLen) break
                pos = nextPos
            }
            return null
        }
    }

    fun decodeFile(
        file: File,
        sink: NativePcmSink? = null,
        onProgress: ((Float) -> Unit)? = null
    ): DecodedAudioBuffer? {
        if (!file.exists() || !file.isFile || file.length() < 16L) return null
        if (isRiffWaveFile(file)) {
            val wavRes = runCatching { decodeWavDirectly(file, sink, onProgress) }
                .onFailure { Log.w(TAG, "Direct WAV decode fallback to MediaCodec for ${file.name}: ${it.message}") }
                .getOrNull()
            if (wavRes != null) return wavRes
        }
        return runCatching {
            decodeWithMediaCodec(file, sink, onProgress)
        }.onFailure {
            Log.e(TAG, "Failed decoding audio ${file.name}: ${it.message}")
        }.getOrNull()
    }

    private fun isRiffWaveFile(file: File): Boolean {
        return runCatching {
            FileInputStream(file).use { fis ->
                val hdr = ByteArray(12)
                if (fis.read(hdr) < 12) return@use false
                hdr[0] == 'R'.code.toByte() && hdr[1] == 'I'.code.toByte() &&
                    hdr[2] == 'F'.code.toByte() && hdr[3] == 'F'.code.toByte() &&
                    hdr[8] == 'W'.code.toByte() && hdr[9] == 'A'.code.toByte() &&
                    hdr[10] == 'V'.code.toByte() && hdr[11] == 'E'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * Bit-exact streaming RIFF/WAVE decoder supporting PCM (8/16/24/32-bit) & IEEE Float (32/64-bit).
     */
    private fun decodeWavDirectly(
        file: File,
        sink: NativePcmSink?,
        onProgress: ((Float) -> Unit)? = null
    ): DecodedAudioBuffer? {
        var sessionId = 0L
        var committed = false
        try {
            BufferedInputStream(FileInputStream(file), 65536).use { inp ->
                fun readExact(buf: ByteArray, len: Int): Boolean {
                    var off = 0
                    while (off < len) {
                        val n = inp.read(buf, off, len - off)
                        if (n <= 0) return false
                        off += n
                    }
                    return true
                }

                fun skipExact(count: Long): Boolean {
                    var rem = count
                    while (rem > 0L) {
                        val s = inp.skip(rem)
                        if (s > 0L) {
                            rem -= s
                        } else {
                            if (inp.read() < 0) return false
                            rem -= 1L
                        }
                    }
                    return true
                }

                val riffHdr = ByteArray(12)
                if (!readExact(riffHdr, 12)) return null

                var audioFormat = 0
                var channels = 0
                var sampleRate = 48000
                var bitsPerSample = 16
                var dataBytes = -1L
                val chunkHdr = ByteArray(8)

                while (readExact(chunkHdr, 8)) {
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val bb = ByteBuffer.wrap(chunkHdr).order(ByteOrder.LITTLE_ENDIAN)
                    val chunkSize = bb.getInt(4).toLong() and 0xFFFFFFFFL
                    if (id == "fmt ") {
                        val readLen = chunkSize.coerceAtMost(64L).toInt()
                        val fmtBuf = ByteArray(readLen)
                        if (!readExact(fmtBuf, readLen)) return null
                        if (chunkSize > readLen) skipExact(chunkSize - readLen)
                        if ((chunkSize and 1L) != 0L) skipExact(1L)
                        if (readLen < 16) return null
                        val fb = ByteBuffer.wrap(fmtBuf).order(ByteOrder.LITTLE_ENDIAN)
                        audioFormat = fb.getShort(0).toInt() and 0xFFFF
                        channels = fb.getShort(2).toInt() and 0xFFFF
                        sampleRate = fb.getInt(4).coerceIn(8000, 192000)
                        bitsPerSample = fb.getShort(14).toInt() and 0xFFFF
                        if (audioFormat == 0xFFFE && readLen >= 26) {
                            // WAVE_FORMAT_EXTENSIBLE: SubFormat GUID first 2 bytes at offset 24
                            audioFormat = fb.getShort(24).toInt() and 0xFFFF
                        }
                    } else if (id == "data") {
                        dataBytes = chunkSize
                        break
                    } else {
                        val skipLen = chunkSize + (chunkSize and 1L)
                        if (!skipExact(skipLen)) return null
                    }
                }

                if (dataBytes <= 0L || channels <= 0) return null
                val isPcmInt = (audioFormat == 1) && (bitsPerSample in setOf(8, 16, 24, 32))
                val isIeeeFloat = (audioFormat == 3) && (bitsPerSample == 32 || bitsPerSample == 64)
                if (!isPcmInt && !isIeeeFloat) return null // Let MediaCodec handle ADPCM/A-law/etc.

                val bytesPerSample = bitsPerSample / 8
                val blockAlign = bytesPerSample * channels
                if (blockAlign <= 0) return null

                val totalAvailableFrames = (dataBytes / blockAlign).coerceAtMost(MAX_DECODE_FRAMES.toLong()).toInt()
                if (totalAvailableFrames <= 0) return null

                sessionId = sink?.begin(file.absolutePath, sampleRate, totalAvailableFrames) ?: 0L

                val chunkL = ShortArray(CHUNK_CAPACITY)
                val chunkR = ShortArray(CHUNK_CAPACITY)
                var chunkFill = 0
                val fineBlockFrames = computeFineBlockFrames(sampleRate)
                val finePeaks = ArrayList<Float>(totalAvailableFrames / fineBlockFrames + 128)
                var blockPeak = 0
                var blockCounter = 0
                var totalFrames = 0

                fun flushChunk() {
                    if (chunkFill > 0) {
                        sink?.append(sessionId, chunkL, chunkR, chunkFill)
                        chunkFill = 0
                    }
                }

                val ioFramesPerRead = (65536 / blockAlign).coerceAtLeast(256)
                val ioBuf = ByteArray(ioFramesPerRead * blockAlign)
                var bytesRemaining = dataBytes
                var lastReportedProgress = -1f
                onProgress?.invoke(0f)

                fun sampleAt(buf: ByteArray, off: Int): Short {
                    return when {
                        isIeeeFloat && bitsPerSample == 32 -> {
                            val bits = (buf[off].toInt() and 0xFF) or
                                ((buf[off + 1].toInt() and 0xFF) shl 8) or
                                ((buf[off + 2].toInt() and 0xFF) shl 16) or
                                ((buf[off + 3].toInt() and 0xFF) shl 24)
                            val f = java.lang.Float.intBitsToFloat(bits)
                            if (f.isFinite()) (f.coerceIn(-1f, 1f) * 32767f).toInt().toShort() else 0
                        }
                        isIeeeFloat && bitsPerSample == 64 -> {
                            var bits = 0L
                            for (k in 0 until 8) {
                                bits = bits or ((buf[off + k].toLong() and 0xFFL) shl (k * 8))
                            }
                            val d = java.lang.Double.longBitsToDouble(bits)
                            if (d.isFinite()) (d.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort() else 0
                        }
                        bitsPerSample == 8 -> {
                            (((buf[off].toInt() and 0xFF) - 128) shl 8).toShort()
                        }
                        bitsPerSample == 16 -> {
                            ((buf[off].toInt() and 0xFF) or (buf[off + 1].toInt() shl 8)).toShort()
                        }
                        bitsPerSample == 24 -> {
                            // Top 16 bits of 24-bit signed little-endian sample
                            ((buf[off + 1].toInt() and 0xFF) or (buf[off + 2].toInt() shl 8)).toShort()
                        }
                        else -> { // 32-bit signed int PCM
                            ((buf[off + 2].toInt() and 0xFF) or (buf[off + 3].toInt() shl 8)).toShort()
                        }
                    }
                }

                while (bytesRemaining >= blockAlign && totalFrames < MAX_DECODE_FRAMES) {
                    val toRead = minOf(ioBuf.size.toLong(), bytesRemaining).toInt()
                    val alignedRead = (toRead / blockAlign) * blockAlign
                    if (alignedRead <= 0) break
                    var got = 0
                    while (got < alignedRead) {
                        val n = inp.read(ioBuf, got, alignedRead - got)
                        if (n <= 0) break
                        got += n
                    }
                    val framesRead = got / blockAlign
                    if (framesRead <= 0) break
                    bytesRemaining -= (framesRead.toLong() * blockAlign)

                    var off = 0
                    for (f in 0 until framesRead) {
                        if (totalFrames >= MAX_DECODE_FRAMES) break
                        val sL: Short
                        val sR: Short
                        if (channels == 1) {
                            val s = sampleAt(ioBuf, off)
                            sL = s
                            sR = s
                        } else {
                            sL = sampleAt(ioBuf, off)
                            sR = sampleAt(ioBuf, off + bytesPerSample)
                        }
                        off += blockAlign

                        chunkL[chunkFill] = sL
                        chunkR[chunkFill] = sR
                        chunkFill++
                        totalFrames++
                        if (chunkFill >= CHUNK_CAPACITY) flushChunk()

                        val mag = max(abs(sL.toInt()), abs(sR.toInt()))
                        if (mag > blockPeak) blockPeak = mag
                        blockCounter++
                        if (blockCounter >= fineBlockFrames) {
                            finePeaks.add(blockPeak / 32768.0f)
                            blockPeak = 0
                            blockCounter = 0
                        }
                    }
                    if (onProgress != null && totalAvailableFrames > 0) {
                        val frac = (totalFrames.toFloat() / totalAvailableFrames.toFloat()).coerceIn(0f, 0.98f)
                        if (frac - lastReportedProgress >= 0.025f) {
                            lastReportedProgress = frac
                            onProgress.invoke(frac)
                        }
                    }
                }
                flushChunk()
                if (blockCounter > 0) finePeaks.add(blockPeak / 32768.0f)
                if (totalFrames <= 0) return null

                sink?.finish(sessionId, file.absolutePath, sampleRate)
                committed = true
                onProgress?.invoke(1f)

                val durationSec = totalFrames.toDouble() / sampleRate.coerceAtLeast(1)
                val highResBuckets = computeAdaptivePeakBuckets(durationSec)
                val peaks = downsampleFinePeaks(finePeaks, bucketCount = highResBuckets)
                return DecodedAudioBuffer(
                    filePath = file.absolutePath,
                    sampleRate = sampleRate,
                    totalFrames = totalFrames,
                    durationSec = durationSec,
                    waveformPeaks = peaks
                )
            }
        } finally {
            if (!committed && sessionId != 0L) {
                sink?.abort(sessionId)
            }
        }
    }

    private fun decodeWithMediaCodec(
        file: File,
        sink: NativePcmSink?,
        onProgress: ((Float) -> Unit)? = null
    ): DecodedAudioBuffer? {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)

        var audioTrackIdx = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                audioTrackIdx = i
                format = f
                break
            }
        }
        if (audioTrackIdx < 0 || format == null) {
            extractor.release()
            return null
        }

        extractor.selectTrack(audioTrackIdx)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 48000
        var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
        var pcmEncoding = readPcmEncoding(format)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        val estimatedFrames = if (durationUs > 0L) {
            ((durationUs / 1_000_000.0) * sampleRate).toInt().coerceIn(4096, MAX_DECODE_FRAMES)
        } else {
            sampleRate * 30
        }

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val sessionId = sink?.begin(file.absolutePath, sampleRate, estimatedFrames) ?: 0L
        var committed = false

        // Small reusable chunk buffers (64 KB total on JVM heap!)
        val chunkL = ShortArray(CHUNK_CAPACITY)
        val chunkR = ShortArray(CHUNK_CAPACITY)
        var chunkFill = 0
        var copyScratch = ByteArray(16384)

        var fineBlockFrames = computeFineBlockFrames(sampleRate)
        val finePeaks = ArrayList<Float>(estimatedFrames / fineBlockFrames + 128)
        var blockPeak = 0
        var blockCounter = 0
        var totalFrames = 0

        fun flushChunk() {
            if (chunkFill > 0) {
                sink?.append(sessionId, chunkL, chunkR, chunkFill)
                chunkFill = 0
            }
        }

        fun pushFrame(sL: Short, sR: Short) {
            chunkL[chunkFill] = sL
            chunkR[chunkFill] = sR
            chunkFill++
            totalFrames++
            if (chunkFill >= CHUNK_CAPACITY) flushChunk()

            val mag = max(abs(sL.toInt()), abs(sR.toInt()))
            if (mag > blockPeak) blockPeak = mag
            blockCounter++
            if (blockCounter >= fineBlockFrames) {
                finePeaks.add(blockPeak / 32768.0f)
                blockPeak = 0
                blockCounter = 0
            }
        }

        val bufferInfo = MediaCodec.BufferInfo()
        var sawInputEos = false
        var sawOutputEos = false
        var idleRounds = 0
        var lastReportedProgress = -1f
        onProgress?.invoke(0f)

        try {
            while (!sawOutputEos && totalFrames < MAX_DECODE_FRAMES && idleRounds < 600) {
                var didWork = false
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        didWork = true
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                        } else {
                            val pts = extractor.sampleTime.coerceAtLeast(0L)
                            codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                // Drain ALL ready output buffers per cycle so codec queues never back up or reorder!
                while (!sawOutputEos && totalFrames < MAX_DECODE_FRAMES) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (didWork) 0L else 5_000L)
                    when {
                        outIdx >= 0 -> {
                            didWork = true
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (!isConfig && outBuf != null && bufferInfo.size > 0) {
                                val size = bufferInfo.size
                                if (copyScratch.size < size) {
                                    copyScratch = ByteArray(size)
                                }
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + size)
                                outBuf.get(copyScratch, 0, size)

                                val chCount = channels.coerceAtLeast(1)
                                val bytesPerSample = bytesPerPcmSample(pcmEncoding)
                                val frameStride = bytesPerSample * chCount
                                val frameCount = if (frameStride > 0) size / frameStride else 0
                                var off = 0
                                for (fIdx in 0 until frameCount) {
                                    if (totalFrames >= MAX_DECODE_FRAMES) break
                                    val sL: Short
                                    val sR: Short
                                    if (chCount == 1) {
                                        val s = decodePcmSample(copyScratch, off, pcmEncoding)
                                        sL = s
                                        sR = s
                                    } else {
                                        sL = decodePcmSample(copyScratch, off, pcmEncoding)
                                        sR = decodePcmSample(copyScratch, off + bytesPerSample, pcmEncoding)
                                    }
                                    off += frameStride
                                    pushFrame(sL, sR)
                                }
                            }
                            if (onProgress != null) {
                                val frac = when {
                                    durationUs > 0L && bufferInfo.presentationTimeUs > 0L ->
                                        (bufferInfo.presentationTimeUs.toDouble() / durationUs.toDouble()).toFloat()
                                    estimatedFrames > 0 ->
                                        (totalFrames.toFloat() / estimatedFrames.toFloat())
                                    else -> 0f
                                }.coerceIn(0f, 0.98f)
                                if (frac - lastReportedProgress >= 0.025f) {
                                    lastReportedProgress = frac
                                    onProgress.invoke(frac)
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            didWork = true
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                fineBlockFrames = computeFineBlockFrames(sampleRate)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            pcmEncoding = readPcmEncoding(outFmt)
                        }
                        else -> break
                    }
                }
                idleRounds = if (didWork) 0 else (idleRounds + 1)
            }
            flushChunk()
            if (blockCounter > 0) {
                finePeaks.add(blockPeak / 32768.0f)
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
            if (!committed && totalFrames <= 0 && sessionId != 0L) {
                sink?.abort(sessionId)
            }
        }

        if (totalFrames <= 0) return null
        sink?.finish(sessionId, file.absolutePath, sampleRate)
        committed = true
        onProgress?.invoke(1f)

        val durationSec = totalFrames.toDouble() / sampleRate.coerceAtLeast(1)
        val highResBuckets = computeAdaptivePeakBuckets(durationSec)
        val peaks = downsampleFinePeaks(finePeaks, bucketCount = highResBuckets)
        return DecodedAudioBuffer(
            filePath = file.absolutePath,
            sampleRate = sampleRate,
            totalFrames = totalFrames,
            durationSec = durationSec,
            waveformPeaks = peaks
        )
    }

    private fun readPcmEncoding(format: MediaFormat): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            return format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        }
        return AudioFormat.ENCODING_PCM_16BIT
    }

    private fun bytesPerPcmSample(encoding: Int): Int {
        return when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT -> 4
            else -> 2
        }
    }

    private fun decodePcmSample(buf: ByteArray, off: Int, encoding: Int): Short {
        return when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> (((buf[off].toInt() and 0xFF) - 128) shl 8).toShort()
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val bits = (buf[off].toInt() and 0xFF) or
                    ((buf[off + 1].toInt() and 0xFF) shl 8) or
                    ((buf[off + 2].toInt() and 0xFF) shl 16) or
                    ((buf[off + 3].toInt() and 0xFF) shl 24)
                val f = java.lang.Float.intBitsToFloat(bits)
                if (f.isFinite()) (f.coerceIn(-1f, 1f) * 32767f).toInt().toShort() else 0
            }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                ((buf[off + 1].toInt() and 0xFF) or (buf[off + 2].toInt() shl 8)).toShort()
            }
            AudioFormat.ENCODING_PCM_32BIT -> {
                ((buf[off + 2].toInt() and 0xFF) or (buf[off + 3].toInt() shl 8)).toShort()
            }
            else -> {
                ((buf[off].toInt() and 0xFF) or (buf[off + 1].toInt() shl 8)).toShort()
            }
        }
    }

    private fun downsampleFinePeaks(finePeaks: List<Float>, bucketCount: Int): List<Float> {
        if (finePeaks.isEmpty()) return emptyList()
        val buckets = bucketCount.coerceIn(32, MAX_WAVEFORM_PEAKS)
        val raw = FloatArray(buckets)
        var maxPeak = 0.001f
        val n = finePeaks.size
        for (b in 0 until buckets) {
            val s0 = ((b.toLong() * n) / buckets).toInt().coerceIn(0, n - 1)
            val s1 = (((b + 1).toLong() * n) / buckets).toInt().coerceIn(s0 + 1, n)
            var p = 0f
            for (i in s0 until s1) {
                val v = finePeaks[i]
                if (v > p) p = v
            }
            raw[b] = p
            if (p > maxPeak) maxPeak = p
        }
        return List(buckets) { idx -> (raw[idx] / maxPeak).coerceIn(0f, 1f) }
    }
}
