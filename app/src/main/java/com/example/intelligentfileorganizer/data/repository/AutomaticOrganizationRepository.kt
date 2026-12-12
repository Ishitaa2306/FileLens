package com.example.intelligentfileorganizer.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import com.example.intelligentfileorganizer.data.local.dao.OrganizationActivityDao
import com.example.intelligentfileorganizer.data.local.entity.OrganizationActivityEntity
import com.example.intelligentfileorganizer.domain.analysis.DocumentIntelligenceRepository
import com.example.intelligentfileorganizer.domain.analysis.AnalysisRepository
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisStatus
import com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalyzer
import com.example.intelligentfileorganizer.domain.analyzer.SupplementalTextExtractor
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.domain.model.OrganizationActivity
import com.example.intelligentfileorganizer.domain.model.OrganizationActivityStatus
import com.example.intelligentfileorganizer.storage.DownloadAccessManager
import com.example.intelligentfileorganizer.storage.DownloadNotificationManager
import com.example.intelligentfileorganizer.storage.IncomingFileHandler
import com.example.intelligentfileorganizer.storage.IncomingMetadata
import com.example.intelligentfileorganizer.storage.OrganizationNotifier
import com.example.intelligentfileorganizer.util.AppResult
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.util.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

data class ExistingAnalysisBatch(
    val hasMoreFiles: Boolean,
    val lastProcessedFileId: Long
)

data class DownloadScanBatch(
    val organizedCount: Int,
    val hasMoreFiles: Boolean,
    val lastProcessedPath: String?,
    val reachedSafetyLimit: Boolean
)

private data class DownloadFileListing(
    val files: List<File>,
    val reachedSafetyLimit: Boolean
)

class AutomaticOrganizationRepository(
    private val context: Context,
    private val fileRepository: FileRepository,
    private val folderRepository: FolderRepository,
    private val storageRepository: StorageRepository,
    private val incomingFileHandler: IncomingFileHandler,
    private val documentAnalyzer: DocumentAnalyzer,
    private val supplementalTextExtractor: SupplementalTextExtractor,
    private val documentIntelligenceRepository: DocumentIntelligenceRepository,
    private val analysisRepository: AnalysisRepository,
    private val activityDao: OrganizationActivityDao,
    private val notifier: OrganizationNotifier,
    val installationBaselineManager: InstallationBaselineManager = InstallationBaselineManager(context),
    private val duplicateDownloadStore: DuplicateDownloadStore? = null,
    private val monitoringBoundaryProvider: MonitoringBoundaryProvider? = null,
    private val monitoredRootsProvider: (() -> List<File>)? = null
) {
    private val operationMutex = Mutex()

    fun observeRecentActivity(limit: Int = 20): Flow<List<OrganizationActivity>> =
        activityDao.observeRecent(limit).map { entries -> entries.map { it.toDomain() } }

    fun observePendingReviews(): Flow<List<OrganizationActivity>> =
        activityDao.observePendingReviews().map { entries -> entries.map { it.toDomain() } }

    fun observeHistory(limit: Int = 200): Flow<List<OrganizationActivity>> =
        activityDao.observeHistory(limit).map { entries -> entries.map { it.toDomain() } }

    suspend fun pruneOldHistory(retentionDays: Long = DEFAULT_HISTORY_RETENTION_DAYS): Int =
        withContext(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(retentionDays)
            activityDao.deleteOlderThan(cutoff)
        }

    suspend fun confirmOrganization(activityId: Long): AppResult<OrganizationActivity> =
        withContext(Dispatchers.IO) {
            operationMutex.withLock {
                val current = activityDao.getById(activityId)
                    ?: return@withContext AppResult.Error("This organization entry is no longer available.")
                val updated = current.copy(
                    reviewStatus = com.example.intelligentfileorganizer.domain.model.ReviewStatus.CONFIRMED.name,
                    updatedAt = System.currentTimeMillis()
                )
                activityDao.update(updated)
                AppResult.Success(updated.toDomain())
            }
        }

    suspend fun organizeIncomingUri(uri: Uri): AppResult<OrganizationActivity> =
        organizeIncomingUri(uri, allowDuplicate = false)

    suspend fun organizeIncomingUri(
        uri: Uri,
        allowDuplicate: Boolean
    ): AppResult<OrganizationActivity> =
        withContext(Dispatchers.IO) {
            if (!storageRepository.verifyPermission()) {
                return@withContext AppResult.Error(
                    "Choose or restore a Documents destination before organizing imported files."
                )
            }
            val metadata = try {
                when (val result = incomingFileHandler.validateAndProcess(uri)) {
                    is AppResult.Success -> result.data
                    is AppResult.Error -> {
                        val sourceKey = uri.toString()
                        recordFailure(
                            sourceKey = sourceKey,
                            sourceUri = uri.toString(),
                            fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "Unknown file",
                            mimeType = "",
                            message = result.message
                        )
                        return@withContext AppResult.Error(result.message, result.cause)
                    }
                    AppResult.Loading -> return@withContext AppResult.Error("The file could not be inspected.")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@withContext AppResult.Error(
                    "The selected file could not be read: ${error.localizedMessage ?: "Unknown error"}",
                    error
                )
            }
            val baseKey = uri.toString()
            val effectiveKey = if (allowDuplicate &&
                (activityDao.getBySourceKey(baseKey) != null || fileRepository.getFileBySourceKey(baseKey) != null)
            ) {
                "$baseKey|dup-${System.currentTimeMillis()}"
            } else {
                baseKey
            }
            organize(metadata, effectiveKey)
        }

    suspend fun findDuplicateForIncomingUri(uri: Uri): Pair<IncomingMetadata, FileItem>? =
        withContext(Dispatchers.IO) {
            val metadata = (incomingFileHandler.validateAndProcess(uri) as? AppResult.Success)?.data
                ?: return@withContext null
            val duplicate = findDuplicateExistingFile(
                incomingUri = metadata.uri,
                sizeBytes = metadata.sizeBytes,
                fileName = metadata.displayName,
                mimeType = metadata.mimeType,
                excludeSourceKey = null
            ) ?: return@withContext null
            metadata to duplicate
        }

    suspend fun resolvePendingDuplicate(
        duplicateId: String,
        action: DuplicateResolutionAction
    ): AppResult<FileItem?> = withContext(Dispatchers.IO) {
        val pending = duplicateDownloadStore?.removePending(duplicateId)
            ?: return@withContext AppResult.Success(null)
        notifier.dismissNotification(DownloadNotificationManager.duplicateNotificationId(duplicateId))
        val sourceFile = File(pending.sourceFilePath)

        when (action) {
            DuplicateResolutionAction.STILL_DOWNLOAD -> {
                if (!sourceFile.exists()) {
                    return@withContext AppResult.Error("The downloaded file is no longer available in Downloads.")
                }
                val metadata = metadataFor(sourceFile) ?: IncomingMetadata(
                    uri = Uri.fromFile(sourceFile),
                    displayName = pending.fileName,
                    mimeType = pending.mimeType.ifBlank { MimeTypeUtils.resolveMimeType(null, sourceFile.name) },
                    extension = FileNameUtils.extractExtension(sourceFile.name),
                    sizeBytes = sourceFile.length()
                )
                val effectiveKey = "${pending.sourceKey}|dup-${System.currentTimeMillis()}"
                when (val result = organize(metadata, effectiveKey, moveSourceFile = sourceFile)) {
                    is AppResult.Success -> {
                        val saved = result.data.destinationFileId?.let { fileRepository.getFileById(it) }
                        AppResult.Success(saved)
                    }
                    is AppResult.Error -> AppResult.Error(result.message, result.cause)
                    AppResult.Loading -> AppResult.Loading
                }
            }
            DuplicateResolutionAction.OPEN_EXISTING -> {
                runCatching { if (sourceFile.exists()) sourceFile.delete() }
                AppResult.Success(fileRepository.getFileById(pending.existingFileId))
            }
            DuplicateResolutionAction.CANCEL -> {
                duplicateDownloadStore.markCancelled(pending.sourceKey)
                runCatching { if (sourceFile.exists()) sourceFile.delete() }
                AppResult.Success(null)
            }
        }
    }

    suspend fun organizeObservedFiles(files: List<File>): Int =
        withContext(Dispatchers.IO) {
            if (!storageRepository.verifyPermission()) return@withContext 0
            if (monitoringBoundaryProvider != null && !monitoringBoundaryProvider.isMonitoringEnabled()) {
                return@withContext 0
            }
            var organizedCount = 0
            for (file in files) {
                currentCoroutineContext().ensureActive()
                if (monitoringBoundaryProvider != null && !monitoringBoundaryProvider.isMonitoringEnabled()) {
                    break
                }
                if (!file.exists() || !file.isFile) continue
                if (monitoringBoundaryProvider != null && !monitoringBoundaryProvider.isEligibleForAutomaticOrganization(file)) {
                    continue
                }
                if (processDownloadedFile(file)) {
                    organizedCount++
                }
            }
            organizedCount
        }

    suspend fun scanDownloads(afterPath: String? = null): AppResult<DownloadScanBatch> =
        withContext(Dispatchers.IO) {
        if (!storageRepository.verifyPermission()) {
            return@withContext AppResult.Error(
                "Choose or restore a Documents destination before scanning Downloads."
            )
        }
        if (monitoredRootsProvider == null && !DownloadAccessManager.hasDownloadAccess(context)) {
            return@withContext AppResult.Error(
                "Automatic Downloads access is unavailable. You can still import files manually."
            )
        }
        val roots = monitoredRootsProvider?.invoke()?.filter { it.exists() && it.isDirectory && it.canRead() }
            ?: DownloadAccessManager.getExistingMonitoredRoots()
        if (roots.isEmpty()) {
            return@withContext AppResult.Error("None of the monitored document folders can be accessed.")
        }
        try {
            val listing = collectDownloadFiles(roots)
            val candidates = listing.files
                .filter { afterPath == null || it.canonicalPath > afterPath }
            val batch = candidates.take(MAX_SCAN_BATCH_SIZE)
            var processedCount = 0
            Log.d(TAG, "Scanning incoming batch: ${batch.size} candidates out of ${candidates.size} eligible files across ${roots.size} roots.")
            for (file in batch) {
                currentCoroutineContext().ensureActive()
                if (monitoringBoundaryProvider != null && !monitoringBoundaryProvider.isMonitoringEnabled()) {
                    break
                }
                if (monitoringBoundaryProvider != null && !monitoringBoundaryProvider.isEligibleForAutomaticOrganization(file)) {
                    continue
                }
                if (processDownloadedFile(file)) {
                    processedCount++
                }
            }
            AppResult.Success(
                DownloadScanBatch(
                    organizedCount = processedCount,
                    hasMoreFiles = candidates.size > batch.size,
                    lastProcessedPath = batch.lastOrNull()?.canonicalPath,
                    reachedSafetyLimit = listing.reachedSafetyLimit
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: SecurityException) {
            AppResult.Error("Downloads access was denied. Enable access again or import files manually.", error)
        } catch (error: Exception) {
            AppResult.Error(
                "Downloads could not be scanned: ${error.localizedMessage ?: "Unknown storage error"}",
                error
            )
        }
    }

    private suspend fun processDownloadedFile(file: File): Boolean {
        val isAfter = installationBaselineManager.isDownloadedAfterBaseline(file)
        Log.d(TAG, "Checking file: ${file.name}, isAfterBaseline=$isAfter")
        if (!isAfter) return false
        val metadata = metadataFor(file)
        if (metadata == null) {
            Log.w(TAG, "Could not resolve metadata for file: ${file.name}")
            return false
        }
        val sourceKey = sourceKeyFor(file)
        if (duplicateDownloadStore?.isCancelled(sourceKey) == true) {
            return false
        }
        if (metadata.sizeBytes > MAX_AUTOMATIC_FILE_BYTES) {
            Log.i(TAG, "File ${file.name} exceeds max automatic bytes limit ($MAX_AUTOMATIC_FILE_BYTES). Recording failure.")
            recordFailure(
                sourceKey = sourceKey,
                sourceUri = metadata.uri.toString(),
                fileName = metadata.displayName,
                mimeType = metadata.mimeType,
                message = "This file is larger than the 100 MB automatic-processing limit. The original was left untouched."
            )
            return false
        }

        // Check for duplicate against active organized files BEFORE checking prior sourceKey,
        // so re-downloading the exact same file after it was moved out still triggers the 3-option prompt.
        val existingDuplicate = findDuplicateExistingFile(
            incomingUri = metadata.uri,
            sizeBytes = metadata.sizeBytes,
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            excludeSourceKey = null
        )
        if (existingDuplicate != null) {
            val existingFolderPath = folderRepository.getReadablePath(existingDuplicate.folderId)
            val duplicateId = "${sourceKey.hashCode()}_${System.currentTimeMillis()}"
            val pending = PendingDuplicateDownload(
                id = duplicateId,
                sourceKey = sourceKey,
                sourceFilePath = file.canonicalPath,
                fileName = metadata.displayName,
                mimeType = metadata.mimeType,
                sizeBytes = metadata.sizeBytes,
                existingFileId = existingDuplicate.id,
                existingFileName = existingDuplicate.storedName,
                existingFolderPath = existingFolderPath,
                detectedAt = System.currentTimeMillis()
            )
            val added = duplicateDownloadStore?.addPending(pending) ?: false
            if (added) {
                notifier.notifyDuplicateDownload(
                    duplicateId = duplicateId,
                    fileName = pending.fileName,
                    existingFolderPath = existingFolderPath,
                    existingFileId = existingDuplicate.id
                )
            }
            return false
        }

        val previous = activityDao.getBySourceKey(sourceKey)
        val alreadyOrganized = previous?.status == OrganizationActivityStatus.ORGANIZED.name &&
            previous.destinationFileId?.let { fileRepository.getFileById(it) } != null
        if (alreadyOrganized) {
            return false
        }

        Log.i(TAG, "Starting automatic organization (move) for: ${file.name}")
        val result = organize(metadata, sourceKey, moveSourceFile = file)
        return result is AppResult.Success
    }

    suspend fun analyzeExistingFiles(
        limit: Int = MAX_BACKFILL_FILES,
        afterFileId: Long = 0L,
        forceReanalysis: Boolean = false
    ): ExistingAnalysisBatch =
        withContext(Dispatchers.IO) {
            operationMutex.withLock {
                val candidates = mutableListOf<com.example.intelligentfileorganizer.domain.model.FileItem>()
                for (file in fileRepository.getAllFiles().sortedBy { it.id }) {
                    if (file.id <= afterFileId) continue
                    if (forceReanalysis || analysisRepository.getDocumentText(file.id) == null) {
                        candidates += file
                    }
                }
                val batch = candidates.take(limit)
                batch.forEach { file ->
                    currentCoroutineContext().ensureActive()
                    try {
                        val result = extractDocument(
                            Uri.parse(file.documentUri),
                            file.mimeType,
                            file.extension
                        )
                        if (result.status == DocumentAnalysisStatus.SUCCESS ||
                            result.status == DocumentAnalysisStatus.EMPTY ||
                            result.status == DocumentAnalysisStatus.UNSUPPORTED_TYPE
                        ) {
                            documentIntelligenceRepository.analyzeFile(file.id, result)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w(TAG, "Existing file ${file.id} could not be analyzed during folder learning.", error)
                    }
                }
                ExistingAnalysisBatch(
                    hasMoreFiles = candidates.size > batch.size,
                    lastProcessedFileId = batch.lastOrNull()?.id ?: afterFileId
                )
            }
        }

    suspend fun correctDestination(
        activityId: Long,
        targetFolderId: Long
    ): AppResult<OrganizationActivity> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            val current = activityDao.getById(activityId)
                ?: return@withContext AppResult.Error("This organization entry is no longer available.")
            val fileId = current.destinationFileId
                ?: return@withContext AppResult.Error("There is no organized copy to move.")
            if (folderRepository.getFolderById(targetFolderId) == null) {
                return@withContext AppResult.Error("The selected folder is no longer available.")
            }
            val previousFolderId = current.destinationFolderId
            when (val moved = fileRepository.moveFileToFolder(fileId, targetFolderId)) {
                is AppResult.Success -> {
                    val path = folderRepository.getReadablePath(targetFolderId)
                    val updated = current.copy(
                        fileName = moved.data.storedName,
                        destinationFolderId = targetFolderId,
                        destinationFolderPath = path,
                        reviewStatus = com.example.intelligentfileorganizer.domain.model.ReviewStatus.CONFIRMED.name,
                        wasMoved = true,
                        detail = "Destination corrected by the user.",
                        updatedAt = System.currentTimeMillis()
                    )
                    activityDao.update(updated)
                    if (previousFolderId != null && previousFolderId != targetFolderId) {
                        recordCorrectionFeedback(fileId, previousFolderId, targetFolderId)
                    }
                    AppResult.Success(updated.toDomain())
                }
                is AppResult.Error -> AppResult.Error(moved.message, moved.cause)
                AppResult.Loading -> AppResult.Error("The file move did not complete.")
            }
        }
    }

    private suspend fun organize(
        metadata: IncomingMetadata,
        sourceKey: String,
        moveSourceFile: File? = null
    ): AppResult<OrganizationActivity> = operationMutex.withLock {
        try {
            val prior = activityDao.getBySourceKey(sourceKey)
            if (prior?.status == OrganizationActivityStatus.ORGANIZED.name &&
                prior.destinationFileId != null
            ) {
                val existingFile = fileRepository.getFileById(prior.destinationFileId)
                if (existingFile != null) return@withLock AppResult.Success(prior.toDomain())
            }

            val existingFile = fileRepository.getFileBySourceKey(sourceKey)
            if (existingFile != null) {
                Log.d(TAG, "File already exists in repository for sourceKey=$sourceKey. Re-analyzing if needed.")
                val analysis = extractDocument(metadata.uri, metadata.mimeType, metadata.extension)
                val persisted = documentIntelligenceRepository.analyzeFile(existingFile.id, analysis)
                if (persisted is AppResult.Error) {
                    return@withLock fail(
                        prior,
                        sourceKey,
                        metadata,
                        "A saved copy already exists, but analysis needs attention: ${persisted.message}",
                        existingFile.id,
                        existingFile.folderId
                    )
                }
                val folderPath = folderRepository.getReadablePath(existingFile.folderId)
                return@withLock succeed(
                    prior,
                    sourceKey,
                    metadata,
                    existingFile.id,
                    existingFile.folderId,
                    folderPath,
                    createdFolder = false,
                    detail = extractionWarning(analysis)
                )
            }

            beginActivity(prior, sourceKey, metadata)
            Log.d(TAG, "Extracting document content for: ${metadata.displayName}")
            val extraction = extractDocument(metadata.uri, metadata.mimeType, metadata.extension)
            Log.d(TAG, "Extraction status=${extraction.status}, textLength=${extraction.characterCount}")
            if (extraction.status != DocumentAnalysisStatus.SUCCESS ||
                extraction.extractedText.isNullOrBlank()
            ) {
                Log.w(TAG, "Text extraction failed or was blank for: ${metadata.displayName}")
                return@withLock fail(
                    prior,
                    sourceKey,
                    metadata,
                    extraction.errorMessage
                        ?: "Text extraction did not provide enough content. The original was left untouched."
                )
            }

            Log.d(TAG, "Recommending folder for: ${metadata.displayName}")
            val recommendation = when (
                val result = documentIntelligenceRepository.recommendIncoming(extraction)
            ) {
                is AppResult.Success -> {
                    Log.d(TAG, "Recommendation succeeded: primary=${result.data.primary?.folderName}, suggested=${result.data.suggestedNewFolderName}")
                    result.data
                }
                is AppResult.Error -> {
                    Log.w(TAG, "Recommendation error: ${result.message}")
                    return@withLock fail(
                        prior,
                        sourceKey,
                        metadata,
                        result.message
                    )
                }
                AppResult.Loading -> return@withLock fail(
                    prior,
                    sourceKey,
                    metadata,
                    "A destination could not be selected. The original was left untouched."
                )
            }
            val (destination, createdFolder) = when (
                val destinationResult = chooseDestination(recommendation)
            ) {
                is AppResult.Success -> {
                    Log.d(TAG, "Destination chosen: ${destinationResult.data.first.name}, createdFolder=${destinationResult.data.second}")
                    destinationResult.data
                }
                is AppResult.Error -> {
                    Log.w(TAG, "Choose destination failed: ${destinationResult.message}")
                    return@withLock fail(
                        prior,
                        sourceKey,
                        metadata,
                        "${destinationResult.message} The original was left untouched."
                    )
                }
                AppResult.Loading -> return@withLock fail(
                    prior,
                    sourceKey,
                    metadata,
                    "A destination folder could not be created. The original was left untouched."
                )
            }

            Log.d(TAG, "Saving incoming file copy into folder: ${destination.name}")
            val saved = when (
                val result = fileRepository.saveIncomingFile(
                    metadata = metadata,
                    desiredFileName = metadata.displayName,
                    targetFolderId = destination.id,
                    sourceKey = sourceKey,
                    originalSourceUri = metadata.uri.toString()
                )
            ) {
                is AppResult.Success -> {
                    Log.i(TAG, "File successfully saved with id=${result.data.id}, storedName=${result.data.storedName}")
                    result.data
                }
                is AppResult.Error -> {
                    Log.e(TAG, "Save incoming file failed: ${result.message}", result.cause)
                    val cleanupMessage = if (createdFolder) cleanupEmptyFolder(destination.id) else null
                    return@withLock fail(
                        prior,
                        sourceKey,
                        metadata,
                        listOfNotNull(result.message, cleanupMessage).joinToString(" ")
                    )
                }
                AppResult.Loading -> return@withLock fail(
                    prior,
                    sourceKey,
                    metadata,
                    "The file could not be copied. The original was left untouched."
                )
            }

            when (val persisted = documentIntelligenceRepository.analyzeFile(saved.id, extraction)) {
                is AppResult.Error -> return@withLock fail(
                    prior,
                    sourceKey,
                    metadata,
                    "The file was copied to ${folderRepository.getReadablePath(destination.id)}, " +
                        "but analysis could not be saved: ${persisted.message}",
                    saved.id,
                    destination.id,
                    createdFolder
                )
                else -> Unit
            }
            val activityResult = succeed(
                prior,
                sourceKey,
                metadata,
                saved.id,
                destination.id,
                folderRepository.getReadablePath(destination.id),
                createdFolder,
                extractionWarning(extraction)
            )
            if (moveSourceFile != null && activityResult is AppResult.Success) {
                removeMovedSourceFile(moveSourceFile, saved)
            }
            activityResult
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val latest = activityDao.getBySourceKey(sourceKey)
            fail(
                latest,
                sourceKey,
                metadata,
                "Automatic organization failed: ${error.localizedMessage ?: "Unknown error"}"
            )
        }
    }

    private fun removeMovedSourceFile(sourceFile: File, savedCopy: FileItem) {
        try {
            if (!sourceFile.exists() || savedCopy.sizeBytes <= 0L) return
            val canonical = sourceFile.canonicalPath
            if (canonical.contains("/${com.example.intelligentfileorganizer.storage.SafStorageManager.ROOT_DIRECTORY_NAME}/") ||
                canonical.contains("\\${com.example.intelligentfileorganizer.storage.SafStorageManager.ROOT_DIRECTORY_NAME}\\")
            ) {
                return
            }
            val deleted = sourceFile.delete()
            if (deleted) {
                Log.i(TAG, "Moved file cleanly (removed source copy from ${sourceFile.parentFile?.name}): ${sourceFile.name}")
            } else {
                Log.w(TAG, "Saved copy to ${savedCopy.folderPath}, but could not delete source file ${sourceFile.name}")
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not delete source file after move: ${sourceFile.name}", error)
        }
    }

    private suspend fun findDuplicateExistingFile(
        incomingUri: Uri,
        sizeBytes: Long,
        fileName: String,
        mimeType: String,
        excludeSourceKey: String?
    ): FileItem? {
        val activeFiles = fileRepository.getAllFiles()
        val normalizedIncomingBase = normalizeComparableFileName(fileName)
        val candidates = activeFiles.filter { candidate ->
            (excludeSourceKey == null || candidate.sourceKey != excludeSourceKey) &&
                (
                    (sizeBytes > 0L && candidate.sizeBytes == sizeBytes) ||
                        (candidate.sizeBytes <= 0L && (
                            normalizeComparableFileName(candidate.storedName) == normalizedIncomingBase ||
                                normalizeComparableFileName(candidate.originalName) == normalizedIncomingBase
                            ))
                    )
        }
        if (candidates.isEmpty()) return null

        val incomingHash = computeSha256(incomingUri)
        for (candidate in candidates) {
            val existingHash = computeSha256(Uri.parse(candidate.documentUri))
            if (incomingHash != null && existingHash != null) {
                if (incomingHash == existingHash) return candidate
            } else if (
                (normalizeComparableFileName(candidate.storedName) == normalizedIncomingBase ||
                    normalizeComparableFileName(candidate.originalName) == normalizedIncomingBase) &&
                (mimeType.isBlank() || candidate.mimeType.equals(mimeType, ignoreCase = true))
            ) {
                return candidate
            }
        }
        return null
    }

    private fun normalizeComparableFileName(name: String): String {
        val ext = FileNameUtils.extractExtension(name)
        val base = FileNameUtils.stripExtension(name)
            .replace(Regex("\\s*\\(\\d+\\)$"), "")
            .trim()
            .lowercase()
        return if (ext.isNotEmpty()) "$base.$ext" else base
    }

    private fun computeSha256(uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(8192)
                var read: Int
                while (stream.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun extractDocument(
        uri: Uri,
        mimeType: String,
        extension: String
    ): com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult {
        val ocrResult = documentAnalyzer.analyze(uri, mimeType)
        if (ocrResult.status != DocumentAnalysisStatus.UNSUPPORTED_TYPE) return ocrResult
        return supplementalTextExtractor.extract(uri, mimeType, extension) ?: ocrResult.copy(
            errorMessage = if (extension.equals("doc", ignoreCase = true)) {
                "Legacy DOC files cannot be extracted offline. The original was left untouched."
            } else {
                "Text extraction is unavailable for this format. The original was left untouched."
            }
        )
    }

    private fun extractionWarning(result: com.example.intelligentfileorganizer.domain.analyzer.DocumentAnalysisResult): String? =
        if (result.truncated) {
            "Text extraction was truncated at ${result.characterCount} characters; the original file was preserved."
        } else {
            null
        }

    private suspend fun chooseDestination(
        recommendation: com.example.intelligentfileorganizer.domain.analysis.FolderRecommendationResult
    ): AppResult<Pair<com.example.intelligentfileorganizer.domain.model.FolderItem, Boolean>> {
        val folders = folderRepository.getAllFoldersWithPaths()
        val selected = recommendation.primary
        if (selected?.folderId != null) {
            folders.firstOrNull { it.id == selected.folderId }?.let {
                return AppResult.Success(it to false)
            }
        }

        val proposedName = selected?.folderName
            ?.takeIf { it.isNotBlank() }
            ?: recommendation.suggestedNewFolderName
            ?: return AppResult.Error("No suitable folder name could be derived from this document.")
        val normalizedName = normalizeFolderName(proposedName)
        folders.firstOrNull { normalizeFolderName(it.name) == normalizedName }?.let {
            return AppResult.Success(it to false)
        }
        return when (val result = folderRepository.createFolder(proposedName, parentId = null)) {
            is AppResult.Success -> {
                val folder = folderRepository.getAllFoldersWithPaths()
                    .firstOrNull { it.id == result.data.id }
                    ?: return AppResult.Error("The created folder could not be found.")
                AppResult.Success(folder to true)
            }
            is AppResult.Error -> AppResult.Error(result.message, result.cause)
            AppResult.Loading -> AppResult.Loading
        }
    }

    private suspend fun beginActivity(
        prior: OrganizationActivityEntity?,
        sourceKey: String,
        metadata: IncomingMetadata
    ): OrganizationActivityEntity {
        val now = System.currentTimeMillis()
        val entry = (prior ?: OrganizationActivityEntity(
            sourceKey = sourceKey,
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.PROCESSING.name,
            createdAt = now,
            updatedAt = now
        )).copy(
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.PROCESSING.name,
            destinationFileId = null,
            destinationFolderId = null,
            destinationFolderPath = null,
            createdFolder = false,
            detail = null,
            updatedAt = now
        )
        if (prior == null) {
            val id = activityDao.insertIfMissing(entry)
            return activityDao.getById(id)?.let { it } ?: activityDao.getBySourceKey(sourceKey) ?: entry
        }
        activityDao.update(entry)
        return entry
    }

    private suspend fun succeed(
        prior: OrganizationActivityEntity?,
        sourceKey: String,
        metadata: IncomingMetadata,
        fileId: Long,
        folderId: Long,
        folderPath: String,
        createdFolder: Boolean,
        detail: String? = null
    ): AppResult<OrganizationActivity> {
        val now = System.currentTimeMillis()
        val base = prior ?: activityDao.getBySourceKey(sourceKey)
        val entry = (base ?: OrganizationActivityEntity(
            sourceKey = sourceKey,
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.ORGANIZED.name,
            reviewStatus = com.example.intelligentfileorganizer.domain.model.ReviewStatus.PENDING.name,
            wasMoved = false,
            createdAt = now,
            updatedAt = now
        )).copy(
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.ORGANIZED.name,
            destinationFileId = fileId,
            destinationFolderId = folderId,
            destinationFolderPath = folderPath,
            createdFolder = createdFolder,
            detail = listOfNotNull(
                if (createdFolder) "A new subject folder was created." else null,
                detail
            ).joinToString(" ").ifBlank { null },
            updatedAt = now
        )
        persistActivity(entry)
        if (base?.status != OrganizationActivityStatus.ORGANIZED.name ||
            base.destinationFolderId != folderId
        ) {
            Log.i(TAG, "Notifying successful organization for file: ${entry.fileName} -> $folderPath")
            notifier.notifyOrganized(entry.fileName, folderPath, sourceKey)
        }
        return AppResult.Success(entry.toDomain())
    }

    private suspend fun fail(
        prior: OrganizationActivityEntity?,
        sourceKey: String,
        metadata: IncomingMetadata,
        message: String,
        fileId: Long? = null,
        folderId: Long? = null,
        createdFolder: Boolean = false
    ): AppResult<OrganizationActivity> {
        val now = System.currentTimeMillis()
        val folderPath = folderId?.let { folderRepository.getReadablePath(it) }
        val base = prior ?: activityDao.getBySourceKey(sourceKey)
        val entry = (base ?: OrganizationActivityEntity(
            sourceKey = sourceKey,
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.NEEDS_ATTENTION.name,
            createdAt = now,
            updatedAt = now
        )).copy(
            sourceUri = metadata.uri.toString(),
            fileName = metadata.displayName,
            mimeType = metadata.mimeType,
            status = OrganizationActivityStatus.NEEDS_ATTENTION.name,
            destinationFileId = fileId,
            destinationFolderId = folderId,
            destinationFolderPath = folderPath,
            createdFolder = createdFolder,
            detail = message,
            updatedAt = now
        )
        persistActivity(entry)
        if (base?.status != OrganizationActivityStatus.NEEDS_ATTENTION.name ||
            base.detail != message
        ) {
            Log.i(TAG, "Notifying needs attention for file: ${entry.fileName}, reason: $message")
            notifier.notifyNeedsAttention(entry.fileName, message, sourceKey)
        }
        return AppResult.Error(message)
    }

    private suspend fun persistActivity(entry: OrganizationActivityEntity) {
        if (entry.id == 0L) {
            val id = activityDao.insertIfMissing(entry)
            val existing = activityDao.getBySourceKey(entry.sourceKey)
            if (existing != null && existing.id != id) activityDao.update(entry.copy(id = existing.id))
        } else {
            activityDao.update(entry)
        }
    }

    private suspend fun recordFailure(
        sourceKey: String,
        sourceUri: String,
        fileName: String,
        mimeType: String,
        message: String
    ): OrganizationActivity {
        val now = System.currentTimeMillis()
        val existing = activityDao.getBySourceKey(sourceKey)
        val entry = (existing ?: OrganizationActivityEntity(
            sourceKey = sourceKey,
            sourceUri = sourceUri,
            fileName = fileName,
            mimeType = mimeType,
            status = OrganizationActivityStatus.NEEDS_ATTENTION.name,
            createdAt = now,
            updatedAt = now
        )).copy(
            status = OrganizationActivityStatus.NEEDS_ATTENTION.name,
            detail = message,
            updatedAt = now
        )
        persistActivity(entry)
        if (existing?.status != OrganizationActivityStatus.NEEDS_ATTENTION.name ||
            existing.detail != message
        ) {
            notifier.notifyNeedsAttention(fileName, message, sourceKey)
        }
        return entry.toDomain()
    }

    private suspend fun cleanupEmptyFolder(folderId: Long): String? {
        val summary = when (val result = folderRepository.previewFolderDeletion(folderId)) {
            is AppResult.Success -> result.data
            is AppResult.Error -> return "The unused folder could not be inspected: ${result.message}"
            AppResult.Loading -> return "The unused folder could not be removed."
        }
        return when (val result = fileRepository.deleteFolder(folderId, summary)) {
            is AppResult.Success -> null
            is AppResult.Error -> "The unused folder could not be removed: ${result.message}"
            AppResult.Loading -> "The unused folder could not be removed."
        }
    }

    private suspend fun recordCorrectionFeedback(
        fileId: Long,
        previousFolderId: Long,
        targetFolderId: Long
    ) {
        try {
            documentIntelligenceRepository.recordRecommendationFeedback(
                fileId,
                previousFolderId,
                accepted = false
            )
            documentIntelligenceRepository.recordRecommendationFeedback(
                fileId,
                targetFolderId,
                accepted = true
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "A corrected destination was saved, but recommendation feedback was not.", error)
        }
    }

    private fun metadataFor(file: File): IncomingMetadata? {
        if (!file.isFile || !file.canRead() || DownloadAccessManager.isExcludedFile(file)) return null
        val name = file.name
        if (!MimeTypeUtils.isSupported(null, name)) return null
        val sourcePath = file.canonicalPath
        val monitoredRoots = (monitoredRootsProvider?.invoke() ?: DownloadAccessManager.getMonitoredRoots())
            .map { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        val matchesRoot = monitoredRoots.any { rootPath ->
            sourcePath.startsWith(rootPath + File.separator) || sourcePath.equals(rootPath, ignoreCase = true)
        }
        if (!matchesRoot) return null
        return IncomingMetadata(
            uri = Uri.fromFile(file),
            displayName = FileNameUtils.sanitizeFileName(name),
            mimeType = MimeTypeUtils.resolveMimeType(null, name),
            extension = FileNameUtils.extractExtension(name),
            sizeBytes = file.length()
        )
    }

    private fun collectDownloadFiles(roots: List<File>): DownloadFileListing {
        val result = mutableListOf<File>()
        val pending = ArrayDeque<Pair<File, Int>>()
        for (root in roots) {
            if (root.exists() && root.isDirectory && root.canRead()) {
                pending.add(root to 0)
            }
        }
        var visitedDirectories = 0
        var reachedSafetyLimit = false
        while (pending.isNotEmpty() && result.size < MAX_SCAN_FILES &&
            visitedDirectories < MAX_SCAN_DIRECTORIES
        ) {
            val (directory, depth) = pending.removeFirst()
            if (depth > MAX_DIRECTORY_DEPTH) {
                reachedSafetyLimit = true
                continue
            }
            if (Files.isSymbolicLink(directory.toPath()) || DownloadAccessManager.isExcludedDirectory(directory)) continue
            visitedDirectories++
            val children = directory.listFiles() ?: continue
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) continue
                if (child.isDirectory) {
                    if (!DownloadAccessManager.isExcludedDirectory(child)) {
                        pending.add(child to depth + 1)
                    }
                } else if (child.isFile && MimeTypeUtils.isSupported(null, child.name)) {
                    if (!DownloadAccessManager.isExcludedFile(child) &&
                        (monitoringBoundaryProvider?.isEligibleForAutomaticOrganization(child) != false) &&
                        installationBaselineManager.isDownloadedAfterBaseline(child)
                    ) {
                        result += child
                        if (result.size >= MAX_SCAN_FILES) {
                            reachedSafetyLimit = true
                            break
                        }
                    }
                }
            }
        }
        if (pending.isNotEmpty()) {
            reachedSafetyLimit = true
        }
        return DownloadFileListing(
            files = result.sortedBy { it.canonicalPath },
            reachedSafetyLimit = reachedSafetyLimit
        )
    }

    private fun sourceKeyFor(file: File): String =
        "${file.canonicalPath}|${file.length()}|${file.lastModified()}"

    private fun normalizeFolderName(value: String): String =
        com.example.intelligentfileorganizer.domain.analysis.TextPreprocessor
            .preprocess(value)
            .tokens
            .joinToString("")
            .lowercase()

    private fun OrganizationActivityEntity.toDomain() = OrganizationActivity(
        id = id,
        sourceKey = sourceKey,
        fileName = fileName,
        status = runCatching { OrganizationActivityStatus.valueOf(status) }
            .getOrDefault(OrganizationActivityStatus.NEEDS_ATTENTION),
        destinationFileId = destinationFileId,
        destinationFolderId = destinationFolderId,
        destinationFolderPath = destinationFolderPath,
        createdFolder = createdFolder,
        detail = detail,
        reviewStatus = runCatching { com.example.intelligentfileorganizer.domain.model.ReviewStatus.valueOf(reviewStatus) }
            .getOrDefault(com.example.intelligentfileorganizer.domain.model.ReviewStatus.PENDING),
        wasMoved = wasMoved,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        const val DEFAULT_HISTORY_RETENTION_DAYS = 30L
        private const val MAX_SCAN_FILES = 10_000
        private const val MAX_SCAN_BATCH_SIZE = 10
        private const val MAX_SCAN_DIRECTORIES = 1_000
        private const val MAX_DIRECTORY_DEPTH = 8
        private const val MAX_AUTOMATIC_FILE_BYTES = 100L * 1024 * 1024
        private const val MAX_BACKFILL_FILES = 20
        private const val TAG = "AutomaticOrganization"
    }
}
