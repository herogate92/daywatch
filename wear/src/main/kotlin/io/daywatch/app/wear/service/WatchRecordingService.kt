package io.daywatch.app.wear.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import io.daywatch.app.shared.WatchRecordingState
import io.daywatch.app.shared.WatchStatusSnapshot
import io.daywatch.app.wear.R
import io.daywatch.app.wear.WearMainActivity
import io.daywatch.app.wear.glance.RecordingGlance
import io.daywatch.app.wear.audio.WatchAudioRecorder
import io.daywatch.app.wear.health.WatchHealthMonitor
import io.daywatch.app.wear.sync.WatchSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground microphone service on Galaxy Watch so conversation recording continues
 * reliably even when the screen dims or the user lowers their wrist.
 */
class WatchRecordingService : Service() {

    companion object {
        private const val CHANNEL_ID = "daywatch_watch_recording"
        private const val NOTIFICATION_ID = 1001

        private const val ACTION_START = "io.daywatch.app.wear.START"
        private const val ACTION_PAUSE = "io.daywatch.app.wear.PAUSE"
        private const val ACTION_RESUME = "io.daywatch.app.wear.RESUME"
        private const val ACTION_STOP = "io.daywatch.app.wear.STOP"

        private val _status = MutableStateFlow(WatchStatusSnapshot())
        val status: StateFlow<WatchStatusSnapshot> = _status.asStateFlow()

        private val _audioLevel = MutableStateFlow(0f)
        val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

        private val _smartAutoPause = MutableStateFlow(true)
        val smartAutoPause: StateFlow<Boolean> = _smartAutoPause.asStateFlow()

        private val _offBodyPause = MutableStateFlow(true)
        val offBodyPause: StateFlow<Boolean> = _offBodyPause.asStateFlow()

        fun setSmartAutoPause(enabled: Boolean) {
            _smartAutoPause.value = enabled
            activeInstance?.recorder?.smartAutoPause = enabled
        }

        fun setOffBodyPause(enabled: Boolean) {
            _offBodyPause.value = enabled
            activeInstance?.recorder?.pauseWhenOffBody = enabled
        }

        @Volatile
        private var activeInstance: WatchRecordingService? = null

        fun start(context: Context) {
            val intent = Intent(context, WatchRecordingService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun pause(context: Context) {
            val intent = Intent(context, WatchRecordingService::class.java).setAction(ACTION_PAUSE)
            context.startService(intent)
        }

        fun resume(context: Context) {
            val intent = Intent(context, WatchRecordingService::class.java).setAction(ACTION_RESUME)
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WatchRecordingService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var healthMonitor: WatchHealthMonitor
    private lateinit var recorder: WatchAudioRecorder
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStatusPublishMs = 0L

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureChannel()
        healthMonitor = WatchHealthMonitor(this).also { it.start() }
        recorder = WatchAudioRecorder(
            context = this,
            scope = serviceScope,
            onStateUpdate = { state, durationMs, level ->
                _audioLevel.value = level
                val snapshot = WatchStatusSnapshot(
                    state = state,
                    activeDurationMs = durationMs,
                    heartRateBpm = healthMonitor.heartRateBpm.value,
                    isOnBody = healthMonitor.isOnBody.value
                )
                val glanceChanged = RecordingGlance.of(state) != RecordingGlance.of(_status.value.state)
                _status.value = snapshot
                if (glanceChanged) RecordingGlance.refresh(applicationContext)

                val now = System.currentTimeMillis()
                if (now - lastStatusPublishMs >= 2000L || state == WatchRecordingState.IDLE) {
                    lastStatusPublishMs = now
                    updateNotification(state)
                    serviceScope.launch(Dispatchers.IO) {
                        WatchSyncManager.publishWatchStatus(applicationContext, snapshot)
                    }
                }
            },
            heartRateProvider = { healthMonitor.heartRateBpm.value },
            onBodyProvider = { healthMonitor.isOnBody.value }
        ).apply {
            smartAutoPause = _smartAutoPause.value
            pauseWhenOffBody = _offBodyPause.value
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // Do not linger idle with a wake lock if the OS restarts the service without an explicit action
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent.action) {
            ACTION_START -> {
                promoteToForeground(WatchRecordingState.RECORDING)
                acquireWakeLock()
                recorder.startSession()
            }
            ACTION_PAUSE -> {
                recorder.pauseManual()
                updateNotification(WatchRecordingState.PAUSED_MANUAL)
            }
            ACTION_RESUME -> {
                recorder.resumeManual()
                updateNotification(WatchRecordingState.RECORDING)
            }
            ACTION_STOP -> {
                recorder.stopSession()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(state: WatchRecordingState) {
        val notification = buildNotification(state)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(state: WatchRecordingState) {
        val nm = getSystemService(NotificationManager::class.java)
        if (state == WatchRecordingState.IDLE) {
            // The service reports idle once more while it shuts down, and nothing would remove a notification then
            nm.cancel(NOTIFICATION_ID)
        } else {
            nm.notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    private fun buildNotification(state: WatchRecordingState): Notification {
        val tapIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, WearMainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val statusText = when (state) {
            WatchRecordingState.RECORDING -> "말소리를 녹음하고 있어요"
            WatchRecordingState.PAUSED_SILENCE -> "주변이 조용해 자동 휴식 중"
            WatchRecordingState.PAUSED_MANUAL -> "일시 정지됨"
            WatchRecordingState.PAUSED_OFF_BODY -> "손목 미착용으로 일시 정지"
            WatchRecordingState.IDLE -> "대기 중"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_daywatch_notification)
            .setContentTitle("하루지기 녹음")
            .setContentText(statusText)
            .setOngoing(state != WatchRecordingState.IDLE)
            .setContentIntent(tapIntent)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "하루지기 워치 녹음",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Daywatch::WatchMicLock").apply {
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    override fun onDestroy() {
        activeInstance = null
        recorder.stopSession()
        healthMonitor.stop()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
