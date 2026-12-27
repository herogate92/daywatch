package io.daywatch.app.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.WatchStatusSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.Json

data class ConnectedWatchInfo(
    val nodeId: String,
    val displayName: String,
    val isNearby: Boolean,
    val isWatchAppInstalled: Boolean = false
)

sealed interface WatchCommandResult {
    data object Sent : WatchCommandResult
    data object NoWatchConnected : WatchCommandResult
    data class WatchAppMissing(val watchName: String) : WatchCommandResult
    data object SendFailed : WatchCommandResult
}

/**
 * Companion-side Wear OS client for querying connected Galaxy Watch nodes,
 * verifying whether the Daywatch Wear app is installed via CapabilityClient,
 * reading cached watch status, and sending remote start/pause/stop commands.
 */
object WatchBridgeClient {
    private val json = Json { ignoreUnknownKeys = true }

    private val _connectedWatch = MutableStateFlow<ConnectedWatchInfo?>(null)
    val connectedWatch: StateFlow<ConnectedWatchInfo?> = _connectedWatch.asStateFlow()

    private val _watchStatus = MutableStateFlow(WatchStatusSnapshot())
    val watchStatus: StateFlow<WatchStatusSnapshot> = _watchStatus.asStateFlow()

    fun updateStatus(snapshot: WatchStatusSnapshot) {
        _watchStatus.value = snapshot
    }

    suspend fun refresh(context: Context) {
        val nodes: List<Node> = runCatching {
            Wearable.getNodeClient(context).connectedNodes.await()
        }.getOrDefault(emptyList())

        val capNodes: Set<String> = runCatching {
            Wearable.getCapabilityClient(context)
                .getCapability(DaywatchProtocol.CAPABILITY_WATCH_APP, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
                .map { it.id }
                .toSet()
        }.getOrDefault(emptySet())

        val primary = nodes.firstOrNull { it.id in capNodes }
            ?: nodes.firstOrNull { it.isNearby }
            ?: nodes.firstOrNull()

        _connectedWatch.value = primary?.let {
            ConnectedWatchInfo(
                nodeId = it.id,
                displayName = it.displayName,
                isNearby = it.isNearby,
                isWatchAppInstalled = it.id in capNodes
            )
        }

        runCatching {
            val uri = Uri.parse("wear://*${DaywatchProtocol.PATH_WATCH_STATUS}")
            val buffer = Wearable.getDataClient(context).getDataItems(uri).await()
            buffer.use { items ->
                val latest = items.firstOrNull() ?: return@use
                val payload = DataMapItem.fromDataItem(latest).dataMap.getString("payload") ?: return@use
                _watchStatus.value = json.decodeFromString(WatchStatusSnapshot.serializer(), payload)
            }
        }
    }

    suspend fun sendCommand(context: Context, command: String): WatchCommandResult {
        refresh(context)
        val watch = _connectedWatch.value ?: return WatchCommandResult.NoWatchConnected
        if (!watch.isWatchAppInstalled) {
            return WatchCommandResult.WatchAppMissing(watch.displayName)
        }

        return runCatching {
            Wearable.getMessageClient(context)
                .sendMessage(watch.nodeId, DaywatchProtocol.PATH_COMMAND, command.toByteArray(Charsets.UTF_8))
                .await()
            WatchCommandResult.Sent
        }.getOrElse { WatchCommandResult.SendFailed }
    }
}
