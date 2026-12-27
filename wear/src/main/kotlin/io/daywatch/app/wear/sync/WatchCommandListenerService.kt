package io.daywatch.app.wear.sync

import android.content.Intent
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.wear.WearMainActivity
import io.daywatch.app.wear.service.WatchRecordingService

/**
 * Receives remote recording commands and upload ACKs from the companion Android phone.
 */
class WatchCommandListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            DaywatchProtocol.PATH_AUDIO_ACK -> {
                val chunkId = messageEvent.data.toString(Charsets.UTF_8)
                WatchSyncManager.markAcked(applicationContext, chunkId)
            }
            DaywatchProtocol.PATH_COMMAND -> {
                val cmd = messageEvent.data.toString(Charsets.UTF_8)
                when (cmd) {
                    DaywatchProtocol.CMD_START -> {
                        // Launch WearMainActivity so Android 14+/Wear OS 5 allows starting
                        // the microphone foreground service cleanly even from idle.
                        val launch = Intent(applicationContext, WearMainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(WearMainActivity.EXTRA_AUTO_START, true)
                        }
                        runCatching { startActivity(launch) }
                            .onFailure { WatchRecordingService.start(applicationContext) }
                    }
                    DaywatchProtocol.CMD_PAUSE -> WatchRecordingService.pause(applicationContext)
                    DaywatchProtocol.CMD_RESUME -> WatchRecordingService.resume(applicationContext)
                    DaywatchProtocol.CMD_STOP -> WatchRecordingService.stop(applicationContext)
                    DaywatchProtocol.CMD_PING -> WatchSyncManager.enqueueSync(applicationContext)
                }
            }
        }
    }
}
