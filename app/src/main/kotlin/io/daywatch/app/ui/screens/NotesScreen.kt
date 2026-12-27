package io.daywatch.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.daywatch.app.data.db.NoteEntity
import io.daywatch.app.data.db.NoteWithTodos
import io.daywatch.app.data.db.TodoItemEntity
import io.daywatch.app.domain.NoteMarkdown
import io.daywatch.app.ui.theme.DaywatchColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NotesScreen(
    notes: List<NoteWithTodos>,
    onToggleTodo: (todoId: String, completed: Boolean) -> Unit,
    onEditNote: (note: NoteEntity, title: String, summary: String, keyPoints: String) -> Unit,
    onAddTodo: (note: NoteEntity, content: String) -> Unit,
    onEditTodo: (todoId: String, content: String) -> Unit,
    onDeleteTodo: (todoId: String) -> Unit,
    onSaveOpenTodos: (Uri) -> Unit,
    onMessage: (String) -> Unit,
    onOpenConversation: (String) -> Unit
) {
    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA) }
    val openCount = notes.sumOf { note -> note.todos.count { !it.isCompleted } }

    var showOpenTodos by rememberSaveable { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<NoteEntity?>(null) }
    var addingTo by remember { mutableStateOf<NoteEntity?>(null) }
    var editing by remember { mutableStateOf<TodoItemEntity?>(null) }
    var deleting by remember { mutableStateOf<TodoItemEntity?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri -> uri?.let(onSaveOpenTodos) }

    val todoRow: @Composable (NoteEntity, TodoItemEntity) -> Unit = { note, todo ->
        TodoRow(
            todo = todo,
            onToggle = { onToggleTodo(todo.id, it) },
            onEdit = { editing = todo },
            onAddToCalendar = { addToCalendar(context, note, todo, onMessage) },
            onDelete = { deleting = todo }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DaywatchColors.Bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "노트 · 요약과 할 일",
                color = DaywatchColors.Peach,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "꼭 기억할 대화만 모았어요",
                color = DaywatchColors.Cream,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                ViewChip("노트", selected = !showOpenTodos) { showOpenTodos = false }
                ViewChip("남은 할 일 $openCount", selected = showOpenTodos) { showOpenTodos = true }
                Spacer(modifier = Modifier.weight(1f))
                if (showOpenTodos && openCount > 0) {
                    SmallIconButton(Icons.Rounded.SaveAlt, "남은 할 일을 파일로 저장") {
                        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        try {
                            saveLauncher.launch("하루지기 할 일 $day.md")
                        } catch (_: ActivityNotFoundException) {
                            onMessage("파일을 저장할 앱을 찾을 수 없어요.")
                        }
                    }
                    SmallIconButton(Icons.Rounded.Share, "남은 할 일 공유") {
                        NoteMarkdown.openTodos(notes)?.let { shareText(context, "남은 할 일", it) }
                    }
                }
            }
        }

        if (showOpenTodos) {
            val groups = notes.filter { note -> note.todos.any { !it.isCompleted } }
            if (groups.isEmpty()) {
                item { EmptyCard("남은 할 일이 없어요.") }
            }
            items(groups, key = { "open_${it.note.id}" }) { item ->
                Card {
                    Text(
                        text = item.note.title,
                        color = DaywatchColors.Sub,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenConversation(item.note.conversationId) }
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    item.todos.filter { !it.isCompleted }.sortedBy { it.createdAtMs }.forEach { todo ->
                        todoRow(item.note, todo)
                    }
                }
            }
        } else {
            if (notes.isEmpty()) {
                item { EmptyCard("아직 생성된 노트가 없어요.\n대화가 쌓이면 핵심 요약과 할 일이 자동으로 정리됩니다.") }
            }
            items(notes, key = { it.note.id }) { item ->
                NoteCard(
                    item = item,
                    dateLabel = dateFmt.format(Date(item.note.createdAtMs)),
                    onOpen = { onOpenConversation(item.note.conversationId) },
                    onEdit = { editingNote = item.note },
                    onShare = { shareText(context, item.note.title, NoteMarkdown.note(item)) },
                    onAddTodo = { addingTo = item.note },
                    todoRow = { todoRow(item.note, it) }
                )
            }
        }
    }

    editingNote?.let { note ->
        NoteEditDialog(
            note = note,
            onDismiss = { editingNote = null },
            onSave = { title, summary, keyPoints ->
                onEditNote(note, title, summary, keyPoints)
                editingNote = null
            }
        )
    }
    addingTo?.let { note ->
        TodoTextDialog(
            title = "할 일 추가",
            initial = "",
            onDismiss = { addingTo = null },
            onSave = {
                onAddTodo(note, it)
                addingTo = null
            }
        )
    }
    editing?.let { todo ->
        TodoTextDialog(
            title = "할 일 수정",
            initial = todo.content,
            onDismiss = { editing = null },
            onSave = {
                onEditTodo(todo.id, it)
                editing = null
            }
        )
    }
    deleting?.let { todo ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = DaywatchColors.SurfaceElevated,
            title = { Text("할 일을 삭제할까요?", color = DaywatchColors.Cream) },
            text = { Text(todo.content, color = DaywatchColors.Sub) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteTodo(todo.id)
                    deleting = null
                }) { Text("삭제", color = DaywatchColors.Coral) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("취소", color = DaywatchColors.Sub) }
            }
        )
    }
}

@Composable
private fun NoteCard(
    item: NoteWithTodos,
    dateLabel: String,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit,
    onAddTodo: () -> Unit,
    todoRow: @Composable (TodoItemEntity) -> Unit
) {
    val note = item.note
    val keyPoints = note.keyPointsJoined.lines().filter { it.isNotBlank() }

    Card {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpen)
            ) {
                Text(
                    text = note.title,
                    color = DaywatchColors.Cream,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(text = dateLabel, color = DaywatchColors.Faint, fontSize = 12.sp)
            }
            SmallIconButton(Icons.Rounded.Edit, "노트 수정", onEdit)
            SmallIconButton(Icons.Rounded.Share, "노트 공유", onShare)
        }

        if (note.summary.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = note.summary,
                color = DaywatchColors.Sub,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        if (keyPoints.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            keyPoints.forEach { point ->
                Text(
                    text = "• $point",
                    color = DaywatchColors.Cream,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        if (item.todos.isNotEmpty()) {
            Text(
                text = "할 일",
                color = DaywatchColors.Peach,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            item.todos.sortedBy { it.createdAtMs }.forEach { todoRow(it) }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAddTodo)
                .padding(vertical = 10.dp, horizontal = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = DaywatchColors.Sub,
                modifier = Modifier.size(18.dp)
            )
            Text(text = "할 일 추가", color = DaywatchColors.Sub, fontSize = 13.sp)
        }
    }
}

@Composable
private fun TodoRow(
    todo: TodoItemEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onAddToCalendar: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!todo.isCompleted) }
    ) {
        Checkbox(
            checked = todo.isCompleted,
            onCheckedChange = onToggle,
            colors = CheckboxDefaults.colors(
                checkedColor = DaywatchColors.Peach,
                checkmarkColor = DaywatchColors.Bg,
                uncheckedColor = DaywatchColors.Faint
            )
        )
        Text(
            text = todo.content,
            color = if (todo.isCompleted) DaywatchColors.Faint else DaywatchColors.Cream,
            fontSize = 14.sp,
            textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f)
        )
        Box {
            SmallIconButton(Icons.Rounded.MoreVert, "할 일 메뉴") { menuOpen = true }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(text = { Text("수정") }, onClick = {
                    menuOpen = false
                    onEdit()
                })
                DropdownMenuItem(text = { Text("캘린더에 추가") }, onClick = {
                    menuOpen = false
                    onAddToCalendar()
                })
                DropdownMenuItem(text = { Text("삭제", color = DaywatchColors.Coral) }, onClick = {
                    menuOpen = false
                    onDelete()
                })
            }
        }
    }
}

@Composable
private fun NoteEditDialog(
    note: NoteEntity,
    onDismiss: () -> Unit,
    onSave: (title: String, summary: String, keyPoints: String) -> Unit
) {
    var title by rememberSaveable { mutableStateOf(note.title) }
    var summary by rememberSaveable { mutableStateOf(note.summary) }
    var keyPoints by rememberSaveable { mutableStateOf(note.keyPointsJoined) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DaywatchColors.SurfaceElevated,
        title = { Text("노트 수정", color = DaywatchColors.Cream) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.replace("\n", " ") },
                    label = { Text("제목") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("요약") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = keyPoints,
                    onValueChange = { keyPoints = it },
                    label = { Text("핵심 (한 줄에 하나씩)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "고친 내용은 대화를 다시 정리해도 그대로 남아요.",
                    color = DaywatchColors.Faint,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(title, summary, keyPoints) }, enabled = title.isNotBlank()) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = DaywatchColors.Sub) }
        }
    )
}

@Composable
private fun TodoTextDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DaywatchColors.SurfaceElevated,
        title = { Text(title, color = DaywatchColors.Cream) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("예: 회의실 예약하기", color = DaywatchColors.Faint) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = DaywatchColors.Sub) }
        }
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(22.dp))
            .padding(18.dp)
    ) { content() }
}

@Composable
private fun EmptyCard(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(DaywatchColors.Surface)
            .border(1.dp, DaywatchColors.Border, RoundedCornerShape(20.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = message, color = DaywatchColors.Sub, fontSize = 14.sp)
    }
}

@Composable
private fun ViewChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (selected) DaywatchColors.Bg else DaywatchColors.Sub,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) DaywatchColors.Peach else DaywatchColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

@Composable
private fun SmallIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = DaywatchColors.Sub,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun shareText(context: Context, title: String, markdown: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, title)
        .putExtra(Intent.EXTRA_TEXT, markdown)
    context.startActivity(Intent.createChooser(send, null))
}

/** Opens the calendar app with the to-do filled in; the user picks the time and saves it there. */
private fun addToCalendar(
    context: Context,
    note: NoteEntity,
    todo: TodoItemEntity,
    onMessage: (String) -> Unit
) {
    val insert = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, todo.content)
        .putExtra(CalendarContract.Events.DESCRIPTION, "하루지기 노트: ${note.title}")
    try {
        context.startActivity(insert)
    } catch (_: ActivityNotFoundException) {
        onMessage("캘린더 앱을 찾을 수 없어요.")
    }
}
