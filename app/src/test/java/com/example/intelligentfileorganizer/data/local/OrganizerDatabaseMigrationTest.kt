package com.example.intelligentfileorganizer.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrganizerDatabaseMigrationTest {
    @Test
    fun versionOneFilesSurviveTheAdditiveActivityAndSourceKeyMigration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "organizer-migration-test.db"
        context.deleteDatabase(name)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { database ->
            database.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `storage_config` (
                    `id` INTEGER NOT NULL,
                    `treeUri` TEXT NOT NULL,
                    `isConfigured` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            database.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `folders` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `name` TEXT NOT NULL,
                    `parentId` INTEGER,
                    `documentId` TEXT NOT NULL,
                    `documentUri` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    FOREIGN KEY(`parentId`) REFERENCES `folders`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            database.execSQL("CREATE INDEX `index_folders_parentId` ON `folders` (`parentId`)")
            database.execSQL("CREATE UNIQUE INDEX `index_folders_documentUri` ON `folders` (`documentUri`)")
            database.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `files` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `originalName` TEXT NOT NULL,
                    `storedName` TEXT NOT NULL,
                    `mimeType` TEXT NOT NULL,
                    `extension` TEXT NOT NULL,
                    `sizeBytes` INTEGER NOT NULL,
                    `documentUri` TEXT NOT NULL,
                    `documentId` TEXT NOT NULL,
                    `folderId` INTEGER NOT NULL,
                    `importedAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            database.execSQL("CREATE INDEX `index_files_folderId` ON `files` (`folderId`)")
            database.execSQL("CREATE UNIQUE INDEX `index_files_documentUri` ON `files` (`documentUri`)")
            database.execSQL(
                "INSERT INTO `folders` (`id`, `name`, `documentId`, `documentUri`, `createdAt`) " +
                    "VALUES (7, 'Research', 'folder-7', 'content://provider/folder/7', 10)"
            )
            database.execSQL(
                """
                INSERT INTO `files` (
                    `id`, `originalName`, `storedName`, `mimeType`, `extension`, `sizeBytes`,
                    `documentUri`, `documentId`, `folderId`, `importedAt`, `updatedAt`
                ) VALUES (
                    11, 'research.pdf', 'research.pdf', 'application/pdf', 'pdf', 128,
                    'content://provider/file/11', 'file-11', 7, 20, 30
                )
                """.trimIndent()
            )
            database.version = 1
        }

        val migrated = Room.databaseBuilder(context, OrganizerDatabase::class.java, name)
            .addMigrations(OrganizerDatabase.MIGRATION_1_2, OrganizerDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val retainedFile = kotlinx.coroutines.runBlocking {
                migrated.fileDao().getFileById(11)
            }
            assertEquals("research.pdf", retainedFile?.storedName)
            assertNull(retainedFile?.sourceKey)
            assertEquals(3, migrated.openHelper.writableDatabase.version)
            assertEquals(0, kotlinx.coroutines.runBlocking {
                migrated.organizationActivityDao().getRecent(10).size
            })
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
