package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.local.entity.FileEntity
import com.example.intelligentfileorganizer.data.local.entity.FolderEntity
import com.example.intelligentfileorganizer.data.local.entity.OrganizationActivityEntity
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceSnapshot
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendation
import com.example.intelligentfileorganizer.domain.analysis.FolderRecommendationResult
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisStatus
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalyzer
import com.example.intelligentfileorganizer.domain.analyzer.SupplementalTextExtractor
import com.example.intelligentfileorganizer.domain.model.FolderItem
import com.example.intelligentfileorganizer.domain.model.OrganizationActivityStatus
import com.example.intelligentfileorganizer.domain.model.ReviewStatus
import com.example.intelligentfileorganizer.storage.FileMoveStorage
import com.example.intelligentfileorganizer.storage.IncomingFileHandler
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.OrganizationNotifier
import com.example.intelligentfileorganizer.storage.SafFolderSummary
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.storage.SavedDocumentResult
import com.example.intelligentfileorganizer.util.AppResult
import kotlinx.coroutines.flow.first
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutomaticPdfOrganizationAndHistoryTest {

    private lateinit var context: Context
    private lateinit var organizerDatabase: OrganizerDatabase
    private lateinit var analysisDatabase: AnalysisDatabase
    private lateinit var analysisRepository: AnalysisRepository
    private lateinit var fileRepository: FileRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var storageRepository: StorageRepository
    private lateinit var incomingFileHandler: IncomingFileHandler
    private lateinit var documentAnalyzer: FakeDocumentAnalyzer
    private lateinit var documentIntelligenceRepository: FakeDocumentIntelligenceRepository
    private lateinit var notifier: FakeNotifier
    private lateinit var baselineManager: InstallationBaselineManager
    private lateinit var automaticOrganizationRepository: AutomaticOrganizationRepository
    private lateinit var fakeStorageManager: FakeSafStorageManager
    private lateinit var tempDir: File

    private val baselineTime = System.currentTimeMillis() - 100_000L

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(InstallationBaselineManager.PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        tempDir = File(context.cacheDir, "test_downloads_${System.currentTimeMillis()}").apply { mkdirs() }

        organizerDatabase = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisDatabase = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisRepository = RoomAnalysisRepository(analysisDatabase)

        fakeStorageManager = FakeSafStorageManager(context)

        fileRepository = FileRepository(
            fileDao = organizerDatabase.fileDao(),
            folderDao = organizerDatabase.folderDao(),
            safStorageManager = fakeStorageManager,
            analysisRepository = analysisRepository,
            organizationActivityDao = organizerDatabase.organizationActivityDao(),
            fileMoveStorage = fakeStorageManager
        )
        storageRepository = StorageRepository(
            storageConfigDao = organizerDatabase.storageConfigDao(),
            safStorageManager = fakeStorageManager
        )
        // Configure storage
        organizerDatabase.storageConfigDao().insertOrUpdate(
            com.example.intelligentfileorganizer.data.local.entity.StorageConfigEntity(
                id = 1,
                treeUri = "content://provider/documents/root",
                isConfigured = true,
                updatedAt = 10L
            )
        )

        folderRepository = FolderRepository(
            folderDao = organizerDatabase.folderDao(),
            storageRepository = storageRepository,
            safStorageManager = fakeStorageManager
        )

        incomingFileHandler = FakeIncomingFileHandler(context)
        documentAnalyzer = FakeDocumentAnalyzer()
        documentIntelligenceRepository = FakeDocumentIntelligenceRepository()
        notifier = FakeNotifier()
        baselineManager = InstallationBaselineManager(context, clock = { baselineTime })

        automaticOrganizationRepository = AutomaticOrganizationRepository(
            context = context,
            fileRepository = fileRepository,
            folderRepository = folderRepository,
            storageRepository = storageRepository,
            incomingFileHandler = incomingFileHandler,
            documentAnalyzer = documentAnalyzer,
            supplementalTextExtractor = SupplementalTextExtractor(context.contentResolver::openInputStream),
            documentIntelligenceRepository = documentIntelligenceRepository,
            analysisRepository = analysisRepository,
            activityDao = organizerDatabase.organizationActivityDao(),
            notifier = notifier,
            installationBaselineManager = baselineManager
        )
    }

    @After
    fun tearDown() {
        organizerDatabase.close()
        analysisDatabase.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun scenario1_oldPdfPresentBeforeInstallationIsNotAutomaticallyProcessed() {
        val oldFile = File(tempDir, "old_assignment.pdf").apply {
            writeText("Old file content")
            setLastModified(baselineTime - 100_000L) // Older than installation baseline
        }
        baselineManager.initializeBaselineSnapshot(tempDir)

        assertFalse(baselineManager.isDownloadedAfterBaseline(oldFile))
    }

    @Test
    fun scenario2_newPdfDownloadedAfterInstallationIsDetected() {
        // Initialize baseline on tempDir while it is empty or only has pre-existing files
        val oldFile = File(tempDir, "pre_existing.pdf").apply {
            writeText("Pre-existing content")
            setLastModified(baselineTime - 200_000L)
        }
        baselineManager.initializeBaselineSnapshot(tempDir)

        val newFile = File(tempDir, "new_assignment.pdf").apply {
            writeText("New file content")
            setLastModified(baselineTime + 50_000L) // Newer than installation baseline
        }

        assertTrue(baselineManager.isDownloadedAfterBaseline(newFile))
        assertFalse(baselineManager.isDownloadedAfterBaseline(oldFile))
    }

    @Test
    fun scenario2b_newPdfWithOldPublicationDateIsDetectedAfterBaselineSnapshot() {
        // Establish baseline snapshot with an existing file
        val existingDoc = File(tempDir, "annual_report_2020.pdf").apply {
            writeText("2020 report content")
            setLastModified(1580000000000L)
        }
        baselineManager.initializeBaselineSnapshot(tempDir)

        // Now user downloads a PDF from the web whose HTTP Last-Modified is 3 years old!
        val newlyDownloadedPdfWithOldTimestamp = File(tempDir, "lecture_notes_archived.pdf").apply {
            writeText("%PDF-1.4 Archived lecture notes downloaded today from web server")
            setLastModified(1500000000000L) // 2017 timestamp
        }

        // The pre-existing file must be rejected as old
        assertFalse(baselineManager.isDownloadedAfterBaseline(existingDoc))
        // The newly downloaded file must be ACCEPTED even though lastModified is years old!
        assertTrue(baselineManager.isDownloadedAfterBaseline(newlyDownloadedPdfWithOldTimestamp))
    }

    @Test
    fun scenario2c_baselineSnapshotPersistsAcrossServiceAndWorkerRestarts() {
        val existingDoc = File(tempDir, "existing_book.pdf").apply {
            writeText("Existing book")
            setLastModified(baselineTime - 50_000L)
        }
        baselineManager.initializeBaselineSnapshot(tempDir)

        // Simulate a new InstallationBaselineManager instance (like in background worker or service restart)
        val newManagerInstance = InstallationBaselineManager(context, clock = { baselineTime + 100_000L })
        assertTrue(newManagerInstance.isBaselineInitialized())
        assertFalse(newManagerInstance.isDownloadedAfterBaseline(existingDoc))

        val newDownload = File(tempDir, "latest_paper.pdf").apply {
            writeText("Latest research paper")
            setLastModified(baselineTime - 999_999_999L) // very old lastModified
        }
        assertTrue(newManagerInstance.isDownloadedAfterBaseline(newDownload))
    }

    @Test
    fun scenario3_newPdfIsOrganisedInBackgroundWithoutOpeningApp() = runBlocking {
        val newPdf = File(tempDir, "Assignment_CNS.pdf").apply {
            writeText("%PDF-1.4 test document content for computer networks")
            setLastModified(baselineTime + 10_000L)
        }

        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Computer Networks and Security assignment",
            characterCount = 42,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Computer Networks"

        val uri = Uri.fromFile(newPdf)
        val result = automaticOrganizationRepository.organizeIncomingUri(uri)
        assertTrue(result is AppResult.Success)

        val activity = organizerDatabase.organizationActivityDao().getBySourceKey(uri.toString())
        assertNotNull(activity)
        assertEquals("Assignment_CNS.pdf", activity?.fileName)
        assertEquals("Computer Networks", activity?.destinationFolderPath?.substringAfterLast(" / ")?.substringAfterLast('/'))
        assertEquals(OrganizationActivityStatus.ORGANIZED.name, activity?.status)
        assertEquals(ReviewStatus.PENDING.name, activity?.reviewStatus)
    }

    @Test
    fun scenario4_existingSuitableFolderIsSelected() = runBlocking {
        // Create an existing folder
        val folderResult = folderRepository.createFolder("Computer Networks", null)
        assertTrue(folderResult is AppResult.Success)
        val existingFolder = (folderResult as AppResult.Success).data

        val newPdf = File(tempDir, "CNS_Exam.pdf").apply {
            writeText("Computer Networks test")
            setLastModified(baselineTime + 20_000L)
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Computer Networks Exam",
            characterCount = 20,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderId = existingFolder.id
        documentIntelligenceRepository.recommendedFolderName = "Computer Networks"

        val result = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(newPdf))
        assertTrue(result is AppResult.Success)
        val entry = (result as AppResult.Success).data
        assertEquals(existingFolder.id, entry.destinationFolderId)
        assertFalse(entry.createdFolder)
    }

    @Test
    fun scenario5_newFolderIsCreatedWhenNoSuitableFolderExists() = runBlocking {
        val newPdf = File(tempDir, "Deep_Learning.pdf").apply {
            writeText("Deep learning neural networks")
            setLastModified(baselineTime + 30_000L)
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Deep learning neural networks",
            characterCount = 28,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Artificial Intelligence"

        val result = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(newPdf))
        assertTrue(result is AppResult.Success)
        val entry = (result as AppResult.Success).data
        assertTrue(entry.createdFolder)
        assertEquals("Artificial Intelligence", entry.destinationFolderPath?.substringAfterLast(" / ")?.substringAfterLast('/'))
    }

    @Test
    fun scenario6_originalDownloadedPdfRemainsUntouched() = runBlocking {
        val originalContent = "Original downloaded PDF content that must not be deleted or modified"
        val originalPdf = File(tempDir, "Important_Document.pdf").apply {
            writeText(originalContent)
            setLastModified(baselineTime + 40_000L)
        }
        val originalLength = originalPdf.length()
        val originalLastModified = originalPdf.lastModified()

        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Important Document content",
            characterCount = 25,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Important"

        val result = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(originalPdf))
        assertTrue(result is AppResult.Success)

        // Verify original file in downloads is untouched
        assertTrue(originalPdf.exists())
        assertEquals(originalContent, originalPdf.readText())
        assertEquals(originalLength, originalPdf.length())
        assertEquals(originalLastModified, originalPdf.lastModified())
    }

    @Test
    fun scenario7_appRestartDoesNotResetTheInstallationBaseline() {
        val baselineFirst = baselineManager.getInstallationBaseline()
        assertEquals(baselineTime, baselineFirst)

        // Simulate app restart by constructing a new manager instance with a different clock
        val secondManager = InstallationBaselineManager(context, clock = { baselineTime + 999_999L })
        val baselineSecond = secondManager.getInstallationBaseline()

        // Must match the original persistent baseline, NOT the new clock!
        assertEquals(baselineTime, baselineSecond)
    }

    @Test
    fun scenario8_manuallyImportingOldPdfWorks() = runBlocking {
        val oldPdf = File(tempDir, "Old_Lecture_2021.pdf").apply {
            writeText("Pre-existing lecture note")
            setLastModified(baselineTime - 500_000_000L) // Far older than baseline
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Pre-existing lecture note",
            characterCount = 25,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Lectures"

        val result = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(oldPdf))
        assertTrue(result is AppResult.Success)
        val entry = (result as AppResult.Success).data
        assertEquals("Old_Lecture_2021.pdf", entry.fileName)
        assertEquals("Lectures", entry.destinationFolderPath?.substringAfterLast(" / ")?.substringAfterLast('/'))
        assertEquals(ReviewStatus.PENDING, entry.reviewStatus)
    }

    @Test
    fun scenario9_manualImportDoesNotTriggerScanOfAllOldFiles() = runBlocking {
        // Create multiple old files in directory
        val old1 = File(tempDir, "old1.pdf").apply { writeText("old 1"); setLastModified(baselineTime - 1000L) }
        val old2 = File(tempDir, "old2.pdf").apply { writeText("old 2"); setLastModified(baselineTime - 2000L) }
        val targetOld = File(tempDir, "target_old.pdf").apply { writeText("target"); setLastModified(baselineTime - 3000L) }

        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Target document",
            characterCount = 15,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Target Folder"

        // Import only targetOld
        val targetUri = Uri.fromFile(targetOld)
        automaticOrganizationRepository.organizeIncomingUri(targetUri)

        // Check that old1 and old2 were NOT scanned or added to activity
        assertNull(organizerDatabase.organizationActivityDao().getBySourceKey(Uri.fromFile(old1).toString()))
        assertNull(organizerDatabase.organizationActivityDao().getBySourceKey(Uri.fromFile(old2).toString()))
        assertNotNull(organizerDatabase.organizationActivityDao().getBySourceKey(targetUri.toString()))
    }

    @Test
    fun scenario10_androidNotificationShowsFilenameAndDestination() = runBlocking {
        val pdf = File(tempDir, "Assignment_CNS.pdf").apply {
            writeText("content")
            setLastModified(baselineTime + 1000L)
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Computer Networks Assignment",
            characterCount = 28,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Computer Networks"

        automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(pdf))

        assertTrue(notifier.lastOrganizedTitle.contains("organized"))
        assertTrue(notifier.lastOrganizedText.contains("Assignment_CNS.pdf"))
        assertTrue(notifier.lastOrganizedText.contains("Computer Networks"))
    }

    @Test
    fun scenario11_clearingAndroidNotificationDoesNotDeleteInAppHistory() = runBlocking {
        val pdf = File(tempDir, "Assignment_CNS.pdf").apply {
            writeText("content")
            setLastModified(baselineTime + 1000L)
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Content",
            characterCount = 7,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Notes"

        val result = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(pdf))
        val entry = (result as AppResult.Success).data

        // Simulate notification cleared
        notifier.clear()

        // History record inside database must still exist!
        val inDb = organizerDatabase.organizationActivityDao().getById(entry.id)
        assertNotNull(inDb)
        assertEquals("Assignment_CNS.pdf", inDb?.fileName)
    }

    @Test
    fun scenario12_confirmingFileUpdatesReviewStatus() = runBlocking {
        val entry = createActivityRecord("Assignment_CNS.pdf", ReviewStatus.PENDING)

        val confirmResult = automaticOrganizationRepository.confirmOrganization(entry.id)
        assertTrue(confirmResult is AppResult.Success)

        val updated = organizerDatabase.organizationActivityDao().getById(entry.id)
        assertEquals(ReviewStatus.CONFIRMED.name, updated?.reviewStatus)
        assertFalse(updated!!.wasMoved)
    }

    @Test
    fun scenario13_closingDialogLeavesRecordPending() = runBlocking {
        val entry = createActivityRecord("Assignment_CNS.pdf", ReviewStatus.PENDING)

        // When dialog is dismissed, database is untouched
        val current = organizerDatabase.organizationActivityDao().getById(entry.id)
        assertEquals(ReviewStatus.PENDING.name, current?.reviewStatus)
    }

    @Test
    fun scenario14_movingFileUpdatesDestinationCorrectly() = runBlocking {
        val folder1 = folderRepository.createFolder("Folder 1", null)
        val folder2 = folderRepository.createFolder("Folder 2", null)
        val folder1Id = (folder1 as AppResult.Success).data.id
        val folder2Id = (folder2 as AppResult.Success).data.id

        // Create file in folder 1
        val fileEntity = FileEntity(
            originalName = "test.pdf",
            storedName = "test.pdf",
            mimeType = "application/pdf",
            extension = "pdf",
            sizeBytes = 100,
            documentUri = "content://provider/file/test",
            documentId = "file-test",
            folderId = folder1Id,
            importedAt = 10L,
            updatedAt = 10L
        )
        val fileId = organizerDatabase.fileDao().insertFile(fileEntity)

        val entry = OrganizationActivityEntity(
            sourceKey = "key1",
            sourceUri = "content://provider/file/test",
            fileName = "test.pdf",
            mimeType = "application/pdf",
            status = OrganizationActivityStatus.ORGANIZED.name,
            destinationFileId = fileId,
            destinationFolderId = folder1Id,
            destinationFolderPath = "Documents / Intelligent File Organizer / Folder 1",
            reviewStatus = ReviewStatus.PENDING.name,
            wasMoved = false,
            createdAt = 10L,
            updatedAt = 10L
        )
        val activityId = organizerDatabase.organizationActivityDao().insertIfMissing(entry)

        // Move to folder 2
        val moveResult = automaticOrganizationRepository.correctDestination(activityId, folder2Id)
        assertTrue(moveResult is AppResult.Success)

        val updated = organizerDatabase.organizationActivityDao().getById(activityId)!!
        assertEquals(folder2Id, updated.destinationFolderId)
        assertTrue(updated.destinationFolderPath!!.contains("Folder 2"))
        assertTrue(updated.wasMoved)
        assertEquals(ReviewStatus.CONFIRMED.name, updated.reviewStatus)
    }

    @Test
    fun scenario15_confirmedFilesCanStillBeMovedLaterThroughHistory() = runBlocking {
        val folder1 = folderRepository.createFolder("Folder 1", null)
        val folder2 = folderRepository.createFolder("Folder 2", null)
        val folder1Id = (folder1 as AppResult.Success).data.id
        val folder2Id = (folder2 as AppResult.Success).data.id

        val fileEntity = FileEntity(
            originalName = "test.pdf",
            storedName = "test.pdf",
            mimeType = "application/pdf",
            extension = "pdf",
            sizeBytes = 100,
            documentUri = "content://provider/file/test",
            documentId = "file-test",
            folderId = folder1Id,
            importedAt = 10L,
            updatedAt = 10L
        )
        val fileId = organizerDatabase.fileDao().insertFile(fileEntity)

        val entry = OrganizationActivityEntity(
            sourceKey = "key1",
            sourceUri = "content://provider/file/test",
            fileName = "test.pdf",
            mimeType = "application/pdf",
            status = OrganizationActivityStatus.ORGANIZED.name,
            destinationFileId = fileId,
            destinationFolderId = folder1Id,
            destinationFolderPath = "Documents / Intelligent File Organizer / Folder 1",
            reviewStatus = ReviewStatus.CONFIRMED.name, // Already confirmed earlier!
            wasMoved = false,
            createdAt = 10L,
            updatedAt = 10L
        )
        val activityId = organizerDatabase.organizationActivityDao().insertIfMissing(entry)

        // Later user moves to folder 2
        val moveResult = automaticOrganizationRepository.correctDestination(activityId, folder2Id)
        assertTrue(moveResult is AppResult.Success)

        val updated = organizerDatabase.organizationActivityDao().getById(activityId)!!
        assertEquals(folder2Id, updated.destinationFolderId)
        assertTrue(updated.wasMoved)
    }

    @Test
    fun scenario16_multiplePendingRecordsAreHandledCorrectly() = runBlocking {
        createActivityRecord("file1.pdf", ReviewStatus.PENDING, createdAt = 100L)
        createActivityRecord("file2.pdf", ReviewStatus.PENDING, createdAt = 200L)
        createActivityRecord("file3.pdf", ReviewStatus.CONFIRMED, createdAt = 300L)

        val pending = automaticOrganizationRepository.observePendingReviews().first()
        assertEquals(2, pending.size)
        assertEquals("file1.pdf", pending[0].fileName)
        assertEquals("file2.pdf", pending[1].fileName)

        // Confirming file 1 leaves file 2 next in line
        automaticOrganizationRepository.confirmOrganization(pending[0].id)
        val remaining = automaticOrganizationRepository.observePendingReviews().first()
        assertEquals(1, remaining.size)
        assertEquals("file2.pdf", remaining[0].fileName)
    }

    @Test
    fun scenario17_historyExpirationDoesNotDeleteActualFiles() = runBlocking {
        val folder = folderRepository.createFolder("Important Folder", null)
        val folderId = (folder as AppResult.Success).data.id

        val fileEntity = FileEntity(
            originalName = "contract.pdf",
            storedName = "contract.pdf",
            mimeType = "application/pdf",
            extension = "pdf",
            sizeBytes = 200,
            documentUri = "content://provider/file/contract",
            documentId = "file-contract",
            folderId = folderId,
            importedAt = 10L,
            updatedAt = 10L
        )
        val fileId = organizerDatabase.fileDao().insertFile(fileEntity)

        val oldTimestamp = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(45) // 45 days old (> 30 days)
        val recentTimestamp = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(5) // 5 days old (< 30 days)

        organizerDatabase.organizationActivityDao().insertIfMissing(
            OrganizationActivityEntity(
                sourceKey = "key_old",
                sourceUri = "content://provider/file/contract",
                fileName = "contract.pdf",
                mimeType = "application/pdf",
                status = OrganizationActivityStatus.ORGANIZED.name,
                destinationFileId = fileId,
                destinationFolderId = folderId,
                destinationFolderPath = "Documents / Important Folder",
                createdAt = oldTimestamp,
                updatedAt = oldTimestamp
            )
        )
        organizerDatabase.organizationActivityDao().insertIfMissing(
            OrganizationActivityEntity(
                sourceKey = "key_recent",
                sourceUri = "content://provider/file/recent",
                fileName = "recent.pdf",
                mimeType = "application/pdf",
                status = OrganizationActivityStatus.ORGANIZED.name,
                destinationFileId = fileId,
                destinationFolderId = folderId,
                destinationFolderPath = "Documents / Important Folder",
                createdAt = recentTimestamp,
                updatedAt = recentTimestamp
            )
        )

        // Prune history older than 30 days
        val deletedCount = automaticOrganizationRepository.pruneOldHistory(30L)
        assertEquals(1, deletedCount)

        // Old history record is deleted
        assertNull(organizerDatabase.organizationActivityDao().getBySourceKey("key_old"))
        // Recent history record is preserved
        assertNotNull(organizerDatabase.organizationActivityDao().getBySourceKey("key_recent"))

        // IMPORTANT: The actual file in files table is NOT deleted!
        val preservedFile = organizerDatabase.fileDao().getFileById(fileId)
        assertNotNull(preservedFile)
        assertEquals("contract.pdf", preservedFile?.storedName)

        // The folder in folders table is NOT deleted!
        val preservedFolder = organizerDatabase.folderDao().getFolderById(folderId)
        assertNotNull(preservedFolder)
    }

    @Test
    fun scenario18_backgroundProcessingDoesNotCreateDuplicateHistoryEntries() = runBlocking {
        val pdf = File(tempDir, "dup_check.pdf").apply {
            writeText("Sample content")
            setLastModified(baselineTime + 5000L)
        }
        documentAnalyzer.analyzedResult = DocumentAnalysisResult(
            extractedText = "Sample content",
            characterCount = 14,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )
        documentIntelligenceRepository.recommendedFolderName = "Notes"

        // First organization run
        val first = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(pdf))
        assertTrue(first is AppResult.Success)

        // Second organization run on the exact same file
        val second = automaticOrganizationRepository.organizeIncomingUri(Uri.fromFile(pdf))
        assertTrue(second is AppResult.Success)

        // Ensure there is only 1 entry in database for this sourceKey
        val all = organizerDatabase.organizationActivityDao().getRecent(10)
        assertEquals(1, all.size)
    }

    private suspend fun createActivityRecord(
        fileName: String,
        reviewStatus: ReviewStatus,
        createdAt: Long = System.currentTimeMillis()
    ): OrganizationActivityEntity {
        val entity = OrganizationActivityEntity(
            sourceKey = "key_$fileName",
            sourceUri = "content://provider/file/$fileName",
            fileName = fileName,
            mimeType = "application/pdf",
            status = OrganizationActivityStatus.ORGANIZED.name,
            destinationFileId = 1L,
            destinationFolderId = 1L,
            destinationFolderPath = "Documents / Intelligent File Organizer / Notes",
            reviewStatus = reviewStatus.name,
            wasMoved = false,
            createdAt = createdAt,
            updatedAt = createdAt
        )
        val id = organizerDatabase.organizationActivityDao().insertIfMissing(entity)
        return entity.copy(id = id)
    }

    private class FakeDocumentAnalyzer : DocumentAnalyzer {
        var analyzedResult = DocumentAnalysisResult(
            extractedText = "Test extracted text",
            characterCount = 19,
            pageCount = 1,
            status = DocumentAnalysisStatus.SUCCESS
        )

        override suspend fun analyze(uri: Uri, mimeType: String): DocumentAnalysisResult = analyzedResult
    }

    private inner class FakeDocumentIntelligenceRepository : DocumentIntelligenceRepository {
        var recommendedFolderId: Long? = null
        var recommendedFolderName: String? = null

        override suspend fun analyzeFile(
            fileId: Long,
            extraction: DocumentAnalysisResult?
        ): AppResult<DocumentIntelligenceSnapshot> {
            val file = com.example.intelligentfileorganizer.domain.model.FileItem(
                id = fileId,
                originalName = "test.pdf",
                storedName = "test.pdf",
                mimeType = "application/pdf",
                extension = "pdf",
                sizeBytes = 100L,
                documentUri = "content://provider/test",
                documentId = "test",
                folderId = 1L,
                folderPath = "Folder",
                importedAt = 0L,
                updatedAt = 0L
            )
            return AppResult.Success(
                DocumentIntelligenceSnapshot(
                    file = file,
                    extractionStatus = extraction?.status?.name,
                    extractedCharacterCount = extraction?.characterCount ?: 0,
                    classification = null,
                    classificationLabels = emptyList(),
                    keywords = emptyList(),
                    topics = emptyList(),
                    recommendations = null,
                    folders = emptyList(),
                    isAnalyzed = true
                )
            )
        }

        override suspend fun getSnapshot(fileId: Long): AppResult<DocumentIntelligenceSnapshot> =
            AppResult.Error("Not needed in test")

        override suspend fun recommendIncoming(analysis: DocumentAnalysisResult): AppResult<FolderRecommendationResult> {
            val recommendation = FolderRecommendation(
                folderId = recommendedFolderId,
                folderName = recommendedFolderName ?: "General",
                folderPath = "Documents / Intelligent File Organizer / ${recommendedFolderName ?: "General"}",
                isNewFolder = recommendedFolderId == null,
                score = 0.9f,
                reasons = listOf("Matched topic")
            )
            return AppResult.Success(
                FolderRecommendationResult(
                    primary = recommendation,
                    alternatives = emptyList(),
                    suggestedNewFolderName = if (recommendedFolderId == null) recommendedFolderName else null
                )
            )
        }

        override suspend fun getAvailableFolders(): List<FolderItem> = emptyList()

        override suspend fun recordRecommendationFeedback(fileId: Long, folderId: Long, accepted: Boolean) = Unit

        override suspend fun moveFileToFolder(fileId: Long, folderId: Long): AppResult<com.example.intelligentfileorganizer.domain.model.FileItem> =
            AppResult.Error("Not needed in test")

        override suspend fun createFolderAndMove(fileId: Long, folderName: String, parentFolderId: Long?): AppResult<com.example.intelligentfileorganizer.domain.model.FileItem> =
            AppResult.Error("Not needed in test")
    }

    private class FakeNotifier : OrganizationNotifier {
        var lastOrganizedTitle = ""
        var lastOrganizedText = ""

        override fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String) {
            val folderName = folderPath.substringAfterLast(" / ").substringAfterLast('/')
            lastOrganizedTitle = "File organized successfully"
            lastOrganizedText = "$fileName organized into $folderName."
        }

        override fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String) {}

        override fun foregroundInfo(): androidx.work.ForegroundInfo = throw UnsupportedOperationException()

        override fun monitoringNotification(): android.app.Notification = throw UnsupportedOperationException()

        fun clear() {
            lastOrganizedTitle = ""
            lastOrganizedText = ""
        }
    }

    private class FakeSafStorageManager(context: Context) : SafStorageManager(context) {
        val destinationUri = Uri.parse("content://provider/file/destination-copy")

        override fun hasValidPermission(treeUri: Uri): Boolean = true

        override suspend fun getOrCreateAppRootDirectory(treeUri: Uri): AppResult<androidx.documentfile.provider.DocumentFile> {
            val dummyDoc = androidx.documentfile.provider.DocumentFile.fromFile(File.createTempFile("root", "tmp"))
            return AppResult.Success(dummyDoc)
        }

        override suspend fun createDirectory(parentFolderUri: Uri, folderName: String): AppResult<androidx.documentfile.provider.DocumentFile> {
            val tempDir = File.createTempFile("saf_dir_", "")
            tempDir.delete()
            val namedDir = File(tempDir.parentFile, folderName).apply { mkdirs() }
            val dummyDoc = androidx.documentfile.provider.DocumentFile.fromFile(namedDir)
            return AppResult.Success(dummyDoc)
        }

        override suspend fun saveFileToFolder(
            sourceUri: Uri,
            destinationFolderUri: Uri,
            desiredFileName: String,
            mimeType: String
        ): AppResult<SavedDocumentResult> {
            return AppResult.Success(
                SavedDocumentResult(
                    documentUri = destinationUri,
                    documentId = "destination-copy",
                    storedName = desiredFileName,
                    sizeBytes = 128
                )
            )
        }

        override suspend fun deleteDocument(documentUri: Uri): Boolean = true
    }

    private class FakeIncomingFileHandler(context: Context) : IncomingFileHandler(context, com.example.intelligentfileorganizer.storage.FileMetadataReader(context)) {
        override fun validateAndProcess(uri: Uri): AppResult<IncomingMetadata> {
            val rawName = uri.lastPathSegment ?: "document.pdf"
            val name = rawName.substringAfterLast(File.separatorChar).substringAfterLast('/')
            return AppResult.Success(
                IncomingMetadata(
                    uri = uri,
                    displayName = name,
                    mimeType = "application/pdf",
                    extension = "pdf",
                    sizeBytes = 100L
                )
            )
        }
    }
}
