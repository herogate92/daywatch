package io.daywatch.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import io.daywatch.app.data.db.SegmentSearchHit
import io.daywatch.app.domain.AskTurn
import io.daywatch.app.ui.AskDateFilter
import io.daywatch.app.ui.theme.DaywatchColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskScreen(
    selectedFilter: AskDateFilter,
    customDayKey: String,
    pendingQuestion: String?,
    turns: List<AskTurn>,
    onSelectFilter: (AskDateFilter) -> Unit,
    onSelectCustomDay: (String) -> Unit,
    onAsk: (String) -> Unit,
    onStartNew: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onPlayCitation: (filePath: String?, startMs: Long, segmentId: String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    // Turns whose sentences the user opened or closed by hand
    var citationsOpen by remember { mutableStateOf(emptyMap<Long, Boolean>()) }
    var showDatePicker by remember { mutableStateOf(false) }
    val dateFmt = SimpleDateFormat("M/d HH:mm", Locale.KOREA)

    if (showDatePicker) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val utcFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                timeZone = TimeZone.getTimeZone("UTC")
                            }
                            onSelectCustomDay(utcFmt.format(Date(millis)))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("선택", color = DaywatchColors.Peach)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("취소", color = DaywatchColors.Sub)
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "질문 · 로컬 의미 검색으로 찾기",
                color = DaywatchColors.Peach,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "궁금한 걸 물어보세요",
                color = DaywatchColors.Cream,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AskDateFilter.entries.forEach { filter ->
                    val selected = filter == selectedFilter
                    val label = if (filter == AskDateFilter.CUSTOM && selected) {
                        customDayKey.substring(5)
                    } else {
                        filter.label
                    }
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (filter == AskDateFilter.CUSTOM) {
                                showDatePicker = true
                            } else {
                                onSelectFilter(filter)
                            }
                        },
                        leadingIcon = if (filter == AskDateFilter.CUSTOM) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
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

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(
                        text = if (turns.isEmpty()) "예: 캠핑장 입장이 몇 시였지?" else "이어서 물어보세요. 예: 그럼 언제까지야?",
                        color = DaywatchColors.Faint
                    )
                },
                trailingIcon = {
                    IconButton(
                        onClick = {
                            onAsk(query)
                            query = ""
                        },
                        enabled = pendingQuestion == null && query.isNotBlank()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "질문하기",
                            tint = if (pendingQuestion == null) DaywatchColors.Peach else DaywatchColors.Faint
                        )
                    }
                },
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
            if (turns.isNotEmpty()) {
                Text(
                    text = "새 주제로 묻기",
                    color = DaywatchColors.Sub,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onStartNew)
                        .padding(horizontal = 4.dp, vertical = 10.dp)
                )
            }
        }

        if (turns.isEmpty() && pendingQuestion == null) {
            item {
                val quickPrompts = listOf(
                    "블루투스가 끊기면 어떻게 하기로 했지?",
                    "캠핑 텐트 대여비가 얼마였지?",
                    "회의에서 정한 마감 일정 알려줘"
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("추천 질문 (단어가 달라도 의미 벡터로 찾아요)", color = DaywatchColors.Faint, fontSize = 12.sp)
                    quickPrompts.forEach { sample ->
                        Text(
                            text = "“$sample”",
                            color = DaywatchColors.Sub,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(DaywatchColors.Surface)
                                .border(1.dp, DaywatchColors.Border, RoundedCornerShape(14.dp))
                                .clickable { onAsk(sample) }
                                .padding(14.dp)
                        )
                    }
                }
            }
        }

        pendingQuestion?.let { question ->
            item(key = "pending") {
                AnswerCard(question) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = DaywatchColors.Peach,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("기록에서 찾고 있어요", color = DaywatchColors.Sub, fontSize = 14.sp)
                    }
                }
            }
        }

        // The newest answer is right below the question box, with its sentences open
        turns.asReversed().forEachIndexed { index, turn ->
            val showCitations = citationsOpen[turn.id] ?: (index == 0)
            item(key = "turn_${turn.id}") {
                AnswerCard(turn.question) {
                    Text(
                        text = turn.answer.answer,
                        color = DaywatchColors.Cream,
                        fontSize = 15.sp,
                        lineHeight = 23.sp
                    )
                    if (turn.answer.citations.isNotEmpty()) {
                        Text(
                            text = if (showCitations) "근거 문장 접기" else "근거 문장 ${turn.answer.citations.size}개 보기",
                            color = DaywatchColors.Peach,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    citationsOpen = citationsOpen + (turn.id to !showCitations)
                                }
                                .padding(vertical = 8.dp)
                        )
                    }
                }
            }
            if (showCitations) {
                items(turn.answer.citations, key = { "${turn.id}_${it.segmentId}" }) { hit ->
                    CitationCard(
                        hit = hit,
                        dateLabel = dateFmt.format(Date(hit.startedAtMs)),
                        onOpen = { onOpenConversation(hit.conversationId) },
                        onPlay = { onPlayCitation(hit.audioFilePath, hit.startMs, hit.segmentId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AnswerCard(question: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
            .padding(18.dp)
    ) {
        Text(
            text = question,
            color = DaywatchColors.Peach,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun CitationCard(
    hit: SegmentSearchHit,
    dateLabel: String,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = hit.conversationTitle,
                color = DaywatchColors.Peach,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = dateLabel,
                color = DaywatchColors.Faint,
                fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = hit.text,
            color = DaywatchColors.Cream,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
        if (hit.audioFilePath != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(DaywatchColors.SurfaceElevated)
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = DaywatchColors.Peach,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("이 부분 녹음 듣기", color = DaywatchColors.Peach, fontSize = 12.sp)
            }
        }
    }
}
