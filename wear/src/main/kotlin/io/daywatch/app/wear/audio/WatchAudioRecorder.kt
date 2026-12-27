package io.daywatch.app.wear.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.RecordingChunkMeta
import io.daywatch.app.shared.WatchRecordingState
import io.daywatch.app.shared.WavUtils
import io.daywatch.app.wear.sync.WatchSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Captures 16kHz mono PCM from the Galaxy Watch microphone with Voice Activity Detection (VAD)
 * so quiet periods automatically rest without losing speech onset.
 */
class WatchAudioRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStateUpdate: (WatchRecordingState, Long, Float) -> Unit,
    private val heartRateProvider: () -> Int?,
    private val onBodyProvider: () -> Boolean
) {
    companion object {
        private const val TAG = "WatchAudioRecorder"
        private const val SPEECH_DB_THRESHOLD = -42.0
        private const val SILENCE_TO_PAUSE_MS = 7_000L
        private const val SILENCE_TO_FLUSH_CHUNK_MS = 22_000L
        private const val MAX_CHUNK_ACTIVE_MS = 180_000L
        private const val MIN_CHUNK_DURATION_MS = 1_200L
        private const val PRE_ROLL_FRAMES = 12 // ~1.2s at 100ms frame size
    }

    @Volatile
    var smartAutoPause: Boolean = true

    @Volatile
    var pauseWhenOffBody: Boolean = true

    private var sessionId: String = ""
    private var chunkIndex: Int = 0
    private var recordJob: Job? = null
    private var previousJob: Job? = null

    @Volatile
    private var manualPaused: Boolean = false

    @Volatile
    private var currentState: WatchRecordingState = WatchRecordingState.IDLE

    private var sessionActiveMs: Long = 0L

    /** Keeps the last report of a stopped capture loop from overwriting the idle state. */
    private val stateLock = Any()

    fun startSession() {
        if (recordJob?.isActive == true) return
        val prev = previousJob
        sessionId = UUID.randomUUID().toString()
        chunkIndex = 0
        sessionActiveMs = 0L
        manualPaused = false
        currentState = WatchRecordingState.RECORDING
        onStateUpdate(currentState, 0L, 0f)

        recordJob = scope.launch(Dispatchers.IO) {
            // Wait for any prior capture loop's finally block to finish finalizing its WAV chunk
            prev?.join()
            runCaptureLoop(coroutineContext.job)
        }
    }

    fun pauseManual() {
        if (currentState == WatchRecordingState.IDLE) return
        manualPaused = true
        currentState = WatchRecordingState.PAUSED_MANUAL
        onStateUpdate(currentState, sessionActiveMs, 0f)
    }

    fun resumeManual() {
        if (currentState == WatchRecordingState.IDLE) return
        manualPaused = false
        currentState = WatchRecordingState.RECORDING
        onStateUpdate(currentState, sessionActiveMs, 0f)
    }

    fun stopSession() {
        synchronized(stateLock) {
            // Stopping twice must not forget the loop that is still finishing its file
            recordJob?.let { previousJob = it }
            recordJob?.cancel()
            recordJob = null
            manualPaused = false
            currentState = WatchRecordingState.IDLE
            onStateUpdate(WatchRecordingState.IDLE, 0L, 0f)
        }
    }

    /** Reports a state from the capture loop [job], unless that loop was stopped in the meantime. */
    private fun report(job: Job, state: WatchRecordingState, level: Float) {
        synchronized(stateLock) {
            if (!job.isActive) return
            currentState = state
            onStateUpdate(state, sessionActiveMs, level)
        }
    }

    @SuppressLint("MissingPermission")
    private fun runCaptureLoop(job: Job) {
        val sampleRate = DaywatchProtocol.SAMPLE_RATE_HZ
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 5 * 2)

        // ~100ms per read chunk (1600 samples = 3200 bytes)
        val frameSamples = sampleRate / 10
        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialize")
            audioRecord.release()
            sessionActiveMs = 0L
            report(job, WatchRecordingState.IDLE, 0f)
            return
        }

        val shortBuf = ShortArray(frameSamples)
        val preRoll = ArrayDeque<ByteArray>(PRE_ROLL_FRAMES)
        val stagingDir = File(context.cacheDir, "recording_staging").apply { mkdirs() }

        var activeChunkFile: File? = null
        var activeRaf: RandomAccessFile? = null
        var chunkStartedAt = 0L
        var chunkActiveMs = 0L
        var lastSpeechAt = System.currentTimeMillis()
        var speechFramesInChunk = 0
        var totalFramesInChunk = 0
        val hrSamples = mutableListOf<Int>()

        fun openChunkIfNeeded(now: Long) {
            if (activeRaf != null) return
            val id = "${sessionId}_$chunkIndex"
            val f = File(stagingDir, "$id.wav")
            val raf = RandomAccessFile(f, "rw")
            raf.setLength(0)
            WavUtils.writePlaceholderHeader(raf)
            // Prepend pre-roll speech onset frames
            for (frameBytes in preRoll) {
                raf.write(frameBytes)
            }
            preRoll.clear()
            activeChunkFile = f
            activeRaf = raf
            chunkStartedAt = now
            chunkActiveMs = 0L
            speechFramesInChunk = 0
            totalFramesInChunk = 0
            hrSamples.clear()
        }

        fun closeAndQueueChunk(now: Long) {
            val file = activeChunkFile ?: return
            val raf = activeRaf ?: return
            activeChunkFile = null
            activeRaf = null

            runCatching { raf.close() }
            WavUtils.finalizeWavHeader(file)
            val durationMs = WavUtils.estimateDurationMs(file, sampleRate)
            if (durationMs < MIN_CHUNK_DURATION_MS || speechFramesInChunk == 0) {
                file.delete()
                return
            }

            val chunkId = "${sessionId}_${chunkIndex++}"
            val avgHr = if (hrSamples.isNotEmpty()) hrSamples.average().toInt() else heartRateProvider()
            val ratio = (speechFramesInChunk.toFloat() / totalFramesInChunk.coerceAtLeast(1)).coerceIn(0f, 1f)
            val meta = RecordingChunkMeta(
                chunkId = chunkId,
                sessionId = sessionId,
                chunkIndex = chunkIndex - 1,
                startedAtEpochMs = chunkStartedAt,
                endedAtEpochMs = now,
                durationMs = durationMs,
                sampleRateHz = sampleRate,
                watchModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                avgHeartRateBpm = avgHr,
                isOnBody = onBodyProvider(),
                speechRatio = ratio
            )
            WatchSyncManager.savePendingChunk(context, file, meta)
        }

        try {
            audioRecord.startRecording()
            while (job.isActive) {
                val readCount = audioRecord.read(shortBuf, 0, shortBuf.size)
                if (readCount <= 0) continue

                val now = System.currentTimeMillis()
                if (manualPaused) {
                    closeAndQueueChunk(now)
                    report(job, WatchRecordingState.PAUSED_MANUAL, 0f)
                    continue
                }

                if (pauseWhenOffBody && !onBodyProvider()) {
                    closeAndQueueChunk(now)
                    report(job, WatchRecordingState.PAUSED_OFF_BODY, 0f)
                    continue
                }

                val dbFs = WavUtils.computeDbFs(shortBuf, readCount)
                val normalizedLevel = ((dbFs + 65.0) / 55.0).toFloat().coerceIn(0f, 1f)
                val isSpeech = dbFs >= SPEECH_DB_THRESHOLD
                val frameMs = (readCount * 1000L) / sampleRate

                val byteBuffer = ByteBuffer.allocate(readCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until readCount) {
                    byteBuffer.putShort(shortBuf[i])
                }
                val frameBytes = byteBuffer.array()

                if (isSpeech) {
                    lastSpeechAt = now
                }

                val silenceElapsed = now - lastSpeechAt
                val shouldWrite = !smartAutoPause || isSpeech || silenceElapsed < SILENCE_TO_PAUSE_MS

                if (shouldWrite) {
                    openChunkIfNeeded(now)
                    activeRaf?.write(frameBytes)
                    chunkActiveMs += frameMs
                    sessionActiveMs += frameMs
                    totalFramesInChunk++
                    if (isSpeech) speechFramesInChunk++
                    heartRateProvider()?.let { hrSamples.add(it) }

                    report(job, WatchRecordingState.RECORDING, normalizedLevel)

                    if (chunkActiveMs >= MAX_CHUNK_ACTIVE_MS) {
                        closeAndQueueChunk(now)
                    }
                } else {
                    if (preRoll.size >= PRE_ROLL_FRAMES) {
                        preRoll.removeFirst()
                    }
                    preRoll.addLast(frameBytes)

                    if (silenceElapsed >= SILENCE_TO_FLUSH_CHUNK_MS && activeRaf != null) {
                        closeAndQueueChunk(now)
                    }
                    report(job, WatchRecordingState.PAUSED_SILENCE, normalizedLevel * 0.25f)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error in audio capture loop", t)
        } finally {
            closeAndQueueChunk(System.currentTimeMillis())
            runCatching { audioRecord.stop() }
            runCatching { audioRecord.release() }
        }
    }
}
