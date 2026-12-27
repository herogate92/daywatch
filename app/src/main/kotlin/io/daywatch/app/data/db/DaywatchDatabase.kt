package io.daywatch.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        TranscriptSegmentEntity::class,
        NoteEntity::class,
        TodoItemEntity::class,
        DailySummaryEntity::class,
        SegmentEmbeddingEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class DaywatchDatabase : RoomDatabase() {
    abstract fun dao(): DaywatchDao

    companion object {
        @Volatile
        private var INSTANCE: DaywatchDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_summaries` (
                        `dayKey` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `highlightsJoined` TEXT NOT NULL,
                        `conversationCount` INTEGER NOT NULL,
                        `totalDurationMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`dayKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `segment_embeddings` (
                        `segmentId` TEXT NOT NULL,
                        `conversationId` TEXT NOT NULL,
                        `dayKey` TEXT NOT NULL,
                        `vectorBlob` BLOB NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`segmentId`),
                        FOREIGN KEY(`conversationId`) REFERENCES `conversations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_segment_embeddings_conversationId` ON `segment_embeddings` (`conversationId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_segment_embeddings_dayKey` ON `segment_embeddings` (`dayKey`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `todo_items` ADD COLUMN `isUserEdited` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `isUserEdited` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): DaywatchDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DaywatchDatabase::class.java,
                    "daywatch.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
