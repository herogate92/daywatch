package io.daywatch.app.domain

import io.daywatch.app.data.db.NoteEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NoteEditsTest {

    private val digest = ConversationDigest("새 제목", "새 요약", listOf("새 핵심"), listOf("할 일"), createNote = false)

    private fun note(edited: Boolean) = NoteEntity(
        id = "n", conversationId = "c", title = "내 제목", summary = "내 요약",
        keyPointsJoined = "하나\n둘", dayKey = "2026-12-28", createdAtMs = 0L, isUserEdited = edited
    )

    @Test
    fun textTheUserWroteSurvivesSummarizingAgain() {
        val kept = NoteEdits.keepUserText(digest, note(edited = true))
        assertEquals("내 제목", kept.title)
        assertEquals("내 요약", kept.summary)
        assertEquals(listOf("하나", "둘"), kept.keyPoints)
        assertEquals("New to-dos are still picked up", listOf("할 일"), kept.todos)
        assertEquals("An edited note must not disappear", true, kept.createNote)
    }

    @Test
    fun anUntouchedNoteIsReplaced() {
        assertSame(digest, NoteEdits.keepUserText(digest, note(edited = false)))
        assertSame(digest, NoteEdits.keepUserText(digest, null))
    }

    @Test
    fun keyPointsAreOnePerLineWithoutTypedBullets() {
        assertEquals("첫째\n둘째\n-3도까지 내려감", NoteEdits.cleanKeyPoints("• 첫째\n\n  - 둘째 \n-3도까지 내려감\n-\n"))
    }
}
