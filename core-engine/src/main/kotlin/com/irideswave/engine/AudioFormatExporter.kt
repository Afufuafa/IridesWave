package com.irideswave.engine

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import de.sciss.jump3r.Main as LameMain
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class AudioExportFormat(val extension: String, val mimeType: String) {
    WAV("wav", "audio/wav"),
    MP3("mp3", "audio/mpeg"),
    M4A("m4a", "audio/mp4"),
    FLAC("flac", "audio/flac")
}

/**
 * Multi-format audio transcoder turning rendered 16-bit PCM WAV files into:
 *  - MP3 (320 kbps Stereo via pure-JVM LAME / jump3r)
 *  - M4A (256 kbps Stereo AAC-LC via Android MediaCodec + MediaMuxer)
 *  - FLAC (Lossless 16-bit Stereo via Android MediaCodec software FLAC encoder)
 */
object AudioFormatExporter {
    private const val TAG = "AudioFormatExporter"

    fun transcodeWav(
        wavFile: File,
        outputFile: File,
        format: AudioExportFormat
    ): Boolean {
        if (!wavFile.exists() || wavFile.length() <= 44L) return false
        outputFile.parentFile?.mkdirs()
        return when (format) {
            AudioExportFormat.WAV -> runCatching {
                if (wavFile.canonicalPath != outputFile.canonicalPath) {
                    wavFile.copyTo(outputFile, overwrite = true)
                }
                true
            }.getOrDefault(false)

            AudioExportFormat.MP3 -> encodeWavToMp3(wavFile, outputFile)
            AudioExportFormat.M4A -> encodeWavToM4a(wavFile, outputFile)
            AudioExportFormat.FLAC -> encodeWavToFlac(wavFile, outputFile)
        }
    }

    private fun encodeWavToMp3(wavFile: File, mp3File: File, bitrateKbps: Int = 320): Boolean {
        return runCatching {
            if (mp3File.exists()) mp3File.delete()
            val args = arrayOf(
                "-b", bitrateKbps.toString(),
                "-q", "2",
                "--silent",
                wavFile.absolutePath,
                mp3File.absolutePath
            )
            LameMain().run(args)
            mp3File.exists() && mp3File.length() > 128L
        }.onFailure {
            Log.e(TAG, "MP3 encode failed: ${it.message}", it)
        }.getOrDefault(false)
    }

    private data class WavPcmData(
        val sampleRate: Int,
        val channels: Int,
        val pcmOffset: Int,
        val pcmLength: Int,
        val bytes: ByteArray
    )

    private fun readWavPcm(wavFile: File): WavPcmData? {
        val bytes = wavFile.readBytes()
        if (bytes.size < 44) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var channels = 2
        var sampleRate = 48000
        var offset = 12
        var dataOffset = 44
        var dataSize = bytes.size - 44

        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = bb.getInt(offset + 4)
            if (id == "fmt " && offset + 24 <= bytes.size) {
                channels = bb.getShort(offset + 10).toInt().coerceIn(1, 2)
                sampleRate = bb.getInt(offset + 12).coerceIn(8000, 192000)
            } else if (id == "data") {
                dataOffset = offset + 8
                dataSize = chunkSize.coerceAtMost(bytes.size - dataOffset).coerceAtLeast(0)
                break
            }
            offset += 8 + chunkSize + (chunkSize and 1)
        }
        return WavPcmData(sampleRate, channels, dataOffset, dataSize, bytes)
    }

    private fun encodeWavToM4a(wavFile: File, m4aFile: File, bitrateBps: Int = 256_000): Boolean {
        val wav = readWavPcm(wavFile) ?: return false
        if (m4aFile.exists()) m4aFile.delete()

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        return runCatching {
            val mime = MediaFormat.MIMETYPE_AUDIO_AAC
            val format = MediaFormat.createAudioFormat(mime, wav.sampleRate, wav.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            codec = MediaCodec.createEncoderByType(mime)
            codec!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec!!.start()

            muxer = MediaMuxer(m4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1

            val bytesPerFrame = wav.channels * 2
            var cursor = wav.pcmOffset
            val endOffset = wav.pcmOffset + wav.pcmLength
            var totalFramesFed = 0L
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec!!.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec!!.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val remaining = endOffset - cursor
                        if (remaining <= 0) {
                            val ptsUs = (totalFramesFed * 1_000_000L) / wav.sampleRate
                            codec!!.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val toCopy = minOf(remaining, inBuf.capacity() - (inBuf.capacity() % bytesPerFrame))
                            inBuf.put(wav.bytes, cursor, toCopy)
                            val ptsUs = (totalFramesFed * 1_000_000L) / wav.sampleRate
                            codec!!.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                            cursor += toCopy
                            totalFramesFed += (toCopy / bytesPerFrame)
                        }
                    }
                }

                val outIdx = codec!!.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer!!.addTrack(codec!!.outputFormat)
                            muxer!!.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec!!.getOutputBuffer(outIdx)!!
                        val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && info.size > 0 && muxerStarted) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer!!.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec!!.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            m4aFile.exists() && m4aFile.length() > 128L
        }.onFailure {
            Log.e(TAG, "M4A encode failed: ${it.message}", it)
        }.also {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { if (muxerStarted) muxer?.stop(); muxer?.release() }
        }.getOrDefault(false)
    }

    private fun encodeWavToFlac(wavFile: File, flacFile: File): Boolean {
        val wav = readWavPcm(wavFile) ?: return false
        if (flacFile.exists()) flacFile.delete()

        var codec: MediaCodec? = null
        return runCatching {
            val mime = MediaFormat.MIMETYPE_AUDIO_FLAC
            val format = MediaFormat.createAudioFormat(mime, wav.sampleRate, wav.channels).apply {
                setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
            }
            codec = MediaCodec.createEncoderByType(mime)
            codec!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec!!.start()

            FileOutputStream(flacFile).use { fos ->
                val bytesPerFrame = wav.channels * 2
                var cursor = wav.pcmOffset
                val endOffset = wav.pcmOffset + wav.pcmLength
                var totalFramesFed = 0L
                var inputDone = false
                var outputDone = false
                val info = MediaCodec.BufferInfo()

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec!!.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec!!.getInputBuffer(inIdx)!!
                            inBuf.clear()
                            val remaining = endOffset - cursor
                            if (remaining <= 0) {
                                val ptsUs = (totalFramesFed * 1_000_000L) / wav.sampleRate
                                codec!!.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val toCopy = minOf(remaining, inBuf.capacity() - (inBuf.capacity() % bytesPerFrame))
                                inBuf.put(wav.bytes, cursor, toCopy)
                                val ptsUs = (totalFramesFed * 1_000_000L) / wav.sampleRate
                                codec!!.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                                cursor += toCopy
                                totalFramesFed += (toCopy / bytesPerFrame)
                            }
                        }
                    }

                    val outIdx = codec!!.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        val outBuf = codec!!.getOutputBuffer(outIdx)!!
                        if (info.size > 0) {
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            fos.write(chunk)
                        }
                        codec!!.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            flacFile.exists() && flacFile.length() > 64L
        }.onFailure {
            Log.e(TAG, "FLAC encode failed: ${it.message}", it)
        }.also {
            runCatching { codec?.stop(); codec?.release() }
        }.getOrDefault(false)
    }
}
