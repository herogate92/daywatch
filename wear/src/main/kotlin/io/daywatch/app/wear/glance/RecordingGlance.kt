package io.daywatch.app.wear.glance

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import io.daywatch.app.shared.WatchRecordingState
import io.daywatch.app.wear.tile.DaywatchTileService

/**
 * What the tile and the watch face say about recording. Resting in silence still counts as [ON]:
 * the session goes on by itself, and the watch face should not be redrawn at every pause in a talk.
 */
internal enum class RecordingGlance(val shortText: String, val longText: String) {
    OFF("녹음", "하루지기 녹음 열기"),
    ON("녹음 중", "하루지기 녹음 중"),
    PAUSED("멈춤", "하루지기 녹음 일시 정지");

    companion object {
        private const val TAG = "RecordingGlance"

        fun of(state: WatchRecordingState): RecordingGlance = when (state) {
            WatchRecordingState.IDLE -> OFF
            WatchRecordingState.RECORDING, WatchRecordingState.PAUSED_SILENCE -> ON
            WatchRecordingState.PAUSED_MANUAL, WatchRecordingState.PAUSED_OFF_BODY -> PAUSED
        }

        /** Asks the watch to draw the tile and the watch face shortcut again. */
        fun refresh(context: Context) {
            // Recording must go on even when the watch face cannot be reached
            runCatching {
                ComplicationDataSourceUpdateRequester
                    .create(context, ComponentName(context, RecordingComplicationService::class.java))
                    .requestUpdateAll()
                TileService.getUpdater(context).requestUpdate(DaywatchTileService::class.java)
            }.onFailure { Log.w(TAG, "Could not refresh the tile or watch face", it) }
        }
    }
}
