package io.daywatch.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.daywatch.app.data.db.ConversationWithSegments
import io.daywatch.app.data.db.DailySummaryEntity
import io.daywatch.app.data.db.NoteWithTodos
import io.daywatch.app.domain.ProcessingOverview
import io.daywatch.app.domain.RecentTopicsBriefing
import io.daywatch.app.shared.DaywatchProtocol
import io.daywatch.app.shared.WatchRecordingState
import io.daywatch.app.shared.WatchStatusSnapshot
import io.daywatch.app.ui.theme.DaywatchColors
import io.daywatch.app.wear.ConnectedWatchInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    conversations: List<ConversationWithSegments>,
    notes: List<NoteWithTodos>,
    dailySummaries: List<DailySummaryEntity>,
    recentTopics: RecentTopicsBriefing?,
    isRefreshingBriefing: Boolean,
    selectedDayKey: String,
    connectedWatch: ConnectedWatchInfo?,
    watchStatus: WatchStatusSnapshot,
    isPhoneRecording: Boolean,
    phoneRecordingMs: Long,
    processing: ProcessingOverview?,
    onSelectDay: (String) -> Unit,
    onRefreshDailyBriefing: (String) -> Unit,
    onRefreshWatch: () -> Unit,
    onWatchCommand: (String) -> Unit,
    onTogglePhoneRecord: () -> Unit,
    onOpenConversation: (String) -> Unit
) {
    val todayActualKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val availableDays = (listOf(todayActualKey) + conversations.map { it.conversation.dayKey })
        .distinct()
        .sortedDescending()
    val effectiveDayKey = if (selectedDayKey in availableDays) selectedDayKey else availableDays.first()
    val activeDailySummary = dailySummaries.firstOrNull { it.dayKey == effectiveDayKey }

    val todayConversations = conversations.filter { it.conversation.dayKey == effectiveDayKey }
        .sortedBy { it.conversation.startedAtMs }
    val totalMinutes = (todayConversations.sumOf { it.conversation.durationMs } / 60_000L)
        .coerceAtLeast(if (todayConversations.isNotEmpty()) 1L else 0L)
    val openTodos = notes.flatMap { it.todos }.count { !it.isCompleted }

    val byHour = todayConversations.groupBy { it.conversation.hourOfDay }
        .toSortedMap()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            WatchControlCard(
                connectedWatch = connectedWatch,
                watchStatus = watchStatus,
                isPhoneRecording = isPhoneRecording,
                phoneRecordingMs = phoneRecordingMs,
                onRefreshWatch = onRefreshWatch,
                onWatchCommand = onWatchCommand,
                onTogglePhoneRecord = onTogglePhoneRecord
            )
        }

        if (processing != null) {
            item(key = "processing") { ProcessingCard(processing) }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    label = "오늘 대화",
                    value = "${todayConversations.size}건",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = "기록 시간",
                    value = "${totalMinutes}분",
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = "남은 할 일",
                    value = "${openTodos}개",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = "정리 · 하루 타임라인",
                    color = DaywatchColors.Peach,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "시간대별 기록",
                    color = DaywatchColors.Cream,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableDays, key = { it }) { dayKey ->
                        val label = if (dayKey == todayActualKey) "오늘 (${dayKey.substring(5)})" else dayKey.substring(5)
                        FilterChip(
                            selected = dayKey == effectiveDayKey,
                            onClick = { onSelectDay(dayKey) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = DaywatchColors.Surface,
                                labelColor = DaywatchColors.Sub,
                                selectedContainerColor = DaywatchColors.Peach,
                                selectedLabelColor = DaywatchColors.Bg
                            )
                        )
                    }
                }
            }
        }

        if (todayConversations.isNotEmpty()) {
            item {
                DailyBriefingCard(
                    dayKey = effectiveDayKey,
                    dailySummary = activeDailySummary,
                    isRefreshing = isRefreshingBriefing,
                    onRefresh = { onRefreshDailyBriefing(effectiveDayKey) }
                )
            }
        }

        if (recentTopics != null) {
            item {
                RecentTopicsCard(briefing = recentTopics)
            }
        }

        if (byHour.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(DaywatchColors.Surface)
                        .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "오늘 기록된 대화가 아직 없어요.\n갤럭시 워치 또는 위 폰 녹음 버튼으로 대화를 시작해 보세요.",
                        color = DaywatchColors.Sub,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            items(byHour.entries.toList(), key = { it.key }) { (hour, list) ->
                HourlyTimelineBlock(
                    hour = hour,
                    items = list,
                    onOpenConversation = onOpenConversation
                )
            }
        }
    }
}

/** Says that new recordings are on their way, so the timeline does not look like it lost them. */
@Composable
private fun ProcessingCard(overview: ProcessingOverview) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "새 녹음 정리 중",
                    color = DaywatchColors.Peach,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = overview.label, color = DaywatchColors.Cream, fontSize = 15.sp)
            }
            overview.percent?.let {
                Text(text = "$it%", color = DaywatchColors.Sub, fontSize = 13.sp)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        val bar = Modifier
            .fillMaxWidth()
            .height(4.dp)
        if (overview.percent != null) {
            LinearProgressIndicator(
                progress = { overview.percent / 100f },
                color = DaywatchColors.Peach,
                trackColor = DaywatchColors.SurfaceElevated,
                modifier = bar
            )
        } else {
            LinearProgressIndicator(
                color = DaywatchColors.Peach,
                trackColor = DaywatchColors.SurfaceElevated,
                modifier = bar
            )
        }
        if (overview.waitingCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${overview.waitingCount}건이 차례를 기다리고 있어요.",
                color = DaywatchColors.Faint,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun WatchControlCard(
    connectedWatch: ConnectedWatchInfo?,
    watchStatus: WatchStatusSnapshot,
    isPhoneRecording: Boolean,
    phoneRecordingMs: Long,
    onRefreshWatch: () -> Unit,
    onWatchCommand: (String) -> Unit,
    onTogglePhoneRecord: () -> Unit
) {
    val isWatchActive = watchStatus.state != WatchRecordingState.IDLE
    val watchStateLabel = when (watchStatus.state) {
        WatchRecordingState.IDLE -> "워치 대기 중"
        WatchRecordingState.RECORDING -> "워치에서 말소리 녹음 중"
        WatchRecordingState.PAUSED_SILENCE -> "주변이 조용해 자동 휴식"
        WatchRecordingState.PAUSED_MANUAL -> "워치 녹음 일시 정지"
        WatchRecordingState.PAUSED_OFF_BODY -> "손목 미착용 일시 정지"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(DaywatchColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Watch,
                    contentDescription = null,
                    tint = if (connectedWatch != null) DaywatchColors.Peach else DaywatchColors.Faint
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = connectedWatch?.displayName ?: "Galaxy Watch 연결 대기",
                    color = DaywatchColors.Cream,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = when {
                        connectedWatch == null -> "워치 앱을 실행하면 자동으로 연결돼요"
                        !connectedWatch.isWatchAppInstalled -> "워치 연결됨 · 하루지기 워치 앱 설치 필요"
                        else -> {
                            val hr = watchStatus.heartRateBpm?.let { " · ${it} bpm" } ?: ""
                            "$watchStateLabel$hr"
                        }
                    },
                    color = when {
                        isWatchActive -> DaywatchColors.Coral
                        connectedWatch != null && !connectedWatch.isWatchAppInstalled -> DaywatchColors.Peach
                        else -> DaywatchColors.Sub
                    },
                    fontSize = 13.sp
                )
            }
            IconButton(onClick = onRefreshWatch) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "워치 연결 새로고침",
                    tint = DaywatchColors.Sub
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!isWatchActive) {
                Button(
                    onClick = { onWatchCommand(DaywatchProtocol.CMD_START) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DaywatchColors.Cream,
                        contentColor = DaywatchColors.Bg
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("워치 녹음 시작", fontWeight = FontWeight.SemiBold)
                }
            } else {
                val isPaused = watchStatus.state == WatchRecordingState.PAUSED_MANUAL
                OutlinedButton(
                    onClick = {
                        onWatchCommand(if (isPaused) DaywatchProtocol.CMD_RESUME else DaywatchProtocol.CMD_PAUSE)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = DaywatchColors.Peach,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isPaused) "재개" else "일시 정지", color = DaywatchColors.Cream)
                }
                Button(
                    onClick = { onWatchCommand(DaywatchProtocol.CMD_STOP) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DaywatchColors.Coral,
                        contentColor = DaywatchColors.Cream
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("워치 종료", fontWeight = FontWeight.SemiBold)
                }
            }

            OutlinedButton(
                onClick = onTogglePhoneRecord,
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = if (isPhoneRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (isPhoneRecording) DaywatchColors.Coral else DaywatchColors.Peach,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isPhoneRecording) "${phoneRecordingMs / 1000L}s 중지" else "폰 테스트",
                    color = DaywatchColors.Cream
                )
            }
        }
    }
}

@Composable
private fun DailyBriefingCard(
    dayKey: String,
    dailySummary: DailySummaryEntity?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = DaywatchColors.Peach,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "하루 돌아보기 · ${dayKey.substring(5)}",
                color = DaywatchColors.Peach,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = DaywatchColors.Peach
                )
            } else {
                IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "하루 돌아보기 새로 만들기",
                        tint = DaywatchColors.Sub,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (dailySummary != null) {
            Text(
                text = dailySummary.summary,
                color = DaywatchColors.Cream,
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
            val highlights = dailySummary.highlightsJoined.lines().filter { it.isNotBlank() }
            if (highlights.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                highlights.forEach { h ->
                    Text(
                        text = "• $h",
                        color = DaywatchColors.Sub,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            Text(
                text = "우측 새로고침을 누르면 이 날의 대화를 묶어 하루 돌아보기 요약을 만들어요.",
                color = DaywatchColors.Sub,
                fontSize = 13.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentTopicsCard(briefing: RecentTopicsBriefing) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DaywatchColors.SurfaceElevated)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Text(
            text = "요즘 소식 · ${briefing.daySpanLabel}",
            color = DaywatchColors.Violet,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = briefing.headline,
            color = DaywatchColors.Cream,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        if (briefing.keywords.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                briefing.keywords.forEach { kw ->
                    Text(
                        text = "#$kw",
                        color = DaywatchColors.Peach,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(DaywatchColors.Surface)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Text(text = label, color = DaywatchColors.Sub, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            color = DaywatchColors.Cream,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun HourlyTimelineBlock(
    hour: Int,
    items: List<ConversationWithSegments>,
    onOpenConversation: (String) -> Unit
) {
    val hourText = if (hour < 12) "오전 ${if (hour == 0) 12 else hour}시" else "오후 ${if (hour == 12) 12 else hour - 12}시"
    val timeFmt = SimpleDateFormat("HH:mm", Locale.KOREA)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(DaywatchColors.WaveGradient)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = hourText,
                color = DaywatchColors.Peach,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "${items.size}개의 대화",
                color = DaywatchColors.Faint,
                fontSize = 12.sp
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        items.forEachIndexed { idx, item ->
            if (idx > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp)
                        .height(1.dp)
                        .background(DaywatchColors.Border)
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenConversation(item.conversation.id) }
                    .padding(vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.conversation.title,
                        color = DaywatchColors.Cream,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = timeFmt.format(Date(item.conversation.startedAtMs)),
                        color = DaywatchColors.Faint,
                        fontSize = 12.sp
                    )
                }
                if (item.conversation.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = item.conversation.summary,
                        color = DaywatchColors.Sub,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            }
        }
    }
}
