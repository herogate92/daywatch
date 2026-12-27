package io.daywatch.app.media

import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class PlaybackState(
    val activeFilePath: String? = null,
    val activeSegmentId: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * Plays recorded conversation clips (WAV or AAC) asynchronously off the UI thread
 * and seeks to exact sentence timestamps.
 */
class AudioClipPlayer(private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var player: MediaPlayer? = null
    private var prepared = false
    private var tickerJob: Job? = null

    fun playSegment(filePath: String, startMs: Long, segmentId: String? = null): Boolean {
        val file = File(filePath)
        if (!file.exists()) return false

        if (_state.value.activeFilePath == filePath && player != null && prepared) {
            runCatching {
                player?.seekTo(startMs.toInt().coerceAtLeast(0))
                if (player?.isPlaying != true) {
                    player?.start()
                }
                _state.value = _state.value.copy(
                    activeSegmentId = segmentId,
                    isPlaying = true,
                    positionMs = startMs
                )
                startTicker()
            }.onSuccess { return true }
        }

        stop()
        return runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnPreparedListener { readyMp ->
                    if (player !== readyMp) return@setOnPreparedListener
                    prepared = true
                    readyMp.seekTo(startMs.toInt().coerceAtLeast(0))
                    readyMp.start()
                    _state.value = PlaybackState(
                        activeFilePath = filePath,
                        activeSegmentId = segmentId,
                        isPlaying = true,
                        positionMs = startMs,
                        durationMs = readyMp.duration.toLong()
                    )
                    startTicker()
                }
                setOnCompletionListener {
                    _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
                    tickerJob?.cancel()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    true
                }
                prepareAsync()
            }
            player = mp
            _state.value = PlaybackState(
                activeFilePath = filePath,
                activeSegmentId = segmentId,
                isPlaying = false,
                positionMs = startMs,
                durationMs = 0L
            )
            true
        }.getOrElse {
            stop()
            false
        }
    }

    fun togglePlayPause() {
        val mp = player ?: return
        if (!prepared) return
        if (mp.isPlaying) {
            mp.pause()
            _state.value = _state.value.copy(isPlaying = false)
            tickerJob?.cancel()
        } else {
            mp.start()
            _state.value = _state.value.copy(isPlaying = true)
            startTicker()
        }
    }

    fun stop() {
        tickerJob?.cancel()
        tickerJob = null
        prepared = false
        runCatching {
            player?.stop()
        }
        runCatching {
            player?.release()
        }
        player = null
        _state.value = PlaybackState()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val mp = player ?: break
                if (prepared && mp.isPlaying) {
                    _state.value = _state.value.copy(
                        positionMs = mp.currentPosition.toLong(),
                        durationMs = mp.duration.toLong()
                    )
                }
                delay(150L)
            }
        }
    }
}
