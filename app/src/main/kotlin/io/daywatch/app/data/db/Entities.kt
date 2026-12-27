package io.daywatch.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationMs: Long,
    val dayKey: String,        // yyyy-MM-dd
    val hourOfDay: Int,        // 0..23
    val summary: String,
    val sourceDevice: String,  // e.g. "Galaxy Watch6", "이 폰"
    val audioFilePath: String?,
    val processingMode: String, // "ON_DEVICE", "LOCAL_LITERT", or "SERVER_API"
    val avgHeartRateBpm: Int? = null
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId")]
)
data class TranscriptSegmentEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val speakerLabel: String = "대화"
)

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId")]
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val title: String,
    val summary: String,
    val keyPointsJoined: String, // newline-separated bullet points
    val dayKey: String,
    val createdAtMs: Long,
    /** Rewritten by the user, so summarizing the conversation again must keep its text. */
    @ColumnInfo(defaultValue = "0") val isUserEdited: Boolean = false
)

@Entity(
    tableName = "todo_items",
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("noteId"), Index("conversationId")]
)
data class TodoItemEntity(
    @PrimaryKey val id: String,
    val noteId: String,
    val conversationId: String,
    val content: String,
    val isCompleted: Boolean = false,
    val createdAtMs: Long,
    /** Written or changed by the user, so summarizing the conversation again must not replace it. */
    @ColumnInfo(defaultValue = "0") val isUserEdited: Boolean = false
)

@Entity(tableName = "daily_summaries")
data class DailySummaryEntity(
    @PrimaryKey val dayKey: String,
    val summary: String,
    val highlightsJoined: String,
    val conversationCount: Int,
    val totalDurationMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "segment_embeddings",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId"), Index("dayKey")]
)
data class SegmentEmbeddingEntity(
    @PrimaryKey val segmentId: String,
    val conversationId: String,
    val dayKey: String,
    val vectorBlob: ByteArray,
    val updatedAtMs: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SegmentEmbeddingEntity) return false
        return segmentId == other.segmentId &&
            conversationId == other.conversationId &&
            dayKey == other.dayKey &&
            vectorBlob.contentEquals(other.vectorBlob) &&
            updatedAtMs == other.updatedAtMs
    }

    override fun hashCode(): Int {
        var result = segmentId.hashCode()
        result = 31 * result + conversationId.hashCode()
        result = 31 * result + dayKey.hashCode()
        result = 31 * result + vectorBlob.contentHashCode()
        result = 31 * result + updatedAtMs.hashCode()
        return result
    }
}

data class ConversationWithSegments(
    @Embedded val conversation: ConversationEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "conversationId"
    )
    val segments: List<TranscriptSegmentEntity>
)

data class NoteWithTodos(
    @Embedded val note: NoteEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "noteId"
    )
    val todos: List<TodoItemEntity>
)
