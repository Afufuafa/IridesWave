package com.irideswave.engine

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import com.irideswave.model.AudioInputChannelMode
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max

data class RecordedAudioResult(
    val file: File,
    val startBeat: Double,
    val trackIndex: Int,
    val durationSec: Double,
    val waveformPeaks: List<Float>
)

/**
 * Low-overhead streaming Microphone WAV Recorder for Audio Tracks:
 *  - Streams 48 kHz mono 16-bit PCM directly to disk (zero RAM spike on long takes).
 *  - Publishes live thread-safe peak snapshots so ArrangementView renders a real-time
 *    scrolling microphone waveform during recording.
 */
class AudioMicRecorder {
    companion object {
        private const val TAG = "AudioMicRecorder"
        private const val SAMPLE_RATE = 48000
    }

    @Volatile
    var isRecording: Boolean = false
        private set

    private var activeTrackIndex: Int = 0
    private var activeStartBeat: Double = 0.0
    private var outputFile: File? = null
    private var audioRecord: AudioRecord? = null
    private var workerThread: Thread? = null
    @Volatile
    private var totalFramesWritten: Long = 0L

    private val peaksLock = Any()
    private val livePeaks = ArrayList<Float>(512)

    @SuppressLint("MissingPermission")
    fun start(
        trackIndex: Int,
        startBeat: Double,
        destFile: File,
        preferredDevice: AudioDeviceInfo? = null,
        channelMode: AudioInputChannelMode = AudioInputChannelMode.MONO_SUM,
        monitorPlayback: Boolean = false,
        preferredOutputDevice: AudioDeviceInfo? = null
    ): Boolean {
        if (isRecording) stop()

        val wantStereoCapture = channelMode != AudioInputChannelMode.MONO_SUM
        var captureChannels = if (wantStereoCapture) 2 else 1
        var channelMask = if (wantStereoCapture) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO

        fun createRecorder(mask: Int): AudioRecord? {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, mask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return null
            val chMul = if (mask == AudioFormat.CHANNEL_IN_STEREO) 2 else 1
            val bufBytes = if (monitorPlayback) {
                max(minBuf * 2, 1024 * chMul * 2)
            } else {
                max(minBuf * 2, (SAMPLE_RATE / 5) * chMul)
            }
            val rec = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    mask,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufBytes
                )
            }.onFailure {
                Log.e(TAG, "Failed creating AudioRecord (mask=$mask): ${it.message}")
            }.getOrNull() ?: return null
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { rec.release() }
                return null
            }
            if (preferredDevice != null) {
                runCatching { rec.setPreferredDevice(preferredDevice) }
            }
            return rec
        }

        val rec = createRecorder(channelMask) ?: run {
            // Fallback to mono capture if the chosen mic/interface only exposes 1 channel
            captureChannels = 1
            channelMask = AudioFormat.CHANNEL_IN_MONO
            createRecorder(AudioFormat.CHANNEL_IN_MONO)
        } ?: return false

        val writeStereoWav = (channelMode == AudioInputChannelMode.STEREO && captureChannels == 2)
        val wavChannels = if (writeStereoWav) 2 else 1

        // Optional low-latency live playback monitoring during audio recording
        val monitorTrack: AudioTrack? = if (monitorPlayback) {
            runCatching {
                val outMask = if (wavChannels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
                val minOutBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, outMask, AudioFormat.ENCODING_PCM_16BIT)
                if (minOutBuf <= 0) null
                else {
                    val outBufBytes = max(minOutBuf, 512 * wavChannels * 2)
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                    val fmt = AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(outMask)
                        .build()
                    val builder = AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(fmt)
                        .setBufferSizeInBytes(outBufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    }
                    val track = builder.build()
                    if (track.state != AudioTrack.STATE_INITIALIZED) {
                        runCatching { track.release() }
                        null
                    } else {
                        if (preferredOutputDevice != null) {
                            runCatching { track.setPreferredDevice(preferredOutputDevice) }
                        }
                        track
                    }
                }
            }.onFailure {
                Log.w(TAG, "Live monitor AudioTrack init failed: ${it.message}")
            }.getOrNull()
        } else null

        destFile.parentFile?.mkdirs()
        activeTrackIndex = trackIndex
        activeStartBeat = startBeat
        outputFile = destFile
        totalFramesWritten = 0L
        synchronized(peaksLock) { livePeaks.clear() }
        audioRecord = rec
        isRecording = true

        workerThread = thread(name = "IridesWave-MicRec", isDaemon = true) {
            var raf: RandomAccessFile? = null
            try {
                raf = RandomAccessFile(destFile, "rw")
                raf.setLength(0L)
                // Reserve 44-byte WAV header
                raf.write(ByteArray(44))

                rec.startRecording()
                runCatching { monitorTrack?.play() }
                val blockFrames = if (monitorTrack != null) 256 else 2048
                val readShorts = ShortArray(blockFrames * captureChannels)
                val outBytes = ByteArray(blockFrames * wavChannels * 2)
                val byteBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)

                while (isRecording) {
                    val count = rec.read(readShorts, 0, readShorts.size)
                    if (count > 0) {
                        var blockPeak = 0
                        byteBuf.clear()
                        val frames = count / captureChannels
                        for (fIdx in 0 until frames) {
                            if (captureChannels == 2) {
                                val l = readShorts[fIdx * 2]
                                val r = readShorts[fIdx * 2 + 1]
                                when {
                                    writeStereoWav -> {
                                        val a = max(abs(l.toInt()), abs(r.toInt()))
                                        if (a > blockPeak) blockPeak = a
                                        byteBuf.putShort(l)
                                        byteBuf.putShort(r)
                                    }
                                    channelMode == AudioInputChannelMode.LEFT_ONLY -> {
                                        val a = abs(l.toInt())
                                        if (a > blockPeak) blockPeak = a
                                        byteBuf.putShort(l)
                                    }
                                    channelMode == AudioInputChannelMode.RIGHT_ONLY -> {
                                        val a = abs(r.toInt())
                                        if (a > blockPeak) blockPeak = a
                                        byteBuf.putShort(r)
                                    }
                                    else -> {
                                        val sum = ((l.toInt() + r.toInt()) / 2).coerceIn(-32768, 32767).toShort()
                                        val a = abs(sum.toInt())
                                        if (a > blockPeak) blockPeak = a
                                        byteBuf.putShort(sum)
                                    }
                                }
                            } else {
                                val s = readShorts[fIdx]
                                val a = abs(s.toInt())
                                if (a > blockPeak) blockPeak = a
                                byteBuf.putShort(s)
                            }
                        }
                        val bytesToWrite = frames * wavChannels * 2
                        if (monitorTrack != null) {
                            runCatching {
                                monitorTrack.write(outBytes, 0, bytesToWrite, AudioTrack.WRITE_NON_BLOCKING)
                            }
                        }
                        raf.write(outBytes, 0, bytesToWrite)
                        totalFramesWritten += frames
                        val normPeak = (blockPeak / 32768f).coerceIn(0.02f, 1.0f)
                        synchronized(peaksLock) {
                            livePeaks.add(normPeak)
                            if (livePeaks.size > 1024) {
                                // Downsample in place to keep peak list bounded
                                val compact = ArrayList<Float>(512)
                                var j = 0
                                while (j + 1 < livePeaks.size) {
                                    compact.add(max(livePeaks[j], livePeaks[j + 1]))
                                    j += 2
                                }
                                livePeaks.clear()
                                livePeaks.addAll(compact)
                            }
                        }
                    }
                }

                // Patch WAV header with exact sizes
                val dataBytes = totalFramesWritten * wavChannels * 2L
                writeWavHeader(raf, SAMPLE_RATE, channels = wavChannels, bitsPerSample = 16, dataBytes = dataBytes)
            } catch (t: Throwable) {
                Log.e(TAG, "Mic recording error: ${t.message}")
            } finally {
                runCatching { monitorTrack?.pause() }
                runCatching { monitorTrack?.flush() }
                runCatching { monitorTrack?.stop() }
                runCatching { monitorTrack?.release() }
                runCatching { rec.stop() }
                runCatching { rec.release() }
                runCatching { raf?.close() }
            }
        }
        return true
    }

    fun getLivePeaksSnapshot(): List<Float> = synchronized(peaksLock) {
        if (livePeaks.isEmpty()) emptyList() else livePeaks.toList()
    }

    fun stop(): RecordedAudioResult? {
        if (!isRecording && workerThread == null) return null
        isRecording = false
        runCatching { workerThread?.join(1500L) }
        workerThread = null
        audioRecord = null

        val f = outputFile ?: return null
        outputFile = null
        val frames = totalFramesWritten
        if (frames <= 0L || !f.exists() || f.length() <= 44L) {
            runCatching { f.delete() }
            return null
        }
        val durationSec = frames.toDouble() / SAMPLE_RATE.toDouble()
        val peaks = getLivePeaksSnapshot()
        return RecordedAudioResult(
            file = f,
            startBeat = activeStartBeat,
            trackIndex = activeTrackIndex,
            durationSec = durationSec,
            waveformPeaks = peaks
        )
    }

    fun cancel() {
        val res = stop()
        res?.file?.delete()
    }

    private fun writeWavHeader(
        raf: RandomAccessFile,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        dataBytes: Long
    ) {
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val riffSize = 36L + dataBytes
        val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        hdr.put("RIFF".toByteArray(Charsets.US_ASCII))
        hdr.putInt(riffSize.toInt())
        hdr.put("WAVE".toByteArray(Charsets.US_ASCII))
        hdr.put("fmt ".toByteArray(Charsets.US_ASCII))
        hdr.putInt(16)
        hdr.putShort(1) // PCM
        hdr.putShort(channels.toShort())
        hdr.putInt(sampleRate)
        hdr.putInt(byteRate)
        hdr.putShort(blockAlign.toShort())
        hdr.putShort(bitsPerSample.toShort())
        hdr.put("data".toByteArray(Charsets.US_ASCII))
        hdr.putInt(dataBytes.toInt())
        raf.seek(0L)
        raf.write(hdr.array())
    }
}
