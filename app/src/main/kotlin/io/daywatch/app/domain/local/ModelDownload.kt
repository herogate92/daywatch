package io.daywatch.app.domain.local

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

private const val PROGRESS_INTERVAL_MS = 250L

/**
 * Downloads [url] to [target]. The target only appears once every byte has arrived, so a cancelled
 * or cut-off download can never be mistaken for a finished model.
 */
internal suspend fun OkHttpClient.downloadModel(
    url: String,
    target: File,
    onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit
) {
    val part = File(target.parentFile, "${target.name}.part")
    try {
        newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) error("다운로드 실패 (HTTP ${response.code})")
            val body = response.body ?: error("응답 본문이 비어 있습니다.")
            val total = body.contentLength()
            var copied = 0L
            var lastUpdate = 0L
            body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= PROGRESS_INTERVAL_MS) {
                            lastUpdate = now
                            onProgress(copied, total.coerceAtLeast(0L))
                        }
                    }
                }
            }
            if (total >= 0L && copied != total) error("모델 파일을 끝까지 받지 못했어요.")
        }
        currentCoroutineContext().ensureActive()
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) error("모델 파일 저장에 실패했습니다.")
    } finally {
        part.delete()
    }
}
