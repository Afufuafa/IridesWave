package com.irideswave.engine

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.irideswave.model.CountInSoundType
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Low-latency synthesized Count-In Metronome click player supporting 4 distinct sound profiles:
 *  - CLASSIC_CLICK: crisp percussive metronome click
 *  - WOODBLOCK: resonant pitched wooden knock
 *  - SOFT_SINE: gentle pure bell sine ping
 *  - DIGITAL_BEEP: tight electronic DAW count-in beep
 */
object CountInSoundPlayer {
    private const val SAMPLE_RATE = 48000

    fun playBeatTone(type: CountInSoundType, accented: Boolean) {
        val durationSec = when (type) {
            CountInSoundType.CLASSIC_CLICK -> 0.045
            CountInSoundType.WOODBLOCK -> 0.065
            CountInSoundType.SOFT_SINE -> 0.090
            CountInSoundType.DIGITAL_BEEP -> 0.055
        }
        val numSamples = (SAMPLE_RATE * durationSec).toInt()
        val pcm = ShortArray(numSamples)
        val baseFreq = when (type) {
            CountInSoundType.CLASSIC_CLICK -> if (accented) 1680.0 else 1120.0
            CountInSoundType.WOODBLOCK -> if (accented) 980.0 else 740.0
            CountInSoundType.SOFT_SINE -> if (accented) 880.0 else 660.0
            CountInSoundType.DIGITAL_BEEP -> if (accented) 1400.0 else 1000.0
        }
        val amp = if (accented) 0.72 else 0.48

        for (i in 0 until numSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val sample = when (type) {
                CountInSoundType.CLASSIC_CLICK -> {
                    val env = exp(-t * 95.0)
                    val s = sin(2.0 * PI * baseFreq * t) * 0.75 + sin(2.0 * PI * (baseFreq * 2.1) * t) * 0.25
                    s * env
                }
                CountInSoundType.WOODBLOCK -> {
                    val env = exp(-t * 55.0)
                    val pitchDrop = baseFreq * (1.0 + 0.14 * exp(-t * 140.0))
                    (sin(2.0 * PI * pitchDrop * t) * 0.8 + sin(2.0 * PI * pitchDrop * 2.75 * t) * 0.2) * env
                }
                CountInSoundType.SOFT_SINE -> {
                    val attack = (t / 0.004).coerceIn(0.0, 1.0)
                    val env = attack * exp(-t * 32.0)
                    sin(2.0 * PI * baseFreq * t) * env
                }
                CountInSoundType.DIGITAL_BEEP -> {
                    val env = if (t < 0.04) 1.0 else ((durationSec - t) / (durationSec - 0.04)).coerceIn(0.0, 1.0)
                    val s = sin(2.0 * PI * baseFreq * t)
                    (if (s >= 0.0) 0.5 else -0.5) * 0.45 * env + s * 0.55 * env
                }
            }
            pcm[i] = (sample * amp * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread {
                Thread.sleep((durationSec * 1000).toLong() + 60L)
                runCatching {
                    track.stop()
                    track.release()
                }
            }.start()
        }
    }
}
