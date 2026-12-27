package io.daywatch.app.domain

import io.daywatch.app.data.db.NoteEntity

/** Rules for notes the user rewrote by hand. */
internal object NoteEdits {

    /** Summarizing a conversation again must not replace a title, summary, or key points the user wrote. */
    fun keepUserText(digest: ConversationDigest, previous: NoteEntity?): ConversationDigest {
        if (previous == null || !previous.isUserEdited) return digest
        return digest.copy(
            title = previous.title,
            summary = previous.summary,
            keyPoints = previous.keyPointsJoined.lines().filter { it.isNotBlank() },
            createNote = true
        )
    }

    /** One key point per line. A bullet the user typed is dropped because the app draws its own. */
    fun cleanKeyPoints(text: String): String = text.lines()
        .map { it.trim().replaceFirst(BULLET, "") }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

    private val BULLET = Regex("""^[•·*-](\s+|$)""")
}
