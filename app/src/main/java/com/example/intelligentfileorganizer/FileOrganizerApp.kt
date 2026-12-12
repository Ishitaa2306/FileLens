package com.example.intelligentfileorganizer

import android.app.Application
import com.example.intelligentfileorganizer.data.local.AnalysisDatabase
import com.example.intelligentfileorganizer.data.local.OrganizerDatabase
import com.example.intelligentfileorganizer.data.repository.FileRepository
import com.example.intelligentfileorganizer.data.repository.FolderRepository
import com.example.intelligentfileorganizer.data.repository.AutomaticOrganizationRepository
import com.example.intelligentfileorganizer.data.repository.DownloadMonitoringController
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import com.example.intelligentfileorganizer.data.repository.RoomAnalysisRepository
import com.example.intelligentfileorganizer.data.repository.RoomDocumentIntelligenceRepository
import com.example.intelligentfileorganizer.data.repository.StorageRepository
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalyzer
import com.example.intelligentfileorganizer.domain.analyzer.OcrDocumentAnalyzer
import com.example.intelligentfileorganizer.domain.analyzer.SupplementalTextExtractor
import com.example.intelligentfileorganizer.storage.FileMetadataReader
import com.example.intelligentfileorganizer.storage.IncomingFileHandler
import com.example.intelligentfileorganizer.storage.PdfPreviewGenerator
import com.example.intelligentfileorganizer.storage.SafStorageManager

class AppContainer(private val application: Application) {
    val database: OrganizerDatabase by lazy {
        OrganizerDatabase.getInstance(application)
    }

    val analysisDatabase: AnalysisDatabase by lazy {
        AnalysisDatabase.getInstance(application)
    }

    val safStorageManager: SafStorageManager by lazy {
        SafStorageManager(application)
    }

    val fileMetadataReader: FileMetadataReader by lazy {
        FileMetadataReader(application)
    }

    val pdfPreviewGenerator: PdfPreviewGenerator by lazy {
        PdfPreviewGenerator(application)
    }

    val incomingFileHandler: IncomingFileHandler by lazy {
        IncomingFileHandler(application, fileMetadataReader)
    }

    private val documentAnalyzerDelegate = lazy<DocumentAnalyzer> {
        OcrDocumentAnalyzer(application)
    }

    val documentAnalyzer: DocumentAnalyzer by documentAnalyzerDelegate
    val supplementalTextExtractor: SupplementalTextExtractor by lazy {
        SupplementalTextExtractor(application.contentResolver::openInputStream)
    }

    fun releaseDocumentAnalyzer() {
        if (documentAnalyzerDelegate.isInitialized()) {
            (documentAnalyzerDelegate.value as? OcrDocumentAnalyzer)?.close()
        }
    }

    val storageRepository: StorageRepository by lazy {
        StorageRepository(
            storageConfigDao = database.storageConfigDao(),
            safStorageManager = safStorageManager
        )
    }

    val folderRepository: FolderRepository by lazy {
        FolderRepository(
            folderDao = database.folderDao(),
            storageRepository = storageRepository,
            safStorageManager = safStorageManager,
            fileDao = database.fileDao(),
            organizationActivityDao = database.organizationActivityDao()
        )
    }

    val recycledFolderStore: com.example.intelligentfileorganizer.data.repository.RecycledFolderStore by lazy {
        com.example.intelligentfileorganizer.data.repository.RecycledFolderStore(application)
    }

    val fileRepository: FileRepository by lazy {
        FileRepository(
            fileDao = database.fileDao(),
            folderDao = database.folderDao(),
            safStorageManager = safStorageManager,
            analysisRepository = analysisRepository,
            organizationActivityDao = database.organizationActivityDao(),
            storageConfigDao = database.storageConfigDao(),
            recycleBinDir = java.io.File(application.filesDir, "recycle_bin"),
            recycledFolderStore = recycledFolderStore
        )
    }

    val retentionScheduler: com.example.intelligentfileorganizer.retention.RetentionScheduler by lazy {
        com.example.intelligentfileorganizer.retention.RetentionScheduler(application)
    }

    val analysisRepository: AnalysisRepository by lazy {
        RoomAnalysisRepository(analysisDatabase)
    }

    val documentIntelligenceRepository: DocumentIntelligenceRepository by lazy {
        RoomDocumentIntelligenceRepository(
            documentAnalyzer = documentAnalyzer,
            analysisRepository = analysisRepository,
            fileRepository = fileRepository,
            folderRepository = folderRepository
        )
    }

    val notifier: DownloadNotificationManager by lazy {
        DownloadNotificationManager(application)
    }

    val duplicateDownloadStore: com.example.intelligentfileorganizer.data.repository.DuplicateDownloadStore by lazy {
        com.example.intelligentfileorganizer.data.repository.DuplicateDownloadStore(application)
    }

    val installationBaselineManager: com.example.intelligentfileorganizer.data.repository.InstallationBaselineManager by lazy {
        com.example.intelligentfileorganizer.data.repository.InstallationBaselineManager(application)
    }

    val automaticOrganizationRepository: AutomaticOrganizationRepository by lazy {
        AutomaticOrganizationRepository(
            context = application,
            fileRepository = fileRepository,
            folderRepository = folderRepository,
            storageRepository = storageRepository,
            incomingFileHandler = incomingFileHandler,
            documentAnalyzer = documentAnalyzer,
            supplementalTextExtractor = supplementalTextExtractor,
            documentIntelligenceRepository = documentIntelligenceRepository,
            analysisRepository = analysisRepository,
            activityDao = database.organizationActivityDao(),
            notifier = notifier,
            installationBaselineManager = installationBaselineManager,
            duplicateDownloadStore = duplicateDownloadStore,
            monitoringBoundaryProvider = downloadMonitoringController
        )
    }

    val downloadMonitoringController: DownloadMonitoringController by lazy {
        DownloadMonitoringController(application)
    }

    suspend fun pruneOrphanedAnalysis() {
        val existingFileIds = database.fileDao().getAllFiles().mapTo(mutableSetOf()) { it.id }
        val existingFolderIds = database.folderDao().getAllFolders().mapTo(mutableSetOf()) { it.id }
        analysisRepository.deleteOrphanedAnalysis(existingFileIds)
        analysisRepository.deleteRecommendationFeedbackForMissingFolders(existingFolderIds)
        if (existingFileIds.isEmpty()) {
            database.organizationActivityDao().markAllFilesMissing()
        } else {
            database.organizationActivityDao().markMissingFiles(existingFileIds.toList())
        }
        automaticOrganizationRepository.pruneOldHistory()
    }
}

class FileOrganizerApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        if (::container.isInitialized) {
            container.releaseDocumentAnalyzer()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN && ::container.isInitialized) {
            container.releaseDocumentAnalyzer()
        }
    }
}

