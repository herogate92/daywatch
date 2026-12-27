package io.daywatch.app.wear

import android.util.Log
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import io.daywatch.app.domain.ProcessRecordingWorker
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.RecordingChunkMeta
import io.daywatch.app.shared.WatchStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Receives recorded audio streams and live status updates from the paired Galaxy Watch.
 */
class PhoneWearListenerService : WearableListenerService() {

    companion object {
        private const val TAG = "PhoneWearListener"
        private val json = Json { ignoreUnknownKeys = true }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != DaywatchProtocol.PATH_AUDIO_CHANNEL) return

        // Execute synchronously on WearableListenerService's background callback thread so
        // Android does not unbind and cancel the transfer before WorkManager is enqueued.
        runBlocking(Dispatchers.IO) {
            val channelClient = Wearable.getChannelClient(applicationContext)
            try {
                val inputStream = channelClient.getInputStream(channel).await()
                val (meta, audioFile) = inputStream.use { rawIn ->
                    val dataIn = DataInputStream(rawIn)
                    val metaLen = dataIn.readInt()
                    require(metaLen in 1..65_536) { "Invalid metadata length: $metaLen" }
                    val metaBytes = ByteArray(metaLen)
                    dataIn.readFully(metaBytes)
                    val meta = json.decodeFromString(
                        RecordingChunkMeta.serializer(),
                        metaBytes.toString(Charsets.UTF_8)
                    )

                    val outDir = File(filesDir, "recordings").apply { mkdirs() }
                    val isCompressed = meta.audioFormat == DaywatchProtocol.AUDIO_FORMAT_M4A
                    val extension =
                        if (isCompressed) DaywatchProtocol.AUDIO_FORMAT_M4A else DaywatchProtocol.AUDIO_FORMAT_WAV
                    val outFile = File(outDir, "${meta.chunkId}.$extension")
                    val partial = File(outDir, "${meta.chunkId}.part")
                    try {
                        val received = FileOutputStream(partial).use { out ->
                            dataIn.copyTo(out, bufferSize = 16 * 1024)
                        }
                        // A cut-off file must not be acknowledged: the watch would delete the only full copy
                        check(meta.audioBytes <= 0L || received == meta.audioBytes) {
                            "Incomplete transfer: $received of ${meta.audioBytes} bytes"
                        }
                        check(partial.renameTo(outFile)) { "Could not store ${outFile.name}" }
                    } finally {
                        partial.delete()
                    }
                    File(outDir, "${meta.chunkId}.meta.json").writeText(json.encodeToString(meta))
                    meta to outFile
                }

                ProcessRecordingWorker.enqueue(
                    context = applicationContext,
                    audioFile = audioFile,
                    meta = meta,
                    sourceDevice = meta.watchModel
                )

                // Acknowledge receipt only after file & worker are durably persisted
                Wearable.getMessageClient(applicationContext).sendMessage(
                    channel.nodeId,
                    DaywatchProtocol.PATH_AUDIO_ACK,
                    meta.chunkId.toByteArray(Charsets.UTF_8)
                ).await()

                Log.i(TAG, "Received watch chunk ${meta.chunkId} (${audioFile.extension}, ${audioFile.length()} bytes)")
            } catch (e: Exception) {
                Log.e(TAG, "Error receiving watch audio channel", e)
            } finally {
                runCatching { channelClient.close(channel).await() }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED &&
                event.dataItem.uri.path == DaywatchProtocol.PATH_WATCH_STATUS
            ) {
                val payload = DataMapItem.fromDataItem(event.dataItem)
                    .dataMap
                    .getString("payload")
                    ?: continue
                runCatching {
                    val snapshot = json.decodeFromString(WatchStatusSnapshot.serializer(), payload)
                    WatchBridgeClient.updateStatus(snapshot)
                }
            }
        }
    }
}
