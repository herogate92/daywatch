package io.daywatch.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class SegmentSearchHit(
    val segmentId: String,
    val conversationId: String,
    val conversationTitle: String,
    val startedAtMs: Long,
    val dayKey: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val audioFilePath: String?
)

@Dao
interface DaywatchDao {

    @Transaction
    @Query("SELECT * FROM conversations ORDER BY startedAtMs DESC")
    fun observeConversationsWithSegments(): Flow<List<ConversationWithSegments>>

    @Transaction
    @Query("SELECT * FROM conversations WHERE dayKey = :dayKey ORDER BY startedAtMs ASC")
    fun observeByDay(dayKey: String): Flow<List<ConversationWithSegments>>

    @Transaction
    @Query("SELECT * FROM conversations WHERE id = :id")
    fun observeConversation(id: String): Flow<ConversationWithSegments?>

    @Transaction
    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getConversation(id: String): ConversationWithSegments?

    @Transaction
    @Query("SELECT * FROM conversations WHERE dayKey = :dayKey ORDER BY startedAtMs ASC")
    suspend fun getByDay(dayKey: String): List<ConversationWithSegments>

    @Transaction
    @Query("SELECT * FROM conversations ORDER BY startedAtMs DESC")
    suspend fun getAllConversations(): List<ConversationWithSegments>

    @Transaction
    @Query("SELECT * FROM notes ORDER BY createdAtMs DESC")
    fun observeNotesWithTodos(): Flow<List<NoteWithTodos>>

    @Transaction
    @Query("SELECT * FROM notes ORDER BY createdAtMs DESC")
    suspend fun getAllNotesWithTodos(): List<NoteWithTodos>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteWithTodos(id: String): NoteWithTodos?

    @Transaction
    @Query("SELECT * FROM notes WHERE conversationId = :conversationId LIMIT 1")
    suspend fun getNoteForConversation(conversationId: String): NoteWithTodos?

    @Query("SELECT * FROM todo_items WHERE conversationId = :conversationId")
    suspend fun getTodosForConversation(conversationId: String): List<TodoItemEntity>

    @Query("SELECT * FROM daily_summaries ORDER BY dayKey DESC")
    fun observeDailySummaries(): Flow<List<DailySummaryEntity>>

    @Query("SELECT * FROM daily_summaries WHERE dayKey = :dayKey")
    suspend fun getDailySummary(dayKey: String): DailySummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailySummary(summary: DailySummaryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmbeddings(embeddings: List<SegmentEmbeddingEntity>)

    @Query("SELECT * FROM segment_embeddings WHERE dayKey BETWEEN :startDayKey AND :endDayKey")
    suspend fun getEmbeddingsInRange(startDayKey: String, endDayKey: String): List<SegmentEmbeddingEntity>

    @Query("SELECT * FROM segment_embeddings")
    suspend fun getAllEmbeddings(): List<SegmentEmbeddingEntity>

    @Query(
        """
        SELECT s.id AS segmentId, s.conversationId AS conversationId,
               c.title AS conversationTitle, c.startedAtMs AS startedAtMs,
               c.dayKey AS dayKey, s.startMs AS startMs, s.endMs AS endMs,
               s.text AS text, c.audioFilePath AS audioFilePath
        FROM transcript_segments s
        INNER JOIN conversations c ON c.id = s.conversationId
        WHERE s.text LIKE '%' || :query || '%' ESCAPE '\'
           OR c.title LIKE '%' || :query || '%' ESCAPE '\'
        ORDER BY c.startedAtMs DESC, s.startMs ASC
        LIMIT :limit
        """
    )
    suspend fun searchSegments(query: String, limit: Int = 30): List<SegmentSearchHit>

    @Query(
        """
        SELECT s.id AS segmentId, s.conversationId AS conversationId,
               c.title AS conversationTitle, c.startedAtMs AS startedAtMs,
               c.dayKey AS dayKey, s.startMs AS startMs, s.endMs AS endMs,
               s.text AS text, c.audioFilePath AS audioFilePath
        FROM transcript_segments s
        INNER JOIN conversations c ON c.id = s.conversationId
        WHERE c.dayKey BETWEEN :startDayKey AND :endDayKey
        ORDER BY c.startedAtMs DESC, s.startMs ASC
        LIMIT :limit
        """
    )
    suspend fun getSegmentsInDateRange(
        startDayKey: String,
        endDayKey: String,
        limit: Int = 400
    ): List<SegmentSearchHit>

    @Query(
        """
        SELECT s.id AS segmentId, s.conversationId AS conversationId,
               c.title AS conversationTitle, c.startedAtMs AS startedAtMs,
               c.dayKey AS dayKey, s.startMs AS startMs, s.endMs AS endMs,
               s.text AS text, c.audioFilePath AS audioFilePath
        FROM transcript_segments s
        INNER JOIN conversations c ON c.id = s.conversationId
        WHERE c.startedAtMs >= :sinceMs
        ORDER BY c.startedAtMs DESC, s.startMs ASC
        LIMIT :limit
        """
    )
    suspend fun getSegmentsSince(sinceMs: Long, limit: Int = 400): List<SegmentSearchHit>

    @Query(
        """
        SELECT s.id AS segmentId, s.conversationId AS conversationId,
               c.title AS conversationTitle, c.startedAtMs AS startedAtMs,
               c.dayKey AS dayKey, s.startMs AS startMs, s.endMs AS endMs,
               s.text AS text, c.audioFilePath AS audioFilePath
        FROM transcript_segments s
        INNER JOIN conversations c ON c.id = s.conversationId
        WHERE s.id IN (:segmentIds)
        """
    )
    suspend fun getSegmentsByIds(segmentIds: List<String>): List<SegmentSearchHit>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<TranscriptSegmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTodos(todos: List<TodoItemEntity>)

    @Transaction
    suspend fun saveProcessedConversation(
        conversation: ConversationEntity,
        segments: List<TranscriptSegmentEntity>,
        note: NoteEntity?,
        todos: List<TodoItemEntity>,
        embeddings: List<SegmentEmbeddingEntity> = emptyList()
    ) {
        insertConversation(conversation)
        insertSegments(segments)
        if (embeddings.isNotEmpty()) {
            upsertEmbeddings(embeddings)
        }
        if (note != null) {
            insertNote(note)
            if (todos.isNotEmpty()) {
                insertTodos(todos)
            }
        }
    }

    @Query(
        """
        UPDATE notes SET title = :title, summary = :summary, keyPointsJoined = :keyPointsJoined, isUserEdited = 1
        WHERE id = :noteId
        """
    )
    suspend fun updateNoteText(noteId: String, title: String, summary: String, keyPointsJoined: String): Int

    @Query("UPDATE conversations SET title = :title, summary = :summary WHERE id = :conversationId")
    suspend fun updateConversationText(conversationId: String, title: String, summary: String)

    /**
     * Saves a note the user rewrote, and shows the same title and summary on its conversation.
     * Returns false when the note no longer exists.
     */
    @Transaction
    suspend fun saveEditedNote(note: NoteEntity, embeddings: List<SegmentEmbeddingEntity>): Boolean {
        if (updateNoteText(note.id, note.title, note.summary, note.keyPointsJoined) == 0) return false
        updateConversationText(note.conversationId, note.title, note.summary)
        upsertEmbeddings(embeddings)
        return true
    }

    @Query("UPDATE todo_items SET isCompleted = :completed WHERE id = :todoId")
    suspend fun setTodoCompleted(todoId: String, completed: Boolean)

    @Query("UPDATE todo_items SET content = :content, isUserEdited = 1 WHERE id = :todoId")
    suspend fun updateTodoContent(todoId: String, content: String)

    @Query("DELETE FROM todo_items WHERE id = :todoId")
    suspend fun deleteTodo(todoId: String)

    @Query("UPDATE conversations SET audioFilePath = NULL WHERE id = :conversationId")
    suspend fun clearAudioPath(conversationId: String)

    @Query("SELECT * FROM conversations WHERE audioFilePath IS NOT NULL AND startedAtMs < :cutoffMs")
    suspend fun getExpiredAudioConversations(cutoffMs: Long): List<ConversationEntity>

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversation(conversationId: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()

    @Query("DELETE FROM daily_summaries")
    suspend fun deleteAllDailySummaries()

    @Query("SELECT COUNT(*) FROM conversations")
    suspend fun countConversations(): Int
}
