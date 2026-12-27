package io.daywatch.app.domain

import io.daywatch.app.data.db.NoteEntity
import io.daywatch.app.data.db.NoteWithTodos
import io.daywatch.app.data.db.TodoItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoTest {

    private fun todo(id: String, content: String, done: Boolean = false, mine: Boolean = false, at: Long = 1L) =
        TodoItemEntity(id, "n1", "c1", content, done, at, mine)

    private fun note(title: String, vararg todos: TodoItemEntity) = NoteWithTodos(
        NoteEntity("n1", "c1", title, "요약입니다.", "첫째\n둘째", "2026-12-27", 1L),
        todos.toList()
    )

    @Test
    fun summarizingAgainKeepsWhatTheUserWrote() {
        val merged = TodoMerger.merge(
            previous = listOf(
                todo("a", "시안 공유"),
                todo("b", "예약 확인", done = true),
                todo("c", "우유 사기", mine = true),
                todo("d", "치과 전화", done = true, mine = true)
            ),
            suggestions = listOf("예약 확인", "회의실 잡기", "우유 사기"),
            noteId = "n2",
            conversationId = "c1",
            createdAtMs = 5L
        )

        assertEquals(listOf("예약 확인", "회의실 잡기", "우유 사기", "치과 전화"), merged.map { it.content })
        assertEquals(listOf(true, false, false, true), merged.map { it.isCompleted })
        assertEquals(listOf(false, false, true, true), merged.map { it.isUserEdited })
        assertTrue(merged.all { it.noteId == "n2" })
        assertEquals(merged.size, merged.map { it.id }.distinct().size)
    }

    @Test
    fun openTodosBecomeAChecklist() {
        val markdown = NoteMarkdown.openTodos(
            listOf(
                note("출시 회의", todo("a", "나중 일", at = 2L), todo("b", "시안\n공유"), todo("c", "끝난 일", done = true)),
                note("다 끝난 노트", todo("d", "완료", done = true))
            )
        )
        assertEquals("# 남은 할 일\n\n## 출시 회의 (2026-12-27)\n\n- [ ] 시안 공유\n- [ ] 나중 일\n", markdown)
        assertNull(NoteMarkdown.openTodos(listOf(note("다 끝난 노트", todo("d", "완료", done = true)))))
    }

    @Test
    fun noteIncludesSummaryKeyPointsAndDoneItems() {
        assertEquals(
            "# 출시 회의\n\n2026-12-27\n\n요약입니다.\n\n## 핵심\n\n- 첫째\n- 둘째\n\n## 할 일\n\n- [ ] 시안 공유\n- [x] 끝난 일\n",
            NoteMarkdown.note(note("출시 회의", todo("a", "시안 공유"), todo("c", "끝난 일", done = true, at = 2L)))
        )
    }
}
