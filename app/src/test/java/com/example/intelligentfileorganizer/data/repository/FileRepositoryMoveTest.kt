package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.domain.analysis.StoredClassification
import com.example.intelligentfileorganizer.domain.analysis.StoredClassificationLabel
import com.example.intelligentfileorganizer.domain.analysis.StoredDocumentText
import com.example.intelligentfileorganizer.domain.analysis.StoredKeyword
import com.example.intelligentfileorganizer.storage.FileMoveStorage
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.storage.SavedDocumentResult
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileRepositoryMoveTest {

    private lateinit var organizerDatabase: OrganizerDatabase
    private lateinit var analysisDatabase: AnalysisDatabase
    private lateinit var analysisRepository: RoomAnalysisRepository
    private lateinit var moveStorage: FakeFileMoveStorage
    private lateinit var repository: FileRepository
    private lateinit var sourceFolder: FolderEntity
    private lateinit var destinationFolder: FolderEntity
    private lateinit var sourceFile: FileEntity

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        organizerDatabase = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisDatabase = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisRepository = RoomAnalysisRepository(analysisDatabase)
        moveStorage = FakeFileMoveStorage()
        repository = FileRepository(
            fileDao = organizerDatabase.fileDao(),
            folderDao = organizerDatabase.folderDao(),
            safStorageManager = SafStorageManager(context),
            analysisRepository = analysisRepository,
            fileMoveStorage = moveStorage
        )

        sourceFolder = folder("Source", "content://provider/folder/source").let {
            it.copy(id = organizerDatabase.folderDao().insertFolder(it))
        }
        destinationFolder = folder("Destination", "content://provider/folder/destination").let {
            it.copy(id = organizerDatabase.folderDao().insertFolder(it))
        }
        sourceFile = file(sourceFolder.id)
            .let { it.copy(id = organizerDatabase.fileDao().insertFile(it)) }
        saveExistingAnalysis(sourceFile.id)
    }

    @After
    fun tearDown() {
        organizerDatabase.close()
        analysisDatabase.close()
    }

    @Test
    fun successfulMoveKeepsFileIdentityAndAnalysisRecords() = runBlocking {
        val result = repository.moveFileToFolder(sourceFile.id, destinationFolder.id)

        assertTrue(result is AppResult.Success)
        val moved = organizerDatabase.fileDao().getFileById(sourceFile.id)!!
        assertEquals(sourceFile.id, moved.id)
        assertEquals(sourceFile.originalName, moved.originalName)
        assertEquals(sourceFile.mimeType, moved.mimeType)
        assertEquals(sourceFile.extension, moved.extension)
        assertEquals(sourceFile.importedAt, moved.importedAt)
        assertEquals(destinationFolder.id, moved.folderId)
        assertEquals(moveStorage.destinationUri.toString(), moved.documentUri)
        assertEquals("Machine Learning", analysisRepository.getClassification(sourceFile.id)?.label)
        assertEquals(
            listOf("neural network"),
            analysisRepository.getKeywords(sourceFile.id).map { it.keyword }
        )
        assertEquals(listOf(Uri.parse(sourceFile.documentUri)), moveStorage.deletedUris)
    }

    @Test
    fun sourceKeyFindsExistingStoredFile() = runBlocking {
        val keyed = sourceFile.copy(sourceKey = "downloads/report.pdf|128|10")
        organizerDatabase.fileDao().updateFile(keyed)

        val found = repository.getFileBySourceKey("downloads/report.pdf|128|10")

        assertEquals(sourceFile.id, found?.id)
    }

    @Test
    fun duplicateIncomingSourceDoesNotCreateAnotherStoredCopy() = runBlocking {
        val sourceKey = "downloads/report.pdf|128|10"
        organizerDatabase.fileDao().updateFile(sourceFile.copy(sourceKey = sourceKey))
        val metadata = IncomingMetadata(
            uri = Uri.parse("content://provider/incoming"),
            displayName = "research.pdf",
            mimeType = "application/pdf",
            extension = "pdf",
            sizeBytes = 128
        )

        val result = repository.saveIncomingFile(
            metadata = metadata,
            desiredFileName = metadata.displayName,
            targetFolderId = destinationFolder.id,
            sourceKey = sourceKey
        )

        assertTrue(result is AppResult.Success)
        assertEquals(sourceFile.id, (result as AppResult.Success).data.id)
        assertEquals(1, organizerDatabase.fileDao().getAllFiles().size)
    }

    @Test
    fun failedSourceDeletionRestoresOriginalMetadataAndRemovesDestinationCopy() = runBlocking {
        moveStorage.failSourceDeletion = true

        val result = repository.moveFileToFolder(sourceFile.id, destinationFolder.id)

        assertTrue(result is AppResult.Error)
        val unchanged = organizerDatabase.fileDao().getFileById(sourceFile.id)!!
        assertEquals(sourceFolder.id, unchanged.folderId)
        assertEquals(sourceFile.documentUri, unchanged.documentUri)
        assertEquals(
            listOf(Uri.parse(sourceFile.documentUri), moveStorage.destinationUri),
            moveStorage.deletedUris
        )
        assertFalse(moveStorage.destinationStillExists)
        assertEquals("Machine Learning", analysisRepository.getClassification(sourceFile.id)?.label)
    }

    private suspend fun saveExistingAnalysis(fileId: Long) {
        analysisRepository.saveDocumentAnalysis(
            text = StoredDocumentText(
                fileId = fileId,
                extractedText = "Machine learning neural network",
                status = "SUCCESS",
                source = "PDF_TEXT",
                characterCount = 32,
                truncated = false,
                truncatedByPageLimit = false,
                truncatedByCharacterLimit = false,
                analyzedAt = 1L
            ),
            classification = StoredClassification(
                fileId = fileId,
                label = "Machine Learning",
                confidence = 0.9f,
                status = "CLASSIFIED",
                method = "test",
                classifiedAt = 1L
            ),
            labels = listOf(
                StoredClassificationLabel(fileId, "Machine Learning", 0.9f, true)
            ),
            keywords = listOf(StoredKeyword(fileId, "neural network", 1f))
        )
    }

    private fun folder(name: String, uri: String) = FolderEntity(
        name = name,
        documentId = uri.substringAfterLast('/'),
        documentUri = uri
    )

    private fun file(folderId: Long) = FileEntity(
        originalName = "research.pdf",
        storedName = "research.pdf",
        mimeType = "application/pdf",
        extension = "pdf",
        sizeBytes = 128,
        documentUri = "content://provider/file/source",
        documentId = "source-file",
        folderId = folderId,
        importedAt = 10L,
        updatedAt = 20L
    )

    private class FakeFileMoveStorage : FileMoveStorage {
        val destinationUri = Uri.parse("content://provider/file/destination-copy")
        val deletedUris = mutableListOf<Uri>()
        var failSourceDeletion = false
        var destinationStillExists = true

        override suspend fun saveFileToFolder(
            sourceUri: Uri,
            destinationFolderUri: Uri,
            desiredFileName: String,
            mimeType: String
        ): AppResult<SavedDocumentResult> {
            return AppResult.Success(SavedDocumentResult(
                documentUri = destinationUri,
                documentId = "destination-copy",
                storedName = desiredFileName,
                sizeBytes = 128
            ))
        }

        override suspend fun deleteDocument(documentUri: Uri): Boolean {
            deletedUris += documentUri
            if (documentUri == Uri.parse("content://provider/file/source") && failSourceDeletion) {
                return false
            }
            if (documentUri == destinationUri) destinationStillExists = false
            return true
        }
    }
}
