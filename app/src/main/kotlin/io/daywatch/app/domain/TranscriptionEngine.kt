package io.daywatch.app.domain

import android.content.Context
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import io.daywatch.app.data.settings.DaywatchSettings
import io.daywatch.app.data.settings.ProcessingMode
import io.daywatch.app.domain.local.LocalLiteRtEngine
import io.daywatch.app.domain.local.LocalSherpaSttEngine
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.WavUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class TranscribedSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

class TranscriptionEngine(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun transcribe(
        wavFile: File,
        settings: DaywatchSettings,
        onProgress: suspend (Int) -> Unit = {}
    ): List<TranscribedSegment> {
        if (!wavFile.exists() || wavFile.length() <= 44) return emptyList()

        if (settings.processingMode == ProcessingMode.SERVER_API && settings.sttApiKey.isNotBlank()) {
            val remote = runCatching { transcribeViaApi(wavFile, settings) }.getOrNull()
            if (!remote.isNullOrEmpty()) return remote
        }

        // Stage 1 of the 2-stage local pipeline: dedicated fast Korean STT + Silero VAD timestamps
        val sherpaSegments = LocalSherpaSttEngine.transcribe(context, wavFile, onProgress)
        if (!sherpaSegments.isNullOrEmpty()) return sherpaSegments

        if (settings.processingMode == ProcessingMode.LOCAL_LITERT &&
            settings.localModelSupportsAudio &&
            settings.localModelPath.isNotBlank()
        ) {
            val localAudio = LocalLiteRtEngine.transcribeAudio(
                context = context,
                wavFile = wavFile,
                modelPath = settings.localModelPath,
                useGpu = settings.localModelUseGpu
            )
            if (!localAudio.isNullOrEmpty()) return localAudio
        }

        return transcribeOnDevice(wavFile)
    }

    private suspend fun transcribeViaApi(
        wavFile: File,
        settings: DaywatchSettings
    ): List<TranscribedSegment> = withContext(Dispatchers.IO) {
        val baseUrl = settings.sttBaseUrl.trimEnd('/')
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                wavFile.name,
                wavFile.asRequestBody("audio/wav".toMediaType())
            )
            .addFormDataPart("model", settings.sttModel)
            .addFormDataPart("response_format", "verbose_json")
            .addFormDataPart("language", "ko")
            .build()

        val request = Request.Builder()
            .url("$baseUrl/audio/transcriptions")
            .header("Authorization", "Bearer ${settings.sttApiKey}")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("STT HTTP ${response.code}")
            val raw = response.body?.string() ?: error("Empty STT response")
            val root = json.parseToJsonElement(raw).jsonObject
            val segments = root["segments"]?.jsonArray
            if (segments != null && segments.isNotEmpty()) {
                segments.mapNotNull { el ->
                    val obj = el.jsonObject
                    val text = obj["text"]?.jsonPrimitive?.content?.trim().orEmpty()
                    if (text.isBlank()) return@mapNotNull null
                    val startSec = obj["start"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                    val endSec = obj["end"]?.jsonPrimitive?.doubleOrNull ?: (startSec + 2.0)
                    TranscribedSegment(
                        startMs = (startSec * 1000).toLong().coerceAtLeast(0L),
                        endMs = (endSec * 1000).toLong().coerceAtLeast((startSec * 1000).toLong() + 500L),
                        text = text
                    )
                }
            } else {
                val fullText = root["text"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (fullText.isBlank()) emptyList()
                else listOf(TranscribedSegment(0L, WavUtils.estimateDurationMs(wavFile), fullText))
            }
        }
    }

    /**
     * Attempts Android 13+ on-device SpeechRecognizer stream transcription when available,
     * falling back to acoustic speech-interval segmentation so recorded audio is always
     * indexed and playable sentence-by-sentence even without an offline language pack.
     */
    private suspend fun transcribeOnDevice(wavFile: File): List<TranscribedSegment> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            val recognized = withTimeoutOrNull(25_000L) {
                recognizeWavOnMainThread(wavFile)
            }
            if (!recognized.isNullOrBlank()) {
                val duration = WavUtils.estimateDurationMs(wavFile).coerceAtLeast(1500L)
                val sentences = splitIntoSentences(recognized)
                val step = (duration / sentences.size.coerceAtLeast(1)).coerceAtLeast(800L)
                return sentences.mapIndexed { idx, line ->
                    TranscribedSegment(
                        startMs = idx * step,
                        endMs = ((idx + 1) * step).coerceAtMost(duration),
                        text = line
                    )
                }
            }
        }

        return segmentByEnergy(wavFile)
    }

    private suspend fun recognizeWavOnMainThread(wavFile: File): String? =
        withContext(Dispatchers.Main) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@withContext null

            val pipe = ParcelFileDescriptor.createPipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]

            val writerThread = Thread {
                runCatching {
                    FileInputStream(wavFile).use { input ->
                        ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                            // Skip 44-byte WAV header
                            input.skip(44)
                            input.copyTo(out, bufferSize = 4096)
                        }
                    }
                }
            }.apply { start() }

            suspendCancellableCoroutine { cont ->
                val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                val intent = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                    putExtra(
                        RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,
                        DaywatchProtocol.SAMPLE_RATE_HZ
                    )
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(
                        RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                }

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onError(error: Int) {
                        runCatching { recognizer.destroy() }
                        runCatching { readEnd.close() }
                        if (cont.isActive) cont.resume(null)
                    }

                    override fun onResults(results: Bundle?) {
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                        runCatching { recognizer.destroy() }
                        runCatching { readEnd.close() }
                        if (cont.isActive) cont.resume(text)
                    }
                })

                cont.invokeOnCancellation {
                    runCatching { recognizer.destroy() }
                    runCatching { readEnd.close() }
                    writerThread.interrupt()
                }

                recognizer.startListening(intent)
            }
        }

    private suspend fun segmentByEnergy(wavFile: File): List<TranscribedSegment> =
        withContext(Dispatchers.IO) {
            if (!wavFile.exists() || wavFile.length() <= 44L) return@withContext emptyList()

            val windowSamples = DaywatchProtocol.SAMPLE_RATE_HZ / 2 // 0.5s window
            val windowBytes = ByteArray(windowSamples * 2)
            val tempBuf = ShortArray(windowSamples)
            val totalDurationMs = WavUtils.estimateDurationMs(wavFile).coerceAtLeast(1000L)
            val segments = mutableListOf<TranscribedSegment>()

            var windowStartMs = 0L
            var speechStartMs: Long? = null
            var lastVoiceMs = 0L

            FileInputStream(wavFile).use { input ->
                // Skip 44-byte RIFF WAV header
                var skipped = 0L
                while (skipped < 44L) {
                    val s = input.skip(44L - skipped)
                    if (s <= 0) break
                    skipped += s
                }
                while (true) {
                    var filled = 0
                    while (filled < windowBytes.size) {
                        val n = input.read(windowBytes, filled, windowBytes.size - filled)
                        if (n <= 0) break
                        filled += n
                    }
                    val count = filled / 2
                    if (count <= 0) break

                    val bb = ByteBuffer.wrap(windowBytes, 0, count * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until count) {
                        tempBuf[i] = bb.short
                    }
                    val db = WavUtils.computeDbFs(tempBuf, count)
                    val windowEndMs = windowStartMs + (count * 1000L) / DaywatchProtocol.SAMPLE_RATE_HZ
                    if (db >= -42.0) {
                        if (speechStartMs == null) speechStartMs = windowStartMs
                        lastVoiceMs = windowEndMs
                    } else if (speechStartMs != null && windowEndMs - lastVoiceMs >= 1500L) {
                        val sec = (speechStartMs / 1000L)
                        segments.add(
                            TranscribedSegment(
                                startMs = speechStartMs,
                                endMs = lastVoiceMs.coerceAtLeast(speechStartMs + 800L),
                                text = "음성 구간 (${sec}초~${lastVoiceMs / 1000L}초) · 설정에서 로컬 STT나 외부 AI API를 연결하면 자동 전사됩니다."
                            )
                        )
                        speechStartMs = null
                    }
                    windowStartMs = windowEndMs
                    if (filled < windowBytes.size) break
                }
            }

            if (speechStartMs != null) {
                segments.add(
                    TranscribedSegment(
                        startMs = speechStartMs,
                        endMs = totalDurationMs,
                        text = "음성 구간 (${speechStartMs / 1000L}초~${totalDurationMs / 1000L}초) · 탭하여 녹음을 들을 수 있어요."
                    )
                )
            }

            if (segments.isEmpty()) {
                segments.add(
                    TranscribedSegment(
                        startMs = 0L,
                        endMs = totalDurationMs,
                        text = "녹음된 대화 (${totalDurationMs / 1000L}초) · 탭하여 원본 음성을 재생하세요."
                    )
                )
            }
            segments
        }

    private fun splitIntoSentences(text: String): List<String> {
        return text.split(Regex("(?<=[.!?\\n])\\s+|(?<=다\\.|요\\.)\\s*"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(text.trim()) }
    }
}
