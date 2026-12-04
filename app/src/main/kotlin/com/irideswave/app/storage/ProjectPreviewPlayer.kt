package com.irideswave.app.storage

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Home-Screen Audio Preview Player backed by Android MediaPlayer with interactive seek scrubbing.
 */
class ProjectPreviewPlayer : AutoCloseable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _playingFileName = MutableStateFlow<String?>(null)
    val playingFileName: StateFlow<String?> = _playingFileName.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _durationMs = MutableStateFlow(0)
    val durationMs: StateFlow<Int> = _durationMs.asStateFlow()

    private val _positionMs = MutableStateFlow(0)
    val positionMs: StateFlow<Int> = _positionMs.asStateFlow()

    fun playFile(projectFileName: String, wavFile: File) {
        stop()
        if (!wavFile.exists() || wavFile.length() <= 44L) return

        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(wavFile.absolutePath)
                setOnCompletionListener { stop() }
                prepare()
                start()
            }
            mediaPlayer = mp
            _playingFileName.value = projectFileName
            _durationMs.value = mp.duration.coerceAtLeast(1)
            _positionMs.value = 0
            _progress.value = 0f

            progressJob = scope.launch {
                while (isActive) {
                    val curMp = mediaPlayer ?: break
                    val dur = curMp.duration.coerceAtLeast(1)
                    val pos = curMp.currentPosition.coerceIn(0, dur)
                    _durationMs.value = dur
                    _positionMs.value = pos
                    _progress.value = pos.toFloat() / dur.toFloat()
                    delay(50L)
                }
            }
        }.onFailure {
            stop()
        }
    }

    fun seekTo(fraction: Float) {
        val mp = mediaPlayer ?: return
        val clamped = fraction.coerceIn(0f, 1f)
        val dur = mp.duration.coerceAtLeast(1)
        val targetMs = (dur * clamped).toInt().coerceIn(0, dur)
        runCatching {
            mp.seekTo(targetMs)
            _positionMs.value = targetMs
            _progress.value = clamped
        }
    }

    fun stop() {
        progressJob?.cancel()
        progressJob = null
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        _playingFileName.value = null
        _progress.value = 0f
        _positionMs.value = 0
        _durationMs.value = 0
    }

    override fun close() {
        stop()
        scope.cancel()
    }
}
