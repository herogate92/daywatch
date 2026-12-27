package io.daywatch.app.domain.local

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import io.daywatch.app.domain.TranscribedSegment
import io.daywatch.app.shared.DaywatchProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class VadSpeechClip(
    val startMs: Long,
    val endMs: Long,
    val samples: FloatArray
)

/**
 * Dedicated local Korean STT engine combining Silero VAD v5 (for exact speech-boundary
 * millisecond timestamps) and Whisper Small int8 (for clean offline Korean recognition).
 */
object LocalSherpaSttEngine {
    private const val TAG = "DaywatchSherpaStt"
    private const val SAMPLE_RATE = DaywatchProtocol.SAMPLE_RATE_HZ
    private const val VAD_WINDOW_SAMPLES = 512

    private val mutex = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var activeModelKey: String? = null

    private fun getOrCreateRecognizer(pack: SttPackFiles): OfflineRecognizer {
        val key = "${pack.encoderFile.absolutePath}:${pack.encoderFile.length()}"
        val current = recognizer
        if (current != null && activeModelKey == key) return current

        runCatching { current?.release() }
        val whisperConfig = OfflineWhisperModelConfig(
            encoder = pack.encoderFile.absolutePath,
            decoder = pack.decoderFile.absolutePath,
            language = "ko",
            task = "transcribe",
            enableTokenTimestamps = false,
            enableSegmentTimestamps = true
        )
        val modelConfig = OfflineModelConfig(
            whisper = whisperConfig,
            tokens = pack.tokensFile.absolutePath,
            numThreads = 4,
            debug = false
        )
        val recConfig = OfflineRecognizerConfig(modelConfig = modelConfig)
        return OfflineRecognizer(assetManager = null, config = recConfig).also {
            recognizer = it
            activeModelKey = key
        }
    }

    private fun createVad(vadFile: File): Vad {
        val silero = SileroVadModelConfig(
            model = vadFile.absolutePath,
            threshold = 0.45f,
            minSilenceDuration = 0.45f,
            minSpeechDuration = 0.25f,
            windowSize = VAD_WINDOW_SAMPLES,
            maxSpeechDuration = 22.0f
        )
        val vadConfig = VadModelConfig(
            sileroVadModelConfig = silero,
            sampleRate = SAMPLE_RATE,
            numThreads = 2,
            debug = false
        )
        return Vad(assetManager = null, config = vadConfig)
    }

    /**
     * Extracts exact speech-bounded clips via Silero VAD v5 whenever silero_vad_v5.onnx is available.
     */
    fun extractSpeechClips(context: Context, wavFile: File): List<VadSpeechClip>? {
        val pack = LocalSttManager(context).packFiles()
        if (!pack.isVadReady || !wavFile.exists() || wavFile.length() <= 44L) return null
        val samples = readWavMono16kFloats(wavFile)
        return extractSpeechClipsFromSamples(pack.vadFile, samples)
    }

    private fun extractSpeechClipsFromSamples(vadFile: File, samples: FloatArray): List<VadSpeechClip>? {
        if (samples.isEmpty()) return null
        val clips = mutableListOf<VadSpeechClip>()
        val vad = createVad(vadFile)
        try {
            var offset = 0
            while (offset + VAD_WINDOW_SAMPLES <= samples.size) {
                vad.acceptWaveform(samples.copyOfRange(offset, offset + VAD_WINDOW_SAMPLES))
                drainClips(vad, clips)
                offset += VAD_WINDOW_SAMPLES
            }
            if (offset < samples.size) {
                val padded = FloatArray(VAD_WINDOW_SAMPLES)
                samples.copyInto(padded, 0, offset, samples.size)
                vad.acceptWaveform(padded)
            }
            vad.flush()
            drainClips(vad, clips)
        } finally {
            runCatching { vad.release() }
        }
        return clips.takeIf { it.isNotEmpty() }
    }

    /** [onProgress] gets the share of the speech transcribed so far, from 0 to 100. */
    suspend fun transcribe(
        context: Context,
        wavFile: File,
        onProgress: suspend (Int) -> Unit = {}
    ): List<TranscribedSegment>? =
        withContext(Dispatchers.IO) {
            val pack = LocalSttManager(context).packFiles()
            if (!pack.isReady || !wavFile.exists() || wavFile.length() <= 44L) {
                return@withContext null
            }

            mutex.withLock {
                runCatching {
                    val samples = readWavMono16kFloats(wavFile)
                    if (samples.isEmpty()) return@runCatching null

                    val rec = getOrCreateRecognizer(pack)
                    val segments = mutableListOf<TranscribedSegment>()

                    // Reuse already-loaded samples instead of reading WAV twice
                    val clips = extractSpeechClipsFromSamples(pack.vadFile, samples)
                    if (!clips.isNullOrEmpty()) {
                        val speechSamples = clips.sumOf { it.samples.size.toLong() }.coerceAtLeast(1L)
                        var doneSamples = 0L
                        for (clip in clips) {
                            onProgress((doneSamples * 100 / speechSamples).toInt())
                            doneSamples += clip.samples.size
                            val text = decodeSamples(rec, clip.samples)
                            if (text.isNotBlank()) {
                                segments.add(
                                    TranscribedSegment(
                                        startMs = clip.startMs,
                                        endMs = clip.endMs,
                                        text = text
                                    )
                                )
                            }
                        }
                    }

                    // Fallback to full-buffer 25s chunks if VAD yielded nothing
                    if (segments.isEmpty()) {
                        val maxSliceSamples = 25 * SAMPLE_RATE
                        var offset = 0
                        while (offset < samples.size) {
                            val end = minOf(offset + maxSliceSamples, samples.size)
                            val text = decodeSamples(rec, samples.copyOfRange(offset, end))
                            if (text.isNotBlank()) {
                                val startMs = (offset * 1000L) / SAMPLE_RATE
                                val endMs = ((end * 1000L) / SAMPLE_RATE).coerceAtLeast(startMs + 800L)
                                segments.add(TranscribedSegment(startMs, endMs, text))
                            }
                            offset = end
                        }
                    }

                    Log.i(TAG, "Whisper Small transcribed ${segments.size} segments")
                    segments.takeIf { it.isNotEmpty() }
                }.onFailure {
                    Log.w(TAG, "Sherpa-ONNX Whisper STT failed", it)
                }.getOrNull()
            }
        }

    private fun drainClips(vad: Vad, out: MutableList<VadSpeechClip>) {
        while (!vad.empty()) {
            val speechSeg = vad.front()
            vad.pop()
            val startMs = (speechSeg.start * 1000L) / SAMPLE_RATE
            val durMs = ((speechSeg.samples.size * 1000L) / SAMPLE_RATE).coerceAtLeast(500L)
            out.add(VadSpeechClip(startMs, startMs + durMs, speechSeg.samples))
        }
    }

    private fun decodeSamples(rec: OfflineRecognizer, samples: FloatArray): String {
        if (samples.isEmpty()) return ""
        val stream = rec.createStream()
        return try {
            // Korean syllables consume ~15-20 BPE tokens/sec; raise beyond default 6/sec to avoid mid-word truncation
            stream.setOption("max_tokens_per_second", "24")
            stream.setOption("max_context_tokens", "448")
            stream.acceptWaveform(samples, SAMPLE_RATE)
            rec.decode(stream)
            cleanTranscriptText(rec.getResult(stream).text)
        } finally {
            runCatching { stream.release() }
        }
    }

    internal fun cleanTranscriptText(raw: String): String {
        return raw
            .replace(Regex("<\\|[^|]+\\|>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun readWavMono16kFloats(wavFile: File): FloatArray {
        val bytes = wavFile.readBytes()
        if (bytes.size <= 44) return FloatArray(0)
        val pcmBytes = bytes.size - 44
        val sampleCount = pcmBytes / 2
        val bb = ByteBuffer.wrap(bytes, 44, pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(sampleCount) {
            bb.short / 32768.0f
        }
    }

    fun release() {
        runCatching { recognizer?.release() }
        recognizer = null
        activeModelKey = null
    }
}
