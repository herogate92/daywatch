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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class LocalModelPreset(
    val id: String,
    val displayName: String,
    val description: String,
    val fileName: String,
    val sizeLabel: String,
    val sizeBytes: Long,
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

/**
 * The links name an exact revision. The publisher replaces these files for newer LiteRT-LM versions under
 * the same name, and a newer Qwen3 file made 0.16.1 drop the whole prompt without any error. Move a revision
 * only together with the library, and check real answers afterwards.
 */
object LocalModelCatalog {
    val presets = listOf(
        LocalModelPreset(
            id = "qwen3_1_7b",
            displayName = "Qwen3 1.7B (요약·질문 추천)",
            description = "가볍고 빠른 한국어 대화 요약 및 질의응답 모델",
            fileName = "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            sizeLabel = "932 MB",
            sizeBytes = 977_184_032L,
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/73fbc3fe8271c162a603ee66f6e7ed25b6211195/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            supportsAudio = false
        ),
        LocalModelPreset(
            id = "gemma4_e2b",
            displayName = "Gemma 4 E2B (음성 전사+요약)",
            description = "음성 파일 직접 전사(STT)까지 지원하는 멀티모달 모델",
            fileName = "gemma-4-E2B-it.litertlm",
            sizeLabel = "2.41 GB",
            sizeBytes = 2_588_147_712L,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/0cf3bf1bda4b23e529296ca85ea8ba97807e027c/gemma-4-E2B-it.litertlm",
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
        if (target.length() >= preset.sizeBytes / 10 * 9) {
            _downloadState.value = ModelDownloadState()
            onCompleted(target, preset.supportsAudio)
            return@withContext
        }

        _downloadState.value = ModelDownloadState(
            isDownloading = true,
            activePresetId = preset.id
        )

        try {
            client.downloadModel(preset.downloadUrl, target) { copied, total ->
                _downloadState.value = ModelDownloadState(
                    isDownloading = true,
                    activePresetId = preset.id,
                    downloadedBytes = copied,
                    totalBytes = total
                )
            }
            _downloadState.value = ModelDownloadState()
            onCompleted(target, preset.supportsAudio)
        } catch (e: CancellationException) {
            _downloadState.value = ModelDownloadState()
            throw e
        } catch (e: Throwable) {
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
