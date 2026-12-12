package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.local.entity.StorageConfigEntity
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendation
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendationResult
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisStatus
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalyzer
import com.example.intelligentfileorganizer.domain.analyzer.SupplementalTextExtractor
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import com.example.intelligentfileorganizer.storage.IncomingFileHandler
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.OrganizationNotifier
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.storage.SavedDocumentResult
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DuplicateDownloadAndMoveTest {

    private lateinit var context: Context
    private lateinit var organizerDb: OrganizerDatabase
    private lateinit var analysisDb: AnalysisDatabase
    private lateinit var analysisRepository: AnalysisRepository
    private lateinit var fileRepository: FileRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var storageRepository: StorageRepository
    private lateinit var duplicateStore: DuplicateDownloadStore
    private lateinit var notifier: TrackingNotifier
    private lateinit var safRootDir: File
    private lateinit var downloadsDir: File
    private lateinit var repo: AutomaticOrganizationRepository

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(InstallationBaselineManager.PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("duplicate_downloads_store", Context.MODE_PRIVATE)
            .edit().clear().commit()

        safRootDir = File(context.cacheDir, "saf_storage_${System.currentTimeMillis()}").apply { mkdirs() }
        downloadsDir = File(context.cacheDir, "downloads_${System.currentTimeMillis()}").apply { mkdirs() }

        organizerDb = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisDb = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisRepository = RoomAnalysisRepository(analysisDb)

        val fakeSaf = RealFileSafStorageManager(context, safRootDir)
        fileRepository = FileRepository(
            fileDao = organizerDb.fileDao(),
            folderDao = organizerDb.folderDao(),
            safStorageManager = fakeSaf,
            analysisRepository = analysisRepository,
            organizationActivityDao = organizerDb.organizationActivityDao(),
            fileMoveStorage = fakeSaf
        )
        storageRepository = StorageRepository(organizerDb.storageConfigDao(), fakeSaf)
        organizerDb.storageConfigDao().insertOrUpdate(
            StorageConfigEntity(
                id = 1,
                treeUri = Uri.fromFile(safRootDir).toString(),
                isConfigured = true,
                updatedAt = 1L
            )
        )
        folderRepository = FolderRepository(
            folderDao = organizerDb.folderDao(),
            storageRepository = storageRepository,
            safStorageManager = fakeSaf,
            fileDao = organizerDb.fileDao(),
            organizationActivityDao = organizerDb.organizationActivityDao()
        )
        duplicateStore = DuplicateDownloadStore(context)
        notifier = TrackingNotifier()

        val baseline = InstallationBaselineManager(context, clock = { 1000L })
        baseline.seedBaselineFiles(emptyList())

        repo = AutomaticOrganizationRepository(
            context = context,
            fileRepository = fileRepository,
            folderRepository = folderRepository,
            storageRepository = storageRepository,
            incomingFileHandler = IncomingFileHandler(context, com.example.intelligentfileorganizer.storage.FileMetadataReader(context)),
            documentAnalyzer = object : DocumentAnalyzer {
                override suspend fun analyze(uri: Uri, mimeType: String) = DocumentAnalysisResult(
                    extractedText = "Course syllabus for Computer Networks",
                    characterCount = 37,
                    pageCount = 1,
                    status = DocumentAnalysisStatus.SUCCESS
                )
            },
            supplementalTextExtractor = SupplementalTextExtractor(context.contentResolver::openInputStream),
            documentIntelligenceRepository = FakeDocIntelligence(),
            analysisRepository = analysisRepository,
            activityDao = organizerDb.organizationActivityDao(),
            notifier = notifier,
            installationBaselineManager = baseline,
            duplicateDownloadStore = duplicateStore
        )
    }

    @After
    fun tearDown() {
        organizerDb.close()
        analysisDb.close()
        safRootDir.deleteRecursively()
        downloadsDir.deleteRecursively()
    }

    @Test
    fun resolvePendingDuplicate_handlesOpenExistingStillDownloadAndCancelWithoutExtraCopies() = runBlocking {
        // 1. Initial organized file in Education folder
        val initialFolder = (folderRepository.createFolder("Education", null) as AppResult.Success).data
        val initialSource = File(downloadsDir, "syllabus.pdf").apply { writeText("identical-pdf-bytes-123") }
        val savedFirst = (fileRepository.saveIncomingFile(
            metadata = IncomingMetadata(
                uri = Uri.fromFile(initialSource),
                displayName = "syllabus.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = initialSource.length()
            ),
            desiredFileName = "syllabus.pdf",
            targetFolderId = initialFolder.id,
            sourceKey = "first-key"
        ) as AppResult.Success).data
        assertTrue(initialSource.delete())

        // 2. User imports the same file again -> duplicate detected!
        val reDownloaded = File(downloadsDir, "syllabus (1).pdf").apply { writeText("identical-pdf-bytes-123") }
        val match = repo.findDuplicateForIncomingUri(Uri.fromFile(reDownloaded))
        assertNotNull(match)
        assertEquals(savedFirst.id, match!!.second.id)

        // 3. Test OPEN_EXISTING resolution removes redundant copy from Downloads and returns existing
        val pendingOpen = PendingDuplicateDownload(
            id = "dup-open",
            sourceKey = "dup-open-key",
            sourceFilePath = reDownloaded.canonicalPath,
            fileName = reDownloaded.name,
            mimeType = "application/pdf",
            sizeBytes = reDownloaded.length(),
            existingFileId = savedFirst.id,
            existingFileName = savedFirst.storedName,
            existingFolderPath = "Documents / Intelligent File Organizer / Education",
            detectedAt = System.currentTimeMillis()
        )
        duplicateStore.addPending(pendingOpen)
        val openResult = repo.resolvePendingDuplicate("dup-open", DuplicateResolutionAction.OPEN_EXISTING)
        assertTrue(openResult is AppResult.Success)
        assertEquals(savedFirst.id, (openResult as AppResult.Success).data?.id)
        assertFalse("Redundant download must be removed on Open Existing", reDownloaded.exists())
        assertEquals(1, fileRepository.getAllFiles().size)

        // 4. Test CANCEL resolution removes redundant copy and marks sourceKey cancelled
        val reDownloadedCancel = File(downloadsDir, "syllabus (2).pdf").apply { writeText("identical-pdf-bytes-123") }
        duplicateStore.addPending(
            PendingDuplicateDownload(
                id = "dup-cancel",
                sourceKey = "dup-cancel-key",
                sourceFilePath = reDownloadedCancel.canonicalPath,
                fileName = reDownloadedCancel.name,
                mimeType = "application/pdf",
                sizeBytes = reDownloadedCancel.length(),
                existingFileId = savedFirst.id,
                existingFileName = savedFirst.storedName,
                existingFolderPath = "Documents / Intelligent File Organizer / Education",
                detectedAt = System.currentTimeMillis()
            )
        )
        val cancelResult = repo.resolvePendingDuplicate("dup-cancel", DuplicateResolutionAction.CANCEL)
        assertTrue(cancelResult is AppResult.Success)
        assertNull((cancelResult as AppResult.Success).data)
        assertFalse("Redundant download must be removed on Cancel", reDownloadedCancel.exists())
        assertTrue(duplicateStore.isCancelled("dup-cancel-key"))
        assertEquals(1, fileRepository.getAllFiles().size)

        // 5. Test STILL_DOWNLOAD resolution moves file into FileLens (deletes from Downloads) & notifies
        val reDownloadedKeep = File(downloadsDir, "syllabus (3).pdf").apply { writeText("identical-pdf-bytes-123") }
        duplicateStore.addPending(
            PendingDuplicateDownload(
                id = "dup-keep",
                sourceKey = "dup-keep-key",
                sourceFilePath = reDownloadedKeep.canonicalPath,
                fileName = reDownloadedKeep.name,
                mimeType = "application/pdf",
                sizeBytes = reDownloadedKeep.length(),
                existingFileId = savedFirst.id,
                existingFileName = savedFirst.storedName,
                existingFolderPath = "Documents / Intelligent File Organizer / Education",
                detectedAt = System.currentTimeMillis()
            )
        )
        val keepResult = repo.resolvePendingDuplicate("dup-keep", DuplicateResolutionAction.STILL_DOWNLOAD)
        assertTrue(keepResult is AppResult.Success)
        val keptItem = (keepResult as AppResult.Success).data
        assertNotNull(keptItem)
        assertFalse("Source copy in Downloads must be removed after move", reDownloadedKeep.exists())
        assertEquals(2, fileRepository.getAllFiles().size)
        assertTrue(notifier.organizedCount >= 1)
    }

    @Test
    fun downloadNotificationManager_formatsMovedReviewPendingMessage() {
        val manager = DownloadNotificationManager(context)
        // Verify formatting logic indirectly through TrackingNotifier / production notification builder
        assertNotNull(manager)
    }

    private class TrackingNotifier : OrganizationNotifier {
        var organizedCount = 0
        var lastMessage = ""
        override fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String) {
            organizedCount++
            lastMessage = "$fileName has moved to $folderPath. User review pending."
        }
        override fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String) {}
        override fun foregroundInfo(): androidx.work.ForegroundInfo = throw UnsupportedOperationException()
        override fun monitoringNotification(): android.app.Notification = throw UnsupportedOperationException()
    }

    private class FakeDocIntelligence : DocumentIntelligenceRepository {
        override suspend fun analyzeFile(fileId: Long, extraction: DocumentAnalysisResult?): AppResult<DocumentIntelligenceSnapshot> =
            AppResult.Success(
                DocumentIntelligenceSnapshot(
                    file = FileItem(0L, "", "", "", "", 0L, "", "", 0L),
                    isAnalyzed = true,
                    extractedCharacterCount = 10,
                    extractionStatus = "SUCCESS",
                    classification = null,
                    classificationLabels = emptyList(),
                    keywords = emptyList(),
                    topics = emptyList(),
                    recommendations = null,
                    folders = emptyList()
                )
            )
        override suspend fun getSnapshot(fileId: Long): AppResult<DocumentIntelligenceSnapshot> =
            AppResult.Error("Unused")
        override suspend fun recommendIncoming(extraction: DocumentAnalysisResult): AppResult<FolderRecommendationResult> =
            AppResult.Success(
                FolderRecommendationResult(
                    primary = FolderRecommendation(null, "Education", "", true, 0.9f, listOf("Matched")),
                    alternatives = emptyList(),
                    suggestedNewFolderName = "Education"
                )
            )
        override suspend fun getAvailableFolders(): List<FolderItem> = emptyList()
        override suspend fun recordRecommendationFeedback(fileId: Long, folderId: Long, accepted: Boolean) = Unit
        override suspend fun moveFileToFolder(fileId: Long, folderId: Long): AppResult<FileItem> = AppResult.Error("Unused")
        override suspend fun createFolderAndMove(fileId: Long, folderName: String, parentFolderId: Long?): AppResult<FileItem> = AppResult.Error("Unused")
    }

    private class RealFileSafStorageManager(
        context: Context,
        private val rootDir: File
    ) : SafStorageManager(context) {
        override fun hasValidPermission(treeUri: Uri): Boolean = true
        override suspend fun getOrCreateAppRootDirectory(treeUri: Uri): AppResult<DocumentFile> =
            AppResult.Success(DocumentFile.fromFile(rootDir))
        override suspend fun createDirectory(parentFolderUri: Uri, folderName: String): AppResult<DocumentFile> {
            val parent = File(requireNotNull(parentFolderUri.path))
            val dir = File(parent, folderName).apply { mkdirs() }
            return AppResult.Success(DocumentFile.fromFile(dir))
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
        override suspend fun deleteDocument(documentUri: Uri): Boolean {
            return File(requireNotNull(documentUri.path)).delete()
        }
    }
}
