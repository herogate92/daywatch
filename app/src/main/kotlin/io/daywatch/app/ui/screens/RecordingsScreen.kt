package io.daywatch.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.daywatch.app.data.db.ConversationWithSegments
import io.daywatch.app.media.PlaybackState
import io.daywatch.app.ui.theme.DaywatchColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordingsScreen(
    conversations: List<ConversationWithSegments>,
    onOpenConversation: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(conversations, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) conversations
        else conversations.filter { conv ->
            conv.conversation.title.contains(q, ignoreCase = true) ||
                conv.conversation.summary.contains(q, ignoreCase = true) ||
                conv.segments.any { it.text.contains(q, ignoreCase = true) }
        }
    }

    val dateFmt = SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "기록 · 대화별 글과 음성",
                color = DaywatchColors.Peach,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("대화 제목이나 문장으로 찾기", color = DaywatchColors.Faint) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = DaywatchColors.Sub) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = DaywatchColors.Surface,
                    unfocusedContainerColor = DaywatchColors.Surface,
                    focusedBorderColor = DaywatchColors.Peach,
                    unfocusedBorderColor = DaywatchColors.Border,
                    focusedTextColor = DaywatchColors.Cream,
                    unfocusedTextColor = DaywatchColors.Cream
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        items(filtered, key = { it.conversation.id }) { item ->
            val conv = item.conversation
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
                    .clickable { onOpenConversation(conv.id) }
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = conv.title,
                        color = DaywatchColors.Cream,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${(conv.durationMs / 1000L).coerceAtLeast(1L)}초",
                        color = DaywatchColors.Peach,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${dateFmt.format(Date(conv.startedAtMs))} · ${conv.sourceDevice}" +
                        (conv.avgHeartRateBpm?.let { " · ${it} bpm" } ?: ""),
                    color = DaywatchColors.Faint,
                    fontSize = 12.sp
                )
                if (conv.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = conv.summary,
                        color = DaywatchColors.Sub,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }
            }
        }
    }
}

@Composable
fun ConversationDetailScreen(
    item: ConversationWithSegments?,
    playbackState: PlaybackState,
    onBack: () -> Unit,
    onPlaySegment: (filePath: String?, startMs: Long, segmentId: String) -> Unit,
    onDeleteAudioOnly: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onReprocess: (String) -> Unit = {}
) {
    if (item == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DaywatchColors.Bg),
            contentAlignment = Alignment.Center
        ) {
            Text("대화를 찾을 수 없어요.", color = DaywatchColors.Sub)
        }
        return
    }

    val conv = item.conversation
    val sortedSegments = item.segments.sortedBy { it.startMs }
    val dateFmt = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "뒤로",
                        tint = DaywatchColors.Cream
                    )
                }
                Text(
                    text = "대화 기록",
                    color = DaywatchColors.Peach,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    onDeleteConversation(conv.id)
                    onBack()
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "대화 삭제",
                        tint = DaywatchColors.Coral
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DaywatchColors.Surface)
                    .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
                    .padding(18.dp)
            ) {
                Text(
                    text = conv.title,
                    color = DaywatchColors.Cream,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${dateFmt.format(Date(conv.startedAtMs))} · ${conv.sourceDevice} · " +
                        when (conv.processingMode) {
                            "SERVER_API" -> "서버 AI"
                            "LOCAL_LITERT" -> "로컬 AI (LiteRT-LM)"
                            else -> "기기 내 처리"
                        },
                    color = DaywatchColors.Faint,
                    fontSize = 12.sp
                )
                if (conv.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = conv.summary,
                        color = DaywatchColors.Sub,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                }
                if (conv.audioFilePath != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onReprocess(conv.id) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("AI로 다시 정리", color = DaywatchColors.Cream, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { onDeleteAudioOnly(conv.id) },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("녹음만 지우기", color = DaywatchColors.Peach, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "문장을 탭하면 그 부분부터 재생돼요",
                color = DaywatchColors.Faint,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        items(sortedSegments, key = { it.id }) { seg ->
            val isPlayingThis = playbackState.activeSegmentId == seg.id && playbackState.isPlaying
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isPlayingThis) DaywatchColors.SurfaceElevated else DaywatchColors.Surface)
                    .border(
                        width = 1.dp,
                        color = if (isPlayingThis) DaywatchColors.Peach else DaywatchColors.Border,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onPlaySegment(conv.audioFilePath, seg.startMs, seg.id) }
                    .padding(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = if (isPlayingThis) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                    contentDescription = "재생",
                    tint = if (conv.audioFilePath != null) DaywatchColors.Peach else DaywatchColors.Faint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatOffset(seg.startMs),
                        color = DaywatchColors.Peach,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = seg.text,
                        color = DaywatchColors.Cream,
                        fontSize = 15.sp,
                        lineHeight = 22.sp
                    )
                }
            }
        }
    }
}

private fun formatOffset(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
}
