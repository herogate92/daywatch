package io.daywatch.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.daywatch.app.domain.ProcessRecordingWorker
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.RecordingChunkMeta
import io.daywatch.app.shared.WavUtils
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * Optional phone-side microphone recorder so users can also record/test directly
 * on their Android phone before pairing a Galaxy Watch.
 */
class PhoneQuickRecorder(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private var recordJob: Job? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (_isRecording.value) return
        _isRecording.value = true
        _elapsedMs.value = 0L

        recordJob = scope.launch(Dispatchers.IO) {
            val sampleRate = DaywatchProtocol.SAMPLE_RATE_HZ
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(sampleRate / 5 * 2)

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _isRecording.value = false
                return@launch
            }

            val chunkId = "phone_${UUID.randomUUID()}"
            val outDir = File(context.filesDir, "recordings").apply { mkdirs() }
            val wavFile = File(outDir, "$chunkId.wav")
            val startedAt = System.currentTimeMillis()
            val buf = ShortArray(sampleRate / 10)
            var activeMs = 0L

            RandomAccessFile(wavFile, "rw").use { raf ->
                raf.setLength(0)
                WavUtils.writePlaceholderHeader(raf)
                recorder.startRecording()
                try {
                    while (isActive && _isRecording.value) {
                        val read = recorder.read(buf, 0, buf.size)
                        if (read <= 0) continue
                        val bb = ByteBuffer.allocate(read * 2).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until read) bb.putShort(buf[i])
                        raf.write(bb.array())
                        activeMs += (read * 1000L) / sampleRate
                        _elapsedMs.value = activeMs
                    }
                } finally {
                    runCatching { recorder.stop() }
                    runCatching { recorder.release() }
                }
            }

            WavUtils.finalizeWavHeader(wavFile)
            val endedAt = System.currentTimeMillis()
            if (WavUtils.estimateDurationMs(wavFile, sampleRate) >= 800L) {
                val meta = RecordingChunkMeta(
                    chunkId = chunkId,
                    sessionId = chunkId,
                    chunkIndex = 0,
                    startedAtEpochMs = startedAt,
                    endedAtEpochMs = endedAt,
                    durationMs = activeMs,
                    watchModel = "이 폰"
                )
                File(outDir, "$chunkId.meta.json").writeText(Json.encodeToString(meta))
                ProcessRecordingWorker.enqueue(context, wavFile, meta, sourceDevice = "이 폰")
            } else {
                wavFile.delete()
            }
        }
    }

    fun stop() {
        _isRecording.value = false
    }
}
