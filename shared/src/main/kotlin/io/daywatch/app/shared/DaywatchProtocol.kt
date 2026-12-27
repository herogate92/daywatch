package io.daywatch.app.shared

import kotlinx.serialization.Serializable

/**
 * Constants and wire models shared between the Galaxy Watch (:wear)
 * and Android Phone (:app) over the Wear OS Data Layer API.
 */
object DaywatchProtocol {
    const val PATH_AUDIO_CHANNEL = "/daywatch/audio_chunk"
    const val PATH_AUDIO_ACK = "/daywatch/audio_ack"
    const val PATH_WATCH_STATUS = "/daywatch/watch_status"
    const val PATH_COMMAND = "/daywatch/command"
    const val CAPABILITY_WATCH_APP = "daywatch_watch_recorder"

    const val CMD_START = "START"
    const val CMD_PAUSE = "PAUSE"
    const val CMD_RESUME = "RESUME"
    const val CMD_STOP = "STOP"
    const val CMD_PING = "PING"

    const val SAMPLE_RATE_HZ = 16000
    const val CHANNEL_COUNT = 1
    const val BITS_PER_SAMPLE = 16

    // Also used as the file extension of a recording
    const val AUDIO_FORMAT_WAV = "wav"
    const val AUDIO_FORMAT_M4A = "m4a"
}

@Serializable
enum class WatchRecordingState {
    IDLE,
    RECORDING,
    PAUSED_MANUAL,
    PAUSED_SILENCE,
    PAUSED_OFF_BODY
}

@Serializable
data class RecordingChunkMeta(
    val chunkId: String,
    val sessionId: String,
    val chunkIndex: Int,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val durationMs: Long,
    val sampleRateHz: Int = DaywatchProtocol.SAMPLE_RATE_HZ,
    val watchModel: String = "Galaxy Watch",
    val avgHeartRateBpm: Int? = null,
    val isOnBody: Boolean = true,
    val speechRatio: Float = 1f,
    val audioFormat: String = DaywatchProtocol.AUDIO_FORMAT_WAV,
    /** Size of the audio that follows, so the phone can tell a cut-off transfer. 0 when unknown. */
    val audioBytes: Long = 0L
)

@Serializable
data class WatchStatusSnapshot(
    val state: WatchRecordingState = WatchRecordingState.IDLE,
    val sessionId: String? = null,
    val activeDurationMs: Long = 0L,
    val pendingUploadCount: Int = 0,
    val batteryPercent: Int = -1,
    val heartRateBpm: Int? = null,
    val isOnBody: Boolean = true,
    val watchModel: String = "Galaxy Watch",
    val updatedAtEpochMs: Long = 0L
)
