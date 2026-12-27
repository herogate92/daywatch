package io.daywatch.app.domain

import io.daywatch.app.data.db.NoteWithTodos
import io.daywatch.app.data.db.TodoItemEntity

/** Turns notes and to-dos into Markdown that apps such as Obsidian show as checklists. */
internal object NoteMarkdown {

    /** Open to-dos grouped by the note they came from, or null when there is nothing left to do. */
    fun openTodos(notes: List<NoteWithTodos>): String? {
        val groups = notes.mapNotNull { note ->
            note.todos.filter { !it.isCompleted }.takeIf { it.isNotEmpty() }?.let { note to it }
        }
        if (groups.isEmpty()) return null
        return buildString {
            append("# 남은 할 일\n")
            for ((note, todos) in groups) {
                append("\n## ${oneLine(note.note.title)} (${note.note.dayKey})\n\n")
                todos.sortedBy { it.createdAtMs }.forEach { append(checklistLine(it)) }
            }
        }
    }

    fun note(note: NoteWithTodos): String = buildString {
        append("# ${oneLine(note.note.title)}\n\n${note.note.dayKey}\n")
        if (note.note.summary.isNotBlank()) append("\n${note.note.summary.trim()}\n")

        val keyPoints = note.note.keyPointsJoined.lines().filter { it.isNotBlank() }
        if (keyPoints.isNotEmpty()) {
            append("\n## 핵심\n\n")
            keyPoints.forEach { append("- ${it.trim()}\n") }
        }
        if (note.todos.isNotEmpty()) {
            append("\n## 할 일\n\n")
            note.todos.sortedBy { it.createdAtMs }.forEach { append(checklistLine(it)) }
        }
    }

    private fun checklistLine(todo: TodoItemEntity): String =
        "- [${if (todo.isCompleted) "x" else " "}] ${oneLine(todo.content)}\n"

    // A line break inside an item would end the checklist entry
    private fun oneLine(text: String): String = text.trim().replace(Regex("\\s+"), " ")
}
