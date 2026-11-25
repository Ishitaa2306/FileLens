package com.example.intelligentfileorganizer.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.intelligentfileorganizer.data.local.dao.OrganizationActivityDao
import com.example.intelligentfileorganizer.data.local.dao.FileDao
import com.example.intelligentfileorganizer.data.local.dao.FolderDao
import com.example.intelligentfileorganizer.data.local.dao.StorageConfigDao
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.data.local.entity.StorageConfigEntity
import com.example.intelligentfileorganizer.data.local.entity.OrganizationActivityEntity

@Database(
    entities = [
        StorageConfigEntity::class,
        FolderEntity::class,
        FileEntity::class,
        OrganizationActivityEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class OrganizerDatabase : RoomDatabase() {

    abstract fun storageConfigDao(): StorageConfigDao
    abstract fun folderDao(): FolderDao
    abstract fun fileDao(): FileDao
    abstract fun organizationActivityDao(): OrganizationActivityDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE `files` ADD COLUMN `sourceKey` TEXT")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_files_sourceKey` ON `files` (`sourceKey`)"
                )
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `organization_activity` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceKey` TEXT NOT NULL,
                        `sourceUri` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `destinationFileId` INTEGER,
                        `destinationFolderId` INTEGER,
                        `destinationFolderPath` TEXT,
                        `createdFolder` INTEGER NOT NULL,
                        `detail` TEXT,
                        `reviewStatus` TEXT NOT NULL DEFAULT 'PENDING',
                        `wasMoved` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_organization_activity_sourceKey` " +
                        "ON `organization_activity` (`sourceKey`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_organization_activity_updatedAt` " +
                        "ON `organization_activity` (`updatedAt`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_organization_activity_reviewStatus` " +
                        "ON `organization_activity` (`reviewStatus`)"
                )
            }
        }

        @Volatile
        private var INSTANCE: OrganizerDatabase? = null

        fun getInstance(context: Context): OrganizerDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    OrganizerDatabase::class.java,
                    "organizer.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
