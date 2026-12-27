package io.daywatch.app.wear.sync

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import io.daywatch.app.shared.AacTranscoder
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.RecordingChunkMeta
import io.daywatch.app.shared.WatchStatusSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Queues completed audio chunks locally on the Galaxy Watch and streams them
 * to the paired Android phone over Wear OS ChannelClient with duplicate-send protection.
 */
object WatchSyncManager {
    private const val TAG = "DaywatchWatchSync"
    private const val WORK_NAME = "daywatch_watch_sync"
    private const val IN_FLIGHT_RETRY_MS = 45_000L
    private const val ACK_WAIT_MS = 15_000L
    private val json = Json { ignoreUnknownKeys = true }

    private val syncMutex = Mutex()
    private val inFlightSentAtMs = ConcurrentHashMap<String, Long>()

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _connectedPhoneName = MutableStateFlow<String?>(null)
    val connectedPhoneName: StateFlow<String?> = _connectedPhoneName.asStateFlow()

    fun pendingDir(context: Context): File =
        File(context.filesDir, "pending_chunks").apply { mkdirs() }

    fun savePendingChunk(context: Context, wavFile: File, meta: RecordingChunkMeta) {
        val dir = pendingDir(context)
        val targetWav = File(dir, "${meta.chunkId}.wav")
        val targetMeta = File(dir, "${meta.chunkId}.meta.json")
        if (wavFile.absolutePath != targetWav.absolutePath) {
            // Runs on the capture loop: a rename is instant, copying minutes of audio is not
            if (!wavFile.renameTo(targetWav)) {
                wavFile.copyTo(targetWav, overwrite = true)
                wavFile.delete()
            }
        }
        targetMeta.writeText(json.encodeToString(meta))
        refreshPendingCount(context)
        enqueueSync(context)
    }

    fun refreshPendingCount(context: Context): Int {
        val count = pendingDir(context)
            .listFiles { _, name -> name.endsWith(".meta.json") }
            ?.size ?: 0
        _pendingCount.value = count
        return count
    }

    fun enqueueSync(context: Context, delaySeconds: Long = 0L) {
        val builder = OneTimeWorkRequestBuilder<SyncWorker>()
        if (delaySeconds > 0L) {
            builder.setInitialDelay(delaySeconds, TimeUnit.SECONDS)
        }
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME,
            ExistingWorkPolicy.KEEP,
            builder.build()
        )
    }

    suspend fun syncAllPending(context: Context): Boolean = syncMutex.withLock {
        val dir = pendingDir(context)
        // Compress even while the phone is away, so waiting recordings take less space
        compressPending(dir)

        refreshPendingCount(context)
        val nodes = runCatching {
            Wearable.getNodeClient(context).connectedNodes.await()
        }.getOrElse {
            Log.w(TAG, "Failed to query connected nodes", it)
            emptyList()
        }

        val targetNode = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
        _connectedPhoneName.value = targetNode?.displayName
        if (targetNode == null) {
            return@withLock listPendingMeta(dir).isEmpty()
        }

        val channelClient = Wearable.getChannelClient(context)
        var allSucceeded = true
        val visited = mutableSetOf<String>()

        while (true) {
            // Look again after every send: chunks finished meanwhile cannot start a second worker
            val metaFile = listPendingMeta(dir).firstOrNull { it.name !in visited } ?: break
            visited += metaFile.name
            val chunkId = metaFile.name.removeSuffix(".meta.json")
            val audioFile = compressChunk(dir, chunkId)
            if (audioFile == null) {
                metaFile.delete()
                inFlightSentAtMs.remove(chunkId)
                continue
            }

            // Skip if streamed recently and still awaiting phone ACK
            val lastSent = inFlightSentAtMs[chunkId]
            if (lastSent != null && System.currentTimeMillis() - lastSent < IN_FLIGHT_RETRY_MS) {
                continue
            }

            val storedMeta = runCatching {
                json.decodeFromString(RecordingChunkMeta.serializer(), metaFile.readText())
            }.getOrNull()
            if (storedMeta == null) {
                Log.w(TAG, "Skipping $chunkId, its details are unreadable")
                continue
            }

            try {
                val meta = storedMeta.copy(audioFormat = audioFile.extension, audioBytes = audioFile.length())
                val metaBytes = json.encodeToString(meta).toByteArray(Charsets.UTF_8)
                val channel = channelClient.openChannel(
                    targetNode.id,
                    DaywatchProtocol.PATH_AUDIO_CHANNEL
                ).await()

                val outputStream = channelClient.getOutputStream(channel).await()
                outputStream.use { rawOut ->
                    val dataOut = DataOutputStream(rawOut)
                    dataOut.writeInt(metaBytes.size)
                    dataOut.write(metaBytes)
                    audioFile.inputStream().use { input ->
                        input.copyTo(dataOut, bufferSize = 16 * 1024)
                    }
                    dataOut.flush()
                }
                channelClient.close(channel).await()
                inFlightSentAtMs[chunkId] = System.currentTimeMillis()
                Log.i(TAG, "Streamed chunk $chunkId (${audioFile.extension}, ${audioFile.length()} bytes)")
            } catch (e: Exception) {
                Log.w(TAG, "Failed streaming chunk $chunkId", e)
                allSucceeded = false
                break
            }
        }

        // The phone only acknowledges complete files, so ask WorkManager to retry the ones it did not
        val deadline = System.currentTimeMillis() + ACK_WAIT_MS
        while (allSucceeded && inFlightSentAtMs.isNotEmpty() && System.currentTimeMillis() < deadline) {
            delay(250L)
        }

        val remaining = refreshPendingCount(context)
        return@withLock allSucceeded && remaining == 0
    }

    private fun listPendingMeta(dir: File): List<File> =
        dir.listFiles { _, name -> name.endsWith(".meta.json") }
            ?.sortedBy { it.lastModified() }
            ?: emptyList()

    private fun compressPending(dir: File) {
        for (metaFile in listPendingMeta(dir)) {
            compressChunk(dir, metaFile.name.removeSuffix(".meta.json"))
        }
    }

    /**
     * Returns the audio to send for [chunkId]: AAC when it could be compressed, otherwise the original
     * WAV, or null when there is no audio. The WAV is only removed once the AAC file is complete.
     */
    private fun compressChunk(dir: File, chunkId: String): File? {
        val wav = File(dir, "$chunkId.${DaywatchProtocol.AUDIO_FORMAT_WAV}")
        val m4a = File(dir, "$chunkId.${DaywatchProtocol.AUDIO_FORMAT_M4A}")
        if (m4a.exists()) {
            wav.delete()
            return m4a
        }
        if (!wav.exists()) return null

        val partial = File(dir, "$chunkId.part")
        return try {
            val startedAt = System.currentTimeMillis()
            val wavBytes = wav.length()
            AacTranscoder.encodeWavToM4a(wav, partial)
            check(partial.renameTo(m4a)) { "Could not rename compressed chunk" }
            wav.delete()
            Log.i(TAG, "Compressed $chunkId: $wavBytes to ${m4a.length()} bytes in ${System.currentTimeMillis() - startedAt} ms")
            m4a
        } catch (e: Exception) {
            Log.w(TAG, "Could not compress $chunkId, sending WAV", e)
            partial.delete()
            wav
        }
    }

    fun markAcked(context: Context, chunkId: String) {
        inFlightSentAtMs.remove(chunkId)
        val dir = pendingDir(context)
        File(dir, "$chunkId.${DaywatchProtocol.AUDIO_FORMAT_WAV}").delete()
        File(dir, "$chunkId.${DaywatchProtocol.AUDIO_FORMAT_M4A}").delete()
        File(dir, "$chunkId.meta.json").delete()
        refreshPendingCount(context)
    }

    suspend fun publishWatchStatus(context: Context, snapshot: WatchStatusSnapshot) {
        runCatching {
            val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val battery = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            val enriched = snapshot.copy(
                batteryPercent = battery,
                watchModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                pendingUploadCount = refreshPendingCount(context),
                updatedAtEpochMs = System.currentTimeMillis()
            )
            val request = PutDataMapRequest.create(DaywatchProtocol.PATH_WATCH_STATUS).apply {
                dataMap.putString("payload", json.encodeToString(enriched))
            }.asPutDataRequest().setUrgent()

            Wearable.getDataClient(context).putDataItem(request).await()
        }.onFailure {
            Log.d(TAG, "Status publish skipped (no phone or Play Services)", it)
        }
    }
}
