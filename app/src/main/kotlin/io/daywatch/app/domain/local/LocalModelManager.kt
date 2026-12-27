package io.daywatch.app.domain.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

data class LocalModelPreset(
    val id: String,
    val displayName: String,
    val description: String,
    val fileName: String,
    val sizeLabel: String,
    val downloadUrl: String,
    val supportsAudio: Boolean
)

data class ModelDownloadState(
    val isDownloading: Boolean = false,
    val activePresetId: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null
)

object LocalModelCatalog {
    val presets = listOf(
        LocalModelPreset(
            id = "qwen3_1_7b",
            displayName = "Qwen3 1.7B (요약·질문 추천)",
            description = "가볍고 빠른 한국어 대화 요약 및 질의응답 모델",
            fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            sizeLabel = "932 MB",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            supportsAudio = false
        ),
        LocalModelPreset(
            id = "gemma4_e2b",
            displayName = "Gemma 4 E2B (음성 전사+요약)",
            description = "음성 파일 직접 전사(STT)까지 지원하는 멀티모달 모델",
            fileName = "gemma-4-E2B-it.litertlm",
            sizeLabel = "2.41 GB",
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            supportsAudio = true
        )
    )
}

class LocalModelManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _downloadState = MutableStateFlow(ModelDownloadState())
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    private var downloadJob: Job? = null

    fun modelsDir(): File = File(context.filesDir, "models").apply { mkdirs() }

    fun listInstalledModels(): List<File> {
        return modelsDir()
            .listFiles { f -> f.isFile && (f.name.endsWith(".litertlm") || f.name.endsWith(".task")) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    suspend fun downloadPreset(
        preset: LocalModelPreset,
        onCompleted: suspend (File, Boolean) -> Unit
    ) = withContext(Dispatchers.IO) {
        val target = File(modelsDir(), preset.fileName)
        if (target.exists() && target.length() > 10_000_000L) {
            _downloadState.value = ModelDownloadState()
            onCompleted(target, preset.supportsAudio)
            return@withContext
        }

        val partFile = File(modelsDir(), "${preset.fileName}.part")
        _downloadState.value = ModelDownloadState(
            isDownloading = true,
            activePresetId = preset.id
        )

        try {
            val request = Request.Builder().url(preset.downloadUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("다운로드 실패 (HTTP ${response.code})")
                }
                val body = response.body ?: error("응답 본문이 비어 있습니다.")
                val total = body.contentLength().coerceAtLeast(0L)
                var copied = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var lastUiUpdate = 0L
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            copied += read
                            val now = System.currentTimeMillis()
                            if (now - lastUiUpdate >= 250L) {
                                lastUiUpdate = now
                                _downloadState.value = ModelDownloadState(
                                    isDownloading = true,
                                    activePresetId = preset.id,
                                    downloadedBytes = copied,
                                    totalBytes = total
                                )
                            }
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!partFile.renameTo(target)) {
                error("모델 파일 저장에 실패했습니다.")
            }
            _downloadState.value = ModelDownloadState()
            onCompleted(target, preset.supportsAudio)
        } catch (e: CancellationException) {
            partFile.delete()
            _downloadState.value = ModelDownloadState()
            throw e
        } catch (e: Throwable) {
            partFile.delete()
            _downloadState.value = ModelDownloadState(error = e.message ?: "다운로드 중 오류가 발생했어요.")
        }
    }

    suspend fun importFromUri(uri: Uri): Pair<File, Boolean>? = withContext(Dispatchers.IO) {
        val rawName = resolveDisplayName(uri) ?: "imported_model.litertlm"
        val cleanName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(modelsDir(), cleanName)
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: error("파일을 열 수 없습니다.")
            val isAudio = cleanName.contains("gemma-4", ignoreCase = true) ||
                cleanName.contains("gemma-3n", ignoreCase = true)
            dest to isAudio
        }.getOrNull()
    }

    fun deleteModel(file: File) {
        file.delete()
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }
}
