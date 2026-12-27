package com.irideswave.engine

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.irideswave.model.AudioInputChannelMode
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

data class RecordedAudioResult(
    val file: File,
    val startBeat: Double,
    val trackIndex: Int,
    val durationSec: Double,
    val waveformPeaks: List<Float>,
    /** Seconds of microphone pipeline latency before the first captured sample (see class docs). */
    val captureStartOffsetSec: Double = 0.0
)

/**
 * Low-overhead streaming Microphone WAV Recorder for Audio Tracks:
 *  - Streams 48 kHz mono 16-bit PCM directly to disk (zero RAM spike on long takes).
 *  - Publishes live thread-safe peak snapshots so ArrangementView renders a real-time
 *    scrolling microphone waveform during recording.
 */
/** Immutable, internally consistent live waveform snapshot (peaks + their exact time window). */
data class LiveWaveform(
    val peaks: List<Float>,
    /** Seconds covered by ONE entry of [peaks]; every entry covers the same span by construction. */
    val bucketSec: Double,
    /** Real captured duration in seconds (from PCM frames on disk). */
    val durationSec: Double
)

class AudioMicRecorder {
    companion object {
        private const val TAG = "AudioMicRecorder"
        private const val SAMPLE_RATE = 48000
        /** Peak-list cap; 65536 uniform buckets @512 frames ≈ 11.6 min before the first halving. */
        private const val MAX_LIVE_PEAKS = 65536
        /** Finished clips store at most this many peaks (keeps project JSON compact). */
        private const val STORED_PEAK_LIMIT = 2048
        /** Upper bound on compensated lead-in silence prepended to WAV frame 0. */
        private const val MAX_LEAD_IN_SEC = 0.30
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

    /** Silent lead-in frames prepended to WAV so frame 0 matches [activeStartBeat]. */
    @Volatile
    private var leadInFramesWritten: Long = 0L

    /** uptimeMillis() captured when start() was invoked (transport beat reference point). */
    @Volatile
    private var startRequestUptimeMs: Long = 0L

    /**
     * Seconds between the start() call (whose transport beat becomes [activeStartBeat]) and the
     * FIRST audio sample actually captured by the microphone pipeline.
     *
     * Real capture chains always lag the transport: AudioRecord has to spin up, and its ring buffer
     * fills before the first read() completes. Without compensating this, the recorded audio (and
     * therefore the live waveform) sits LATER than where the transport actually was, leaving a
     * visible gap between the waveform end and the playhead. Measured once per take so it never
     * jitters; clamped to a sane range in case a device reports nonsense timestamps.
     */
    @Volatile
    private var captureStartOffsetSec: Double = 0.0

    /** Latched once per take from the first successful timestamp/read measurement. */
    @Volatile
    private var captureOffsetResolved: Boolean = false

    /**
     * Latest hardware frame index reported by [AudioRecord.getTimestamp] (falls back to the number
     * of frames already written). This is the *captured so far* position, which tracks real time
     * far more closely than the on-disk write position, and it is what lets the recording preview's
     * right edge sit exactly on the playhead instead of lagging one read-block behind.
     */
    @Volatile
    private var capturedFramePosition: Long = 0L

    private val peaksLock = Any()
    private val livePeaks = ArrayList<Float>(1024)
    /** PCM frames covered by exactly one [livePeaks] entry (doubles when the list is compacted). */
    private var peakBucketFrames: Int = 512
    private var curBucketFrames: Int = 0
    private var curBucketMax: Float = 0f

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
        leadInFramesWritten = 0L
        capturedFramePosition = 0L
        captureStartOffsetSec = 0.0
        captureOffsetResolved = false
        startRequestUptimeMs = SystemClock.uptimeMillis()
        synchronized(peaksLock) {
            livePeaks.clear()
            peakBucketFrames = 512
            curBucketFrames = 0
            curBucketMax = 0f
        }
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
                // Smaller read blocks reduce how far the on-disk write position trails real time
                // (the recording preview's waveform is drawn from written data, so a big block would
                // leave a visible gap before the playhead).
                val blockFrames = if (monitorTrack != null) 256 else 1024
                val readShorts = ShortArray(blockFrames * captureChannels)
                val outBytes = ByteArray(blockFrames * wavChannels * 2)
                val byteBuf = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                val audioTimestamp = AudioTimestamp()
                var firstReadUptimeMs = 0L

                while (isRecording) {
                    val count = rec.read(readShorts, 0, readShorts.size)
                    if (count > 0) {
                        val nowMs = SystemClock.uptimeMillis()
                        if (firstReadUptimeMs == 0L) firstReadUptimeMs = nowMs
                        // Prefer the hardware timestamp: it reports the monotonic capture time of a
                        // known frame index, giving both the exact frame-0 start offset (latency
                        // compensation) and a smooth "captured so far" position for the preview.
                        val tsOk = runCatching {
                            rec.getTimestamp(audioTimestamp, AudioTimestamp.TIMEBASE_MONOTONIC)
                        }.getOrDefault(AudioRecord.ERROR_INVALID_OPERATION) == AudioRecord.SUCCESS &&
                            audioTimestamp.framePosition >= 0L && audioTimestamp.nanoTime > 0L
                        if (tsOk) {
                            // Keep it monotonic: a driver that momentarily reports an older position
                            // must never shrink the preview box (that would read as jitter).
                            if (audioTimestamp.framePosition > capturedFramePosition) {
                                capturedFramePosition = audioTimestamp.framePosition
                            }
                        }
                        if (!captureOffsetResolved) {
                            val offsetSec = if (tsOk) {
                                val frame0UptimeMs = (audioTimestamp.nanoTime / 1_000_000L) -
                                    (audioTimestamp.framePosition * 1000L / SAMPLE_RATE)
                                ((frame0UptimeMs - startRequestUptimeMs).toDouble() / 1000.0)
                            } else {
                                fallbackCaptureOffsetSec(nowMs, count / captureChannels)
                            }
                            val clampedOffsetSec = offsetSec.coerceIn(0.0, MAX_LEAD_IN_SEC)
                            captureStartOffsetSec = clampedOffsetSec
                            captureOffsetResolved = true

                            // Prepend silent lead-in frames so WAV frame 0 aligns exactly with
                            // activeStartBeat (matching MIDI recording start) while captured audio
                            // lands at activeStartBeat + clampedOffsetSec with zero timing drift.
                            val leadInFrames = (clampedOffsetSec * SAMPLE_RATE)
                                .roundToInt()
                                .coerceIn(0, (SAMPLE_RATE * MAX_LEAD_IN_SEC).toInt())
                            if (leadInFrames > 0) {
                                val silentBytes = ByteArray(minOf(leadInFrames, 4096) * wavChannels * 2)
                                var remainingSilent = leadInFrames
                                while (remainingSilent > 0) {
                                    val chunkFrames = minOf(remainingSilent, 4096)
                                    raf.write(silentBytes, 0, chunkFrames * wavChannels * 2)
                                    remainingSilent -= chunkFrames
                                }
                                totalFramesWritten += leadInFrames
                                leadInFramesWritten = leadInFrames.toLong()
                                synchronized(peaksLock) {
                                    pushPeakFramesLocked(leadInFrames, 0f)
                                }
                            }
                        }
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
                            // Push into STRICTLY uniform time buckets (fixed frames per bucket). Every
                            // entry therefore always covers exactly `peakBucketFrames` frames, which is
                            // what keeps the live waveform anchored in time instead of being squeezed
                            // toward the left as recording goes on.
                            pushPeakFramesLocked(frames, normPeak)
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

    /**
     * Fallback capture-offset estimate when the device cannot report an AudioTimestamp:
     * the first read() blocks until a full block is buffered, so subtracting that block's own
     * audio duration from the elapsed time leaves the pure pipeline start-up latency.
     */
    private fun fallbackCaptureOffsetSec(readUptimeMs: Long, framesInBlock: Int): Double {
        if (readUptimeMs <= 0L || startRequestUptimeMs <= 0L) return 0.0
        val elapsedSec = (readUptimeMs - startRequestUptimeMs).toDouble() / 1000.0
        val blockSec = framesInBlock.toDouble() / SAMPLE_RATE.toDouble()
        return elapsedSec - blockSec
    }

    /**
     * Always returns 0.0 because measured capture start-up latency is already compensated by
     * prepending silent lead-in frames directly into the WAV file and [livePeaks].
     * Kept for backward-compatible API callers so they never double-shift startBeat.
     */
    fun getCaptureStartOffsetSec(): Double = 0.0

    /**
     * Seconds of audio the microphone hardware has actually captured so far (hardware frame
     * position, falling back to the written frame count). It advances continuously with real time
     * instead of in read-block steps, so the recording preview's right edge hugs the playhead.
     */
    fun getCapturedAvailableSec(): Double {
        val frames = max(capturedFramePosition + leadInFramesWritten, totalFramesWritten)
        return frames.toDouble() / SAMPLE_RATE.toDouble()
    }

    fun getLivePeaksSnapshot(): List<Float> = synchronized(peaksLock) {
        if (livePeaks.isEmpty() && curBucketFrames <= 0) return@synchronized emptyList()
        val out = ArrayList<Float>(livePeaks.size + 1)
        out.addAll(livePeaks)
        // Trailing partial bucket keeps `peaks.size * bucketSec` in lockstep with the real captured
        // duration so the newest audio always lands exactly at the playhead.
        if (curBucketFrames > 0) out.add(curBucketMax)
        out
    }

    /**
     * Atomic live waveform snapshot: peaks + the exact time window each peak covers + real captured
     * duration. Returning them together guarantees the renderer never mixes a peak list from one
     * instant with a bucket width from another (which would itself warp the waveform).
     *
     * [maxPoints] caps the returned envelope so a long take does not push tens of thousands of
     * floats through recomposition every frame; the decimation factor is folded into `bucketSec`
     * so the 1:1 time mapping is preserved.
     */
    fun getLiveWaveform(maxPoints: Int = 4096): LiveWaveform = synchronized(peaksLock) {
        val durationSec = totalFramesWritten.toDouble() / SAMPLE_RATE.toDouble()
        val count = livePeaks.size
        if (count == 0) return@synchronized LiveWaveform(emptyList(), 0.0, durationSec)

        // Emit only fully completed, strictly uniform buckets (never a tiny partial tail bucket)
        // so `peaks.size * bucketSec` advances monotonically with zero sawtooth jitter.
        val safeMaxPoints = maxPoints.coerceAtLeast(1)
        var factor = 1
        while (count / factor > safeMaxPoints) factor *= 2
        if (factor == 1) {
            return@synchronized LiveWaveform(
                peaks = ArrayList(livePeaks),
                bucketSec = currentPeakBucketSec(),
                durationSec = durationSec
            )
        }
        val decimatedCount = count / factor
        val decimated = ArrayList<Float>(decimatedCount)
        var i = 0
        while (i + factor <= count) {
            var m = 0f
            val end = i + factor
            for (k in i until end) {
                val v = livePeaks[k]
                if (v > m) m = v
            }
            decimated.add(m)
            i = end
        }
        LiveWaveform(
            peaks = decimated,
            bucketSec = currentPeakBucketSec() * factor,
            durationSec = durationSec
        )
    }

    /**
     * Seconds covered by ONE entry of [LiveWaveform.peaks]. Every entry always spans the SAME
     * number of PCM frames, so peak `i` sits at `i * getLivePeakBucketSec()` seconds from the
     * record start for a strict 1:1 time mapping (no time-warping / left compression).
     */
    private fun currentPeakBucketSec(): Double =
        peakBucketFrames.toDouble() / SAMPLE_RATE.toDouble()

    private fun pushPeakFramesLocked(frames: Int, peak: Float) {
        var remaining = frames
        while (remaining > 0) {
            val room = peakBucketFrames - curBucketFrames
            val take = if (room <= remaining) room else remaining
            if (peak > curBucketMax) curBucketMax = peak
            curBucketFrames += take
            remaining -= take
            if (curBucketFrames >= peakBucketFrames) {
                livePeaks.add(curBucketMax)
                curBucketMax = 0f
                curBucketFrames = 0
                if (livePeaks.size >= MAX_LIVE_PEAKS) {
                    compactPeaksLocked()
                }
            }
        }
    }

    /** Max-pair merge of complete uniform buckets; doubles the bucket window to stay uniform. */
    private fun compactPeaksLocked() {
        val n = livePeaks.size
        val half = n / 2
        for (i in 0 until half) {
            val a = livePeaks[i * 2]
            val b = livePeaks[i * 2 + 1]
            livePeaks[i] = if (a >= b) a else b
        }
        var newPartialFrames = curBucketFrames
        var newPartialMax = curBucketMax
        if (n % 2 != 0) {
            // Odd tail: fold it into the pending partial bucket so no audio segment is lost.
            val tail = livePeaks[n - 1]
            if (tail > newPartialMax) newPartialMax = tail
            newPartialFrames += peakBucketFrames
        }
        while (livePeaks.size > half) livePeaks.removeAt(livePeaks.lastIndex)
        peakBucketFrames *= 2
        curBucketFrames = newPartialFrames
        curBucketMax = newPartialMax
    }

    /**
     * Reduces the high-resolution live peak list to a compact, storage-friendly envelope for the
     * finished clip (the live preview keeps the full-resolution list). Max-pair merging preserves
     * the visual shape while keeping project JSON small.
     */
    private fun downsampleForStorage(src: List<Float>): List<Float> {
        if (src.size <= STORED_PEAK_LIMIT) return src
        var cur = src
        while (cur.size > STORED_PEAK_LIMIT) {
            val out = ArrayList<Float>(cur.size / 2 + 1)
            var i = 0
            while (i + 1 < cur.size) {
                val a = cur[i]
                val b = cur[i + 1]
                out.add(if (a >= b) a else b)
                i += 2
            }
            if (i < cur.size) out.add(cur[i])
            cur = out
        }
        return cur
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
        val peaks = downsampleForStorage(getLivePeaksSnapshot())
        return RecordedAudioResult(
            file = f,
            startBeat = activeStartBeat,
            trackIndex = activeTrackIndex,
            durationSec = durationSec,
            waveformPeaks = peaks,
            captureStartOffsetSec = 0.0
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
