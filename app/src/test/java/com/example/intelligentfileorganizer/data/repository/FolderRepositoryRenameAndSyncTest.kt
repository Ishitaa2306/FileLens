package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.data.local.entity.OrganizationActivityEntity
import com.example.intelligentfileorganizer.data.local.entity.StorageConfigEntity
import com.example.intelligentfileorganizer.domain.model.OrganizationActivityStatus
import com.example.intelligentfileorganizer.storage.SafDirectoryEntry
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderRepositoryRenameAndSyncTest {

    private lateinit var context: Context
    private lateinit var db: OrganizerDatabase
    private lateinit var fakeSaf: FakeRenameSafStorageManager
    private lateinit var storageRepository: StorageRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var rootDir: File

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        rootDir = File(context.cacheDir, "saf_root_${System.currentTimeMillis()}").apply { mkdirs() }
        db = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeSaf = FakeRenameSafStorageManager(context, rootDir)
        storageRepository = StorageRepository(db.storageConfigDao(), fakeSaf)
        db.storageConfigDao().insertOrUpdate(
            StorageConfigEntity(
                id = 1,
                treeUri = Uri.fromFile(rootDir).toString(),
                isConfigured = true,
                updatedAt = 1L
            )
        )
        folderRepository = FolderRepository(
            folderDao = db.folderDao(),
            storageRepository = storageRepository,
            safStorageManager = fakeSaf,
            fileDao = db.fileDao(),
            organizationActivityDao = db.organizationActivityDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
        rootDir.deleteRecursively()
    }

    @Test
    fun renameFolder_updatesSafRoomChildrenAndActivityPaths() = runBlocking {
        val folderDir = File(rootDir, "Education").apply { mkdirs() }
        val subDir = File(folderDir, "Notes").apply { mkdirs() }
        val docFile = File(folderDir, "syllabus.pdf").apply { writeText("pdf") }

        val folderId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Education",
                parentId = null,
                documentId = Uri.fromFile(folderDir).toString(),
                documentUri = Uri.fromFile(folderDir).toString()
            )
        )
        val subFolderId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Notes",
                parentId = folderId,
                documentId = Uri.fromFile(subDir).toString(),
                documentUri = Uri.fromFile(subDir).toString()
            )
        )
        val fileId = db.fileDao().insertFile(
            FileEntity(
                originalName = "syllabus.pdf",
                storedName = "syllabus.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = 3L,
                documentUri = Uri.fromFile(docFile).toString(),
                documentId = "doc-syllabus",
                folderId = folderId
            )
        )
        val activityId = db.organizationActivityDao().insertIfMissing(
            OrganizationActivityEntity(
                sourceKey = "src-1",
                sourceUri = "content://src/1",
                fileName = "syllabus.pdf",
                mimeType = "application/pdf",
                status = OrganizationActivityStatus.ORGANIZED.name,
                destinationFileId = fileId,
                destinationFolderId = folderId,
                destinationFolderPath = "Documents / Intelligent File Organizer / Education",
                createdAt = 1L,
                updatedAt = 1L
            )
        )

        val result = folderRepository.renameFolder(folderId, "University")
        assertTrue(result is AppResult.Success)
        assertEquals("University", (result as AppResult.Success).data.name)

        val renamedDir = File(rootDir, "University")
        assertTrue(renamedDir.exists())

        val updatedFolder = db.folderDao().getFolderById(folderId)!!
        assertEquals("University", updatedFolder.name)
        assertEquals(Uri.fromFile(renamedDir).toString(), updatedFolder.documentUri)

        val updatedSub = db.folderDao().getFolderById(subFolderId)!!
        assertEquals(Uri.fromFile(File(renamedDir, "Notes")).toString(), updatedSub.documentUri)

        val updatedFile = db.fileDao().getFileById(fileId)!!
        assertEquals(Uri.fromFile(File(renamedDir, "syllabus.pdf")).toString(), updatedFile.documentUri)

        val updatedActivity = db.organizationActivityDao().getById(activityId)!!
        assertEquals(
            "Documents / Intelligent File Organizer / University",
            updatedActivity.destinationFolderPath
        )
    }

    @Test
    fun syncWithStorage_updatesFolderNameWhenRenamedExternallyInSystemStorage() = runBlocking {
        val originalDir = File(rootDir, "Work").apply { mkdirs() }
        val invoiceFile = File(originalDir, "invoice_2026.pdf").apply { writeText("invoice") }

        val folderId = db.folderDao().insertFolder(
            FolderEntity(
                name = "Work",
                parentId = null,
                documentId = Uri.fromFile(originalDir).toString(),
                documentUri = Uri.fromFile(originalDir).toString()
            )
        )
        val fileId = db.fileDao().insertFile(
            FileEntity(
                originalName = "invoice_2026.pdf",
                storedName = "invoice_2026.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = 7L,
                documentUri = Uri.fromFile(invoiceFile).toString(),
                documentId = "doc-inv",
                folderId = folderId
            )
        )
        val activityId = db.organizationActivityDao().insertIfMissing(
            OrganizationActivityEntity(
                sourceKey = "src-2",
                sourceUri = "content://src/2",
                fileName = "invoice_2026.pdf",
                mimeType = "application/pdf",
                status = OrganizationActivityStatus.ORGANIZED.name,
                destinationFileId = fileId,
                destinationFolderId = folderId,
                destinationFolderPath = "Documents / Intelligent File Organizer / Work",
                createdAt = 1L,
                updatedAt = 1L
            )
        )

        // Simulate user renaming the folder directly in Android system storage
        val externallyRenamed = File(rootDir, "Clients")
        assertTrue(originalDir.renameTo(externallyRenamed))

        folderRepository.syncWithStorage(openedFolderId = folderId)

        val syncedFolder = db.folderDao().getFolderById(folderId)!!
        assertEquals("Clients", syncedFolder.name)
        assertEquals(Uri.fromFile(externallyRenamed).toString(), syncedFolder.documentUri)

        val syncedFile = db.fileDao().getFileById(fileId)!!
        assertEquals(
            Uri.fromFile(File(externallyRenamed, "invoice_2026.pdf")).toString(),
            syncedFile.documentUri
        )

        val syncedActivity = db.organizationActivityDao().getById(activityId)!!
        assertEquals(
            "Documents / Intelligent File Organizer / Clients",
            syncedActivity.destinationFolderPath
        )
    }

    private class FakeRenameSafStorageManager(
        context: Context,
        private val rootDir: File
    ) : SafStorageManager(context) {

        override fun hasValidPermission(treeUri: Uri): Boolean = true

        override suspend fun getOrCreateAppRootDirectory(treeUri: Uri): AppResult<DocumentFile> =
            AppResult.Success(DocumentFile.fromFile(rootDir))

        override suspend fun renameDocument(documentUri: Uri, newName: String): AppResult<Uri> {
            val file = File(requireNotNull(documentUri.path))
            val target = File(file.parentFile, newName)
            return if (file.renameTo(target)) {
                AppResult.Success(Uri.fromFile(target))
            } else {
                AppResult.Error("Rename failed")
            }
        }

        override suspend fun listDirectoryEntries(directoryUri: Uri): List<SafDirectoryEntry> {
            val dir = File(requireNotNull(directoryUri.path))
            return dir.listFiles().orEmpty().map { child ->
                val uri = Uri.fromFile(child)
                SafDirectoryEntry(
                    name = child.name,
                    uri = uri,
                    documentId = uri.toString(),
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isDirectory) 0L else child.length()
                )
            }
        }

        override suspend fun getDocumentInfo(documentUri: Uri): SafDirectoryEntry? {
            val file = File(requireNotNull(documentUri.path))
            if (!file.exists()) return null
            val uri = Uri.fromFile(file)
            return SafDirectoryEntry(
                name = file.name,
                uri = uri,
                documentId = uri.toString(),
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isDirectory) 0L else file.length()
            )
        }
    }
}
