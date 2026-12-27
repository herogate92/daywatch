package io.daywatch.app.domain

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.daywatch.app.DaywatchApp
import io.daywatch.app.data.db.ConversationEntity
import io.daywatch.app.data.db.NoteEntity
import io.daywatch.app.data.db.SegmentEmbeddingEntity
import io.daywatch.app.data.db.TodoItemEntity
import io.daywatch.app.data.db.TranscriptSegmentEntity
import io.daywatch.app.shared.AacTranscoder
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.RecordingChunkMeta
import io.daywatch.app.shared.WavUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Processes newly arrived Galaxy Watch or Phone recordings into transcripts, summaries,
 * notes, and action items while enforcing the user's on-device/server & retention preferences.
 */
class ProcessRecordingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val TAG = "ProcessRecording"
        private const val MAX_DECODE_ATTEMPTS = 3
        private const val STALE_PARTIAL_MS = 3_600_000L
        // Kept as is so that work queued by an earlier version still runs
        private const val KEY_AUDIO_PATH = "wav_path"
        private const val KEY_META_JSON = "meta_json"
        private const val KEY_SOURCE_DEVICE = "source_device"
        private const val KEY_STEP = "step"
        private const val KEY_PERCENT = "percent"
        private val json = Json { ignoreUnknownKeys = true }

        fun enqueue(
            context: Context,
            audioFile: File,
            meta: RecordingChunkMeta,
            sourceDevice: String
        ) {
            val input = Data.Builder()
                .putString(KEY_AUDIO_PATH, audioFile.absolutePath)
                .putString(KEY_META_JSON, Json.encodeToString(RecordingChunkMeta.serializer(), meta))
                .putString(KEY_SOURCE_DEVICE, sourceDevice)
                .build()

            val request = OneTimeWorkRequestBuilder<ProcessRecordingWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "process_${meta.chunkId}",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        /** The recordings still being processed or waiting, for the home screen. */
        fun observeProgress(context: Context): Flow<ProcessingOverview?> =
            WorkManager.getInstance(context)
                // WorkManager tags every request with the name of its worker class
                .getWorkInfosByTagFlow(ProcessRecordingWorker::class.java.name)
                .map { infos ->
                    ProcessingOverview.of(
                        infos.filter { !it.state.isFinished }.map { info ->
                            ProcessingItem(
                                isRunning = info.state == WorkInfo.State.RUNNING,
                                step = info.progress.getString(KEY_STEP)
                                    ?.let { name -> ProcessingStep.entries.firstOrNull { it.name == name } },
                                percent = info.progress.getInt(KEY_PERCENT, -1).takeIf { it >= 0 }
                            )
                        }
                    )
                }
                .distinctUntilChanged()

        /**
         * Recovers any received .wav or .m4a files in filesDir/recordings/ that have not yet been
         * persisted to the conversations table (for instance if a prior service unbind interrupted enqueue).
         */
        suspend fun recoverOrphanRecordings(context: Context): Int {
            val app = context.applicationContext as DaywatchApp
            val dao = app.database.dao()
            val dir = File(context.filesDir, "recordings")
            dir.listFiles { _, name -> name.endsWith(".part") }
                ?.filter { System.currentTimeMillis() - it.lastModified() > STALE_PARTIAL_MS }
                ?.forEach { it.delete() }

            val audioFiles = dir.listFiles { _, name -> name.endsWith(".wav") || name.endsWith(".m4a") }
                ?.sortedBy { it.lastModified() }
                ?: return 0

            var enqueued = 0
            for (audio in audioFiles) {
                val chunkId = audio.nameWithoutExtension
                if (audio.length() <= 44L) {
                    audio.delete()
                    continue
                }
                if (dao.getConversation(chunkId) != null) continue

                val metaFile = File(dir, "$chunkId.meta.json")
                val meta = if (metaFile.exists()) {
                    runCatching {
                        json.decodeFromString(RecordingChunkMeta.serializer(), metaFile.readText())
                    }.getOrNull()
                } else null

                val durationMs = (if (isCompressed(audio)) AacTranscoder.durationMs(audio) else WavUtils.estimateDurationMs(audio))
                    .coerceAtLeast(1000L)
                val endedAt = audio.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                val resolvedMeta = meta ?: RecordingChunkMeta(
                    chunkId = chunkId,
                    sessionId = chunkId.substringBeforeLast('_'),
                    chunkIndex = chunkId.substringAfterLast('_', "0").toIntOrNull() ?: 0,
                    startedAtEpochMs = (endedAt - durationMs).coerceAtLeast(1L),
                    endedAtEpochMs = endedAt,
                    durationMs = durationMs,
                    watchModel = if (chunkId.startsWith("phone_")) "이 폰" else "Galaxy Watch"
                )
                enqueue(context, audio, resolvedMeta, sourceDevice = resolvedMeta.watchModel)
                enqueued++
            }
            return enqueued
        }

        private fun isCompressed(file: File) = file.extension == DaywatchProtocol.AUDIO_FORMAT_M4A
    }

    private suspend fun report(step: ProcessingStep, percent: Int? = null) {
        setProgress(
            Data.Builder()
                .putString(KEY_STEP, step.name)
                .putInt(KEY_PERCENT, percent ?: -1)
                .build()
        )
    }

    override suspend fun doWork(): Result {
        report(ProcessingStep.PREPARING)
        val audioPath = inputData.getString(KEY_AUDIO_PATH) ?: return Result.failure()
        val metaJson = inputData.getString(KEY_META_JSON) ?: return Result.failure()
        val sourceDevice = inputData.getString(KEY_SOURCE_DEVICE) ?: "Galaxy Watch"

        val audioFile = File(audioPath)
        if (!audioFile.exists()) return Result.failure()

        val meta = runCatching {
            json.decodeFromString(RecordingChunkMeta.serializer(), metaJson)
        }.getOrElse { return Result.failure() }

        val app = applicationContext as DaywatchApp
        val dao = app.database.dao()
        val settings = app.settingsRepository.current()

        val transcriptionEngine = TranscriptionEngine(applicationContext)
        val intelligenceEngine = IntelligenceEngine(applicationContext)

        // The speech models read plain 16kHz WAV, so unpack compressed recordings into the cache first
        val wavFile = if (isCompressed(audioFile)) {
            val decoded = File(File(applicationContext.cacheDir, "decoded").apply { mkdirs() }, "${meta.chunkId}.wav")
            try {
                AacTranscoder.decodeToWav(audioFile, decoded)
            } catch (e: Exception) {
                Log.e(TAG, "Could not decode ${audioFile.name}", e)
                decoded.delete()
                // The recording stays on disk and is picked up again by recoverOrphanRecordings
                return if (runAttemptCount + 1 < MAX_DECODE_ATTEMPTS) Result.retry() else Result.failure()
            }
            decoded
        } else {
            audioFile
        }

        val measuredDurationMs = WavUtils.estimateDurationMs(wavFile)
        val segments = try {
            report(ProcessingStep.TRANSCRIBING)
            transcriptionEngine.transcribe(wavFile, settings) { report(ProcessingStep.TRANSCRIBING, it) }
        } finally {
            if (wavFile != audioFile) wavFile.delete()
        }
        report(ProcessingStep.SUMMARIZING)
        val freshDigest = intelligenceEngine.summarizeConversation(
            segments = segments,
            startedAtMs = meta.startedAtEpochMs,
            settings = settings
        )
        // Read after the slow part, so an edit made while it ran is kept too
        val digest = NoteEdits.keepUserText(freshDigest, dao.getNoteForConversation(meta.chunkId)?.note)

        report(ProcessingStep.SAVING)
        val cal = Calendar.getInstance().apply { timeInMillis = meta.startedAtEpochMs }
        val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(meta.startedAtEpochMs))
        val hourOfDay = cal.get(Calendar.HOUR_OF_DAY)
        val conversationId = meta.chunkId

        val durationMs = meta.durationMs.takeIf { it > 0 } ?: measuredDurationMs

        // Respect immediate deletion policy if configured (retention == 0)
        val storedAudioPath: String? = if (settings.audioRetentionDays == 0) {
            audioFile.delete()
            null
        } else {
            audioFile.absolutePath
        }
        File(audioFile.parentFile, "${meta.chunkId}.meta.json").delete()

        val conversation = ConversationEntity(
            id = conversationId,
            title = digest.title,
            startedAtMs = meta.startedAtEpochMs,
            endedAtMs = meta.endedAtEpochMs,
            durationMs = durationMs,
            dayKey = dayKey,
            hourOfDay = hourOfDay,
            summary = digest.summary,
            sourceDevice = sourceDevice,
            audioFilePath = storedAudioPath,
            processingMode = settings.processingMode.name,
            avgHeartRateBpm = if (settings.healthContextEnabled) meta.avgHeartRateBpm else null
        )

        val segmentEntities = segments.mapIndexed { idx, seg ->
            TranscriptSegmentEntity(
                id = "${conversationId}_seg_$idx",
                conversationId = conversationId,
                startMs = seg.startMs,
                endMs = seg.endMs,
                text = seg.text
            )
        }

        val nowMs = System.currentTimeMillis()
        val embeddingEntities = segmentEntities.map { seg ->
            SegmentEmbeddingEntity(
                segmentId = seg.id,
                conversationId = conversationId,
                dayKey = dayKey,
                vectorBlob = LocalSemanticIndex.embedToBlob("${digest.title} ${seg.text}"),
                updatedAtMs = nowMs
            )
        }

        // Reprocessing replaces the note, so carry over what the user checked, wrote, or changed
        val previousTodos = dao.getTodosForConversation(conversationId)

        var noteEntity: NoteEntity? = null
        var todoEntities: List<TodoItemEntity> = emptyList()
        if (digest.createNote || previousTodos.any { it.isUserEdited }) {
            val noteId = "note_${UUID.randomUUID()}"
            noteEntity = NoteEntity(
                id = noteId,
                conversationId = conversationId,
                title = digest.title,
                summary = digest.summary,
                keyPointsJoined = digest.keyPoints.joinToString("\n"),
                dayKey = dayKey,
                createdAtMs = meta.endedAtEpochMs,
                isUserEdited = digest !== freshDigest
            )
            todoEntities = TodoMerger.merge(
                previous = previousTodos,
                suggestions = digest.todos,
                noteId = noteId,
                conversationId = conversationId,
                createdAtMs = meta.endedAtEpochMs
            )
        }

        dao.saveProcessedConversation(
            conversation = conversation,
            segments = segmentEntities,
            note = noteEntity,
            todos = todoEntities,
            embeddings = embeddingEntities
        )

        // Refresh Daily Summary for this day
        val dayConvs = dao.getByDay(dayKey)
        intelligenceEngine.generateDailyBriefing(dayKey, dayConvs, settings)?.let {
            dao.upsertDailySummary(it)
        }

        // Purge expired audio files while keeping text transcripts intact
        if (settings.audioRetentionDays > 0) {
            val cutoff = System.currentTimeMillis() - settings.audioRetentionDays * 86_400_000L
            val expired = dao.getExpiredAudioConversations(cutoff)
            for (conv in expired) {
                conv.audioFilePath?.let { path -> File(path).delete() }
                dao.clearAudioPath(conv.id)
            }
        }

        return Result.success()
    }
}
