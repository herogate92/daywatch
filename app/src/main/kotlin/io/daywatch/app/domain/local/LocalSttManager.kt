package io.daywatch.app.domain.local

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

data class SttPackFiles(
    val encoderFile: File,
    val decoderFile: File,
    val tokensFile: File,
    val vadFile: File
) {
    val isVadReady: Boolean
        get() = vadFile.length() >= MIN_VAD_BYTES

    val isReady: Boolean
        get() = encoderFile.length() >= MIN_ENCODER_BYTES &&
            decoderFile.length() >= MIN_DECODER_BYTES &&
            tokensFile.length() >= MIN_TOKENS_BYTES &&
            isVadReady

    val totalSizeMb: Long
        get() = if (!isReady) 0L
        else (encoderFile.length() + decoderFile.length() + tokensFile.length() + vadFile.length()) / (1024L * 1024L)

    /** Slightly below the real sizes. Older versions could leave a cut-off file behind that must not count. */
    companion object {
        const val MIN_ENCODER_BYTES = 100_000_000L
        const val MIN_DECODER_BYTES = 235_000_000L
        const val MIN_TOKENS_BYTES = 700_000L
        const val MIN_VAD_BYTES = 2_000_000L
    }
}

private class SttDownloadItem(val url: String, val target: File, val label: String, val minBytes: Long)

data class SttDownloadState(
    val isDownloading: Boolean = false,
    val currentFileLabel: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null
)

/**
 * Manages the dedicated local Korean Whisper Small int8 + Silero VAD v5 bundle
 * for fast, accurate Korean transcription with exact speech-boundary timestamps.
 */
class LocalSttManager(private val context: Context) {

    companion object {
        private const val WHISPER_ENCODER_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-encoder.int8.onnx"
        private const val WHISPER_DECODER_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-decoder.int8.onnx"
        private const val WHISPER_TOKENS_URL =
            "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-tokens.txt"
        private const val SILERO_VAD_URL =
            "https://huggingface.co/csukuangfj/vad/resolve/main/silero_vad_v5.onnx"
        const val ESTIMATED_TOTAL_BYTES = 377_798_428L
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _downloadState = MutableStateFlow(SttDownloadState())
    val downloadState: StateFlow<SttDownloadState> = _downloadState.asStateFlow()

    fun vadDir(): File = File(context.filesDir, "stt_models/vad").apply { mkdirs() }
    fun whisperDir(): File = File(context.filesDir, "stt_models/whisper_small").apply { mkdirs() }

    fun packFiles(): SttPackFiles {
        val wDir = whisperDir()
        // Reuse existing silero_vad_v5.onnx from prior sensevoice folder if present
        val legacyVad = File(context.filesDir, "stt_models/sensevoice/silero_vad_v5.onnx")
        val targetVad = File(vadDir(), "silero_vad_v5.onnx")
        if (!targetVad.exists() && legacyVad.length() >= SttPackFiles.MIN_VAD_BYTES) {
            legacyVad.copyTo(targetVad, overwrite = true)
        }
        return SttPackFiles(
            encoderFile = File(wDir, "small-encoder.int8.onnx"),
            decoderFile = File(wDir, "small-decoder.int8.onnx"),
            tokensFile = File(wDir, "small-tokens.txt"),
            vadFile = targetVad
        )
    }

    suspend fun downloadPack(onReady: suspend () -> Unit) = withContext(Dispatchers.IO) {
        // Remove obsolete SenseVoice bundle if still on disk
        File(context.filesDir, "stt_models/sensevoice").deleteRecursively()

        val files = packFiles()
        if (files.isReady) {
            _downloadState.value = SttDownloadState()
            onReady()
            return@withContext
        }

        val items = listOf(
            SttDownloadItem(SILERO_VAD_URL, files.vadFile, "Silero VAD v5 (음성 구간 감지기)", SttPackFiles.MIN_VAD_BYTES),
            SttDownloadItem(WHISPER_TOKENS_URL, files.tokensFile, "Whisper 한국어 토큰 사전", SttPackFiles.MIN_TOKENS_BYTES),
            SttDownloadItem(WHISPER_ENCODER_URL, files.encoderFile, "Whisper Small 인코더 (107 MB)", SttPackFiles.MIN_ENCODER_BYTES),
            SttDownloadItem(WHISPER_DECODER_URL, files.decoderFile, "Whisper Small 디코더 (250 MB)", SttPackFiles.MIN_DECODER_BYTES)
        )

        var completedOffset = 0L
        _downloadState.value = SttDownloadState(
            isDownloading = true,
            currentFileLabel = "다운로드 준비 중...",
            downloadedBytes = 0L,
            totalBytes = ESTIMATED_TOTAL_BYTES
        )

        try {
            for (item in items) {
                if (item.target.length() < item.minBytes) {
                    client.downloadModel(item.url, item.target) { copied, _ ->
                        _downloadState.value = SttDownloadState(
                            isDownloading = true,
                            currentFileLabel = item.label,
                            downloadedBytes = completedOffset + copied,
                            totalBytes = ESTIMATED_TOTAL_BYTES
                        )
                    }
                }
                completedOffset += item.target.length()
            }
            _downloadState.value = SttDownloadState()
            onReady()
        } catch (e: CancellationException) {
            _downloadState.value = SttDownloadState()
            throw e
        } catch (e: Throwable) {
            _downloadState.value = SttDownloadState(error = e.message ?: "STT 다운로드 오류")
        }
    }

    fun deletePack() {
        whisperDir().deleteRecursively()
        vadDir().deleteRecursively()
    }
}
