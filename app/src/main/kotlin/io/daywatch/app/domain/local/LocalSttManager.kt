package io.daywatch.app.domain.local

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class SttPackFiles(
    val encoderFile: File,
    val decoderFile: File,
    val tokensFile: File,
    val vadFile: File
) {
    val isVadReady: Boolean
        get() = vadFile.exists() && vadFile.length() > 100_000L

    val isReady: Boolean
        get() = encoderFile.exists() && encoderFile.length() > 10_000_000L &&
            decoderFile.exists() && decoderFile.length() > 10_000_000L &&
            tokensFile.exists() && tokensFile.length() > 1_000L &&
            isVadReady

    val totalSizeMb: Long
        get() = if (!isReady) 0L
        else (encoderFile.length() + decoderFile.length() + tokensFile.length() + vadFile.length()) / (1024L * 1024L)
}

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
        private const val ESTIMATED_TOTAL_BYTES = 377_798_428L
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
        if (!targetVad.exists() && legacyVad.exists() && legacyVad.length() > 100_000L) {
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
            Triple(SILERO_VAD_URL, files.vadFile, "Silero VAD v5 (음성 구간 감지기)"),
            Triple(WHISPER_TOKENS_URL, files.tokensFile, "Whisper 한국어 토큰 사전"),
            Triple(WHISPER_ENCODER_URL, files.encoderFile, "Whisper Small 인코더 (107 MB)"),
            Triple(WHISPER_DECODER_URL, files.decoderFile, "Whisper Small 디코더 (250 MB)")
        )

        var completedOffset = 0L
        _downloadState.value = SttDownloadState(
            isDownloading = true,
            currentFileLabel = "다운로드 준비 중...",
            downloadedBytes = 0L,
            totalBytes = ESTIMATED_TOTAL_BYTES
        )

        try {
            for ((url, target, label) in items) {
                if (target.exists() && target.length() > 1000L) {
                    completedOffset += target.length()
                    continue
                }
                val part = File(target.parentFile, "${target.name}.part")
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("STT 모델 다운로드 실패 (HTTP ${resp.code})")
                    val body = resp.body ?: error("응답 본문이 비어 있습니다.")
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var fileCopied = 0L
                            var lastUpdate = 0L
                            while (isActive) {
                                val n = input.read(buf)
                                if (n == -1) break
                                out.write(buf, 0, n)
                                fileCopied += n
                                val now = System.currentTimeMillis()
                                if (now - lastUpdate >= 250L) {
                                    lastUpdate = now
                                    _downloadState.value = SttDownloadState(
                                        isDownloading = true,
                                        currentFileLabel = label,
                                        downloadedBytes = completedOffset + fileCopied,
                                        totalBytes = ESTIMATED_TOTAL_BYTES
                                    )
                                }
                            }
                            completedOffset += fileCopied
                        }
                    }
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) error("STT 파일 저장 실패: ${target.name}")
            }
            _downloadState.value = SttDownloadState()
            onReady()
        } catch (e: CancellationException) {
            whisperDir().listFiles { _, name -> name.endsWith(".part") }?.forEach { it.delete() }
            vadDir().listFiles { _, name -> name.endsWith(".part") }?.forEach { it.delete() }
            _downloadState.value = SttDownloadState()
            throw e
        } catch (e: Throwable) {
            whisperDir().listFiles { _, name -> name.endsWith(".part") }?.forEach { it.delete() }
            vadDir().listFiles { _, name -> name.endsWith(".part") }?.forEach { it.delete() }
            _downloadState.value = SttDownloadState(error = e.message ?: "STT 다운로드 오류")
        }
    }

    fun deletePack() {
        whisperDir().deleteRecursively()
        vadDir().deleteRecursively()
    }
}
