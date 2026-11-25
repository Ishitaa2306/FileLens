package com.example.intelligentfileorganizer.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.intelligentfileorganizer.data.local.dao.AnalysisDao
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentClassificationLabelEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentEmbeddingEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentKeywordEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTextEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicEntity
import com.example.intelligentfileorganizer.data.local.entity.DocumentTopicMemberEntity
import com.example.intelligentfileorganizer.data.local.entity.RecommendationFeedbackEntity

/**
 * Derived analysis storage. File, folder, and storage records stay in [OrganizerDatabase].
 */
@Database(
    entities = [
        DocumentTextEntity::class,
        DocumentClassificationEntity::class,
        DocumentClassificationLabelEntity::class,
        DocumentKeywordEntity::class,
        DocumentTopicEntity::class,
        DocumentTopicMemberEntity::class,
        DocumentEmbeddingEntity::class,
        RecommendationFeedbackEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AnalysisDatabase : RoomDatabase() {

    abstract fun analysisDao(): AnalysisDao

    companion object {
        const val DATABASE_NAME = "analysis.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `document_classification_labels` (
                        `fileId` INTEGER NOT NULL,
                        `label` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `isPrimary` INTEGER NOT NULL,
                        PRIMARY KEY(`fileId`, `label`),
                        FOREIGN KEY(`fileId`) REFERENCES `document_text`(`fileId`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_document_classification_labels_fileId` " +
                        "ON `document_classification_labels` (`fileId`)"
                )
                database.execSQL(
                    """
                    INSERT INTO `document_classification_labels` (`fileId`, `label`, `confidence`, `isPrimary`)
                    SELECT `fileId`, `label`, `confidence`, 1 FROM `document_classification`
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AnalysisDatabase? = null

        fun getInstance(context: Context): AnalysisDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AnalysisDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
