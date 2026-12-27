package io.daywatch.app.domain

import io.daywatch.app.data.db.TodoItemEntity

/** Decides which to-dos a conversation has after it is summarized again. */
internal object TodoMerger {

    /**
     * Uses the newly found [suggestions], but keeps every to-do the user wrote or changed, and keeps
     * a suggestion checked when the same to-do was already done.
     */
    fun merge(
        previous: List<TodoItemEntity>,
        suggestions: List<String>,
        noteId: String,
        conversationId: String,
        createdAtMs: Long
    ): List<TodoItemEntity> {
        val kept = previous.filter { it.isUserEdited }
        val keptContents = kept.map { it.content.trim() }.toSet()
        val completed = previous.filter { it.isCompleted }.map { it.content.trim() }.toSet()

        val suggested = suggestions
            .filter { it.trim() !in keptContents }
            .mapIndexed { index, content ->
                TodoItemEntity(
                    id = "${noteId}_todo_$index",
                    noteId = noteId,
                    conversationId = conversationId,
                    content = content,
                    isCompleted = content.trim() in completed,
                    createdAtMs = createdAtMs
                )
            }
        return suggested + kept.map { it.copy(noteId = noteId) }
    }
}
