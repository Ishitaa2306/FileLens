package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.data.local.entity.StorageConfigEntity
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.storage.SavedDocumentResult
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecycleBinAndPurgeTest {

    private lateinit var context: Context
    private lateinit var db: OrganizerDatabase
    private lateinit var analysisDb: AnalysisDatabase
    private lateinit var fileRepository: FileRepository
    private lateinit var safRoot: File
    private lateinit var recycleBinDir: File
    private lateinit var sourceDir: File

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        safRoot = File(context.cacheDir, "rb_saf_${System.currentTimeMillis()}").apply { mkdirs() }
        recycleBinDir = File(context.cacheDir, "rb_private_${System.currentTimeMillis()}").apply { mkdirs() }
        sourceDir = File(context.cacheDir, "rb_src_${System.currentTimeMillis()}").apply { mkdirs() }

        db = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisDb = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        val fakeSaf = LocalSafStorageManager(context)
        fileRepository = FileRepository(
            fileDao = db.fileDao(),
            folderDao = db.folderDao(),
            safStorageManager = fakeSaf,
            analysisRepository = RoomAnalysisRepository(analysisDb),
            fileMoveStorage = fakeSaf,
            organizationActivityDao = db.organizationActivityDao(),
            storageConfigDao = db.storageConfigDao(),
            recycleBinDir = recycleBinDir,
            recycledFolderStore = RecycledFolderStore(context)
        )
        context.getSharedPreferences("recycled_folders_store", Context.MODE_PRIVATE).edit().clear().commit()
        db.storageConfigDao().insertOrUpdate(
            StorageConfigEntity(
                id = 1,
                treeUri = Uri.fromFile(safRoot).toString(),
                isConfigured = true,
                updatedAt = 1L
            )
        )
    }

    @After
    fun tearDown() {
        db.close()
        analysisDb.close()
        safRoot.deleteRecursively()
        recycleBinDir.deleteRecursively()
        sourceDir.deleteRecursively()
    }

    @Test
    fun deleteMovesToPrivateRecycleBin_removesFromDeviceStorage_andPurgesAfter30Days() = runBlocking {
        val folderDir = File(safRoot, "Receipts").apply { mkdirs() }
        val folderId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Receipts",
                parentId = null,
                documentId = Uri.fromFile(folderDir).toString(),
                documentUri = Uri.fromFile(folderDir).toString()
            )
        )

        val incoming = File(sourceDir, "receipt.pdf").apply { writeText("receipt-content") }
        val saved = (fileRepository.saveIncomingFile(
            metadata = IncomingMetadata(
                uri = Uri.fromFile(incoming),
                displayName = "receipt.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = incoming.length()
            ),
            desiredFileName = "receipt.pdf",
            targetFolderId = folderId
        ) as AppResult.Success).data

        val safFile = File(requireNotNull(Uri.parse(saved.documentUri).path))
        assertTrue("File should exist in SAF storage before deletion", safFile.exists())
        assertEquals(1, db.folderDao().countFilesInFolder(folderId))

        // Delete in FileLens -> moves to Recycle Bin
        val moveResult = fileRepository.moveToRecycleBin(saved.id)
        assertTrue(moveResult is AppResult.Success)

        // Removed from user's SAF storage folder
        assertFalse("Deleted file must no longer exist in user file storage", safFile.exists())
        assertEquals(0, db.folderDao().countFilesInFolder(folderId))

        // Visible in FileLens Recycle Bin
        val binFiles = fileRepository.observeRecycleBinFiles().first()
        assertEquals(1, binFiles.size)
        assertEquals("receipt.pdf", binFiles.first().storedName)
        val privateCopy = File(requireNotNull(Uri.parse(binFiles.first().documentUri).path))
        assertTrue("Private bin copy should exist for preview/restore", privateCopy.exists())

        // At 29 days: NOT purged yet
        val recycledAt = binFiles.first().recycledAt!!
        val at29Days = recycledAt + TimeUnit.DAYS.toMillis(29)
        assertEquals(0, fileRepository.purgeExpiredRecycleBinFiles(now = at29Days))
        assertEquals(1, fileRepository.observeRecycleBinFiles().first().size)

        // At 30 days: permanently purged!
        val at30Days = recycledAt + TimeUnit.DAYS.toMillis(30)
        assertEquals(1, fileRepository.purgeExpiredRecycleBinFiles(now = at30Days))
        assertTrue(fileRepository.observeRecycleBinFiles().first().isEmpty())
        assertNull(db.fileDao().getFileById(saved.id))
        assertFalse("Private bin copy must be deleted after 30 days", privateCopy.exists())
    }

    @Test
    fun restoreFromRecycleBin_restoresToOriginalFolderAndRemovesPrivateCopy() = runBlocking {
        val folderDir = File(safRoot, "Contracts").apply { mkdirs() }
        val folderId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Contracts",
                parentId = null,
                documentId = Uri.fromFile(folderDir).toString(),
                documentUri = Uri.fromFile(folderDir).toString()
            )
        )
        val incoming = File(sourceDir, "contract.pdf").apply { writeText("contract-bytes") }
        val saved = (fileRepository.saveIncomingFile(
            metadata = IncomingMetadata(
                uri = Uri.fromFile(incoming),
                displayName = "contract.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = incoming.length()
            ),
            desiredFileName = "contract.pdf",
            targetFolderId = folderId
        ) as AppResult.Success).data

        assertTrue(fileRepository.moveToRecycleBin(saved.id) is AppResult.Success)
        val binEntry = fileRepository.observeRecycleBinFiles().first().first()
        val privateCopy = File(requireNotNull(Uri.parse(binEntry.documentUri).path))
        assertTrue(privateCopy.exists())

        val restoreResult = fileRepository.restoreFromRecycleBin(saved.id)
        assertTrue(restoreResult is AppResult.Success)
        val restored = (restoreResult as AppResult.Success).data
        assertFalse(restored.isInRecycleBin)
        assertFalse("Private bin copy should be removed after restore", privateCopy.exists())
        val restoredFile = File(requireNotNull(Uri.parse(restored.documentUri).path))
        assertTrue("Restored file must exist in original SAF folder", restoredFile.exists())
        assertEquals(1, db.folderDao().countFilesInFolder(folderId))
    }

    @Test
    fun deleteFolderMovesNestedTreeToRecycleBin_restoresAndPurgesAfter30Days() = runBlocking {
        val eduDir = File(safRoot, "Education").apply { mkdirs() }
        val cloudDir = File(eduDir, "Cloud Computing").apply { mkdirs() }
        val eduId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Education",
                parentId = null,
                documentId = Uri.fromFile(eduDir).toString(),
                documentUri = Uri.fromFile(eduDir).toString()
            )
        )
        val cloudId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Cloud Computing",
                parentId = eduId,
                documentId = Uri.fromFile(cloudDir).toString(),
                documentUri = Uri.fromFile(cloudDir).toString()
            )
        )
        val notesSrc = File(sourceDir, "notes.pdf").apply { writeText("cloud-notes") }
        fileRepository.saveIncomingFile(
            metadata = IncomingMetadata(
                uri = Uri.fromFile(notesSrc),
                displayName = "notes.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = notesSrc.length()
            ),
            desiredFileName = "notes.pdf",
            targetFolderId = cloudId
        )

        val moveResult = fileRepository.moveFolderToRecycleBin(
            eduId,
            SafFolderSummary(fileCount = 1, nestedFolderCount = 1)
        )
        assertTrue(moveResult is AppResult.Success)
        assertFalse("Deleted folder must be removed from SAF storage", eduDir.exists())
        assertTrue(db.folderDao().getRootFolders().isEmpty())

        val recycledFolders = fileRepository.observeRecycledFolders().first()
        assertEquals(1, recycledFolders.size)
        val recycled = recycledFolders.first()
        assertEquals("Education", recycled.name)
        assertEquals(1, recycled.totalFilesCount)
        assertEquals(1, recycled.totalSubfoldersCount)
        assertTrue(File(recycled.archiveDirPath).exists())

        // Restore folder and nested contents
        val restoreResult = fileRepository.restoreFolderFromRecycleBin(recycled.id)
        assertTrue(restoreResult is AppResult.Success)
        assertTrue(fileRepository.observeRecycledFolders().first().isEmpty())
        assertFalse(File(recycled.archiveDirPath).exists())
        assertTrue("Restored folder must exist in SAF storage", File(safRoot, "Education").exists())
        assertTrue(
            "Restored nested file must exist in SAF storage",
            File(safRoot, "Education/Cloud Computing/notes.pdf").exists()
        )

        // Delete again and verify 30-day purge
        val restoredEduId = (restoreResult as AppResult.Success).data.id
        val secondMove = fileRepository.moveFolderToRecycleBin(
            restoredEduId,
            SafFolderSummary(fileCount = 1, nestedFolderCount = 1)
        ) as AppResult.Success
        val binFolder = secondMove.data
        assertEquals(0, fileRepository.purgeExpiredRecycleBinFiles(binFolder.recycledAt + TimeUnit.DAYS.toMillis(29)))
        assertEquals(1, fileRepository.observeRecycledFolders().first().size)
        assertEquals(1, fileRepository.purgeExpiredRecycleBinFiles(binFolder.recycledAt + TimeUnit.DAYS.toMillis(30)))
        assertTrue(fileRepository.observeRecycledFolders().first().isEmpty())
        assertFalse(File(binFolder.archiveDirPath).exists())
    }

    private class LocalSafStorageManager(context: Context) : SafStorageManager(context) {
        override suspend fun getOrCreateAppRootDirectory(treeUri: Uri): AppResult<androidx.documentfile.provider.DocumentFile> =
            AppResult.Success(androidx.documentfile.provider.DocumentFile.fromFile(File(requireNotNull(treeUri.path))))

        override suspend fun createDirectory(
            parentFolderUri: Uri,
            folderName: String
        ): AppResult<androidx.documentfile.provider.DocumentFile> {
            val dir = File(requireNotNull(parentFolderUri.path), folderName).apply { mkdirs() }
            return AppResult.Success(androidx.documentfile.provider.DocumentFile.fromFile(dir))
        }

        override suspend fun previewFolderDeletion(folderUri: Uri): AppResult<SafFolderSummary> {
            val dir = File(requireNotNull(folderUri.path))
            val files = dir.walkTopDown().count { it.isFile }
            val dirs = dir.walkTopDown().count { it.isDirectory && it != dir }
            return AppResult.Success(SafFolderSummary(files, dirs))
        }

        override suspend fun deleteFolderRecursively(
            folderUri: Uri,
            expectedSummary: SafFolderSummary
        ): AppResult<com.example.intelligentfileorganizer.storage.SafFolderDeletionReport> {
            val dir = File(requireNotNull(folderUri.path))
            val deletedFiles = dir.walkTopDown().filter { it.isFile }.map { Uri.fromFile(it).toString() }.toSet()
            val deletedDirs = dir.walkBottomUp().filter { it.isDirectory }.map { Uri.fromFile(it).toString() }.toSet()
            dir.deleteRecursively()
            return AppResult.Success(
                com.example.intelligentfileorganizer.storage.SafFolderDeletionReport(
                    rootUri = folderUri.toString(),
                    summary = expectedSummary,
                    deletedFileUris = deletedFiles,
                    deletedFolderUris = deletedDirs,
                    failedUris = emptySet()
                )
            )
        }
        override suspend fun saveFileToFolder(
            sourceUri: Uri,
            destinationFolderUri: Uri,
            desiredFileName: String,
            mimeType: String
        ): AppResult<SavedDocumentResult> {
            val destFolder = File(requireNotNull(destinationFolderUri.path)).apply { mkdirs() }
            val existing = destFolder.listFiles()?.map { it.name }?.toSet().orEmpty()
            val finalName = FileNameUtils.generateUniqueName(desiredFileName, existing)
            val destFile = File(destFolder, finalName)
            val srcFile = File(requireNotNull(sourceUri.path))
            srcFile.copyTo(destFile, overwrite = false)
            return AppResult.Success(
                SavedDocumentResult(
                    documentUri = Uri.fromFile(destFile),
                    documentId = destFile.canonicalPath,
                    storedName = destFile.name,
                    sizeBytes = destFile.length()
                )
            )
        }
    }
}
