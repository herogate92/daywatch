package io.daywatch.app.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Switch
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import io.daywatch.app.shared.WatchRecordingState
import io.daywatch.app.wear.glance.RecordingGlance
import io.daywatch.app.wear.service.WatchRecordingService
import io.daywatch.app.wear.sync.WatchSyncManager
import io.daywatch.app.wear.ui.DaywatchWearTheme
import io.daywatch.app.wear.ui.WearPalette
import java.util.Locale

class WearMainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_AUTO_START = "extra_auto_start"
    }

    private var autoStartSignal by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchSyncManager.refreshPendingCount(this)
        // The watch may have ended the app while it was recording, and the watch face would still say so
        RecordingGlance.refresh(this)
        if (intent?.getBooleanExtra(EXTRA_AUTO_START, false) == true) {
            autoStartSignal++
        }
        setContent {
            DaywatchWearTheme {
                DaywatchWatchApp(autoStartSignal = autoStartSignal)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_START, false)) {
            autoStartSignal++
        }
    }
}

@Composable
private fun DaywatchWatchApp(autoStartSignal: Int = 0) {
    val context = LocalContext.current
    val status by WatchRecordingService.status.collectAsStateWithLifecycle()
    val audioLevel by WatchRecordingService.audioLevel.collectAsStateWithLifecycle()
    val pendingCount by WatchSyncManager.pendingCount.collectAsStateWithLifecycle()
    val smartAutoPause by WatchRecordingService.smartAutoPause.collectAsStateWithLifecycle()
    val offBodyPause by WatchRecordingService.offBodyPause.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsToRequest = remember {
        buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.BODY_SENSORS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasMicPermission = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMicPermission) {
            WatchRecordingService.start(context)
        }
    }

    LaunchedEffect(Unit) {
        WatchSyncManager.enqueueSync(context)
    }

    LaunchedEffect(autoStartSignal) {
        if (autoStartSignal > 0 && status.state == WatchRecordingState.IDLE) {
            if (hasMicPermission) {
                WatchRecordingService.start(context)
            } else {
                permissionLauncher.launch(permissionsToRequest)
            }
        }
    }

    val listState = rememberScalingLazyListState()

    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(WearPalette.Bg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Text(
                    text = "하루지기",
                    color = WearPalette.Peach,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            item {
                StatusHeader(
                    state = status.state,
                    durationMs = status.activeDurationMs,
                    audioLevel = audioLevel
                )
            }

            item {
                PrimaryControls(
                    state = status.state,
                    onStart = {
                        if (hasMicPermission) {
                            WatchRecordingService.start(context)
                        } else {
                            permissionLauncher.launch(permissionsToRequest)
                        }
                    },
                    onPause = { WatchRecordingService.pause(context) },
                    onResume = { WatchRecordingService.resume(context) },
                    onStop = { WatchRecordingService.stop(context) }
                )
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Chip(
                    onClick = { WatchSyncManager.enqueueSync(context) },
                    label = {
                        Text(
                            text = if (pendingCount > 0) "전송 대기 ${pendingCount}건" else "폰과 동기화됨",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    secondaryLabel = {
                        Text(
                            text = if (pendingCount > 0) "탭하여 지금 전송" else "녹음 후 자동 전송",
                            maxLines = 1
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = "동기화"
                        )
                    },
                    colors = ChipDefaults.secondaryChipColors(
                        backgroundColor = WearPalette.Card,
                        contentColor = WearPalette.Cream
                    ),
                    modifier = Modifier.fillMaxWidth(0.92f)
                )
            }

            item {
                ToggleChip(
                    checked = smartAutoPause,
                    onCheckedChange = { WatchRecordingService.setSmartAutoPause(it) },
                    label = { Text("조용할 때 자동 휴식", maxLines = 1) },
                    toggleControl = {
                        Switch(checked = smartAutoPause)
                    },
                    colors = ToggleChipDefaults.toggleChipColors(
                        checkedStartBackgroundColor = WearPalette.Card,
                        checkedEndBackgroundColor = WearPalette.Card,
                        uncheckedStartBackgroundColor = WearPalette.Card,
                        uncheckedEndBackgroundColor = WearPalette.Card
                    ),
                    modifier = Modifier.fillMaxWidth(0.92f)
                )
            }

            item {
                ToggleChip(
                    checked = offBodyPause,
                    onCheckedChange = { WatchRecordingService.setOffBodyPause(it) },
                    label = { Text("미착용 시 일시정지", maxLines = 1) },
                    toggleControl = {
                        Switch(checked = offBodyPause)
                    },
                    colors = ToggleChipDefaults.toggleChipColors(
                        checkedStartBackgroundColor = WearPalette.Card,
                        checkedEndBackgroundColor = WearPalette.Card,
                        uncheckedStartBackgroundColor = WearPalette.Card,
                        uncheckedEndBackgroundColor = WearPalette.Card
                    ),
                    modifier = Modifier.fillMaxWidth(0.92f)
                )
            }
        }
    }
}

@Composable
private fun StatusHeader(
    state: WatchRecordingState,
    durationMs: Long,
    audioLevel: Float
) {
    val label = when (state) {
        WatchRecordingState.IDLE -> "탭하여 대화 기록"
        WatchRecordingState.RECORDING -> "말소리 녹음 중"
        WatchRecordingState.PAUSED_SILENCE -> "조용해서 쉬는 중"
        WatchRecordingState.PAUSED_MANUAL -> "일시 정지됨"
        WatchRecordingState.PAUSED_OFF_BODY -> "손목 미착용 휴식"
    }
    val subColor = when (state) {
        WatchRecordingState.RECORDING -> WearPalette.Coral
        WatchRecordingState.PAUSED_SILENCE -> WearPalette.Peach
        else -> WearPalette.Sub
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        WaveformBars(active = state == WatchRecordingState.RECORDING, level = audioLevel)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = formatElapsed(durationMs),
            color = WearPalette.Cream,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = subColor,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WaveformBars(active: Boolean, level: Float) {
    val factors = listOf(0.45f, 0.75f, 1.0f, 0.8f, 0.5f)
    val gradient = Brush.verticalGradient(
        listOf(WearPalette.Violet, WearPalette.Rose, WearPalette.Peach)
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(24.dp)
    ) {
        factors.forEach { factor ->
            val target = if (active) (0.2f + level * 0.8f) * factor else 0.2f
            val anim by animateFloatAsState(targetValue = target, label = "wave")
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((22f * anim).dp.coerceAtLeast(4.dp))
                    .clip(RoundedCornerShape(2.dp))
                    .background(gradient)
            )
        }
    }
}

@Composable
private fun PrimaryControls(
    state: WatchRecordingState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    if (state == WatchRecordingState.IDLE) {
        Button(
            onClick = onStart,
            colors = ButtonDefaults.buttonColors(
                backgroundColor = WearPalette.Coral,
                contentColor = WearPalette.Cream
            ),
            modifier = Modifier
                .padding(top = 4.dp)
                .size(62.dp)
                .clip(CircleShape)
        ) {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = "녹음 시작",
                modifier = Modifier.size(30.dp)
            )
        }
    } else {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp)
        ) {
            val isPaused = state == WatchRecordingState.PAUSED_MANUAL
            Button(
                onClick = if (isPaused) onResume else onPause,
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = WearPalette.Card,
                    contentColor = WearPalette.Peach
                ),
                modifier = Modifier.size(50.dp)
            ) {
                Icon(
                    imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "재개" else "일시 정지"
                )
            }

            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(
                    backgroundColor = WearPalette.Coral,
                    contentColor = WearPalette.Cream
                ),
                modifier = Modifier.size(50.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = "종료"
                )
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
