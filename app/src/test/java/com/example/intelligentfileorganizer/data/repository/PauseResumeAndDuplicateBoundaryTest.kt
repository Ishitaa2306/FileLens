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
import com.example.intelligentfileorganizer.storage.FileMetadataReader
import com.example.intelligentfileorganizer.storage.IncomingFileHandler
import com.example.intelligentfileorganizer.storage.OrganizationNotifier
import com.example.intelligentfileorganizer.storage.SafStorageManager
import com.example.intelligentfileorganizer.storage.SavedDocumentResult
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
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
import java.io.File
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PauseResumeAndDuplicateBoundaryTest {

    private lateinit var context: Context
    private lateinit var db: OrganizerDatabase
    private lateinit var analysisDb: AnalysisDatabase
    private lateinit var analysisRepository: AnalysisRepository
    private lateinit var fileRepository: FileRepository
    private lateinit var folderRepository: FolderRepository
    private lateinit var storageRepository: StorageRepository
    private lateinit var duplicateStore: DuplicateDownloadStore
    private lateinit var notifier: RecordingNotifier
    private lateinit var safRoot: File
    private lateinit var downloadsDir: File
    private lateinit var clockMs: AtomicLong
    private lateinit var analyzedUris: MutableList<String>

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("automatic_organization", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(InstallationBaselineManager.PREFERENCES_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("duplicate_downloads_store", Context.MODE_PRIVATE).edit().clear().commit()

        safRoot = File(context.cacheDir, "pr_saf_${System.currentTimeMillis()}").apply { mkdirs() }
        downloadsDir = File(context.cacheDir, "pr_dl_${System.currentTimeMillis()}").apply { mkdirs() }
        clockMs = AtomicLong(10_000L)
        analyzedUris = mutableListOf()

        db = Room.inMemoryDatabaseBuilder(context, OrganizerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisDb = Room.inMemoryDatabaseBuilder(context, AnalysisDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        analysisRepository = RoomAnalysisRepository(analysisDb)

        val fakeSaf = TestSafStorageManager(context, safRoot)
        fileRepository = FileRepository(
            fileDao = db.fileDao(),
            folderDao = db.folderDao(),
            safStorageManager = fakeSaf,
            analysisRepository = analysisRepository,
            fileMoveStorage = fakeSaf,
            organizationActivityDao = db.organizationActivityDao()
        )
        storageRepository = StorageRepository(db.storageConfigDao(), fakeSaf)
        db.storageConfigDao().insertOrUpdate(
            StorageConfigEntity(
                id = 1,
                treeUri = Uri.fromFile(safRoot).toString(),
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
        duplicateStore = DuplicateDownloadStore(context)
        notifier = RecordingNotifier()
    }

    @After
    fun tearDown() {
        db.close()
        analysisDb.close()
        safRoot.deleteRecursively()
        downloadsDir.deleteRecursively()
    }

    private fun buildController(): DownloadMonitoringController =
        DownloadMonitoringController(
            context = context,
            clock = { clockMs.get() },
            rootsProvider = { listOf(downloadsDir) },
            workManagerProvider = { null },
            downloadAccessProvider = { true }
        )

    private fun buildRepo(controller: DownloadMonitoringController): AutomaticOrganizationRepository {
        val baseline = InstallationBaselineManager(context, clock = { 1_000L })
        baseline.seedBaselineFiles(emptyList())
        return AutomaticOrganizationRepository(
            context = context,
            fileRepository = fileRepository,
            folderRepository = folderRepository,
            storageRepository = storageRepository,
            incomingFileHandler = IncomingFileHandler(context, FileMetadataReader(context)),
            documentAnalyzer = object : DocumentAnalyzer {
                override suspend fun analyze(uri: Uri, mimeType: String): DocumentAnalysisResult {
                    analyzedUris.add(uri.toString())
                    return DocumentAnalysisResult(
                        extractedText = "Document content for ${uri.lastPathSegment}",
                        characterCount = 30,
                        pageCount = 1,
                        status = DocumentAnalysisStatus.SUCCESS
                    )
                }
            },
            supplementalTextExtractor = SupplementalTextExtractor(context.contentResolver::openInputStream),
            documentIntelligenceRepository = TestDocIntelligence(),
            analysisRepository = analysisRepository,
            activityDao = db.organizationActivityDao(),
            notifier = notifier,
            installationBaselineManager = baseline,
            duplicateDownloadStore = duplicateStore,
            monitoringBoundaryProvider = controller,
            monitoredRootsProvider = { listOf(downloadsDir) }
        )
    }

    @Test
    fun acceptanceTest_activeA_pauseBC_resumeD_restartPreservesIgnoredBC() = runBlocking {
        // 1. Activate monitoring at t=10_000
        clockMs.set(10_000L)
        val controller1 = buildController()
        assertTrue(controller1.setEnabled(true))
        val repo1 = buildRepo(controller1)

        // 2. Download A.pdf while active (t=12_000)
        clockMs.set(12_000L)
        val fileA = File(downloadsDir, "A.pdf").apply {
            writeText("content-A")
            setLastModified(12_000L)
        }
        assertEquals(1, repo1.organizeObservedFiles(listOf(fileA)))
        assertFalse("A.pdf should be moved out of Downloads", fileA.exists())
        assertEquals(listOf("A.pdf"), fileRepository.getAllFiles().map { it.storedName })

        // 3. Pause monitoring at t=15_000
        clockMs.set(15_000L)
        assertTrue(controller1.setEnabled(false))
        assertFalse(controller1.isEnabled())

        // 4. Download B.pdf and C.pdf while paused (t=20_000, t=25_000)
        val fileB = File(downloadsDir, "B.pdf").apply {
            writeText("content-B")
            setLastModified(20_000L)
        }
        val fileC = File(downloadsDir, "C.pdf").apply {
            writeText("content-C")
            setLastModified(25_000L)
        }
        // Even if worker runs while paused, B and C must not be read or organized
        assertEquals(0, repo1.organizeObservedFiles(listOf(fileB, fileC)))
        assertFalse(analyzedUris.any { it.endsWith("B.pdf") || it.endsWith("C.pdf") })

        // 5. Resume monitoring at t=30_000 (NO catch-up scan!)
        clockMs.set(30_000L)
        assertTrue(controller1.setEnabled(true))
        assertTrue(controller1.isEnabled())

        // Even if a periodic scan runs after resume, B.pdf and C.pdf remain completely ignored and unread
        repo1.scanDownloads()
        assertFalse(analyzedUris.any { it.endsWith("B.pdf") || it.endsWith("C.pdf") })
        assertTrue(fileB.exists())
        assertTrue(fileC.exists())

        // 6. Download D.pdf after resume (t=35_000) -> organized!
        clockMs.set(35_000L)
        val fileD = File(downloadsDir, "D.pdf").apply {
            writeText("content-D")
            setLastModified(35_000L)
        }
        assertEquals(1, repo1.organizeObservedFiles(listOf(fileD)))
        assertFalse("D.pdf should be moved out of Downloads", fileD.exists())

        // 7. Simulate app restart by constructing fresh controller + repo instances
        val controllerAfterRestart = buildController()
        assertTrue(controllerAfterRestart.isEnabled())
        val repoAfterRestart = buildRepo(controllerAfterRestart)
        repoAfterRestart.scanDownloads()

        // Verify ONLY A.pdf and D.pdf were ever read/organized; B.pdf and C.pdf remain untouched & unread
        val organizedNames = fileRepository.getAllFiles().map { it.storedName }.toSet()
        assertEquals(setOf("A.pdf", "D.pdf"), organizedNames)
        assertFalse(analyzedUris.any { it.endsWith("B.pdf") || it.endsWith("C.pdf") })
        assertTrue(fileB.exists())
        assertTrue(fileC.exists())
    }

    @Test
    fun redownloadingMovedFile_triggersDuplicatePromptEvenWithSamePath() = runBlocking {
        clockMs.set(10_000L)
        val controller = buildController()
        assertTrue(controller.setEnabled(true))
        val repo = buildRepo(controller)

        // First download of A.pdf -> moved out of Downloads
        val fileA1 = File(downloadsDir, "A.pdf").apply {
            writeText("exact-same-payload-bytes")
            setLastModified(12_000L)
        }
        assertEquals(1, repo.organizeObservedFiles(listOf(fileA1)))
        assertFalse(fileA1.exists())
        assertEquals(1, fileRepository.getAllFiles().size)

        // Second download of A.pdf (even with identical timestamp & path!) -> must detect duplicate
        val fileA2 = File(downloadsDir, "A.pdf").apply {
            writeText("exact-same-payload-bytes")
            setLastModified(12_000L)
        }
        assertEquals(0, repo.organizeObservedFiles(listOf(fileA2)))
        assertEquals(1, duplicateStore.pendingDuplicates.value.size)
        assertEquals(1, notifier.duplicateNotifs.size)
        // Still only 1 copy stored in FileLens folders!
        assertEquals(1, fileRepository.getAllFiles().size)
    }

    private class RecordingNotifier : OrganizationNotifier {
        val organizedNotifs = mutableListOf<String>()
        val duplicateNotifs = mutableListOf<String>()

        override fun notifyOrganized(fileName: String, folderPath: String, sourceKey: String) {
            organizedNotifs.add("$fileName -> $folderPath")
        }

        override fun notifyNeedsAttention(fileName: String, message: String, sourceKey: String) {}

        override fun notifyDuplicateDownload(
            duplicateId: String,
            fileName: String,
            existingFolderPath: String,
            existingFileId: Long
        ) {
            duplicateNotifs.add(fileName)
        }

        override fun foregroundInfo(): androidx.work.ForegroundInfo = throw UnsupportedOperationException()
        override fun monitoringNotification(): android.app.Notification = throw UnsupportedOperationException()
    }

    private class TestDocIntelligence : DocumentIntelligenceRepository {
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
        override suspend fun getSnapshot(fileId: Long): AppResult<DocumentIntelligenceSnapshot> = AppResult.Error("Unused")
        override suspend fun recommendIncoming(extraction: DocumentAnalysisResult): AppResult<FolderRecommendationResult> =
            AppResult.Success(
                FolderRecommendationResult(
                    primary = FolderRecommendation(null, "General", "", true, 0.9f, listOf("Default")),
                    alternatives = emptyList(),
                    suggestedNewFolderName = "General"
                )
            )
        override suspend fun getAvailableFolders(): List<FolderItem> = emptyList()
        override suspend fun recordRecommendationFeedback(fileId: Long, folderId: Long, accepted: Boolean) = Unit
        override suspend fun moveFileToFolder(fileId: Long, folderId: Long): AppResult<FileItem> = AppResult.Error("Unused")
        override suspend fun createFolderAndMove(fileId: Long, folderName: String, parentFolderId: Long?): AppResult<FileItem> = AppResult.Error("Unused")
    }

    private class TestSafStorageManager(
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
